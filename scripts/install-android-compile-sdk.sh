#!/usr/bin/env bash
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
catalog="$root/gradle/libs.versions.toml"
major=$(sed -n 's/^androidCompileSdk = "\([0-9][0-9]*\)"$/\1/p' "$catalog")
minor=$(sed -n 's/^androidCompileSdkMinor = "\([0-9][0-9]*\)"$/\1/p' "$catalog")
test -n "$major"
test -n "$minor"
"${ANDROID_HOME:?}/cmdline-tools/latest/bin/sdkmanager" --install "platforms;android-$major.$minor"
