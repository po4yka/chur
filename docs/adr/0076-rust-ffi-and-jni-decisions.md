# ADR-0076: Rust FFI and JNI decisions moved from code comments

- **Status:** Accepted
- **Date:** 2026-12-04
- **Decision owners:** @po4yka
- **Related:** [`0074-code-carries-no-comments.md`](0074-code-carries-no-comments.md)

## Context

[ADR-0074](0074-code-carries-no-comments.md) removed every source comment. A review classified each comment group, and 28 groups in this area recorded a decision that no ADR or specification under `docs/` stated. This record keeps those decisions. Each entry links to the line that held the comment at commit `728b73d6`. Decisions that an existing document already stated are not repeated here.

## Decision

The decisions below are accepted as they stood in the code. A later change to one of them updates its entry here, or moves it into the specification that owns the subject.

### Android provider io

- Provider descriptors get exclusive I/O and flag access until the operation ends. The Android broker creates the native pipe. The code does not enter a provider callback while a native operation owns keys, and it classifies mounts from proc records. A duplicate shares file status flags, and even fstat can call the provider. ([`rust/crates/chur-ffi/src/provider_io.rs:181`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/provider_io.rs#L181), [`rust/crates/chur-ffi/src/provider_io.rs:21`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/provider_io.rs#L21), [`rust/crates/chur-ffi/src/provider_io.rs:49`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/provider_io.rs#L49))

### Cancel aware provider io

- Cancel-aware provider I/O reports cancellation with an error that is not ErrorKind::Interrupted. read_exact and write_all retry on Interrupted and would never stop. ([`rust/crates/chur-ffi/src/operation.rs:227`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/operation.rs#L227), [`rust/crates/chur-ffi/src/provider_io.rs:138`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/provider_io.rs#L138))

### Handle ownership teardown

- A handle names its owner. A lock or a runtime close invalidates only handles of that owner, walks ownership transitively, and signals every worker before any join. A closing flag stops a child from publishing after its owner drains. An invalidation that ignores ownership is correct only by accident. ([`rust/crates/chur-ffi/src/registry.rs:163`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/registry.rs#L163), [`rust/crates/chur-ffi/src/registry.rs:389`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/registry.rs#L389))

### Integrity scan cancellation

- The scan observes cancellation inside the per-object probe as well as between objects. One object of many gigabytes verifies for minutes. ([`rust/crates/chur-ffi/src/api.rs:1223`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/api.rs#L1223))

### Jni argument encoding

- A negative long means absent and a null identifier means every object. A boxed Long would allocate on every call, and a flag could be set inconsistently. ([`rust/crates/chur-jni/src/exports.rs:1216`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-jni/src/exports.rs#L1216), [`rust/crates/chur-jni/src/exports.rs:1294`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-jni/src/exports.rs#L1294))

### Jni fail closed

- JVM conversions fail closed with INVALID_INPUT on a null argument, a short array, or a non-direct buffer. A JVM argument can be null in ways a C caller cannot, and chur-ffi validates again as a second check. ([`rust/crates/chur-jni/src/convert.rs:1`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-jni/src/convert.rs#L1))

### Jni result transfer

- If the result handle cannot be written back, the new operation is closed. A failed transfer must not leave an unreachable running operation. ([`rust/crates/chur-jni/src/exports.rs:3883`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-jni/src/exports.rs#L3883))

### Lint group priority

- The clippy all group has priority -1 in the crate lint table. At equal priority rustc cannot order a lint group against its members and refuses to compile. ([`rust/crates/chur-ffi/Cargo.toml:40`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/Cargo.toml#L40))

### Peer device identity from transcript

- The peer device comes from the verified signed transcript and never from the caller body. A caller form that names a device must match the verified one. A caller must not claim another device identity. ([`rust/crates/chur-ffi/src/peer.rs:325`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/peer.rs#L325), [`rust/crates/chur-ffi/src/peer.rs:361`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/peer.rs#L361))

### Peer listen address

- The peer listener binds the literal interface address it is given and never all interfaces. A direct peer listener must not be reachable on interfaces the user did not choose. ([`rust/crates/chur-ffi/src/peer.rs:113`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/peer.rs#L113))

### Peer request vs transport errors

- A transport or authentication failure closes the peer connection. A request-level failure after authentication is returned and the connection stays open. The caller can answer a bad request with an error. ([`rust/crates/chur-ffi/src/peer.rs:77`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/peer.rs#L77))

### Plaintext staging teardown order

- SQLCipher is closed before the staging guard removes the encrypted staging files. Files must not be removed under an open database. ([`rust/crates/chur-ffi/src/external_archive.rs:418`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/external_archive.rs#L418))

### Publication cache admission

- The verification cache admits new results only while it is below its limit. A sequential library scan would otherwise evict every earlier result. ([`rust/crates/chur-ffi/src/sharing_publish.rs:214`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/sharing_publish.rs#L214))

### Publication cache revalidation

- A cache hit still rechecks protected catalog state and key availability. A cached public digest must not bypass deletion or a changed envelope. ([`rust/crates/chur-ffi/src/sharing_publish.rs:156`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/sharing_publish.rs#L156))

### Reader registration under lock

- A reader handle is published while the session lock is still held. A permanent deletion must not miss a reader between key opening and registration. ([`rust/crates/chur-ffi/src/api.rs:941`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/api.rs#L941))

### Reader revocation before erasure

- Object readers are revoked, with an in-flight read drained, before a permanent erasure can report success. A process-wide guard serializes key acquisition and reader publication with erasure. No reader may keep derived keys or cached plaintext of an erased object. ([`rust/crates/chur-ffi/src/registry.rs:411`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/registry.rs#L411), [`rust/crates/chur-ffi/src/registry.rs:447`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/registry.rs#L447))

### Reencryption display asset loss

- A display asset that cannot be read, or is above the size bound, is not copied and does not fail the object. The host shows the original. A derived asset can be rebuilt. ([`rust/crates/chur-ffi/src/reencrypt.rs:237`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/reencrypt.rs#L237))

### Reencryption journal scope

- Re-encryption abandons only the journal records of its own copy. A host import or display asset on the same session between chunks keeps its live record. ([`rust/crates/chur-ffi/src/reencrypt.rs:310`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/reencrypt.rs#L310))

### Sharing capacity before destructive accept

- Output capacity is checked before any destructive key acceptance. A refusal after the key was accepted would lose the response. ([`rust/crates/chur-ffi/src/sharing.rs:1114`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/sharing.rs#L1114))

### Sync download plan paging

- The ABI download plan is bounded and a whole vault can hold more objects. Activated rows leave the pending projection, so the next sync returns the next page without a cursor. This avoids a separate cursor. ([`rust/crates/chur-ffi/src/sharing.rs:698`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/sharing.rs#L698))

### Zeroized fixed capacity buffer

- The response buffer for index text is reserved at full capacity first and is zeroized on drop. A buffer that regrows would release a smaller copy of index text without a wipe. ([`rust/crates/chur-ffi/src/content_index.rs:104`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/rust/crates/chur-ffi/src/content_index.rs#L104))

## Alternatives considered

### One ADR for each decision

Rejected. It would add 28 files for decisions that are mostly local to one module. A section for each topic keeps related decisions together, and a decision that becomes important can still move into its own ADR.

## Consequences

- A reader finds the reason for a non-obvious line here, through the source link, and not next to the line.
- An entry can become stale in the same way that a comment could. A change to the code that an entry describes must update the entry.
