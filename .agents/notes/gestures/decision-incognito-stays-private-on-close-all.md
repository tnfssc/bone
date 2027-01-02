---
name: Closing all incognito tabs stays in incognito; empty Recent Tabs is openable
description: Why closing the last incognito tab creates/selects an incognito empty-state tab before closeTabs (preventing Chromium's selectModel(false)) and why bottom-bar swipe-up opens Recent Tabs with 0 open tabs
---

Decided 2027-01-01. Code: `BoneBrowser.java`, `BoneSwitcherLayout.java`, `BoneSearchController.java`.

## 1. Closing all incognito tabs keeps the user in Incognito
- **Root cause (verified in upstream Chromium `NextTabSelectionUtil.java:124` and `TabCollectionTabModelImpl.java:2385-2425`):**
  When closing the last tab in an active incognito `TabModel` without a `recommendedNextTab` in that model, `NextTabSelectionUtil.getNextTabIfClosed` returns the active regular tab (or `null`, for which `nextIsIncognito` is `false`), and `TabCollectionTabModelImpl.removeTabsAndSelectNext` calls `selectModel(false)`. In addition, `BoneBrowser.openEmptyState(sel)` unconditionally switched to `selectModel(false)` and `BoneBrowser.onShortcutCloseTab` explicitly called `sel.selectModel(false)` when regular tabs existed.
- **Fix:**
  - `BoneBrowser.openEmptyState(sel, boolean incognito)` creates or reuses a `BoneEmptyTabPage` (`chrome-native://newtab/`) in the requested model (normal or incognito) and returns it.
  - Before closing the last real incognito tab (`BoneSwitcherLayout.closeTab`, `BoneBrowser.onShortcutCloseTab`), Bone calls `BoneBrowser.openEmptyState(sel, true)` and passes the returned empty-state tab via `TabClosureParams.Builder.recommendedNextTab(...)`. Chromium selects that incognito empty-state tab and never calls `selectModel(false)` (and avoids creating a tab on a shutting-down OTR profile under `ProfileDestroyer`).
  - Inside `BoneSwitcherLayout`, closing the last incognito card while normal tabs exist keeps the switcher open on the `Private` bucket (`"No private tabs"`) with the incognito empty-state tab backing `currentTab()`, so pressing Back or swiping down returns to `"Private browsing"` instead of jumping to a normal tab. Direct close (long-swipe-up from the bottom bar) or closing the only open tab exits straight to `"Private browsing"`.
  - When the user later switches back to the regular model (`sel.getCurrentTabModelSupplier()` emits the regular model, and at startup in `settleStartup`), `BoneBrowser.cleanupUnusedIncognitoEmptyState` closes any empty-state-only incognito tab (`countRealTabs(inc) == 0`) so `IncognitoTabModelImpl.destroyIncognitoIfNecessary()` destroys the OTR profile cleanly.

## 2. Swipe up from bottom bar opens Recent Tabs with 0 open tabs
- Removed the `!hasRealTabs()` blocks in `BoneSwitcherLayout.wrapSwipeHandler`, `barStart`, `interceptShowLayout`, `show`, `syncCards`, and `BoneBrowser.toggleSwitcher`.
- `BoneSwitcherLayout` no longer calls `openEmptyStateOnce()` inside `show()` or `syncCards()`, preventing the re-entrancy white screen from `finding-switcher-empty-reentrancy-and-first-swipe.md`.
- Cancelling a swipe-up, swiping down on an empty switcher canvas, or pressing Back smoothly springs `mSw` back to `0` and returns cleanly to the existing `BoneEmptyTabPage` (regular or incognito) without forcing Search open or switching models.
