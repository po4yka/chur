# ADR-0077: Rust format, crypto, media, sync, and CLI decisions moved from code comments

- **Status:** Accepted
- **Date:** 2026-12-04
- **Decision owners:** @po4yka
- **Related:** [`0074-code-carries-no-comments.md`](0074-code-carries-no-comments.md)

## Context

[ADR-0074](0074-code-carries-no-comments.md) removed every source comment. A review classified each comment group, and 72 groups in this area recorded a decision that no ADR or specification under `docs/` stated. This record keeps those decisions. Each entry links to the line that held the comment at commit `728b73d6`. Decisions that an existing document already stated are not repeated here.

## Decision

The decisions below are accepted as they stood in the code. A later change to one of them updates its entry here, or moves it into the specification that owns the subject.

### Backup manifest aad

- The manifest AAD binds the vault and the backup version but not the backup identifier. A restore opens the manifest before it knows the backup id, which is inside the sealed plaintext and has no place in the public preamble; the id is checked afterwards against the final commit. ([`rust/crates/chur-format/src/backup.rs:583`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-format/src/backup.rs#L583))

### Backup restore durability

- Restore syncs every directory it created bottom-up before the descriptor install. A crash after the install must not find a descriptor whose containers or catalog have no directory entry. ([`rust/crates/chur-media/src/backup.rs:1646`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/backup.rs#L1646))

### Backup restore paths

- A claim keeps the orphan sweep of another runtime off the new vault directory until the install is complete. The sweep must not remove a directory that is still being installed. ([`rust/crates/chur-media/src/backup.rs:948`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/backup.rs#L948))

### Backup restore verification

- An extracted container is checked again on its own: length, manifest commitment, every chunk, and the final commit. The copy is a second read of the package, so the earlier check says nothing about it. ([`rust/crates/chur-media/src/backup.rs:1111`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/backup.rs#L1111))
- Restore authenticates the temporary descriptor with the package root and compares all fields before rename. The registry claim remains held through the directory sync. Rename publishes the identity. A subsequent sync error means durability is uncertain. Preserve the visible identity and its files for recovery. An unlock resolves a credential across the whole registry and returns the first identity that opens, and a concurrent creation can have installed one. ([`rust/crates/chur-media/src/backup.rs:1167`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/backup.rs#L1167))

### Backup snapshot

- Identity preparation changes a private copy of the catalog, never the live catalog. The live catalog must not change because of a backup. ([`rust/crates/chur-media/src/backup.rs:200`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/backup.rs#L200))
- The snapshot directory has a fixed name that is not a hexadecimal identifier. A snapshot left by a killed process can be found and removed, and the name cannot be read as a temporary container name. ([`rust/crates/chur-media/src/backup.rs:389`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/backup.rs#L389))
- A catalog snapshot that a killed backup left behind is removed at unlock, before the session becomes a handle. The snapshot is an encrypted copy of the whole catalog, and a kept copy holds rows that the user may delete later. Drop does not run in a killed process. ([`rust/crates/chur-media/src/backup.rs:397`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/backup.rs#L397))

### Bounded allocation

- Chunk-joining reads grow the output with arriving bytes and never allocate from a declared length. A forged length must not make the reader allocate more than the stream holds. ([`rust/crates/chur-format/src/catalog_export.rs:431`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-format/src/catalog_export.rs#L431))

### Cargo deny policy

- The version beside the path keeps the `wildcards = "deny"` rule of rust/deny.toml true for this graph too: a path-only requirement is a wildcard to it. These are workspace members carrying 0.1.0. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`rust/fuzz/Cargo.toml:21`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/fuzz/Cargo.toml#L21))

### Cli import metadata

- The CLI import uses the one refill loop in chur_media::import and passes Uninterrupted. The memory bound and the cancellation behavior then belong to that code and not to each caller. ([`rust/crates/chur-cli/src/vault.rs:217`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-cli/src/vault.rs#L217))

### Cli secret handling

- The vault password comes only from CHUR_PASSWORD or a password file and never from a command-line argument. An argument is visible in /proc, in shell history, and in ps output for every user. ([`rust/crates/chur-cli/src/main.rs:79`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-cli/src/main.rs#L79))
- A single trailing newline is trimmed from the password file. Editors and echo both leave one, and a user who typed the password into a file did not intend it. ([`rust/crates/chur-cli/src/vault.rs:44`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-cli/src/vault.rs#L44))

### Cli vault session

- Every vault command except create and status unlocks first, which also runs reconciliation and garbage collection as a device session does. The CLI must exercise the same recovery path as a device (OBJECT_CONTAINER_V1 §14.4, CATALOG_SCHEMA_V1 §14.1). ([`rust/crates/chur-cli/src/main.rs:289`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-cli/src/main.rs#L289))
- The CLI and FFI use the same media maintenance module to resume deletion, expire objects and notes, and checkpoint the catalog. The FFI holds the reader lifecycle guard and invalidates readers before erasure. A checkpoint failure reaches the caller even if the catalog mutation has committed.
- Unlock in the CLI runs the same startup work as the native unlock except the sync-staging sweep, and a failure locks the session before it returns. The sync-staging sweep belongs to the native sync surface, and the lock path must still clear scratch and close the catalog. ([`rust/crates/chur-cli/src/vault.rs:112`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-cli/src/vault.rs#L112))

### Container chunk size

- An unknown media class takes the smaller chunk size. A class that this build does not know has an unknown stream shape. ([`rust/crates/chur-media/src/import.rs:62`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/import.rs#L62))

### Container reader api

- The single-chunk read is crate-internal; external callers use read_range or verify_complete, which check the final commit first (guarded by a compile_fail doctest). Opening does not authenticate the final commit, so a lone chunk read cannot detect truncation. ([`rust/crates/chur-format/src/container.rs:1705`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-format/src/container.rs#L1705))

### Container v2 padding

- The writer pads a short final chunk itself, but later padding chunks are separate records written by the caller one index at a time. The import journal must reserve each padding chunk as it reserves an object chunk. ([`rust/crates/chur-format/src/container.rs:998`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-format/src/container.rs#L998))

### Descriptor verification order

- DescriptorAuthKey is stable for the life of the root secret and a new descriptor generation reuses it. The key derives from the root and vault id only. ([`rust/crates/chur-format/src/descriptor.rs:427`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-format/src/descriptor.rs#L427))

### Enum namespaces disjoint

- ObjectState shares no value with VaultState. A reader that confuses a vault with an object then fails and does not produce a plausible wrong answer. ([`rust/crates/chur-format/src/constants.rs:268`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-format/src/constants.rs#L268))

### Format status mapping

- Inside a backup package a reserved all-zero identifier is reported as VAULT_CORRUPT, not INVALID_INPUT. Id::new reports a bad caller argument, but in a package the same value is a malformed record. ([`rust/crates/chur-format/src/backup.rs:117`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-format/src/backup.rs#L117))
- Opening a package record maps the AEAD tag failure to VAULT_CORRUPT, and damaged-in-transit and sealed-for-another-identity are one status. OBJECT_CORRUPT names an object container, and a MAC failure cannot tell the two causes apart. ([`rust/crates/chur-format/src/backup.rs:613`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-format/src/backup.rs#L613))
- Catalog export stream shape failures are VAULT_CORRUPT, not caller errors. The stream is sealed by the holder of the vault root, so a shape the writer cannot produce is damage or forgery. ([`rust/crates/chur-format/src/catalog_export.rs:276`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-format/src/catalog_export.rs#L276))
- Inside a sealed container record a reserved all-zero identifier is OBJECT_CORRUPT, not INVALID_INPUT. Id::new reports a bad caller argument, but in a sealed record the same value is a malformed field. ([`rust/crates/chur-format/src/container.rs:49`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-format/src/container.rs#L49))
- Inside a descriptor a reserved all-zero identifier is VAULT_CORRUPT, not INVALID_INPUT. Id::new reports a bad caller argument, but in a descriptor the same value is a malformed field. ([`rust/crates/chur-format/src/descriptor.rs:45`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-format/src/descriptor.rs#L45))
- A reserved all-zero keychain_item_id in a slot body is INVALID_INPUT. The vector canonical-encoding-v1-all-zero-identifier pins that code, the key-slot specification names no other, and a slot body has no corrupt status of its own. ([`rust/crates/chur-format/src/slot.rs:946`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-format/src/slot.rs#L946))

### Import failure isolation

- A failure after the journal record opened kills that record alone. A caller that shares the session must not lose another live transaction. ([`rust/crates/chur-media/src/derived.rs:306`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/derived.rs#L306))

### Import reconciliation

- A record that is left open after a finished and activated stream is closed and not destroyed. The exact stream and container match proves that the activation completed, and only the record lingers. ([`rust/crates/chur-media/src/import.rs:821`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/import.rs#L821))

### Import single refill loop

- A source that a cancelled producer closed early is not activated as a complete original. A closed pipe can reach the host before its next cancel poll. ([`rust/crates/chur-media/src/import.rs:1016`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/import.rs#L1016))

### Import verification

- The sealed temporary view carries the length and does not query it. ReadAt::length cannot fail, and a file length can. ([`rust/crates/chur-media/src/import.rs:174`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/import.rs#L174))

### Integrity scan outcomes

- A scan of an intact original also checks the derivatives of the object. It deletes a damaged or missing derivative, because the original can make it again. The object stays ACTIVE. A derivative that the scan cannot read for another reason, such as an unknown version, stays in place and does not stop the scan.
- A backup that finds a damaged stream deletes the damaged derivatives and starts again one time, but only if it wrote no package bytes. A damaged original still stops the backup, because a package must not omit an object without a report.
- A read failure or a cancel is not a verdict and resets the state to not scanning. The storage layer failed or the caller stopped. ([`rust/crates/chur-media/src/integrity.rs:152`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/integrity.rs#L152))
- Only OBJECT_CORRUPT proves corruption. It is the only status that a v1 reader produces for a failed check on bytes that it read. ([`rust/crates/chur-media/src/integrity.rs:166`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/integrity.rs#L166))
- A cancelled scan checks the flag inside one object and leaves the row UNVERIFIED. A scan of a multi-gigabyte object runs for minutes, and VERIFYING would claim that a scan still runs. ([`rust/crates/chur-media/src/integrity.rs:48`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/integrity.rs#L48))

### Jpeg xl bounded decode

- Ancillary boxes never reach the decoder, including compressed metadata. They are not needed for pixels, and they can cause unbounded Brotli, XML, or Exif allocations. ([`rust/crates/chur-media/src/jpeg_xl.rs:188`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/jpeg_xl.rs#L188))
- The decoder retries initialization only when the buffered prefix has doubled. A retry on every event is quadratic for tiny boxes. ([`rust/crates/chur-media/src/jpeg_xl.rs:240`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/jpeg_xl.rs#L240))
- Declared ICC sizes are checked in the first 18 entropy symbols before the upstream decoder can allocate. A hostile source could declare a huge profile. ([`rust/crates/chur-media/src/jpeg_xl.rs:67`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/jpeg_xl.rs#L67))

### Live photo validation

- The header buffer is reserved in full and zeroized, and a regrowth that frees the old buffer without a wipe is avoided. Header bytes can be sensitive. ([`rust/crates/chur-media/src/live_photo.rs:100`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/live_photo.rs#L100))
- Errors of a non-bundle source are deferred until the final MIME type is known. After the bundle magic is present, malformed data stops the stream. The validator cannot know the type before the end of the source. ([`rust/crates/chur-media/src/live_photo.rs:18`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/live_photo.rs#L18))

### Lock poison recovery

- A poisoned Argon2id permit mutex is recovered, not propagated. The lock guards no data, only the right to allocate; propagating would turn one contained panic into a locked-out vault. ([`rust/crates/chur-crypto/src/password.rs:229`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-crypto/src/password.rs#L229))

### Peer session forward secrecy

- Peer session version 2 mixes a fresh X25519 shared secret into the invitation secret. Later disclosure of the invitation must not decrypt recorded traffic. ([`rust/crates/chur-crypto/src/peer.rs:1`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-crypto/src/peer.rs#L1))

### Peer transport framing

- Reads leave the bytes of the next frame in the socket. TCP can coalesce frames. ([`rust/crates/chur-media/src/peer_transport.rs:334`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/peer_transport.rs#L334))
- A full final frame survives FIN and a truncated frame fails at once. A close after the last frame is normal. ([`rust/crates/chur-media/src/peer_transport.rs:343`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/peer_transport.rs#L343))

### Peer transport lock latency

- A pump is bounded to 16 iterations. A pump must never hold a vault lock waiting for a peer. ([`rust/crates/chur-media/src/peer_transport.rs:311`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-media/src/peer_transport.rs#L311))

### Secret zeroization

- The Argon2 block array is owned by Chur code and wiped on drop, instead of using hash_password_into. hash_password_into frees its own array without a wipe, and with p=1 the final block determines the KEK. ([`rust/crates/chur-crypto/src/password.rs:189`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-crypto/src/password.rs#L189))
- The X25519 seed is generated in a wiped buffer and only the by-value constructor argument temporary is left unwiped. StaticSecret takes the bytes by value and wipes its own copy on drop; no named copy of the seed remains. ([`rust/crates/chur-crypto/src/peer.rs:25`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-crypto/src/peer.rs#L25))
- Copying a secret is a named duplicate method, not Clone, and copies into a value that already has the Drop wipe. A duplicate must be visible at the call site, and Secret::new(*other.expose()) makes an unnamed array that nothing wipes. ([`rust/crates/chur-crypto/src/secret.rs:113`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-crypto/src/secret.rs#L113))
- A decoded text value reuses the buffer as the string in place. The text exists once in memory, and that one copy is wiped on drop. ([`rust/crates/chur-format/src/catalog_export.rs:360`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-format/src/catalog_export.rs#L360))
- Range buffers are reserved to full size before plaintext enters them, and a refused reservation is a resource failure, not an abort. A vector that grew would free smaller buffers holding plaintext without a wipe. ([`rust/crates/chur-format/src/container.rs:2000`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-format/src/container.rs#L2000))
- Decrypted key bytes are copied directly into a Key, with no bare array between the AEAD buffer and the key. A bare array would stay on the stack without a wipe. ([`rust/crates/chur-format/src/envelope.rs:383`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-format/src/envelope.rs#L383))

### Sync checkpoint floors

- A checkpoint that the log already authenticated and retained stays an exact replay after a signed enrollment advances membership. It adds no floors or authority. Unknown older checkpoints still need the current membership. ([`rust/crates/chur-sync-protocol/src/operation_log.rs:420`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/operation_log.rs#L420))
- A checkpoint is checked in one pure pass that names every raised floor and every conflict before any state moves. A failed checkpoint changes nothing, so the durable layer can take the outcome in place and need not clone the whole log per checkpoint. ([`rust/crates/chur-sync-protocol/src/operation_log.rs:454`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/operation_log.rs#L454))
- The log keeps the latest checkpoint commitment and not the last one offered. Floors only move up, so a replayed older checkpoint must not replace a fresher commitment. A regressed commitment breaks fork reporting against the issuer. ([`rust/crates/chur-sync-protocol/src/operation_log.rs:469`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/operation_log.rs#L469))

### Sync collection authorization

- Failures of issuer authentication depend only on membership evidence or the signature, so a caller with fresher evidence can retry and succeed. The payload is not read at this step. ([`rust/crates/chur-sync-protocol/src/collection_membership.rs:655`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/collection_membership.rs#L655))
- An Err result is an authentication failure that evidence can change, and Forbidden depends only on the signed record and accepted permission, so a receiver may skip it for good. A receiver needs to separate retryable results from permanent ones. ([`rust/crates/chur-sync-protocol/src/collection_membership.rs:705`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/collection_membership.rs#L705))

### Sync collection log undo

- undo_accept exactly reverses the last commit of that operation, and the caller must not have persisted it. The durable layer accepts an operation before its catalog transaction. A commit only appends one record and one identifier and replaces one predecessor head, so the inverse is exact. ([`rust/crates/chur-sync-protocol/src/collection_operation_log.rs:196`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/collection_operation_log.rs#L196))

### Sync convergence

- An album that arrives from an old backup on two devices before either authored a sync record is merged by keeping both creation stamps. Both devices can hold the same logical album without a first sync record. ([`rust/crates/chur-sync-protocol/src/materialization.rs:228`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/materialization.rs#L228))
- Album creation is one shared initial value, so a duplicate initial snapshot never competes with an explicit rename. A rename must win over the implicit creation value. ([`rust/crates/chur-sync-protocol/src/materialization.rs:239`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/materialization.rs#L239))
- An unresolved or contradictory private effect must not invalidate the unrelated branch of its authenticated author. One bad payload must not block valid work from the same device. ([`rust/crates/chur-sync-protocol/src/materialization.rs:411`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/materialization.rs#L411))
- Materialization apply is atomic: an Err or PendingCause result leaves the state unchanged. Callers apply in place and never clone the whole state to roll back. ([`rust/crates/chur-sync-protocol/src/materialization.rs:94`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/materialization.rs#L94))

### Sync object key grants

- A fixed clamped scalar is used as a public probe to detect low-order X25519 public keys. It is not key material. Every low-order X25519 encoding gives the identity point with this scalar. ([`rust/crates/chur-sync-protocol/src/object_grant.rs:97`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/object_grant.rs#L97))

### Sync operation log atomicity

- Every check in check_inner precedes every write, and a conflict returns a bare SyncChainFork that a stateful caller turns into evidence with freeze. The durable layer can then accept an operation in place and undo its commit, and author can trial an operation without cloning the log. ([`rust/crates/chur-sync-protocol/src/operation_log.rs:779`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/operation_log.rs#L779))
- A commit only appends one accepted record, one operation identifier, and one head that replaces the predecessor the operation chains to. This shape makes undo_accept exact. ([`rust/crates/chur-sync-protocol/src/operation_log.rs:916`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/operation_log.rs#L916))
- undo_accept removes the accepted record and operation identifier by key and returns the head to the predecessor, for a gate refusal or a failed catalog transaction. The durable layer takes an operation in before its catalog transaction. ([`rust/crates/chur-sync-protocol/src/operation_log.rs:940`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/operation_log.rs#L940))

### Sync recipient key pinning

- A key rotation replaces a pin but does not upgrade trust on first use to user verification. A device identity rotation is not a user check of the new key. ([`rust/crates/chur-sync-protocol/src/collection_membership.rs:783`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/collection_membership.rs#L783))

### Sync revocation

- The revoked-link map is keyed by the digest of a record, which binds the sequence and the previous hash. A fabricated record describes only itself and enters no branch it does not belong to. ([`rust/crates/chur-sync-protocol/src/operation_log.rs:1007`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/operation_log.rs#L1007))
- Restore replay commits each prefix of an already-accepted chain of a revoked device, and the caller validates the final durable head. A restart then does not need the whole chain in memory. ([`rust/crates/chur-sync-protocol/src/operation_log.rs:192`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/operation_log.rs#L192))
- The pruned-revocation-cause check is used only after ordinary authentication, when a private content projection has a missing cause. The check must not replace authentication. ([`rust/crates/chur-sync-protocol/src/operation_log.rs:232`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/operation_log.rs#L232))
- An enrolled author can observe a device whose signed enrollment has not arrived yet, and that dependency has no authority. The observation must wait for the enrollment and not grant trust. ([`rust/crates/chur-sync-protocol/src/operation_log.rs:890`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/operation_log.rs#L890))
- A still-authorized signer can keep an observation made before it learned a revocation. The claim gives no authority to the revoked device and cannot require its forbidden future records. The author did not yet know about the revocation. ([`rust/crates/chur-sync-protocol/src/operation_log.rs:895`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/operation_log.rs#L895))

### Test vector backup

- A whole backup package is not a test vector. Only the structures the format defines itself are deterministic. The package carries a SQLCipher catalog with a random salt, so two runs give different bytes. ([`rust/crates/chur-cli/src/vectors.rs:1131`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-cli/src/vectors.rs#L1131))

### Test vector verification

- Reject vectors are run through the reader on every test run in addition to the generator check. Vector verify proves only that the generator still produces the recorded bytes. A format change can make a reader accept a frozen reject input. ([`rust/crates/chur-cli/tests/reject_vectors.rs:1`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-cli/tests/reject_vectors.rs#L1))

### Zeroize secret buffers

- The HPKE plaintext that holds the collection key is wrapped in Zeroizing so every drop path wipes it. The HPKE library returns it as a heap Vec, which would stay as unwiped freed memory on the copy-out and length-failure paths. ([`rust/crates/chur-sync-protocol/src/grant.rs:234`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-sync-protocol/src/grant.rs#L234))

## Alternatives considered

### One ADR for each decision

Rejected. It would add 72 files for decisions that are mostly local to one module. A section for each topic keeps related decisions together, and a decision that becomes important can still move into its own ADR.

## Consequences

- A reader finds the reason for a non-obvious line here, through the source link, and not next to the line.
- An entry can become stale in the same way that a comment could. A change to the code that an entry describes must update the entry.
