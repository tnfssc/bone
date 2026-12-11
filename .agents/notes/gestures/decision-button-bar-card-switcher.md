---
name: Button bar, address bubble and card switcher
description: Owner's 2026-12-10 direction for the bottom bar and tab switcher after rejecting the first phone build
---

Owner tried the first arm64 build (one-row bottom bar with a wide address pill, Chrome's stock tab grid) and
rejected the tab switcher: not reachable by thumb, looks and feels like Chrome, gestures wrong. Their direction,
in their words where it matters:

- The URL matters little: "a tiny bubble", tappable to expand "into a proper text box", possibly a command bar.
- The bottom row should hold "useful buttons" instead: tabs and new tab named explicitly.
- Swiping up from the bottom bar opens tabs "just like recent apps in iPhone": scroll left and right, push a card
  up to close it. Push down does "something else" (owner did not say what).
- No overview of every tab: "I don't have to look at every single tab", and "most of the time I'm only gonna have a
  single tab anyway". So the one-tab case must look right, and a grid is not the default.

Second round, same day, after seeing the reworked prototype (which had back, tabs, new tab, share, menu):

- "we dont need a back btn. we need a reload/forward button". Back stays a left-edge swipe.
- "no need for a share. prolly need a qr scan btn instead". Share lives in the menu.
- "the plus shud just open the search. not actually open a new tab. theres no need for a new tab page."

So the bar is: reload/forward, tabs, +, QR scan, menu.

My interpretation, not the owner's words:
- "reload/forward" is one slot: reload normally, forward while the tab has forward history (pull-to-refresh still
  reloads then). The owner wrote it in the singular and there are five slots; two separate buttons is the other
  reading.
- `+` opens the search box over whatever is on screen; submitting creates the tab with its page, cancelling changes
  nothing. The address bubble opens the same box for the current tab. Swiping past the last tab does what `+` does.
- With no tabs left there is nothing to show, so closing the last tab goes straight to the search box over an empty
  "No open tabs" screen. This is an empty state, not a start page: no shortcuts, no feed.
- Push down on a card opens it (the natural opposite of dismiss). The bubble shows the bare domain.

Consequence for Chromium: Chrome's grid tab switcher (hub) is replaced, not restyled, and the wide address pill
built in bar rounds 1-3 (`bottom-bar-status.md`) is superseded by buttons plus bubble. Nothing is built in Chromium
until the owner has judged the prototype.
