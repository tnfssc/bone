---
name: Upstream never reports a cancelled toolbar swipe; Bone watches for CANCEL itself
description: Why "+ Search" no longer opens on a cancelled tab swipe past the last tab — ToolbarSwipeLayout.swipeCancelled is dead code in Chromium 159, so Bone notes CANCEL from the control container and the bubble
---

Read in source (Chromium 159): `SwipeGestureListener` calls `onSwipeFinished()` for both `ACTION_UP` and
`ACTION_CANCEL`, and `ToolbarSwipeLayout.swipeCancelled()` has no caller. So a hook in `swipeCancelled` (second
review's T2 fix idea) would never run, and `swipeFinished` cannot tell a lift from a cancel.

What Bone does instead: `BoneToolbarSwipe.noteBarTouch(MotionEvent)` remembers whether the current sequence ended in
CANCEL, and `maybeOpenSearch` does nothing when it did. It is fed from three places that together see every bar
touch: an `OnTouchListener` on the bottom control container (`BoneBrowser.init`, returns false so upstream still
gets the event), `BoneBubble.onTouchEvent`, and `BoneBubble.BandWatch`. No upstream line.

Seen on the emulator (2026-12-10): drag left past the last tab until "+ Search" is armed, inject
`input motionevent CANCEL` → no search opens, page stays (`.tmp/review2-java/shots/t2c-after-pair.jpg`). Before the
fix the same drag opened search (`t2-before-pair.jpg`).
