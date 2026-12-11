---
name: Dark/light switch crashed Bone through a stale tab-count update
description: Activity recreation destroyed ToolbarManager's OverridableTabCount while BoneBrowser's tab-count observers still posted into it; fixed by guarding and removing observers on destroy
---

Seen on emulator 2026-12-10 (reproduced twice, fixed, re-checked twice).

- System dark/light switch recreates `ChromeTabbedActivity`. The tab models outlive it; `BoneBrowser.countAllTabs`
  had added a callback to each model's `getTabCountSupplier()` and never removed it. The next count change called
  `setTabCount` → `OverridableTabCount.get()` on the destroyed object → NPE (null Integer unboxed).
- Fix: `countAllTabs` registers a `DestroyObserver` that removes the callbacks; `setTabCount` returns when the
  activity is finishing or destroyed.
- Lesson for any `//bone` observer on a tab model: models are app-scoped, the activity is not; unregister on
  activity destroy.
