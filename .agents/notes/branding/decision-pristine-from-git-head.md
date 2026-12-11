---
name: Branding's pristine copies are chromium HEAD's, checked every run
description: scripts/branding.py takes upstream's text from git HEAD of chromium/src, refreshes stale .branding-pristine copies, and writes nothing until every file passed its checks
---

Decided 2026-12-10, after review item 13a (tested on this tree, see below).

Problem [read]: `.branding-pristine/` was filled once and never checked. After a `sync.sh` without
`apply_branding.sh --revert` first, `apply` rebranded the old release's copies and wrote them over the new release's
files; and `apply` wrote each string file inside its checking loop, so a failed check left the tree half-branded.

Decision:

- Pristine = the file at `chromium/src` HEAD (`git show HEAD:<path>`). Bone's hook patches are working-tree changes
  (`apply_patches.sh` uses `git apply`) and none touches a branded file (`export` skips them), so HEAD is upstream's
  text for the checkout. The copies in `.branding-pristine/` are compared with HEAD on every run and rewritten when
  they differ ("refreshed pristine ..." on stderr). Without git it falls back to the old copy-once behaviour.
- `apply` computes and checks every output first, then writes. `revert` writes HEAD's copy (falls back to the saved
  one), so it is right even when the saved copies predate a sync.

Tested 2026-12-10 on 159.0.8154.58: `apply` on the branded tree says "already branded"; a pristine copy edited by
hand is reported and restored to HEAD's; with one string file reset to upstream and an impossible expected count on
another, `apply` exits with the count error and the reset file stays unbranded (nothing written).
