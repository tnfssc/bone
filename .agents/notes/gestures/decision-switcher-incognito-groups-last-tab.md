---
name: Switcher shows incognito and grouped tabs flat; closing the last tab opens search
description: Owner-reversible choices in Bone's card switcher for incognito tabs, tab groups and closing the last card, and why
---

Decided 2026-12-10 while replacing the Hub (`card-switcher-compositor-layout.md`). The owner can reverse each.

- **One row: regular tabs, then incognito tabs.** Incognito cards say "Incognito" in the domain line. With the Hub gone
  there is no other way back from incognito to regular tabs, so a current-model-only row would trap the user in
  incognito until they closed every incognito tab. Opening a card of the other kind switches the tab model (read in
  source: `TabModel.setIndex` on an inactive model calls `selectModel`). Arc Android also shows incognito tabs in its
  switcher (`arc-android-teardown.md`). Reverse: filter `syncCards()` to `getCurrentModel()`.
- **Tab groups ignored, tabs flat in model order.** Every tab of a group is its own card; nothing is ungrouped or
  lost, and upstream's group UI elsewhere is untouched. Bone wants few features.
- **Closing the last card opens the empty state with search over it** (updated 2026-12-10 by the bar rebuild,
  `decision-empty-state-is-dressed-ntp.md`): "No open tabs" with the search box open, the closed tab undoable.
  Undo now closes the empty state, so it no longer stays beside the restored tab.
- **Header text "N tabs" and "Incognito" are English literals**, not translated strings: upstream's matching plural
  (`IDS_INSTANCE_SWITCHER_TAB_COUNT_NONZERO`) is an ICU message, not an Android plural.
