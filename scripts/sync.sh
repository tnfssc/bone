#!/usr/bin/env bash
# Fetch depot_tools and the Chromium source pinned in CHROMIUM_VERSION (Android target, no git history).
# Re-run after bumping CHROMIUM_VERSION. Patches are applied separately by scripts/apply-patches.sh.
set -euo pipefail
source "$(dirname "$0")/env.sh"

if [ ! -d "$BONE_ROOT/depot_tools/.git" ]; then
  git clone --depth 1 https://chromium.googlesource.com/chromium/tools/depot_tools.git "$BONE_ROOT/depot_tools"
fi
# gn, autoninja and friends need depot_tools' bundled Python; DEPOT_TOOLS_UPDATE=0 skips the implicit bootstrap.
[ -f "$BONE_ROOT/depot_tools/python3_bin_reldir.txt" ] || "$BONE_ROOT/depot_tools/ensure_bootstrap"

mkdir -p "$CHROMIUM_DIR"
if [ ! -f "$CHROMIUM_DIR/.gclient" ]; then
  cat > "$CHROMIUM_DIR/.gclient" <<GCLIENT
solutions = [
  {
    "name": "src",
    "url": "https://chromium.googlesource.com/chromium/src.git",
    "managed": False,
    "custom_deps": {},
    "custom_vars": {"checkout_pgo_profiles": True},
  },
]
target_os = ["android"]
GCLIENT
fi

tag="refs/tags/$BONE_CHROMIUM_VERSION"
if [ ! -d "$CHROMIUM_SRC/.git" ]; then
  git init -q "$CHROMIUM_SRC"
  git -C "$CHROMIUM_SRC" remote add origin https://chromium.googlesource.com/chromium/src.git
fi
git -C "$CHROMIUM_SRC" fetch --depth 1 origin "$tag:$tag"
git -C "$CHROMIUM_SRC" checkout -q --force "$BONE_CHROMIUM_VERSION"

cd "$CHROMIUM_DIR"
gclient sync --nohooks --no-history --shallow --delete_unversioned_trees --force --reset --jobs "${BONE_SYNC_JOBS:-6}"
gclient runhooks
echo "SYNC_DONE $BONE_CHROMIUM_VERSION"
# Every feature and param BoneDefaults sets must still exist upstream; a
# renamed one would be ignored without a word.
python3 -I "$BONE_ROOT/scripts/check_defaults.py"
