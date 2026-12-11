---
name: Empty state is the NTP dressed as "No open tabs"; the NTP is never a destination
description: Why closing the last tab shows a stripped new tab page with search open over it, how every upstream "new tab page" entry is turned into search, and the history/undo cleanup
---

Decided 2026-12-10. Code: `BoneBrowser` (`openEmptyState`, `isEmptyState`, `searchInsteadOfNtp`,
`dropEmptyStateEntry`, `closeEmptyStates`), `BoneBar.dressNtp`, hook in `ChromeTabCreator.launchNtp`.

- **Empty state = a tab on `chrome-native://newtab/`** whose NTP view is dressed by `BoneBar.dressNtp()` (from
  `NewTabPageCoordinator`): every child hidden, one centred "No open tabs" line. Zero real tabs is not possible
  without a tab-less omnibox (`decision-plus-search-new-tab-on-submit.md`). Upstream focuses search on a freshly
  added NTP (AndroidOmniboxFocusedNewTabPage), which gives "search box over the empty state" for free.
- **NTP is never a destination:** `ChromeTabCreator.launchNtp()` (menu New tab, Ctrl+T, ...) calls
  `BoneBrowser.searchInsteadOfNtp()` first; with a regular tab to search from it opens "+" search instead. It falls
  through to upstream (which then shows the empty state) when there are no regular tabs, at startup, and for
  incognito (Menu > New incognito tab still makes an incognito NTP; not chased, part of the separate NTP audit).
  Bone creates the empty state with `launchUrl(newtab, FROM_CHROME_UI)`, which bypasses the hook.
- Submitting from the empty state loads into that tab; once a page commits, the NTP entry is removed from history so
  back never returns to "No open tabs". Undoing the last-tab close closes the empty state (no undo for it), fixing
  the switcher agent's "empty tab stays beside the restored one".
- Count: the bar and switcher header skip the empty-state tab ("See 0 tabs" over "No open tabs") and recount
  after each committed navigation, so a search from the empty state turns it into 1 [seen on emulator 2026-12-10].
- Tabs that arrive from outside (a link from another app, launcher "New tab" shortcut, a restored session):
  `BoneBrowser.settleAddedTab` runs after the new tab is selected (upstream calls `didAddTab` before selecting it).
  A real page closes any empty state; an NTP added while real tabs exist is closed again (no undo, next tab = the
  one the user was on) and "+" search opens instead; the shortcut's NTP when it is the only tab opens search over
  the empty state. Each tab is judged once tab restore is done (`TabModelUtils.runOnTabStateInitialized`): at a
  cold start the intent's tab comes before the restored ones. `settleStartup` then closes any empty state left
  beside real tabs and opens search when one was showing; upstream's cold-start shortcut path left one without a
  `didAddTab` this code acted on [seen: "No open tabs" beside 39 tabs before, search over the last page after].
  Link from another app on a fresh profile: 1 tab, no blank card [seen]. `TabClosureParams` for a
  single tab asserts if `saveToTabRestoreService` is set [seen: crash, fixed]; `recommendedNextTab` is SINGLE-only
  [read].

- Dressing happens only where Bone's bar is installed (`BoneBar.isInstalledIn`); tablets and other activities get
  upstream's NTP (second review §7, `decision-hooks-inert-without-bar.md`). The switcher also opens the empty state
  when the last tab is closed from outside it (`finding-switcher-external-last-close.md`).
