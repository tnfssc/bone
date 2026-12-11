---
name: Gesture prototype
description: What design/prototype/gestures.html is, the interaction choices it encodes, and how to test it headless
---

`design/prototype/gestures.html` is a self-contained, interactive HTML mock of Bone's gesture model, built
2026-12-09 so the owner can judge feel before any Chromium code exists. It is the reference for motion until a
device build replaces it. Reworked 2026-12-10 after the owner rejected the first phone build's bar and tab switcher
(see `decision-button-bar-card-switcher.md`); their verdict on the rework is pending.

Choices it encodes (proposals, not yet approved):
- Bottom bar is five buttons: reload (forward while there is forward history), tab count, `+` (accent, centre),
  QR scan, menu. The address is a small bubble floating above the bar showing only the domain.
- Tap the bubble: it grows into the search box above the keyboard, the bar drops away, suggestions stack upward with
  the best one nearest the thumb; the result loads in this tab. `+` opens the same box but the result opens in a new
  tab, created on submit. There is no new-tab page; with no tabs left the search box opens over an empty screen.
- Scroll down: the bar leaves, the bubble stays at the bottom edge. Scroll up or tap returns the bar.
- Bar sideways switches tabs with the page following the finger. Dragging past the last tab does what `+` does.
- Bar up (or the tab-count button) opens the tab switcher. Default is "Cards": the same strip zoomed out, like the
  iPhone app switcher. Scroll sideways, push a card up to close, push it down or tap to open. "Grid" and "List" are
  alternatives kept for comparison (slide a cell sideways to close); both anchor to the bottom so the newest tabs
  sit by the thumb.
- Back is a swipe from the left edge only, with the previous page underneath. Not swipe-anywhere: that was Arc's
  most-reported misfire (see `arc-baseline.md`).
- Pull down at the top refreshes on release; letting go early cancels.
- All motion is spring-driven from release velocity and can be caught mid-flight.

Testing: `gestures.html#sim=<steps>` runs named gesture steps on a fake clock and leaves one still frame, e.g.
`#sim=tab,link,backhalf`. Step names are in the `steps` table near the end of the file; a failing step writes
`SIM ERROR` into the caption. `#autoplay` starts the demo. Headless Chrome hung on this machine from 2026-12-10, so
stills are taken with the T3 `html_preview` tool instead: it ignores the URL hash, so copy the file to
`.tmp/proto-sim/<name>.html` with the `const sim = ...` line replaced by the step list.

`design/prototype/bottom-ui-options.html` (2026-12-10) is a separate animated prototype for how the bar and bubble
live with a site's own bottom UI (open decisions 1 and 2); same springs and `#sim=` hook, see
[prototype-bottom-ui-options.md](prototype-bottom-ui-options.md).
