---
name: Switcher opens the empty state when the last tab goes away under it
description: Second review C2/C3 — closing the last tab from outside the switcher (notification, menu, flying card) left an empty switcher with no way out; now every path that ends with zero cards opens the empty state once
---

Seen before the fix (emulator, 2026-12-10): with the switcher open, closing the only tab from elsewhere left a blank
switcher; the bar's "+" did nothing useful (`.tmp/review2-java/shots/c2-5..7`).

`BoneSwitcherLayout` now calls `openEmptyStateOnce()` from every place that can end with zero cards: `show()` with
no tabs, `syncCards` while active (not during Bone's own close, which opens it itself), `finishToPage` with no card,
and `closeFlyingCards` when the card being flung is the last open tab. `mEmptyStateAsked` (reset in `show`) stops two
paths opening two NTPs; it waits for `isTabStateInitialized()`.

C3 (closing a card while another close animates opening two empty states) didn't reproduce: `doneHiding` waits for
flying cards (`isRunningAnimations` includes card springs), so only the last flung card opens it. The once-guard covers
it anyway.
