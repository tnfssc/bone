# Decision: Manual bar hide & 2-finger swipe-up reveal (2026-12-11)

Verified in source (`src/android/java/src/org/chromium/bone/BoneChromeView.java`, `BoneBrowser.java`) and live on Android 36.1 emulator (`dev-x64`).

## Why

- Scroll-based auto-hide does not cover non-scrollable web apps or pages with fixed bottom toolbars/composers (X, Discord, ChatGPT, YouTube), where scrolling up immediately pops Bone's floating dock back over the site's controls.
- 3-finger swipes are intercepted globally by many Android OEMs (OxygenOS, ColorOS, Nothing OS, MIUI/HyperOS) for split-screen and screenshots.
- Any floating reveal button either collides with Android's right-edge Back gesture zone or floats awkwardly over page content.

## Gestures

- **Hide:** Swipe down on the floating URL pill (or on the floating dock itself).
  - Follows the finger 1:1 (`HIDE_DRAG_DISTANCE_DP = 72dp`), fires `BoneHaptics.armed` / `disarmed` across `HIDE_COMMIT_FRACTION = 0.35f`, and supports fast downward flicks (`>= 500dp/s`).
  - Once committed (`mManuallyHidden = true`), both the URL pill and dock tuck completely out of view leaving a 100% unobstructed full-bleed viewport with zero floating buttons, and stay hidden across page scrolls and same-tab navigations.
- **Reveal — 2-finger (or 3+-finger) parallel swipe up (manual-hide mode ONLY):**
  - Implemented via `MultiFingerRevealWatch` (`TouchEventObserver` on `CompositorViewHolder`), attached **strictly while `mManuallyHidden == true`** (never during normal browsing or scroll-hide), so normal browsing and scroll-reading keep zero InputVizard overhead.
  - Overrides `mayInterceptTouchSequenceInWebContents() == true` so Android 15+'s InputVizard keeps multi-finger pointer events routed through `CompositorViewHolder` while manually hidden.
  - For 2 fingers, rejects pinch-zoom cleanly by requiring both fingers to move upward together with minimal spread change (`dSpread <= 0.45 * |dy|`).
  - Follows fingers upward 1:1 (`REVEAL_DRAG_DISTANCE_DP = 64dp`, commit at `0.30f` or `>= 500dp/s` upward flick), sends a guarded synthetic `ACTION_CANCEL` to `CompositorViewHolder` on claim so the page never scrolls or clicks underneath, and fires armed/disarmed haptics.
- **Auto-clear:** Opening search (e.g. launcher shortcut) or switching to a different tab (`onObservingDifferentTab`, e.g. external link) clears manual hide.
