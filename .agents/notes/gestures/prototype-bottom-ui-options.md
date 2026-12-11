---
name: Bottom-UI options prototype
description: design/prototype/bottom-ui-options.html, the animated prototype for open decisions 1 and 2 (bar and bubble over a site's own bottom UI); the options it holds, what each costs, and a recommendation awaiting the owner's choice
---

Built 2026-12-10 for the owner, who asked to judge from an animated prototype, not prose. The decision is still
theirs: open decisions 1 and 2 in `product/open-decisions-2026-12-10.md`.

## What it is

`design/prototype/bottom-ui-options.html` is one self-contained file. Three test sites, shaped like the QA pages in
`.tmp/qa2/www`: a five-item bottom nav, a chat input and an "Add to cart" bar. Bone's bar and bubble sit over them.
You scroll with a finger: the bar collapses and comes back. Tapping the site's controls makes them react (nav item
turns blue, input focuses, Send adds a message, Add to cart turns green). When the bubble takes the tap instead,
search opens with the keyboard. You tap once more to close it, as you would on the device.

Choose the site, the "bar up" form and the "scrolled" form with chips above the screen. Today's build is
"Page under" + "Stays", labelled *today*. On a phone the screen fills the viewport, one CSS px per dp. The first
touch requests full screen, so the browser's own bar is not over the fake one. On a desktop it shows a 412×892 dp
phone.

Sizes are real [read in source: `BoneBar` pill 56, row top 4, gesture margin 8, accent `#E8612D`; `BoneBubble` 32 tall, 6 above the pill,
8 above the gesture strip when collapsed, ink `0xE018181B`] [measured from `.tmp/qa2/owner/*.png`, 420 dpi: toolbar
`#faf8fe`, pill `#e7e7f1`, handle `#646366` 108×3 dp at 12 dp from the bottom, toolbar 100 dp with the nav bar; with
the bar collapsed the page draws to the screen bottom, under the handle]. Springs are BoneSpring's (k 230, ζ 0.9).

Touch rules: bubble tap opens search. Today, with the bar shown, a tap beside the bubble goes to the page, while a
sideways or upward swipe there belongs to the bar (the page slides or shrinks as the bar takes it). A swipe that
starts in the bottom 32 dp (mandatory system gesture inset) belongs to Android, and the whole app shrinks or slides as
it does on a home or quick-switch gesture.

## Options and what each costs

Bar up (bar shown):
- **Page under** (today). Nothing is lost, but the bubble covers the centre of the site's bar: the centre nav item,
  the middle of a chat input, the left of "Add to cart".
- **Page ends above**. The bubble gets its own row in the bottom controls, so the page ends 40 dp higher while the
  bar shows: bubble 32 + 6 above the pill + 2. The orchestrating brief said ~52; the build's numbers give 40. The site
  lays its bar out above Bone's, and nothing is covered. The 40 dp come back on collapse.

Scrolled (bar collapsed):
- **Stays** (today, like Arc). The bubble rests 40 dp above the bottom, over the top of the site's bar. A tap there
  opens search instead of the site's control. Chat pages live scrolled to the bottom, so on chat sites this is the
  normal state.
- **Handle**. The bubble shrinks to a 40×6 dp pill. It covers less, and its tap only brings the bar back, so a mistap
  costs little. But the address is gone, and the pill sits right above Android's own handle, so two handles stack.
- **Hides** (Chrome's bottom toolbar). Everything leaves. The page gets the whole screen and nothing is covered. But
  the address and security sign are not visible while reading, and search or tabs need a scroll up first.
- **Lifts** (own idea). The bubble floats 8 dp above the site's bar. Nothing fixed is covered, only scrolling content.
  It needs Bone to find the site's fixed bottom bar, which is not built, and Java cannot run page script outside WebUI
  without a hook [inferred]. In motion it crosses the site's bar when the bar was shown with "Page ends above".
  Sites that hide their own bar on scroll would make it jump.
- **Strip** (own idea, Safari's compact bar). The bottom controls keep 32 dp when they collapse (the system gesture
  inset). The page ends there, and the bubble shrinks into a small domain label above the handle. Nothing is ever
  covered, and the address stays visible. The page loses 32 dp while reading. Taps on the strip open search. Swipes
  there belong to Android, so tab swipes need the bar back first. Upstream already has bottom controls min height
  [read: `BottomControlsStacker` uses `getBottomControlsMinHeight`; not checked whether Bone's toolbar layer can
  declare one], so this may be configuration, not a patch.

## Recommendation (agent's, awaiting the owner's choice)

**Page ends above + Strip.** Bone never covers the site in either state, and the address stays visible. Both halves
plausibly map onto upstream's bottom-controls height and min height, not new touch code. The cost is 40 dp of page
while the bar shows, 32 dp while reading, and no tab swipe on the collapsed strip. Runner-up: **Page ends above +
Stays** (Arc), if the bubble at full size while reading matters more than chat inputs.

## Verified (headless shell, `.tmp/bottomui-proto/`, `shot.sh` + `list.txt`, sheets `sheet-*.png`)

Stills from the `#sim=` hook (e.g. `#sim=chat,above,strip,scroll,tap:c:18`; steps listed in the file):
- every scrolled option on all three sites, both bar-up forms on all three sites, and each option half collapsed;
- taps that reach the page: nav item, chat input, Add to cart, beside the bubble;
- taps the bubble takes (search and keyboard): today, shown and collapsed;
- the handle bringing the bar back;
- a band swipe taken by the bar;
- an upward swipe from the bottom taken by the system.

Headless `chrome-headless-shell` (Playwright's, `~/.cache/ms-playwright`) worked here while a release build ran.
Not judged: feel on a real phone, and full screen on Android.
