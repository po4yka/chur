# Chur iOS Platform Architecture

> **Status:** Proposed platform architecture for implementation  
> **Audience:** iOS, KMP, Rust, security, QA, and release-engineering contributors  
> **Last updated:** 2026-10-16\
> **Related:** [Project README](../README.md) · [System architecture](ARCHITECTURE.md) · [Android architecture](ANDROID.md)

Chur is a local-first private media archive with a functional public shell and a Rust-owned encrypted vault. This document defines the iOS-specific implementation boundary: the UIKit host, Kotlin/Native integration, Keychain authorization, Data Protection, Photos and Files import, AVFoundation playback, scene locking, discreet presentation, background execution, native packaging, testing, App Store review, and release requirements.

The system architecture remains authoritative for cryptographic formats, key hierarchy, object containers, integrity, private catalog ownership, migrations, real/decoy separation, and synchronization semantics. Swift, Objective-C, UIKit, SwiftUI, and Kotlin/Native MUST NOT independently reimplement those rules.

Chur is currently in architecture and protocol design. Nothing in this document is a completed audit or a production security guarantee.

---

## 1. Normative language

The key words **MUST**, **MUST NOT**, **REQUIRED**, **SHOULD**, **SHOULD NOT**, and **MAY** describe platform requirements.

Individual statements are classified as **Decision**, **Invariant**, **Proposal**, **Deferred**, or **Non-goal**, defined once in [`README.md`](README.md#statement-classification). An **Invariant** here is a property every iOS implementation preserves. The status of this document as a whole is in its header and uses the document-status vocabulary of the same file.

Byte-exact cryptographic behavior belongs to dedicated Rust format specifications. iOS owns platform policy and transport to the Rust boundary, not vault bytes.

---

## 2. iOS responsibilities

The iOS target owns:

- application and scene startup;
- UIKit hosting of Compose Multiplatform content;
- lifecycle, scene, protected-data, and capture-state signals;
- Keychain storage and `SecAccessControl` policy;
- LocalAuthentication authorization UX;
- PhotosPicker, Files, security-scoped URL, and file-representation integration;
- AVFoundation byte-range playback;
- scene snapshot, notification, clipboard, and alternate-icon privacy policy;
- app-private filesystem placement, Data Protection, and backup exclusions;
- background URLSession and BGTask policy;
- Kotlin framework and Rust library packaging;
- iOS-specific tests, performance measurement, privacy manifests, and release checks.

The iOS target MUST NOT own:

- private catalog schema;
- key-slot parsing;
- Argon2id execution or resource parameters;
- root, collection, object, content, metadata, or preview keys as durable Swift objects;
- object-container serialization;
- nonce or AAD construction;
- integrity decisions;
- real/decoy classification in ordinary feature code;
- sync-operation canonicalization;
- private metadata persistence in `UserDefaults`, SwiftData, Core Data, scene restoration, or analytics.

---

## 3. iOS baseline

| Area | Current implementation |
| --- | --- |
| Bundle identifier | `dev.po4yka.chur` |
| Primary platform target | iOS 26 design baseline; deployment target iOS 18.0, frozen by [ADR-0017](adr/0017-freeze-the-supported-device-set.md) |
| Native language | Swift toolchain from Xcode 27; source settings in `project.yml` |
| Shared language | Kotlin 2.4.20 / K2 |
| Shared UI | Compose Multiplatform 1.12.1 |
| Host UI | UIKit app/scene delegates and native vault navigation/tab chrome, shared Compose content |
| Navigation/state | shared route state, controllers, StateFlow, UDF |
| Public persistence | JSON Notes, platform shell preferences, public camera files |
| Images | authenticated derivatives, platform decoders, bounded session cache |
| Media | PhotosUI, AVFoundation, system image/media frameworks |
| Key protection | Keychain, LocalAuthentication, Data Protection |
| Background work | Background URLSession and BGTaskScheduler for policy-approved ciphertext work |
| Native core | one Rust static library linked with the Kotlin framework and Swift C calls |
| Apple interop | Kotlin Objective-C framework export and C interop |

Version numbers are implementation targets rather than protocol identifiers. Upgrading Swift, Xcode, Kotlin, Compose, AVFoundation, or Rust dependencies MUST NOT silently change vault bytes or security policy.

### 3.1 Device architecture policy

Development and CI SHOULD support:

- `arm64` physical devices;
- `arm64` simulator;
- `x86_64` simulator only if still required by the selected toolchain and CI fleet.

The release archive MUST contain exactly the approved device slices and must not embed duplicate or mismatched Rust runtimes.

### 3.2 Capability tiers

```text
Baseline
    passcode-capable device
    Keychain available
    protected app storage available

Enhanced
    Face ID or Touch ID available
    current passcode configured

Strict
    passcode-bound ThisDeviceOnly accessibility
    biometryCurrentSet policy explicitly selected
```

Capability detection informs UX. It MUST NOT change the canonical vault format or silently remove recovery.

---

## 4. Runtime architecture

```text
┌──────────────────────────────────────────────────────────────┐
│ iOS process                                                  │
│ UIKit app · scene host · native platform services           │
├──────────────────────────────────────────────────────────────┤
│ Compose Multiplatform content                                │
│ public shell · session gate · private vault UI               │
├──────────────────────────────────────────────────────────────┤
│ KMP application layer                                        │
│ ViewModels · UDF · navigation · coordinators                 │
├──────────────────────────────────────────────────────────────┤
│ iOS platform adapters                                        │
│ Keychain · LocalAuthentication · pickers · files · AVPlayer  │
├──────────────────────────────────────────────────────────────┤
│ Rust bridge                                                  │
│ control plane · opaque handles · streaming data plane        │
├──────────────────────────────────────────────────────────────┤
│ Rust Vault Runtime                                           │
│ keys · catalog · objects · media · integrity · migrations    │
└──────────────────────────────────────────────────────────────┘
```

The iOS application is a native host, not a second application architecture. Shared KMP code owns user-visible state and navigation. Swift/UIKit adapters expose only platform capabilities.

---

## 5. Target structure

```text
apps/iosApp/Chur.xcodeproj checked-in Xcode host and embedded ChurShare target
apps/iosApp/project.yml   XcodeGen source for the project
apps/iosApp/Sources/      UIKit host, scratch, file/album export, incoming queue
apps/iosApp/ShareExtension/ NSItemProvider receiving UI and encrypted staging
apps/iosApp/Tests/        Swift package host-helper tests
shared/app/              shared UI, iOS routes, document/player UI adapters
shared/feature-import/   platform codec/OCR and descriptor contracts
shared/core-platform-keys/ Keychain and authentication adapters
shared/core-ffi/          Kotlin/Native C interop and NativeVault adapter
shared/core-vault/        private repository and session state
shared/core-sync/         foreground direct peer coordination
```

The platform adapters are source sets in these modules, not separate `core-platform-ios/`, `core-media/`, or `ios/native/` directories.

Feature modules MUST depend on shared interfaces. They MUST NOT import Security, LocalAuthentication, PhotosUI, AVFoundation, or Rust C symbols directly.

A narrowly scoped AVFoundation data-plane adapter MAY call the stable Rust C ABI directly when this avoids repeated Swift → Kotlin/Native → C copies. It still uses session handles created and owned through the shared application layer.

---

## 6. App and scene startup

### 6.1 UIKit application shell

`AppDelegate` and `SceneDelegate` SHOULD:

1. install the platform composition root;
2. create the Compose host;
3. initialize privacy-safe logging;
4. load the Kotlin framework and verify the Rust/native API handshake;
5. observe scene lifecycle and protected-data availability;
6. render a neutral cover before private state can be snapshotted;
7. schedule ciphertext-only cleanup or transfer work that is safe while locked.

It MUST NOT unlock a vault, open the private catalog, derive password keys, or restore private navigation during startup.

### 6.2 Compose host

The checked-in UIKit scene delegate installs `ChurViewController` as the window's root controller. Its private shell uses a `UITabBarController` containing four `UINavigationController`s; each stack frame hosts a separate Compose content controller. One shared route owner retains queries, imports, dialogs, and navigation state. A completed native pop commits that state; a cancelled interactive pop leaves it unchanged. Viewer identity stays stable while paging. Its Back/Info controls use the native navigation bar, and its media actions use the native toolbar; selection actions use the same toolbar on Library and Album, replacing the tab bar until Clear selection restores it. UIKit updates the container layout through its tab-bar visibility API. Compose keeps the media pager, zoom, player, detail body, dialogs and progress/notice content, using actual UIKit safe-area insets. Lock remains directly visible when media controls hide or ordinary commands are blocked. Native media actions are fenced by the current item presentation as well as the scene lease. Scene leases fence inactive or retired callbacks, and Lock retires every native stack, toolbar, menu and render body synchronously before returning to the public shell. Native picker, export, camera, and privacy adapters bind through the host. There is no SwiftUI application entry point. Lifecycle, focus, restoration, accessibility, native sheets, and scene privacy remain part of acceptance.

### 6.3 Scene restoration

The app MAY restore:

- public-shell route and data;
- theme, locale, and non-secret settings;
- a public indication that encrypted recovery or reconciliation is needed.

It MUST NOT restore:

- private back stacks;
- filenames, albums, queries, or media identity;
- active readers or player positions;
- unlock credentials;
- a real/decoy flag;
- private sheet or share state;
- a snapshot of the private screen.

Every process launch begins logically in `PublicLocked` until a new authenticated Rust session is established.

---

## 7. Dependency graphs

```text
IOSApplicationGraph
├── PublicGraph                    explicit construction
│   ├── public repositories
│   ├── public Notes JSON and camera files
│   ├── platform shell preferences
│   ├── public navigation
│   └── non-sensitive schedulers
│
├── PlatformGraph                  explicit native bindings
│   ├── LocalAuthentication
│   ├── Keychain
│   ├── media picker
│   ├── file-representation factory
│   ├── scene privacy
│   └── lifecycle signals
│
└── SecureGraph                    manual, session scoped
    ├── VaultSessionHandle
    ├── VaultEngine
    ├── private repositories
    ├── private image loader
    ├── player coordinator
    └── session caches
```

The secure graph exists only for one authenticated session generation. Swift properties, shared owners, and singleton containers MUST NOT retain secret-bearing session objects after lock.

---

## 8. Platform contracts

Representative KMP-facing contracts:

```kotlin
interface PlatformUserAuthenticator {
    suspend fun authorize(request: AuthenticationRequest): AuthenticationResult
}

interface PlatformRootKeyProtector {
    suspend fun createSlot(request: PlatformSlotCreation): PlatformSlotResult
    suspend fun unwrapSlot(request: PlatformSlotUnlock): PlatformSlotResult
    suspend fun deleteSlot(reference: PlatformSlotReference)
}

interface PlatformMediaPicker {
    suspend fun pick(request: PickerRequest): List<PlatformMediaSelection>
}

interface PlatformReadHandleFactory {
    suspend fun open(selection: PlatformMediaSelection): PlatformReadHandle
}

interface PlatformScenePrivacyController {
    fun coverPrivateContent()
    fun revealAllowedContent()
    fun setCapturePolicy(policy: CapturePolicy)
}
```

Swift implementations return opaque references and stable error categories. Raw Keychain account names, security-scoped URLs, Photos identifiers, and filesystem paths do not enter feature state.

---

## 9. Keychain model

Keychain protects short device-bound secret material. It does not encrypt media and does not replace the Rust key hierarchy.

### 9.1 Preferred v1 platform slot

The preferred design is:

```text
Rust generates VaultRootSecret
        │
        ├── password/recovery slots remain Rust-owned
        │
        ▼
iOS creates random DeviceUnlockSecret
        │
        ▼
Keychain stores DeviceUnlockSecret
with ThisDeviceOnly + SecAccessControl
        │
        ▼
Rust uses DeviceUnlockSecret as a bounded KEK
for a Rust-owned platform key slot
```

This keeps the platform slot versioned and parsed by Rust while Keychain controls release of the device secret.

A direct `VaultRootSecret` Keychain item is simpler but makes platform-slot lifecycle and migration more platform-specific. It is not the preferred design without an ADR.

### 9.2 Unlock flow

```text
user initiates unlock
        ↓
LocalAuthentication / Keychain authorization
        ↓
Keychain releases DeviceUnlockSecret
        ↓ bounded mutable buffer
Rust unwraps VaultRootSecret from PlatformKeySlot
        ↓
Rust creates session and zeroizing secret state
        ↓
iOS/Kotlin buffers are cleared best effort
```

After release, the device secret and resulting root secret exist in the application process. Keychain and Secure Enclave protect data at rest and gate release; they do not protect an already unlocked process from a fully compromised OS.

### 9.3 Default and strict policies

Recoverable default proposal:

```text
accessibility: WhenUnlockedThisDeviceOnly
access control: userPresence
```

Strict proposal:

```text
accessibility: WhenPasscodeSetThisDeviceOnly
access control: biometryCurrentSet
```

Exact combinations require device testing and an ADR. `biometryCurrentSet` can invalidate access after biometric enrollment changes. `WhenPasscodeSetThisDeviceOnly` can become inaccessible when the passcode is removed.

A recoverable vault therefore keeps a password or high-entropy recovery slot independent from Keychain state.

### 9.4 Keychain identifiers

Keychain service/account labels MUST be opaque and unrelated to:

- real or decoy identity;
- filenames or media type;
- user-visible vault name;
- account email;
- collection title.

Access groups are not introduced unless an extension or multi-target design receives a separate security review.

### 9.5 Invalidation and recovery

Required flow when a Keychain item is unavailable or invalidated:

1. classify the internal error as platform-key unavailable or invalidated;
2. show a non-oracular recovery message;
3. request password or recovery-key unlock;
4. let Rust open and validate the same vault;
5. create a new Keychain item and platform slot;
6. delete the obsolete item only after the replacement commits.

Platform-key failure MUST NOT be reported as catalog corruption without evidence.

---

## 10. LocalAuthentication UX

LocalAuthentication authorizes access; biometric data is never converted into a key.

The authentication coordinator MUST:

- create an `LAContext` scoped to one pending operation;
- provide a precise localized reason without private filenames or vault identity;
- handle cancellation, lockout, fallback, interruption, and scene changes;
- avoid retaining contexts longer than required;
- prevent a completed callback from unlocking after the request was cancelled or the scene locked;
- map native errors to stable redacted outcomes;
- avoid revealing whether a credential selects a real, decoy, absent, or damaged vault.

Biometric convenience is not recovery. Recovery flows use a password or high-entropy recovery secret processed by Rust.

The app MUST NOT attempt interactive Keychain authorization from background execution.

---

## 11. Real and decoy vault identities

Real and decoy iOS platform state is independent:

```text
VaultDescriptor A
├── opaque Keychain item reference
├── opaque storage namespace
├── independent platform slot
└── independent session generation

VaultDescriptor B
├── unrelated Keychain item reference
├── unrelated storage namespace
├── independent platform slot
└── independent session generation
```

Ordinary feature code receives only an opaque `VaultSessionHandle`. It does not receive `isReal`, `isDecoy`, a Keychain service name, or storage path.

Keychain labels, directory names, crash diagnostics, and scene restoration MUST NOT reveal which vault is real.

Decoy mode is a coercion-resistant UX feature, not a claim that a second vault is cryptographically undetectable under device or filesystem analysis.

---

## 12. Filesystem placement

Suggested placement:

```text
Library/Application Support/Chur/
├── public/                         public shared data as designed
├── device/                         device-only references and local identity state
├── registry/                       vault descriptors, at most two entries
└── vaults/
    ├── <opaque-vault-id>/
    │   ├── catalog.db + WAL        encrypted catalog
    │   ├── objects/                committed immutable containers
    │   ├── incoming/               in-flight import and download ciphertext
    │   ├── quarantine/             ciphertext that failed validation
    │   └── sync-staging/           bounded unacknowledged opaque records
    └── <opaque-vault-id>/

Library/Caches/Chur/
├── encrypted-transfer-cache/       disposable copies only
└── plaintext-scratch/              explicit policy only

tmp/
└── short-lived system-operation files where unavoidable
```

The shape inside `<opaque-vault-id>/` is owned by [`ARCHITECTURE.md`](ARCHITECTURE.md) §14.4; this section maps it onto iOS roots and MUST NOT diverge from it. `registry/` is the discovery directory of that section: its entry naming and its cap of two entries are normative in [`format/VAULT_DESCRIPTOR_V1.md`](format/VAULT_DESCRIPTOR_V1.md) §11. In-flight import ciphertext MUST stay in `incoming/` under the vault directory: `Library/Caches` is reclaimable by the system under storage pressure, and the final commit is an atomic rename into `objects/` on the same volume.

Chur SHOULD NOT store private vault data in the user-visible Documents directory.

Directory and file names MUST NOT reveal real/decoy identity, media type, album, filename, account, or object count beyond unavoidable filesystem metadata.

### 12.1 Private catalog and objects

- Rust owns the private catalog connection and migrations.
- Media containers remain immutable after commit.
- Object-key envelopes are mutable catalog/key-domain state.
- SwiftData/Core Data/UserDefaults do not store private catalog data.
- Native file URLs are confined to the platform composition root and Rust adapter.

---

## 13. Data Protection policy

Data Protection complements Chur encryption; it does not replace it.

### 13.1 Strict local profile

The host sets Complete Protection (Class A) on the private `Documents/chur` directory before the native runtime opens it. New files and directories inherit this class, including catalog journals and temporary descriptor files. At the first launch after upgrade, the host sets Class A on each existing private file and directory. It records completion on that root only after the full pass succeeds. If a file is inaccessible or a link is present, the host keeps the vault closed. Preparation can resume after the user unlocks the device. Public shell files are outside this directory.


Strict profile behavior:

- protected files become inaccessible after device lock;
- private catalog is closed before background lock completes;
- no plaintext-requiring background work is expected;
- user must unlock the device and Chur session before private access resumes.

### 13.2 Ciphertext-transfer profile

Already encrypted immutable objects MAY use a protection class compatible with background transfer after first device unlock when the user enables ciphertext sync.

Even in this profile:

- `VaultRootSecret` remains unavailable while Chur is locked;
- private catalog keys remain unavailable;
- background workers operate only on opaque ciphertext and transfer metadata;
- downloaded ciphertext remains incoming/quarantined until Rust validates it in an authenticated session.

### 13.3 Protected-data availability

The application observes protected-data availability and fails closed when required files are inaccessible. It does not treat an I/O failure during device lock as corruption.

---

## 14. Backup, iCloud, and device transfer

Backup policy MUST be explicit.

### 14.1 Excluded state

The following MUST be excluded from backup:

- plaintext scratch;
- decrypted caches;
- active session state;
- nonportable device-only secret references;
- Keychain assumptions that cannot survive restore;
- temporary import containers, so a restored vault finds no resumable import transaction and marks each open one dead per [`format/OBJECT_CONTAINER_V1.md`](format/OBJECT_CONTAINER_V1.md) §14.4.

Exclusion is per path and MUST be applied at directory creation, before the first byte is written, by setting `URLResourceValues.isExcludedFromBackup` to `true` on:

| Path | Reason |
| --- | --- |
| `Library/Application Support/Chur/registry/` | vault descriptors leave the device only through the backup package |
| `Library/Application Support/Chur/vaults/` | vault ciphertext leaves the device only through the backup package |
| `Library/Application Support/Chur/device/` | device-bound references cannot work after restore |
| `Library/Caches/Chur/` | disposable ciphertext copies and scratch |

`tmp/` is not backed up by the system. `Library/Application Support/Chur/public/` is the only Chur directory that enters a backup.

The flag MUST be re-asserted on every launch for each path above, because a directory recreated by a restore or by a migration does not inherit it.

### 14.2 Portable encrypted state

Vault ciphertext MUST be excluded from iCloud Backup, encrypted local backup, and device transfer without exception. The portable path is the explicit user-initiated package in [`format/BACKUP_FORMAT_V1.md`](format/BACKUP_FORMAT_V1.md).

A backup transport that chooses what to copy cannot carry an object store: a partially copied vault is indistinguishable on restore from a truncated one. A Keychain item marked `ThisDeviceOnly` does not migrate either, so restored ciphertext without a portable slot would not be recoverable even if it were copied whole.

### 14.3 Restore flow

After restore to a new device:

1. launch in `PublicLocked`;
2. ignore missing/unusable device Keychain slots;
3. request password or recovery material;
4. let Rust verify and migrate the vault;
5. create a new Keychain device slot;
6. retain old ciphertext until the new slot commits;
7. rebuild derived assets only after original objects validate.

Backup inclusion and exclusion must be tested against actual archive and device-transfer behavior, not inferred from directory names alone.

---

## 15. Photos import

```text
PhotosPicker
      ↓
Transferable / file representation
      ↓
iOS read handle
      ↓
Rust ImportTransaction
      ↓
encrypted temporary object
      ↓
final commit + durable finalize
      ↓
Rust catalog commit
```

The iOS layer acquires access. Rust owns object identity, encryption, chunking, integrity, commit ordering, and private metadata persistence.

### 15.1 PhotosPicker

PhotosPicker is the default photo/video import surface.

Requirements:

- support user-selected items without broad library access;
- request file representations rather than loading complete media into `Data`;
- account for iCloud download latency;
- surface progress and cancellation;
- treat picker identifiers as transient source references, not vault IDs;
- read the capture time from the copy's own metadata, because the picker gives no date without library access ([`interop/MEDIA_PIPELINE.md`](interop/MEDIA_PIPELINE.md) §4);
- close and release representations after Rust import completes or cancels.

### 15.2 iCloud-backed assets

The selected representation may not exist locally when the user confirms the picker.

The import coordinator must handle:

- preparation/download progress;
- temporary provider URLs;
- cancellation before native import begins;
- changing or unknown size;
- transient network failure;
- process interruption;
- a source that disappears before retry.

No UI success is shown until Rust commits the encrypted original and private catalog record.

### 15.3 Live Photos, RAW, and paired resources

The separate **Full Live Photos (Photos access)** action uses the immutable
[`format/LIVE_PHOTO_BUNDLE_V1.md`](format/LIVE_PHOTO_BUNDLE_V1.md) Original stream.
It requests read-write Photos access with the existing prompt lease and requires
the selected `PHAsset` to be readable. A limited selection must include that
asset. The picker grant alone does not grant full PhotoKit access.

The **Live Photo packages** action imports `.churlive` files from Files through a
coordinated source lease and the media pipeline. It does not request Photos
access or copy the complete package into plaintext scratch. It validates the
complete resource table and hashes before the vault commit. This path supports
packages exported on Android. **Documents and files** remains an explicit opaque
file import; use **Live Photo packages** to enable media playback and Photos
restoration for these packages.

Capture enumerates every `PHAssetResource`, writes each resource in bounded,
sequential chunks, records its public role, filename, UTI, byte length and SHA-256,
and checks the fresh asset inventory and modification date before publishing.
It preserves the original photo, paired movie with audio, edited resources and
unknown sidecars. Errors and cancellation remove partial output. A provider-only
`PHLivePhoto` cannot prove resource completeness and is not a full-import fallback.

Previews use the selected photo range. The private player reads only the selected
paired-video range, including its audio tracks. Files export preserves all resources
inside the complete portable bundle. The iOS UI does not export separate resource
files. Photos restoration submits every resource to
one `PHAssetCreationRequest`, after the public role-combination preflight. An
unsupported combination fails explicitly; it must not drop edits or sidecars.

The default selection-only photo/video action can still provide a single display
representation. Its existing warning states that this is not a complete compound
archive. RAW+JPEG, spatial media, and other compound types remain subject to that
limit unless a separate format specifies their resource contract.

### 15.4 Source deletion

After an import commits, Chur offers the choice of `DESIGN.md` §15.3 once for the batch, and only for the items whose import committed. Keep original is the default and asks for nothing. Review source deletion asks for read-write Photos access (`NSPhotoLibraryUsageDescription`) at that moment, fetches the picked assets by the identifiers the picker returned, and deletes them through `PHPhotoLibrary.performChanges`, where Photos shows the items and asks before it deletes them. Deleted items go to Recently Deleted. An asset outside the access the user granted, including a limited selection without it, is not found, and the outcome names the Photos app for the rest. A refusal of either request deletes nothing.

Default import stays selection-only (§15.1). Full Live Photo import (§15.3) does not offer source deletion. The owner chose in-app deletion over an explanation alone. The Photos identifiers stay in memory until the user answers and are never logged (§28).

---

### 15.5 Public camera

The public Camera screen uses an embedded AVFoundation capture session. Camera permission controls the preview. The first video with sound requests microphone access. A denial permits an explicitly silent recording. Capture uses JPEG photos and H.264/AAC QuickTime movies. Prefer the supported 1080p/30 profile; lower supported session presets provide fallback. A serial queue owns capture configuration and finalization.

Completed files are validated and atomically moved into `Documents/public/camera/`, which remains in normal platform backup. Existing JPEGs remain readable. There is no count or total-byte quota. Failed files remain pending for recovery. The Kotlin/Swift bridge carries file paths, bounded thumbnail references, and metadata, never video byte arrays. The native player is released when the viewer closes. Export to Photos or a share sheet requires a separate action. Backgrounding stops recording and the capture session. Permission callbacks use generation checks. The whole-app gate and private session teardown remain unchanged.

## 16. Files import and security-scoped URLs

Files selected through document pickers may provide security-scoped URLs.

The platform adapter MUST:

- start security-scoped access only for the minimum operation;
- stop access in all success, failure, and cancellation paths;
- avoid persisting the URL as a private identifier;
- pass a file descriptor or bounded read abstraction to the Rust data plane;
- detect seekability instead of assuming it;
- avoid copying complete content into Swift `Data`;
- avoid plaintext temporary files solely to gain seekability.

A non-seekable representation may be imported sequentially. Rust container completeness does not require a trusted total length before streaming begins.

---

## 17. Metadata and derived assets

Rust owns canonical metadata serialization and private persistence. Apple frameworks MAY perform probing, decoding, or transcoding when system codecs are required.

```text
Photos / ImageIO / AVFoundation
    probe or decode selected source
            ↓
transient normalized values
            ↓
Rust validates, canonicalizes, encrypts, and stores
```

Rules:

- private metadata never enters `UserDefaults`, SwiftData, Core Data, scene restoration, or analytics;
- derived assets reference the parent content revision;
- thumbnail, waveform, OCR, or poster-frame failure does not invalidate a committed original;
- each derived asset is encrypted independently;
- metadata updates use a new stream revision and fresh nonce prefix;
- native framework errors are redacted before entering shared state.

The first release does not need to bundle every HEIF, RAW, ProRes, HDR, or spatial codec in Rust.

---

## 18. Private image pipeline

Compose private images use a bounded session cache and iOS decoding adapters where required.

```text
Compose request
    ↓
opaque session/object model
    ↓
private authenticated derivative loader
    ↓
Rust authenticated thumbnail or preview reader
    ↓
Skia / ImageIO / platform decoder
    ↓
session-scoped bitmap cache
```

Requirements:

- no shared public/private disk cache;
- private disk cache disabled or ciphertext-only;
- bounded memory cache scoped to one session generation;
- cache key contains an opaque session reference, not a path or filename;
- grids use encrypted thumbnails rather than full originals;
- viewer requests a suitable preview before full-resolution ranges;
- all private images and decoded surfaces are invalidated during lock;
- the decoder does not receive the encrypted-object path as an ordinary image file.

Every native image cache must participate in the same session generation and lock cleanup.

---

## 19. Video and audio playback

AVFoundation integrates through `AVAssetResourceLoaderDelegate` backed by a Rust `ObjectReader`.

```text
AVPlayer
   ↓ custom asset URL/resource loading request
ChurAssetResourceLoader
   ↓ requested offset and length
ObjectReader.readAt(handle, offset, bounded buffer)
   ↓
Rust authenticates required chunks
   ↓
requested plaintext range
```

### 19.1 Resource-loader behavior

The adapter MUST:

- bind to one session generation;
- fill `contentInformationRequest` from the authenticated content information defined in [`interop/FFI_CONTRACT.md`](interop/FFI_CONTRACT.md) §6.1, and publish nothing for an object whose final commit has not validated;
- validate offset and length before allocation;
- service requests on a dedicated serial executor/queue or otherwise preserve ordering rules;
- support request cancellation;
- close native readers idempotently;
- stop responding immediately after lock;
- translate session, integrity, and I/O failures without private strings;
- avoid publishing private title/artwork to Now Playing or external surfaces.

### 19.2 Seeking and verification

Playback consumes `VerifiedRange`: every returned chunk passed AEAD authentication. It does not prove the complete object exists.

Export, repair, backup, and migration apply `CompleteVerifiedObject` policy separately.

### 19.3 Player lifecycle

Before private UI is removed, locking MUST:

1. pause and stop playback;
2. detach the player layer/view;
3. cancel outstanding resource-loading requests;
4. invalidate Rust reader handles;
5. clear bounded decrypted buffers;
6. release audio session and Now Playing metadata where used;
7. prevent picture-in-picture or external playback from continuing.

Private picture-in-picture, AirPlay, route sharing, and lock-screen controls are disabled in v1 unless separately reviewed and explicitly enabled.

### 19.4 Audio

Audio may use AVPlayer over the same resource-loader design. Waveforms and cover art are encrypted derived assets. A sequential Rust reader MAY be added for long recordings when benchmarks justify it.

---

## 20. Export and sharing

Export destinations include:

- user-selected Files destination;
- save-to-Photos flow;
- `UIActivityViewController` through protected scratch;
- encrypted full backup and selective archives.

### 20.1 Direct destination export

Preferred when the destination supports a file handle and failure cleanup:

```text
Rust verified/decrypting export
        ↓
platform destination handle
        ↓
commit or remove partial destination
```

Integrity failure must not leave a successful-looking partial export.

Album export selects a folder once, retains security-scoped access for the operation, and coordinates direct descriptor writes to the selected file provider. It creates a new album tree without overwriting existing files and publishes each final name only after verified export. It does not stage the album in app-private plaintext scratch. [`product/ALBUM_EXPORT.md`](product/ALBUM_EXPORT.md) owns the batch and partial-result contract.

### 20.2 Activity-view-controller scratch

When a share provider requires a file URL:

- create an app-private randomly named temporary file;
- apply the strongest compatible file protection;
- exclude it from backup;
- present only after complete verification succeeds;
- delete it immediately after use or timeout;
- clean interrupted files on next launch;
- avoid private names in the temporary URL where recipient UX permits.

A recipient app receives plaintext by user request. Chur cannot force it to preserve confidentiality or delete the data.

### 20.3 Save to Photos

Saving to Photos is an explicit plaintext export. The user must understand that the resulting asset is governed by Photos/iCloud policy rather than Chur.

### 20.4 Pasteboard

Private filenames, captions, recovery material, keys, or media MUST NOT enter the pasteboard implicitly. Explicit copy actions require separate UX and privacy review.

---

## 21. Locking and scene lifecycle

Locking is a security transaction, not a view transition.

```text
UnlockedSession
      ↓ trigger
Locking
      ├── cover every active scene
      ├── reject new private work
      ├── stop AVPlayer and decoders
      ├── cancel/settle operations
      ├── increment Rust generation
      ├── zeroize session secrets
      ├── invalidate native handles
      ├── close private catalog
      ├── clear caches
      ├── destroy private graph/back stack
      └── return to PublicLocked
```

### 21.1 Triggers

- explicit lock;
- panic lock;
- inactivity timeout;
- scene backgrounding according to policy;
- protected data becoming unavailable;
- vault switch;
- platform-key failure;
- unrecoverable integrity policy;
- process termination.

### 21.2 Scene phases

The scene bridge treats active, inactive, and background transitions conservatively.

Required behavior:

- cover private content before a background snapshot can be useful;
- cancel an authentication callback whose originating request is no longer valid;
- do not restore a private route when a scene reconnects;
- coordinate multiple scenes explicitly or disable multi-window support until a secure design exists;
- keep locking idempotent under repeated lifecycle events.

The lock runs when the scene resigns active, so leaving the app locks at once (`DESIGN.md` §14.4). A request that the app made itself also holds the lock off while it is up, because the scene phases cannot tell it from the user leaving; the cover still goes on:

- the photo picker, the document picker, and the share sheet can take the scene out of the foreground, for example when a file provider opens. The lock stays off until they return, and the inactivity timeout of `DESIGN.md` §14.4 is the backstop for a user who walks away from one;
- a system prompt only makes the scene resign active: the Local Authentication sheet of the device check before a recovery phrase (`DESIGN.md` §17.1), the Photos access and delete alerts of §15.4, and the local network alert of §27. The app cannot see the local network alert, so its prompt lasts for the whole connection run that can bring it, also when no alert shows (§27). If the scene enters the background while one of these prompts is up, or after one that was up when the scene resigned active has ended, the user left: every such prompt ends and the vault locks at once. An answer that arrives after that belongs to no session, and the app shows nothing for it.

### 21.3 Multi-scene policy

The initial release SHOULD support one active application scene only, or otherwise guarantee that all scenes share one session generation and lock atomically.

A second scene MUST NOT retain private content after the first scene locks.

---

## 22. Scene snapshot and capture privacy

### 22.1 App switcher snapshot

A neutral privacy/public surface is displayed before the scene enters background or becomes snapshot-eligible.

The snapshot MUST NOT contain:

- thumbnails;
- filenames;
- viewer content;
- album names;
- search queries;
- real/decoy indicators;
- authentication errors.

### 22.2 Screenshot limitations

iOS does not provide a universal public equivalent to Android `FLAG_SECURE` for arbitrary application content.

Chur MAY:

- observe platform capture-state changes;
- warn the user;
- obscure private content during detected recording or mirroring;
- cover the scene while inactive/backgrounded;
- disable product features that mirror private content.

Chur MUST NOT promise complete screenshot prevention. External cameras, compromised devices, and system behavior remain outside the guarantee.

Unsupported private hacks that rely on secure text-entry implementation details SHOULD NOT be used as a security boundary.

### 22.3 External surfaces

Private content is not exposed to:

- widgets;
- Spotlight indexing;
- Siri suggestions;
- App Intents;
- Live Activities;
- lock-screen controls;
- picture-in-picture;
- AirPlay;
- Handoff;
- pasteboard;
- notification previews;

unless a future capability receives its own threat model and explicit opt-in.

---

## 23. Public shell and discreet presentation

The public shell is a genuine functional utility surface with independent public persistence.

### 23.1 Alternate icons

iOS uses user-selected alternate application icons through `setAlternateIconName`. See [ADR-0070](adr/0070-public-utilities-and-configured-entry.md).

Requirements:

- the user explicitly initiates the change;
- the change is reversible;
- icons accurately represent an allowed public-shell presentation;
- the private-vault capability remains disclosed to App Review;
- icon state does not reveal real/decoy identity;
- Chur does not claim to hide its identity from Settings, App Store purchase history, device management, backups, or forensic inspection.

The bundle display name is not treated as a freely dynamic disguise mechanism. Any product naming variation requires review and store-compliant packaging.

### 23.2 Review transparency

Discreet from casual observation does not mean hidden from platform review.

Review notes and test credentials must provide access to:

- the public shell;
- real vault behavior;
- decoy behavior if shipped;
- alternate icon/presentation settings;
- recovery and platform-authentication flows.

No dormant or reviewer-only behavior is allowed.

---

## 24. Notifications

User notifications are neutral by default.

They MUST NOT include:

- private filenames or album names;
- images, artwork, or waveforms;
- object counts tied to private state;
- real/decoy identity;
- unlock failure details;
- private deep-link parameters;
- recovery material.

Notification actions open the public locked shell unless an authenticated session remains valid under explicit policy.

Likely notification categories:

- user-requested encrypted import completed;
- encrypted backup transfer requires attention;
- generic operation failed;
- public-shell reminder.

Notification service extensions are not introduced in v1.

---

## 25. Background execution

### 25.1 Allowed while locked

- upload already encrypted immutable objects;
- download ciphertext into incoming/quarantined storage;
- resume opaque background URLSession transfers;
- delete expired ciphertext cache;
- reconcile non-secret transfer bookkeeping;
- run startup/background cleanup that requires no root secret.

### 25.2 Not allowed in v1 while locked

- interactive Keychain/biometric authorization;
- unwrap `VaultRootSecret` for convenience;
- decrypt thumbnails;
- create previews, OCR, waveforms, or semantic indexes;
- mutate private metadata;
- import arbitrary plaintext in the background;
- expose private notifications.

### 25.3 Background URLSession

Background transfer identifiers and task descriptions contain opaque transfer IDs only. They MUST NOT contain filenames, albums, object keys, decrypted manifests, or real/decoy identity.

Downloaded ciphertext is not committed into visible private state until Rust validates it in an authenticated session.

### 25.4 BGTaskScheduler

BG tasks are used for policy-approved maintenance and ciphertext operations. Expiration handlers cancel work and leave a recoverable transaction state.

No BG task assumes protected files or Keychain items are available merely because the process is running.

---

## 26. Extensions and App Groups

Widgets, Share Extensions, File Provider extensions, and other targets increase the secret and filesystem boundary.

They are excluded from v1 unless separately specified. The implemented Share Extension is specified by [ADR-0064](adr/0064-receive-system-shares.md) and [Share to Chur](product/INCOMING_SHARES.md). Other extension types remain excluded.

### 26.1 Share Extension considerations

A Share Extension cannot simply open the main vault:

- interactive user presence may be unavailable or fragile;
- extending the Keychain access group broadens access;
- App Group storage broadens the filesystem boundary;
- the extension may be terminated while holding plaintext;
- private catalog concurrency becomes more complex.

Chur uses a dedicated encrypted staging protocol and main-app finalization. The extension receives an independent public encryption key, not a vault root or private Keychain access group. The main app creates the device-local receiving key on its first foreground launch; this is an explicit exception for ingress preparation and does not create a vault. The App Group stores opaque encrypted files and public key material only. The [iOS host contract](../apps/iosApp/README.md#incoming-system-shares) records the threat model, protection classes, retention, bounds, and signing prerequisite. Complete envelope authentication precedes exposing any source to the native importer. Plaintext media scratch is permitted only for the existing URL-only codec APIs, under the existing shared caps and lock cleanup policy. Documents and text stream without scratch.

### 26.2 Widgets and intents

Public-shell widgets MAY be possible later. Private-vault widgets, search intents, and shortcuts are disabled unless they can avoid private persistence and external indexing.

---

## 27. Direct peer networking

Synchronization is a user-started direct connection between two unlocked foreground devices. Native Rust owns bounded TCP IO, transcript-bound invitation keys, authenticated frames, signed history, key delivery, and complete downloaded-object verification. The shared coordinator exchanges roles so both devices receive updates. No account, HTTP sync endpoint, cloud store, relay, background task, saved endpoint, or transport-token file exists.

`NSLocalNetworkUsageDescription` explains direct device synchronization. iOS may display its system local-network prompt during an explicit connection. The controller brackets that prompt; leaving the app still locks the vault and destroys the native connection. No network connection is started at launch or unlock. The app declares no sync refresh task or background fetch mode.

Invitations and connections are scoped to the current unlocked identity. File protection and platform backup exclusions continue to apply to the private vault and resumable ciphertext staging. See [SYNC_PROTOCOL_V1.md](sync/SYNC_PROTOCOL_V1.md).

## 28. Logging, analytics, and crash reporting

Kermit and native logging are wrapped by a privacy-safe facade.

Forbidden values include:

- Photos identifiers;
- security-scoped URL;
- file path or filename;
- EXIF/GPS;
- album, tag, or query;
- Keychain service/account identifier if correlating a vault;
- password or recovery material;
- root, collection, object, or device secret;
- private navigation route;
- real/decoy identity;
- unredacted Security/AVFoundation errors containing input details.

Preferred structured events:

```text
IMPORT_STARTED
IMPORT_COMMITTED
IMPORT_CANCELLED
IMPORT_FAILED_PROVIDER
SESSION_LOCKED_BACKGROUND
PLATFORM_KEY_INVALIDATED
PROTECTED_DATA_UNAVAILABLE
OBJECT_INTEGRITY_FAILED
NATIVE_API_INCOMPATIBLE
```

Crash reports MUST exclude screenshots, app-private attachments, databases, object containers, and memory snapshots. Native symbols can be uploaded separately for symbolication.

---

## 29. Error mapping

iOS platform conditions map onto the stable codes registered in [`ERROR_MODEL.md`](ERROR_MODEL.md). This layer names conditions; it MUST NOT introduce a code of its own.

| iOS condition | Stable code |
| --- | --- |
| `LAError.userCancel`, `userFallback`, or a cancelled task | `CANCELLED` |
| `LAError.biometryNotEnrolled`, `passcodeNotSet`, or `biometryLockout` | `PLATFORM_KEY_UNAVAILABLE` |
| Keychain item lost, or `biometryCurrentSet` invalidated it | `PLATFORM_KEY_INVALIDATED` |
| protected data unavailable while the device is locked | `PROTECTED_DATA_UNAVAILABLE` |
| security-scoped access denied, or Photos authorization denied | `PERMISSION_DENIED` |
| provider returned no file representation, or the asset disappeared | `NOT_FOUND` |
| provider stream cannot seek, so a coordinated copy is required first | `SOURCE_NOT_SEEKABLE` |
| iCloud-backed asset must download before it can be read | `SOURCE_DOWNLOAD_REQUIRED` |
| destination is unwritable, or the volume is full | `STORAGE_UNAVAILABLE` |
| handshake rejection per §30.5 | `ABI_INCOMPATIBLE` |
| any other `NSError` from file or provider I/O | `IO_FAILURE` |

`SOURCE_NOT_SEEKABLE` and `SOURCE_DOWNLOAD_REQUIRED` are both derived from the source capability model in [`interop/MEDIA_PIPELINE.md`](interop/MEDIA_PIPELINE.md) §3, so the shared import use case branches identically on iOS and Android.

Internal details may appear in privacy-reviewed local diagnostics, but user-facing errors must not reveal whether a real, decoy, absent, or corrupted vault matched a credential.

---

## 30. Kotlin/Native and Swift interop

### 30.1 Shared framework

The KMP application is packaged as an Apple framework/XCFramework consumed by the iOS target.

Initial direction:

- Objective-C framework interop for broad stability;
- selective Swift Export for APIs where it materially improves Swift ergonomics;
- no secret-bearing public API types;
- generated headers checked into build artifacts or reproducibly generated;
- API compatibility verified in CI.

The Swift-facing surface SHOULD remain small:

```text
create application host
forward scene/lifecycle signals
present native picker/auth/share flow
bind platform adapters
receive redacted UI effects
```

### 30.2 Rust packaging

The Rust core is linked once through a dedicated native artifact.

The build SHOULD:

- pin Rust and Xcode toolchains;
- use Cargo lockfiles;
- build approved device/simulator slices;
- create a deterministic XCFramework or static-library package where practical;
- restrict exported symbols;
- generate/verify C headers and module maps;
- archive dSYM/native symbols;
- scan licenses and dependency advisories;
- prevent debug libraries and assertions from entering release archives.

### 30.3 Single-runtime rule

The app MUST NOT accidentally embed separate Rust runtimes through both the Kotlin framework and a second native framework.

If AVFoundation calls the Rust data plane directly, it links to the same runtime and handle registry used by KMP.

### 30.4 Control and data planes

Both planes cross the same hand-written C ABI frozen by [ADR-0016](adr/0016-freeze-the-v1-c-abi.md), reached from Swift through the KMP `expect`/`actual` adapter or directly. Control-plane operations carry small structured records:

- unlock/lock;
- queries;
- operation progress;
- migration state;
- stable errors;
- opaque handles.

The media data plane uses a stable C ABI:

- opaque integer handles;
- bounded native buffers;
- `read_at`;
- explicit close/cancel;
- no whole-file Swift `Data` values.

### 30.5 Native API handshake

At startup, before any vault opens, Swift or Kotlin calls the handshake exports frozen in [`interop/FFI_CONTRACT.md`](interop/FFI_CONTRACT.md) §2 and verifies the same five facts as Android:

- native API version, the `chur_abi_version_major`/`chur_abi_version_minor` pair; a differing major value is rejected;
- the supported object-format range from `chur_object_format_min`/`chur_object_format_max`;
- the supported key-slot range from `chur_key_slot_format_min`/`chur_key_slot_format_max`;
- the build flavor from `chur_build_flavor`; debug assertions or test hooks are rejected in a release archive;
- the required feature flags from the `chur_capabilities` bitmask.

Any rejection reports `ABI_INCOMPATIBLE` ([`ERROR_MODEL.md`](ERROR_MODEL.md)), fails closed before any vault opens, and MUST NOT be retried in the same process. Because the AVFoundation adapter and the Kotlin framework share one runtime (§30.3), the handshake runs once per process.

---

## 31. Concurrency and memory

- SwiftUI and UIKit mutations occur on the main actor.
- Keychain and authentication callbacks are converted into cancellable structured operations.
- Rust I/O and Argon2id never block the main thread.
- AVAsset resource requests use a dedicated executor/queue.
- Rust never calls back into Swift; operation progress is polled from the operation handle per [`interop/FFI_CONTRACT.md`](interop/FFI_CONTRACT.md) §10 and republished on the main actor.
- Repeated native callbacks use bounded buffers and autorelease scopes where necessary.
- Complete media never becomes one Swift `Data` or Kotlin `ByteArray`.
- Password and device-secret buffers are mutable, bounded, and cleared best effort.
- Secret bytes are never converted to `String`.
- Lock cancellation outranks ordinary operation completion.
- Swift tasks holding session handles are cancelled when generation changes.

The architecture must remain safe under races between:

- scene backgrounding and authentication completion;
- lock and AVFoundation range response;
- lock and import commit;
- protected-data loss and catalog I/O;
- background URLSession callback and vault deletion;
- picker cancellation and file-representation creation;
- app termination and scratch cleanup.

---

## 32. Deep links and URL handling

Deep links, universal links, notification routes, and URL schemes MUST default to the public locked shell.

They MUST NOT encode:

- private object IDs;
- filenames;
- album names;
- queries;
- real/decoy identity;
- active session handles;
- recovery material.

A future authenticated link may carry an opaque one-time action token, but it still requires local session authorization before resolving private content.

URL handlers must reject oversized and malformed inputs before allocation or navigation.

---

## 33. Accessibility and localization

Requirements:

- VoiceOver can complete public, unlock, recovery, and panic-lock flows;
- accessibility labels avoid unnecessary private filenames;
- privacy covers remain above private accessibility elements;
- authentication wording is understandable but non-oracular;
- Dynamic Type and display changes do not expose private content behind overlays;
- locale formatting never changes canonical Rust serialization;
- public shell and private vault remain separate in restoration and indexing;
- panic lock remains reachable without precision gestures.

Chur does not claim protection from malicious accessibility, keyboard, or screen-reading software on a compromised unlocked device.

---

## 34. Performance and resource budgets

Benchmarks are required for:

- cold launch before Kotlin/Rust initialization;
- time to render the public shell;
- LocalAuthentication-to-library latency;
- Argon2id latency and memory pressure;
- photo and multi-gigabyte video import;
- iCloud-backed source preparation;
- random AVPlayer seek latency;
- thumbnail-grid scrolling;
- Swift/Kotlin/Rust copy count;
- private-catalog query latency;
- lock completion latency;
- memory pressure and cache eviction;
- application archive size.

Use Instruments and signposts with privacy-safe identifiers. Profiling output MUST NOT include filenames, paths, metadata, keys, or private screenshots.

Optimization must not bypass authentication, integrity verification, buffer bounds, Data Protection, or session invalidation.

---

## 35. Testing strategy

### 35.1 Shared and unit tests

- UDF reducers and ViewModels;
- lock-state transitions;
- redacted error mapping;
- public/private navigation separation;
- backup-policy decisions;
- platform capability mapping;
- fake picker and file adapters;
- player coordination;
- session invalidation.

### 35.2 XCTest and integration tests

- Keychain item creation, lookup, deletion, and policy mapping;
- authentication cancellation and context invalidation;
- password/recovery re-enrollment after Keychain failure;
- protected-data unavailable behavior;
- PhotosPicker/file-representation import;
- security-scoped URL access cleanup;
- AVPlayer random seek and lock interruption;
- scene-cover behavior;
- backup-exclusion attributes;
- process termination during import/export;
- scratch cleanup after relaunch;
- notification redaction;
- real/decoy platform-state separation.

### 35.3 Physical-device matrix

Some properties require real devices:

- Face ID and Touch ID behavior;
- passcode removal/change;
- `biometryCurrentSet` invalidation;
- Data Protection after physical device lock;
- protected-data availability transitions;
- background URLSession restoration;
- iCloud-backed Photos imports;
- memory pressure;
- device performance for Argon2id and media.

Simulator tests remain useful for deterministic UI, interop, and corruption scenarios but cannot validate every hardware-backed behavior.

### 35.4 Security fault injection

- stale reader after lock;
- Keychain item missing or malformed;
- protected file inaccessible;
- storage full before final commit;
- process kill between object finalize and catalog commit;
- picker representation truncated;
- resource-loader request cancelled mid-chunk;
- backup restore without device slot;
- partial share scratch;
- log scanning with known private test canaries.

---

## 36. CI and release gates

iOS CI SHOULD include:

```text
Kotlin/KMP unit tests
Compose UI tests where supported
Swift formatting/lint policy
XCTest
Rust unit/property/fuzz tests
cargo fmt / clippy
Apple framework and XCFramework builds
header/module-map verification
device/simulator slice inspection
release archive build
dSYM/native symbol validation
privacy manifest validation
license and dependency audit
secret/log leakage tests
```

Release is blocked when:

- Kotlin/Swift/native API versions disagree;
- the archive embeds duplicate Rust runtimes;
- an approved slice is absent or an unexpected slice ships;
- backup exclusions or file-protection classes are wrong;
- scene snapshots reveal private test content;
- private data appears in logs, state restoration, or crash attachments;
- platform-slot recovery has not been exercised;
- Rust format vectors fail on iOS;
- AVFoundation readers remain usable after lock;
- privacy manifest or store declarations are incomplete;
- security invariants lack required tests.

Production claims require independent review of the Rust core, Keychain slot integration, import/export paths, AVFoundation data plane, and scene privacy.

---

## 37. App Store, privacy, and compliance

### 37.1 Review disclosure

App Review receives complete documentation and access to all significant behavior, including the private vault, decoy vault, discreet presentation, alternate icons, recovery, and authentication flows.

The public shell is not used to conceal dormant behavior from review.

### 37.2 Privacy manifest and data declarations

The application must maintain an accurate privacy manifest and required-reason API declarations for the APIs actually used by the final implementation.

Store privacy answers must reflect:

- that synchronization is direct P2P and no account exists;
- whether diagnostics leave the device;
- whether any analytics are collected;
- whether Photos access is selection-only, and that read-write access is requested only for source deletion (§15.4);
- that local network access is requested only for an explicit direct device connection (§27);
- that user content is not linked to an account;
- retention and deletion behavior.

Private media and metadata are not used for tracking or advertising.

### 37.3 Encryption export compliance

The release process must answer Apple encryption/export-compliance questions accurately. Legal classification, the storefront and jurisdiction list, and any required filings belong to the compliance record in [`assurance/RELEASE_GATES.md`](assurance/RELEASE_GATES.md#compliance), which is owned by the repository maintainer and blocks Gate 3. They are not cryptographic design decisions, and a market requirement MUST NOT change an algorithm, a key length, a slot type, or a published constant.

### 37.4 Security claims

The forbidden-claim list and the shared store answers are owned by [`product/DISCREET_MODE.md`](product/DISCREET_MODE.md) so that Apple and Google receive the same facts. Marketing MUST NOT exceed that list, and the answers given here MUST match the ones given to Google Play in [`ANDROID.md`](ANDROID.md) §37.

---

## 38. Implementation sequence

### Phase A — shell and native handshake

- UIKit app skeleton;
- Compose host;
- public shell;
- platform contracts;
- Kotlin/Rust API handshake;
- locked-only lifecycle and scene cover;
- public JSON/preferences persistence.

### Phase B — recoverable local unlock

- password/recovery slot through Rust;
- Keychain device slot;
- LocalAuthentication flow;
- invalidation and re-enrollment tests;
- secure graph creation/destruction;
- strict Data Protection setup.

### Phase C — photo vault

- PhotosPicker import;
- file-representation bridge;
- encrypted thumbnails;
- private authenticated image loader;
- library and viewer;
- verified export;
- atomic lock and cache clearing.

### Phase D — video and audio

- AVAsset resource loader;
- random seek;
- audio playback;
- waveform/poster derived assets;
- large-file fault injection and Instruments benchmarks.

### Phase E — decoy and discreet presentation

- independent decoy Keychain items and storage namespaces;
- public utility completeness;
- scene/notification privacy;
- alternate icons after review and testing.

### Phase F — ciphertext sync

- background URLSession transfers;
- resumable encrypted objects;
- opaque signed operation logs;
- restore and device enrollment;
- no background plaintext work by default.

---

## 39. Required iOS ADRs

Before production implementation is frozen, record decisions for:

1. minimum supported iOS version;
2. Xcode, Swift, Kotlin, and Rust toolchain versions;
3. SwiftUI representable versus UIKit root hosting model;
4. Objective-C interop versus selective Swift Export surface;
5. Rust static-library/XCFramework packaging and single-runtime enforcement;
6. exact Keychain accessibility and access-control combinations;
7. device-secret platform-slot representation;
8. LocalAuthentication reuse and fallback policy;
9. Data Protection classes by file category;
10. iCloud/device-backup inclusion and exclusion rules;
11. SQLCipher build and linkage on Apple targets;
12. AVAsset resource-loader queue and buffer ownership;
13. background URLSession and BGTask policy;
14. multi-scene support or explicit prohibition;
15. alternate icon and public-shell presentation policy;
16. screenshot/capture response policy;
17. analytics/crash provider and redaction guarantees;
18. privacy manifest and required-reason API inventory;
19. baseline performance budgets.

---

## 40. iOS security checklist

Before an iOS release candidate:

- [ ] Every launch and process restoration starts in `PublicLocked`.
- [ ] Private navigation, viewer, and player state are never restored.
- [ ] Keychain stores only short platform secret material, not media keys.
- [ ] Password/recovery unlock works after Keychain invalidation or device restore.
- [ ] Real and decoy Keychain identifiers and namespaces are unrelated.
- [ ] UserDefaults, Room public tables, SwiftData, and Core Data contain no private metadata.
- [ ] Key-slot, catalog, object, and scratch files have reviewed Data Protection classes.
- [ ] Backup excludes plaintext and nonportable state.
- [ ] Restored ciphertext requires a valid portable recovery slot.
- [ ] Photos and Files imports do not load complete videos into Swift/Kotlin memory.
- [ ] Security-scoped URL access is balanced in every path.
- [ ] AVFoundation readers fail with `SESSION_EXPIRED` after lock.
- [ ] Scene snapshots contain only neutral public/privacy UI.
- [ ] Capture policy makes no unsupported prevention claim.
- [ ] Now Playing, AirPlay, PiP, notifications, Spotlight, widgets, and intents expose no private data.
- [ ] Scratch exports are protected, backup-excluded, and cleaned after interruption.
- [ ] Logs and crash reports pass private-canary scanning tests.
- [ ] The release archive contains one compatible Rust runtime and correct slices.
- [ ] Native API handshake fails closed on incompatibility.
- [ ] Cross-platform golden vectors pass on iOS.
- [ ] Privacy manifest, store privacy answers, and encryption compliance are complete.

---

## 41. References

- [Chur error model](ERROR_MODEL.md) — the sole registry of error codes and values
- [Rust-KMP FFI contract](interop/FFI_CONTRACT.md) — exports, handles, handshake, and read semantics
- [iOS integration contract](interop/IOS_INTEGRATION.md)
- [Media pipeline contract](interop/MEDIA_PIPELINE.md)

- [Chur README](../README.md)
- [Chur system architecture](ARCHITECTURE.md)
- [Chur Android platform architecture](ANDROID.md)
- [Keychain Services](https://developer.apple.com/documentation/security/keychain-services)
- [LocalAuthentication](https://developer.apple.com/documentation/localauthentication)
- [Data Protection](https://support.apple.com/guide/security/data-protection-overview-secf6276da8a/web)
- [PhotosPicker](https://developer.apple.com/documentation/photosui/photospicker)
- [AVAssetResourceLoaderDelegate](https://developer.apple.com/documentation/avfoundation/avassetresourceloaderdelegate)
- [BackgroundTasks](https://developer.apple.com/documentation/backgroundtasks)
- [Background URLSession](https://developer.apple.com/documentation/foundation/urlsessionconfiguration/background(withidentifier:))

---

## 42. Summary

The iOS implementation is a thin, security-sensitive UIKit host around shared KMP/CMP application code and a Rust-owned vault runtime.

Its central obligations are:

```text
Authorize Keychain secret release without becoming the key hierarchy.
Provide bounded Photos, Files, and AVFoundation integration without owning vault bytes.
Apply Data Protection, scene-cover, backup, and notification policy consistently.
Invalidate every private operation on lock.
Keep public-shell persistence completely separate from private-vault state.
```

When an iOS convenience conflicts with Rust ownership, recoverability, integrity, or deterministic locking, the security invariant wins.

### Export acceptance and ownership

The writer owns each temporary file until the main queue accepts it into the
current scene. The scene must have a presenter and the file must exist. A
cancelled generation, a missing scene, or an immediate rejection returns
failure to the writer. The writer discards rejected files and closes the
descriptor on every path. The scene owns accepted files until completion,
cancellation, or expiry. Acceptance does not prove that the user saved a copy.
A failed scratch reset disables new exports until a reset succeeds.
