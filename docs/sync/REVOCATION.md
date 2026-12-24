# Revocation Semantics

> **Status:** Accepted normative policy; Phase 3 implements device revocation and Phase 4 owns sharing revocation

The types in §1 do not all ship together. Device revocation (§2), credential rotation, and refusal of peer sessions with a revoked device are required by Gate 5 in [`../assurance/RELEASE_GATES.md`](../assurance/RELEASE_GATES.md) and ship with Phase 3, because a vault that can enrol a second device can lose one. Member revocation, permission downgrade, collection-grant revocation, and multi-recipient rewrap are required by Gate 6 and ship with Phase 4.

Revocation prevents future authorized access and operation acceptance. It cannot force deletion of keys or plaintext already obtained by an authorized device or recipient.

## 1. Revocation types

- device revocation from an account/vault;
- user/member revocation from a collection;
- permission downgrade;
- collection grant revocation;
- recovery/credential rotation;
- compromised object/collection/root key response;
- refusal of peer sessions with a revoked device.

These have different scopes and must not share ambiguous UI language.

## 2. Device revocation

A signed membership operation removes the device. Clients then:

- record the accepted revocation point defined in [`DEVICE_IDENTITY.md`](DEVICE_IDENTITY.md) §9 in the `RevokeDevice` operation, so later operations may omit the device from `observed_heads` per [`OPERATION_LOG.md`](OPERATION_LOG.md) §4.4;
- reject every operation signed by it above the accepted revocation point, unconditionally and regardless of when the peer delivers it;
- stop issuing root/collection envelopes;
- keep the collection epochs. A device of the same vault holds the vault root key, and a new collection key is wrapped by that root key. Thus, a new epoch gives no protection from that device;
- refuse each peer session with the revoked device;
- preserve old signatures for historical verification;
- warn if forked unseen operations exist.

## 3. Collection member revocation

Forward-looking procedure:

1. authenticate membership change;
2. create `SecurityCollectionKey[epoch+1]`;
3. issue grants to remaining verified devices;
4. rewrap every object key of the collection to the new epoch, per §3.1. This includes an object in Trash, but not an object that an earlier rotation left at an older epoch. §3.2 replaces that object;
5. use new epoch for future objects/operations;
6. retire old key from active sessions after the rewrap of §3.1 completes;
7. retain enough historical context to verify old operations;
8. re-encrypt every rewrapped object under a fresh object key, per §3.2.

A rewrap keeps the object key. A removed member that opened an object before the revocation can open every container of that object until §3.2 replaces it.

### 3.1 Rewrap ownership, resumption, and completion

Rewrap is eager, and the device that signed the membership change owns it. Lazy rewrap was rejected: an object whose envelope is still under the old epoch stays readable by the member just removed, so a lazy policy is an exposure window whose length is a storage detail rather than a decision.

- step 2 takes effect immediately, so every object created after it is already under the new epoch and is never rewrapped;
- the owning device repeatedly selects the smallest active or trashed `object_id` with no authenticated envelope at the target epoch and commits its rewrapped envelope in one catalog transaction. There is no cursor: after interruption or concurrent work, the same indexed query finds the next real hole. [ADR-0047](../adr/0047-resume-rewrap-from-the-next-missing-envelope.md) supersedes the unsafe highest-completed cursor of ADR-0024;
- rewrap is idempotent per object. An envelope already at the target epoch is skipped, so a resumed, retried, or duplicated pass converges to the same result;
- the revocation is presented to the user as complete only when the walk reaches the end. Until then the interface states that rotation is in progress and that objects not yet rewrapped remain readable by the removed member;
- if the owning device has not finished within 24 hours of the accepted membership change according to this device's local accepted-at time, any other authorized device continues the same next-missing loop. The peer supplies no trusted timestamp. Two devices running concurrently are safe because a target-epoch envelope is verified and skipped per object;
- an envelope that cannot be rewrapped, because its object key is unavailable to the rewrapping device, is reported to the user and never silently skipped;
- the transaction that commits a rewrapped envelope deletes every earlier envelope of the object. It does not keep a superseded row. The transaction that completes the walk deletes any superseded row that an earlier version left in the collection, and the device then truncates the WAL. Each unlock repeats the truncation.

### 3.2 Re-encryption after a completed rotation

[ADR-0069](../adr/0069-re-encrypt-objects-after-revocation.md) records this policy and its cost.

- re-encryption is automatic. It starts after the walk of §3.1 completes and needs no user request;
- only the device that owns the rotation re-encrypts, and only objects of its own collection. A recipient of a shared collection does not re-encrypt; its source vault does. Two devices therefore never replace the same object;
- a candidate is an active or trashed object whose envelope is above generation 1, or under an earlier epoch. A rewrap advances the generation and an import starts at 1, and a trashed object is not rewrapped, so either shows a key that predates a rotation;
- each object is replaced by a new object with a fresh object key and a fresh `object_id`. The original is written again through the import writer, so the journal of [ADR-0012](../adr/0012-import-journal-durability-ordering.md) and the padding of [ADR-0066](../adr/0066-pad-object-containers-to-size-buckets.md) apply. The copy keeps every metadata revision, the import time, the favourite flag, the album memberships, the tags, the extracted text, the video resume position, the Trash state and deadline, and the display assets;
- the copy and its display assets activate in the catalog transaction that starts the deletion of the old object. The deletion then publishes a signed purge of the old identifier, destroys the old envelope, truncates the WAL, and unlinks the old containers. A crash at any point leaves either the old object or the complete copy with a deletion that the next unlock rolls forward;
- the work is an operation that the host starts after unlock, in the foreground, and that a lock cancels. It never runs inside an unlock, and it holds the session for one chunk or one catalog step at a time. The candidates come from catalog state, so there is no cursor to resume. The smallest objects come first; a cancelled copy restarts under new key material;
- an object that fails does not block the others. An original that does not authenticate is marked corrupt. Any other failure is retried after a backoff. While any object cannot be re-encrypted, Settings shows one neutral line;
- the copy is under the current epoch only, so the removed member receives no new object and no new revision under a key it held. Only originals travel between devices, and an original does not change after import; display assets stay on the device that made them;
- until the pass reaches an object, that object stays under its rewrapped key, and the interface must not state that the removed member has lost access to it.

Throughput and completion targets are in [`../assurance/PERFORMANCE_BUDGETS.md`](../assurance/PERFORMANCE_BUDGETS.md) §3.

## 4. Previously obtained data

A revoked party may retain:

- old collection/object keys;
- ciphertext copied before revocation;
- exported plaintext;
- screenshots or backups.

Chur must not claim retroactive deletion. Revocation protects new epochs/content and peer-mediated future access. After §3.2 replaces an object, a key that the revoked party kept opens no stored copy of it on the source device, but it still opens the ciphertext that party copied before.

## 5. Permission downgrade

Changing `MANAGE_MEMBERS` to `READ` affects operation authorization after accepted membership generation. It does not change decryption ability if the same collection key epoch remains shared. If content access must change, rotate epoch or split collections.

## 6. Compromise response

- object key compromised → re-encrypt object streams under new object key and envelopes;
- collection key compromised → new epoch, rewrap object keys, new grants;
- device identity key compromised → revoke/rotate device, investigate signed operations;
- root secret compromised → create new root and rewrap all domains, reassess every slot/backup/device;
- password compromised but root not otherwise exposed → replace password slot; old backups may remain vulnerable.

## 7. Offline/stale devices

A stale device may return with old keys and operations. It must first obtain and verify current membership.

Acceptance is decided by the revocation point of [`DEVICE_IDENTITY.md`](DEVICE_IDENTITY.md) §9, never by arrival time:

- `device_sequence` above `final_accepted_device_sequence`: rejected unconditionally. No later delivery, no peer claim, and no clock makes it acceptable;
- `device_sequence` equal to it with any other `operation_digest`: a fork under [`ROLLBACK_PROTECTION.md`](ROLLBACK_PROTECTION.md) §4;
- `device_sequence` at or below it: accepted only when the operation chains through `previous_operation_hash` to an operation of that device the receiver has already accepted, or is the first operation of that device, and when the chain running forward from it reaches `final_accepted_operation_digest`. The receiver tests the forward condition backwards, because the peer delivers one operation at a time: it starts at `final_accepted_operation_digest` and follows `previous_operation_hash` down through the operations of that device it already holds. Each step is named by the digest of the operation that carries it, so the walk stays on the pinned branch. A receiver that cannot obtain the intervening operations holds the operation as a gap and does not accept it. The point pins one branch, so a revoked device cannot substitute a pre-revocation history the issuer never saw;
- an accepted below-point operation then applies under the ordinary rules of [`CONFLICT_RESOLUTION.md`](CONFLICT_RESOLUTION.md), with no special reconciliation, because its causal position is signed in `observed_heads`.

A signed cutoff describes the issuer's accepted prefix. A relay can hold a concurrent operation above it; that operation is retained as signed history but is not returned by ordinary operation delivery. At cutoff zero the issuer's signed outer operation must not observe the target. A late revocation does not rewrite protected catalog history or checkpoints that this device authenticated before it received the revocation. Native catalog reconstruction verifies that retained history separately; this path is not exposed by FFI or used for untrusted operation or sharing-proof acceptance. Current membership still prevents the revoked device from signing through native APIs or issuing grants.

### 7.1 Active peers with concurrent history

An active device C can have accepted B's history before it learned that A revoked B at a lower point. C remains an authorized author. Its signed observation of B is a historical claim, not permission for B to author another operation. For C, require only `min(observed_B_sequence, signed_B_cutoff)` as a causal predecessor. A zero cutoff needs no B record. Operations authored by B above the cutoff remain rejected and are not projected.

For example, B's `DeviceReady` can reach C before A's zero cutoff. A new device D can accept C's independent object and later descendants without receiving B's no-op. C's checkpoint can retain its historical B head, but that head cannot create a floor above B's cutoff.

Content that depends on a rejected B operation may remain unavailable. Retain the authenticated C record, retry its private projection after related valid facts arrive, and report the unresolved count. Do not let that payload block C's unrelated objects, cursor, or downloads. Do not report the vault as fully up to date while accepted content is unresolved. A deferred terminal purge has no deletion effect until its content cause validates and custody removal commits. Revocation does not recover rejected B content or erase data that C already obtained.

## 8. Backups

Old backups may contain revoked slots/grants/keys. Revocation does not rewrite them. User guidance must explain replacing/destroying old backups when revocation of portable factors matters.

## 9. Crypto-erasure

Local key-envelope destruction can make local ciphertext inaccessible, but synced/recipient/backup copies remain outside guarantee. Peer deletion is best-effort reliability/privacy behavior, not cryptographic proof.

## 10. UI language

Use precise statements:

- “This device will not receive future updates.”
- “New collection keys will exclude this member.”
- “Previously downloaded items may remain accessible.”

Avoid “all copies deleted” or “access instantly erased everywhere.”

## 11. Tests

- revoked device operations before/after revocation point;
- epoch rotation and rewrap completion;
- no superseded envelope after a completed rewrap;
- re-encryption after a rotation: old object keys open no stored container, every original and its carried data reads back, peers receive the purge of each old identifier, a failing object does not block the others, and a cancellation or a kill at every step resumes;
- stale grant rejection;
- permission downgrade without key rotation;
- offline device return/fork;
- old backup restore warning/state;
- object/collection/root compromise drills;
- multi-device recipient partial revocation;
- no accidental loss for remaining members during rotation.
