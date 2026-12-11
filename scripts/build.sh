#!/usr/bin/env bash
# Build a Chromium target with one of the arg profiles in config/args/.
# Usage: scripts/build.sh <profile> [target...]   e.g. scripts/build.sh dev-arm64 chrome_public_apk
set -euo pipefail
source "$(dirname "$0")/env.sh"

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
autoninja -C "$out" "${targets[@]}"
echo "BUILD_DONE $profile ${targets[*]}"
