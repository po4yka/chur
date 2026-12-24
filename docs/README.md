# Chur Documentation

> **Status:** Accepted documentation index, authority hierarchy, and change process

This directory contains the normative and supporting design documents for Chur.

## Authority hierarchy

When documents conflict, use this order until the conflict is resolved:

1. byte-exact versioned format or protocol specifications;
2. accepted ADRs that explicitly supersede earlier decisions;
3. focused normative security, interop, assurance, sync, and product specifications, and [`DESIGN.md`](../DESIGN.md) for visual and interaction contracts only;
4. [`CRYPTOGRAPHY.md`](CRYPTOGRAPHY.md);
5. [`ARCHITECTURE.md`](ARCHITECTURE.md);
6. [`ANDROID.md`](ANDROID.md) and [`IOS.md`](IOS.md), normative for platform behavior only; where either restates a rule owned by a document above, the higher document wins and the platform text is a defect;
7. root [`README.md`](../README.md), roadmap, and explanatory material.

Implementation behavior is not authoritative merely because it exists. A divergence from a normative specification is a defect unless a migration and specification change are approved.

## Normative language

The words must, must not, required, should, should not, and may are used as defined in [RFC 2119](https://www.rfc-editor.org/rfc/rfc2119.html).

Chur writes them in lowercase. In a normative document, lowercase must, must not, should, should not, and may carry their full RFC 2119 force and are not weaker than the same words in capitals. This is a deliberate departure from RFC 8174 §2, which reserves the meaning for the uppercase spelling: the focused format, security, interop, assurance, sync, and product specifications and the ADRs already state their requirements in lowercase, and converting them would change more than sixty files to gain what this rule states once.

`CRYPTOGRAPHY.md`, `ARCHITECTURE.md`, `ANDROID.md`, and `IOS.md` capitalize the keywords. The capitals are typography, not extra strength. A new document should use lowercase.

## Document status

This is the project's only document-status vocabulary. Every document under `docs/` and under `test-vectors/`, and the root `README.md`, `ROADMAP.md`, `DESIGN.md`, `CONTRIBUTING.md`, `DEVELOPMENT.md`, and `SECURITY.md`, must state one of these labels in its header. Agent and tooling configuration such as `AGENTS.md` is out of scope.

- **Proposed** — direction under review; not compatibility-stable.
- **Accepted** — in force; changes follow the change process below and the versioning rules.
- **Experimental** — prototype used to collect evidence.
- **Deprecated** — readable and migratable but not used for new data.
- **Superseded** — replaced by a named document or ADR. An ADR spells this `Superseded by ADR-NNNN` so the replacement is named.
- **Rejected** — considered and not adopted; kept for the record.

Explanatory prose may follow the label, but the label itself comes from this list.

A Proposed label does not mean that no code exists. It records review status. A current implementation inventory must state what was checked and keep release approval separate. Historical evidence retains its measured versions and counts. Generated fixture README files retain generator-owned headers; change their generator, not only the output.

## Statement classification

Document status describes a whole document. Individual statements inside a document are classified as:

- **Decision** — accepted direction for the implementation.
- **Invariant** — a property every implementation and migration preserves.
- **Proposal** — preferred direction that still requires a benchmark, prototype, or ADR.
- **Deferred** — intentionally excluded from the current phase.
- **Non-goal** — a guarantee Chur does not claim.

`CRYPTOGRAPHY.md`, `ARCHITECTURE.md`, `ANDROID.md`, and `IOS.md` use this classification. It is not a document status: a **Proposed** document may contain **Decision** statements.

## Root documents

- [`README.md`](../README.md) — product overview and explanatory material; rank 7.
- [`ROADMAP.md`](../ROADMAP.md) — owns the phase definitions, their scope, exclusions, and exit criteria; `ARCHITECTURE.md` §44 and the root README point at it.
- [`DESIGN.md`](../DESIGN.md) — visual and interaction contracts; rank 3 for presentation only. Privacy-sensitive transitions, lock behavior, and error semantics are owned by [`product/DISCREET_MODE.md`](product/DISCREET_MODE.md), [`security/PLAINTEXT_LIFECYCLE.md`](security/PLAINTEXT_LIFECYCLE.md), and [`ERROR_MODEL.md`](ERROR_MODEL.md).
- [`CONTRIBUTING.md`](../CONTRIBUTING.md) — contribution process, reading order, and format-change requirements.
- [`DEVELOPMENT.md`](../DEVELOPMENT.md) — development environment, pinned toolchains, and build workflow.
- [`SECURITY.md`](../SECURITY.md) — vulnerability reporting and supported versions.

## Current implementation

- [`IMPLEMENTATION_STATUS.md`](IMPLEMENTATION_STATUS.md) — available features, transfer boundaries, current versions, observed evidence, and remaining acceptance.
- Dated reports and phase evidence are historical snapshots. They do not override current format extensions or approve a release gate.

## Core documents

- [`ARCHITECTURE.md`](ARCHITECTURE.md) — system components, trust boundaries, runtime states, ownership, and implementation constraints.
- [`CRYPTOGRAPHY.md`](CRYPTOGRAPHY.md) — key hierarchy, primitives, wrapping, media encryption, integrity, recovery, and collection sharing.
- [`ANDROID.md`](ANDROID.md) — complete Android platform architecture.
- [`IOS.md`](IOS.md) — complete iOS platform architecture.
- [`ERROR_MODEL.md`](ERROR_MODEL.md) — stable errors, redaction, retry behavior, and layer mappings.
- [`DEPENDENCY_POLICY.md`](DEPENDENCY_POLICY.md) — dependency, supply-chain, native-code, license, and update requirements.

## Product

- [`product/DOCUMENTS_AND_FILES.md`](product/DOCUMENTS_AND_FILES.md) — opaque files, text/PDF previews, library actions, export, and transfer.
- [`product/RECENTLY_ADDED.md`](product/RECENTLY_ADDED.md) — import-time ordering, pagination, filters, and session lifetime.
- [`product/CONTENT_SEARCH.md`](product/CONTENT_SEARCH.md) — local text extraction, English/Russian OCR, encrypted index, retries, and limits.
- [`product/EXTERNAL_FILE_ENCRYPTION.md`](product/EXTERNAL_FILE_ENCRYPTION.md) — external sources to independent CHURBAK1 archives without library import.
- [`product/INCOMING_SHARES.md`](product/INCOMING_SHARES.md) — Android share intents, iOS encrypted ingress queue, and confirmed vault import.
- [`product/MARKDOWN_NOTES.md`](product/MARKDOWN_NOTES.md) — shared source editor, offline preview, attachments, organization, and history for public and private notes.
- [`product/APP_ICON_ACTIONS.md`](product/APP_ICON_ACTIONS.md) — Home Screen Import, Search, Lock and hide, and New private note; authenticated one-time routing.
- [`INTERACTIVE_SPIRIT.md`](INTERACTIVE_SPIRIT.md) — the Chur companion in the public shell: controls, rendering, and lifecycle.
- [`product/DISCREET_MODE.md`](product/DISCREET_MODE.md) — public shell, launcher, notifications, recents, external surfaces, and product claims.
- [`product/AUDIO_ARTWORK.md`](product/AUDIO_ARTWORK.md) — embedded audio covers, bounded derivation, encrypted storage, playback, and concealment.
- [`product/ALBUM_NAVIGATION.md`](product/ALBUM_NAVIGATION.md) — album paths, ancestor and child links, Back, catalog changes, and session lifetime.
- [`product/ALBUM_EXPORT.md`](product/ALBUM_EXPORT.md) — album trees, native folder selection, verified batch export, publication, and partial results.
- [`product/PRIVATE_NOTES.md`](product/PRIVATE_NOTES.md) — local encrypted notes, explicit saving, private input, Trash, export, and backup.
- [`product/SELECTIVE_ENCRYPTED_EXPORT.md`](product/SELECTIVE_ENCRYPTED_EXPORT.md) — independent encrypted selections, separate restore, and import into an existing vault.

## Security

- [`security/THREAT_MODEL.md`](security/THREAT_MODEL.md)
- [`security/SECURITY_INVARIANTS.md`](security/SECURITY_INVARIANTS.md)
- [`security/KEY_HIERARCHY.md`](security/KEY_HIERARCHY.md)
- [`security/KEY_SLOTS.md`](security/KEY_SLOTS.md)
- [`security/PASSWORD_PROFILE.md`](security/PASSWORD_PROFILE.md)
- [`security/PLAINTEXT_LIFECYCLE.md`](security/PLAINTEXT_LIFECYCLE.md)
- [`security/DECOY_VAULT.md`](security/DECOY_VAULT.md)
- [`security/PROVISIONING.md`](security/PROVISIONING.md)
- [`security/RECOVERY.md`](security/RECOVERY.md)

## Formats

- [`format/CANONICAL_ENCODING_V1.md`](format/CANONICAL_ENCODING_V1.md) — encoding rules and the [v1 constant registry](format/CANONICAL_ENCODING_V1.md#15-constant-registry) of magics, versions, profiles, suites, record types, and discriminants
- [`format/VAULT_DESCRIPTOR_V1.md`](format/VAULT_DESCRIPTOR_V1.md)
- [`format/KEY_SLOT_BODIES_V1.md`](format/KEY_SLOT_BODIES_V1.md)
- [`format/COLLECTION_KEY_ENVELOPE_V1.md`](format/COLLECTION_KEY_ENVELOPE_V1.md)
- [`format/OBJECT_KEY_ENVELOPE_V1.md`](format/OBJECT_KEY_ENVELOPE_V1.md)
- [`format/OBJECT_CONTAINER_V1.md`](format/OBJECT_CONTAINER_V1.md)
- [`format/CATALOG_SCHEMA_V1.md`](format/CATALOG_SCHEMA_V1.md)
- [`format/CATALOG_SCHEMA_V2.md`](format/CATALOG_SCHEMA_V2.md)
- [`format/CATALOG_SCHEMA_V3.md`](format/CATALOG_SCHEMA_V3.md)
- [`format/CATALOG_SCHEMA_V4.md`](format/CATALOG_SCHEMA_V4.md)
- [`format/CATALOG_SCHEMA_V5.md`](format/CATALOG_SCHEMA_V5.md)
- [`format/CATALOG_SCHEMA_V6.md`](format/CATALOG_SCHEMA_V6.md) — accepted sharing-object indexes.
- [`format/CATALOG_SCHEMA_V7.md`](format/CATALOG_SCHEMA_V7.md) — album hierarchy and manual order.
- [`format/CATALOG_SCHEMA_V8.md`](format/CATALOG_SCHEMA_V8.md) — recoverable Trash.
- [`format/CATALOG_SCHEMA_V9.md`](format/CATALOG_SCHEMA_V9.md) — local private notes.
- [`format/CATALOG_SCHEMA_V10.md`](format/CATALOG_SCHEMA_V10.md) — local encrypted content index.
- [`format/CATALOG_SCHEMA_V11.md`](format/CATALOG_SCHEMA_V11.md) — durable pending album additions.
- [`format/CATALOG_SCHEMA_V12.md`](format/CATALOG_SCHEMA_V12.md) — explicit private-note format.
- [`format/CATALOG_SCHEMA_V13.md`](format/CATALOG_SCHEMA_V13.md) — note-owned encrypted attachments.
- [`format/CATALOG_SCHEMA_V14.md`](format/CATALOG_SCHEMA_V14.md) — encrypted note organization and bounded revision/file recovery.
- [`format/CATALOG_SCHEMA_V15.md`](format/CATALOG_SCHEMA_V15.md) — peer-only pairing state without network credentials.
- [`format/CATALOG_SCHEMA_V16.md`](format/CATALOG_SCHEMA_V16.md) — compatible video derivatives.
- [`format/CATALOG_SCHEMA_V17.md`](format/CATALOG_SCHEMA_V17.md) — video resume positions and storyboard streams.
- [`format/CATALOG_SCHEMA_V18.md`](format/CATALOG_SCHEMA_V18.md) — trusted retention time.
- [`format/CATALOG_SCHEMA_V19.md`](format/CATALOG_SCHEMA_V19.md) — issuer membership generation marks.
- [`format/NOTE_PACKAGE_V1.md`](format/NOTE_PACKAGE_V1.md) — portable plaintext note source and attachments.
- [`format/LIVE_PHOTO_BUNDLE_V1.md`](format/LIVE_PHOTO_BUNDLE_V1.md) — one Original stream that holds all resources of a Live Photo.
- [`format/BACKUP_FORMAT_V1.md`](format/BACKUP_FORMAT_V1.md)
- [`format/BACKUP_FORMAT_V2.md`](format/BACKUP_FORMAT_V2.md) — portable catalog export and record commitment; a delta of version 1.
- [`format/TEST_VECTORS.md`](format/TEST_VECTORS.md)

## Interop

The complete platform documents are [`ANDROID.md`](ANDROID.md) and [`IOS.md`](IOS.md), at tier 6 of the hierarchy above; these focused contracts define the cross-platform boundary they implement, and the platform documents defer to them for the boundary itself.

- [`interop/FFI_CONTRACT.md`](interop/FFI_CONTRACT.md)
- [`interop/FFI_INTERNAL_PQ.md`](interop/FFI_INTERNAL_PQ.md) — ABI 8.4 supplement for the internal post-quantum build.
- [`interop/ANDROID_INTEGRATION.md`](interop/ANDROID_INTEGRATION.md)
- [`interop/IOS_INTEGRATION.md`](interop/IOS_INTEGRATION.md)
- [`interop/MEDIA_PIPELINE.md`](interop/MEDIA_PIPELINE.md)
- [`interop/MOSAIC.md`](interop/MOSAIC.md) — internal mosaic rendering, source provenance, and gallery thumbnail policy.

## Assurance

- [`assurance/FUZZING.md`](assurance/FUZZING.md)
- [`assurance/SECURITY_TEST_PLAN.md`](assurance/SECURITY_TEST_PLAN.md)
- [`assurance/MIGRATION_POLICY.md`](assurance/MIGRATION_POLICY.md)
- [`assurance/PERFORMANCE_BUDGETS.md`](assurance/PERFORMANCE_BUDGETS.md)
- [`assurance/RELEASE_GATES.md`](assurance/RELEASE_GATES.md)
- [`assurance/EVIDENCE_PHASE_0.md`](assurance/EVIDENCE_PHASE_0.md) — what the Gate 0 and Gate 1 items are met by today, and which have no enforcing job
- [`assurance/EVIDENCE_PHASE_1.md`](assurance/EVIDENCE_PHASE_1.md) — what the Phase 1 scope and exit criteria are met by today, and what is missing
- [`assurance/EVIDENCE_PHASE_2.md`](assurance/EVIDENCE_PHASE_2.md) — what the Phase 2 scope and exit criteria are met by today, and what is missing
- [`assurance/EVIDENCE_PHASE_3.md`](assurance/EVIDENCE_PHASE_3.md) — encrypted synchronization evidence and unenforced Gate 5 items
- [`assurance/EVIDENCE_PHASE_4.md`](assurance/EVIDENCE_PHASE_4.md) — collection-sharing evidence and unenforced Gate 6 items
- [`assurance/SECURITY_REVIEW_SCOPE.md`](assurance/SECURITY_REVIEW_SCOPE.md)
- [`assurance/ANDROID_RELEASE_BUILD.md`](assurance/ANDROID_RELEASE_BUILD.md) — release artifact inspection record.
- [`assurance/ANDROID_SECURITY_EMULATOR_2026-09-26.md`](assurance/ANDROID_SECURITY_EMULATOR_2026-09-26.md) — dated emulator security inspection.
- [`assurance/PIXELATE_GALLERY_2026-10-16.md`](assurance/PIXELATE_GALLERY_2026-10-16.md) — dated gallery privacy and accessibility evidence.
- [`assurance/SECURITY_FIXES_2026-10-16.md`](assurance/SECURITY_FIXES_2026-10-16.md) — dated security correction evidence.
- [`assurance/ANDROID_DATA_AT_REST_AUDIT_2026-10-21.md`](assurance/ANDROID_DATA_AT_REST_AUDIT_2026-10-21.md) — dated audit of Android storage, encryption, keys, and data exposure, with the commit that closes each finding.
- [`assurance/P2_CORRECTIONS_2026-10-17.md`](assurance/P2_CORRECTIONS_2026-10-17.md) — five feature-review corrections and regression coverage.
- [`assurance/SECURITY_P2_FIXES_2026-10-22.md`](assurance/SECURITY_P2_FIXES_2026-10-22.md) — three encryption security corrections.
- [`assurance/ALBUM_ORGANIZATION_VALIDATION_20261017.md`](assurance/ALBUM_ORGANIZATION_VALIDATION_20261017.md) — album organization validation.
- [`assurance/OCR_AUDIT_2026-10-17.md`](assurance/OCR_AUDIT_2026-10-17.md) — content search and OCR audit with corrections.
- [`assurance/UI_RUNTIME_ACCEPTANCE_2026-10-17.md`](assurance/UI_RUNTIME_ACCEPTANCE_2026-10-17.md) — Android UI runtime acceptance and ANR investigation.
- [`assurance/NOTES_AUDIT_2026-10-18.md`](assurance/NOTES_AUDIT_2026-10-18.md) — public and private notes audit from before the Markdown implementation.
- [`assurance/PET_ONBOARDING_VALIDATION_2026-10-22.md`](assurance/PET_ONBOARDING_VALIDATION_2026-10-22.md) — local validation of the pet shell and guided onboarding.
- [`assurance/PUBLIC_UTILITIES_VALIDATION_2026-10-22.md`](assurance/PUBLIC_UTILITIES_VALIDATION_2026-10-22.md) — local validation of the public utilities.
- [`assurance/VIDEO_ACCEPTANCE_2026-10-21.md`](assurance/VIDEO_ACCEPTANCE_2026-10-21.md) — extended video acceptance.
- [`assurance/VIDEO_HDR_OUTPUT_2026-10-21.md`](assurance/VIDEO_HDR_OUTPUT_2026-10-21.md) — native HDR output acceptance.
- [`assurance/VIDEO_PERFORMANCE_2026-10-21.md`](assurance/VIDEO_PERFORMANCE_2026-10-21.md) — encrypted video performance observations.

## Research

These dated files are background for later decisions. They are not requirements and do not describe the current implementation.

- [`assurance/APP_STORE_READINESS_RESEARCH_2026-10-20.md`](assurance/APP_STORE_READINESS_RESEARCH_2026-10-20.md) — App Store readiness.
- [`assurance/NOTES_EDITOR_LIBRARIES_RESEARCH_2026-10-18.md`](assurance/NOTES_EDITOR_LIBRARIES_RESEARCH_2026-10-18.md) — notes editor and Markdown libraries.
- [`assurance/NOTES_FEATURE_PARITY_RESEARCH_2026-10-18.md`](assurance/NOTES_FEATURE_PARITY_RESEARCH_2026-10-18.md) — notes feature parity.
- [`research/APP_ICON_ACTIONS_2026-10-18.md`](research/APP_ICON_ACTIONS_2026-10-18.md) — app icon actions.
- [`research/ASTRACRYPT_REUSE_2026-10-16.md`](research/ASTRACRYPT_REUSE_2026-10-16.md) — reuse of AstraCrypt ideas.
- [`research/IPHONE_DUO_PLATFORM_2026-10-20.md`](research/IPHONE_DUO_PLATFORM_2026-10-20.md) — iPhone Duo platform behavior.
- [`research/IPHONE_DUO_ADAPTATION_2026-10-20.md`](research/IPHONE_DUO_ADAPTATION_2026-10-20.md) — iPhone Duo adaptation plan.
- [`research/LIQUID_GLASS_KMP_2026-10-18.md`](research/LIQUID_GLASS_KMP_2026-10-18.md) — Liquid Glass and Android glass rendering.

## Direct peer synchronization

- [`adr/0065-peer-only-sync-without-accounts.md`](adr/0065-peer-only-sync-without-accounts.md) — no accounts or services; direct foreground P2P only.
- [`adr/0067-signed-peer-transcript-with-x25519.md`](adr/0067-signed-peer-transcript-with-x25519.md) — peer protocol version 2: signed device transcript and X25519.
- [`sync/DEVICE_PAIRING.md`](sync/DEVICE_PAIRING.md) — device enrollment and pairing.
- [`sync/OBJECT_KEY_GRANTS.md`](sync/OBJECT_KEY_GRANTS.md) — current object-key grant protocol.
- [`sync/PEER_PROTOCOL_V3.md`](sync/PEER_PROTOCOL_V3.md) — peer transport of the internal post-quantum build.
- [`sync/PEER_TRUST_MODEL.md`](sync/PEER_TRUST_MODEL.md)
- [`sync/DEVICE_IDENTITY.md`](sync/DEVICE_IDENTITY.md)
- [`sync/OPERATION_LOG.md`](sync/OPERATION_LOG.md)
- [`sync/OPERATION_PAYLOAD_V1.md`](sync/OPERATION_PAYLOAD_V1.md) — byte-exact operation payload.
- [`sync/SYNC_PROTOCOL_V1.md`](sync/SYNC_PROTOCOL_V1.md)
- [`sync/ROLLBACK_PROTECTION.md`](sync/ROLLBACK_PROTECTION.md)
- [`sync/CONFLICT_RESOLUTION.md`](sync/CONFLICT_RESOLUTION.md)
- [`sync/COLLECTION_GRANTS.md`](sync/COLLECTION_GRANTS.md)
- [`sync/COLLECTION_MEMBERSHIP.md`](sync/COLLECTION_MEMBERSHIP.md)
- [`sync/COLLECTION_OPERATION_LOG.md`](sync/COLLECTION_OPERATION_LOG.md)
- [`sync/REVOCATION.md`](sync/REVOCATION.md)

## Decisions

- [`adr/README.md`](adr/README.md) — ADR format and index.
- The [ADR index](adr/README.md#index) lists every decision and its status.

## Test vectors

The repository-level [`test-vectors/`](../test-vectors/README.md) directory contains deterministic compatibility fixtures. Vector files, not examples in prose, are the machine-readable interoperability authority.

- [`v1/`](../test-vectors/v1/README.md) — the generated v1 vectors. `chur-cli` writes and verifies them.
- [`compatibility/classical-vault/`](../test-vectors/compatibility/classical-vault/README.md) — a historical vault that current applications must open.
- [`internal-pq/`](../test-vectors/internal-pq/README.md) — independent recipient and signature vectors for the internal post-quantum profile.

## Change process

A normative change should:

1. identify affected security invariants;
2. update or add an ADR;
3. update byte-exact specifications and allocate any new constant in the registry;
4. add vectors and negative tests;
5. define migration and downgrade behavior;
6. update platform and FFI contracts;
7. pass the applicable release gates.

## Writing rules

- define terms before using them normatively;
- distinguish user-facing names from cryptographic identifiers;
- distinguish accepted requirements from proposals;
- avoid security marketing language;
- link requirements to tests and owners;
- never include real secrets or private user data.

## Generation counters

Ten counters are spelled "generation" and they are not one concept. The naming rule is: a counter that reaches persisted or wire bytes is named `<artifact>_generation`, is a `u64` under [`format/CANONICAL_ENCODING_V1.md`](format/CANONICAL_ENCODING_V1.md) §2, and is compared by a reader to reject stale state. The session counter is the only in-memory one; it is never encoded and never compared across processes.

| Counter | Defined in | Counts | Persisted | Compared for staleness |
| --- | --- | --- | --- | --- |
| `descriptor_generation` | [`format/VAULT_DESCRIPTOR_V1.md`](format/VAULT_DESCRIPTOR_V1.md) §2 | rewrites of one vault descriptor | yes | yes, §10 there |
| `catalog_generation` | [`format/VAULT_DESCRIPTOR_V1.md`](format/VAULT_DESCRIPTOR_V1.md) §5 and [`format/CATALOG_SCHEMA_V1.md`](format/CATALOG_SCHEMA_V1.md) §2 | committed catalog states | yes | yes |
| `slot_generation` | [`security/KEY_SLOTS.md`](security/KEY_SLOTS.md) §2 and [`format/VAULT_DESCRIPTOR_V1.md`](format/VAULT_DESCRIPTOR_V1.md) §7 | replacements of one key slot | yes | yes |
| `envelope_generation` | [`format/COLLECTION_KEY_ENVELOPE_V1.md`](format/COLLECTION_KEY_ENVELOPE_V1.md) §5 and [`format/OBJECT_KEY_ENVELOPE_V1.md`](format/OBJECT_KEY_ENVELOPE_V1.md) §5 | rewraps of one key envelope | yes | yes |
| `manifest_generation` | [`format/OBJECT_CONTAINER_V1.md`](format/OBJECT_CONTAINER_V1.md) §5 | sealed manifests of one stream revision | yes, sealed | yes |
| `commit_generation` | [`format/OBJECT_CONTAINER_V1.md`](format/OBJECT_CONTAINER_V1.md) §11 | final commits of one stream revision | yes, sealed | yes |
| `object_generation` | [`format/CATALOG_SCHEMA_V1.md`](format/CATALOG_SCHEMA_V1.md) §5 | catalog-row states of one media object | yes, catalog only | locally only |
| `membership_generation` | [`sync/DEVICE_IDENTITY.md`](sync/DEVICE_IDENTITY.md) §4 | accepted device-membership states of one vault | yes, and on the wire | yes |
| grant generation | [`sync/ROLLBACK_PROTECTION.md`](sync/ROLLBACK_PROTECTION.md) §2 | grants issued to one recipient | yes, and on the wire | yes |
| session generation | [`interop/FFI_CONTRACT.md`](interop/FFI_CONTRACT.md) §4 | unlock-to-lock cycles inside one process | no, in-memory only | no, handle validity only |

"Handle generation" in prose is the session counter of the last row, and `session_generation` in [`format/OBJECT_CONTAINER_V1.md`](format/OBJECT_CONTAINER_V1.md) §12 is the same value. The "global/materialized state generation" of [`sync/ROLLBACK_PROTECTION.md`](sync/ROLLBACK_PROTECTION.md) §2 is not defined in v1 and takes a row here in the change that defines it. The generation digit of a file magic, [`format/CANONICAL_ENCODING_V1.md`](format/CANONICAL_ENCODING_V1.md) §15.1, is not a counter; it is the eighth byte of the magic. The `membership_generation` of a collection grant, [`sync/COLLECTION_GRANTS.md`](sync/COLLECTION_GRANTS.md) §2, of a `RevokeDeviceRecordV1`, [`sync/DEVICE_IDENTITY.md`](sync/DEVICE_IDENTITY.md) §9, and of a `CheckpointV1`, [`sync/ROLLBACK_PROTECTION.md`](sync/ROLLBACK_PROTECTION.md) §6, are the one vault counter of the row above, which is what lets a freshness floor taken from an enrollment record reject a stale grant.

A specification that adds a counter adds a row here in the same change.
