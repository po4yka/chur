#!/usr/bin/env bash
set -euo pipefail

repository_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[[ -n "$sdk_root" ]] || { echo "ANDROID_HOME or ANDROID_SDK_ROOT is required" >&2; exit 1; }
readonly adb="$sdk_root/platform-tools/adb"
readonly emulator="$sdk_root/emulator/emulator"
readonly avdmanager="$sdk_root/cmdline-tools/latest/bin/avdmanager"
case "${1:-}" in
    "") sdk=35; image='system-images;android-35;google_apis;x86_64'; suite=notes-ui-ci ;;
    --android17) sdk=37; image='system-images;android-37.0;google_apis;x86_64'; suite=android17-ci ;;
    *) echo "Usage: $0 [--android17]" >&2; exit 2 ;;
esac
readonly application='dev.po4yka.chur'
readonly apk="$repository_root/apps/androidApp/build/outputs/apk/debug/androidApp-debug.apk"
readonly test_apk="$repository_root/apps/androidApp/build/outputs/apk/androidTest/debug/androidApp-debug-androidTest.apk"
readonly results="${CHUR_NOTES_UI_RESULTS:-$repository_root/build/$suite}"

for executable in "$adb" "$emulator" "$avdmanager"; do
    [[ -x "$executable" ]] || { echo "Missing SDK executable: $executable" >&2; exit 1; }
done
for executable in timeout setsid python3; do
    command -v "$executable" >/dev/null || { echo "Missing executable: $executable" >&2; exit 1; }
done
[[ -r /dev/kvm && -w /dev/kvm ]] || { echo "This UI gate requires accessible Linux KVM" >&2; exit 1; }
[[ -f "$apk" && -f "$test_apk" ]] || { echo "Build the application and instrumented test APKs first" >&2; exit 1; }
mkdir -p "$results"
[[ -z "$(find "$results" -mindepth 1 -maxdepth 1 -print -quit)" ]] || {
    echo "Use an empty CHUR_NOTES_UI_RESULTS directory; existing results are preserved" >&2; exit 1;
}

owned_directory="$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/chur-notes-ui.XXXXXX")"
export ANDROID_AVD_HOME="$owned_directory/avd"
mkdir -p "$ANDROID_AVD_HOME"
avd_name="Chur-API-$sdk"
emulator_pid=''
serial=''
files_collected=false
collect_artifacts() {
    [[ -n "$serial" ]] || return 0
    timeout 15 "$adb" -s "$serial" logcat -d -v threadtime > "$results/logcat.txt" 2>&1 || true
    if [[ "$files_collected" == false ]]; then
        if timeout 60 "$adb" -s "$serial" pull "/sdcard/Android/data/$application/files" "$results/screenshots" > "$results/pull.txt" 2>&1; then
            files_collected=true
        fi
    fi
}
cleanup() {
    local status=$?
    trap - EXIT INT TERM
    collect_artifacts || true
    if [[ -n "$emulator_pid" ]]; then
        kill -TERM -- "-$emulator_pid" 2>/dev/null || kill -TERM "$emulator_pid" 2>/dev/null || true
        for ((attempt = 0; attempt < 10; attempt++)); do
            if ! kill -0 "$emulator_pid" 2>/dev/null && ! kill -0 -- "-$emulator_pid" 2>/dev/null; then break; fi
            sleep 1
        done
        kill -KILL -- "-$emulator_pid" 2>/dev/null || kill -KILL "$emulator_pid" 2>/dev/null || true
        wait "$emulator_pid" 2>/dev/null || true
    fi
    rm -rf -- "$owned_directory"
    exit "$status"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

port="$(python3 - <<'PY'
import socket
for port in range(5560, 5682, 2):
    sockets = [socket.socket(), socket.socket()]
    try:
        for listener, number in zip(sockets, (port, port + 1)):
            listener.bind(("127.0.0.1", number))
        print(port)
        break
    except OSError:
        pass
    finally:
        for listener in sockets:
            listener.close()
else:
    raise SystemExit("No free emulator console/ADB port pair")
PY
)"
serial="emulator-$port"
timeout 30 "$adb" start-server
timeout 120 "$avdmanager" create avd --name "$avd_name" --package "$image" \
    --device pixel_7 --path "$owned_directory/device.avd" <<< 'no' > "$results/avd.txt" 2>&1
setsid "$emulator" -avd "$avd_name" -port "$port" -no-window -no-audio -no-boot-anim \
    -no-snapshot -wipe-data -gpu swiftshader -accel on -cores 2 -memory 2048 \
    -camera-back none -camera-front none > "$results/emulator.txt" 2>&1 &
emulator_pid=$!
boot_deadline=$((SECONDS + 300))
while [[ "$(timeout 5 "$adb" -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" != 1 ]]; do
    if ! kill -0 "$emulator_pid" 2>/dev/null && ! kill -0 -- "-$emulator_pid" 2>/dev/null; then
        echo "The owned emulator exited during boot" >&2
        exit 1
    fi
    ((SECONDS < boot_deadline)) || { echo "The owned emulator did not boot within five minutes" >&2; exit 1; }
    sleep 2
done

timeout 15 "$adb" -s "$serial" shell input keyevent KEYCODE_WAKEUP
timeout 15 "$adb" -s "$serial" shell wm dismiss-keyguard
for setting in window_animation_scale transition_animation_scale animator_duration_scale; do
    timeout 15 "$adb" -s "$serial" shell settings put global "$setting" 0
done
actual_sdk=$("$adb" -s "$serial" shell getprop ro.build.version.sdk | tr -d '\r')
[[ "$actual_sdk" == "$sdk" ]] || { echo "Expected API $sdk, got $actual_sdk" >&2; exit 1; }

if [[ "$sdk" == 37 ]]; then
    timeout 90 "$adb" -s "$serial" shell am wait-for-broadcast-idle > "$results/boot-idle.txt" 2>&1
    home_component="$(timeout 15 "$adb" -s "$serial" shell cmd package resolve-activity --brief --user 0 \
        -a android.intent.action.MAIN -c android.intent.category.HOME | tr -d '\r' | tail -n 1)"
    home_package="${home_component%%/*}"
    focus="$(timeout 15 "$adb" -s "$serial" shell dumpsys window displays | tr -d '\r' | sed -n '/mCurrentFocus=/p')"
    printf '%s\n' "$focus" > "$results/release-window.txt"
    if [[ "$home_component" == */* && "$home_package" =~ ^([A-Za-z0-9_]+[.])+[A-Za-z0-9_]+$ \
        && "$home_package" != "$application" && "$focus" == *"Application Not Responding: $home_package}"* ]]; then
        timeout 15 "$adb" -s "$serial" shell am force-stop --user 0 "$home_package"
        timeout 30 "$adb" -s "$serial" shell am start -W --user 0 \
            -a android.intent.action.MAIN -c android.intent.category.HOME > "$results/home-restart.txt" 2>&1
    fi
    release="$repository_root/apps/androidApp/build/release-vault-test/outputs/apk"
    timeout 90 "$adb" -s "$serial" install -t "$release/release/androidApp-release.apk"
    timeout 90 "$adb" -s "$serial" install -t "$release/androidTest/release/androidApp-release-androidTest.apk"
    timeout 240 "$adb" -s "$serial" shell am instrument -w -r \
        "$application.test/dev.po4yka.chur.android.ClassicalVaultReleaseTest" | tr -d '\r' | tee "$results/release.txt"
    grep -Fxq 'INSTRUMENTATION_STATUS: test=releaseReadsClassicalVaultAndOriginal' "$results/release.txt"
    grep -Fxq 'INSTRUMENTATION_STATUS_CODE: 0' "$results/release.txt"
    grep -Fxq 'INSTRUMENTATION_CODE: -1' "$results/release.txt"
    "$adb" -s "$serial" uninstall "$application.test"
    "$adb" -s "$serial" uninstall "$application"
fi
timeout 90 "$adb" -s "$serial" install -r -t "$apk"
timeout 90 "$adb" -s "$serial" install -r -t "$test_apk"
timeout 15 "$adb" -s "$serial" logcat -c
if [[ "$sdk" == 37 ]]; then
    class=dev.po4yka.chur.android.BackNavigationTest
    timeout 300 "$adb" -s "$serial" shell am instrument -w -r \
        -e class "$class#leavingDuringLocalNetworkPermissionLocksTheVault,$class#systemFilePickerImportsTheSelectedOriginal" \
        "$application.test/androidx.test.runner.AndroidJUnitRunner" | tr -d '\r' | tee "$results/instrumentation.txt"
    grep -Fxq 'OK (2 tests)' "$results/instrumentation.txt"
    grep -Fxq 'INSTRUMENTATION_CODE: -1' "$results/instrumentation.txt"
    if grep -Eq 'INSTRUMENTATION_(FAILED|ABORTED)|INSTRUMENTATION_STATUS_CODE: -[0-9]+|FAILURES!!!|shortMsg=' "$results/instrumentation.txt"; then
        echo "Android 17 instrumentation failed or skipped a test" >&2
        exit 1
    fi
    exit 0
fi
classes='dev.po4yka.chur.android.PrivateNotesPresentationTest,dev.po4yka.chur.android.PrivateNotesAndroidTest,dev.po4yka.chur.android.DiscreetExitPresentationTest'
for name in QuickSettingsLockRequestTest IncomingShareAndroidTest IncomingShareUiTest OriginalDeletionTest; do
    classes+=",dev.po4yka.chur.android.$name"
done
timeout 600 "$adb" -s "$serial" shell am instrument -w -r -e class "$classes" \
    "$application.test/androidx.test.runner.AndroidJUnitRunner" 2>&1 | tr -d '\r' | tee "$results/instrumentation.txt"
grep -Eq '^OK \(52 tests\)$' "$results/instrumentation.txt"
grep -Eq '^INSTRUMENTATION_CODE: -1$' "$results/instrumentation.txt"
if grep -Eq 'INSTRUMENTATION_(FAILED|ABORTED)|INSTRUMENTATION_STATUS_CODE: -[0-9]+|FAILURES!!!|shortMsg=' "$results/instrumentation.txt"; then
    echo "Instrumentation failed, skipped a selected test, or aborted" >&2
    exit 1
fi
timeout 600 "$adb" -s "$serial" shell am instrument -w -r \
    -e class dev.po4yka.chur.android.ChurLockTileTest \
    "$application.test/androidx.test.runner.AndroidJUnitRunner" 2>&1 | tr -d '\r' | tee "$results/instrumentation-lock-tile.txt"
grep -Eq '^OK \(2 tests\)$' "$results/instrumentation-lock-tile.txt"
grep -Eq '^INSTRUMENTATION_CODE: -1$' "$results/instrumentation-lock-tile.txt"
if grep -Eq 'INSTRUMENTATION_(FAILED|ABORTED)|INSTRUMENTATION_STATUS_CODE: -[0-9]+|FAILURES!!!|shortMsg=' "$results/instrumentation-lock-tile.txt"; then
    echo "Lock tile instrumentation failed, skipped a selected test, or aborted" >&2
    exit 1
fi
timeout 600 "$adb" -s "$serial" shell am instrument -w -r \
    -e class dev.po4yka.chur.android.HevcMain10AndroidTest \
    "$application.test/androidx.test.runner.AndroidJUnitRunner" 2>&1 | tr -d '\r' | tee "$results/instrumentation-hevc-main10.txt"
grep -Eq '^OK \(3 tests\)$' "$results/instrumentation-hevc-main10.txt"
grep -Eq '^INSTRUMENTATION_CODE: -1$' "$results/instrumentation-hevc-main10.txt"
if grep -Eq 'INSTRUMENTATION_(FAILED|ABORTED)|INSTRUMENTATION_STATUS_CODE: -[0-9]+|FAILURES!!!|shortMsg=' "$results/instrumentation-hevc-main10.txt"; then
    echo "HEVC Main10 instrumentation failed, skipped a selected test, or aborted" >&2
    exit 1
fi
timeout 600 "$adb" -s "$serial" shell am instrument -w -r \
    -e class dev.po4yka.chur.android.VideoAcceptanceAndroidTest \
    "$application.test/androidx.test.runner.AndroidJUnitRunner" 2>&1 | tr -d '\r' | tee "$results/instrumentation-video-acceptance.txt"
grep -Eq '^OK \(2 tests\)$' "$results/instrumentation-video-acceptance.txt"
grep -Eq '^INSTRUMENTATION_CODE: -1$' "$results/instrumentation-video-acceptance.txt"
if grep -Eq 'INSTRUMENTATION_(FAILED|ABORTED)|INSTRUMENTATION_STATUS_CODE: -[0-9]+|FAILURES!!!|shortMsg=' "$results/instrumentation-video-acceptance.txt"; then
    echo "Extended video instrumentation failed, skipped a selected test, or aborted" >&2
    exit 1
fi
timeout 600 "$adb" -s "$serial" shell am instrument -w -r \
    -e class dev.po4yka.chur.android.VideoPerformanceAndroidTest \
    "$application.test/androidx.test.runner.AndroidJUnitRunner" 2>&1 | tr -d '\r' | tee "$results/instrumentation-video-performance.txt"
grep -Eq '^OK \(1 test\)$' "$results/instrumentation-video-performance.txt"
grep -Eq '^INSTRUMENTATION_CODE: -1$' "$results/instrumentation-video-performance.txt"
if grep -Eq 'INSTRUMENTATION_(FAILED|ABORTED)|INSTRUMENTATION_STATUS_CODE: -[0-9]+|FAILURES!!!|shortMsg=' "$results/instrumentation-video-performance.txt"; then
    echo "Video performance instrumentation failed, skipped its test, or aborted" >&2
    exit 1
fi
collect_artifacts
[[ "$files_collected" == true ]] || { echo "Could not retrieve the UI screenshots" >&2; exit 1; }
[[ -n "$(find "$results/screenshots" -name private-note-managed-image-public-fixture.png -print -quit)" ]] || {
    echo "The actual native attachment image screenshot is missing" >&2; exit 1;
}
echo "All 54 notes/lock/share, 3 HEVC Main10, 2 extended video and 1 performance tests passed; screenshots and device logs: $results"
