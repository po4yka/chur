use chur_catalog::{deletion, notes, trash, trusted_time, vault::Session};
use chur_core::{Error, Id, Result};

pub struct Sweep {
    pub trusted_ms: u64,
    pub recovered: usize,
    pub expired: usize,
    pub blocked: usize,
}

pub struct Drained {
    pub finished: usize,
    pub blocked: Vec<(Id, Error)>,
}

impl Drained {
    pub fn require(self, object_ids: &[Id]) -> Result<()> {
        self.blocked
            .into_iter()
            .find(|(id, _)| object_ids.contains(id))
            .map_or(Ok(()), |(_, error)| Err(error))
    }
}

pub fn sweep(
    session: &mut Session,
    now_ms: u64,
    invalidate: impl Fn(&Session, &Id) -> Result<()>,
) -> Result<Sweep> {
    let trusted_ms = trusted_time::now(session.catalog()?, now_ms)?;
    let recovered = drain(session, now_ms, &invalidate)?;
    notes::purge_expired(session.catalog()?, trusted_ms)?;
    let mut ids = trash::pending(session.catalog_ref()?, Some(trusted_ms))?;
    let found = ids.len();
    match unsignable(session, &ids) {
        Ok(None) => {}
        Ok(Some((_, refused))) => ids.retain(|id| !refused.contains(id)),
        Err(_) => ids.clear(),
    }
    for id in &ids {
        deletion::begin(session.catalog()?, id)?;
    }
    let expired = ids.len();
    let mut blocked = found - expired;
    blocked += if expired == 0 {
        recovered.blocked.len()
    } else {
        drain(session, now_ms, invalidate)?.blocked.len()
    };
    session.catalog()?.checkpoint()?;
    Ok(Sweep {
        trusted_ms,
        recovered: recovered.finished,
        expired,
        blocked,
    })
}

pub fn delete(
    session: &mut Session,
    object_id: &Id,
    now_ms: u64,
    invalidate: impl Fn(&Session, &Id) -> Result<()>,
) -> Result<()> {
    ensure_deletable(session, object_id)?;
    deletion::begin(session.catalog()?, object_id)?;
    finish(session, now_ms, invalidate)?.require(&[*object_id])
}

pub fn finish(
    session: &mut Session,
    now_ms: u64,
    invalidate: impl Fn(&Session, &Id) -> Result<()>,
) -> Result<Drained> {
    let drained = drain(session, now_ms, invalidate)?;
    session.catalog()?.checkpoint()?;
    Ok(drained)
}

pub fn ensure_deletable(session: &Session, object_id: &Id) -> Result<()> {
    unsignable(session, &[*object_id])?.map_or(Ok(()), |(cause, _)| Err(cause))
}

fn unsignable(session: &Session, object_ids: &[Id]) -> Result<Option<(Error, Vec<Id>)>> {
    deletion::unsignable(
        session.catalog_ref()?,
        session.root_secret()?,
        session.vault_id(),
        object_ids,
    )
}

fn drain(
    session: &mut Session,
    now_ms: u64,
    invalidate: impl Fn(&Session, &Id) -> Result<()>,
) -> Result<Drained> {
    let mut drained = Drained {
        finished: 0,
        blocked: Vec::new(),
    };
    for entry in deletion::sweep(session.catalog_ref()?)? {
        match drain_one(session, &entry, now_ms, &invalidate) {
            Ok(()) => drained.finished += 1,
            Err(error) => drained.blocked.push((entry.object_id, error)),
        }
    }
    Ok(drained)
}

fn drain_one(
    session: &mut Session,
    entry: &deletion::Pending,
    now_ms: u64,
    invalidate: impl Fn(&Session, &Id) -> Result<()>,
) -> Result<()> {
    let store_id = session.object_store_id();
    let root = session.root_dir().clone();
    invalidate(session, &entry.object_id)?;
    if !entry.erased {
        let secret = session.root_secret()?.duplicate();
        let vault_id = session.vault_id();
        deletion::erase_with_sync(
            session.catalog()?,
            &secret,
            vault_id,
            &entry.object_id,
            now_ms,
        )?;
    }
    for container in &entry.containers {
        crate::store::unlink_container(&root, &store_id, container)?;
    }
    deletion::finish(session.catalog()?, &entry.object_id)?;
    deletion::discard_tombstone(session.catalog()?, &entry.object_id)
}
