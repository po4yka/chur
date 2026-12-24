# Chur Roadmap

> **Status:** Proposed delivery plan; this document owns the phase definitions

Chur is developed in security-gated phases. Dates are intentionally omitted until implementation velocity and review capacity are known. Advancement depends on evidence, not feature count.

## Current status

**Local features and direct peer synchronization.** Synchronization is a direct foreground connection between enrolled devices of one vault, per [ADR-0065](docs/adr/0065-peer-only-sync-without-accounts.md). The canonical grant, membership, epoch, rewrap, and revocation primitives of Phase 4 remain in the native core, but the app has no collection-sharing flow. Gate 5 and Gate 6 are not approved: the independent protocol reviews and the physical-device interoperability proof are outstanding. Earlier device, review, deployment, and approval gaps remain open. The [current implementation inventory](docs/IMPLEMENTATION_STATUS.md) covers the local features; it is not a gate approval.

## Phase 0 — specification and repository foundation

### Scope

| Item | State |
| --- | --- |
| complete the normative documentation set | done |
| create architecture decision records | done; see the current [ADR index](docs/adr/README.md) |
| scaffold KMP/CMP and Rust workspaces | done. `:shared:app` is a Compose Multiplatform module holding the one screen Phase 0 owns, the ABI gate; the Notes public shell and every private screen are Phase 1 |
| pin toolchains and dependencies | done: `rust-toolchain.toml`, `gradle/libs.versions.toml`, a wrapper distribution SHA-256, `Cargo.lock`, and the four mobile Rust targets built and symbol-checked on every pull request |
| establish canonical encoding and byte-exact v1 formats | done |
| implement `chur-cli` foundations | done: vector generation and verification, container inspection, the two benchmarks, the ABI handshake |
| publish deterministic positive and negative vectors | done; the current manifest has 123 vectors. Historical phase records keep their original counts |
| add fuzzing, corruption, migration, and FFI harnesses | done: the current seventeen fuzz targets, a bitwise corruption sweep, a version-domain migration harness, a header-consistency harness, and a C ABI harness |
| land the continuous-integration workflow that enforces the release gates | done, [ADR-0031](docs/adr/0031-continuous-integration-owns-gate-enforcement.md) |
| prototype Android Keystore and iOS Keychain slots | done |
| benchmark candidate chunk sizes and Argon2id profiles | done on a workstation; a measurement on the [ADR-0017](docs/adr/0017-freeze-the-supported-device-set.md) device set is outstanding, and no candidate above the frozen floor is approved until then |

### Exit criteria

| Criterion | State |
| --- | --- |
| no unresolved circular key dependencies | met. The one circle the implementation found is recorded and broken: the manifest key and AAD bind fields sealed inside the manifest, so a reader supplies the stream identity from the catalog, per [`docs/format/OBJECT_CONTAINER_V1.md`](docs/format/OBJECT_CONTAINER_V1.md) §4 |
| parser limits specified and tested | met. `chur-core::limits` gathers every bound beside the section that owns it and checks their consistency at compile time; the current seventeen fuzz targets and the corruption harness exercise them |
| Android, iOS, and CLI consume identical vectors | met at the index level. One generated source embeds `test-vectors/v1`, and the same suite runs in `jvmTest`, `testAndroidHostTest`, and `iosSimulatorArm64Test`. Decoding a private record on a platform is not in scope: [`docs/format/CANONICAL_ENCODING_V1.md`](docs/format/CANONICAL_ENCODING_V1.md) §13 reserves that for Rust, so the platform side checks the index and the FFI handshake |
| security invariants mapped to tests | met. Thirty-five rows of [`docs/assurance/SECURITY_TEST_PLAN.md`](docs/assurance/SECURITY_TEST_PLAN.md) §13 name a running test target, and the jobs the plan names execute them; every other row names a procedure no job executes, and the audit-only rows are named as such |
| release gates and review scope approved | **outstanding.** Both are decisions, not artifacts. [`docs/assurance/EVIDENCE_PHASE_0.md`](docs/assurance/EVIDENCE_PHASE_0.md) §8 states what each one accepts and §5 states its cost |
| the minimum job set of ADR-0031 runs on every pull request | met. The four minimum jobs run, and the vector, C ABI, fuzz, Gradle, and Kotlin/Native jobs joined them as their subjects landed |

Gate 1 may be declared once the two approvals are recorded.

## Phase 1 — local recoverable photo vault

### Scope

| Item | State |
| --- | --- |
| functional Notes public shell | done: a list, an editor, search, pinning, and a JSON store that keeps notes across launches. It depends on no private module, so it cannot reach the vault even by accident |
| one private vault | done |
| vault creation and first run per [`docs/security/PROVISIONING.md`](docs/security/PROVISIONING.md) | done: the descriptor transaction of §9, an abandoned creation that leaves nothing openable, and the recovery phrase shown once |
| password, device, and recovery key slots | done in code, unproved on a device. All four families enroll and unlock, and the Android Keystore family reaches the platform through [ADR-0041](docs/adr/0041-the-android-keystore-slot-exchanges-root-bytes.md) and the §6.6 surface it adds. No test calls a real Keystore or Keychain, because no job runs on a device |
| Rust-owned encrypted catalog | done: SQLCipher with the pragma order of [ADR-0038](docs/adr/0038-adopt-sqlcipher-as-the-v1-catalog-engine.md), the schema of [`docs/format/CATALOG_SCHEMA_V1.md`](docs/format/CATALOG_SCHEMA_V1.md), and keyset paging |
| photo import through platform pickers | implemented on Android and iOS, including multi-selection and provider custody. The UIKit host and `Chur.xcodeproj` are checked in. Device/provider acceptance remains separate |
| immutable encrypted originals | done: the container is written once, and the catalog holds no operation that rewrites one |
| encrypted metadata, thumbnails, and previews | done. All three are derived, encrypted, and read back by Rust, and both hosts decode them through one cache whose only per-platform part is the decode |
| timeline, albums, favorites, viewer, and export | done |
| catalog search as bounded by [`docs/format/CATALOG_SCHEMA_V1.md`](docs/format/CATALOG_SCHEMA_V1.md) §16, over the in-database FTS5 table of §16.4 | done |
| immediate, timed, background, and panic lock | done. All four transitions run and each is reachable from a screen: panic is the long press on the lock control that [`docs/product/DISCREET_MODE.md`](docs/product/DISCREET_MODE.md) "The panic gesture" fixes, with "Lock immediately" as its accessibility action |
| app-switcher privacy handling | done: `FLAG_SECURE` and a cover on Android, the cover on iOS |
| interrupted-import recovery and integrity inspection | done: the journal ordering of [`docs/format/OBJECT_CONTAINER_V1.md`](docs/format/OBJECT_CONTAINER_V1.md) §14.2, resumption on the next unlock, and a whole-vault integrity scan |

### Explicit exclusions

These were excluded from the Phase 1 scope. Later phases implement sync, collection sharing, and decoy identities; local OCR is implemented as a later local feature. The exclusions do not describe current feature availability:

- cloud account;
- sync;
- sharing;
- decoy vault;
- local AI indexing;
- claims of production security before independent review.

### Exit criteria

| Criterion | State |
| --- | --- |
| initialization, import, key-slot, and migration fault injection passes, matching Gate 2; the complete matrix, including media, large-file, and decoy paths, is a Phase 2 exit criterion | met for the four flows this criterion names. `chur-media` `tests/fault_injection.rs` enumerates the ordered interruption points of each and walks every one; adding a point is adding a variant. The media, large-file, and decoy paths are Phase 2 and are not in it |
| no private data persists in public storage or navigation state | met, and enforced by construction rather than by inspection: the public shell's module cannot see a private module, the routes hold no object identifier, and both hosts disable backup for the directories Chur writes into |
| platform-key invalidation and recovery work on supported devices | **outstanding.** Invalidation is implemented on both sides and mapped to `PLATFORM_KEY_INVALIDATED`, and nothing has run on a device from [ADR-0017](docs/adr/0017-freeze-the-supported-device-set.md) |
| local format and Rust core receive independent review before production use | **outstanding.** [`docs/assurance/SECURITY_REVIEW_SCOPE.md`](docs/assurance/SECURITY_REVIEW_SCOPE.md) defines the review and none has been commissioned |

[`docs/assurance/EVIDENCE_PHASE_1.md`](docs/assurance/EVIDENCE_PHASE_1.md) records what runs, what does not, and where each number comes from.

## Phase 2 — video, audio, and decoy

### Scope

| Item | State |
| --- | --- |
| Media3 and AVFoundation range readers | done. `ChurDataSource` and `ChurResourceLoader` both hold one reader lease and call `chur_object_reader_read_at`; neither sees a container, a key, or a path, so a codec is downstream of every cryptographic check |
| seekable video and audio playback | done in code, unproved on a device. `VaultPlayer` links and compiles for both hosts and the seam is one `expect` function; no job runs a player, because no job runs on a device |
| encrypted poster frames and waveforms | done. [`docs/interop/MEDIA_PIPELINE.md`](docs/interop/MEDIA_PIPELINE.md) §6.1 fixes the waveform record, which the kind had never had, and [ADR-0042](docs/adr/0042-freeze-the-audio-waveform-record.md) argues it. `derived::needs` decides both kinds by media class, which is what made a poster reachable for a 1080p video at all |
| large-file import/export and cancellation | done. The import's commit no longer reads the whole container to verify it, video takes the 1 MiB chunk that makes the 1 TiB bound reachable, and one refill loop serves every caller. Export, materialization, and the integrity scan observe cancellation per chunk rather than per object |
| independent decoy vault identity | done. The registry always admitted two and no flow provisioned the second; the settings entry does, `CHUR_CAP_DECOY_VAULT` is set, and `vault::create` refuses a credential that already opens an identity here. `tests/decoy_isolation.rs` is the [`docs/security/DECOY_VAULT.md`](docs/security/DECOY_VAULT.md) §11 matrix |
| stronger discreet-mode policies | done. Both of that document's open items are decided in it: the session gate is a documented visible route and no secret gesture, and panic is a long press on the lock control with a matching accessibility action. The public-shell disclosure is implemented in all five parts, and the Android backup policy is split per [`docs/ANDROID.md`](docs/ANDROID.md) §13.4 with a job that fails on a vault path |
| native portable encrypted backup | done. [`docs/format/BACKUP_FORMAT_V1.md`](docs/format/BACKUP_FORMAT_V1.md) is implemented end to end, [ADR-0043](docs/adr/0043-the-backup-manifest-carries-a-commitment-not-an-inventory.md) settles the two decisions it left open, and the §13 free-space preflight is the one part deliberately not implemented |
| local private notes | implemented: separate SQLCipher entities, explicit-save editor, title/body search, pin, Trash, UTF-8 export, and encrypted backup. See [`docs/product/PRIVATE_NOTES.md`](docs/product/PRIVATE_NOTES.md); synchronization is outside this local scope |
| selective encrypted archives | implemented: selected originals, album subtrees, and private notes use independent keys and an archive password; open with separate Restore or import fresh copies. See [`docs/product/SELECTIVE_ENCRYPTED_EXPORT.md`](docs/product/SELECTIVE_ENCRYPTED_EXPORT.md). |
| performance and energy tuning | **partly done.** The two budget rows Phase 2's exit criteria name are measured and recorded in [`docs/assurance/PERFORMANCE_BUDGETS.md`](docs/assurance/PERFORMANCE_BUDGETS.md) §12. Energy is not: §8 there asks for battery and thermal measurement of long import, backup, integrity scan, and migration, and that needs a device |

### Exit criteria

| Criterion | State |
| --- | --- |
| multi-gigabyte objects remain bounded in memory | met. `chur-media` `tests/bounded_memory.rs` measures the property rather than asserting it: a metered `ReadAt` records the largest single request, and a container 64 times longer does not change it. The backup path holds one inventory entry and one buffer whatever the vault's size |
| random seek and lock invalidation meet budgets | **partly met.** Both are measured and both are far inside the §2 candidates on this host, and §1 there requires a release-like build on a device from [ADR-0017](docs/adr/0017-freeze-the-supported-device-set.md), which this is not. The benchmark runs through the binary both platforms build, so the device measurement needs a device and no new code |
| real/decoy isolation tests pass | met. Nine tests over the §11 matrix: independent roots, catalogs, namespaces, and slots; a sibling credential failing exactly as a wrong one does, and a root holding one identity failing the same way; no path naming which identity it belongs to; locking, recovery, migration, and device-slot removal each touching one identity only |
| backup restore succeeds across Android, iOS, and CLI | **partly met.** Native and CLI round trips and mobile restore routes exist. Both hosts are checked in. Restore between supported physical devices remains unproved. [ADR-0068](docs/adr/0068-carry-a-portable-catalog-export-in-backup-v2.md) replaced the physical catalog snapshot with a portable catalog export in backup version 2 |

## Phase 3 — direct peer synchronization

[ADR-0065](docs/adr/0065-peer-only-sync-without-accounts.md) removes every service-based path and every account. The implementation now uses explicit foreground P2P connections, one-use invitations, signed device enrollment, native operation/checkpoint validation, direct addressed key delivery, and resumable authenticated ciphertext transfer. There is no backend, remote storage, relay, durable network token, or background transfer.

The initial transport needs literal IPv4 device addresses and a direct route. Discovery and NAT traversal are not implemented. Independent security review and Android/iOS physical-device acceptance remain open. Historical Phase 3 evidence does not establish acceptance of this replacement transport.

## Phase 4 — collection-sharing primitives

The native canonical grant, fingerprint, membership, permission, epoch, object-key, and revocation primitives remain available and retain their tests. Service-mediated collection publication and subscription have been removed from the app together with the old transport. They are not a shipped user capability under the P2P-only model. The current direct transport synchronizes enrolled devices of one vault; it does not subscribe to another person's collection.

Independent review and physical-device interoperability remain open. Historical Phase 4 evidence covers the retained cryptographic primitives and the removed transport, not acceptance of a new external-recipient P2P workflow. Existing recipient copies cannot be recalled.

## Current local extensions

These features are implemented; none closes an independent audit or device gate:

| Feature | Contract |
| --- | --- |
| Documents and arbitrary files, text/PDF preview | [Documents and files](docs/product/DOCUMENTS_AND_FILES.md) |
| Full album-tree export to a selected folder | [Album export](docs/product/ALBUM_EXPORT.md) |
| Local private notes and encrypted backup | [Private notes](docs/product/PRIVATE_NOTES.md) |
| Selected files, album subtrees, and notes to independent encrypted archives | [Selective export and import](docs/product/SELECTIVE_ENCRYPTED_EXPORT.md) |
| Album breadcrumbs and parent/child navigation | [Album navigation](docs/product/ALBUM_NAVIGATION.md) |
| Embedded audio cover extraction and playback | [Audio artwork](docs/product/AUDIO_ARTWORK.md) |
| Android Quick Settings Lock Chur tile | [Discreet Mode](docs/product/DISCREET_MODE.md#android-quick-settings-lock) |
| Notes, Calculator, Camera, and Chur public shells | [Public shells](docs/product/DISCREET_MODE.md#public-shell) |
| Import-time Recently added view | [Recently added](docs/product/RECENTLY_ADDED.md) |
| External files to CHURBAK1 without library import | [External encryption](docs/product/EXTERNAL_FILE_ENCRYPTION.md) |
| Local English/Russian OCR and encrypted content index | [Content search](docs/product/CONTENT_SEARCH.md) |
| Android and iOS Share to Chur | [Incoming shares](docs/product/INCOMING_SHARES.md) |

## Later exploration

- verified restore of backup version 2 across the supported platforms;
- private-note synchronization, with explicit conflict and deletion semantics;
- Office content extraction, generated captions, and optional automatic or background indexing;
- encrypted semantic indexes, embeddings, and private multimodal search beyond literal prefix queries;
- release of the hybrid post-quantum profile, now an [internal experiment](docs/adr/0073-internal-post-quantum-profile.md);
- shared family or team vaults;
- advanced padding and batching;
- further functional public shells beyond Notes, Calculator, Camera, and Chur;
- separately specified widgets or other system surfaces with no private persistence;
- standalone archive decryption to a folder, distinct from the implemented restore/import paths.

## Permanent non-goals

Unless the threat model changes explicitly, Chur does not promise:

- protection of plaintext from a compromised unlocked kernel;
- physical secure overwrite on flash storage;
- universal screenshot prevention on iOS;
- cryptographically undetectable hidden volumes;
- server-assisted password reset that can recover the root secret without a user-held recovery factor;
- global plaintext-hash deduplication.

## Roadmap governance

A phase may start experimentally before the previous phase ships, but production release gates remain ordered. Scope changes that affect security boundaries require an ADR, threat-model update, and revised assurance plan.
