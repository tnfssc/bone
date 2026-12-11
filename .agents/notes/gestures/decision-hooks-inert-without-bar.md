---
name: Bone's hooks do nothing where Bone's bar isn't installed
description: Tablets and Custom Tabs run the same patched upstream files; every hook into //bone checks BoneBar.isInstalledIn(context) so those surfaces keep upstream behaviour (second review §7)
---

Read in source: `DeviceClassManager.enableToolbarSwipe()` is true on tablets too, so `ToolbarSwipeLayout`'s hooks run
there; `TabbedAppMenuPropertiesDelegate` serves tablets; the menu button touch hook and NTP dressing run in any
activity. Bone's bar is only installed by `BoneBrowser` in phone tabbed mode.

So each hook asks `BoneBar.isInstalledIn(context)` (activity from context, then the bar registry):
- `BoneToolbarSwipe.pinToolbar` and the "+ Search" hint: no-op / progress 0 without the bar.
- `BoneAppMenu.filter(menu, context)`: rows that only make sense with Bone's bar (new tab, new window, groups, the
  icon row) are hidden only with the bar; the always-hidden rows (help, report issue, translate, …) stay hidden
  everywhere.
- `BoneBar.dressNtp`: tablets get upstream's NTP, not Bone's empty state.
- `BoneBar` menu touch: a touch that didn't start on Bone's bar goes straight to upstream's listener (Custom Tab menu
  opens on tap as upstream).

The patches themselves are unchanged in length; only Bone's calls gained an argument. Native hooks (location bar
domain-only, `src/browser/`) are the native side's.
