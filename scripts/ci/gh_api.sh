# shellcheck shell=bash
# CI: `gh api` with retries, shared by trusted_base.sh, find_base.sh and
# prune_bases.sh. Source, don't run.
#
# Retries transient GitHub API errors up to GH_API_TRIES times with exponential
# backoff. A 404 is returned immediately as GH_API_NOT_FOUND. Callers never
# treat an API failure as an empty result (avoids accidental full rebuilds).

GH_API_TRIES="${GH_API_TRIES:-4}"
GH_API_DELAY="${GH_API_DELAY:-5}"
GH_API_NOT_FOUND=4

gh_api() {
  local try out err delay="$GH_API_DELAY" errfile
  errfile="$(mktemp)"
  for ((try = 1; ; try++)); do
    if out="$(gh api "$@" 2>"$errfile")"; then
      rm -f "$errfile"
      [[ -z $out ]] || printf '%s\n' "$out"
      return 0
    fi
    err="$(tr '\n' ' ' <"$errfile")"
    if [[ $err == *"(HTTP 404)"* ]]; then
      rm -f "$errfile"
      return "$GH_API_NOT_FOUND"
    fi
    if ((try >= GH_API_TRIES)); then
      rm -f "$errfile"
      echo "gh api $* failed $try times; GitHub said: ${err:-nothing}" >&2
      return 1
    fi
    echo "gh api $* failed (try $try of $GH_API_TRIES, again in ${delay}s): ${err:-no error text}" >&2
    sleep "$delay"
    delay=$((delay * 2))
  done
}
