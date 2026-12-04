# ADR-0080: Android app decisions moved from code comments

- **Status:** Accepted
- **Date:** 2026-12-04
- **Decision owners:** @po4yka
- **Related:** [`0074-code-carries-no-comments.md`](0074-code-carries-no-comments.md)

## Context

[ADR-0074](0074-code-carries-no-comments.md) removed every source comment. A review classified each comment group, and 41 groups in this area recorded a decision that no ADR or specification under `docs/` stated. This record keeps those decisions. Each entry links to the line that held the comment at commit `728b73d6`. Decisions that an existing document already stated are not repeated here.

## Decision

The decisions below are accepted as they stood in the code. A later change to one of them updates its entry here, or moves it into the specification that owns the subject.

### Agp9 generated jnilibs

- Built libraries are staged by a custom task that is wired through the AGP Variant API, not through the source-set API. AGP 9 refuses a Provider in the source-set API because it cannot tell a generated directory from a static one and would lose the task dependency. The Variant API keeps the dependency, so a changed Rust export cannot package a stale library. ([`apps/androidApp/build.gradle.kts:171`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/build.gradle.kts#L171))
- The ABI directory name of each library is kept in one map keyed by library path, not in a file collection beside a parallel list. A ConfigurableFileCollection has unspecified order. A parallel list could package a library under the wrong ABI, and the fault shows only at System.loadLibrary on a device. ([`apps/androidApp/build.gradle.kts:181`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/build.gradle.kts#L181))

### Android api29 no memfd

- On API 29 there is no memfd, so PDF pages render in the platform child through a proxy descriptor. memfd is not available on API 29. ([`apps/androidApp/src/androidTest/kotlin/dev/po4yka/chur/android/MediaDerivativeHostileChildTest.kt:37`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/androidTest/kotlin/dev/po4yka/chur/android/MediaDerivativeHostileChildTest.kt#L37))

### Android build tooling

- Do not apply the kotlin-android plugin in the Android app module. AGP 9 carries Kotlin support itself, and applying the plugin again is a build error. ([`apps/androidApp/build.gradle.kts:13`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/build.gradle.kts#L13))

### Android fd ownership under cancellation

- A result that completed after the caller was cancelled must be closed by the code that made it. withContext can discard a ready result when its caller was cancelled, and that would leak the descriptor. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/AndroidArchiveInput.kt:41`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/AndroidArchiveInput.kt#L41))
- The archive input reads through the app-owned nonblocking endpoint with fromFd and avoids fcntl calls that need API 30. fromFd keeps the nonblocking status of the endpoint that the input returned before its worker started. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/AndroidArchiveInput.kt:66`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/AndroidArchiveInput.kt#L66))

### Android file picker mime

- The file picker accepts any MIME type, because a file provider can report a portable image codec as generic data. The media codec decides from the bytes. Provider MIME types are not reliable. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ChurRoutes.kt:1014`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ChurRoutes.kt#L1014))

### Android privacy cover ordering

- The controller starts the idle timer once per process on the controller scope and not on the activity lifecycleScope. A second start would leave a second idle timer over the one session, and lifecycleScope is cancelled at onDestroy, so a start cancelled part-way arms no timer. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/MainActivity.kt:112`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/MainActivity.kt#L112))
- The activity observes the lock state only while resumed. After onPause enables the cover, a background lock can emit Locked before onStop. A STARTED collector would clear FLAG_SECURE while the window is still visible to recents. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/MainActivity.kt:140`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/MainActivity.kt#L140))

### Android task hijacking

- The manifest keeps an empty task affinity for the application. The default affinity is the package name. Another app can declare it and place its own activity in the Chur task (task hijacking on API 29 and 30). ([`apps/androidApp/src/androidTest/kotlin/dev/po4yka/chur/android/AndroidSecurityTest.kt:249`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/androidTest/kotlin/dev/po4yka/chur/android/AndroidSecurityTest.kt#L249))

### Device control bridge transport

- Shutdown wakes the blocked accept by connecting to the socket. Closing a LocalServerSocket does not wake a blocked accept(). ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/DeviceControlBridge.kt:148`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/DeviceControlBridge.kt#L148))
- The device control bridge listens on an abstract-namespace UNIX socket and serves only the ADB peer UID, not TCP. Any local app can connect to a loopback port. The kernel reports the peer UID, so an app that learns the session link still cannot connect. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/DeviceControlBridge.kt:40`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/DeviceControlBridge.kt#L40))
- Every read and write of a peer has an absolute deadline that slow trickles cannot renew. A slow peer must not hold the session. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/DeviceControlBridge.kt:593`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/DeviceControlBridge.kt#L593))
- A connection is hung up so that the peer sees the end at once. A plain close does not wake a thread in this process that is blocked in a read of the same socket. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/DeviceControlBridge.kt:661`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/DeviceControlBridge.kt#L661))
- The peers that are served are the shell UID, and root under adb root. Root already has full access to the device, so accepting it adds no reach. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/DeviceControlBridge.kt:671`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/DeviceControlBridge.kt#L671))
- The socket name is random. Another app must not bind the name first and take the forward. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/DeviceControlBridge.kt:83`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/DeviceControlBridge.kt#L83))

### Export abandoned cleanup

- At host start, every pending MediaStore export row that is still ours is a partial export and is deleted. ChurHost is built once per process, so no export of this process is in flight yet. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ExportDestinations.kt:56`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ExportDestinations.kt#L56))

### Export descriptor lease

- Lock invalidates the export directory lease and cancels transfers before a descriptor is closed. A descriptor must not close while Rust can still acquire its duplicate. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/DocumentExportDirectory.kt:26`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/DocumentExportDirectory.kt#L26))
- Cancel of an export invalidates its directory lease at once. The operation finally block closes and removes its output after native work ends. Native code may be acquiring a duplicate of an active descriptor. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ExportDestinations.kt:100`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ExportDestinations.kt#L100))

### Export document creation

- The export never opens or deletes a returned document that already existed. A provider must create a new document. An existing one belongs to the user. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/DocumentExportDirectory.kt:95`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/DocumentExportDirectory.kt#L95))
- A picked document is removed with DocumentsContract and not with ContentResolver.delete. A DocumentsProvider rejects ContentResolver.delete. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ExportDestinations.kt:282`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ExportDestinations.kt#L282))

### Foreign provider open custody

- Close of a foreign descriptor may block, so only the keyless worker waits for it, and the slot is released afterwards. A stalled provider must not hold a caller, a credential, or the UI lock callback. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/AndroidArchiveInput.kt:172`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/AndroidArchiveInput.kt#L172))
- A foreign provider open runs on its own worker that captures only the resolver, URI, mode, and a handoff cell. It does not hold the caller credential or the cancellation callback. A foreign open must not retain a caller credential or block the UI lock callback. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/AndroidProviderOpen.kt:14`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/AndroidProviderOpen.kt#L14))
- If the provider open returns after cancellation, the worker that made the call closes the foreign descriptor. The cancelled caller cannot own the descriptor any more, and the descriptor must not leak. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/AndroidProviderOpen.kt:39`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/AndroidProviderOpen.kt#L39))
- Discard of a destination is best effort and has no queue. A stalled provider must not keep a failed caller or its credential alive. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/AndroidProviderOpen.kt:44`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/AndroidProviderOpen.kt#L44))
- After the opener is entered it owns the cleanup of a late descriptor. Before that, only the export path discards the selected URI or the new MediaStore row. Both paths must not clean the same destination, and no late descriptor may leak. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ExportDestinations.kt:389`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ExportDestinations.kt#L389))

### Incoming share descriptor handoff

- Opening an incoming share runs on the controller import worker with no dispatcher handoff. A handoff could lose a newly opened descriptor to coroutine cancellation. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/AndroidIncomingShareSource.kt:30`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/AndroidIncomingShareSource.kt#L30))

### Incoming share input validation

- A share URI with a userId@authority part is rejected. The authority names the provider of another user, but the resolver call would check only the part after the at sign. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/IncomingShareIntent.kt:34`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/IncomingShareIntent.kt#L34))

### Launcher presentation switch

- The replacement launcher component is enabled before the old one is disabled. An interrupted switch must always leave a launcher entry. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/PublicLauncherPresentation.kt:15`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/PublicLauncherPresentation.kt#L15))

### Launcher token

- Launcher shortcuts carry a per-install token as the only extra, and an action without the token is an ordinary launch. MainActivity is exported, so any app can send it an action. Only the launcher that holds the shortcut has the token. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/LauncherShortcuts.kt:18`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/LauncherShortcuts.kt#L18))
- The launcher token is random, names no vault, session, or identity, and is stored in noBackupFilesDir, so a restored install makes a new one and republishes its shortcuts. The token must not link to private state and must not travel in a backup. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/LauncherShortcuts.kt:38`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/LauncherShortcuts.kt#L38))
- The activity reads only an allowlisted external action, and the launcher token is the only extra it reads. No extra, URI, or saved intent may supply a private query, an identity, or a replay token. An app other than the launcher cannot force a lock or a private route. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/MainActivity.kt:176`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/MainActivity.kt#L176))

### Original deletion

- A MediaStore row is matched only from a MediaStore item URI or the local photo picker URI in this user profile. Names and sizes never link different providers. An unrelated local file can have the same metadata as an imported source. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/OriginalDeletion.kt:129`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/OriginalDeletion.kt#L129))
- A picker URI for a different user profile is rejected by comparing the profile with Process.myUid() / 100000. Android assigns each user a range of 100,000 UIDs, and numeric media IDs of another profile are not ours. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/OriginalDeletion.kt:146`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/OriginalDeletion.kt#L146))

### Picker grant lifetime

- Archive transfer launchers are keyed by the session, so a new session gets new launcher keys. A stale result must not consume the credential of a new session. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ChurRoutes.kt:904`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ChurRoutes.kt#L904))

### Public camera storage

- Public camera capture uses its own FileProvider identity. Public capture grants must stay apart from private exports. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/PublicCameraProvider.kt:5`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/PublicCameraProvider.kt#L5))
- Public camera storage checks that the owned path is its own canonical file before any mkdir, list, or delete. A link in an existing parent must not redirect the operation. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/PublicCameraStorage.kt:236`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/PublicCameraStorage.kt#L236))

### Quick settings tile cold process

- The lock tile must never initialize storage or a runtime in a cold process. A tile tap is a one-way lock action. It must not create state or disclose that a vault exists. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ChurHost.kt:190`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ChurHost.kt#L190))
- The lock tile always reports STATE_INACTIVE. INACTIVE means an available action and does not disclose the session state. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ChurLockTileService.kt:26`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ChurLockTileService.kt#L26))

### Security setting files

- One lock serializes every read, write, and migration of a security setting. A toggle between the read and the write of a migration would lose the user choice, and two writers would share one AtomicFile temporary file. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ChurHost.kt:242`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ChurHost.kt#L242))
- Security settings are written with AtomicFile (new file, fsync, rename). A file that is too long or empty reads as the stricter choice. File.writeText truncated before it wrote, and a power loss could leave an empty file that read as the weaker choice. ([`apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ChurHost.kt:300`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/main/kotlin/dev/po4yka/chur/android/ChurHost.kt#L300))

### Kept rules and test harness

- R8 keeps `ChurJni` and every member, because the Rust JNI exports encode this class name and each native method name. ([`apps/androidApp/proguard-rules.pro:1`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/proguard-rules.pro#L1))
- The emulator check also probes the process group, because the background launcher may still be starting `setsid` and the group does not exist until the child enters its new session. ([`scripts/test-android-notes-ui.sh:98`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/scripts/test-android-notes-ui.sh#L98))
- The notes UI run requires `OK (23 tests)` in the instrumentation output, because `adb shell am instrument` can exit zero when JUnit fails, runs nothing, or skips cases on assumptions. ([`scripts/test-android-notes-ui.sh:149`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/scripts/test-android-notes-ui.sh#L149))
- An androidTest that cancels an owned child accepts the `CancellationException` that follows the child's exit. ([`apps/androidApp/src/androidTest/kotlin/dev/po4yka/chur/android/ContentOcrAndroidTest.kt:98`](https://github.com/po4yka/chur/blob/728b73d68026b8952443d9a224883c7959de6549/apps/androidApp/src/androidTest/kotlin/dev/po4yka/chur/android/ContentOcrAndroidTest.kt#L98))

## Alternatives considered

### One ADR for each decision

Rejected. It would add 41 files for decisions that are mostly local to one module. A section for each topic keeps related decisions together, and a decision that becomes important can still move into its own ADR.

## Consequences

- A reader finds the reason for a non-obvious line here, through the source link, and not next to the line.
- An entry can become stale in the same way that a comment could. A change to the code that an entry describes must update the entry.
