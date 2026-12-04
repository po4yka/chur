use chur_catalog::store;
use chur_catalog::vault::Session;
use chur_core::{ChurStatus, Id, Result};
use chur_format::constants::{IntegritySummary, ObjectState, StreamKind};

use crate::progress::Progress;
use crate::reader;
use crate::store::container_exists;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ScanOutcome {
    pub object_id: Id,
    pub state: ObjectState,
    pub integrity_summary: IntegritySummary,
}

pub fn scan_object(session: &mut Session, object_id: &Id, now_ms: u64) -> Result<ScanOutcome> {
    scan_object_with(
        session,
        object_id,
        now_ms,
        &mut crate::progress::Uninterrupted,
    )
}

pub fn scan_object_with(
    session: &mut Session,
    object_id: &Id,
    now_ms: u64,
    progress: &mut impl Progress,
) -> Result<ScanOutcome> {
    let object = store::object(session.catalog_ref()?, object_id)?;
    if object.state == ObjectState::Corrupt {
        return Ok(ScanOutcome {
            object_id: *object_id,
            state: object.state,
            integrity_summary: object.integrity_summary,
        });
    }
    let streams = store::streams(session.catalog_ref()?, object_id)?;
    let Some(original) = streams
        .iter()
        .find(|stream| stream.stream_kind == StreamKind::Original)
    else {
        store::mark_corrupt(session.catalog()?, object_id)?;
        return Ok(ScanOutcome {
            object_id: *object_id,
            state: ObjectState::Corrupt,
            integrity_summary: IntegritySummary::Unverified,
        });
    };

    let store_id = session.object_store_id();
    if !container_exists(session.root_dir(), &store_id, &original.container_path_id) {
        store::set_integrity_summary(
            session.catalog()?,
            object_id,
            IntegritySummary::Quarantined,
            now_ms,
        )?;
        return Ok(ScanOutcome {
            object_id: *object_id,
            state: ObjectState::Active,
            integrity_summary: IntegritySummary::Quarantined,
        });
    }

    store::set_integrity_summary(
        session.catalog()?,
        object_id,
        IntegritySummary::Verifying,
        now_ms,
    )?;

    let verdict = (|| -> Result<IntegritySummary> {
        let mut handle = reader::open(session, object_id, StreamKind::Original)?;
        handle.verify_complete_with(&|| progress.cancelled())
    })();

    match verdict {
        Ok(summary) => {
            store::set_integrity_summary(session.catalog()?, object_id, summary, now_ms)?;
            Ok(ScanOutcome {
                object_id: *object_id,
                state: ObjectState::Active,
                integrity_summary: summary,
            })
        }
        Err(error) if proves_corruption(error.status()) => {
            store::mark_corrupt(session.catalog()?, object_id)?;
            Ok(ScanOutcome {
                object_id: *object_id,
                state: ObjectState::Corrupt,
                integrity_summary: IntegritySummary::Unverified,
            })
        }
        Err(error) if error.status() == ChurStatus::ObjectIncomplete => {
            store::set_integrity_summary(
                session.catalog()?,
                object_id,
                IntegritySummary::Incomplete,
                now_ms,
            )?;
            Ok(ScanOutcome {
                object_id: *object_id,
                state: ObjectState::Active,
                integrity_summary: IntegritySummary::Incomplete,
            })
        }
        Err(error) if is_unsupported(error.status()) => {
            store::set_integrity_summary(
                session.catalog()?,
                object_id,
                IntegritySummary::Unsupported,
                now_ms,
            )?;
            Ok(ScanOutcome {
                object_id: *object_id,
                state: ObjectState::Active,
                integrity_summary: IntegritySummary::Unsupported,
            })
        }
        Err(error) => {
            store::set_integrity_summary(
                session.catalog()?,
                object_id,
                IntegritySummary::Unverified,
                now_ms,
            )?;
            Err(error)
        }
    }
}

const fn proves_corruption(status: ChurStatus) -> bool {
    matches!(status, ChurStatus::ObjectCorrupt)
}

const fn is_unsupported(status: ChurStatus) -> bool {
    matches!(
        status,
        ChurStatus::UnsupportedVersion | ChurStatus::UnsupportedSuite
    )
}
