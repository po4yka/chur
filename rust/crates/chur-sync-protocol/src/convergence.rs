use std::collections::{BTreeMap, BTreeSet};

use chur_core::{ChurStatus, Error, Id, Result};
use chur_crypto::Commitment;

use crate::collection_operation::CollectionOperation;
use crate::operation::Operation;

#[derive(Clone, PartialEq, Eq)]
pub struct CausalStamp {
    operation_id: Id,
    identity_vault_id: Id,
    device_id: Id,
    device_sequence: u64,
    observed_heads: Vec<(Id, Id, u64)>,
    digest: Commitment,
}

impl CausalStamp {
    #[must_use]
    pub fn from_operation(operation: &Operation) -> Self {
        Self {
            operation_id: *operation.operation_id(),
            identity_vault_id: *operation.vault_id(),
            device_id: *operation.device_id(),
            device_sequence: operation.device_sequence(),
            observed_heads: operation
                .observed_heads()
                .iter()
                .map(|head| {
                    (
                        *operation.vault_id(),
                        *head.device_id(),
                        head.device_sequence(),
                    )
                })
                .collect(),
            digest: operation.digest(),
        }
    }

    #[must_use]
    pub fn from_collection_operation(operation: &CollectionOperation) -> Self {
        Self {
            operation_id: *operation.operation_id(),
            identity_vault_id: *operation.issuer_identity_vault_id(),
            device_id: *operation.issuer_device_id(),
            device_sequence: operation.device_sequence(),
            observed_heads: operation
                .observed_heads()
                .iter()
                .map(|head| {
                    (
                        *head.issuer_identity_vault_id(),
                        *head.issuer_device_id(),
                        head.device_sequence(),
                    )
                })
                .collect(),
            digest: operation.digest(),
        }
    }

    #[must_use]
    pub const fn operation_id(&self) -> &Id {
        &self.operation_id
    }

    #[must_use]
    pub const fn device_id(&self) -> &Id {
        &self.device_id
    }

    #[must_use]
    pub const fn device_sequence(&self) -> u64 {
        self.device_sequence
    }

    #[must_use]
    pub const fn digest(&self) -> &Commitment {
        &self.digest
    }

    #[must_use]
    pub fn observes(&self, identity_vault_id: &Id, device_id: &Id, sequence: u64) -> bool {
        if &self.identity_vault_id == identity_vault_id && &self.device_id == device_id {
            return self.device_sequence >= sequence;
        }
        self.observed_heads
            .binary_search_by_key(&(*identity_vault_id, *device_id), |(vault, device, _)| {
                (*vault, *device)
            })
            .is_ok_and(|index| self.observed_heads[index].2 >= sequence)
    }

    pub fn observe_revocations(&mut self, revocations: &BTreeMap<Id, AcceptedRevocation>) {
        let vault_id = self.identity_vault_id;
        loop {
            let mut raised = false;
            for (revoked, revocation) in revocations {
                let sequence = revocation.final_accepted_sequence;
                if *revoked == self.device_id
                    || self.observes(&vault_id, revoked, sequence)
                    || !self.observes(
                        &vault_id,
                        &revocation.issuer_device_id,
                        revocation.issuer_sequence,
                    )
                {
                    continue;
                }
                let head = (vault_id, *revoked, sequence);
                match self
                    .observed_heads
                    .binary_search_by_key(&(vault_id, *revoked), |(vault, device, _)| {
                        (*vault, *device)
                    }) {
                    Ok(index) => self.observed_heads[index] = head,
                    Err(index) => self.observed_heads.insert(index, head),
                }
                raised = true;
            }
            if !raised {
                break;
            }
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AcceptedRevocation {
    issuer_device_id: Id,
    issuer_sequence: u64,
    final_accepted_sequence: u64,
}

impl AcceptedRevocation {
    #[must_use]
    pub const fn new(
        issuer_device_id: Id,
        issuer_sequence: u64,
        final_accepted_sequence: u64,
    ) -> Self {
        Self {
            issuer_device_id,
            issuer_sequence,
            final_accepted_sequence,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CausalRelation {
    Same,
    Before,
    After,
    Concurrent,
}

pub fn causal_relation(left: &CausalStamp, right: &CausalStamp) -> Result<CausalRelation> {
    if left.operation_id == right.operation_id {
        if left.digest == right.digest {
            return Ok(CausalRelation::Same);
        }
        return Err(Error::new(
            ChurStatus::AuthenticationFailed,
            "operation identifier names different signed records",
        ));
    }
    if left.identity_vault_id == right.identity_vault_id && left.device_id == right.device_id {
        if left.device_sequence == right.device_sequence {
            return Err(Error::new(
                ChurStatus::SyncChainFork,
                "one device sequence has two operations",
            ));
        }
        return Ok(if left.device_sequence < right.device_sequence {
            CausalRelation::Before
        } else {
            CausalRelation::After
        });
    }
    if left.digest == right.digest {
        return Err(Error::new(
            ChurStatus::AuthenticationFailed,
            "distinct operations have the same operation digest",
        ));
    }
    let left_after = left.observes(
        &right.identity_vault_id,
        &right.device_id,
        right.device_sequence,
    );
    let right_after = right.observes(
        &left.identity_vault_id,
        &left.device_id,
        left.device_sequence,
    );
    match (left_after, right_after) {
        (false, false) => Ok(CausalRelation::Concurrent),
        (true, false) => Ok(CausalRelation::After),
        (false, true) => Ok(CausalRelation::Before),
        (true, true) => Err(Error::new(
            ChurStatus::AuthenticationFailed,
            "accepted operation positions contain a causal cycle",
        )),
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MergeOutcome {
    Applied,
    Duplicate,
    Obsolete,
    PendingCause,
}

#[derive(Clone)]
struct ScalarVersion<T> {
    stamp: CausalStamp,
    value: T,
}

#[derive(Clone)]
pub struct ScalarRegister<T> {
    versions: Vec<ScalarVersion<T>>,
}

impl<T> ScalarRegister<T> {
    #[must_use]
    pub const fn new() -> Self {
        Self {
            versions: Vec::new(),
        }
    }

    pub fn apply(&mut self, stamp: CausalStamp, value: T) -> Result<MergeOutcome> {
        let mut relations = Vec::with_capacity(self.versions.len());
        for version in &self.versions {
            let relation = causal_relation(&version.stamp, &stamp)?;
            if relation == CausalRelation::Same {
                return Ok(MergeOutcome::Duplicate);
            }
            if relation == CausalRelation::After {
                return Ok(MergeOutcome::Obsolete);
            }
            relations.push(relation);
        }
        let mut index = 0usize;
        self.versions.retain(|_| {
            let keep = relations[index] != CausalRelation::Before;
            index += 1;
            keep
        });
        self.versions.push(ScalarVersion { stamp, value });
        Ok(MergeOutcome::Applied)
    }

    #[must_use]
    pub fn displayed(&self) -> Option<&T> {
        self.versions
            .iter()
            .max_by_key(|version| version.stamp.digest)
            .map(|version| &version.value)
    }

    #[must_use]
    pub fn conflict_count(&self) -> usize {
        self.versions.len()
    }
}

impl<T> Default for ScalarRegister<T> {
    fn default() -> Self {
        Self::new()
    }
}

#[derive(Clone)]
struct Tombstone {
    operation_id: Id,
    authored_at_ms: u64,
}

#[derive(Clone)]
struct RestoredGeneration {
    generation: u64,
    tombstone_id: Id,
    delete_stamps: Vec<CausalStamp>,
}

#[derive(Clone)]
pub struct ObjectLifecycle {
    created: CausalStamp,
    purged: bool,
    generation: u64,
    activations: Vec<CausalStamp>,
    tombstones: ScalarRegister<Tombstone>,
    last_restore: Option<RestoredGeneration>,
}

impl ObjectLifecycle {
    pub fn new(generation: u64, created: CausalStamp) -> Result<Self> {
        if generation == 0 || generation == u64::MAX {
            return Err(Error::new(
                ChurStatus::NonCanonicalEncoding,
                "object generation is zero or has no successor",
            ));
        }
        Ok(Self {
            generation,
            created: created.clone(),
            purged: false,
            activations: vec![created],
            tombstones: ScalarRegister::new(),
            last_restore: None,
        })
    }

    pub fn delete(
        &mut self,
        generation: u64,
        authored_at_ms: u64,
        stamp: CausalStamp,
    ) -> Result<MergeOutcome> {
        if self.purged {
            return Ok(MergeOutcome::Obsolete);
        }
        if generation < self.generation {
            return Ok(MergeOutcome::Obsolete);
        }
        if generation > self.generation {
            return Ok(MergeOutcome::PendingCause);
        }
        let observes_activation = self
            .activations
            .iter()
            .try_fold(false, |observes, active| {
                Ok::<_, Error>(
                    observes || causal_relation(active, &stamp)? == CausalRelation::Before,
                )
            })?;
        if !observes_activation {
            return Err(Error::new(
                ChurStatus::AuthenticationFailed,
                "delete does not observe the object generation it removes",
            ));
        }
        let operation_id = *stamp.operation_id();
        self.tombstones.apply(
            stamp,
            Tombstone {
                operation_id,
                authored_at_ms,
            },
        )
    }

    pub fn restore(
        &mut self,
        tombstone_id: &Id,
        new_generation: u64,
        stamp: CausalStamp,
    ) -> Result<MergeOutcome> {
        if self.purged {
            return Ok(MergeOutcome::Obsolete);
        }
        if new_generation < self.generation {
            return Ok(MergeOutcome::Obsolete);
        }
        if new_generation == self.generation {
            return self.apply_concurrent_restore(tombstone_id, &stamp);
        }
        if self.generation.checked_add(1) != Some(new_generation)
            || !self
                .tombstones
                .versions
                .iter()
                .any(|version| version.stamp.operation_id() == tombstone_id)
        {
            return Ok(MergeOutcome::PendingCause);
        }
        let named_delete = self
            .tombstones
            .versions
            .iter()
            .find(|version| version.stamp.operation_id() == tombstone_id)
            .ok_or_else(|| Error::new(ChurStatus::InternalFailure, "named delete disappeared"))?;
        if causal_relation(&named_delete.stamp, &stamp)? != CausalRelation::Before {
            return Err(Error::new(
                ChurStatus::AuthenticationFailed,
                "restore does not causally observe its tombstone",
            ));
        }
        let delete_stamps = self
            .tombstones
            .versions
            .iter()
            .map(|version| version.stamp.clone())
            .collect::<Vec<_>>();
        self.tombstones.versions.clear();
        self.generation = new_generation;
        self.activations.clear();
        self.activations.push(stamp);
        self.last_restore = Some(RestoredGeneration {
            generation: new_generation,
            tombstone_id: *tombstone_id,
            delete_stamps,
        });
        Ok(MergeOutcome::Applied)
    }

    #[must_use]
    pub const fn generation(&self) -> u64 {
        self.generation
    }

    #[must_use]
    pub fn is_visible(&self) -> bool {
        !self.purged && self.tombstones.versions.is_empty()
    }

    #[must_use]
    pub const fn is_purged(&self) -> bool {
        self.purged
    }

    pub fn purge(&mut self, generation: u64, stamp: CausalStamp) -> Result<MergeOutcome> {
        if generation > self.generation {
            return Ok(MergeOutcome::PendingCause);
        }
        if causal_relation(&self.created, &stamp)? != CausalRelation::Before {
            return Err(Error::new(
                ChurStatus::AuthenticationFailed,
                "permanent deletion does not observe object creation",
            ));
        }
        self.purged = true;
        Ok(MergeOutcome::Applied)
    }

    #[must_use]
    pub fn tombstone_id(&self) -> Option<&Id> {
        self.selected_tombstone()
            .map(|tombstone| &tombstone.operation_id)
    }

    #[must_use]
    pub fn eligible_for_gc(
        &self,
        now_ms: u64,
        active_devices: &[Id],
        latest_operations: &BTreeMap<Id, CausalStamp>,
        checkpoint_covers_state: bool,
    ) -> bool {
        if self.tombstones.versions.is_empty() {
            return false;
        }
        checkpoint_covers_state
            && self.tombstones.versions.iter().all(|version| {
                tombstone_retention_elapsed(
                    &version.stamp,
                    version.value.authored_at_ms,
                    now_ms,
                    active_devices,
                    latest_operations,
                )
            })
    }

    fn selected_tombstone(&self) -> Option<&Tombstone> {
        self.tombstones
            .versions
            .iter()
            .max_by_key(|version| version.stamp.digest)
            .map(|version| &version.value)
    }

    fn apply_concurrent_restore(
        &mut self,
        tombstone_id: &Id,
        stamp: &CausalStamp,
    ) -> Result<MergeOutcome> {
        let Some(last) = &self.last_restore else {
            return Ok(MergeOutcome::Obsolete);
        };
        if last.generation != self.generation || &last.tombstone_id != tombstone_id {
            return Ok(MergeOutcome::Obsolete);
        }
        if !observes_all_deletes(stamp, &last.delete_stamps)? {
            return Ok(MergeOutcome::Obsolete);
        }
        for active in &self.activations {
            match causal_relation(active, stamp)? {
                CausalRelation::Same => return Ok(MergeOutcome::Duplicate),
                CausalRelation::After => return Ok(MergeOutcome::Obsolete),
                CausalRelation::Before | CausalRelation::Concurrent => {}
            }
        }
        self.activations.push(stamp.clone());
        Ok(MergeOutcome::Applied)
    }
}

fn observes_all_deletes(restore: &CausalStamp, deletes: &[CausalStamp]) -> Result<bool> {
    deletes.iter().try_fold(true, |all, delete| {
        Ok::<_, Error>(all && causal_relation(delete, restore)? == CausalRelation::Before)
    })
}

fn tombstone_retention_elapsed(
    tombstone: &CausalStamp,
    authored_at_ms: u64,
    now_ms: u64,
    active_devices: &[Id],
    latest_operations: &BTreeMap<Id, CausalStamp>,
) -> bool {
    const DAY_MS: u64 = 86_400_000;
    let age = now_ms.saturating_sub(authored_at_ms);
    if age >= 180 * DAY_MS {
        return true;
    }
    age >= 30 * DAY_MS
        && active_devices.iter().all(|device_id| {
            latest_operations.get(device_id).is_some_and(|latest| {
                latest.observes(
                    &tombstone.identity_vault_id,
                    tombstone.device_id(),
                    tombstone.device_sequence(),
                )
            })
        })
}

#[derive(Clone)]
pub struct ObservedRemoveSet<E> {
    adds: BTreeMap<E, BTreeMap<Id, CausalStamp>>,
    removals: BTreeMap<E, BTreeSet<Id>>,
    applied: BTreeMap<Id, Commitment>,
}

impl<E: Clone + Ord> ObservedRemoveSet<E> {
    #[must_use]
    pub const fn new() -> Self {
        Self {
            adds: BTreeMap::new(),
            removals: BTreeMap::new(),
            applied: BTreeMap::new(),
        }
    }

    pub fn add(&mut self, element: E, stamp: CausalStamp) -> Result<MergeOutcome> {
        if let Some(outcome) = self.duplicate_or_reuse(&stamp)? {
            return Ok(outcome);
        }
        let token = *stamp.operation_id();
        self.applied.insert(token, *stamp.digest());
        self.adds
            .entry(element.clone())
            .or_default()
            .insert(token, stamp);
        Ok(
            if self
                .removals
                .get(&element)
                .is_some_and(|tokens| tokens.contains(&token))
            {
                MergeOutcome::Obsolete
            } else {
                MergeOutcome::Applied
            },
        )
    }

    pub fn remove(
        &mut self,
        element: E,
        stamp: CausalStamp,
        removed_tokens: &[Id],
    ) -> Result<MergeOutcome> {
        if let Some(outcome) = self.duplicate_or_reuse(&stamp)? {
            return Ok(outcome);
        }
        if removed_tokens.is_empty() {
            self.applied.insert(*stamp.operation_id(), *stamp.digest());
            return Ok(MergeOutcome::Applied);
        }
        let Some(adds) = self.adds.get(&element) else {
            return Ok(MergeOutcome::PendingCause);
        };
        for token in removed_tokens {
            let Some(add) = adds.get(token) else {
                return Ok(MergeOutcome::PendingCause);
            };
            ensure_observed_remove(add, &stamp)?;
        }
        self.applied.insert(*stamp.operation_id(), *stamp.digest());
        self.removals
            .entry(element)
            .or_default()
            .extend(removed_tokens.iter().copied());
        Ok(MergeOutcome::Applied)
    }

    #[must_use]
    pub fn contains(&self, element: &E) -> bool {
        self.adds.get(element).is_some_and(|adds| {
            adds.keys().any(|token| {
                self.removals
                    .get(element)
                    .is_none_or(|removals| !removals.contains(token))
            })
        })
    }

    pub fn elements(&self) -> impl Iterator<Item = &E> {
        self.adds.keys().filter(|element| self.contains(element))
    }

    #[must_use]
    pub fn add_tokens(&self, element: &E) -> Vec<Id> {
        self.adds.get(element).map_or_else(Vec::new, |adds| {
            adds.keys()
                .filter(|token| {
                    self.removals
                        .get(element)
                        .is_none_or(|removals| !removals.contains(token))
                })
                .copied()
                .collect()
        })
    }

    fn duplicate_or_reuse(&self, stamp: &CausalStamp) -> Result<Option<MergeOutcome>> {
        let Some(digest) = self.applied.get(stamp.operation_id()) else {
            return Ok(None);
        };
        if digest == stamp.digest() {
            return Ok(Some(MergeOutcome::Duplicate));
        }
        Err(Error::new(
            ChurStatus::AuthenticationFailed,
            "operation identifier was reused in observed-remove state",
        ))
    }
}

fn ensure_observed_remove(add: &CausalStamp, remove: &CausalStamp) -> Result<()> {
    if causal_relation(add, remove)? == CausalRelation::Before {
        return Ok(());
    }
    Err(Error::new(
        ChurStatus::AuthenticationFailed,
        "remove names an add token it did not causally observe",
    ))
}

impl<E: Clone + Ord> Default for ObservedRemoveSet<E> {
    fn default() -> Self {
        Self::new()
    }
}
