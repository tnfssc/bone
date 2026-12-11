#!/usr/bin/env bash
# Build a Chromium target with one of the arg profiles in config/args/.
# Usage: scripts/build.sh [--gen] <profile> [target...]
#   e.g. scripts/build.sh dev-arm64 chrome_public_apk
#        scripts/build.sh --gen ci-arm64
set -euo pipefail
source "$(dirname "$0")/env.sh"

gen_only=0
if [ "${1:-}" = "--gen" ]; then
  gen_only=1
  shift
fi

profile="${1:?profile name, one of: $(ls "$BONE_ROOT/config/args" | sed 's/\.gn$//' | tr '\n' ' ')}"
shift
targets=("$@")
[ "${#targets[@]}" -gt 0 ] || targets=(chrome_public_apk)

args_file="$BONE_ROOT/config/args/$profile.gn"
[ -f "$args_file" ] || { echo "no such profile: $args_file" >&2; exit 1; }

out="out/$profile"
# Crates.io crates Bone builds itself (no-op once fetched; see the script).
python3 "$BONE_ROOT/scripts/fetch_rust_crates.py"
cd "$CHROMIUM_SRC"
mkdir -p "$out"
# Rewrite args.gn only when the profile changed, so GN does not regenerate needlessly.
if ! cmp -s "$args_file" "$out/args.gn"; then
  cp "$args_file" "$out/args.gn"
fi
gn gen "$out"
if [ "$gen_only" -eq 1 ]; then
  echo "GEN_DONE $profile"
  exit 0
fi
ninja_args=(-C "$out")
if [ -n "${JOBS:-${BONE_JOBS:-}}" ]; then
  ninja_args+=(-j "${JOBS:-$BONE_JOBS}")
fi
autoninja "${ninja_args[@]}" "${targets[@]}"
echo "BUILD_DONE $profile ${targets[*]}"
