# Decision: Deliberate super-long swipe up from bottom bar closes current tab directly (2026-12-11)

Verified in source (`src/android/java/src/org/chromium/bone/BoneSwitcherLayout.java`) and live on Android 36.1 emulator (`dev-x64`).

## Why

Closing the current tab normally takes two steps (swipe up into the card switcher, then flick the card up). A deliberate full-height swipe from the bottom bar straight to the top of the screen lets power users close a tab in one continuous motion and land immediately on the next tab (or empty state) instead of stopping in the tab switcher.

## Behaviour & Deliberate Safeguards

- Applies **only** to upward swipes starting on the bottom bar from a browsing page (`mBarFromPage == true`) with at least one open tab card.
- Normal upward swipe (`0..300` proto units = `SWITCH_TRAVEL`): smoothly shrinks the page into the card switcher as before.
- Deadzone (`+40` proto units past `SWITCH_TRAVEL`): keeps the card calmly seated so ordinary switcher swipes never lift it.
- Past `340` proto units: the current card begins lifting upward 1:1 with the finger.
- **Deliberate commit requirement (no velocity trigger):** arms **only** when BOTH:
  1. Upward card lift reaches `CLOSE_LIFT` (`150` proto units, total ~`507` proto units of travel), AND
  2. The finger physically reaches the top 30% of the screen (`rawY <= screenH * 0.30f`).
  A fast short flick up from the bottom bar therefore ALWAYS opens the card switcher and never accidentally closes a tab.
- **Feedback:** haptic only — crossing the commit line fires `BoneHaptics.armed`, and pulling back down below the threshold fires `BoneHaptics.disarmed` and settles cleanly into the switcher (no `"Release to close"` text/pill overlay, per owner feedback).
- **On release while armed:** launches the card off the top, closes the tab with Chromium's Undo snackbar (Bone's floating glass toast), and transitions directly back to the adjacent tab (or `BoneEmptyTabPage` if it was the last tab) instead of staying in the switcher.
