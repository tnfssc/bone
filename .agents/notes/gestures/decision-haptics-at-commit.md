---
name: Haptics only at gesture commit points, through the system setting
description: Where Bone ticks and why it uses View.performHapticFeedback without the ignore-setting flag
---

Decided 2026-12-10 (review idea). Code: `src/android/java/src/org/chromium/bone/BoneHaptics.java`.

- Armed / disarmed (`GESTURE_THRESHOLD_ACTIVATE` / `DEACTIVATE` on API 34+, `CLOCK_TICK` before) when a card crosses
  the close line going up and back, and when the bar's new-tab swipe crosses its threshold. A tick when a sideways
  tab swipe settles on a different tab. LONG_PRESS on the bubble's long press.
- `View.performHapticFeedback` without `FLAG_IGNORE_GLOBAL_SETTING`, only on attached views, so the user's "touch
  feedback" setting decides. No vibration permission, no custom waveforms.
- Not exercisable on the emulator (no vibrator); code path only compiled and run.
