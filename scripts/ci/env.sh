# shellcheck shell=bash
# Android CI runner environment for Bone's scripts: depot_tools on PATH,
# no depot_tools self-update, and tool caches (vpython, CIPD) under
# $ROOT/.cache/android so they travel with the source archive to every build
# slice. Source, don't run.

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
export BONE_ROOT="$ROOT"
export BONE_CI_CACHE="$ROOT/.cache/android"
export XDG_CACHE_HOME="$BONE_CI_CACHE/cache"
export VPYTHON_VIRTUALENV_ROOT="$BONE_CI_CACHE/vpython-root"
export CIPD_CACHE_DIR="$BONE_CI_CACHE/cipd-cache"
export DEPOT_TOOLS_METRICS=0
export DEPOT_TOOLS_UPDATE=0
export BONE_PROFILE=ci-arm64
export PATH="$ROOT/depot_tools:$PATH"
mkdir -p "$XDG_CACHE_HOME"
