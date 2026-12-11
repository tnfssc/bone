# Decision: Manual bar hide (swipe down on URL pill / dock) & 3-finger swipe up reveal (2026-12-11)

Verified in source (`src/android/java/src/org/chromium/bone/BoneChromeView.java`, `BoneBrowser.java`) and live on Android 36.1 emulator (`dev-x64`).

## Why

Scroll-based auto-hide does not cover non-scrollable web apps or pages with fixed bottom toolbars/composers (X, Discord, ChatGPT, YouTube), where scrolling up immediately pops Bone's floating dock back over the site's controls.

## Gestures

- **Hide:** Swipe down on the floating URL pill (or on the floating dock itself).
  - Follows the finger 1:1 (`HIDE_DRAG_DISTANCE_DP = 72dp`), fires `BoneHaptics.armed` / `disarmed` across `HIDE_COMMIT_FRACTION = 0.35f`, and supports fast downward flicks (`>= 500dp/s`).
  - Once committed (`mManuallyHidden = true`), both the URL pill and dock tuck completely out of view with zero touch targets left blocking the bottom of the page, and remain hidden across page scrolls and same-tab navigations.
  - Tap, long-press, sideways tab swipe, and upward card-switcher swipe on the URL pill / dock remain untouched.
- **Reveal:** 3-finger swipe up anywhere on the page (works whether hidden manually or via page scroll).
  - Implemented via `ThreeFingerRevealWatch` (`TouchEventObserver` on `CompositorViewHolder`), attached **only while the bar is hidden** and detached as soon as it is visible again.
  - Overrides `mayInterceptTouchSequenceInWebContents() == true` so Android 15+'s InputVizard keeps multi-finger pointer events routed through `CompositorViewHolder` while hidden, while incurring zero InputVizard overhead during normal visible-bar browsing.
  - Follows all 3 fingers upward 1:1 (`REVEAL_DRAG_DISTANCE_DP = 64dp`, commit at `0.30f` or `>= 500dp/s` upward flick), sends a guarded synthetic `ACTION_CANCEL` to `CompositorViewHolder` on claim so the page never scrolls or clicks underneath, and fires armed/disarmed haptics.
- **Auto-clear:** Opening search (e.g. launcher shortcut) or switching to a different tab (`onObservingDifferentTab`, e.g. external link) clears manual hide.
