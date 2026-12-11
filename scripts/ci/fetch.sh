#!/usr/bin/env bash
# Android CI: prepares the Chromium + Bone tree ready to compile ci-arm64.
#
# When BONE_BASE_RUN=<run id> is set (from scripts/ci/find_base.sh), tries
# scripts/ci/incremental.sh first so siso rebuilds only changed files on top
# of that run's finished out/ci-arm64. Otherwise performs a clean small Android
# checkout:
#   1. writes chromium/.gclient (target_os=["android"], checkout_configuration="small",
#      checkout_pgo_profiles=False);
#   2. runs scripts/sync.sh (depot_tools, pinned CHROMIUM_VERSION, gclient sync/runhooks,
#      and scripts/check_defaults.py);
#   3. runs scripts/ci/check_deps.py and Android-safe prune_chromium_source.py;
#   4. runs scripts/apply_patches.sh and scripts/apply_branding.sh;
#   5. deletes Chromium's .git directories;
#   6. runs scripts/build.sh --gen ci-arm64 (also fetches Rust adblock crates).
#
# Writes based_on=<run id or empty> to $GITHUB_OUTPUT.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
# shellcheck source=scripts/ci/env.sh
source "$ROOT/scripts/ci/env.sh"
cd "$ROOT"

step() { echo "==> $* ($(date -u +%H:%M:%S), $(df -h / | awk 'NR == 2 { print $4 }') free)"; }
output() { echo "$1=$2"; [[ -z ${GITHUB_OUTPUT:-} ]] || echo "$1=$2" >> "$GITHUB_OUTPUT"; }

BONE_TOOLCHAIN="$(. /etc/os-release && echo "$ID $VERSION_ID")"
export BONE_TOOLCHAIN
BONE_FULL_BUILD_INPUTS="branding scripts/branding.py scripts/apply_branding.sh scripts/apply_patches.sh scripts/sync.sh scripts/ci/check_deps.py scripts/ci/prune_chromium_source.py"
export BONE_FULL_BUILD_INPUTS
echo "Toolchain: $BONE_TOOLCHAIN"

if [[ -n ${BONE_CHROMIUM_OVERRIDE:-} ]]; then
  printf '%s\n' "$BONE_CHROMIUM_OVERRIDE" > CHROMIUM_VERSION
  echo "Overriding CHROMIUM_VERSION to $BONE_CHROMIUM_OVERRIDE (trying incremental first if base available)"
fi

if [[ -n ${BONE_BASE_RUN:-} ]]; then
  step "Trying incremental update on run $BONE_BASE_RUN"
  status=0
  scripts/ci/incremental.sh "$BONE_BASE_RUN" bone-android "${BONE_SCRATCH:-${RUNNER_TEMP:-$ROOT/.cache}}/incremental" ||
    status=$?
  if ((status == 0)); then
    # shellcheck source=scripts/ci/env.sh
    source "$ROOT/scripts/ci/env.sh"
    step "gn gen ($BONE_PROFILE)"
    JOBS=1 scripts/build.sh --gen "$BONE_PROFILE"
    printf '%s\n' "$BONE_TOOLCHAIN" > .cache/ci-toolchain
    output based_on "$BONE_BASE_RUN"
    step "Done (incremental)"
    exit 0
  elif ((status != 3)); then
    echo "Incremental update failed (exit $status); not falling back to full fetch" >&2
    exit "$status"
  fi
  step "Can't build incrementally on run $BONE_BASE_RUN (exit $status): doing full fetch"
  rm -rf chromium depot_tools .cache .branding-pristine branding/out src/third_party/rust/vendor
  git clean -ffdxq
  git reset -q --hard
  if [[ -n ${BONE_CHROMIUM_OVERRIDE:-} ]]; then
    printf '%s\n' "$BONE_CHROMIUM_OVERRIDE" > CHROMIUM_VERSION
  fi
  # shellcheck source=scripts/ci/env.sh
  source "$ROOT/scripts/ci/env.sh"
fi
output based_on ""

mkdir -p chromium
cat > chromium/.gclient <<'EOF'
solutions = [{
  "name": "src",
  "url": "https://chromium.googlesource.com/chromium/src.git",
  "managed": False,
  "custom_deps": {
    "src/third_party/clang-format/script": None,
    "src/third_party/webpagereplay/third_party/clang-format/script": None,
  },
  "custom_vars": {
    "checkout_configuration": "small",
    "checkout_pgo_profiles": False,
  },
}]
target_os = ["android"]
EOF

step "Fetching Chromium (scripts/sync.sh)"
BONE_SYNC_JOBS=8 scripts/sync.sh

step "Checking git dependencies"
python3 -I scripts/ci/check_deps.py chromium "$(tr -d '[:space:]' < CHROMIUM_VERSION)"

step "Pruning test data (Android-safe)"
du -sh chromium/src
python3 -I scripts/ci/prune_chromium_source.py chromium/src
du -sh chromium/src

step "Applying patches and branding"
scripts/apply_patches.sh apply
scripts/apply_branding.sh

step "Deleting Chromium's .git directories"
du -sh chromium/src/.git 2>/dev/null || true
find chromium -name .git -prune -exec rm -rf {} +

step "gn gen ($BONE_PROFILE) + Rust crates"
JOBS=1 scripts/build.sh --gen "$BONE_PROFILE"

mkdir -p .cache
printf '%s\n' "$BONE_TOOLCHAIN" > .cache/ci-toolchain

step "Done (full fetch)"
du -sh chromium/src depot_tools "$BONE_CI_CACHE" 2>/dev/null || true
