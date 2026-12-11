---
name: Upstream menu button opens on touch down, eating bar swipes
description: AppMenuButtonHelperImpl shows the menu on ACTION_DOWN, so any bar swipe starting on the menu button opened the menu; Bone defers it to tap or hold
---

Seen on emulator-5554 2026-12-10: a left swipe starting at the bar's right end opened the menu instead of switching
tabs (`.tmp/shots/bar4/pastlast-strip.png`). Read in source: `AppMenuButtonHelperImpl.onTouch` calls `showAppMenu` on
`ACTION_DOWN` (for press-drag-release selection).

Fix: `MenuButton.setAppMenuButtonHelper()` wraps the helper with `BoneBar.menuTouch()` (one hook line). Down only
presses the button; a tap forwards down+up (menu opens as before); holding for the long-press timeout forwards the
down and everything after (drag-select kept); a finger that moves past touch slop first is left to the bar's swipe
recognizer in `ToolbarControlContainer`. Seen: tap opens the menu, swipe from the menu switches/opens search.
