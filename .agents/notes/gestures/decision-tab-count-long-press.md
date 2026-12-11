---
name: Tab-count long press offers only Close tab and New Incognito tab
description: Bone replaces upstream's tab-switcher long-press menu with two items, dispatched through the activity's menu handling, and the BasicListMenu click gotcha
---

Decided 2026-12-10 (owner leftover). Code: `BoneBrowser.bindTabSwitcherMenu`, bound after native init.

- Upstream's menu (`TabSwitcherActionMenuCoordinator`) also offers New tab ("+" already does that, as a search) and
  tab-group items (Bone's switcher shows tabs flat, `decision-switcher-incognito-groups-last-tab.md`). Bone sets its
  own long-click listener on the `ListMenuButton` instead of patching upstream's coordinator; items dispatch through
  `ChromeActivity.onOptionsItemSelected(id, null)`, the same path upstream uses. New Incognito tab is disabled when
  policy disables incognito.
- **Gotcha (read in source and seen on emulator):** `BasicListMenu` always hands its adapter a delegate of its own, so
  a `ListItemBuilder.withClickListener` listener never runs when the menu is built with a null delegate; the menu just
  closes. Bone passes `BoneBrowser::runItem`, which runs the item's `CLICK_LISTENER`. Same for the bubble's menu.
