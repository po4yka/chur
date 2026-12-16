use chur_catalog::{deletion, notes, trash, trusted_time, vault::Session};
use chur_core::{Id, Result};

pub struct Sweep {
    pub trusted_ms: u64,
    pub recovered: usize,
    pub expired: usize,
}

pub fn sweep(
    session: &mut Session,
    now_ms: u64,
    invalidate: impl Fn(&Session, &Id) -> Result<()>,
) -> Result<Sweep> {
    let trusted_ms = trusted_time::now(session.catalog()?, now_ms)?;
    let recovered = drain(session, now_ms, &invalidate)?;
    notes::purge_expired(session.catalog()?, trusted_ms)?;
    let ids = trash::pending(session.catalog_ref()?, Some(trusted_ms))?;
    for id in &ids {
        deletion::begin(session.catalog()?, id)?;
    }
    if !ids.is_empty() {
        drain(session, now_ms, invalidate)?;
    }
    session.catalog()?.checkpoint()?;
    Ok(Sweep {
        trusted_ms,
        recovered,
        expired: ids.len(),
    })
}

pub fn finish(
    session: &mut Session,
    now_ms: u64,
    invalidate: impl Fn(&Session, &Id) -> Result<()>,
) -> Result<usize> {
    let count = drain(session, now_ms, invalidate)?;
    session.catalog()?.checkpoint()?;
    Ok(count)
}

fn drain(
    session: &mut Session,
    now_ms: u64,
    invalidate: impl Fn(&Session, &Id) -> Result<()>,
) -> Result<usize> {
    let store_id = session.object_store_id();
    let root = session.root_dir().clone();
    let pending = deletion::sweep(session.catalog_ref()?)?;
    let count = pending.len();
    for entry in pending {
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
        deletion::discard_tombstone(session.catalog()?, &entry.object_id)?;
    }
    Ok(count)
}
