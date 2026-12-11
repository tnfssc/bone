#!/usr/bin/env bash
# Android CI: builds Bone (out/ci-arm64 chrome_public_apk) until finished or
# BONE_CI_DEADLINE passes. On deadline, sends SIGINT to the process group so
# siso flushes its state cleanly, then hands out/ci-arm64 to the next slice.
#
#   BONE_CI_DEADLINE=<unix time> scripts/ci/build_slice.sh <log dir>
#
# Writes status=finished|running and progress=[done/total] to $GITHUB_OUTPUT.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
LOGS="${1:?usage: BONE_CI_DEADLINE=<unix time> $0 <log dir>}"
DEADLINE="${BONE_CI_DEADLINE:?set BONE_CI_DEADLINE}"
# shellcheck source=scripts/ci/env.sh
source "$ROOT/scripts/ci/env.sh"
cd "$ROOT"
mkdir -p "$LOGS"

output() { echo "$1=$2"; [[ -z ${GITHUB_OUTPUT:-} ]] || echo "$1=$2" >> "$GITHUB_OUTPUT"; }

budget=$((DEADLINE - $(date +%s)))
if ((budget < 600)); then
  echo "less than 10 minutes left; handing off to next slice"
  output status running
  exit 0
fi
echo "build budget: $((budget / 60)) min, profile=$BONE_PROFILE, JOBS=${JOBS:-default}"

OUT_DIR="$ROOT/chromium/src/out/$BONE_PROFILE"
RESUME="$OUT_DIR/bone-ci-resume"

set -m
scripts/build.sh "$BONE_PROFILE" chrome_public_apk >> "$LOGS/build.log" 2>&1 &
build=$!
set +m
timer="$LOGS/.deadline-reached"
rebuilding="$LOGS/.rebuilding"
rm -f "$timer" "$rebuilding"

(
  ticks=0
  checked=0
  while sleep 300; do
    ticks=$((ticks + 1))
    if ((ticks >= 2 && checked == 0)); then
      rc=0
      python3 -I scripts/ci/build_progress.py check "$LOGS/build.log" "$RESUME" || rc=$?
      if ((rc == 1)); then
        touch "$rebuilding"
        echo "resume check failed: stopping build" >> "$LOGS/build.log"
        kill -INT -- "-$build" 2>/dev/null || true
      fi
      ((rc == 2)) || checked=1
    fi
    line="$(tail -c 100000 "$LOGS/build.log" | grep -Eo '^\[[0-9]+/[0-9]+\]' |
      tail -n 1 || true)"
    mem="$(free -m | awk '/^Mem:/ { m = $7 " MB available" } /^Swap:/ { s = $3 " MB swap used" } END { print m ", " s }')"
    echo "$(date -u +%H:%M:%S) ${line:-[?]} $mem, disk $(df -h / | awk 'NR == 2 { print $4 }') free" |
      tee -a "$LOGS/memory.log"
  done
) &
monitor=$!

(
  sleep "$budget"
  touch "$timer"
  echo "deadline reached: stopping build" >> "$LOGS/build.log"
  kill -INT -- "-$build" 2>/dev/null || exit 0
  sleep 600
  kill -KILL -- "-$build" 2>/dev/null || true
) > /dev/null 2>&1 &
watcher=$!

status=0
wait "$build" || status=$?
pkill -P "$watcher" 2>/dev/null || true
pkill -P "$monitor" 2>/dev/null || true
kill "$watcher" "$monitor" 2>/dev/null || true
wait 2>/dev/null || true

progress="$(grep -Eo '^\[[0-9]+/[0-9]+\]' "$LOGS/build.log" | tail -n 1 || true)"
output progress "${progress:-unknown}"
cp "$OUT_DIR/siso_explain" "$LOGS/" 2>/dev/null || true

if [[ -f $rebuilding ]]; then
  rm -f "$rebuilding" "$timer"
  echo "siso's first reasons (siso_explain):" >&2
  head -n 20 "$LOGS/siso_explain" >&2 || true
  exit 1
elif [[ -f $timer ]]; then
  rm -f "$timer"
  echo "stopped at deadline (siso exit $status); next slice resumes"
  python3 -I scripts/ci/build_progress.py record "$LOGS/build.log" "$RESUME"
  output status running
elif ((status == 0)); then
  output status finished
else
  echo "build failed (exit $status):" >&2
  grep -A 40 '^FAILED:' "$LOGS/build.log" >&2 || tail -n 60 "$LOGS/build.log" >&2
  exit "$status"
fi
