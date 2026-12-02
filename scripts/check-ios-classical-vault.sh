#!/usr/bin/env bash
# Build the ordinary Release test bundle. By default also read the fixture through its UI.
set -euo pipefail
if [[ $# -gt 1 || ($# -eq 1 && $1 != --build-only) ]]; then
    echo "Usage: $0 [--build-only]" >&2
    exit 2
fi
repo=$(cd "$(dirname "$0")/.." && pwd)
cd "$repo"
fixture=test-vectors/compatibility/classical-vault/vault.zip
unzip -tq "$fixture" >/dev/null
build_dir=${CHUR_IOS_COMPAT_BUILD_DIR:-"$repo/apps/iosApp/.build/release-compatibility"}
args=(-project apps/iosApp/Chur.xcodeproj -scheme ChurCompatibility -configuration Release
      -derivedDataPath "$build_dir" -parallel-testing-enabled NO
      CODE_SIGNING_ALLOWED=YES CODE_SIGNING_REQUIRED=YES CODE_SIGN_IDENTITY=-)
xcodebuild "${args[@]}" -destination 'generic/platform=iOS Simulator' build-for-testing
app="$build_dir/Build/Products/Release-iphonesimulator/Chur.app"
extension="$app/PlugIns/ChurShare.appex"
for bundle in "$app" "$extension"; do codesign --verify --strict "$bundle"; done
test "$(plutil -extract CFBundleIdentifier raw "$app/Info.plist")" = dev.po4yka.chur
test "$(plutil -extract CFBundleIdentifier raw "$extension/Info.plist")" = dev.po4yka.chur.share
if [[ ${1:-} == --build-only ]]; then exit 0; fi

device=$(xcrun simctl create 'Chur Release compatibility' com.apple.CoreSimulator.SimDeviceType.iPhone-17)
trap 'xcrun simctl delete "$device"' EXIT
xcrun simctl bootstatus "$device" -b
xcrun simctl install "$device" "$app"
container=$(xcrun simctl get_app_container "$device" dev.po4yka.chur data)
mkdir "$container/Documents/chur"
unzip -q "$fixture" -d "$container/Documents/chur"
xcodebuild "${args[@]}" -destination "platform=iOS Simulator,id=$device" test-without-building
