# ADR-0078: Shared app decisions moved from code comments

- **Status:** Accepted
- **Date:** 2026-12-04
- **Decision owners:** @po4yka
- **Related:** [`0074-code-carries-no-comments.md`](0074-code-carries-no-comments.md)

## Context

[ADR-0074](0074-code-carries-no-comments.md) removed every source comment. A review classified each comment group, and 181 groups in this area recorded a decision that no ADR or specification under `docs/` stated. This record keeps those decisions. Each entry links to the line that held the comment at commit `728b73d6`. Decisions that an existing document already stated are not repeated here.

## Decision

The decisions below are accepted as they stood in the code. A later change to one of them updates its entry here, or moves it into the specification that owns the subject.

### Session transitions and library results

- `SessionCoordinator` permits one entry request at a time. Concealment invalidates the request immediately. Only the last cleanup for the current epoch can release the privacy cover. Replacing an open vault advances the epoch and retains the credential request that authorized the replacement.
- `LibraryController` publishes an immutable snapshot for each query. A refresh keeps the loaded row count and reads at most 500 rows per call. If the catalog generation changes during the read, restart once. On a second change, keep the previous snapshot and report a conflict. A newer query or a lock invalidates pending reads.
- A favorite change cannot alter timeline membership or sort order. If the catalog advanced by one generation and the count agrees, update only the selected rows. For another scope or a larger change, read the window again.
- A committed library change remains successful if a projection cannot refresh. Ask the user to refresh the display. Permanent deletion stops at the first unconfirmed item. Report the confirmed prefix, the unconfirmed item and the count of items not attempted. Do not claim that the unconfirmed item is intact.

### Album export directory

- An export directory lease creates exclusively, sanitizes names, picks an unused suffix on collision, and never replaces an existing file. Export must not overwrite user files or follow a name from private metadata. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/AlbumExport.kt:14`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/AlbumExport.kt#L14))
- An export name is one path component and never a path from private metadata; hosts validate it again. A name from private metadata could escape the export directory. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/AlbumExport.kt:25`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/AlbumExport.kt#L25))

### Android activity recreation

- start runs once and arms one idle timer even though Android recreates an activity for locale, font scale, display size, and resize. The timer lives on a scope no host cancels, so a second run would arm a second timer. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:499`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L499))
- begin runs start on the controller own scope, not on a window-bound scope. An activity lifecycleScope is cancelled at onDestroy, which cancelled start at a suspension point and left no idle timer and started unset. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:532`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L532))

### Android trusted files anchor

- The public utility store rejects symbolic links below its anchor directory. The Android files anchor can use a /data/data alias, so a link under it could redirect writes. ([`shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/publicshell/PublicUtilityStore.android.kt:18`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/publicshell/PublicUtilityStore.android.kt#L18))

### Apple device slot

- The Keychain authorizes release of the device secret and Rust checks it against the vault. The Keychain is not trusted to decide that the secret is right. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/IosAppleDeviceUnlock.kt:20`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/IosAppleDeviceUnlock.kt#L20))

### Archive credential lifetime

- An archive credential is registered on the UI thread before archive staging or a queued native call starts. The controller must be able to erase the credential on lock before any native work holds it. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:2281`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L2281))

### Auto lock minimum

- The auto-lock choice has a floor above zero: a zero limit is read as the shortest choice, not as an immediate lock. The idle timer checks every second while the vault is open and setAutoLock needs an open vault, so a choice that locked within seconds could never be undone. A running import or export refreshes the idle clock by progress polls and would stop at the first check. ([`shared/app/src/androidHostTest/kotlin/dev/po4yka/chur/app/AutoLockHostTest.kt:76`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/androidHostTest/kotlin/dev/po4yka/chur/app/AutoLockHostTest.kt#L76))

### Clipboard sensitive

- iOS has no sensitive clip mark, so the clip stays on device and expires after two minutes. Platform limit. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/SensitiveCopy.ios.kt:10`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/SensitiveCopy.ios.kt#L10))

### Content index extraction

- Text files use bounded authenticated bytes and never enter a native media parser. A parser on untrusted bytes is attack surface. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/ContentTextExtractor.kt:38`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/ContentTextExtractor.kt#L38))
- Text extraction accepts strict UTF-8 only. A binary file must not become searchable garbage. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/ContentTextExtractor.kt:57`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/ContentTextExtractor.kt#L57))

### Content index privacy

- The content index UI state holds counts only. Platform errors, file names, and OCR text never reach the UI or logs. Private text must not appear in any projection. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ContentIndexController.kt:138`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ContentIndexController.kt#L138), [`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ContentIndexController.kt:27`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ContentIndexController.kt#L27))

### Export destination ownership

- The controller owns an already-created SAF document even if another operation won the race while the picker was open. A refusal removes it. A created SAF document must not stay as an empty file in the user storage. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:2046`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L2046))
- A SAF document is owned before catalog metadata is read, so even an invalidated object deletes it. A document exists as soon as the picker returns. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:2086`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L2086))
- Only a complete verified object is written; the caller owns destination cleanup. A partial plaintext file must not remain. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:2111`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L2111))
- Provider delivery runs off Main. Delivery can wait after native keys are released. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:2120`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L2120))
- A lock or cancellation during provider publish still owns the file. The file must be deleted if the export did not finish. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:2122`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L2122))
- The selected folder grant is owned even if the session changed while the picker was open. A grant must not leak platform access. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:2138`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L2138))
- A selected folder token is consumed even if another operation wins the race. Platform access must not wait for the next lock. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:2170`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L2170))
- The destination lease is assigned before the caller resumes from the dispatcher handoff. A cancel during the handoff must still leave a lease for the finally block to release. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:2186`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L2186))
- A SAF URI returned by the picker already names an empty file, also after a busy refusal, so it is removed. An empty file must not stay in user storage. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:2431`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L2431))

### Gallery concealment

- Photos, video posters, and embedded audio covers use a concealed rendition when concealed. They can reveal private image details. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/GalleryThumbnails.kt:15`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/GalleryThumbnails.kt#L15))
- The viewer has its own thumbnail map and previews only the current page and its neighbours. Plain pixels of the viewer must not replace concealed gallery pixels. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/GalleryThumbnails.kt:37`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/GalleryThumbnails.kt#L37))
- A failed mosaic never falls back to the plain derivative. A fallback would reveal concealed content. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/Thumbnails.kt:153`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/Thumbnails.kt#L153))

### Haze backdrop privacy

- The blur renderer is owned by the unlocked shell only, sources hold shared content only, and secure video surfaces are never copied into the effect. A renderer outside the shell lifetime or a copied secure surface would carry private pixels past the lock. ([`shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/PlatformVaultScaffold.android.kt:60`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/PlatformVaultScaffold.android.kt#L60))

### Hdr native surface

- The player view keeps decoder HDR buffers on a native surface outside the Compose texture colour path. Routing HDR buffers through Compose would change their colour handling. ([`shared/app/src/androidMain/res/layout/chur_video_player.xml:2`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/androidMain/res/layout/chur_video_player.xml#L2))

### Image decoding exif

- Display decode uses ImageDecoder, not BitmapFactory, and catches every failure including runtime exceptions. ImageDecoder applies EXIF orientation and scales while decoding, and it throws runtime exceptions on some malformed files. ([`shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/Thumbnails.android.kt:16`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/Thumbnails.android.kt#L16))
- ImageIO is told to create from the whole image always and to cache immediately. This avoids the small camera thumbnail in the file and decodes before the call returns. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/Thumbnails.ios.kt:130`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/Thumbnails.ios.kt#L130))

### Ime private input

- Private fields ask the keyboard not to learn: Android adds IME_FLAG_NO_PERSONALIZED_LEARNING where Compose builds the EditorInfo, iOS uses KeyboardOptions. Compose has no field for the flag and assigns imeOptions outright, so a flag set earlier is lost. The flag is a request, not a boundary. ([`shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/PrivateKeyboard.android.kt:30`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/PrivateKeyboard.android.kt#L30), [`shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/PrivateKeyboard.android.kt:8`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/PrivateKeyboard.android.kt#L8), [`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/PrivateKeyboard.ios.kt:5`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/PrivateKeyboard.ios.kt#L5))

### Import codec ownership

- The codec owns its resources until the call returns, and a decoder with uncertain ownership stops the batch while the committed original is kept. A timeout must not leave a decoder reading a closed source. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/MediaImporter.kt:201`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/MediaImporter.kt#L201), [`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/MediaImporter.kt:207`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/MediaImporter.kt#L207))

### Import decoder stopped

- After a decoder stop, no later source opens in the same import. The process still owns uncertain resources. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:3729`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L3729))

### Import polling

- The import drain loop polls with a yielding delay on an I/O dispatcher. Polling never waits on the operation and the import is bounded by disk. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/MediaImporter.kt:258`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/MediaImporter.kt#L258))

### Import probe failure

- A failed media probe falls back to no probe so a readable original is still imported. A mislabeled hint must not lose an original. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/IosIncomingShares.kt:40`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/IosIncomingShares.kt#L40))

### Invitation secrets

- A peer invitation is a secret: it is never saved or copied automatically. A saved or auto-copied invitation would leak the pairing secret. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/PeerConnectionCard.kt:19`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/PeerConnectionCard.kt#L19))

### Ios animation decode

- ImageIO composites animation frames, including disposal, without a retained frame array. This bounds memory. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/ViewerAnimation.ios.kt:111`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/ViewerAnimation.ios.kt#L111))
- Animation frames decode on the UI thread. Close then cannot race a native decoder. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/ViewerAnimation.ios.kt:154`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/ViewerAnimation.ios.kt#L154))
- Core Foundation values are read directly. CFBridgingRelease does not produce Kotlin String or Map values. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/ViewerAnimation.ios.kt:173`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/ViewerAnimation.ios.kt#L173))

### Ios framework export

- The iOS side consumes a framework, which `apps/iosApp` presents. It is static and links `libchur_ffi.a` through the cinterop bindings of `:shared:core-ffi`, so the link is where the framework and the library are proved to agree on every symbol. The link does not prove the other half of what the host consumes. A Kotlin/Native framework exports its own module and the modules `export` names, and nothing else: a type of any other dependency reaches the header with its module prefix, or, when no exported signature refers to it, does not reach the header at all. `apps/iosApp/README.md` has the Xcode project write each name in `iosHostSymbols` above, and `docs/IOS.md` §30.1 gives "API compatibility verified in CI" as the direction for this framework. Kotlin accepts `export` only for a module the framework compilation already has as an `api` dependency, which is why `:shared:feature-import` is `api` below. `export` is also not transitive, so each module appears here on its own line. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`shared/app/build.gradle.kts:108`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/build.gradle.kts#L108))
- The archive this binary links, named by its build type. The cinterop klib carries the debug archive for every binary of the compilation, so the release framework would link the debug one without this: the linker takes the first archive that satisfies the symbols, and an explicit input is the only ordering the build controls. The link also depends on the Cargo task that produces exactly the archive it names. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`shared/app/build.gradle.kts:132`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/build.gradle.kts#L132))
- `LockPolicy`, which the `ChurController` initializer takes. The header carries no default argument, so the host writes one. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`shared/app/build.gradle.kts:148`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/build.gradle.kts#L148))
- `IosMediaCodec`, which step 5 gives the picked file URL. No exported signature refers to it, so without this line it is absent from the header rather than prefixed in it. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`shared/app/build.gradle.kts:155`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/build.gradle.kts#L155))
- The link task finishes with the check, and the workflow runs no step of its own. The `kotlin-native` job already runs this link, so the job checks the header by running what it ran before, and the command `apps/iosApp/README.md` gives a developer checks it as well. The check reads the header path from the binary, so a new target or a new `baseName` cannot leave it reading a file that another build wrote. The three values below are read here, at configuration time. A task action that reads the script instead holds a reference to the script, which the configuration cache refuses to store. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`shared/app/build.gradle.kts:160`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/build.gradle.kts#L160))
- The check depends on the link as well as finalizing it. A finalizer runs after a failure too, and the check would then read the header of the previous build and report the wrong fault; a finalizer whose own dependency failed is skipped instead. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`shared/app/build.gradle.kts:178`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/build.gradle.kts#L178))
- The task declares no output, so Gradle runs it whenever it is in the graph: an up-to-date or a cached link cannot make a different task up to date. This states that, so an output added later does not turn the gate into one that passes because it did not run. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`shared/app/build.gradle.kts:184`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/build.gradle.kts#L184))
- The whole attribute, not its start. A `swift_name` that only begins with a required name belongs to another declaration: `GateResultReason` begins with `GateResult`, so a match on the start reports a name the header does not declare as present. A class reads `swift_name("Name")` and a top-level function reads `swift_name("name(`. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`shared/app/build.gradle.kts:194`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/build.gradle.kts#L194))
- The archive is a linker option, not a klib the task would track on its own, so declaring it as an input is what makes a rebuilt Rust archive relink the framework instead of leaving a stale one in place. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`shared/app/build.gradle.kts:216`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/build.gradle.kts#L216))
- Each name `apps/iosApp/README.md` gives the Xcode project that an `export()` decides. `PrivacyCover`, `ExportSink` and `DeviceUnlock`, which the `ChurController` initializer also takes, are declared by `:shared:app` itself and reach the header whatever this list holds. The Objective-C header gives each Kotlin declaration a `swift_name`, and that name is what Swift writes. A declaration of a module the framework does not export keeps its module prefix, so `PeerSyncCoordinator` becomes `Core_syncPeerSyncCoordinator` and the line the README gives does not compile. A declaration no exported signature refers to is absent from the header. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`shared/app/build.gradle.kts:22`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/build.gradle.kts#L22))
- Native tests link the same C ABI the framework does, and the klib names no archive any more, so the test executable names the debug archive explicitly - tests run in the debug build type on both platforms. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`shared/app/build.gradle.kts:233`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/build.gradle.kts#L233))
- A native test executable has no .app bundle. Embed its host metadata so Compose performs the same strict refresh-rate sanity check as it does in the production UIKit host. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`shared/app/build.gradle.kts:241`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/build.gradle.kts#L241))
- The Apple triples and the Cargo output directory the framework links. `shared/core-ffi/build.gradle.kts` builds `libchur_ffi.a` per triple and per profile; which archive a framework binary links is decided below by the binary's build type, so a release framework links the release archive rather than the debug one the cinterop klib records. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`shared/app/build.gradle.kts:34`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/build.gradle.kts#L34))

### Ios fresh install

- The fresh-install check runs while protected preferences are available and before the host creates the private directory. After the directory exists, the install cannot be told apart from an older one. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/IosEntryPoint.kt:198`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/IosEntryPoint.kt#L198))

### Ios local network alert

- On iOS, one retry of an unopened socket is allowed after the inactive scene becomes active. BSD can refuse the first connect before iOS delivers its local network privacy alert. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:1819`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L1819))
- The retry waits up to one second for the scene notification; a network failure without an alert returns to the card. The scene notification queued by the connect needs time to arrive. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:1830`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L1830))

### Ios note store

- The note store is returned bound, not as a path, and its file sits beside the vault root, not inside it. A path in the framework header invites the host to open the file, and a directory with a public file in the vault root blurs the boundary. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/IosEntryPoint.kt:263`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/IosEntryPoint.kt#L263))

### Ios playback diagnostics

- Authenticated container declarations establish a missing audio group but do not override a decodable native alternate track. AVFoundation can omit a declared but unsupported MP4 audio track. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/PlaybackAssetDetails.ios.kt:20`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/PlaybackAssetDetails.ios.kt#L20))

### Ios privacy cover

- The privacy cover check is made in the controller, not in the iOS host. Kotlin/Native gives Swift a StateFlow value only as an untyped object. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:401`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L401))

### Ios private modals

- A modal controller keeps its own window info and constrains to UIKit safe guides. Compose 1.12 unions root insets into every scene. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosPrivateModals.kt:127`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosPrivateModals.kt#L127), [`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosPrivateModals.kt:308`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosPrivateModals.kt#L308))

### Ios resource loader

- The loader answers synchronously from one reader lease, publishes length only after completeness is confirmed, and caches one window. A partial source must not reach the decoder. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/Playback.ios.kt:468`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/Playback.ios.kt#L468), [`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/Playback.ios.kt:488`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/Playback.ios.kt#L488), [`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/Playback.ios.kt:512`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/Playback.ios.kt#L512), [`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/Playback.ios.kt:518`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/Playback.ios.kt#L518))

### Ios spirit renderer

- Metal renderers are allocated per UIKit view, and the view sits transparent over the canvas. An abandoned composition must not leak an engine. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/spirit/SpiritSurface.ios.kt:36`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/spirit/SpiritSurface.ios.kt#L36), [`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/spirit/SpiritSurface.ios.kt:55`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/spirit/SpiritSurface.ios.kt#L55))

### Ios test harness

- Vision needs the services of a fully booted iOS simulator. The default `simctl spawn --standalone` can report a successful request with no text. The build does not boot, stop, or select a user's device on their behalf. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`shared/app/build.gradle.kts:310`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/build.gradle.kts#L310))

### Ios uikit lock ordering

- On lock, the shared route is concealed before the logical cover is enabled, and UIKit is retired on the same UI turn. Controller-driven and background locks must not leave UIKit showing private content. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/IosEntryPoint.kt:86`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/IosEntryPoint.kt#L86))
- The native cover stays until Compose has rendered the neutral lock destination. The cover must not drop before the public screen is ready. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/IosLauncherActions.kt:6`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/IosLauncherActions.kt#L6))

### Ios uikit quirks

- UIKit delegates are weak, so the presentation retains them exactly as long as the presentation. A weak delegate would be freed during the presentation. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/notes/NoteFileActions.ios.kt:164`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/notes/NoteFileActions.ios.kt#L164))
- Search is dismissed once through its actual owner, then the latest shared navigation is projected. UIKit rejects navigation stack changes during the presentation. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt:1011`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt#L1011))
- Search text is set only when it differs. Setting it always disrupts selection and marked text. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt:1101`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt#L1101))
- The lock button on media gets an explicit white tint. A custom UIButton does not receive the adaptive foreground of UIBarButtonItem. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt:1235`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt#L1235))
- UIKit bars never share a UIBarButtonItem or its custom UIView. UIKit permits one parent per item. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt:231`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt#L231))
- The popover source item stays mounted until dismissal ends. UIPopoverPresentationController retains the exact sourceItem. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt:388`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt#L388))
- Search finishes its own dismissal before a modal uses the same root. UIKit rejects a second presentation on the same root. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt:409`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt#L409))
- Navigation controllers are shown and hidden through their own API, not by hiding only the bar. Hiding only the bar leaves navigationBarHidden false and a later show becomes a no-op that strands the bar. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt:877`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt#L877))
- The search delegate is revoked before UIKit synchronous dismissal callbacks. A callback from a retired search must not change state. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt:988`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt#L988))

### Ios vault chrome

- Menu and action labels stay generic and private projections live only in the chrome, with copies holding a weak owner and an epoch. UIKit keeps immutable menu copies after dismissal, so retiring the epoch releases private data and fences retained callbacks. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt:1119`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt#L1119))
- A fresh search delegate object is a visit lease, including same-screen re-entry. A retired visit must not reopen itself. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt:423`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt#L423))
- A verified, freshly mounted shared owner starts a presentation visit, and queued reconciliation cannot release a clear or lock latch. Repository generation can stay unchanged across a public file workflow. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt:467`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt#L467))
- The chrome is cleared before lock commands and when the Compose vault subtree leaves. Private projections must not outlive the vault subtree. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt:827`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt#L827))
- Presentation views are hidden first on clear. Transition snapshots and callbacks can exist until the next run loop but must not be displayed. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt:830`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt#L830))
- A delegate completion from a retired generation cannot finish a new transition. The native stack is reused across generations. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt:925`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt#L925))
- Only a completed native pop commits shared state. willShow never changes navigation. A cancelled interactive pop shows the original top. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt:931`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultChrome.kt#L931))
- UIKit retains a block, not a controller owned by the store. Empty retired leases can outlive a transition without holding its body. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultScenes.kt:134`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultScenes.kt#L134))
- A scene is a single presentation lease. Retired leases are never revived or reused. A reused lease could show a retired private screen. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultScenes.kt:39`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosVaultScenes.kt#L39))

### Ios video compat

- The segment sink rejects late writer callbacks without changing writer properties. The delegate is weak and its setter is illegal after writing starts. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/VideoCompatibility.ios.kt:184`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/VideoCompatibility.ios.kt#L184))
- HDR is converted to SDR through the built-in compositor. Encoder tags alone cannot convert HDR to 8-bit SDR. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/VideoCompatibility.ios.kt:196`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/VideoCompatibility.ios.kt#L196))
- Closing the segment sink forbids a late plaintext append. Segment callbacks can run off-thread. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/VideoCompatibility.ios.kt:213`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/VideoCompatibility.ios.kt#L213))
- A video input whose declared audio track the native demuxer omits is rejected. Otherwise the compatible copy would silently have no audio. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/VideoCompatibility.ios.kt:65`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/VideoCompatibility.ios.kt#L65))

### Ios vision ocr

- The viewer raster is mirrored for Vision through its orientation parameter, not by changing the shared preview pixels. Skia uses top-left coordinates. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/ContentTextExtractor.ios.kt:167`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/ContentTextExtractor.ios.kt#L167))
- No Kotlin exception may cross the Vision progress callback. Vision may deliver progress on another queue, and an exception there would end the process. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/ContentTextExtractor.ios.kt:188`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/ContentTextExtractor.ios.kt#L188))
- The cancellation wait starts before performRequests enters native code. Job cancellation then resumes it even while the worker is inside synchronous Vision. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/ContentTextExtractor.ios.kt:192`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/ContentTextExtractor.ios.kt#L192))
- The request and image stay alive until both native execution and cancellation drain. A freed image under a running request would corrupt memory. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/ContentTextExtractor.ios.kt:209`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/ContentTextExtractor.ios.kt#L209))
- Vision receives cancellation while its synchronous request drains before image release. Core Graphics decode and page rendering have no cancellation API and drain before release. The image must stay alive until native work ends. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/ContentTextExtractor.ios.kt:32`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/ContentTextExtractor.ios.kt#L32))

### Ios window capture

- On iOS there is no window-level capture switch. AutoFill reads only text fields that declare a content type. The platform offers no equivalent of the Android window flag. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/ExcludeWindowFromCapture.ios.kt:5`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/ExcludeWindowFromCapture.ios.kt#L5))

### Kotlin host test config

- Compose's Android runtime traces every composition through android.os.Trace, which the host tests' android.jar stubs to throw. Stubs that return defaults let a host test compose, as NoteDraftTest does, without a device. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`shared/app/build.gradle.kts:98`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/build.gradle.kts#L98))

### Kotlin module boundaries

- The waveform record of `MEDIA_PIPELINE.md` §6.1 is written by the import pipeline and drawn here, so the reader that parses it and the accumulator that produces it stay in one module. `api` rather than `implementation`: the framework exports this module, and Kotlin exports only an `api` dependency. The comment records a constraint or reason that the code does not show. See the decision text; the cited spec or platform behavior is the source. ([`shared/app/build.gradle.kts:268`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/build.gradle.kts#L268))

### Kotlin native interop

- A cast to the source item protocol is needed on UIBarButtonItem. Kotlin generated supertypes omit category protocol adoption. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosPrivateModals.kt:340`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/IosPrivateModals.kt#L340))

### Live photo restore

- Every digest is validated before any externally visible resource is created, and cleanup attempts every remaining destination while preserving the cancellation cause. An opaque file import can store damaged bytes, and a revoked grant must not hide the first failure. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/LivePhotoExport.kt:120`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/LivePhotoExport.kt#L120), [`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/LivePhotoExport.kt:63`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/LivePhotoExport.kt#L63))

### Lock cleanup ordering

- Re-encryption polling ends when the session locks. Rust cancels the operation as the session locks. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:1144`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L1144))
- The lock waits for started native entries before teardown. Native calls are synchronous and cannot be cancelled, so their tickets must end before teardown. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:1164`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L1164))
- Captured private-note saves run while the session is open and end before the native close takes the repository mutex. No save starts after its bound, and a native call started in the window ends before the close. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:1167`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L1167))
- The native session closes even if provider or filesystem revocation fails. A failure keeps the privacy cover on. Revocation can fail, and an open native session must not stay open because of it. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:1176`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L1176))
- An earlier cleanup never removes the privacy cover of a newer lock transition. Cleanups can finish out of order, and a failed cleanup keeps the cover and closes projections. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:1186`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L1186))
- Native opens are tracked apart from slow OS prompts and Main result delivery. A late native open must be closed even if its UI authorization expired. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:1204`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L1204))
- Stale-result teardown is registered before the ticket is released and is never joined from there. The teardown can wait for this ticket, so a join would deadlock. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:1212`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L1212))
- A joined lock cleanup Job may have failed. A fresh user attempt gets one new teardown, and credentials never open native state behind failed cleanup. A failed cleanup must stay visible to the next explicit credential attempt. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:1225`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L1225))
- Every teardown records the same barrier, including identity replacement and a late native open. A failure must reach the next explicit credential attempt even after native state became Locked. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:1256`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L1256))
- Cached plaintext is released even when native or platform cleanup fails. A cleanup failure must not leave plaintext in memory. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:1274`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L1274))
- A policy that retains the open session still invalidates an in-flight credential attempt when the host leaves the foreground. A credential attempt must not finish after the user left. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:1384`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L1384))
- With an open private editor, concealment runs outside the repository mutex so its save runs after it and before the close. The save needs the session open and the public screen must show at once. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:1419`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L1419))
- The thumbnail cache is cleared fully before the native idle close permits another credential operation. Decoded private pixels must not outlive the lock. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:1432`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L1432))
- A newer lock or authenticated session owns its own privacy cover after an idle close finishes late. The native close can finish before its Main continuation. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:1438`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L1438))
- A new credential attempt must wait for an earlier native lock to end. An attempt that overtakes a lock would open native state behind unfinished cleanup. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:168`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L168))
- A panic or background during native teardown revokes the whole-app authorization before it opens the shell. Teardown suspends, so the route can change under it. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:3389`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L3389))
- Unlock authorizes and publishes on the Main turn before platform teardown suspends. A late endUnlock must never run stale native cleanup against a newer password session. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:899`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L899))

### Markdown renderer quirks

- Task-list marker tokens are kept byte for byte. JetBrains CHECK_BOX nodes also cover trailing list indentation. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/notes/MarkdownEditor.kt:210`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/notes/MarkdownEditor.kt#L210))
- Inline image alt text is used only when all descriptions of a URL match. The upstream inline API deduplicates by URL and gives no placement identity. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/notes/MarkdownEditor.kt:228`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/notes/MarkdownEditor.kt#L228))
- The inline image component resolves the attachment id from a resolved URL. Renderer 0.46 passes a resolved URL here, unlike the block image component. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/notes/MarkdownEditor.kt:263`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/notes/MarkdownEditor.kt#L263))

### Media3 artwork derivative

- Audio artwork shows the bounded authenticated derivative, and Media3 must not decode artwork from the original. A decode of the original would read more plaintext than the bounded derivative allows. ([`shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/Playback.android.kt:287`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/Playback.android.kt#L287))

### Media3 controls chrome sync

- Media3 controller animation is disabled so the controls show and hide at once. Media3 does not restart its hide timeout for controls that still slide in, so a rule that changes then would keep the old timeout and hide them. ([`shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/Playback.android.kt:301`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/Playback.android.kt#L301))
- Popup entry points of the Media3 settings are replaced while the real controller is kept. Native settings use focusable PopupWindows that cover the viewer lock. ([`shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/Playback.android.kt:324`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/Playback.android.kt#L324))

### Media3 mime type

- An unknown content type is passed through to Media3 unchanged instead of being replaced by a guess. Media3 sniffs the stream for an unknown type, which works and only costs a read. ([`shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/Playback.android.kt:522`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/Playback.android.kt#L522))

### Native buffer ownership

- Ownership of native buffers and leases is assigned before any cancellable handoff, and released in a non-cancellable block. A cancellation at a dispatcher handoff would leak or leave a buffer referenced. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/LivePhotoExport.kt:42`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/LivePhotoExport.kt#L42), [`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/Documents.kt:140`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/Documents.kt#L140), [`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/ViewerAnimation.kt:68`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/ViewerAnimation.kt#L68), [`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/ViewerAnimation.kt:86`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/ViewerAnimation.kt#L86))

### Note attachment images

- Only opaque managed references resolve to attachments, never a path or network URL. A note must not read a file or fetch a URL. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/notes/NoteAttachmentImages.kt:16`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/notes/NoteAttachmentImages.kt#L16))
- Attachment decode is bounded to 384 pixels per edge and never runs animated or active content. Attachments are untrusted and must not execute. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/notes/NoteAttachmentImages.kt:76`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/notes/NoteAttachmentImages.kt#L76))

### Peer sync foreground only

- Entering the background stops peer sync, though a document picker may retain the vault. A lease must never keep a network transport open. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:1356`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L1356))
- Peer sync is foreground-only and network state is never stored durably. Network state must not enter durable storage. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:1790`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L1790))

### Plaintext cache ownership

- Decoded pixels are copied into the UI bitmap before the zeroized native frame is released. The native frame is cleared on release. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/Thumbnails.ios.kt:196`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/Thumbnails.ios.kt#L196))

### Plaintext lifecycle ui

- Only the current subtree is drawn and an old private screen is never retained for an exit animation. A retained screen would keep private content after a lock. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/VaultShell.kt:588`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/VaultShell.kt#L588))

### Playback container

- A short authenticated read counts as unavailable data, not a malformed container. A short read is not evidence of corruption. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/PlaybackContainer.kt:48`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/PlaybackContainer.kt#L48))

### Playback diagnostics

- Playback failures are classified from typed codes only. A decoder failure maps to unavailable or unsupported, never to invalid input or failed authentication, and no message text, renderer name, or path is shown. A decoder can fail from reclaimed or busy resources, and raw text could leak private names. ([`shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/PlaybackDiagnostics.android.kt:11`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/PlaybackDiagnostics.android.kt#L11), [`shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/PlaybackDiagnostics.android.kt:35`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/PlaybackDiagnostics.android.kt#L35), [`shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/PlaybackDiagnostics.android.kt:48`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/PlaybackDiagnostics.android.kt#L48), [`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/PlaybackDiagnostics.ios.kt:55`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/PlaybackDiagnostics.ios.kt#L55))
- A ready item is not proof the video track plays. Native playback may drop an unsupported track silently. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/Playback.ios.kt:231`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/vault/Playback.ios.kt#L231))

### Playback diagnostics allowlist

- Native diagnostic strings never reach the viewer. Only allowlisted categories and media facts show. Native strings are untrusted input and can carry private data. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/PlaybackProblem.kt:21`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/PlaybackProblem.kt#L21))
- A reader failure outranks a native player track rejection. An integrity or availability failure must not read as a codec warning. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/PlaybackProblem.kt:99`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/PlaybackProblem.kt#L99))

### Private menu height

- Menu content is bounded to the space Material3 leaves so only the inner list scrolls. DropdownMenu keeps anchoring, focus, keyboard, and insets. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/PrivateDialogs.kt:118`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/PrivateDialogs.kt#L118))

### Private modal capture

- A dialog window is excluded from capture on its own. The dialog is outside the decor view that the privacy cover excludes. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/PrivateDialogs.kt:87`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/PrivateDialogs.kt#L87))

### Private note clipboard

- Clipboard export of a private note is an explicit operation and never an editor side effect. Copy and cut would leak plaintext to the clipboard. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/PrivateNoteInputPolicy.kt:32`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/PrivateNoteInputPolicy.kt#L32))
- On Android the private-note clipboard wrapper keeps the platform clipboard subtype. Paste availability checks depend on the subtype. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/PrivateNoteInputPolicy.kt:64`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/PrivateNoteInputPolicy.kt#L64))
- Paste is explicit and text selection never writes private note content to the pasteboard. The pasteboard is shared with other apps. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/PrivateNoteInputPolicy.ios.kt:6`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/PrivateNoteInputPolicy.ios.kt#L6))

### Private note editor state

- The private-note editor state has no serializer or saver. It exists only in its unlocked route and must not enter saved state. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/PrivateNotesController.kt:46`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/PrivateNotesController.kt#L46))

### Private note generation guard

- Every private-note storage method validates the generation while it holds the repository mutex. A stale UI session must not write to a newer one. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/PrivateNotesController.kt:88`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/PrivateNotesController.kt#L88))

### Private route default

- Every route except the public shell and public settings is private by default. A route added later must be listed before it is treated as public. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurApp.kt:51`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurApp.kt#L51))

### Public notes write

- A public note is written only when it differs from the stored one apart from its time, and a new note that the user never wrote in is not written. The editor writes as the user types and again at close. Create note and straight back out must leave no note. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:2749`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L2749))
- The store owns attachment membership, so queued text saves cannot recreate deleted files. A late save must not resurrect a deleted attachment. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:2792`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L2792))
- The editor deletes a blank note only when it was created by Create note; a stored note that the user emptied stays. A blank stored note is a user choice. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:2903`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L2903))

### Public shell saved state

- No private destination or scroll state enters the host saved state. Saved state is persisted by the platform. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/IncomingSharePrompt.kt:60`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/IncomingSharePrompt.kt#L60))

### Public store no overwrite

- The public utility store reads the existing document before it writes and refuses to overwrite an unsupported or corrupt one. Unknown versions and corrupt data must not be destroyed. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/publicshell/PublicUtilityStore.kt:39`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/publicshell/PublicUtilityStore.kt#L39))

### Recovery phrase single flight

- A request that ends with a recovery phrase on screen is ignored while another such request runs. A second request abandons what the first staged while the first phrase can already be on screen, so that phrase opens nothing. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:666`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L666))

### Route visit notices

- Every route write drops the outcome and refusal of the last screen. An outcome must not outlive its screen. A leftover painted a new creation form in error red and an unlock screen read it as a failed attempt. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:3509`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L3509))
- A message is shown only if the current screen is the one the action started on. An export that fails after a lock would show its outcome on the unlock form as a refused credential. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:3533`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L3533))

### Security setting text

- A missing setting file is the default, and an unknown or empty file reads as the stricter choice. A torn write must never turn a protection off silently. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/SettingText.kt:3`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/SettingText.kt#L3))

### Selective archive import

- A failed refresh after a selective archive import must not hide items that the native worker committed. The catalog is the truth after the worker commits. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:2498`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L2498))

### Sensitive clipboard

- Sync invitations and pairing requests are copied with the platform sensitive-clip mark. The clipboard preview and history must not show the secret code. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/SensitiveCopy.kt:5`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/SensitiveCopy.kt#L5))

### Settings fail closed

- A security setting that cannot be read falls to the stricter choice, and an empty file does not read as the convenient policy. A power loss during a truncating write left empty files that read as convenient policy, vault-only lock, and default auto-lock without telling the user. ([`shared/app/src/commonTest/kotlin/dev/po4yka/chur/app/SettingTextTest.kt:8`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonTest/kotlin/dev/po4yka/chur/app/SettingTextTest.kt#L8))

### Snackbar privacy

- A notice is posted to the Library visit before anything suspends. A lock that follows must not carry the notice onto the screen after the lock. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt:3411`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ChurController.kt#L3411))

### Spirit filament renderer

- The mascot render loop caps at 30 fps with slack, and eye overrides apply after clip evaluation. Vsync timestamps jitter, so a strict 33.3 ms gate skips every other frame. A crossfade of transforms would corrupt the aperture weights. ([`shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/spirit/SpiritSurface.android.kt:304`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/spirit/SpiritSurface.android.kt#L304), [`shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/spirit/SpiritSurface.android.kt:351`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/spirit/SpiritSurface.android.kt#L351))

### Spirit tail bounds

- Non-finite tail inputs become 0, as in the C++ boundedInput. One bad sample must not poison the tail state. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/spirit/SpiritTail.kt:22`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/spirit/SpiritTail.kt#L22))

### System back

- systemBack has no default parameter. A host that forgot it would compile, pass tests, and send Back home, where the background lock closes the vault. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/VaultShell.kt:401`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/VaultShell.kt#L401))

### Trash search

- Trash contents are not searchable. Trash has no retained FTS rows. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/MediaBrowseControls.kt:134`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/MediaBrowseControls.kt#L134))

### Video compatibility copy

- A compatible video copy is an explicit operation and import or playback never starts a transcode. A transcode is costly and writes derived data. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/VideoCompatibility.kt:30`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/VideoCompatibility.kt#L30))

### Viewer animation lifetime

- The animated image view uses a software layer so decoding runs synchronously on the UI thread. A RenderThread decode could still read the native source after stop(). ([`shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/ViewerAnimation.android.kt:42`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/androidMain/kotlin/dev/po4yka/chur/app/vault/ViewerAnimation.android.kt#L42))

### Viewer still

- The still of an audio object never opens the original with an image decoder. An audio file is not an image, and a recording without artwork exhausts the optional derivatives. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/ViewerStill.kt:37`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/ViewerStill.kt#L37))
- Peer sync transfers originals only, so the host decodes a bounded still from the original when it has no derivatives. A synced device has no derivative. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/ViewerStill.kt:79`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/ViewerStill.kt#L79))

### Viewer still bounds

- A timeline JPEG is checked for expected size and format before the platform allocates a bitmap. An oversized or malformed JPEG must not cause a large allocation. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/VideoPlaybackTimeline.kt:176`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/VideoPlaybackTimeline.kt#L176))
- A zoom reads at most 32 MiB encoded and decodes at most 64 MiB of RGBA pixels. The decode must stay bounded in memory. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/ViewerStill.kt:154`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/ViewerStill.kt#L154))
- The largest original that the viewer reads whole is 32 MiB. A 2048 px square decodes to 16 MiB, so the bound admits every encoding of it and limits the read when the catalog size is wrong. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/ViewerStill.kt:157`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/ViewerStill.kt#L157))
- Unknown image dimensions are allowed only for explicit viewing, never for grid prefetch. Prefetch must not decode an unbounded image. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/ViewerStill.kt:87`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/ViewerStill.kt#L87))

### Viewer thumbnails

- Plain pixels load separately only while the viewer is open and never enter the gallery map. Concealed thumbnails must stay concealed. ([`shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/IosRoutes.kt:684`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/iosMain/kotlin/dev/po4yka/chur/app/IosRoutes.kt#L684))

### Import progress

- A batch import reports each item from zero, so the progress bar fills across the whole batch and never moves back. ([`ActiveOperation.kt`](https://github.com/po4yka/chur/blob/df6f277a/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/ActiveOperation.kt))
- The import progress card does not show "empty" while an import runs, because "empty" beside a running import reads as a failure. ([`VaultShell.kt`](https://github.com/po4yka/chur/blob/df6f277a/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/VaultShell.kt))

### Onboarding guide dock

- The guide dock is not shown while the keyboard is open, because the keyboard and the dock together leave no room for the focused field. ([`GuideHost.kt`](https://github.com/po4yka/chur/blob/9ad89eef/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/onboarding/GuideHost.kt))
- Only the guide text scrolls, so that the actions below it stay on screen. ([`GuideHost.kt`](https://github.com/po4yka/chur/blob/9ad89eef/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/onboarding/GuideHost.kt))

### Swallowed errors

- Playback continues when a playback checkpoint cannot be saved; a lost resume point does not stop playback. ([`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/VideoPlaybackTimeline.kt:110`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/vault/VideoPlaybackTimeline.kt#L110))

## Alternatives considered

### One ADR for each decision

Rejected. It would add 181 files for decisions that are mostly local to one module. A section for each topic keeps related decisions together, and a decision that becomes important can still move into its own ADR.

## Consequences

- A reader finds the reason for a non-obvious line here, through the source link, and not next to the line.
- An entry can become stale in the same way that a comment could. A change to the code that an entry describes must update the entry.
