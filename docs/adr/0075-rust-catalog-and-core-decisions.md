# ADR-0075: Rust catalog and core decisions moved from code comments

- **Status:** Accepted
- **Date:** 2026-12-04
- **Decision owners:** @po4yka
- **Related:** [`0074-code-carries-no-comments.md`](0074-code-carries-no-comments.md)

## Context

[ADR-0074](0074-code-carries-no-comments.md) removed every source comment. A review classified each comment group, and 90 groups in this area recorded a decision that no ADR or specification under `docs/` stated. This record keeps those decisions. Each entry links to the line that held the comment at commit `728b73d6`. Decisions that an existing document already stated are not repeated here.

## Decision

The decisions below are accepted as they stood in the code. A later change to one of them updates its entry here, or moves it into the specification that owns the subject.

### Backup identity

- Backup identity preparation runs only on a disposable catalog copy and replaces all private identity rows with one recovery-only envelope plus a sealed checkpoint over current heads. The live catalog must never lose its ordinary signer, and a restored device must not sign as the original. ([`rust/crates/chur-catalog/src/sync_keys.rs:144`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sync_keys.rs#L144))

### Catalog db cipher

- The key is applied before any other statement and a wrong key surfaces as AuthenticationFailed. SQLCipher detects a wrong key only at the first page read; the file is not corrupt. ([`rust/crates/chur-catalog/src/db.rs:153`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/db.rs#L153))
- Key validity is checked by reading the schema, which works on an empty new database. SQLCipher does not verify the key when the pragma is set. ([`rust/crates/chur-catalog/src/db.rs:203`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/db.rs#L203))
- A blocked TRUNCATE checkpoint is read from the result row; in-memory catalogs report -1 sizes. SQLite does not raise an SQL error for a blocked truncate. ([`rust/crates/chur-catalog/src/db.rs:298`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/db.rs#L298))
- The raw-key pragma string is returned in Zeroizing. It is the key in a second encoding and a String cannot be overwritten after reallocation. ([`rust/crates/chur-catalog/src/db.rs:88`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/db.rs#L88))
- Hex encoding of the key is done without a formatter. A formatter would leave intermediate allocations that hold a copy of the key. ([`rust/crates/chur-catalog/src/db.rs:97`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/db.rs#L97))

### Catalog labels

- Labels reject empty, over-length and control-byte values. Labels reach platform text views and the FTS5 tokenizer. ([`rust/crates/chur-catalog/src/model.rs:408`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/model.rs#L408))

### Catalog query

- A kinds bitmask bit above the allocated range selects nothing and is not an error. A newer caller can ask a v1 build for a class it lacks. ([`rust/crates/chur-catalog/src/query.rs:229`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/query.rs#L229))

### Catalog schema migrations

- Old accepted streams are backfilled into the object-operation index after unlock. Their collection keys are available only then. ([`rust/crates/chur-catalog/src/schema.rs:1387`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/schema.rs#L1387))
- The v6 object-operation index leaves existing streams unindexed until their records are decrypted and checked after unlock; new streams start ready. Collection keys are not available during migration. ([`rust/crates/chur-catalog/src/schema.rs:617`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/schema.rs#L617))
- The v15 migration invalidates old approval payloads and removes obsolete network enrollment state. Old approval payloads cannot be trusted under the new pairing model. ([`rust/crates/chur-catalog/src/schema.rs:882`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/schema.rs#L882))

### Content index

- Clearing content text rebuilds metadata search in one transaction and truncates the WAL before reporting success. Old WAL pages would otherwise keep removed text on disk. ([`rust/crates/chur-catalog/src/content_index.rs:157`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/content_index.rs#L157))
- Content text is committed only for the current active original, so a metadata edit keeps text and an original replacement cannot accept stale OCR. Stale text from a replaced original must never enter search. ([`rust/crates/chur-catalog/src/content_index.rs:74`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/content_index.rs#L74))

### Core crate scope

- Chur core domain types. This crate owns the stable error taxonomy, the v1 parser limits, and the opaque identifier every other crate encodes. It deliberately holds no cryptographic or storage logic: a crate that parses bytes needs the limits before it needs a cipher, and a crate that returns an error needs the code registry without depending on either. Normative sources: - `docs/ERROR_MODEL.md` (stable error codes, retry policy, redaction) - `docs/adr/0020-set-the-v1-parser-limits.md` (limits and where they live) - `docs/format/CANONICAL_ENCODING_V1.md` §8 (identifiers) - `docs/security/SECURITY_INVARIANTS.md` (SEC-028, SEC-032) The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`rust/crates/chur-core/src/lib.rs:1`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-core/src/lib.rs#L1))

### Device pairing

- Inherited local objects are published before the new device's checkpoint. Otherwise the new source replica could author a second creation for the same object ID. ([`rust/crates/chur-catalog/src/device_pairing.rs:328`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/device_pairing.rs#L328))
- A revoked device's signed cutoff pins its history, and an approver checkpoint need not name it. An approver may revoke a device that a stale restored membership still lists. ([`rust/crates/chur-catalog/src/device_pairing.rs:526`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/device_pairing.rs#L526))
- The checkpoint of a restored recovery-only signer is treated as remote evidence once approval starts. Ownership of the old checkpoint must not block newer signed evidence. ([`rust/crates/chur-catalog/src/device_pairing.rs:550`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/device_pairing.rs#L550))
- A restored recovery-only device with a verified pending approval signs as its approved identity and trusts the newer of its local membership and the approval authority. An ordinary device trusts only its own membership. ([`rust/crates/chur-catalog/src/device_pairing.rs:579`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/device_pairing.rs#L579))
- Peer device status is re-verified before each served or accepted frame. A device can be revoked after the handshake while the session credential keeps the old key list. ([`rust/crates/chur-catalog/src/device_pairing.rs:639`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/device_pairing.rs#L639))
- The trusted membership is the newer of local membership and the approval authority; an older authority never overrides local state. A device revoked later must not become trusted again. ([`rust/crates/chur-catalog/src/device_pairing.rs:677`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/device_pairing.rs#L677))
- Recovery and pending copies are removed in the same catalog transaction as the first ordinary operation of the new identity. The device must never hold both identities in a state that can sign. ([`rust/crates/chur-catalog/src/device_pairing.rs:704`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/device_pairing.rs#L704))

### Durable directory sync

- Directory sync is required after rename, create and remove; only EINVAL, ENOTSUP and EOPNOTSUPP are ignored. A rename is atomic but not durable until the directory is synced; those errors mean the platform cannot sync a directory and no retry helps. ([`rust/crates/chur-catalog/src/paths.rs:247`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/paths.rs#L247))

### Id format

- A 16-byte opaque identifier. The type refuses the all-zero value at construction, so a record that holds an [`Id`] cannot carry the reserved invalid identifier. [`fmt::Debug`] deliberately prints no bytes. `DEVELOPMENT.md` forbids logging a stable private object identifier, and a derived `Debug` would put one in every panic message and every log line that formats a record. Use [`Id::to_hex`] where a rendering is intended. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`rust/crates/chur-core/src/id.rs:13`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-core/src/id.rs#L13))

### Import journal

- A derivative import reuses its object's key and writes no key envelope. The journal tracks only the activation of the new container. ([`rust/crates/chur-catalog/src/journal.rs:173`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/journal.rs#L173))

### Note attachments

- The attachment size predicate runs inside SQLite before the BLOB returns. An archive with removed CHECK constraints must not cause an oversized Rust allocation. ([`rust/crates/chur-catalog/src/note_attachments.rs:164`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/note_attachments.rs#L164))
- Export reserves the worst-case escaped size before writing plaintext. Buffer growth must not leave earlier plaintext copies in the allocator. ([`rust/crates/chur-catalog/src/note_attachments.rs:335`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/note_attachments.rs#L335))
- Attachment type sniffing uses a small allowlist; all other files stay opaque. Notes must not treat unknown files as executable or renderable content. ([`rust/crates/chur-catalog/src/note_attachments.rs:49`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/note_attachments.rs#L49))

### Note workspace

- Restore keeps the selected historical files alive in memory before retention can evict their metadata in the same transaction. Retention eviction would otherwise delete the files being restored. ([`rust/crates/chur-catalog/src/note_workspace.rs:323`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/note_workspace.rs#L323))

### Notes

- Legacy note text is never inferred as Markdown; format is persisted per note. Inference would change how stored text renders. ([`rust/crates/chur-catalog/src/notes.rs:11`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/notes.rs#L11))

### Object deletion

- One pending deletion cannot block unlock, synchronization, or another deletion. The engine checks that it can sign a deletion before it commits `DELETING`, and a sweep keeps a failed row for the next run. A recovery-only identity, a revoked local device, or a frozen local chain cannot sign, and a local erase without the signed purge would let a peer return the object.
- A foreign signed lifecycle purge never deletes custody rows of a pending object. A pending object has no objects row; its custody rows carry their own collection binding. ([`rust/crates/chur-catalog/src/deletion.rs:216`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/deletion.rs#L216))
- A recipient's purge removes only its local key copy and does not wait for remote authorization or epoch projections. Local key destruction needs no remote state. ([`rust/crates/chur-catalog/src/deletion.rs:270`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/deletion.rs#L270))
- A received own-vault purge does not republish a current-epoch prefix from the erased key. The source persisted the shared outbox event first and the receiving device no longer has the key. ([`rust/crates/chur-catalog/src/deletion.rs:279`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/deletion.rs#L279))

### Object key custody

- A deleted object never causes another key request, even if the server replays its creation log. Replay must not resurrect key custody for an erased object. ([`rust/crates/chur-catalog/src/object_grants.rs:20`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/object_grants.rs#L20))
- The issued-grant table is a public response cache and may be evicted. A retry can issue an equivalent grant, so eviction loses no custody. ([`rust/crates/chur-catalog/src/object_grants.rs:257`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/object_grants.rs#L257))
- Accepting a grant destroys the disposable private request key before success. A restart or duplicate grant does not need it, and keeping it would extend key exposure. ([`rust/crates/chur-catalog/src/object_grants.rs:281`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/object_grants.rs#L281))
- After a backup restore, unaccepted requests addressed to the old device are dropped and only a fresh request signed by the new ordinary identity is sent; ready envelopes stay. The old device identity is no longer valid for the vault. ([`rust/crates/chur-catalog/src/object_grants.rs:86`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/object_grants.rs#L86))

### Object reencryption

- A playback position is not carried to a re-encrypted copy. A position binds object generation and original revision, and the copy starts at generation 1. ([`rust/crates/chur-catalog/src/store.rs:383`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/store.rs#L383))

### Own sync

- Membership and authority checks run on every publish call, including a source-cache hit. A cache hit after revocation must not authorize publication. ([`rust/crates/chur-catalog/src/own_sync.rs:227`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/own_sync.rs#L227))
- Existing catalog album rows are durable intent for memberships whose media is not yet published; no membership operation precedes CreateObject. Peers reject a membership for an object they do not know. ([`rust/crates/chur-catalog/src/own_sync.rs:488`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/own_sync.rs#L488))
- Accepted creation history reserves an album identity even after a local subtree deletion. A retried desktop transfer must not revive a deleted album. ([`rust/crates/chur-catalog/src/own_sync.rs:737`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/own_sync.rs#L737))
- A received album membership is stored before it is visible; it becomes visible after ordinary media verification. Unverified media must not appear in an album. ([`rust/crates/chur-catalog/src/own_sync.rs:908`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/own_sync.rs#L908))
- Album deletion remains a local operation; a later rename must not recreate a locally removed album or subtree. A rename must not revive deleted data. ([`rust/crates/chur-catalog/src/sync_receive.rs:993`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sync_receive.rs#L993))

### Parser limits

- Catalog policy bounds, `docs/format/CATALOG_SCHEMA_V1.md` §21. These are catalog policy rather than encoded field widths, so raising one is a `catalog_format_version` change only when it changes a stored width. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`rust/crates/chur-core/src/limits.rs:169`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-core/src/limits.rs#L169))
- Exact length of an encoded page cursor, §16.2. It is the ordering key, a sort value and an object ID, plus the sort and scope the cursor was issued under, which is what makes a cursor carried into a different scope detectable rather than silently valid. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`rust/crates/chur-core/src/limits.rs:211`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-core/src/limits.rs#L211))
- Most text and blob bytes one exported row holds together, 32 MiB. The largest catalog value is an 8 MiB note attachment, so the bound leaves room for every row the schema admits and stops a forged stream from making one row of 64 columns hold 1 GiB. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`rust/crates/chur-core/src/limits.rs:256`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-core/src/limits.rs#L256))

### Receive queue

- After a batch is returned, its objects move behind undispatched objects and the batch's first item goes last. An abort on one download must not keep the same object at the head on every visit. ([`rust/crates/chur-catalog/src/receive_queue.rs:43`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/receive_queue.rs#L43))

### Shared object lifecycle

- A recipient copy is hidden in the same commit as its signed DeleteObject; RestoreObject becomes visible only after the full signed lifecycle is reconciled. Fail-closed hiding must not depend on a later step. ([`rust/crates/chur-catalog/src/sharing_log.rs:1198`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sharing_log.rs#L1198))
- A source tombstone is published before key erasure, and the durable outbox keeps it after the object row and ciphertext are collected. Recipients must learn of the deletion even after the source data is gone. ([`rust/crates/chur-catalog/src/sharing_publication.rs:393`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sharing_publication.rs#L393))
- Before signing a deletion, the key-free causal prefix is recreated in the current epoch stream. The epoch can change after the original publication. ([`rust/crates/chur-catalog/src/sharing_publication.rs:438`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sharing_publication.rs#L438))
- A new lifecycle event is checked against accepted history before the signed operation and the fail-closed hide become durable. An invalid event must not leave a hidden object. ([`rust/crates/chur-catalog/src/sharing_receive.rs:468`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sharing_receive.rs#L468))
- Restoring a shared object changes visibility only; the integrity verdict stays Unverified. Retained bytes have not been re-verified by a restore. ([`rust/crates/chur-catalog/src/sharing_receive.rs:620`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sharing_receive.rs#L620))
- Lifecycle operations are ordered by generation across participants. Collection records are stored per participant, not in global causal order. ([`rust/crates/chur-catalog/src/sharing_receive.rs:717`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sharing_receive.rs#L717))

### Sharing log

- The membership authorization verdict is read before the log is touched; keyless callers cannot report a refusal so the log rejects the record. The read-only verdict must not leave partial state. ([`rust/crates/chur-catalog/src/sharing_log.rs:326`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sharing_log.rs#L326))
- The log accepts an operation in place and every refusal restores it with the exact inverse; no whole-log clone runs per operation. Cloning the log per operation would cost too much. ([`rust/crates/chur-catalog/src/sharing_log.rs:334`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sharing_log.rs#L334))
- A member's equivocation freezes only that member's stream and the page continues; a forking source device fails the page. A member must not be able to stall a collection by forking. ([`rust/crates/chur-catalog/src/sharing_log.rs:432`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sharing_log.rs#L432))
- The validated chain cache is owned by CatalogDb, dropped on lock, and a failed body leaves no cached state. A committed prefix can be replayed next time. ([`rust/crates/chur-catalog/src/sharing_log.rs:623`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sharing_log.rs#L623))
- The v6 object index backfill rechecks the stored projection, payload, selector and object identity but does not claim new signature or causal-chain validation. Old rows were validated when accepted, and issuer evidence is unavailable offline. ([`rust/crates/chur-catalog/src/sharing_log.rs:766`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sharing_log.rs#L766))

### Sharing outbox

- At most 64 locally authored records are returned per call, tombstones included, and the host advances the cursor only after relay ACK. Records must not be lost between catalog and relay. ([`rust/crates/chur-catalog/src/sharing_log.rs:62`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sharing_log.rs#L62))

### Sharing receive

- A collection key that has not arrived fails the page so a retry can open the record. A missing key is local state, not the issuer's fault. ([`rust/crates/chur-catalog/src/sharing_receive.rs:157`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sharing_receive.rs#L157))
- With the key held, any failure opening a record is attributed to the issuer and authenticated as such. Opening depends only on the record bytes. ([`rust/crates/chur-catalog/src/sharing_receive.rs:161`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sharing_receive.rs#L161))
- A CommitObject may precede its CreateObject across issuers; the later create raises the projection revision and re-dirties the object. Operations from different issuers arrive in no fixed order. ([`rust/crates/chur-catalog/src/sharing_receive.rs:401`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sharing_receive.rs#L401))
- A projection failure of a lifecycle candidate is attributed to the candidate. Projection reads only these records and already projected stored ones. ([`rust/crates/chur-catalog/src/sharing_receive.rs:504`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sharing_receive.rs#L504))

### Sharing share acceptance

- Issuer operation logs are checked in memory, not mixed into the local identity-vault log; accepted sharing state and the wrapped key commit in one transaction. Foreign issuer history must not enter local state. ([`rust/crates/chur-catalog/src/sharing_service.rs:959`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sharing_service.rs#L959))

### Sharing share epoch

- A share seals the key of the epoch that the membership record and grant declare, loaded from that epoch's envelope, and fails closed if a rotation has not produced it. sharing::load may be one epoch ahead of the collections row during a rotation; sealing the old key under the new epoch would hand over a wrong key labeled current. ([`rust/crates/chur-catalog/src/sharing_service.rs:257`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sharing_service.rs#L257))

### Status registry

- The ABI value of a successful call, `CHUR_OK`. It is not a member of [`ChurStatus`]: success is the absence of an error, and giving it a variant would let a caller pass it where a failure is expected. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`rust/crates/chur-core/src/status.rs:30`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-core/src/status.rs#L30))
- The status an ABI value denotes. An unrecognized value, `CHUR_OK` and every negative value included, maps to [`ChurStatus::InternalFailure`]. A caller that receives an unknown code must never treat it as success, retryable, or benign, so this function fails closed rather than returning an option the caller might unwrap into a default. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`rust/crates/chur-core/src/status.rs:79`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-core/src/status.rs#L79))

### Sync engine

- A checkpoint's future floor alone does not confirm that this device received the peer's history. The floor is a claim by the peer. ([`rust/crates/chur-catalog/src/sync_engine.rs:81`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sync_engine.rs#L81))

### Sync log

- The operation log takes an operation in place and every refusal restores it with the exact inverse; check_inner runs all checks before any write. A whole-log clone per operation costs O(n^2). ([`rust/crates/chur-catalog/src/sync_log.rs:296`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sync_log.rs#L296))
- After a storage failure rolls back the transaction, the log is rebuilt from durable rows. An accepted record with no backing row must not stay in memory. ([`rust/crates/chur-catalog/src/sync_log.rs:361`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sync_log.rs#L361))
- After the rollback of a checkpoint accept, the log is reloaded and newer signed evidence is kept. Floor comparison can accept an older replay without raising a floor. ([`rust/crates/chur-catalog/src/sync_log.rs:431`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sync_log.rs#L431))

### Sync membership

- chur-sync-protocol is the only validator of membership records; the catalog replays and projects them in one transaction. One validator avoids divergent rules. ([`rust/crates/chur-catalog/src/sync_membership.rs:1`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sync_membership.rs#L1))
- A received revocation describes the issuer's accepted prefix, not the receiver's later local history. Projecting it as local history would pin the wrong branch. ([`rust/crates/chur-catalog/src/sync_membership.rs:399`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sync_membership.rs#L399))
- A sharing record is verified against local membership at the generation it was authored at. A sibling may since have accepted another enrollment or revocation. ([`rust/crates/chur-catalog/src/sync_membership.rs:80`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sync_membership.rs#L80))

### Sync receive

- Causal predecessors are restored before computing whether signed branches contain history excluded by a revocation. The check needs the full branch. ([`rust/crates/chur-catalog/src/sync_receive.rs:183`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sync_receive.rs#L183))
- A sharing record is checked against identity-vault membership at its authored generation, not the receiver's newer state. Checking against newer state returned AuthenticationFailed, which sync_engine treats as a verdict, so the author's chain stalled. ([`rust/crates/chur-catalog/src/sync_receive.rs:537`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sync_receive.rs#L537))
- The collection's sharing row is provisioned inside the accepting transaction and only after authorization verified the signature. Provisioning outside would leave an orphan row on failure, and nothing unauthenticated may reach the catalog. ([`rust/crates/chur-catalog/src/sync_receive.rs:566`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sync_receive.rs#L566))
- An operation with an unknown selector is authenticated at the outer identity before it is retained; only a decrypted, causally accepted operation advances a head. A selector can precede its root-domain declaration in a shuffled inbox. ([`rust/crates/chur-catalog/src/sync_receive.rs:706`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sync_receive.rs#L706))
- A sibling with no sharing rows accepts generation 1 as a beginning; any later generation is a gap that returns NotFound. sync_engine retains NotFound and drops other statuses. ([`rust/crates/chur-catalog/src/sync_receive.rs:824`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sync_receive.rs#L824))
- Content operations apply in place with state shared through a cell instead of cloned per operation. Cloning per operation is too costly. ([`rust/crates/chur-catalog/src/sync_receive.rs:889`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sync_receive.rs#L889))

### Sync rotation

- Every device rewraps its own object envelope with a fresh local nonce; the signed log commits to the key without carrying it. Key bytes must not travel in the log. ([`rust/crates/chur-catalog/src/sync_receive.rs:1147`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sync_receive.rs#L1147))
- The old envelope is deleted, not kept as superseded, in the transaction that commits its replacement; the WAL is truncated when the rotation completes. The removed member could hold the old epoch key; secure_delete overwrites cells and the TRUNCATE removes old frames. ([`rust/crates/chur-catalog/src/sync_rotation.rs:206`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sync_rotation.rs#L206))

### Sync staging

- A crash between install and eviction may leave one extra staged record but never discards an old record without its replacement. Install happens before eviction. ([`rust/crates/chur-catalog/src/sync_staging.rs:131`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/sync_staging.rs#L131))

### Trusted time

- Retention uses a catalog high-water mark that starts from the device clock and then advances only by monotonic time measured in an open catalog, at most one day per advance. A device clock jump must not trigger permanent erasure, and time between sessions is unproven. ([`rust/crates/chur-catalog/src/trusted_time.rs:1`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/trusted_time.rs#L1))

### Vault descriptor lock

- Candidate bytes read before credential work are bound to the locked file. A completed password change must not admit an old slot. ([`rust/crates/chur-catalog/src/vault.rs:149`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/vault.rs#L149))

### Vault directory claim

- The directory claim is taken after the vault directory exists and before anything is written into it, and held until the descriptor is installed or the work is removed. A concurrent orphan sweep that holds the claim first makes creation fail instead of deleting what it writes. ([`rust/crates/chur-catalog/src/paths.rs:146`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/paths.rs#L146))
- The creation claims are released only after the descriptor install. A sweep that then takes the claim reads a registry that names this directory. ([`rust/crates/chur-catalog/src/vault.rs:406`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/vault.rs#L406))
- Only a fresh directory with an empty regular `.preparing` file is eligible for an orphan sweep. Remove the marker and sync the directory before publication. Keep unmarked directories even if the registry is missing or empty. A crash between marker removal and publication can leave an unregistered directory for manual recovery.
- A creation holds its directory claim for its whole life. Another runtime's orphan sweep must leave it alone. ([`rust/crates/chur-catalog/src/vault.rs:80`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/vault.rs#L80))

### Vault restore

- A restored catalog is migrated before its descriptor is installed, with the unpublished descriptor updated to the target version. The restore namespace is not openable, so no installed MIGRATING descriptor is needed. ([`rust/crates/chur-catalog/src/vault.rs:1918`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/vault.rs#L1918))

### Vault slots

- A replacement descriptor's lock and authenticated state are retained before a directory durability error returns control. The session must not run unlocked with an old lock. ([`rust/crates/chur-catalog/src/vault.rs:1666`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/vault.rs#L1666))

### Vault unlock

- A malformed Keystore slot body is skipped. One bad slot must not stop device unlock for every other slot. ([`rust/crates/chur-catalog/src/vault.rs:700`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-catalog/src/vault.rs#L700))

## Alternatives considered

### One ADR for each decision

Rejected. It would add 90 files for decisions that are mostly local to one module. A section for each topic keeps related decisions together, and a decision that becomes important can still move into its own ADR.

## Consequences

- A reader finds the reason for a non-obvious line here, through the source link, and not next to the line.
- An entry can become stale in the same way that a comment could. A change to the code that an entry describes must update the entry.
