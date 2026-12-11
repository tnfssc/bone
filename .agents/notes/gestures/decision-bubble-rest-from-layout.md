---
name: The bubble's resting place comes from layout plus the last resting translation
description: Second review T3 — the bubble's target no longer reads getLocationInWindow while the keyboard or search animate, so it doesn't jump when search opens or closes
---

`BoneBubble.restingBarTop()` used `anchor.getLocationInWindow()` and subtracted the bottom-controls offset only when
not focused, so the target moved while the keyboard animated and jumped when focus flipped (read in code; reviewer
confirmed in code).

Now: the anchor's top inside the control container is summed from `getTop()`s, plus `mControls.getTop()`, plus a
resting translation sampled only while not focused and no keyboard (`mRestTranslation = controls.translationY -
bottomControlOffset`). While search is open or the keyboard moves, the stored value is used, so the target is stable.
Falls back to `getLocationInWindow` only when the anchor isn't inside the controls.

The keyboard lift (`sLift`) is applied only when the window height matches the one it was learned at, so a rotation
or split-screen doesn't reuse a stale lift.

Emulator check: log `draw … restT=` stays within ~2 px across search open (`adb shell setprop log.tag.BoneBubble
DEBUG`, restart). The feel of open/close with the keyboard still needs a real phone.
