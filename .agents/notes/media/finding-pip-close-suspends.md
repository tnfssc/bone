---
name: Closing (or maybe locking) a video in picture-in-picture pauses it
description: Upstream FullscreenVideoPictureInPictureController suspends media when the activity stops while in PiP, which is meant for "PiP window closed" but likely also fires on screen lock; Brave patches this. Read only, not tested (2026-12-10)
---

- [read] `chrome/android/java/src/org/chromium/chrome/browser/media/FullscreenVideoPictureInPictureController.java`:
  entering PiP sets `mShouldSuspendMediaOnStop = true`; `onStop()` then calls
  `getMediaSession().suspend(SuspendType.SYSTEM)` if playing; `onResume()` clears it. The comment says closing
  the PiP window used to pause by hiding the page, which no longer happens where background suspend is off
  (tablets; and Bone with `--disable-background-media-suspend`), so this pause is deliberate for "closed".
  Stashing the PiP window also suspends (`mIsSuspendedForStash`).
- [inferred] Locking the screen while a PiP window is up also stops the activity, so playback would pause. Brave's
  `BraveFullscreenVideoPictureInPictureController` records a screen-lock stop (`mStoppedForScreenLock`) to keep
  PiP and playback going.
- Not tested on the emulator: fullscreen video → HOME (auto PiP) → lock. Worth one run on a phone before deciding
  on a patch.
