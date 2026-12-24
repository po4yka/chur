# Interactive Chur companion

> **Status:** Accepted implementation contract, [ADR-0071](adr/0071-pet-shell-and-guided-onboarding.md). Physical-device acceptance remains open. See [validation](assurance/PET_ONBOARDING_VALIDATION_2026-10-22.md).

## Integration and controls

Chur is the fourth public application. Notes, Calculator, and Camera do not
create a spirit overlay. Choose Chur during first-launch onboarding or in
public-application preferences inside authenticated Settings.

The pet supports greeting, bounded dragging, a repeatable firefly treat, a
movable toy, sleep, and wake. It has no progression, needs, rewards, sound, or
background simulation. Sleep continues between visits. Other activities and
drag positions last for the current scene.
The 164dp artwork is centered on a 144dp touch target. The visible body fits inside the target. An undersized scene keeps
controls usable and does not create a renderer.

Tap the moon to change sleep. Hold it or use the Sleep timer accessibility
action to set a nap of 1 to 1440 minutes. Chur wakes when the timer ends.
Chur glides to its resting corner before it closes its eyes. Leaving the scene keeps the wake time. On return, Chur sleeps in its corner
until that time or wakes there if the nap has ended. A manual wake cancels
the timer. The configured
eight-digit transition code in the Minutes field opens normal authentication
on Start. The field clears on background and dismissal. About's Version
fallback remains available. Public pet help does not explain private access.

In an idle, focused scene a firefly flies in from the edge and pauses near Chur.
Touch or drag it, or select Play to accept. An ignored firefly leaves on its
own. The invitation pauses during sleep, dialogs, and lessons. With reduced
motion the firefly appears at its destination.

Tap an open spot to call Chur, or use the Call Chur accessibility action.
Chur turns towards a nearby tap. For a distant tap it pauses, follows a short
arc and stops beside the finger. A still finger offers a hand. A swipe or a
second finger cancels the call. Chur follows a moving light with momentum.
Its body banks into motion, its tail follows, and both settle as it slows. It slows before it reverses direction. A sleepy Chur starts slowly. A playful
one can glide past the target before it settles.

Between invitations Chur sometimes looks around and drifts about one body
length. Moving Chur by hand gives it extra time to rest there. With reduced
motion it answers the call and tracks the toy with a static pose in place.

A recently woken pet reaches slowly for a treat. After play it jumps to catch
the treat. Hold a finger beside Chur or select Offer hand and the pet comes
over and leans against the hand. Reduced motion shows the contact pose directly.

The shared guide uses the existing character and fixed target identifiers.
It reserves layout space for its text instead of covering controls. The pet
scene supplies its own character during its tutorial. Other guide screens
create one compact renderer. Reduced Motion uses a static pose and direct
movement; the native clock stops after a successful static frame. Both native
adapters limit active rendering to 30fps and stop while inactive or hidden.

First-launch onboarding offers all four shells, explains public storage,
then accompanies creation or restore, recovery, library actions, and settings.
Existing installations keep their preferences and use manual tutorials.
Private tutorial status stays outside backup. No private route is restored.
Lock and session replacement revoke private guidance immediately.

## Ownership and privacy

Common Compose owns the pet interaction reducer and guide placement. Native adapters own renderer clocks, GLB decoding and GPU resources. Their only inputs are bundled artwork, clip names/serials, reduced-motion preference and normalized movement. No note, vault, controller, key, file path, telemetry or network request crosses this boundary. Existing Android/iOS native privacy covers are unchanged and remain above Compose.

No vault format, permission, account, cryptographic primitive, or FFI vault ABI changes. Only the public shell enum and local tutorial status gain new values. Private-state/logging invariants remain unchanged. The threat-model consideration is additional native parser code in the app process; it parses only one trusted, bundled asset, never imported/user-supplied glTF.

## Native implementations

Android uses Filament 1.81.0 with a TextureView/transparent swapchain. iOS remains on Filament 1.77.3. The checked-in Xcode project and its `project.yml` compile Swift→Objective-C++→Filament Metal; its prebuild script prepares the checksum-pinned official SDK and stages the selected platform's static archives. A missing model or renderer initialization failure uses the transparent PNG fallback. Fallback does not provide 3D animation.

The adapters share authored coordinates (+Yup,+Zfront), origin camera, square orthographic safe bounds±1.125, warm 100 klux sunlight, a neutral 45 klux diffuse fill and display tone mapping without bloom. Narrow surfaces expand the frame rather than crop. They restore base transforms before sampling, snapshot the displayed authored pose for interruptions, apply a sole eye controller, then bounded tail offsets. The first two tail joints remain stiff. Native pixel parity is still a device gate, not established by matching constants.

Android uses OpenGL by default. On ANGLE over SwiftShader's Vulkan driver, the app uses Vulkan directly when Android reports version 1.1 or later. The GLES linker in SwiftShader 4.0.0.1 rejects the bundled `base_lit_opaque` program at its limit of 256 vertex uniform vectors. The app detects SwiftShader 4 drivers with that limit and uses Vulkan 1.1 or the PNG before it submits a draw.

## Dependency review

- **Capability/alternatives:** glTF skin/morph animation and transparent native rendering. Compose has no existing 3D renderer. RealityKit/USDZ needs a separate iOS asset/parity path; WebView/game engines introduce a larger integration surface.
- **Owner/license:** Google Filament, Apache 2.0; official releases pinned to 1.81.0 on Android and 1.77.3 on iOS. License text is bundled on both platforms. No claim of independent security audit of either release.
- **Native surface:** Filament, backend, gltfio and its SDK static dependencies (including mesh/texture codecs). No runtime shader compiler, downloaded model or user-provided parser input. Android uses engine+gltfio AARs, without filament-utils.
- **Build network/reproducibility:** Android uses Maven artifacts and generated Gradle locks. iOS preparation downloads only the official release URL and checks SHA-256 `40bc8e5a51040cc4b0bf8aaff7bf339ce16e13485644f60dbe1cb023b284fde7`; an existing matching archive can be supplied through `FILAMENT_ARCHIVE`. SDK/cache files are ignored and not committed.
- **Targets/size:** Android arm64/x86_64 and iOS arm64/device+Simulator through the app's existing platform baselines. The two Android 1.80.1 AARs, measured before the update to 1.81.0, total about 10.2 MiB across all included ABIs; the official iOS SDK is much larger than the linked app delta. The dated validation report records debug package size and a bounded simulator memory check for the integration it tested. Release-size delta, thermal behavior, and sustained physical-device frame times remain open.
- **Updates/removal:** keep SDK/runtime/tool versions in sync within each platform; recheck asset contract, locks, native builds, notices/advisories and device behavior. Removing the feature removes both native adapters/dependencies, prebuild staging, bundled art, pet screen, and guide presentation.

The GLB/PNG are intentional product artwork, not compiled application binaries or test recordings. GLB SHA-256: `feb2a8450932520e63673a4b07cc4d5c37f1170cb7bafe9a880683a6582fa429`. The adjacent manifest records clip/rig/eye/tail constraints. Nine authored clips are present; the pet also uses notice/sleep/wake. Heavy cinematic scenes are excluded.

## Verification and remaining gates

The current local check covers Kotlin interaction assertions, Kotlin/C++ numerical
parity, KMP and host tests, Android build/lint, native instrumentation, Swift
tests, and the full iOS Simulator app build. See the dated validation report for
commands, outcomes, and the exact remaining acceptance boundaries.

Android keeps the PNG until the TextureView publishes its first frame. iOS uses
[overlay placement](https://kotlinlang.org/docs/multiplatform/whats-new-compose-110.html#overlay-placement-for-interop-views)
for the transparent native surface. UIKit vault containers reserve the guide's
measured dock height; their controls publish target availability separately from
Compose scenes. Target registrations have independent owners so an outgoing
scene cannot remove the active scene's target.

The old Notes overlay is removed. Public-shell presentation tests cover its
continued absence, the pet controls, real gestures, visible pixels, and the
renderer lifecycle. Matching animation math does not establish native pixel
parity or physical-device acceptance.

Commands:

- `python3 tests/spirit/check-native-parity.py` (needs `kotlinc` on `PATH` or `KOTLIN_COMPILER_LIB`, a C++ compiler, and the Filament headers from `apps/iosApp/SpiritRenderer/prepare-filament.sh`). The `kotlin-native` CI job runs it after the iOS build.
- `./gradlew -I tests/spirit/verify-dependencies.gradle :shared:app:verifySpiritDependencies :apps:androidApp:verifySpiritDependencies`
- Standard project builds/tests from `DEVELOPMENT.md`; Apple setup in `apps/iosApp/SpiritRenderer/README.md`.

Official sources: [Android source](https://github.com/google/filament/tree/v1.81.0),
[Android engine](https://repo.maven.apache.org/maven2/com/google/android/filament/filament-android/1.81.0/),
[Android gltfio](https://repo.maven.apache.org/maven2/com/google/android/filament/gltfio-android/1.81.0/),
and [iOS source](https://github.com/google/filament/tree/v1.77.3).

### Distribution notices

Both applications bundle the Filament Apache-2.0 license and a conservative
runtime dependency notice inventory taken verbatim from each platform's pinned
upstream source (including codecs and material helpers). Each inventory entry
records its upstream path and source-content SHA-256. Review the inventory
when changing the SDK version or linked native archives.
