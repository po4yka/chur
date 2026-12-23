#!/usr/bin/env bash
set -euo pipefail

if [[ $# != 2 ]]; then
    echo "usage: $0 prepare|test|android|ios NEW_DIRECTORY" >&2
    exit 2
fi
case "$1" in prepare|test|android|ios) ;; *) echo "unknown internal build: $1" >&2; exit 2 ;; esac
root=$(cd "$(dirname "$0")/.." && pwd)
mkdir -- "$2"
cd "$2"
destination=$(pwd -P)

git -C "$root" ls-files --cached -z | tar -C "$root" -cf - --null -T - | tar -xf -
overlay=experiments/internal-pq
GIT_CEILING_DIRECTORIES=$(dirname "$destination")
export GIT_CEILING_DIRECTORIES
for part in rust shared apps test-vectors isolation; do
    git apply --whitespace=error "$overlay/$part.patch"
done
while IFS= read -r -d '' file; do
    path=${file#"$overlay/files/"}
    if [[ -e "$path" || -L "$path" ]]; then
        echo "internal profile file conflicts with base: $path" >&2
        exit 1
    fi
    mkdir -p "$(dirname "$path")"
    cp -p "$file" "$path"
done < <(find "$overlay/files" -type f -print0)
pin_workspace() {
    cd "$1"
    cargo update --quiet --workspace
    while read -r package version; do
        if ! grep -A1 -Fx "name = \"$package\"" Cargo.lock | grep -Fqx "version = \"$version\""; then
            cargo update --quiet --package "$package" --precise "$version"
        fi
    done < "$destination/$overlay/cargo-pins.txt"
}
(pin_workspace rust) & library=$!
(pin_workspace rust/fuzz) & fuzz=$!
status=0
wait "$library" || status=$?
wait "$fuzz" || status=$?
[[ $status == 0 ]] || exit "$status"

case "$1" in
    prepare) printf 'Internal PQ sources: %s\n' "$destination" ;;
    test)
        cd rust
        export CARGO_TARGET_DIR="$destination/rust/target"
        cargo test --locked --workspace
        ../scripts/check-c-abi.sh
        cargo run --locked -p chur-cli -- vectors verify --dir ../test-vectors/v1
        ;;
    android) ./gradlew --no-daemon :apps:androidApp:assembleDebug ;;
    ios)
        xcodebuild -project apps/iosApp/Chur.xcodeproj -scheme Chur -configuration Debug \
            -destination 'generic/platform=iOS Simulator' -derivedDataPath "$destination/build/xcode" \
            CODE_SIGNING_ALLOWED=YES CODE_SIGNING_REQUIRED=YES CODE_SIGN_IDENTITY=- build-for-testing
        ;;
esac
