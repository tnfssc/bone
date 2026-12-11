---
name: PiP does not move the bar to the top
description: PictureInPictureMovesToolbarAndroid is disabled in BoneDefaults because Bone's bar has no top form; the PiP window is movable instead
---

Decided 2026-12-10, seen on emulator.

- [read] `ToolbarPositionController.calculateStateTransition` puts the toolbar at the top while a video is in PiP
  when `PictureInPictureMovesToolbarAndroid` is on (Java CachedFlag, default on), so the PiP window does not cover it.
- [seen] With it on, Bone's bar jumped to the top of the screen without the address bubble.
- `BoneDefaults.DISABLED_FEATURES` turns it off: the bar stays at the bottom; the PiP window can cover part of it but
  the user can drag it away. Whether that trade is right is in product/open-decisions-2026-12-10.md.
