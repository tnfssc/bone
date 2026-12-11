#!/usr/bin/env bash
# CI: copies only apt sources pointing at ubuntu.com mirrors into <out dir>,
# preventing third-party runner repos (Microsoft, etc.) from breaking apt-get.
#
#   scripts/ci/apt_sources.sh <apt dir> <out dir>
set -euo pipefail

if [[ $# -ne 2 ]]; then
  echo "usage: $0 <apt dir> <out dir>" >&2
  exit 2
fi
APT_DIR="$1"
OUT="$2"

uris() {
  case "$1" in
    *.sources)
      awk '
        function flush() { if (enabled) for (i = 1; i <= n; i++) print u[i]; n = 0; enabled = 1 }
        BEGIN { enabled = 1 }
        /^[[:space:]]*#/ { next }
        /^[[:space:]]*$/ { flush(); next }
        tolower($1) == "enabled:" && tolower($2) == "no" { enabled = 0 }
        tolower($1) == "uris:" { for (i = 2; i <= NF; i++) u[++n] = $i }
        END { flush() }
      ' "$1"
      ;;
    *)
      awk '
        /^[[:space:]]*#/ { next }
        $1 == "deb" || $1 == "deb-src" {
          i = 2
          if ($i ~ /^\[/) { while (i <= NF && $i !~ /\]$/) i++; i++ }
          if (i <= NF) print $i
        }
      ' "$1"
      ;;
  esac
}

ubuntu_uri() {
  local uri="$1"
  uri="${uri#mirror+}"
  if [[ $uri == file:* ]]; then
    local list="${uri#file:}" m n=0
    [[ $list != /etc/apt/* ]] || list="$APT_DIR/${list#/etc/apt/}"
    [[ -f $list ]] || return 1
    while read -r m; do
      ubuntu_uri "$m" || return 1
      n=$((n + 1))
    done < <(awk '!/^[[:space:]]*(#|$)/ { print $1 }' "$list")
    [[ $n -gt 0 ]]
    return
  fi
  local host="${uri#*://}"
  host="${host%%/*}"
  host="${host##*@}"
  host="${host%%:*}"
  [[ $host == ubuntu.com || $host == *.ubuntu.com ]]
}

rm -rf "$OUT"
mkdir -p "$OUT"
kept=0
shopt -s nullglob
for f in "$APT_DIR/sources.list" "$APT_DIR"/sources.list.d/*.list \
    "$APT_DIR"/sources.list.d/*.sources; do
  [[ -f $f ]] || continue
  mapfile -t list < <(uris "$f")
  [[ ${#list[@]} -gt 0 ]] || continue
  ok=1
  for u in "${list[@]}"; do
    ubuntu_uri "$u" || { ok=0; break; }
  done
  if [[ $ok == 1 ]]; then
    name="$(basename "$f")"
    [[ $name != sources.list ]] || name=sources.list.list
    cp "$f" "$OUT/$name"
    kept=$((kept + 1))
  else
    echo "skipping $f (not Ubuntu's archive: ${list[*]})" >&2
  fi
done

if [[ $kept == 0 ]]; then
  echo "no apt source for Ubuntu's archive under $APT_DIR" >&2
  exit 1
fi
