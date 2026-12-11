# shellcheck shell=bash
# CI: decides which runs may be reused as a base for incremental builds,
# shared by find_base.sh and prune_bases.sh. Source, don't run.
#
# Only trusted runs whose code is merged on BRANCH (main) or a v* release tag
# may serve as an incremental base:
#   - WORKFLOW (android-nightly.yml) on BRANCH via schedule or workflow_dispatch;
#   - AUTO_UPDATE_WORKFLOW (chromium-releases.yml) on BRANCH via schedule or
#     workflow_dispatch;
#   - RELEASE_WORKFLOW (release.yml) via pushed v* tag or workflow_dispatch on
#     BRANCH or a v* tag pointing to the run's head_sha.
#
# Supports both SHA-1 (40 hex) and SHA-256 (64 hex) commit hashes (Bone uses
# SHA-256 git object format).
#
# Needs WORKFLOW, BRANCH, RELEASE_WORKFLOW and GH_REPO (AUTO_UPDATE_WORKFLOW optional).

# shellcheck source=scripts/ci/gh_api.sh
source "$(dirname "${BASH_SOURCE[0]}")/gh_api.sh"

# trusted_base_run <workflow file> <event> <head_branch> <head_sha>
# Returns 0 when trusted, 1 when untrusted, 2 when GitHub API lookup failed.
trusted_base_run() {
  local workflow="$1" event="$2" branch="$3" sha="$4" ref type target rc
  if [[ $workflow == "$WORKFLOW" ]]; then
    [[ $branch == "$BRANCH" && ($event == schedule || $event == workflow_dispatch) ]]
    return
  fi
  if [[ -n ${AUTO_UPDATE_WORKFLOW:-} && $workflow == "$AUTO_UPDATE_WORKFLOW" ]]; then
    [[ $branch == "$BRANCH" && ($event == schedule || $event == workflow_dispatch) ]]
    return
  fi
  [[ -n $RELEASE_WORKFLOW && $workflow == "$RELEASE_WORKFLOW" ]] || return 1
  [[ $event == push || $event == workflow_dispatch ]] || return 1
  if [[ $event == workflow_dispatch && $branch == "$BRANCH" ]]; then
    return 0
  fi
  # A v* tag name; confirm the tag exists and resolves to the run's head_sha.
  [[ $branch =~ ^v[0-9A-Za-z.-]+$ && $sha =~ ^[0-9a-f]{40,64}$ ]] || return 1
  ref="$(gh_api "repos/$GH_REPO/git/ref/tags/$branch" \
    --jq '.object.type + " " + .object.sha')" || {
    rc=$?
    ((rc == GH_API_NOT_FOUND)) && return 1
    return 2
  }
  read -r type target <<<"$ref"
  if [[ $type == tag ]]; then
    ref="$(gh_api "repos/$GH_REPO/git/tags/$target" \
      --jq '.object.type + " " + .object.sha')" || {
      rc=$?
      ((rc == GH_API_NOT_FOUND)) && return 1
      return 2
    }
    read -r type target <<<"$ref"
  fi
  [[ $type == commit && $target == "$sha" ]]
}
