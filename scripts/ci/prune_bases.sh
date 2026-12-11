#!/usr/bin/env bash
# CI: cleanup for a keep_base run that succeeded. Deletes <prefix>-source.tar.zst
# and <prefix>-out-final.tar.zst of older trusted runs once a newer base has
# existed for GRACE_HOURS (default 12 h), so concurrent runs finish cleanly.
#
#   GH_TOKEN=... GH_REPO=owner/repo RUN=<this run id> [BRANCH=main] \
#     [RELEASE_WORKFLOW=release.yml] \
#     scripts/ci/prune_bases.sh <workflow file> <artifact prefix>
set -euo pipefail

WORKFLOW="${1:?usage: $0 <workflow file> <artifact prefix>}"
PREFIX="${2:?usage: $0 <workflow file> <artifact prefix>}"
: "${GH_REPO:?set GH_REPO}" "${RUN:?set RUN}"
BRANCH="${BRANCH:-main}"
RELEASE_WORKFLOW="${RELEASE_WORKFLOW:-release.yml}"
AUTO_UPDATE_WORKFLOW="${AUTO_UPDATE_WORKFLOW:-chromium-releases.yml}"
# shellcheck source=scripts/ci/trusted_base.sh
source "$(dirname "$0")/trusted_base.sh"
GRACE_HOURS="${GRACE_HOURS:-12}"
NOW="${NOW:-$(date +%s)}"
grace=$((GRACE_HOURS * 3600))

stop() {
  echo "::warning::could not look up $1 on GitHub (error above): deleting nothing more"
  exit 0
}

declare -A ids=() has=()
for name in "$PREFIX-source.tar.zst" "$PREFIX-out-final.tar.zst"; do
  list="$(gh_api --paginate "repos/$GH_REPO/actions/artifacts?name=$name&per_page=100" \
    --jq ".artifacts[] | select((.expired | not) and (.workflow_run.head_branch == \"$BRANCH\" or (.workflow_run.head_branch // \"\" | startswith(\"v\")))) | [.id, .workflow_run.id] | @tsv")" ||
    stop "the $name archives"
  while IFS=$'\t' read -r id run; do
    if [[ -z $id ]] || ((run >= RUN)); then continue; fi
    ids[$run]+=" $id"
    has[$run]+=" $name"
  done <<<"$list"
done

delete() {
  local run="$1" id
  shift
  echo "deleting the archives of run $run ($*)"
  for id in ${ids[$run]}; do
    gh_api -X DELETE "repos/$GH_REPO/actions/artifacts/$id" ||
      echo "::warning::could not delete artifact $id of run $run (error above)"
  done
}

superseded=$NOW
for run in $(printf '%s\n' "${!ids[@]}" | sort -rn); do
  record="$(gh_api "repos/$GH_REPO/actions/runs/$run" \
    --jq '[.status, (.conclusion // "none"), (.updated_at | fromdateiso8601), (.path | split("@")[0] | split("/") | last), .event, (.head_branch // "-"), (.head_sha // "-")] | @tsv')" || {
    rc=$?
    ((rc == GH_API_NOT_FOUND)) && continue
    stop "run $run"
  }
  read -r status conclusion updated path event branch sha <<<"$record"
  trusted_base_run "$path" "$event" "$branch" "$sha" && rc=0 || rc=$?
  if ((rc == 2)); then
    stop "the tag of run $run"
  fi
  ((rc == 0)) || continue
  if [[ $status != completed ]]; then
    echo "keeping the archives of run $run: still $status"
    continue
  fi
  if [[ $conclusion != success || ${has[$run]} != *-source.tar.zst* || ${has[$run]} != *-out-final.tar.zst* ]]; then
    if [[ $path != "$WORKFLOW" && $path != "$AUTO_UPDATE_WORKFLOW" ]]; then
      echo "keeping the archives of release run $run ($conclusion): no base, but a re-run of failed jobs needs them"
    else
      delete "$run" "no base: $conclusion,${has[$run]}"
    fi
    continue
  fi
  age=$((NOW - superseded))
  if ((age < grace)); then
    echo "keeping the base of run $run: a newer one exists for $((age / 60)) min only (under ${GRACE_HOURS} h)"
  else
    delete "$run" "a newer base exists for $((age / 3600)) h"
  fi
  ((updated >= superseded)) || superseded=$updated
done
