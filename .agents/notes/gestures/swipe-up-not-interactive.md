---
name: Swipe-up into the switcher does not follow the finger
description: Superseded 2026-12-10 by card-switcher-compositor-layout.md. Why the Hub's swipe-up could not be made finger-tracking (upstream Hub animations are fire-and-forget, no seekable transition)
---

**Superseded 2026-12-10:** Bone replaced the Hub on phones with its own compositor layout, which follows the finger
(`card-switcher-compositor-layout.md`). The finding below about the Hub still holds.

Looked at 2026-12-10, not done.

`LayoutManagerChrome.ToolbarSwipeHandler` turns an upward swipe into `showTabSwitcherFromSwipe()` once the direction is known; the rest of the gesture is ignored. The Hub's show/hide transitions (`ShrinkExpandHubLayoutAnimationFactory`, the translate and fade factories under `chrome/browser/hub/internal/android/java/src/org/chromium/chrome/browser/hub/`) build `AnimatorSet`s that `HubLayout` starts and waits on; nothing exposes a progress or seek API, and `HubLayout`'s state machine (starting/started/hiding) assumes the animation runs to completion.

A finger-tracking version needs a seekable animation runner (set progress from the drag, then settle or cancel on release) and new HubLayout states for "interactive, may cancel", plus a cancel path that restores the tab. That is a multi-file change across hub and layouts, not a hook. Revisit if the owner wants it as its own patch set, or if upstream adds predictive-back-style seekable Hub transitions (worth checking on each rebase).
