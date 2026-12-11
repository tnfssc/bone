---
name: Find in page keeps upstream's top placement
description: Second review T1 (address bar "lost" during Find in page) — decided to keep upstream moving the controls to the top while finding, and why bottom would be worse
---

**Decided by:** the implementing agent, 2026-12-10 (owner may overrule).

Upstream's `ToolbarPositionController` moves the controls to the top while Find in page is open, and back when it
closes. On the emulator this works: the find bar sits at the top, the keyboard below it doesn't cover it, and closing
find puts Bone's bar back at the bottom with the bubble resting where it was (`.tmp/review2-java/shots/t1-*`).

Keeping the find bar at the bottom would put it right above the keyboard and fight the bubble for the same band, and
needs a patch in upstream's position logic. The Arc baseline also searches in page from the top. Left as is; no code.
If the owner wants the bar visible during find, the cheaper route is a Bone-drawn find field in the bubble, not
moving upstream's.
