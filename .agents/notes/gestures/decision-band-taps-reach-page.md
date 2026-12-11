---
name: Taps beside the address bubble go to the page; swipes there stay the bar's
description: Interim answer to open decision 1 (2026-12-10, decided by the orchestrating agent while the owner was away): the touch band beside the bubble is shared with the page through an Android-style intercept, how it is built, what was seen on the emulator, and what is still the owner's call
---

**Who decided:** the orchestrating agent, 2026-12-10, owner away until noon. Interim, not final: open decision 1
in `product/open-decisions-2026-12-10.md` stays the owner's (see "Still open" below).

## Why

`decision-bar-clears-system-gestures.md` made the whole width from the bubble's top down to the pill the bar's,
so a thumb can start a bar swipe anywhere clear of Android's bottom-edge gestures. The page draws under that band
(about 40 dp above the pill), so a site's fixed bottom nav, a chat input or an "Add to cart" bar there could not be
tapped, and tapping a page input there opened Bone's search. QA saw it daily (`.tmp/qa1/findings.md` 6, 20).

## What changed [read in source: `BoneBubble.BandWatch`]

- A touch in the band **beside** the bubble (bar shown, not searching) is no longer the bubble's: `BoneBubble`
  returns false on the down, so it goes to the page as any page touch does. Before that it arms a
  `TouchEventObserver` on upstream's `CompositorViewHolder` (`addTouchEventObserver`, an existing upstream entry
  point, no patch).
- The observer watches the sequence from the page's parent, the way an Android `ViewGroup` intercepts: once the
  finger moves past the touch slop (`ViewConfiguration.getScaledTouchSlop`, 8 dp) **sideways or upward**,
  `onInterceptTouchEvent` returns true, the framework sends the page `ACTION_CANCEL`, and the rest of the gesture
  drives the bar's own swipe handler (tab switch, past-the-last-tab search, card switcher) through a
  `SwipeGestureListener` fed the stored down and the current move. **Downward** drags and a second finger stay the
  page's: the page scrolls (or zooms). Choice and why: up and sideways are the bar's two gestures from the band;
  down has no bar meaning there except upstream's "swipe down hides the bar", which is still on the pill itself, and
  a finger moving down from near the bottom is someone scrolling the page back.
- The observer is registered only for the one armed sequence (by down time) and removed at its end. Registering it
  sets `mayInterceptTouchSequenceInWebContents`, so on Android 16+ (InputOnViz on by default) that sequence is not
  transferred to Viz, where Java could not intercept it any more; other page touches keep the Viz path.
- A tap on the bubble itself still opens search; long press its menu. The collapsed bar is unchanged (bubble only,
  taps beside it were already the page's).

## Seen on emulator-5554 (dev-x64, 2026-12-10, `.tmp/qa2/`; page `www/band.html`, `band2.html`, events in `events.log`)

- Bar shown, taps in the band (screen y 2095, beside the bubble): a link (`click`), a button (`click`) and a text
  input (`focus`, page keyboard, Bone search did not open) all reach the page.
- Bar collapsed: link and input under the old band reach the page (`36`).
- Slow sideways swipe starting on a page button (down, 0.6 s hold, ~1 s drag): the tab switches with the bar held
  still; the button gets `pointerdown` and no `click` (`32-33.jpg`).
- Swipe up starting beside the bubble: the page follows the finger into the card switcher (`53-54.jpg`).
- Downward drag from the band scrolls the page (page got `pointercancel` from its own scroll start, scrollY 688 →
  610).
- Dragging sideways past the last tab from the band opens search, as from the pill.
- Re-checked on the last build of the day (switcher colour work on top): band taps on link and input, shown and
  collapsed; button tap; slow sideways swipe from a button switches tabs with `pointercancel` and no `click`.
- Owner screenshots (`.tmp/qa2/owner/`, bar shown and collapsed each): `nav5-*` (five-item bottom nav: Search,
  Inbox, Profile beside the bubble work, the centre "Post" is under it), `chat-*` (message input: the left part
  focuses it, the bubble covers its middle when the bar is collapsed), `cart-*` ("Add to cart": the right half
  works, the bubble covers the left of the label).

## Still open (the owner's)

- The bubble itself still covers the middle of whatever the page puts at its bottom edge (centre nav item, the
  middle of an "Add to cart" button): taps there open search. Screenshots for the owner: `.tmp/qa2/owner/`.
- Alternative the owner may prefer: end the page above the bubble (count the band in the bottom-controls height),
  ~52 dp less page while the bar shows, the bar then reads as two rows. Not done.
- A slow page gesture that starts sideways in the band (a carousel at the very bottom of a page) is the bar's.
