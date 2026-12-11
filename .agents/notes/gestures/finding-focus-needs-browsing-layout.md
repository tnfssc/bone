---
name: Omnibox focus must wait for the browsing layout; switcher hide could stick
description: A focus taken while ToolbarSwipeLayout or the card switcher is active is dropped, so BoneBrowser defers search until BROWSING finishes showing; and BoneSwitcherLayout never finished hiding when something else closed it
---

Seen on emulator-5554 2026-12-10.

- Dragging the bar past the last tab focused the omnibox from `ToolbarSwipeLayout.swipeFinished()`; the keyboard
  flashed and the focus was gone once the swipe layout handed back to the page. `BoneBrowser.openSearch()` now waits
  for `onFinishedShowing(BROWSING)` when another layout is active (and from the card switcher asks for BROWSING
  first). Seen working: past-last swipe → search (`.tmp/shots/bar4/6-pastlast.png`).
- `BoneSwitcherLayout` hidden from outside ("+" in the switcher, menu items) stayed the active layout forever:
  `LayoutManagerImpl.onUpdate` decides "animations complete" before the layout's own update steps the springs, and
  the switcher stopped requesting frames once they settled, so `doneHiding()` never ran (logged layout=16 after the
  page was back). Fix: keep requesting updates while starting to hide.
