# Decision: Manual bar hide & reveal (2-/3-finger swipe up + frosted edge pill) (2026-12-11)

Verified in source (`src/android/java/src/org/chromium/bone/BoneChromeView.java`, `BoneBrowser.java`) and live on Android 36.1 emulator (`dev-x64`).

## Why

- Scroll-based auto-hide does not cover non-scrollable web apps or pages with fixed bottom toolbars/composers (X, Discord, ChatGPT, YouTube), where scrolling up immediately pops Bone's floating dock back over the site's controls.
- 3-finger swipes are intercepted globally by many Android OEMs (OxygenOS, ColorOS, Nothing OS, MIUI/HyperOS) for split-screen and screenshots, and require two hands.

## Gestures

- **Hide:** Swipe down on the floating URL pill (or on the floating dock itself).
  - Follows the finger 1:1 (`HIDE_DRAG_DISTANCE_DP = 72dp`), fires `BoneHaptics.armed` / `disarmed` across `HIDE_COMMIT_FRACTION = 0.35f`, and supports fast downward flicks (`>= 500dp/s`).
  - Once committed (`mManuallyHidden = true`), both the URL pill and dock tuck completely out of view with zero bottom touch targets blocking web apps, and stay hidden across page scrolls and same-tab navigations.
  - Tap, long-press, sideways tab swipe, and upward card-switcher swipe on the URL pill / dock remain untouched.
- **Reveal option 1 — 2-finger (or 3+-finger) parallel swipe up anywhere:**
  - Implemented via `MultiFingerRevealWatch` (`TouchEventObserver` on `CompositorViewHolder`), attached **only while the bar is hidden** and detached as soon as it is visible again.
  - Overrides `mayInterceptTouchSequenceInWebContents() == true` so Android 15+'s InputVizard keeps multi-finger pointer events routed through `CompositorViewHolder` while hidden, while incurring zero InputVizard overhead during normal visible-bar browsing.
  - For 2 fingers, rejects pinch-zoom cleanly by requiring both fingers to move upward together with minimal spread change (`dSpread <= 0.45 * |dy|`).
  - Follows fingers upward 1:1 (`REVEAL_DRAG_DISTANCE_DP = 64dp`, commit at `0.30f` or `>= 500dp/s` upward flick), sends a guarded synthetic `ACTION_CANCEL` to `CompositorViewHolder` on claim so the page never scrolls or clicks underneath, and fires armed/disarmed haptics.
- **Reveal option 2 — One-handed frosted floating `^` edge pill:**
  - Appears **only when manually hidden** (never during normal scroll-hide) as a compact 36 dp translucent obsidian circle with an up-chevron on the right side at thumb height (`72%` down).
  - Positioned strictly clear of Android's right-edge Back gesture zone (`systemGestures.right + 6dp`), display cutout / landscape nav bar, top status bar / top gestures, and bottom Home/Recents gesture zone (`mandatorySystemGestures.bottom + GESTURE_MARGIN_DP + 12dp`), plus registered via `View.setSystemGestureExclusionRects` while visible as a second safeguard.
  - **Tap** (or **swipe inward left** past ~22 dp) smoothly reveals the bar with haptic confirmation.
  - **Drag vertically** slides it cleanly along the right side (clamped safely clear of top/bottom system gestures) if it ever overlaps a page control.
- **Auto-clear:** Opening search (e.g. launcher shortcut) or switching to a different tab (`onObservingDifferentTab`, e.g. external link) clears manual hide.
