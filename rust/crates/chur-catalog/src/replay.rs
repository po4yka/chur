use std::collections::BTreeMap;

use chur_core::{ChurStatus, Error, Id, Result};
use chur_crypto::Commitment;
use chur_sync_protocol::state::MembershipState;

use crate::db::{CatalogDb, from_sqlite_integer, map_sqlite};

pub(crate) struct Replay<T> {
    membership: Option<Commitment>,
    heads: BTreeMap<Id, (u64, Commitment)>,
    restored: u64,
    total: u64,
    pub(crate) value: T,
}

impl<T: Default> Replay<T> {
    pub(crate) fn resume(
        db: &CatalogDb,
        cached: Option<Self>,
        membership: Option<&MembershipState>,
    ) -> Result<Self> {
        let total: i64 = db
            .connection()
            .query_row("SELECT count(*) FROM sync_operations", [], |row| row.get(0))
            .map_err(|error| map_sqlite(error, "accepted operations could not be counted"))?;
        let total = from_sqlite_integer(total, "the operation count is negative")?;
        let membership = membership.map(|state| *state.commitment());
        if let Some(mut cached) = cached
            && cached.membership == membership
            && cached.restored <= total
            && cached.matches(db)?
        {
            cached.total = total;
            return Ok(cached);
        }
        Ok(Self {
            membership,
            heads: BTreeMap::new(),
            restored: 0,
            total,
            value: T::default(),
        })
    }
}

impl<T> Replay<T> {
    fn matches(&self, db: &CatalogDb) -> Result<bool> {
        for (device, (sequence, digest)) in &self.heads {
            let stored = crate::sync_log::operation_at(db, device, *sequence)?;
            if stored.is_none_or(|(operation, _)| operation.digest() != *digest) {
                return Ok(false);
            }
        }
        Ok(true)
    }

    pub(crate) const fn finished(&self) -> bool {
        self.restored >= self.total
    }

    pub(crate) fn restored(&self, device: &Id) -> u64 {
        self.heads.get(device).map_or(0, |(sequence, _)| *sequence)
    }

    pub(crate) fn next(&self, device: &Id) -> Result<u64> {
        self.restored(device).checked_add(1).ok_or_else(|| {
            Error::new(
                ChurStatus::CatalogCorrupt,
                "an accepted operation sequence has no successor",
            )
        })
    }

    pub(crate) fn advance(&mut self, device: Id, sequence: u64, digest: Commitment) {
        self.heads.insert(device, (sequence, digest));
        self.restored += 1;
    }
}
