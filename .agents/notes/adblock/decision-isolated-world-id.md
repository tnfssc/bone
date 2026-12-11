---
name: Bone's isolated world id is (1 << 29) - 1, no chrome_isolated_world_ids.h patch
description: Why the cosmetic content script's isolated world uses id (1<<29)-1 defined in Bone code instead of a new entry in chrome/common/chrome_isolated_world_ids.h (decided 2026-12-09)
---

- Embedders may use world ids below blink's `kEmbedderWorldIdLimit` (`1 << 29`). Chrome's own ids are small
  (`chrome/common/chrome_isolated_world_ids.h`). Extensions get ids above `ISOLATED_WORLD_ID_EXTENSIONS`, counting up
  from a low base.
- The top id of the embedder range sits far from both, so no upstream header is touched. That header is included
  widely, and an edit would rebuild much of `chrome/`.
- The world is set up once per renderer (`blink::SetIsolatedWorldInfo`): origin `chrome://bone-adblock/`, empty CSP
  (so the page's CSP doesn't apply), name "Bone ad block". DevTools shows it under that name.
- If Android ever runs extensions with many worlds, re-check that their counter can't reach this id.
