# Plaintext Lifecycle

> **Status:** Proposed normative handling policy

Plaintext is a toxic, temporary resource. Chur minimizes where it appears, how long it exists, and which subsystem can retain it.

## 1. Inventory

Potential plaintext locations:

| Location | Allowed | Lifetime/policy |
| --- | ---: | --- |
| Rust secret buffers | Yes | unlocked operation/session only; zeroize |
| Rust media buffers | Yes | bounded operation; overwrite/reuse |
| JNI/direct buffers | Yes | bounded call; explicit ownership |
| Kotlin `ByteArray` | Bounded | control data, authenticated document/OCR ranges, extracted UTF-8 text, and bounded private note attachments; clear best-effort |
| decoded document text | Yes | at most a 1 MiB UTF-8 prefix; current viewer/session only; drop references on disposal or lock |
| private note text | Yes | bounded open editor and list previews; explicit save, or the bounded save of an ordinary lock, to SQLCipher only; drop UI references on lock/disposal |
| OCR text and page pixels | Bounded | extraction only; page pixels pass in anonymous memory regions from the decoder child to the OCR child; clear owned arrays and rasters and close the regions after custody drains; persist text only in SQLCipher |
| Swift `Data` | Bounded | interop, incoming authenticated chunks, and bounded PDF input; clear owned bytes after consumer custody drains |
| decoded image surfaces | Yes | session-scoped cache; clear on lock |
| Media3/AVFoundation buffers | Yes | player lifetime; invalidate on lock |
| private catalog pages in memory | Yes | DB connection lifetime |
| scratch files | Exceptional | protected, backup-excluded, random-named, promptly deleted |
| public JSON/preferences/camera files or DB | No | private-vault data forbidden; public-shell content has a separate policy |
| logs/analytics/crash reports | No | forbidden |
| clipboard | No by default | explicit user export only with warning/policy |
| notifications/widgets/search | No | forbidden |
| app-switcher snapshot | No | privacy overlay |

## 2. Unlock

During unlock:

- password bytes enter Rust once when possible;
- derived KEK and candidate root are scoped to the operation;
- no private catalog opens until root/vault context authenticates;
- failed candidates are cleared;
- platform APIs receive only the bytes required for their key-slot operation;
- feature state receives only an opaque session handle.

The application layer keeps credential copies short:

- the unlock form and the recovery form drop their text when the user submits it and when the form leaves the screen;
- the password and the recovery phrase cross the FFI as byte arrays that the caller zeroes after the call;
- an intermediate array that a ranged read or a player read copies plaintext through is zeroed after the copy, and a ranged read that fails part way zeroes what it already filled.

Residual: Compose holds the field text as a `String`, and the input method, the text layout and the IME connection keep their own copies. A `String` cannot be zeroed, and those copies stay in the managed heap until the garbage collector reuses the memory. §9 applies to all of them.

## 3. Import

Preferred path:

```text
platform picker/file descriptor
    → bounded read buffer
    → platform probe/derivative step when required
    → Rust encryptor
    → temporary ciphertext
    → authenticated final commit
```

Requirements:

- do not create an unprotected duplicate solely for import;
- use streaming and bounded buffers;
- keep decoded derivatives only long enough to encrypt them;
- cancel promptly on lock;
- clean partial plaintext and temporary ciphertext according to journal state;
- never delete source before durable encrypted commit.

### 3.1 External shares

[Share to Chur](../product/INCOMING_SHARES.md) is untrusted ingress. Android keeps content URI grants in process memory and bounds shared text in an owned memory-backed descriptor. It creates no persistent plaintext copy. Opening sources requires import confirmation in the current session; late results after lock are closed.

The iOS extension necessarily handles provider plaintext before a vault session exists. It encrypts one bounded chunk at a time into an independent App Group queue under a fresh per-item AES key wrapped to the main app's public receiving key. No vault secret enters the extension. It clears owned buffers, but cannot erase NSItemProvider, managed, or platform copies. The queue contains encrypted metadata and payload only and is excluded from backup.

After unlock and confirmation, the main app authenticates the complete incoming envelope before exposing a source. Documents and text stream through a pipe without plaintext scratch. URL-only media codecs may use protected scratch under §5's shared caps and lock cleanup. A shortened or cancelled producer must not commit a prefix as a complete original. Consuming or discarding removes the queued ciphertext; automatic replay cannot duplicate completed imports.

### 3.2 Android provider I/O

Native operations receive app-owned pipes for provider streams. A keyless host worker copies each provider source or destination. Native reads and writes poll cancellation at most every 50 ms while waiting and fail after 30 seconds without progress. Android rejects direct provider FUSE descriptors before native metadata access. Lock cancels all owned operations before it waits for any worker.

The host admits at most 32 input workers and 4 output workers, without a task queue. Each worker owns one 64 KiB buffer plus the kernel pipe buffer. A provider failure must not become a successful end of input: the input bridge keeps its writer open until native cancellation or timeout rejects the partial import. Cleanup does not join a blocked provider or close its foreign descriptor on the lock path.

Provider opens also run on keyless workers, with at most four export-open workers and four archive-input-open workers. The caller polls cancellation every 50 ms and stops after 30 seconds without an open result. A late result is closed by its worker. A hostile provider can prevent deletion of an unpublished empty destination; this does not justify retaining the caller or its credential.

A blocked export provider can retain a bounded buffer of plaintext that the user already approved for export. It holds no vault key or session handle. Its slot remains occupied until its syscall and cleanup return. A provider can therefore exhaust these bounded slots until process restart. This is an availability limit, not a secure-erasure guarantee.

Encrypted archive APIs require seekable files. Android stages native-generated archive ciphertext for export in random app-private cache files. For import, it checks the eight-byte `CHURBAK1` marker before creating a file, then stages the untrusted package bytes without decrypting them. A short or different marker is rejected without a disk write. The marker does not authenticate the package or prove that its payload is encrypted; native restore still validates the complete format and authenticates its records. These files are deleted on completion or cancellation; stale output files are removed at startup. Full backups retain their existing size policy and fail on filesystem exhaustion. This staging must never become a general plaintext import cache.

## 4. Viewing and playback

- decrypt only requested image/byte ranges;
- authenticate before releasing each range;
- use a separate private image loader/cache;
- scope cache keys to session generation;
- stop players and invalidate readers on lock;
- avoid exporting private file paths to UI state;
- clear accessibility semantics when covered/locked.

Document previews add no plaintext scratch file. Text preview decodes at most a 1 MiB authenticated UTF-8 prefix. It shows truncation and rejects malformed text. Clear the byte array after decoding and drop UI text references on disposal or lock. Managed strings, platform text layout, and graphics surfaces cannot provide a secure-erasure guarantee. Do not enable text selection, clipboard, active HTML, scripts, external links, or an external viewer by default.

PDF preview is optional and limited to 32 MiB of encoded data and one raster page at a time, with at most 2048 pixels per edge and 4 million pixels. Android uses a read-only proxy descriptor over authenticated ranges. iOS holds an authenticated native buffer for the Core Graphics document lifetime. Release the reader, PDF parser, bytes, and raster on disposal or lock. Native platform PDF parsers run in the app process; a malformed file can still expose platform parser defects. An unavailable, protected, malformed, or oversized preview falls back to metadata and explicit export. Preview limits never limit original storage or streaming export.

Import derivatives and OCR decode in disposable child processes, [Android](../ANDROID.md#151-decoder-processes) section 15.1. A child receives no descriptor, path, vault handle, or key. It reads authenticated or provider bytes through bounded Binder range reads and returns one result in a region of anonymous memory. A PDF for recognition is held in anonymous memory or, on API 29, behind a proxy descriptor, of at most 32 MiB; no child writes a scratch file. The OCR child receives only page pixels. The parent closes the source readers before it waits for each child to exit, and then closes every region it holds. It does not overwrite a region that another process made. A child's own memory ends with the process; it is not a secure-erasure guarantee. Source ranges and results also pass through Binder transaction buffers and recycled `Parcel` objects in the parent and the child. Chur clears its own byte arrays, but it cannot clear those platform buffers; their contents stay until Binder reuses the memory or the process ends. This is a residual risk.

### 4.1 Private note editing

A private note title has at most 256 UTF-8 bytes and its body at most 256 KiB. List pages contain at most 100 bounded previews. Private editing uses a separate controller, no public NoteStore, and a null saveable-state registry. Markdown preview renders locally in Compose without HTML/script execution or resource fetching. External HTTP/HTTPS/mail links require confirmation. Source, undo, find/replace and outline remain route-owned. Save is explicit; errors retain session edits for retry. An ordinary lock (control, background, or idle timeout) captures dirty editor text, conceals the screen at once, and then saves the text as a new revision to SQLCipher with the expected-revision check before the native close. A save that has not started its native call within 2 seconds, or before a panic, does not start. A native call already in progress cannot be interrupted; the close waits for it as for any other native call. A conflict keeps the newer revision and drops the text. Panic lock, disposal, and identity change save nothing. Every lock then drops text, identifiers, previews, and search state. Only real input refreshes the idle timer.

Modern and legacy clipboard write guards, context-action filtering, hardware shortcuts, and accessibility action guards prevent Copy/Cut. Cut must not delete editor text. Paste is an explicit user action and uses the existing clipboard without clearing it. Keyboard settings request no personalized learning on Android and disable autocorrection; they do not establish a trusted input method. Managed text and platform layout/input copies have no secure-erasure guarantee.

On iOS, the application delegate rejects custom keyboard extensions for the whole app, including private notes and search. Other extension points remain available. The system keyboard and the operating system remain trusted. This policy does not prevent input access on a compromised device.

Private note attachments live as note-owned BLOB rows in SQLCipher, including filenames and MIME metadata. The UI reads one authenticated catalog file of at most 8 MiB for a static local image preview; decoded images are at most 384 pixels per edge and route-owned. No network loader or plaintext scratch file is used. Repeated Markdown references share decode jobs; note-level count/aggregate bounds also bound image retention. Native and host input/read arrays are cleared after their consumer finishes, including cancellation and late results after lock. Private package import commits source and all files in one transaction; plaintext package export uses the saved-revision native export operation and the existing warning and destination policy.

Private-note UTF-8 request/output arrays are bounded and cleared after interop. Rust clears owned note text and the export buffer on drop. Export requires the normal plaintext warning, snapshots a saved revision, and releases catalog access before writing the owned destination. The existing scratch and cancellation rules apply. See [`../product/PRIVATE_NOTES.md`](../product/PRIVATE_NOTES.md).

## 5. Scratch files

Some platform codecs, editors, share targets, or APIs require a file URL. Scratch plaintext is allowed only under an explicit policy:

- app-private directory;
- strongest compatible file-protection class;
- random opaque filename and extension only when required;
- excluded from backup and indexing;
- minimal permissions;
- bounded lifetime and size, within the caps below;
- deletion immediately after consumer completion;
- startup cleanup of abandoned entries;
- no claim of physical overwrite on flash.

No scratch journal exists. The startup cleanup deletes the whole scratch directory, so it needs no record of which entries were abandoned.

The caps are checked before the first plaintext byte is written. Exceeding any of them fails the operation with `RESOURCE_LIMIT_EXCEEDED`; nothing is truncated, and no existing entry is evicted to make room.

| Cap | Value |
| --- | --- |
| single scratch entry | at most 4 GiB, and never more than the plaintext length of its source object |
| concurrent scratch entries | at most 4 |
| total scratch directory | at most 8 GiB |
| lifetime after the consumer completes or is cancelled | none; deletion is part of the completion path |
| lifetime while a consumer holds the entry | at most 30 minutes, after which the entry is deleted and the consumer sees a closed file |
| lifetime across a lock or a process restart | none; §8 step 8 and the startup cleanup above delete every entry |

An object larger than the single-entry cap has no scratch path. The range reader of [`../interop/MEDIA_PIPELINE.md`](../interop/MEDIA_PIPELINE.md) serves it instead, which is the preferred path at every size: a scratch file is permitted only where a platform API accepts nothing but a file URL. The cap sits far below the 1 TiB object limit of [`../format/OBJECT_CONTAINER_V1.md`](../format/OBJECT_CONTAINER_V1.md) §16 for exactly that reason, and the directory cap keeps the worst case inside the storage preflight of [`../assurance/PERFORMANCE_BUDGETS.md`](../assurance/PERFORMANCE_BUDGETS.md) §7.

## 6. Export

```text
Rust verified reader
    → protected destination chosen by user
    → platform save/share flow
```

The user is explicitly leaving the vault boundary. Chur should state that recipients, Photos, Files, editors, and share extensions may persist plaintext according to their own policies.

## 7. Background behavior

Chur transfers no data in the background or while the vault is locked. Cleanup that needs no key can run without an unlocked session.

It must not:

- derive/open root keys;
- generate plaintext thumbnails;
- inspect private metadata;
- create plaintext scratch;
- keep a session alive solely for convenience.

## 8. Lock sequence

Conceal the private UI and invalidate pending UI results synchronously when a lock is requested, before waiting for native operations or the repository mutex. The sequence below describes native cleanup, not permission to keep private pixels visible until it finishes. Creation, recovery phrase issuance and confirmation, and private metadata loads must reject results from an ended session epoch. Concealing the screen does not by itself complete native cleanup.

1. transition session to cancelling;
2. prevent new private operations;
3. stop players/decoders;
4. invalidate handle generation;
5. close private catalog;
6. zeroize root/collection/object keys;
7. clear decoded caches and feature projections;
8. delete every scratch entry;
9. show public/neutral UI.

Lock completion should be measurable and covered by performance budgets.

## 9. Memory limitations

`zeroize` and mutable-buffer overwrites reduce exposure but cannot prove erasure from:

- compiler/runtime copies;
- immutable strings;
- GC heap history;
- OS swap/compressed memory;
- GPU/display surfaces;
- codec-internal buffers;
- hostile kernel snapshots.

Avoid creating copies rather than relying on later erasure.

## 10. Diagnostics

Private values are forbidden from:

- `Debug`/`Display`;
- exception text;
- coroutine/task names;
- signposts/traces;
- screenshots in bug reports;
- analytics properties;
- crash breadcrumbs;
- network debugging proxies.

Synthetic fixture identifiers may be logged only in test builds.

## 11. Verification

Tests should inspect:

- public DB and preferences after private workflows;
- app files/backups after scratch use;
- logs/crashes for injected canary values;
- cache contents before/after lock;
- stale FFI readers;
- process-death restoration;
- background tasks while locked;
- platform snapshots and notifications.

## External file encryption

[External file encryption](../product/EXTERNAL_FILE_ENCRYPTION.md) accepts user-selected provider sources without requiring or creating a library vault. It streams plaintext into a temporary encrypted vault and publishes CHURBAK1. The public tool uses private-window, switcher-cover, transient credential, cancellation, and descriptor-custody rules. No plaintext staging copy is created by Chur. Provider originals and external output remain outside app cleanup authority.

## Selective archive transfer

Selective encrypted export and import keep plaintext in bounded native buffers and write only encrypted vault state to app-private staging. Export uses a new root and re-encrypts selected content. Import authenticates the complete source package before it mutates the destination. Source readers retain their existing revocation barriers. Staging is removed on completion or failure, with native orphan cleanup after an interrupted process.

Archive password fields have no saved-state registry. Transient picker ownership holds erasable credential bytes and a generation-bound selection, not a saved password string. A disposed owner clears credentials and rejects late results. Android archive launcher keys are scoped to the owner and do not use saved-state restoration, so a result from an earlier session cannot consume new credentials. Kotlin strings and platform input copies still have no physical-erasure guarantee.

The host reserves a bounded scratch capacity and supplies the same hard output limit to native code. Only successful output under the original session can be published. Provider cleanup is best effort; process death can leave an empty or incomplete external document. Published encrypted archives remain independent copies and cannot be revoked by changing or deleting the source. See [the product contract](../product/SELECTIVE_ENCRYPTED_EXPORT.md).
