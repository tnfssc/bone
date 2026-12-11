---
name: "+" searches first and makes the tab on submit
description: How "+" (and the bar dragged past the last tab, and Menu > New tab) opens search in the current tab's omnibox and routes the result to a new tab at dispatch, and why there is no tab-less omnibox
---

Decided 2026-12-10. Code: `BoneOmnibox.java` (compiled into `//chrome/browser/ui/android/omnibox:java`),
`BoneBrowser.openSearch()`.

- Read in source: the omnibox already knows "open in new tab": `OmniboxLoadUrlParams.openInNewTab`, honoured in
  `LocationBarMediator` via `tabModelSelector.openNewTab(..., FROM_OMNIBOX, parent, incognito)`. Bone sets a flag
  when the search opens in "+" mode and `LocationBarNavigator.loadUrl` (one hook line) rebuilds the params with
  `setOpenInNewTab(true)`. Cancel leaves everything as it was; no tab exists until submit. Seen: typed example.com →
  tab count 16→17.
- **No tab-less omnibox.** Autocomplete needs the current Tab (`FuseboxSessionState` lives on the Tab; null tab →
  no suggestions), so a search box with zero tabs would be a large patch. With no tabs Bone shows the empty state
  instead (`decision-empty-state-is-dressed-ntp.md`), and "+" there loads into that tab.
- The focus must wait for the browsing layout: a focus taken while the sideways-swipe layout or the card switcher is
  still active is dropped when it hands back (`finding-focus-needs-browsing-layout.md`).
- In "+" mode upstream still shows the current page's row (title, share/copy/edit) above the field; prototype shows
  none. Left as is.
