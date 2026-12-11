---
name: Switcher tracks the card to open by tab id and keeps upstream's Hub out while closing
description: Why BoneSwitcherLayout remembers the tab to open by id, flushes flying cards before selecting, and swallows LayoutManagerChrome's Hub request during its own closes
---

Decided 2026-12-10 for Gemini review items 1, 2 and 10. Code: `src/android/java/src/org/chromium/bone/BoneSwitcherLayout.java`.

- **Open target is a tab id (`mOpenTabId`), not a card index.** A card flicked up is removed from the list while its
  fly-away animation runs, which shifted indexes under a tap that came in during it: the wrong tab opened (item 2,
  reproduced on emulator before the fix). `syncCards` retargets `mPos` to the id's index after every list change;
  `openableNear` skips cards that are closing; `finishToPage` first flushes closing cards through `removeCard`, then
  selects the id. Seen on emulator after: flick the middle card, tap either neighbour at once, the tapped one opens.
- **Upstream's Hub request is swallowed while Bone closes a tab.** Closing the last tab of the current model makes
  `LayoutManagerChrome.tabClosed` → `shouldShowHubOnTabClosed` → `showLayout(HUB)`; Bone's switcher intercepts it.
  While `mClosingTab` is set (around Bone's own `closeTabs`) or the selector has no current tab, the intercept returns
  true and does nothing; Bone's empty-state logic decides. Before: flicking the last regular card with an incognito tab
  open dropped the user into the incognito page (item 1, reproduced). After (seen): "No open tabs" with Undo.
- **Flying cards are closed in `doneHiding` and `setIsActive(false)`**, so leaving mid-flick commits the close rather
  than leaving a half-removed card for next time.
- **Frame clock is `System.nanoTime()`** (was `SystemClock.uptimeMillis` deltas, coarse at 120 Hz). Visible thumbnail
  ids go to `TabContentManager` only when they change (`switcher-thumbnail-cache.md`).
- **One pointer drives a gesture.** CardFilter keeps the down pointer's id; a second finger is ignored and lifting the
  driving finger ends the gesture. Not exercisable on the emulator (no two-finger input through adb).
