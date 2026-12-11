#!/usr/bin/env bash
# Rebrands chromium/src as Bone: renders the icons from branding/mark.svg,
# then rewrites the app name, icons and product-name strings
# (scripts/branding.py). Idempotent; fails loudly when upstream moved what it
# edits. Same interface as koan's script.
#
#   apply_branding.sh            render + apply
#   apply_branding.sh --revert   restore the pristine Chromium files
#   apply_branding.sh --list     files owned by branding (excluded from
#                                apply_patches.sh export)
#   apply_branding.sh --counts   rewrites per string file, to refresh
#                                EXPECTED_REWRITES after a Chromium update
#
# Needs rsvg-convert (librsvg). Don't run while a build is running.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
branding() { python3 -I "$ROOT/scripts/branding.py" "$@"; }

case "${1:-}" in
  --revert) branding revert ;;
  --list) branding list ;;
  --counts) branding counts ;;
  "") branding render && branding apply ;;
  *) echo "usage: $0 [--revert|--list|--counts]" >&2; exit 2 ;;
esac
