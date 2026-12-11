---
name: Collapsed bar is an overlay view, not bottom-controls min-height
description: Superseded 2026-12-10 by address-bubble.md (BoneMiniBar deleted). Was: why the shrink-to-pill state on scroll is BoneMiniBar (a plain Android view over the compositor shown once upstream's controls have fully hidden) rather than a bottom-controls min-height strip, and what that costs
---

**Superseded 2026-12-10 by `address-bubble.md`:** the pill is now the same view as the address bubble and slides
down with the bar instead of fading in after it. The reasoning below for (b) over bottom-controls min-height still
holds; the `requestDisallowInterceptTouchEvent` finding carried over to BoneBubble.

Decided 2026-12-10. Code (deleted): `src/android/java/src/org/chromium/bone/BoneMiniBar.java`, attached from `ChromeActivity.initializeCompositorContent()` (+10 upstream lines).

Two options were weighed:

- **(a) Bottom-controls min-height, Bone draws in the strip.** Upstream's min-height keeps the bottom N px of the controls on screen. What stays is the top slice of the bar's composited texture (the real bar's pixels), so a different, smaller pill would need the texture redrawn per state, and the page viewport stays N px shorter for good (the renderer insets content by the min-height). Changing min-height when the bar collapses or expands animates the viewport, which is the re-layout the task forbids.
- **(b) Controls hide fully, a separate Bone view shows the pill.** Upstream's scroll-away path is untouched (compositor-driven, OffsetTags/BCIV), the page keeps its full height, and the pill only changes on two events: offset reaches "fully hidden" or leaves it. Per frame it is a comparison in `onControlsOffsetChanged`.

Chose (b). Measured: about 27 Android view frames over ~10 s of repeated scrolling (`dumpsys gfxinfo`), all from the pill's 160/90 ms fades and the bar's own transitions; no content jump in `.tmp/shots/bar3/3-scroll.mp4`.

Costs to know:

- The pill fades in after the bar is gone rather than the bar morphing into it. A morph would need (a) or a compositor scene layer.
- It is a View in the CompositorViewHolder, so it sits above the page but below Android dialogs, like the "+ New tab" hint.
- Swipes on it reuse the bar's `SwipeHandler`. It must call `requestDisallowInterceptTouchEvent(true)` on down: once a sideways swipe starts `ToolbarSwipeLayout`, that layout's `BlackHoleEventFilter` makes the CompositorViewHolder intercept everything and the pill got `ACTION_CANCEL`, snapping the swipe back.
- Tap calls `showControlsTransient()`; the bar then scrolls away again as usual.
