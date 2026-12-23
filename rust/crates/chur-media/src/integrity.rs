use chur_catalog::model::Stream;
use chur_catalog::store;
use chur_catalog::vault::Session;
use chur_core::{ChurStatus, Id, Result, ensure};
use chur_format::constants::{IntegritySummary, ObjectState, StreamKind};
use chur_format::container::{StreamIdentity, StreamReader};

use crate::progress::Progress;
use crate::store::{ContainerFile, container_exists};
use crate::{keys, reader};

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
            drop_damaged_derivatives(session, object_id, &|| progress.cancelled())?;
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

pub(crate) fn verify_stream(
    session: &Session,
    stream: &Stream,
    cancelled: &dyn Fn() -> bool,
) -> Result<()> {
    let object_key = keys::object_key(session, &stream.object_id)?;
    let file = ContainerFile::open(
        session.root_dir(),
        &session.object_store_id(),
        &stream.container_path_id,
    )?;
    let identity = StreamIdentity {
        object_id: stream.object_id,
        stream_id: stream.stream_id,
        stream_kind: stream.stream_kind,
        stream_revision: stream.stream_revision,
    };
    let mut reader = StreamReader::open(file, &object_key, &identity)?;
    reader.verify_complete_with(cancelled)?;
    ensure!(
        reader.read_final_commit()?.ordered_chunk_commitment() == &stream.final_commitment,
        ObjectCorrupt,
        "a container's final commit contradicts its catalog stream"
    );
    Ok(())
}

pub(crate) fn drop_damaged_derivatives(
    session: &mut Session,
    object_id: &Id,
    cancelled: &dyn Fn() -> bool,
) -> Result<usize> {
    keys::object_key(session, object_id)?;
    let store_id = session.object_store_id();
    let mut dropped = 0;
    for stream in store::streams(session.catalog_ref()?, object_id)? {
        if stream.stream_kind == StreamKind::Original {
            continue;
        }
        let Err(error) = verify_stream(session, &stream, cancelled) else {
            continue;
        };
        let path = session
            .root_dir()
            .container(&store_id, &stream.container_path_id);
        let damaged = match error.status() {
            ChurStatus::Cancelled => return Err(error),
            ChurStatus::ObjectCorrupt => true,
            ChurStatus::ObjectIncomplete => {
                std::fs::metadata(&path).is_ok_and(|file| file.len() < stream.ciphertext_size)
            }
            ChurStatus::NotFound => matches!(path.try_exists(), Ok(false)),
            _ => false,
        };
        if !damaged {
            continue;
        }
        store::remove_derived_stream(session.catalog()?, &stream)?;
        let _ = crate::import::discard_retired_stream(session, &stream.stream_id);
        dropped += 1;
    }
    Ok(dropped)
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
