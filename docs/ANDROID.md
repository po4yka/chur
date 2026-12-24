# Chur Android Platform Architecture

> **Status:** Proposed platform architecture for implementation  
> **Audience:** Android, KMP, Rust, security, QA, and release-engineering contributors  
> **Last updated:** 2026-10-16\
> **Related:** [Project README](../README.md) · [System architecture](ARCHITECTURE.md) · [iOS architecture](IOS.md)

Chur is a local-first private media archive with a functional public shell and a Rust-owned encrypted vault. This document defines the Android-specific implementation boundary: application startup, platform services, Android Keystore integration, biometric authorization, storage placement, media import and playback, lifecycle locking, task privacy, background execution, native packaging, testing, and release requirements.

The system architecture remains authoritative for cryptographic formats, key hierarchy, object containers, integrity, private catalog ownership, migrations, real/decoy separation, and synchronization semantics. Android code MUST NOT reimplement those rules.

Chur has a pre-release implementation; see [implementation status](IMPLEMENTATION_STATUS.md). Nothing in this document is a completed audit or a production security guarantee.

---

## 1. Normative language

The key words **MUST**, **MUST NOT**, **REQUIRED**, **SHOULD**, **SHOULD NOT**, and **MAY** describe platform requirements.

Individual statements are classified as **Decision**, **Invariant**, **Proposal**, **Deferred**, or **Non-goal**, defined once in [`README.md`](README.md#statement-classification). An **Invariant** here is a property every Android implementation preserves. The status of this document as a whole is in its header and uses the document-status vocabulary of the same file.

Byte-exact cryptographic behavior belongs to dedicated Rust format specifications. Android owns platform policy and transport to the Rust boundary, not vault bytes.

---

## 2. Android responsibilities

The Android target owns:

- process and activity startup;
- Compose host creation and edge-to-edge window setup;
- lifecycle and device-lock signals;
- Android Keystore key operations;
- `BiometricPrompt` and device-credential UX;
- Photo Picker, Storage Access Framework, and content-provider integration;
- file-descriptor acquisition and ownership transfer;
- Media3 playback integration;
- task, screenshot, notification, and clipboard privacy policy;
- app-private filesystem placement and backup exclusions;
- foreground-execution policy;
- Rust native library packaging for Android ABIs;
- Android-specific tests, performance measurement, and release checks.

Android MUST NOT own:

- private catalog schema;
- key-slot parsing;
- Argon2id parameters or execution;
- vault, collection, object, content, metadata, or preview keys;
- object-container serialization;
- nonce construction or AAD construction;
- integrity decisions;
- real/decoy classification in ordinary feature code;
- sync-operation canonicalization;
- private metadata persistence in Room, DataStore, `Bundle`, `SavedStateHandle`, preferences, or analytics.

---

## 3. Android baseline

| Area | Current implementation |
| --- | --- |
| Application ID | `dev.po4yka.chur` |
| Compile SDK | Android API 37.1 |
| Target SDK | Android API 37 |
| Minimum SDK | API 29, frozen by [ADR-0017](adr/0017-freeze-the-supported-device-set.md) |
| Kotlin | Kotlin 2.4.21 / K2 |
| UI | Compose Multiplatform 1.13.0 with Haze 2 vault chrome, hosted by a thin Android shell |
| Navigation | shared route state in `shared/app` |
| State | controllers, StateFlow, Flow, UDF |
| Public persistence | JSON Notes, platform shell preferences, public camera files |
| Images | authenticated derivatives, platform decoders, bounded session cache |
| Media | AndroidX Media3 |
| Background work | none; WorkManager is not used |
| Native core | Rust library through an isolated JNI/C-ABI adapter |
| Build | root Gradle scripts, version catalog, pinned NDK/toolchains |

Version numbers are implementation targets rather than protocol identifiers. Upgrading Android, Kotlin, Compose, Media3, the NDK, or Rust dependencies MUST NOT silently change vault bytes or security policy.

### 3.1 ABI policy

The initial development matrix SHOULD include:

- `arm64-v8a` for physical devices;
- `x86_64` for emulator and CI coverage where supported.

Support for 32-bit ABIs requires a separate size, performance, and maintenance decision. Release artifacts MUST fail the build when a declared ABI is missing its Rust library.

### 3.2 Device capability tiers

Chur distinguishes capability from policy:

```text
Baseline
    Android Keystore available
    secure lock screen available
    app-private storage available

Enhanced
    hardware-backed Keystore key
    strong biometric available

Maximum
    StrongBox-backed wrapping key available
```

A higher tier MAY improve protection of the platform wrapping key, but it MUST NOT alter the canonical vault format or make data unrecoverable without an explicit user choice.

---

## 4. Runtime architecture

```text
┌──────────────────────────────────────────────────────────────┐
│ Android process                                              │
│ Application · MainActivity · platform services               │
├──────────────────────────────────────────────────────────────┤
│ Compose Multiplatform host                                   │
│ public shell · session gate · private vault UI               │
├──────────────────────────────────────────────────────────────┤
│ KMP application layer                                        │
│ ViewModels · UDF · navigation · coordinators                 │
├──────────────────────────────────────────────────────────────┤
│ Android platform adapters                                    │
│ Keystore · biometrics · pickers · FDs · Media3 · lifecycle   │
├──────────────────────────────────────────────────────────────┤
│ Rust bridge                                                  │
│ control plane · opaque handles · streaming data plane        │
├──────────────────────────────────────────────────────────────┤
│ Rust Vault Runtime                                           │
│ keys · catalog · objects · media · integrity · migrations    │
└──────────────────────────────────────────────────────────────┘
```

The Android shell stays deliberately thin. Shared application code owns user-visible state and navigation; Android adapters expose capabilities through narrow KMP interfaces.

---

## 5. Module boundaries

```text
apps/androidApp/        ChurHost, MainActivity, pickers, shares, export, lock tile
shared/app/            shared screens and Android UI adapters
shared/feature-import/ descriptor contracts, decoder process, media/OCR APIs
shared/core-platform-keys/ Android Keystore and authentication adapters
shared/core-ffi/        NativeVault actual adapter to JNI
shared/core-vault/      private repository and session state
shared/core-sync/       ciphertext transport and sync orchestration
shared/feature-notes/   public Notes; no private module dependency
rust/crates/chur-jni/   JNI bridge
rust/crates/chur-ffi/   stable C ABI and one process-global registry
```

The host and designated platform source sets bind native APIs. There are no separate `core-platform-android/` or `core-media/` modules.

Feature modules MUST depend on interfaces in shared code. They MUST NOT import `android.security.keystore`, `BiometricPrompt`, Media3 `DataSource`, JNI symbols, or filesystem APIs directly.

Android does not use the direct data-plane path that [`interop/FFI_CONTRACT.md`](interop/FFI_CONTRACT.md) §1 permits for the iOS AVFoundation adapter: the Media3 `DataSource` reaches the reader through the JNI adapter and the shared KMP layer. This is a v1 packaging choice rather than a difference in the ABI, and the handle registry is the same process-global registry in both cases.

---

## 6. Application and activity startup

### 6.1 Application

Chur has no custom `Application` class. The process-scoped `ChurHost` does this work when the first component needs it. A custom class, if one is added, SHOULD perform only non-secret initialization:

1. configure privacy-safe logging;
2. initialize the long-lived public and platform dependency graphs;
3. load the Rust library and negotiate the native API version;
4. register process lifecycle signals;
5. schedule ciphertext-only cleanup or reconciliation that is safe while locked;
6. expose a fatal startup state if native compatibility checks fail.

The `Application` class MUST NOT unlock a vault, open the private catalog, derive password keys, preload private thumbnails, or restore private navigation.

### 6.2 Main activity

`MainActivity` is a thin `FragmentActivity` that:

- configures edge-to-edge rendering;
- installs Compose content;
- forwards lifecycle and window privacy signals;
- hosts `BiometricPrompt`, picker, export, and permission launchers;
- provides the Android platform composition root;
- renders a neutral surface before private state can be snapshotted.

The activity MUST always be able to start in `PublicLocked`, even when the previous process died with an open viewer or active player.

### 6.3 Process restoration

Android state restoration MAY restore:

- the public shell route;
- public notes and calculator history from public storage, and an open note draft from saved instance state; calculator and transition-code inputs are never saved;
- theme, locale, and non-secret preferences;
- an indication that an interrupted encrypted transaction requires Rust reconciliation.

It MUST NOT restore:

- private back-stack entries;
- filenames, album names, search queries, or object IDs;
- active reader handles;
- unlock credentials;
- a boolean revealing real versus decoy identity;
- a viewer or player position that can identify private media.

---

## 7. Dependency graphs

```text
AndroidApplicationGraph
├── PublicGraph                    explicit construction
│   ├── public repositories
│   ├── public Notes JSON and camera files
│   ├── platform shell preferences
│   ├── public navigation
│   └── non-sensitive schedulers
│
├── PlatformGraph                  long-lived explicit bindings
│   ├── user authentication
│   ├── Keystore operations
│   ├── media picker
│   ├── file-descriptor factory
│   ├── task privacy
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

The secure graph is constructed only after Rust returns an authenticated session handle. Its destruction order is part of locking and MUST remain explicit.

Long-lived public owners MUST NOT retain root, collection, object, stream, password, recovery, or platform-unwrapped secret values.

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

interface PlatformTaskPrivacyController {
    fun coverPrivateContent()
    fun revealAllowedContent()
    fun setScreenCapturePolicy(policy: ScreenCapturePolicy)
}
```

Contracts expose capability and redacted errors. They do not expose raw Keystore aliases or filesystem paths to feature code.

---

## 9. Android Keystore model

Android Keystore protects a short device-bound wrapping capability. It does not encrypt media and does not replace the Rust key hierarchy.

### 9.1 Root-key flow

```text
Rust VaultRootSecret
        │
        ▼
Android Keystore AES wrapping operation
        │
        ▼
PlatformKeySlot envelope stored as opaque vault state
```

Unlock:

```text
user authorization
        ↓
Keystore permits AES unwrap/decrypt
        ↓
short VaultRootSecret buffer
        ↓
Rust accepts and copies into a zeroizing session secret
        ↓
Android buffer is cleared best effort
```

The non-exportable Keystore key remains inside the platform key service. The unwrapped `VaultRootSecret` necessarily exists in the Chur process after unlock and is not protected from a fully compromised unlocked OS.

### 9.2 Proposed key policy

The platform wrapping key SHOULD use:

- AES with GCM;
- encrypt and decrypt purposes only;
- randomized encryption required;
- no application-supplied IV reuse;
- explicit user-authentication policy;
- optional StrongBox request;
- an opaque alias unrelated to `real`, `decoy`, filenames, or account names.

The v1 key also MUST:

- require an unlocked device (`setUnlockedDeviceRequired(true)`), so the key cannot be used while the screen is locked;
- live in secure hardware. Chur checks the key after generation and before each wrap and unwrap. On API 31 and later it reads `KeyInfo.getSecurityLevel()`. On earlier versions and for an unknown level it reads `KeyInfo.isInsideSecureHardware()`. A new key that fails the check is deleted. Enrollment returns `PLATFORM_KEY_UNAVAILABLE`.

Android 36.1 and later also reports the key's unlocked-device requirement through `KeyInfo.isUnlockedDeviceRequired()`. Chur accepts an existing key under its old name if it meets the requirements. On older Android versions Chur accepts only keys that it generated under the new local name with the unlocked-device requirement. This change affects only the Keystore name. An existing key that fails the check stays in the Keystore and cannot open the vault. The user can open the vault with a password or recovery phrase, enroll a replacement device slot, and then remove the old slot.

Exact `KeyGenParameterSpec` settings require an ADR covering biometric-only, device-credential fallback, per-use authorization, and short validity windows.

### 9.3 Authentication modes

Chur may expose product modes such as:

| Mode | Platform behavior | Recovery requirement |
| --- | --- | --- |
| Convenient | biometric or device credential with a short validity window | independent password/recovery slot strongly recommended |
| Strict | per-use authentication for every platform unwrap | independent password/recovery slot required for recoverable vaults |
| Maximum | strict mode plus StrongBox when available | fallback path required |

A mode change creates or replaces the platform slot. It MUST NOT re-encrypt media.

On API 30 and later, both v1 modes authorize every unwrap separately. API 29 has no authenticator-type parameter, so Convenient mode there admits the device credential only through a validity window. The window is 5 seconds, which is enough for the cipher that starts as soon as the prompt returns, and the unlocked-device requirement of §9.2 closes it when the screen locks. Strict mode on API 29 authorizes every use.

### 9.4 Key invalidation

The platform key may become unavailable after:

- secure lock-screen removal or reset;
- biometric enrollment changes under an invalidating policy;
- OS or device security events;
- application data restoration without the original hardware key;
- Keystore failure.

Required behavior:

1. classify the internal error as platform-key unavailable or invalidated;
2. present a non-oracular recovery message;
3. request password or recovery-key unlock;
4. ask Rust to open the same vault through an independent key slot;
5. create a new device-bound platform slot after explicit user authorization;
6. remove the unusable slot only after the replacement commits.

Platform-key failure MUST NOT be reported as catalog corruption without evidence.

### 9.5 StrongBox

StrongBox is optional:

- attempt it only in the user-selected maximum-security mode or after policy review. v1 has no Maximum mode, so v1 does not request StrongBox and uses the default secure hardware of §9.2;
- catch `StrongBoxUnavailableException` and capability mismatches;
- fall back to a hardware-backed or ordinary Keystore key according to policy;
- record only a non-sensitive capability result;
- never create an unrecoverable vault merely because StrongBox was requested.

---

## 10. Biometric and credential UX

`BiometricPrompt` authorizes a Keystore operation; biometric data is never converted into a key.

The authentication coordinator MUST:

- bind a prompt to the exact pending platform operation;
- avoid retaining Activity or Fragment references beyond lifecycle;
- handle cancellation, lockout, negative action, process loss, and configuration change;
- avoid exposing whether a credential maps to a real vault, decoy vault, or no vault;
- return redacted, stable outcomes to KMP;
- clear any temporary unwrapped buffer after Rust accepts it.

The public UI SHOULD use equivalent timing and wording for failed real, failed decoy, and malformed unlock attempts where practical. Exact resistance to timing analysis is not guaranteed on a general-purpose mobile OS.

Biometric convenience MUST NOT be the sole recovery mechanism for a recoverable vault.

---

## 11. Real and decoy vault identities

Android platform state for real and decoy vaults is independent:

```text
VaultDescriptor A
├── random platform-key alias
├── random storage namespace
├── independent root slot
└── independent session generation

VaultDescriptor B
├── unrelated random platform-key alias
├── unrelated random storage namespace
├── independent root slot
└── independent session generation
```

Android code MUST NOT use aliases such as:

```text
chur_real_key
chur_decoy_key
private_vault
hidden_photos
```

Ordinary features receive only an opaque `VaultSessionHandle`. A diagnostic tool may distinguish identities only under an explicitly privileged, security-reviewed workflow.

Decoy mode is a coercion-resistant UX feature, not a cryptographic claim that the second vault is undetectable under filesystem or forensic analysis.

---

## 12. Storage layout

Suggested platform placement:

```text
filesDir/
├── public/                         public Notes JSON and camera files
└── chur/
    ├── registry/                   vault descriptors, at most two entries
    └── vaults/
        ├── <opaque-vault-id>/
        │   ├── <catalog-id>.db + WAL   encrypted catalog
        │   ├── objects/                committed immutable containers
        │   ├── incoming/               in-flight import and download ciphertext
        │   ├── quarantine/             ciphertext that failed validation
        │   └── sync-staging/           bounded opaque records
        └── <opaque-vault-id>/

noBackupFilesDir/
├── settings/                       security settings that only an open vault writes
├── guide/                          tutorial status
└── public-utility-settings         public utility settings

cacheDir/
├── encrypted-transfers/            disposable ciphertext copies
└── export-scratch/                 allowed only by explicit policy
```

The shape inside `<opaque-vault-id>/` is owned by [`ARCHITECTURE.md`](ARCHITECTURE.md) §14.4; this section maps it onto Android roots and MUST NOT diverge from it. `registry/` is the discovery directory of that section: its entry naming and its cap of two entries are normative in [`format/VAULT_DESCRIPTOR_V1.md`](format/VAULT_DESCRIPTOR_V1.md) §11. In-flight import ciphertext MUST stay in `incoming/` under the vault directory: `cacheDir` is reclaimable by the platform in the middle of a transaction, and the final commit is an atomic rename into `objects/`, which requires the same volume.

Directory names MUST NOT reveal real/decoy identity, media type, album, filename, account, or object count beyond unavoidable filesystem metadata.

### 12.1 Private catalog and objects

- Rust opens and migrates the private catalog.
- Media containers remain immutable after commit.
- Object-key envelopes are mutable catalog/key-domain state.
- Room never opens the private catalog.
- Android file APIs provide paths or file descriptors only to the Rust adapter and composition root.

### 12.2 Plaintext scratch

When a platform API requires a real file:

- create it under app-private `cacheDir`;
- use a random opaque filename;
- exclude it from backup;
- set restrictive permissions;
- expose it only for the minimum operation;
- revoke grants when possible;
- delete it immediately after completion;
- clean interrupted scratch on startup;
- never promise physical overwrite on flash storage.

---

## 13. Backup and device transfer

Android Auto Backup and device-to-device transfer rules MUST be explicit.

### 13.1 Device-bound state

The following MUST be excluded:

- Keystore-dependent aliases or envelopes that cannot work on another device;
- local platform-authentication state;
- nonportable device identity private state;
- plaintext scratch;
- decrypted caches;
- temporary import containers, so a restored vault finds no resumable import transaction and marks each open one dead per [`format/OBJECT_CONTAINER_V1.md`](format/OBJECT_CONTAINER_V1.md) §14.4.

### 13.2 Portable encrypted state

Vault ciphertext MUST be excluded from Android Auto Backup and device-to-device transfer without exception. The portable path is the explicit user-initiated package in [`format/BACKUP_FORMAT_V2.md`](format/BACKUP_FORMAT_V2.md).

Auto Backup is the wrong transport for a media vault: the per-app quota is a fraction of one vault, the platform chooses what to drop, and a partially copied object store is indistinguishable on restore from a truncated one. Restoring ciphertext without a usable key slot is not recovery either, so the two failure modes compound.

### 13.3 Required restore behavior

After restore on a new device:

1. start locked;
2. ignore unusable device-bound platform slots;
3. require password or recovery material;
4. let Rust verify and migrate the vault;
5. enroll a new Android platform slot;
6. preserve old ciphertext until the new slot commits.

---

### 13.4 Backup rule files

The rules are per path and checked into the application. An `<include>` set makes everything else excluded, so a missing rule fails closed:

```xml
<!-- res/xml/data_extraction_rules.xml, android:dataExtractionRules -->
<data-extraction-rules>
    <cloud-backup disableIfNoEncryptionCapabilities="true">
        <include domain="file" path="public/" />
        <include domain="sharedpref" path="public_shell.xml" />
    </cloud-backup>
    <device-transfer>
        <include domain="file" path="public/" />
        <include domain="sharedpref" path="public_shell.xml" />
    </device-transfer>
</data-extraction-rules>
```

```xml
<!-- res/xml/backup_rules.xml, android:fullBackupContent, API 30 and below -->
<full-backup-content>
    <include domain="file" path="public/" />
    <include domain="sharedpref" path="public_shell.xml" />
</full-backup-content>
```

Cloud backup runs only when the transport encrypts it end to end. The security settings that only an open vault writes (device-slot policy, whole-app lock, auto-lock) are in `noBackupFilesDir/settings/`, not in `public/`, so a backup does not show that a vault was set up, [`product/DISCREET_MODE.md`](product/DISCREET_MODE.md).

Consequences:

- `filesDir/chur/`, which holds `registry/` and `vaults/`, never enters an archive;
- `noBackupFilesDir/` and `cacheDir/` are excluded by the platform as well, so the device slot and the scratch directory are excluded twice;
- release MUST fail when either file names a path under `vaults/` or `registry/`, or declares `<include domain="root">` or `<include domain="external">`;
- `scripts/check-backup-rules.py` checks `<cloud-backup>` and `<device-transfer>` each on its own, because a section that is absent or has no `<include>` backs up every file; it also fails on any `device_*` include, on a path that normalizes to the whole domain or uses `..`, on any unknown or namespaced element, and when the manifest does not name both rule files. With `--merged-manifest`, which CI runs after the debug build, it checks the merged manifest too, so a library or variant manifest cannot replace either attribute;
- the exclusion MUST be proved by an actual backup and restore run, not by reading the XML.

---

## 14. Media import

```text
Photo Picker / SAF / content provider
            ↓
Android picker result
            ↓
PlatformReadHandleFactory
            ↓
ParcelFileDescriptor or bounded stream
            ↓
Rust ImportTransaction
            ↓
encrypted temporary object
            ↓
final commit + fsync + atomic finalize
            ↓
Rust catalog commit
```

The Android layer acquires access. Rust owns object identity, encryption, chunking, integrity, commit ordering, and private metadata persistence.

### 14.1 Photo Picker

The system Photo Picker is the default for photos and videos because it grants access only to user-selected items.

Chur SHOULD avoid broad `READ_MEDIA_IMAGES` or `READ_MEDIA_VIDEO` permissions when picker-based flows meet the requirement. Import meets it and requests none. Source deletion does not, because it must find the original in the library, and requests them at that step only (§14.5).

Picker results are import sources, not durable vault identifiers. Chur copies the content into its own encrypted object store.

### 14.2 Documents and audio

Use Storage Access Framework selection for audio, documents, and providers not covered by Photo Picker.

The platform adapter records only transient properties required to open the source. Original URI strings MUST NOT enter private logs, analytics, saved state, or public Room tables.

### 14.3 File-descriptor bridge

Preferred path:

```text
ContentResolver.openFileDescriptor(...)
        ↓
ParcelFileDescriptor
        ↓
validated ownership handoff
        ↓
Rust reads sequentially or by range
```

Rules:

- define exactly which side owns and closes each descriptor;
- detect seekability instead of assuming it;
- bound every length before allocation;
- do not convert complete media into `ByteArray`;
- handle providers that return pipes or delayed cloud content;
- propagate cancellation;
- report only sanitized provider/I/O errors.

A non-seekable source can still be imported sequentially. It MUST NOT be copied into a plaintext temporary file solely to make it seekable. A bounded worker copies the provider bytes into a pipe, and Rust reads that pipe.

The application also receives `ACTION_SEND` and `ACTION_SEND_MULTIPLE` through its single task activity. [Share to Chur](product/INCOMING_SHARES.md) defines the user flow. Incoming URI grants and bounded text remain in process memory until explicit destination confirmation in an unlocked vault. A new intent cannot replace a pending batch. No source-deletion request is offered for an incoming share. Native import, derived writes, and album placement use the confirmed session generation.

### 14.4 Cloud-backed providers

Import UX must support:

- unknown or changing source length;
- delayed availability;
- progress that starts after provider preparation;
- transient network errors;
- cancellation;
- process interruption and restart from a clean transaction state.

Chur does not consider an import successful until Rust has committed the encrypted original and private catalog record.

### 14.5 Source deletion

Deleting the original is a separate explicit user operation after successful commit. Chur MUST NOT claim secure physical erasure of the source from shared storage.

After an import commits, Chur offers `DESIGN.md` §15.3's choice once for the batch, and only for the items whose import committed. Keep original is the default and requests nothing. Review source deletion:

1. requests read access to the media library of the items' kinds: `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, or `READ_MEDIA_AUDIO` on API 33 and later, with `READ_MEDIA_VISUAL_USER_SELECTED` for photos and videos on API 34 and later so that the user can grant chosen items only, and `READ_EXTERNAL_STORAGE` on API 30 to 32;
2. finds each original only through its MediaStore identity: a direct MediaStore item URI keeps its volume and row ID, and an on-device photo picker URI must identify the local provider and current user profile; a size both sides know must agree. Names and sizes do not link external documents or cloud items to local rows. Items without a trusted local identity or a visible row must be deleted in the Photos or Files app;
3. compares each visible row byte for byte with its committed vault original in the same session before review. It skips changed, unreadable, and incomplete items. Chur passes only matching rows to `MediaStore.createDeleteRequest`, and the system shows them and asks before it deletes;
4. reports how many originals were deleted and names the Photos or Files app for the rest.

A refusal of either request deletes nothing. API 29 has no delete request, so there the review requests nothing and names where to delete; `READ_EXTERNAL_STORAGE` is declared on API 29 too, because a permission entry cannot set a lowest API level, but it is never requested there. The picked URIs stay in memory until the user answers and never reach saved state (§14.2), and a lock drops them with the vault screen. The owner chose this over an explanation alone, which the permissionless design offered; §24 records the permissions.

### 14.6 Desktop control of an open vault

The Android host offers a user-started control session from the private Settings screen. It listens on an abstract-namespace UNIX socket with a random name (`chur-dc-` and 16 hex digits), not on a TCP port, because any local app can connect to a loopback port. It shows the session link, with the socket name and a random 128-bit pairing code, only on the protected screen, and the user types it on the computer. A desktop command uses `adb forward tcp:<local> localabstract:<name>` to reach the socket. The app reads the peer UID from the kernel and closes every connection that does not come from the ADB shell UID or from root (UID 0, under `adb root`), before it reads a byte. Root already has full access to the device, so accepting it adds no reach. ADB connectivity alone does not authorize a command: the app requires the code and an unlocked vault, and closes the channel when the activity pauses, the vault locks, or the user stops it. The code and socket name are never passed through an Android Intent, notification, public database, or log. The app never puts the link on the clipboard: since API 29 an app that is not in front cannot read the clipboard, so a stop from the background, an idle expiry, or Lock and hide could not remove it.

The version-2, length-bounded command channel lists objects (including Trash and quarantine), albums, and tags; manages album trees, manual order, tags, favorites and recoverable/permanent deletion through `VaultRepository`. It also manages private notes with revision checks and bounded UTF-8 body transfers. Album/tag/detail-tag pages are bounded by encoded size and bind cursors to the source snapshot. The desktop recursively maps directories to albums, exports album trees, and saves a vault-bound checkpoint with source hashes and caller-persisted random album/object IDs before transfer. Native import refuses existing, tombstoned or live-reserved IDs; matching committed imports can be located after a lost response. Existing album creation can be replayed only with matching metadata. A remote import exposes one host file through a private, non-exported provider backed by a seekable proxy descriptor. The provider requests bounded byte ranges over the paired channel, so no plaintext source file is staged on Android. The ordinary Android codec and Rust import transaction remain responsible for probing, derivatives, encryption, and commit. A failed or interrupted request is reported as a failure; a committed original is never rolled back merely because a later derivative failed. An export uses a leased reader to stream the authenticated original sequentially and returns a SHA-256 digest when complete; the desktop verifies that digest before publishing its temporary file.

This session authorizes the currently open identity only. It does not unlock a vault, keep one unlocked in the background, access the sibling identity, or expose the catalog as a filesystem. The dialog shows whether a computer is connected; an independent watchdog expires idle sessions after ten minutes and enforces absolute handshake/frame deadlines. Sockets and queued jobs are owned by a session generation; Stop cancels that session without cancelling unrelated app work. Desktop output can contain private names and IDs, so the desktop user is responsible for where command output is stored.

---

### 14.7 Public camera

The public Camera screen uses CameraX 1.7.0. Its lifecycle controller provides an embedded preview, JPEG capture, and H.264/AAC video. Camera permission is requested for the viewfinder; microphone permission is requested for the first video with sound. Permission alerts use an idempotent host-activity lease. A stale lease cannot end a newer session's prompt.

`PublicMediaAlbum` validates and atomically publishes completed files under `filesDir/public/camera/`. Existing UUID JPEGs remain readable. There is no count or total-byte quota; capture reserves free disk space. Pending captures are retained after failed finalization and validated on recovery. Preview images are sampled. The gallery supports file selection, playback, and confirmed deletion. Explicit export either creates MediaStore rows or grants selected FileProvider URIs; no system-gallery entry is created during ordinary capture. The provider exposes public camera files only. Backgrounding stops recording and unbinds the camera.

## 15. Metadata and derived assets

Rust owns canonical metadata serialization and private persistence. Android platform APIs MAY perform media probing or decoding when system codecs are needed.

```text
Android media APIs
    probe/decode selected source
            ↓
transient normalized values
            ↓
Rust validates, canonicalizes, encrypts, and stores
```

Potential Android helpers include system decoders, media metadata retrievers, and image metadata readers, but exact dependencies require review.

Rules:

- no private metadata in public Room or DataStore;
- no unredacted metadata in exceptions;
- derived assets reference the parent content revision;
- thumbnail or waveform failure does not invalidate a committed original;
- every derived asset is encrypted independently;
- metadata updates use a new stream revision and fresh nonce prefix.

### 15.1 Decoder processes

Derivatives and OCR do not decode untrusted bytes in the main process. `AndroidDerivativeClient` starts disposable child processes for one operation at a time:

| Process | Manifest | Work | Input |
| --- | --- | --- | --- |
| `:media_decoder` | `isolatedProcess="true"` | in-process image codecs (JPEG, PNG, WebP, GIF, DNG/TIFF, EXIF), the JPEG XL decoder, PDF page rasterization for OCR on API 30 and later, and decoding of embedded audio artwork | Binder byte-range reader, or an encoded artwork region |
| `:media_platform` | app UID | video frames, audio waveforms, extraction of embedded artwork, HEIF/AVIF stills, and PDF page rasterization for OCR on API 29 | Binder byte-range reader |
| `:ocr` | app UID | Tesseract recognition | a region of decoded ARGB_8888 pixels |

Rules:

- No child receives a file descriptor for app data, a vault handle, a key, or a storage path. The parent serves source bytes through a Binder reader. Each read is at most 256 KiB. The child wraps the reader in an `InputStream` or a `MediaDataSource`. A non-seekable provider source is opened again from its URI in the parent for each pass that goes back, at most 16 times. A provider open can be cancelled.
- Each child returns one bounded result in a descriptor of anonymous memory (a `memfd`; `SharedMemory` on API 29): at most 32 MiB for a derivative and 256 KiB of UTF-8 text for OCR. A receiver never maps a region that another process made. It refuses a region whose size is above the limit or below the stated length, and it copies exactly the stated length with positional reads. A region that its creator shrinks gives a short read and no result. The parent forwards page regions to `:ocr`, which applies the same checks, and closes every region; it does not overwrite a region that another process made.
- Every child endpoint accepts calls only from `applicationInfo.uid`. Each child calls the parent back once during its identity check, so the parent learns its UID and PID from Binder and not from the child's report. The parent's reader and result sink accept calls only from that UID.
- Before the parent sends a source to `:media_decoder`, its Binder UID must be an isolated UID, the child must report that it is isolated, and it must fail to open the app's `filesDir`. Otherwise the derivative is unavailable. A child that breaks the protocol makes only its own operation unavailable.
- The parent links Binder death for each child. At the end it closes the readers first: a closed reader refuses later ranges, cancels a provider open, and waits up to 5 seconds for a running read. It then unbinds. The system ends an isolated process when its last binding ends; the app cannot signal another UID, so it waits for Binder death. The parent ends an app-UID child with `SIGKILL` and confirms the exit in `/proc`. If a read does not stop or an exit is not confirmed within the 5 seconds, no later operation may start a decoder (see `MEDIA_PIPELINE.md` section 6).
- A derivative has 30 seconds and a recognition has 120 seconds. Cancellation, the deadline, or child death makes the result unavailable.

Decision for the isolated process. An isolated process on API 37 has no readable or writable app directory, and SELinux refuses it the system media services (`media.player`, the Codec2 HAL, and the media extractor). Thus:

- `MediaMetadataRetriever`, `MediaExtractor`, `MediaCodec`, and the HEIF/AVIF bitmap decoders do not work in `:media_decoder`. The AVIF bitmap path stops the process. These paths run in `:media_platform`. There, the platform media services parse and decode in their own sandboxed system processes, and the child receives frames, samples, or still-encoded artwork. The child returns artwork bytes, and `:media_decoder` decodes them.
- Tesseract4Android 4.9.0 opens its models only from a directory path. An isolated process cannot read the installed models or write a copy. OCR therefore uses option (b): the separate app-UID `:ocr` process receives only rasterized pixels, never source bytes, a descriptor for app data, or a vault path, and it does not use the network. On API 30 and later, `:media_decoder` rasterizes each image or PDF page; it copies a PDF into a `memfd` of at most 32 MiB because `PdfRenderer` needs a seekable descriptor with a size.
- API 29 has no `memfd_create`, and an ashmem descriptor reports no size to `PdfRenderer`. On API 29, `:media_platform` therefore rasterizes PDF pages for OCR. It serves the Binder reader to `PdfRenderer` through a proxy descriptor of its own, with the same 32 MiB cap. On API 29, PDF parsing for OCR thus stays in an app-UID process, as it was before the isolated decoder.

Residual risk: `:media_platform` and `:ocr` run as the app UID and can read app files and use the network permission. A defect in the HEIF/AVIF client path, in `ExifInterface` on a HEIF still, or in Tesseract and Leptonica on hostile pixels runs with app privileges. The probe in the main process still reads image headers with `BitmapFactory` bounds decoding and reads metadata through `MediaMetadataRetriever`.

---

## 16. Private image pipeline

Private images use a bounded session cache and platform decoders:

```text
Compose request
    ↓
opaque session/object reference
    ↓
Chur private fetcher
    ↓
Rust authenticated thumbnail or preview reader
    ↓
platform decoder
    ↓
session-scoped bitmap cache
```

Requirements:

- no public/private shared disk cache;
- private disk cache disabled or ciphertext-only;
- bounded memory cache scoped to one session generation;
- cache key contains an opaque session-scoped reference, not a path or filename;
- grid loads encrypted thumbnails rather than originals;
- viewer loads an appropriate encrypted preview before full-resolution ranges;
- every private bitmap cache is cleared during lock;
- decode failures return redacted object errors.

The private image decoder must never receive the filesystem path of an encrypted object as if it were ordinary image content.

---

## 17. Video and audio playback

Media3 integrates through a custom `DataSource` backed by a Rust `ObjectReader`.

```text
ExoPlayer
   ↓ DataSpec(position, length)
ChurDataSource
   ↓
ObjectReader.readAt(offset, direct buffer)
   ↓
Rust authenticates required chunks
   ↓
requested plaintext range
```

### 17.1 DataSource behavior

`ChurDataSource` MUST:

- bind to one `VaultSessionHandle` and generation;
- validate requested position and length;
- avoid unbounded arrays;
- translate `SESSION_EXPIRED`, integrity, cancellation, and I/O errors predictably;
- close native readers idempotently;
- stop returning data immediately after lock;
- avoid exposing private URIs or filenames to player analytics;
- use a bounded decrypted-chunk cache owned by Rust or the secure graph.

### 17.2 Seeking

A range request may return `VerifiedRange`: all touched chunks passed AEAD authentication. This does not prove the complete object is present.

Export, repair, backup, and migration apply `CompleteVerifiedObject` policy separately.

### 17.3 Player lifecycle

Before private UI removal, locking MUST:

1. stop playback;
2. detach the player from the view;
3. invalidate the DataSource and native reader;
4. clear buffered plaintext and decoder surfaces as far as platform APIs allow;
5. release audio focus and media-session state;
6. prevent private title, artwork, duration, or controls from appearing on lock screen or external surfaces.

Chur SHOULD avoid publishing a system media notification for private playback unless a separately reviewed product mode requires it.

---

## 18. Export and sharing

Export destinations include:

- user-selected SAF destination;
- MediaStore insertion;
- Android share sheet through a temporary content URI;
- encrypted full backup and selective-archive destinations.

### 18.1 Direct destination export

Preferred when the provider supports streaming and abort semantics:

```text
Rust verified/decrypting export
        ↓
ParcelFileDescriptor destination
        ↓
commit or delete partial destination
```

If integrity fails, Chur must close and remove or invalidate the partial destination where the provider permits it.

A MediaStore export inserts its row with `IS_PENDING = 1` and clears it only at publish. MediaStore gives each pending row a `DATE_EXPIRES` of seven days and replaces a shorter value that the app writes at insert or update. When the process stops during the write, the partial row stays pending. At the next process start, `ExportDestinations` deletes every pending row that Chur owns in the Images, Video, and Downloads collections. If Chur does not start again, MediaStore deletes the row after the seven days. A SAF document has no such cleanup: the document grant ends with the process, so a partial SAF document stays where the user put it.

Album export uses one native folder selection and writes the complete selected album tree through this same verified descriptor path. Output names do not overwrite existing files; incomplete documents are renamed only after successful export. Cancellation removes the current incomplete document where the provider permits it and retains completed copies. The folder URI is session-local and is not persisted. [`product/ALBUM_EXPORT.md`](product/ALBUM_EXPORT.md) owns the batch and partial-result contract.

### 18.2 Share-sheet scratch

When sharing requires a file:

- create a protected app-private temporary file;
- expose it through a narrowly configured `FileProvider`;
- grant temporary read permission only;
- use an opaque generated filename where recipient UX permits;
- revoke grants and delete after completion/timeout;
- clean on startup after process death;
- exclude from backup.

On return from a share activity, Android keeps each pending file and its read grant for at most 60 seconds so that a recipient can open the URI asynchronously. It then revokes the grant and unlinks the file. A reader that already opened a descriptor can finish reading. Each file also has a 30-minute maximum lifetime from publication while Chur is away; locking or cancellation removes it immediately. A return cleanup captures only the shares that existed at that return and cannot remove a later share. Android does not report when an arbitrary recipient finishes reading.

The 30-minute limit uses the wall clock and the file modification time, because a main-looper timer stops in deep sleep. Each new share and each return from a share activity ends every share that is older than the limit. The `.exports` provider (`ExportScratchProvider`) serves a file only while the current process holds a live lease for it, and only before the limit. It refuses every other path with `FileNotFoundException`. The lease set exists only in memory. When the process stops while a share is pending, the system can start a new process for the recipient, but that process has no lease and serves nothing. The provider deletes `cache/export-scratch/` when it is created, before any activity starts.

Before it opens a share scratch file, Android reserves the verified source plaintext length. Unpublished and published files together must fit the limits of `PLAINTEXT_LIFECYCLE.md` §5: at most four files, 4 GiB per file, and 8 GiB total. An unknown length or a reservation that exceeds a limit fails with `RESOURCE_LIMIT_EXCEEDED` before any plaintext is written. Discard, cancellation, and lease cleanup release the reservation. Direct Files and MediaStore exports and encrypted backup files do not use this scratch budget.

The Android share sheet receives plaintext by user request. Chur cannot force a recipient application to protect or delete it.

### 18.3 Clipboard

Private filenames, captions, recovery material, keys, and media bytes MUST NOT be copied to the clipboard implicitly. Explicit copy actions require a separate UX and privacy review.

A sync invitation and a device pairing request are not selectable text, because a selection copy cannot mark the clip as sensitive. Each has an explicit Copy button that writes a plain-text clip with `EXTRA_IS_SENSITIVE`, so the clipboard preview and keyboard clipboard history do not show the code. On iOS the same button writes a local-only pasteboard item that expires after two minutes.

---

## 19. Locking and lifecycle

Locking is a security transaction.

```text
UnlockedSession
      ↓ trigger
Locking
      ├── cover task/window
      ├── reject new private work
      ├── stop player and decoders
      ├── cancel/settle operations
      ├── increment Rust generation
      ├── zeroize session secrets
      ├── invalidate native handles
      ├── close private catalog
      ├── clear caches
      ├── destroy private graph/back stack
      └── return to PublicLocked
```

### 19.1 Triggers

- explicit lock;
- panic lock;
- configured inactivity timeout;
- process/background policy;
- device lock signal;
- vault switch;
- platform-key failure;
- unrecoverable integrity policy;
- application termination.

### 19.2 Lifecycle signals

The platform adapter combines:

- activity lifecycle;
- process lifecycle;
- window focus;
- device-interactive/keyguard state where reliable;
- explicit user activity and timeout state.

No individual callback is treated as a perfect security oracle. The state machine must be conservative and idempotent.

### 19.3 Background transition

Before the app can be represented in recents:

1. cover private content;
2. apply configured lock policy;
3. suppress private notifications and player metadata;
4. ensure private navigation is not serialized.

`MainActivity.onPause` runs this transition, and leaving the app locks at once (`DESIGN.md` §14.4). A configuration change is not the user leaving and does not lock. A request that the app made itself also holds the lock off while it is up, because the lifecycle cannot tell it from the user leaving; the cover still goes on:

- the photo picker, the document picker, the share sheet, and on API 29 the device authentication prompt that admits the device credential can stop the activity by themselves: API 29 shows that credential in a full-screen activity. The device authentication prompt of a device slot enrollment or policy change also keeps the lock off, at every API level. The lock stays off until they return, and the inactivity timeout of `DESIGN.md` §14.4 is the backstop for a user who walks away from one;
- a runtime permission dialog (the media read permissions of §14.5 and `ACCESS_LOCAL_NETWORK` of §24), the `createDeleteRequest` confirmation of §14.5, and the device authentication prompt before a recovery phrase (`DESIGN.md` §17.1 step 2) at most pause the activity. For that last prompt, this is true from API 30, where SystemUI shows the device credential inside the prompt, and under `Biometrics only`, which admits no credential. If the activity stops while one of these prompts is up, or after one that was up when the activity paused has ended, the user left: `onStop` ends every such prompt and the vault locks at once. An answer that arrives after that belongs to no session, and the app drops it.

---

### 19.4 Quick Settings lock

The optional **Lock Chur** tile invokes the panic lock of [`product/DISCREET_MODE.md`](product/DISCREET_MODE.md#android-quick-settings-lock). It MUST use the existing process-scoped host, cover its private window, stop desktop control, and lock even while a picker or system prompt holds off background locking. A cold-process tap MUST NOT initialize the host, create storage, or open an activity.

The `TileService` MUST be in the application process and protected by `android.permission.BIND_QUICK_SETTINGS_TILE`. Its exported service declares the `android.service.quicksettings.action.QS_TILE` action. The icon, label, content description, and action state remain constant across session states. The tile is not a toggle or an unlock action. It updates its presentation only while listening and does not retain private state.

Private Settings provides a user-started add action. Android 13 and later use [`StatusBarManager.requestAddTileService`](https://developer.android.com/reference/android/app/StatusBarManager#requestAddTileService(android.content.ComponentName,java.lang.CharSequence,android.graphics.drawable.Icon,java.util.concurrent.Executor,java.util.function.Consumer)); earlier supported versions show manual editor instructions. Added, already added, declined, busy, and unavailable outcomes receive explicit feedback. No request runs at app launch. The system editor remains the path for removing or reordering the tile.

## 20. Screen, task, and external-display privacy

### 20.1 `FLAG_SECURE`

Private windows SHOULD use `FLAG_SECURE` according to product policy. It reduces ordinary screenshots, screen recording, and non-secure display projection.

It is defense in depth and does not protect against:

- root;
- a compromised system compositor;
- external cameras;
- accessibility or instrumentation malware;
- OEM implementation flaws.

### 20.2 Recents/task snapshot

The activity must display a neutral public/privacy surface before background snapshot capture. The snapshot MUST NOT contain:

- thumbnails;
- filenames;
- viewer content;
- album names;
- search queries;
- real/decoy indicators;
- unlock failures.

The exported `singleTask` activity sets `android:taskAffinity=""`. The default affinity is the package name, and another app can declare that affinity to place its own activity in Chur's task, above or below the vault (task hijacking, which API 29 and 30 do not block without a security patch).

### 20.3 External surfaces

Private content MUST NOT be published to:

- widgets;
- app shortcuts;
- launcher badges that reveal counts;
- notification previews;
- media controls;
- picture-in-picture;
- cast targets;
- assistant/search indexing;
- autofill or content-capture services;

unless a future capability receives its own threat model and explicit opt-in.

`FLAG_SECURE` does not stop an autofill or content-capture service from reading the view tree. Whenever the privacy cover sets `FLAG_SECURE`, it also sets `IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS` and, on API 30 and later, `IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS` on the decor view, and cancels an open autofill session. On API 29 it turns content capture off for the activity. The public shell uses the default values again.

A Compose dialog, sheet, or popup is a separate window, outside the activity decor view. `PrivateAlertDialog`, the private `PrivateDropdownMenu`, the note dialogs, and the incoming-share dialog therefore call `ExcludeWindowFromCapture` inside their own content, which sets the same two values on the root view of that window.

---

## 21. Public shell and discreet presentation

The public shell is a real utility surface backed by its own public data.

Android uses activity aliases for the selected public name and icon. See [ADR-0070](adr/0070-public-utilities-and-configured-entry.md). Launcher-specific acceptance remains a release gate.

Requirements:

- the user explicitly initiates any label/icon presentation change;
- changes are reversible;
- the public shell remains functional;
- private features are disclosed to store review;
- Chur does not hide its package from system settings, device administration, or installed-app lists;
- launcher-alias state does not reveal real/decoy identity;
- no component is enabled to evade uninstall, parental controls, policy enforcement, or review.

Changing launcher components may have OEM-specific effects such as shortcut relocation or duplicate icons. This requires an ADR and device-matrix testing before release.

Discreet presentation is privacy from casual observation, not platform-level invisibility.

---

## 22. Notifications

Notifications are neutral by default.

They MUST NOT contain:

- private filenames or album names;
- thumbnails or artwork;
- object counts tied to private state;
- real/decoy identity;
- unlock failure details;
- recovery material;
- private deep-link arguments.

Examples of acceptable categories:

- user-requested encrypted import finished;
- encrypted backup transfer requires attention;
- generic operation failed;
- app update or public-shell reminder.

Notification actions MUST open the public locked shell unless an authenticated session is still valid under explicit policy.

Notification channel names and descriptions should remain truthful without exposing private content.

---

## 23. Background execution

The current build has no background worker and no transfer while the vault is locked ([ADR-0065](adr/0065-peer-only-sync-without-accounts.md)). §23.1 and §23.3 apply only if a later decision adds background work.

### 23.1 Allowed while locked

- upload already encrypted immutable objects;
- download ciphertext into a quarantined/incoming area;
- retry opaque transfer jobs;
- remove expired ciphertext cache;
- reconcile non-secret transfer bookkeeping;
- schedule user-visible reminders unrelated to private content.

### 23.2 Not allowed in v1 while locked

- unwrap `VaultRootSecret` solely for background convenience;
- prompt biometrics from background;
- decrypt thumbnails;
- generate previews, waveforms, OCR, or semantic indexes;
- mutate private metadata;
- import plaintext from arbitrary background sources;
- expose private notifications.

### 23.3 WorkManager

If WorkManager is added, it receives opaque transfer identifiers and ciphertext locations. It MUST NOT receive private names, keys, decrypted manifests, or private search data in `Data`.

Long user-initiated operations that require a foreground service need a separate policy covering notification neutrality, cancellation, time limits, and locked-state behavior.

### 23.4 Process death

Operations must be transaction-safe when Android kills the process. On restart, Rust reconciliation determines whether an encrypted object is incoming, committed, corrupt, or removable. Kotlin does not infer success from a previous WorkManager or lifecycle state.

---

## 24. Permissions

Chur follows least privilege.

Expected permissions depend on enabled features, but the baseline SHOULD avoid:

- broad media-library permissions when Photo Picker is sufficient;
- `MANAGE_EXTERNAL_STORAGE`;
- `QUERY_ALL_PACKAGES`;
- contacts, location, microphone, or camera without a concrete feature;
- accessibility-service privileges;
- overlay permissions;
- install/unknown-source privileges.

Likely platform declarations include only capabilities actually used, such as biometric authorization, network access for encrypted synchronization and for the public-data requests of [ADR-0059](adr/0059-permit-user-started-requests-for-public-platform-security-data.md) (§25.1), and notification permission when notifications are enabled.

The AndroidX Security State library of §25.1 merges a `<queries>` element into the manifest. It names the `androidx.security.state.provider.UPDATE_INFO_SERVICE` intent and five Google Mainline metadata packages, so the library can find the trusted update clients and read module versions. It grants no visibility to other packages and is not `QUERY_ALL_PACKAGES`.

The media read permissions are declared for source deletion alone (§14.5): the use case is finding an imported original so that the system can delete it, the request is made when the user chooses Review source deletion, a denial leaves the import as it was and names where to delete, and import never requests them.

`ACCESS_LOCAL_NETWORK` is used only for a user-started direct P2P connection inside an unlocked vault. Android 17+ requests it at that action; a refusal leaves the vault local and explains how to allow access in app Settings. There is no service address, login, network credential store, or periodic worker. INTERNET permits the direct device socket. No local-network prompt appears at launch or unlock. The connection closes when the vault locks.

## 25. Direct peer networking and public security data

Rust owns bounded direct TCP IO and encrypted peer frames. The shared coordinator exchanges native-verified signed operations, checkpoint evidence, addressed object-key grants, and ciphertext. There is no HTTP sync API or deployed service. See [ADR-0065](adr/0065-peer-only-sync-without-accounts.md).

Android supplies only the local-network permission request and the foreground lifecycle signals. Android code MUST NOT deserialize private metadata or choose cryptographic algorithms.

Rust treats each length, suite, and allocation request from a peer as untrusted and validates it before use.

### 25.1 System security patch line

The vault's Settings shows one information row, "System security update", under Integrity. It uses AndroidX Security State (`androidx.security:security-state`, recorded in [`DEPENDENCY_POLICY.md`](DEPENDENCY_POLICY.md)). The row describes the device, not the vault. It never blocks, delays, or changes a vault operation. [`security/THREAT_MODEL.md`](security/THREAT_MODEL.md) A6 stays outside the primary guarantee whatever the row shows.

The row has three sources:

1. **Installed level.** The system security patch level that the device declares. The library reads it from system properties. There is no network request.
2. **Staged level.** When Settings opens, the library asks the trusted update clients over IPC (Google Play system updates, and an OEM client that implements `UpdateInfoService`) whether a newer level is ready. There is no network request. When a newer level is staged, the row says that it is ready in system settings.
3. **Published level.** When the user taps the row, the app fetches the vulnerability report of [ADR-0059](adr/0059-permit-user-started-requests-for-public-platform-security-data.md) from `android-api.osv.dev`. The library then compares it with the device, and supplemental patches of the bulletin's risk-based releases count. This is the only request to a party that the user did not choose, and it follows every condition of ADR-0059.

The published check has these rules:

- trigger: only a tap on the row. The row names `osv.dev` before the first tap. The check never runs at launch, at unlock, when Settings opens, from the background worker, or as an automatic retry;
- transport: a GET with the platform `HttpsURLConnection` to the fixed HTTPS URL that the library builds. It sends no cookie, follows no redirect, times out after 10 s, and reads at most 1 MiB. The report for one API level was 72,858 bytes in September 2026;
- result: the result stays in the vault route's memory. A lock disposes of it with the route. Nothing is written to disk, to a log, or to backup;
- failure: the row says that `osv.dev` could not be reached and that a tap tries again. The installed and staged levels stay visible;
- identities: the row, its copy, and its behavior are the same in every vault identity (SEC-036, SEC-037).

A device whose installed level the library cannot read shows no row. iOS has no equivalent API and shows no row.

---

## 26. Logging, analytics, and crash reporting

The build includes no logging or telemetry SDK. A future logger MUST use a privacy-safe facade.

Forbidden values include:

- source URI;
- destination URI;
- filesystem path;
- filename;
- EXIF/GPS;
- object, collection, or vault secret identifiers;
- key aliases if they can correlate a vault;
- password/recovery material;
- plaintext sizes when unnecessary;
- private navigation route;
- real/decoy identity;
- unredacted native errors.

Preferred structured events:

```text
IMPORT_STARTED
IMPORT_COMMITTED
IMPORT_CANCELLED
IMPORT_FAILED_IO
SESSION_LOCKED_BACKGROUND
PLATFORM_KEY_INVALIDATED
OBJECT_INTEGRITY_FAILED
NATIVE_API_INCOMPATIBLE
```

Crash attachments MUST exclude app-private files, databases, screenshots, and native buffers. Native symbols may be uploaded for symbolication without uploading user data.

---

## 27. Error mapping

Android platform conditions map onto the stable codes registered in [`ERROR_MODEL.md`](ERROR_MODEL.md). This layer names conditions; it MUST NOT introduce a code of its own.

| Android condition | Stable code |
| --- | --- |
| user dismissed `BiometricPrompt`, or the caller cancelled | `CANCELLED` |
| no enrolled biometric, no secure lock screen, or biometric lockout | `PLATFORM_KEY_UNAVAILABLE` |
| `KeyPermanentlyInvalidatedException`, or an enrolment change invalidated the alias | `PLATFORM_KEY_INVALIDATED` |
| `SecurityException` from a provider, or a revoked URI grant | `PERMISSION_DENIED` |
| provider returned no descriptor, or the source disappeared | `NOT_FOUND` |
| descriptor is a pipe or socket and the operation needs random access | `SOURCE_NOT_SEEKABLE` |
| cloud-backed provider must download the item before it can be read | `SOURCE_DOWNLOAD_REQUIRED` |
| destination is unwritable, or the volume is full | `STORAGE_UNAVAILABLE` |
| direct-boot or device-locked file access denied | `PROTECTED_DATA_UNAVAILABLE` |
| handshake rejection per §28.3 | `ABI_INCOMPATIBLE` |
| any other `IOException` | `IO_FAILURE` |

`SOURCE_NOT_SEEKABLE` and `SOURCE_DOWNLOAD_REQUIRED` are both derived from the source capability model in [`interop/MEDIA_PIPELINE.md`](interop/MEDIA_PIPELINE.md) §3, so the shared import use case branches identically on Android and iOS.

Detailed platform exceptions remain in local debug diagnostics only when they contain no private values. User-visible messages MUST avoid revealing whether a real, decoy, absent, or damaged vault matched a credential.

---

## 28. Rust and Android interop

### 28.1 Packaging

The Rust core is built for approved Android targets and packaged into the application through a dedicated adapter module.

The build SHOULD:

- pin Rust toolchain and Android NDK versions;
- use Cargo lockfiles;
- produce deterministic ABI-specific libraries where practical;
- link every ABI with 16 KiB page alignment (`-Wl,-z,max-page-size=16384`, the default from NDK r27) and verify the `p_align` of each `PT_LOAD` segment in the packaged `.so`; a device with a 16 KiB page size cannot load a 4 KiB-aligned library, and a target of API 37 requires the support;
- fail when symbols or expected ABIs are missing;
- restrict exported native symbols;
- generate and verify headers/bindings;
- archive native debug symbols for crash symbolication;
- scan licenses and dependency advisories;
- prevent debug Rust artifacts from entering release packages.

### 28.2 JNI and C ABI

The stable data plane uses opaque handles and direct/native buffers.

Rules:

- no raw pointer escapes into feature code;
- no panic unwinds across JNI;
- every pointer and length is validated;
- each handle is typed and session-generation checked;
- native methods remain coarse-grained;
- large media is never returned as a complete `ByteArray`;
- Rust never calls back into Kotlin; progress is polled per [`interop/FFI_CONTRACT.md`](interop/FFI_CONTRACT.md) §10 and republished on the main dispatcher;
- cancellation is explicit;
- close is idempotent.

### 28.3 Native API handshake

At startup, before any vault opens, Kotlin calls the handshake exports frozen in [`interop/FFI_CONTRACT.md`](interop/FFI_CONTRACT.md) §2:

| Fact | Export | Rejected when |
| --- | --- | --- |
| native API version | `chur_abi_version_major` / `chur_abi_version_minor` | the major value differs from the one the application was built against |
| supported object-format range | `chur_object_format_min` / `chur_object_format_max` | the vault's `container_version` falls outside it |
| supported key-slot range | `chur_key_slot_format_min` / `chur_key_slot_format_max` | the slot format falls outside it |
| build flavor | `chur_build_flavor` | debug assertions or test hooks are compiled into a release application |
| required feature flags | `chur_capabilities` | a capability this build requires is not set |

Any rejection reports `ABI_INCOMPATIBLE` ([`ERROR_MODEL.md`](ERROR_MODEL.md)), fails closed before any vault opens, and MUST NOT be retried in the same process.

### 28.4 R8 and packaging rules

Any generated bindings that rely on reflection, native method names, or callback classes require explicit keep rules. Release validation must inspect the final APK/AAB, not only debug builds.

---

## 29. Concurrency and memory

- KMP wraps blocking native calls on bounded I/O dispatchers.
- The UI thread never performs Argon2id, large I/O, or media decryption.
- Imports and readers use bounded buffers.
- Concurrent operations are limited per device capability.
- A single object reader serializes or safely coordinates overlapping requests according to Rust policy.
- Lock cancellation outranks ordinary operation completion.
- Android `ByteArray` clearing is best effort; secret buffers are short-lived and never converted to `String`.
- Direct buffers must not outlive their native operation.
- Player buffering is bounded and invalidated on session expiration.

The architecture MUST remain safe under races between:

- lock and playback read;
- lock and import commit;
- process backgrounding and biometric completion;
- source-provider cancellation and native I/O;
- activity recreation and prompt completion.

---

## 30. Performance and resource budgets

Benchmarks are required for:

- cold start before native initialization;
- time to render the public shell;
- biometric-to-library latency;
- Argon2id latency and memory pressure;
- photo import throughput;
- multi-gigabyte video import throughput;
- random seek latency;
- thumbnail grid scrolling;
- native/Kotlin copy count;
- battery use during encryption and playback;
- SQLCipher/private-catalog query latency;
- lock completion latency;
- package size per ABI.

Performance optimization MUST NOT bypass authentication, integrity verification, buffer bounds, or session invalidation.

Baseline Profiles and Macrobenchmark SHOULD cover public startup, unlock transition, library scroll, viewer open, and video seek once implementation exists.

---

## 31. Accessibility and localization

The public and private UIs must remain accessible without leaking private content to persistent external services.

Requirements:

- content descriptions avoid unnecessary filenames;
- lock and recovery flows work with TalkBack;
- authentication errors are understandable but non-oracular;
- large text and adaptive layouts do not reveal private UI behind overlays;
- locale-aware display formatting never alters canonical Rust serialization;
- accessibility-node exposure for private content is minimized to what the current screen requires;
- panic lock remains reachable under accessibility settings.

Chur does not claim protection from a malicious accessibility service on an unlocked device.

---

## 32. Testing strategy

### 32.1 Shared and unit tests

- UDF reducers and ViewModels;
- lock-state transitions;
- redacted error mapping;
- public/private navigation separation;
- backup-policy decisions;
- platform capability mapping;
- fake picker and file-descriptor adapters;
- player coordination;
- session invalidation.

### 32.2 Instrumented Android tests

- Keystore slot creation and unwrap;
- authentication cancellation and invalidation;
- rotation/re-enrollment after recovery;
- Photo Picker and SAF import paths;
- seekable and non-seekable providers;
- Media3 random seek and lock interruption;
- `FLAG_SECURE` and task-cover behavior where testable;
- backup-exclusion verification;
- process death during import/export;
- cache cleanup after crash;
- notification redaction;
- real/decoy platform-state separation.

### 32.3 Device matrix

At minimum:

- hardware-backed Keystore device;
- StrongBox-capable device;
- device without StrongBox;
- biometric enrollment and invalidation scenarios;
- low-memory device;
- API 29, one mid-range level, and the current level, per [ADR-0017](adr/0017-freeze-the-supported-device-set.md);
- OEM launchers if alternate presentation is enabled;
- large cloud-backed picker source;
- a 16 KiB page-size device running Android 15 or later;
- emulator for deterministic CI flows.

### 32.4 Security fault injection

- stale native handle after lock;
- invalid descriptor ownership;
- truncated provider stream;
- storage-full before final commit;
- process kill between fsync and catalog commit;
- corrupted platform slot;
- restored ciphertext without Keystore key;
- partial share destination;
- logging assertions that scan for known private test values.

---

## 33. CI and release gates

Android CI SHOULD include:

```text
Kotlin/KMP unit tests
Compose UI tests
Android lint
Detekt / formatting
Rust unit and property tests
cargo fmt / clippy
JNI binding verification
NDK builds for declared ABIs
instrumented smoke tests
APK/AAB content inspection
R8 release build
license and dependency audit
secret/log leakage tests
```

Release is blocked when:

- a declared ABI lacks the native library;
- a packaged native library is not 16 KiB page-aligned;
- native and Kotlin API versions disagree;
- debug symbols or debug logging ship incorrectly;
- backup rules include prohibited paths;
- private data appears in screenshots, logs, or saved state tests;
- platform slot recovery has not been exercised;
- Rust format vectors fail on Android;
- release minification breaks FFI;
- security invariants are not covered by required tests.

Production claims require independent review of the Rust core, key-slot integration, import/export paths, and Android privacy surfaces.

---

## 34. Implementation sequence

### Phase A — shell and native handshake

- Android application/module skeleton;
- Compose host and public shell;
- platform contracts;
- Rust library loading and version handshake;
- locked-only lifecycle and privacy overlay;
- JSON Notes, public camera files, and platform preferences for public data.

### Phase B — recoverable local unlock

- password/recovery slot through Rust;
- Android Keystore platform slot;
- `BiometricPrompt` flow;
- invalidation and re-enrollment tests;
- secure graph creation/destruction.

### Phase C — photo vault

- Photo Picker import;
- file-descriptor bridge;
- encrypted thumbnails;
- private authenticated image loader;
- library and viewer;
- verified export;
- atomic lock and cache clearing.

### Phase D — video and audio

- Media3 `DataSource`;
- random seek;
- audio playback;
- waveform/poster derived assets;
- large-file fault injection and benchmarks.

### Phase E — decoy and discreet presentation

- independent decoy platform slots and namespaces;
- public utility completeness;
- task/notification privacy;
- optional launcher presentation after policy and OEM testing.

### Phase F — direct peer sync

- direct foreground peer connection;
- resumable encrypted objects;
- opaque signed operation logs;
- restore and device enrollment;
- no background plaintext work by default.

---

## 35. Required Android ADRs

Before production implementation is frozen, record decisions for:

1. minimum supported API level;
2. Android Gradle Plugin, JDK, NDK, and Rust toolchain versions;
3. production ABI set;
4. Keystore authentication modes and timeout policy;
5. StrongBox user-facing behavior and fallback;
6. platform-slot binary representation;
7. backup and device-transfer inclusion rules;
8. SQLCipher build and packaging on Android;
9. JNI versus generated control-plane binding details;
10. direct-buffer ownership contract;
11. foreground-service policy for long user operations;
12. alternate launcher presentation and store-policy review;
13. media notification and lock-screen control policy;
14. screenshots and `FLAG_SECURE` defaults;
15. analytics/crash-reporting provider and redaction guarantees;
16. baseline performance budgets.

---

## 36. Android security checklist

Before an Android release candidate:

- [ ] App starts in `PublicLocked` after process death.
- [ ] Private navigation is never restored.
- [ ] Keystore contains only platform key material, not media keys.
- [ ] Password/recovery unlock works after platform-key invalidation.
- [ ] StrongBox failure has a tested safe fallback.
- [ ] Real and decoy platform aliases and namespaces are unrelated.
- [ ] Room/DataStore contain no private metadata.
- [ ] Photo/video imports do not require broad library permission where picker access is sufficient.
- [ ] Complete media never crosses Kotlin as one `ByteArray`.
- [ ] Media3 readers fail with `SESSION_EXPIRED` after lock.
- [ ] Lock clears private image, player, decoder, and Rust caches.
- [ ] `FLAG_SECURE` and task-cover policies match product settings.
- [ ] Notifications contain no private names, counts, thumbnails, or deep-link data.
- [ ] Auto Backup excludes device-bound and plaintext state.
- [ ] Restored ciphertext requires a valid portable recovery slot.
- [ ] Scratch files are backup-excluded and cleaned after interruption.
- [ ] Logs and crash reports pass private-value scanning tests.
- [ ] Release AAB contains all expected native ABIs and no debug native artifacts.
- [ ] Rust/Kotlin API handshake fails closed on incompatibility.
- [ ] Cross-platform golden vectors pass on Android.

---

## 37. Play Store, privacy, and compliance

### 37.1 Review disclosure

Google Play review receives complete documentation of the vault, decoy vault, discreet presentation, launcher alias, recovery, and authentication flows. The public shell MUST NOT be used to conceal dormant behavior from review.

### 37.2 Data safety declaration

The Data safety form MUST match the shared store answers in [`product/DISCREET_MODE.md`](product/DISCREET_MODE.md) and the implementation that ships:

| Data safety question | v1 answer |
| --- | --- |
| Is data collected or shared? | No data goes to the developer or a third party. Data leaves the device only in an export or a direct device connection that the user starts |
| Photos and videos | Stored on device only and encrypted; not collected |
| App activity and diagnostics | Not collected by default |
| Is data encrypted in transit? | Yes. A direct device connection sends encrypted peer frames. The user-started security check of §25.1 uses HTTPS and sends no user data |
| Can the user request deletion? | Yes, in-app; deletion is local |
| Independent security review | Declared only after one exists |

### 37.3 Permissions justification

Every declared permission MUST have a documented product need in §24 and MUST be requested at point of use. The media read permissions are declared for source deletion (§14.5) and requested only when the user asks to delete an imported original; import uses the Photo Picker and requests none. `ACCESS_LOCAL_NETWORK` is declared for a direct connection to another device (§24). Chur requests it only when the user starts that connection. No accessibility service, device-admin, overlay, `QUERY_ALL_PACKAGES`, or usage-stats permission is declared.

### 37.4 Encryption export compliance

The release process answers Google Play's US export-compliance question on the basis of the suite in [`CRYPTOGRAPHY.md`](CRYPTOGRAPHY.md) §6. Legal classification, the storefront and jurisdiction list, and any filing belong to the compliance record in [`assurance/RELEASE_GATES.md`](assurance/RELEASE_GATES.md#compliance), which is owned by the repository maintainer and blocks Gate 3. They are release tasks rather than cryptographic design decisions, and the answer MUST match the one given to Apple in [`IOS.md`](IOS.md) §37.3.

### 37.5 Deceptive-behaviour policy and the alternate icon

Play's Device and Network Abuse and Deceptive Behavior policies prohibit an app that hides itself or misrepresents its function. The discreet presentation stays inside those policies only while every one of the following holds, and each is a release check:

- the launcher alias changes only after explicit configuration and can be reversed from authenticated Settings;
- the package stays visible in Settings, installed-app lists, and device-policy tooling;
- the public shell is a working utility rather than a facade over dormant behavior;
- the store listing and the review notes describe the vault and the alternate icon;
- no component is enabled to evade uninstall, parental controls, or policy enforcement.

An alternate presentation that fails any of these is removed from the release rather than shipped and appealed.

### 37.6 Security claims

The forbidden-claim list is owned by [`product/DISCREET_MODE.md`](product/DISCREET_MODE.md). Marketing MUST NOT exceed it and MUST NOT differ between Google Play and the App Store.

---

## 38. References

- [Chur README](../README.md)
- [Chur system architecture](ARCHITECTURE.md)
- [Chur iOS platform architecture](IOS.md)
- [Chur error model](ERROR_MODEL.md) — the sole registry of error codes and values
- [Rust-KMP FFI contract](interop/FFI_CONTRACT.md) — exports, handles, handshake, and read semantics
- [Android integration contract](interop/ANDROID_INTEGRATION.md)
- [Media pipeline contract](interop/MEDIA_PIPELINE.md)
- [Android Keystore system](https://developer.android.com/privacy-and-security/keystore)
- [Biometric authentication](https://developer.android.com/identity/sign-in/biometric-auth)
- [Android Photo Picker](https://developer.android.com/training/data-storage/shared/photo-picker)
- [Storage Access Framework](https://developer.android.com/guide/topics/providers/document-provider)
- [Android Auto Backup](https://developer.android.com/identity/data/autobackup)
- [Media3 customization](https://developer.android.com/media/media3/exoplayer/customization)
- [`FLAG_SECURE`](https://developer.android.com/reference/android/view/WindowManager.LayoutParams)

---

## 39. Summary

The Android implementation is a thin, security-sensitive platform shell around shared KMP/CMP application code and a Rust-owned vault runtime.

Its central obligations are:

```text
Authorize platform key use without becoming the key hierarchy.
Provide bounded file-descriptor and media-player integration without owning vault bytes.
Protect Android lifecycle, task, notification, and backup surfaces.
Invalidate every private operation on lock.
Keep public-shell persistence completely separate from private-vault state.
```

When an Android convenience conflicts with Rust ownership, recoverability, integrity, or deterministic locking, the security invariant wins.
