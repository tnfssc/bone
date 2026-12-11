#!/usr/bin/env bash
# CI: finds the newest successful trusted run (other than this one) that still
# has unexpired <prefix>-source.tar.zst and <prefix>-out-final.tar.zst.
#
#   GH_TOKEN=... GH_REPO=owner/repo RUN=<this run id> [BRANCH=main] \
#     [RELEASE_WORKFLOW=release.yml] \
#     scripts/ci/find_base.sh <workflow file> <artifact prefix>
#
# Writes base_run=<id or empty> and base_age_days=<int or empty> to
# $GITHUB_OUTPUT when set. Fails on GitHub API errors rather than triggering
# an accidental 10-hour full rebuild.
set -euo pipefail

WORKFLOW="${1:?usage: $0 <workflow file> <artifact prefix>}"
PREFIX="${2:?usage: $0 <workflow file> <artifact prefix>}"
: "${GH_REPO:?set GH_REPO}" "${RUN:?set RUN}"
BRANCH="${BRANCH:-main}"
RELEASE_WORKFLOW="${RELEASE_WORKFLOW:-release.yml}"
AUTO_UPDATE_WORKFLOW="${AUTO_UPDATE_WORKFLOW:-chromium-releases.yml}"
# shellcheck source=scripts/ci/trusted_base.sh
source "$(dirname "$0")/trusted_base.sh"

output() { echo "$1=$2"; [[ -z ${GITHUB_OUTPUT:-} ]] || echo "$1=$2" >> "$GITHUB_OUTPUT"; }

PAGES="${PAGES:-3}"
exec 3>&1
api_failed() {
  local msg="could not look up $1 on GitHub (error above): failing instead of a needless full build; re-run this job"
  echo "::error::$msg" >&3
  [[ -z ${GITHUB_STEP_SUMMARY:-} ]] || echo "Base lookup: $msg" >> "$GITHUB_STEP_SUMMARY"
  exit 1
}

list() {
  local workflow="$1" query="$2" page got rc
  for ((page = 1; page <= PAGES; page++)); do
    rc=0
    got="$(gh_api "repos/$GH_REPO/actions/workflows/$workflow/runs?${query}per_page=100&page=$page" \
      --jq ".workflow_runs[] | [.created_at, .id, (.conclusion // \"none\"), .event, (.head_branch // \"-\"), (.head_sha // \"-\"), \"$workflow\"] | @tsv")" || rc=$?
    if ((rc == GH_API_NOT_FOUND)); then
      return 0
    elif ((rc != 0)); then
      api_failed "the runs of $workflow (${query%&}, page $page)"
    fi
    [[ -n $got ]] || break
    echo "$got"
    (( $(wc -l <<<"$got") == 100 )) || break
  done
}

candidates() {
  local event
  for event in schedule workflow_dispatch; do
    list "$WORKFLOW" "branch=$BRANCH&event=$event&"
  done
  if [[ -n $AUTO_UPDATE_WORKFLOW ]]; then
    for event in schedule workflow_dispatch; do
      list "$AUTO_UPDATE_WORKFLOW" "branch=$BRANCH&event=$event&"
    done
  fi
  if [[ -n $RELEASE_WORKFLOW ]]; then
    for event in push workflow_dispatch; do
      list "$RELEASE_WORKFLOW" "event=$event&"
    done
  fi
}

runs="$(mktemp)"
trap 'rm -f "$runs"' EXIT
candidates > "$runs"

now="$(date +%s)"
looked=0
while IFS=$'\t' read -r created_at id conclusion event branch sha workflow; do
  looked=$((looked + 1))
  what="run $id ($workflow, $event, $branch)"
  if [[ $id == "$RUN" ]]; then
    echo "$what: this run"
    continue
  fi
  if [[ $conclusion == none ]]; then
    echo "$what: not finished"
    continue
  elif [[ $conclusion != success ]]; then
    echo "$what: not successful ($conclusion)"
    continue
  fi
  trusted_base_run "$workflow" "$event" "$branch" "$sha" && rc=0 || rc=$?
  if ((rc == 2)); then
    api_failed "the tag of $what"
  elif ((rc != 0)); then
    echo "$what: not trusted (no tag $branch at $sha, or not a nightly or release)"
    continue
  fi
  names="$(gh_api "repos/$GH_REPO/actions/runs/$id/artifacts?per_page=100" \
    --jq '.artifacts[] | select(.expired | not) | .name')" ||
    api_failed "the archives of $what"
  if grep -qx "$PREFIX-source.tar.zst" <<<"$names" &&
      grep -qx "$PREFIX-out-final.tar.zst" <<<"$names"; then
    created_epoch="$(date -d "$created_at" +%s 2>/dev/null || echo "$now")"
    age_days=$(( (now - created_epoch) / 86400 ))
    echo "$what is the base (${age_days}d old)"
    output base_run "$id"
    output base_age_days "$age_days"
    exit 0
  fi
  have="$(grep -x "$PREFIX-\(source\|out-final\)\.tar\.zst" <<<"$names" | paste -sd' ' || true)"
  echo "$what: archives missing or expired (unexpired: ${have:-neither})"
done < <(sort -r "$runs" | awk -F '\t' '!seen[$2]++')

echo "no earlier trusted run with a source and a finished build among $looked candidates: a full build"
output base_run ""
output base_age_days ""
