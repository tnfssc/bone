# Source this: puts depot_tools on PATH and sets common paths.
BONE_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")/.." && pwd)"
export BONE_ROOT
export CHROMIUM_DIR="$BONE_ROOT/chromium"
export CHROMIUM_SRC="$CHROMIUM_DIR/src"
export PATH="$BONE_ROOT/depot_tools:$PATH"
export DEPOT_TOOLS_UPDATE=0
BONE_CHROMIUM_VERSION="$(tr -d '[:space:]' < "$BONE_ROOT/CHROMIUM_VERSION")"
export BONE_CHROMIUM_VERSION
