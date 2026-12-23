#![allow(clippy::expect_used, clippy::panic)]

use chur_core::Id;
use chur_crypto::{Key, Nonce};
use std::collections::BTreeMap;

use chur_sync_protocol::convergence::{
    AcceptedRevocation, CausalRelation, CausalStamp, MergeOutcome, ObjectLifecycle,
    ObservedRemoveSet, ScalarRegister, causal_relation,
};
use chur_sync_protocol::operation::{DeviceSigningKey, ObservedHead, Operation};

fn id(byte: u8) -> Id {
    Id::new([byte; 16]).expect("identifier")
}

fn operation(
    key: &DeviceSigningKey,
    marker: u8,
    device: Id,
    sequence: u64,
    previous: [u8; 32],
    observed: Vec<ObservedHead>,
) -> Operation {
    Operation::seal(
        id(marker),
        id(1),
        device,
        sequence,
        previous,
        observed,
        id(9),
        &Key::new([8; 32]),
        Nonce::new([marker; 24]),
        &[marker],
    )
    .expect("operation")
    .sign(key)
}

#[test]
fn scalar_register_keeps_only_causal_maxima_and_uses_digest_for_concurrency() {
    let key_a = DeviceSigningKey::from_seed([2; 32]);
    let key_b = DeviceSigningKey::from_seed([3; 32]);
    let a1 = operation(&key_a, 4, id(2), 1, [0; 32], Vec::new());
    let b1 = operation(&key_b, 5, id(3), 1, [0; 32], Vec::new());
    let resolver = operation(
        &key_a,
        6,
        id(2),
        2,
        a1.digest(),
        vec![ObservedHead::new(id(3), 1)],
    );
    let mut register = ScalarRegister::new();

    assert!(
        register
            .apply(CausalStamp::from_operation(&b1), "b")
            .expect("b")
            == MergeOutcome::Applied
    );
    assert!(
        register
            .apply(CausalStamp::from_operation(&a1), "a")
            .expect("a")
            == MergeOutcome::Applied
    );
    assert_eq!(register.conflict_count(), 2);
    let expected = if a1.digest() > b1.digest() { "a" } else { "b" };
    assert_eq!(register.displayed(), Some(&expected));
    let mut reverse = ScalarRegister::new();
    reverse
        .apply(CausalStamp::from_operation(&a1), "a")
        .expect("a");
    reverse
        .apply(CausalStamp::from_operation(&b1), "b")
        .expect("b");
    assert_eq!(reverse.displayed(), register.displayed());
    assert_eq!(reverse.conflict_count(), register.conflict_count());

    assert!(
        register
            .apply(CausalStamp::from_operation(&resolver), "resolved")
            .expect("resolver")
            == MergeOutcome::Applied
    );
    assert_eq!(register.conflict_count(), 1);
    assert_eq!(register.displayed(), Some(&"resolved"));
    assert!(
        register
            .apply(CausalStamp::from_operation(&a1), "a")
            .expect("old replay")
            == MergeOutcome::Obsolete
    );
}

#[test]
fn observed_remove_set_converges_when_remove_and_concurrent_add_are_permuted() {
    let key_a = DeviceSigningKey::from_seed([2; 32]);
    let key_b = DeviceSigningKey::from_seed([3; 32]);
    let key_c = DeviceSigningKey::from_seed([4; 32]);
    let element = (id(20), id(21));
    let observed_add = operation(&key_a, 7, id(2), 1, [0; 32], Vec::new());
    let remove = operation(
        &key_b,
        8,
        id(3),
        1,
        [0; 32],
        vec![ObservedHead::new(id(2), 1)],
    );
    let concurrent_add = operation(&key_c, 9, id(4), 1, [0; 32], Vec::new());
    let removed = [*observed_add.operation_id()];
    let mut ordered = ObservedRemoveSet::new();
    ordered
        .add(element, CausalStamp::from_operation(&observed_add))
        .expect("add");
    ordered
        .remove(element, CausalStamp::from_operation(&remove), &removed)
        .expect("remove");
    ordered
        .add(element, CausalStamp::from_operation(&concurrent_add))
        .expect("concurrent add");
    let mut permuted = ObservedRemoveSet::new();
    assert!(
        permuted
            .remove(element, CausalStamp::from_operation(&remove), &removed)
            .expect("remove first")
            == MergeOutcome::PendingCause
    );
    permuted
        .add(element, CausalStamp::from_operation(&observed_add))
        .expect("late add");
    permuted
        .remove(element, CausalStamp::from_operation(&remove), &removed)
        .expect("retried remove");
    permuted
        .add(element, CausalStamp::from_operation(&concurrent_add))
        .expect("concurrent add");

    assert!(ordered.contains(&element));
    assert_eq!(ordered.add_tokens(&element), permuted.add_tokens(&element));
    assert_eq!(
        ordered.add_tokens(&element),
        vec![*concurrent_add.operation_id()]
    );
}

#[test]
fn remove_cannot_name_an_add_token_it_did_not_causally_observe() {
    let key_a = DeviceSigningKey::from_seed([2; 32]);
    let key_b = DeviceSigningKey::from_seed([3; 32]);
    let element = id(20);
    let add = operation(&key_a, 10, id(2), 1, [0; 32], Vec::new());
    let concurrent_remove = operation(&key_b, 11, id(3), 1, [0; 32], Vec::new());
    let removed = [*add.operation_id()];
    let mut set = ObservedRemoveSet::new();
    set.add(element, CausalStamp::from_operation(&add))
        .expect("add");

    assert!(
        set.remove(
            element,
            CausalStamp::from_operation(&concurrent_remove),
            &removed,
        )
        .is_err()
    );
    assert!(set.contains(&element));
}

#[test]
fn delete_restore_and_retention_follow_causality_not_delivery_time() {
    const DAY_MS: u64 = 86_400_000;
    let key_a = DeviceSigningKey::from_seed([2; 32]);
    let key_b = DeviceSigningKey::from_seed([3; 32]);
    let created = operation(&key_a, 12, id(2), 1, [0; 32], Vec::new());
    let deleted = operation(&key_a, 13, id(2), 2, created.digest(), Vec::new());
    let acknowledged = operation(
        &key_b,
        14,
        id(3),
        1,
        [0; 32],
        vec![ObservedHead::new(id(2), 2)],
    );
    let restored = operation(
        &key_b,
        15,
        id(3),
        2,
        acknowledged.digest(),
        vec![ObservedHead::new(id(2), 2)],
    );
    let authored_at = 1_700_000_000_000;
    let mut lifecycle =
        ObjectLifecycle::new(1, CausalStamp::from_operation(&created)).expect("lifecycle");

    lifecycle
        .delete(1, authored_at, CausalStamp::from_operation(&deleted))
        .expect("delete");
    assert!(!lifecycle.is_visible());
    assert_eq!(lifecycle.tombstone_id(), Some(deleted.operation_id()));
    let latest = [
        (id(2), CausalStamp::from_operation(&deleted)),
        (id(3), CausalStamp::from_operation(&acknowledged)),
    ]
    .into_iter()
    .collect();
    assert!(!lifecycle.eligible_for_gc(
        authored_at + (29 * DAY_MS),
        &[id(2), id(3)],
        &latest,
        true,
    ));
    assert!(
        lifecycle.eligible_for_gc(authored_at + (30 * DAY_MS), &[id(2), id(3)], &latest, true,)
    );
    assert!(!lifecycle.eligible_for_gc(
        authored_at + (180 * DAY_MS),
        &[id(2), id(3)],
        &latest,
        false,
    ));
    assert!(!lifecycle.eligible_for_gc(authored_at + (29 * DAY_MS), &[id(2)], &latest, true,));
    assert!(lifecycle.eligible_for_gc(authored_at + (30 * DAY_MS), &[id(2)], &latest, true,));
    assert!(!lifecycle.eligible_for_gc(authored_at + (180 * DAY_MS), &[id(2)], &latest, false,));

    lifecycle
        .restore(
            deleted.operation_id(),
            2,
            CausalStamp::from_operation(&restored),
        )
        .expect("restore");
    assert!(lifecycle.is_visible());
    assert_eq!(lifecycle.generation(), 2);
    assert!(
        lifecycle
            .delete(1, authored_at, CausalStamp::from_operation(&deleted),)
            .expect("stale delete")
            == MergeOutcome::Obsolete
    );
}

#[test]
fn restore_supersedes_the_tombstones_it_finds_and_both_orders_agree() {
    let key_a = DeviceSigningKey::from_seed([2; 32]);
    let key_b = DeviceSigningKey::from_seed([3; 32]);
    let key_c = DeviceSigningKey::from_seed([4; 32]);
    let created = operation(&key_a, 16, id(2), 1, [0; 32], Vec::new());
    let delete_a = operation(&key_a, 17, id(2), 2, created.digest(), Vec::new());
    let delete_b = operation(
        &key_b,
        18,
        id(3),
        1,
        [0; 32],
        vec![ObservedHead::new(id(2), 1)],
    );
    let restore = operation(
        &key_c,
        19,
        id(4),
        1,
        [0; 32],
        vec![ObservedHead::new(id(2), 2)],
    );
    let restore_stamp = CausalStamp::from_operation(&restore);
    let mut ordered =
        ObjectLifecycle::new(1, CausalStamp::from_operation(&created)).expect("lifecycle");
    ordered
        .delete(1, 1, CausalStamp::from_operation(&delete_a))
        .expect("delete a");
    ordered
        .delete(1, 1, CausalStamp::from_operation(&delete_b))
        .expect("delete b");
    assert!(
        ordered
            .restore(delete_a.operation_id(), 2, restore_stamp.clone())
            .expect("restore")
            == MergeOutcome::Applied
    );
    assert!(ordered.is_visible());
    assert_eq!(ordered.generation(), 2);

    let mut permuted =
        ObjectLifecycle::new(1, CausalStamp::from_operation(&created)).expect("lifecycle");
    permuted
        .delete(1, 1, CausalStamp::from_operation(&delete_a))
        .expect("delete a");
    permuted
        .restore(delete_a.operation_id(), 2, restore_stamp)
        .expect("restore first");
    assert!(
        permuted
            .delete(1, 1, CausalStamp::from_operation(&delete_b))
            .expect("late delete")
            == MergeOutcome::Obsolete
    );
    assert!(permuted.is_visible());
    assert_eq!(permuted.generation(), 2);

    let mut waiting =
        ObjectLifecycle::new(1, CausalStamp::from_operation(&created)).expect("lifecycle");
    assert!(
        waiting
            .restore(
                delete_a.operation_id(),
                2,
                CausalStamp::from_operation(&restore)
            )
            .expect("waiting restore")
            == MergeOutcome::PendingCause
    );
    assert!(
        waiting
            .restore(
                delete_a.operation_id(),
                3,
                CausalStamp::from_operation(&restore)
            )
            .expect("skipped generation")
            == MergeOutcome::PendingCause
    );
}

#[test]
fn permanent_purge_dominates_concurrent_and_future_restore_in_both_orders() {
    let key = DeviceSigningKey::from_seed([2; 32]);
    let created = operation(&key, 40, id(2), 1, [0; 32], vec![]);
    let deleted = operation(&key, 41, id(2), 2, created.digest(), vec![]);
    let restored = operation(&key, 42, id(2), 3, deleted.digest(), vec![]);
    let purged = operation(
        &key,
        43,
        id(3),
        1,
        [0; 32],
        vec![ObservedHead::new(id(2), 1)],
    );
    for purge_first in [true, false] {
        let mut state =
            ObjectLifecycle::new(1, CausalStamp::from_operation(&created)).expect("create");
        state
            .delete(1, 1, CausalStamp::from_operation(&deleted))
            .expect("recoverable delete");
        if purge_first {
            state
                .purge(1, CausalStamp::from_operation(&purged))
                .expect("purge");
        }
        state
            .restore(
                deleted.operation_id(),
                2,
                CausalStamp::from_operation(&restored),
            )
            .expect("restore");
        if !purge_first {
            state
                .purge(1, CausalStamp::from_operation(&purged))
                .expect("purge");
        }
        assert!(state.is_purged());
        assert!(!state.is_visible());
        assert_eq!(
            state
                .restore(
                    deleted.operation_id(),
                    2,
                    CausalStamp::from_operation(&restored)
                )
                .expect("future restore"),
            MergeOutcome::Obsolete
        );
    }
}

#[test]
fn an_observed_revocation_orders_the_revoked_chain_up_to_its_cutoff() {
    let key = DeviceSigningKey::from_seed([2; 32]);
    let stamp = |marker, device, sequence, observed| {
        CausalStamp::from_operation(&operation(
            &key,
            marker,
            id(device),
            sequence,
            if sequence == 1 { [0; 32] } else { [marker; 32] },
            observed,
        ))
    };
    let revocations = BTreeMap::from([
        (id(3), AcceptedRevocation::new(id(4), 5, 7)),
        (id(4), AcceptedRevocation::new(id(5), 2, 6)),
    ]);
    let relation = |sequence, mut later: CausalStamp| {
        let earlier = stamp(20, 3, sequence, Vec::new());
        later.observe_revocations(&revocations);
        causal_relation(&earlier, &later).expect("relation")
    };

    let direct = || stamp(21, 6, 1, vec![ObservedHead::new(id(4), 5)]);
    assert_eq!(relation(7, direct()), CausalRelation::Before);
    assert_eq!(relation(8, direct()), CausalRelation::Concurrent);
    let through_a_revoked_issuer = stamp(22, 6, 1, vec![ObservedHead::new(id(5), 2)]);
    assert_eq!(
        relation(7, through_a_revoked_issuer),
        CausalRelation::Before
    );
    let before_the_revocation = stamp(23, 6, 1, vec![ObservedHead::new(id(4), 4)]);
    assert_eq!(
        relation(7, before_the_revocation),
        CausalRelation::Concurrent
    );
}
