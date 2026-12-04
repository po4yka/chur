#!/usr/bin/env bash

set -euo pipefail

repository_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repository_root/rust"

readonly ANDROID_API=29

export IPHONEOS_DEPLOYMENT_TARGET=18.0

readonly ANDROID_TARGETS=(aarch64-linux-android x86_64-linux-android)
readonly APPLE_TARGETS=(aarch64-apple-ios aarch64-apple-ios-sim)

readonly REQUIRED_SYMBOLS=(
  chur_abi_version_major
  chur_abi_version_minor
  chur_capabilities
  chur_object_format_min
  chur_object_format_max
  chur_key_slot_format_min
  chur_key_slot_format_max
  chur_build_flavor
  chur_status_is_known
)

log() { printf '== %s\n' "$*"; }
die() { printf 'error: %s\n' "$*" >&2; exit 1; }

find_ndk() {
  local sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  if [[ -n "${CHUR_NDK_VERSION:-}" ]]; then
    [[ -n "$sdk" && -d "$sdk/ndk/$CHUR_NDK_VERSION" ]] \
      || die "pinned NDK $CHUR_NDK_VERSION is missing under ANDROID_HOME/ndk"
    printf '%s' "$sdk/ndk/$CHUR_NDK_VERSION"; return
  fi
  if [[ -n "${ANDROID_NDK_HOME:-}" && -d "${ANDROID_NDK_HOME}" ]]; then
    printf '%s' "$ANDROID_NDK_HOME"; return
  fi
  if [[ -n "${ANDROID_NDK_ROOT:-}" && -d "${ANDROID_NDK_ROOT}" ]]; then
    printf '%s' "$ANDROID_NDK_ROOT"; return
  fi
  [[ -n "$sdk" && -d "$sdk/ndk" ]] || die "no NDK: set ANDROID_NDK_HOME"
  local newest
  newest="$(find "$sdk/ndk" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)"
  [[ -n "$newest" ]] || die "no NDK under $sdk/ndk"
  printf '%s' "$newest"
}

ndk_prebuilt() {
  local ndk="$1" host
  case "$(uname -s)" in
    Darwin) host=darwin-x86_64 ;;
    Linux) host=linux-x86_64 ;;
    *) die "unsupported host for the NDK: $(uname -s)" ;;
  esac
  local prebuilt="$ndk/toolchains/llvm/prebuilt/$host"
  [[ -d "$prebuilt" ]] || die "no NDK toolchain at $prebuilt"
  printf '%s' "$prebuilt"
}

linker_variable() {
  local target="$1"
  printf 'CARGO_TARGET_%s_LINKER' "$(printf '%s' "$target" | tr 'a-z-' 'A-Z_')"
}

NM_TOOL="${NM_TOOL:-}"

check_symbols() {
  local artifact="$1" reader missing=0
  [[ -f "$artifact" ]] || die "no artifact at $artifact"
  if [[ -n "$NM_TOOL" ]]; then reader=("$NM_TOOL" --defined-only)
  elif command -v llvm-nm >/dev/null 2>&1; then reader=(llvm-nm --defined-only)
  elif command -v nm >/dev/null 2>&1; then reader=(nm)
  else die "neither llvm-nm nor nm is available"; fi
  local symbols
  symbols="$({ "${reader[@]}" "$artifact" 2>/dev/null || true; } | awk '{ print $NF }' | sed 's/^_//' | sort -u)"
  local wanted
  for wanted in "${REQUIRED_SYMBOLS[@]}"; do
    if ! grep -qxF "$wanted" <<<"$symbols"; then
      printf '   missing %s\n' "$wanted" >&2
      missing=$((missing + 1))
    fi
  done
  [[ $missing -eq 0 ]] || die "$artifact exports $missing fewer symbols than the handshake needs"
  printf '   %s exports all %d handshake symbols\n' \
    "$(basename "$artifact")" "${#REQUIRED_SYMBOLS[@]}"
}

target_directory() {
  cargo metadata --locked --format-version 1 --no-deps \
    | python3 -c 'import json,sys; print(json.load(sys.stdin)["target_directory"])'
}

readonly ANDROID_RELEASE_RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,--build-id=sha1"

check_page_alignment() {
  local artifact="$1" readelf
  [[ -f "$artifact" ]] || die "no artifact at $artifact"
  readelf="$(dirname "$NM_TOOL")/llvm-readelf"
  [[ -x "$readelf" ]] || die "no llvm-readelf at $readelf"
  ARTIFACT="$artifact" READELF="$readelf" python3 <<'PAGE_ALIGNMENT'
import os
import subprocess
import sys

artifact = os.environ["ARTIFACT"]
listing = subprocess.run(
    [os.environ["READELF"], "-lW", artifact],
    capture_output=True,
    text=True,
).stdout
segments = 0
for line in listing.splitlines():
    fields = line.split()
    if fields and fields[0] == "LOAD":
        segments += 1
        if int(fields[-1], 16) < 0x4000:
            sys.exit(
                f"error: {artifact}: a PT_LOAD segment aligns to {fields[-1]}, "
                "below the 16 KiB page size"
            )
if segments == 0:
    sys.exit(f"error: {artifact}: no PT_LOAD segment found")
print(
    f"   {os.path.basename(artifact)} aligns {segments} PT_LOAD segments "
    "to at least 16 KiB"
)
PAGE_ALIGNMENT
}

build_target() {
  local target="$1"
  local installed directory
  installed="$(rustup target list --installed)"
  grep -qxF "$target" <<<"$installed" \
    || die "target $target is not installed: rustup target add $target"
  log "building $target"
  cargo build --locked -p chur-ffi --release --target "$target"
  directory="$(target_directory)"
  check_symbols "$directory/$target/release/libchur_ffi.a"
}

build_jni() {
  local target="$1" directory artifact count
  log "building the JNI adapter for $target"
  cargo build --locked -p chur-jni --release --target "$target"
  directory="$(target_directory)"
  artifact="$directory/$target/release/libchur_jni.so"
  [[ -f "$artifact" ]] || die "no JNI adapter at $artifact"
  count="$({ "$NM_TOOL" --defined-only "$artifact" 2>/dev/null || true; } \
    | awk '{ print $NF }' | grep -c '^Java_dev_po4yka_chur_ffi_ChurJni_' || true)"
  [[ "$count" -ge 40 ]] || die "$artifact exports $count JNI symbols, which is too few"
  printf '   %s exports %s JNI symbols\n' "$(basename "$artifact")" "$count"
  check_page_alignment "$artifact"
}

build_android() {
  local ndk prebuilt target variable
  ndk="$(find_ndk)"
  prebuilt="$(ndk_prebuilt "$ndk")"
  log "NDK $ndk"
  export AR="$prebuilt/bin/llvm-ar"
  export PATH="$prebuilt/bin:$PATH"
  export RANLIB="$prebuilt/bin/llvm-ranlib"
  NM_TOOL="$prebuilt/bin/llvm-nm"
  [[ -x "$NM_TOOL" ]] || die "no llvm-nm at $NM_TOOL"
  export CARGO_PROFILE_RELEASE_DEBUG=1
  export RUSTFLAGS="${RUSTFLAGS:-} $ANDROID_RELEASE_RUSTFLAGS"
  for target in "${ANDROID_TARGETS[@]}"; do
    local clang="$prebuilt/bin/${target}${ANDROID_API}-clang"
    [[ -x "$clang" ]] || die "no linker at $clang"
    variable="$(linker_variable "$target")"
    export "$variable=$clang"
    export CC="$clang" CXX="${clang}++"
    build_target "$target"
    build_jni "$target"
  done
}

build_apple() {
  [[ "$(uname -s)" == "Darwin" ]] || die "the Apple targets build on macOS only"
  NM_TOOL=""
  local target
  for target in "${APPLE_TARGETS[@]}"; do
    build_target "$target"
  done
}

case "${1:-all}" in
  android) build_android ;;
  apple) build_apple ;;
  all) build_android; build_apple ;;
  *) die "usage: $0 [android|apple|all]" ;;
esac

log "every requested target built and exports the handshake"
