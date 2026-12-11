# Settings layout jump fix & opt-in Darken websites (2026-12-11)

## 1. Settings visibly moving on open and every submenu transition

**Observed (verified on device and 20 fps emulator capture):**
- Opening Settings painted `MainSettings` without `"Search settings"`, then shoved the entire list down 64 dp once `SettingsSearchCoordinator.initializeMultiColumnSearchUi()`'s `mHandler.post(...)` set `search_box` visible (`SettingsSearchCoordinator.java:630-638`).
- Opening any submenu (`Appearance`, `Privacy`, `Site settings`, etc.) kept `"Search settings"` in the shared `AppBarLayout` during the slide-in, then `SlidingPaneLayout.onPanelOpened` ran `TransitionManager.beginDelayedTransition(parentView, ChangeBounds)` + `searchBox.setVisibility(GONE)`, visibly snapping the entire submenu up 64 dp after it arrived (and vice versa on Back).
- Pruned submenus also ran `RecyclerView`'s `DefaultItemAnimator` when `BoneSettings.prune()` hid rows.

**Fix (zero upstream patches):**
- Enabled `ChromeFeatureList.SETTINGS_SEARCH_COLLAPSIBLE_SEARCH_BOX` in `BoneDefaults.java`, moving `"Search settings"` into `MainSettings`'s own `RecyclerView` header (`usesListSearchHeader() == true`) so the shared `AppBarLayout` search box stays permanently `GONE` with zero `ChangeBounds` jumps across submenus.
- Set `list.setItemAnimator(null)` on pruned settings submenus in `BoneSettings.pruneOnRebuild()` (matching `MainSettings.java:263`).

## 2. Dark theme for websites opt-in (OFF by default)

**Cause:** `BoneDefaults.java` enabled `ChromeFeatureList.DARKEN_WEBSITES_CHECKBOX_IN_THEMES_SETTING` without overriding `opt_out`. Upstream's `kDarkenWebsitesCheckboxOptOut` defaults to `true` (`components/content_settings/core/common/features.cc:16-17`), which registers `AUTO_DARK_WEB_CONTENT` as `CONTENT_SETTING_ALLOW` (forcing dark mode on websites by default and showing the `"Dark theme for sites is on in Bone"` banner).

**Fix:**
- Set `value("opt_out", false)` on `DARKEN_WEBSITES_CHECKBOX_IN_THEMES_SETTING` in `BoneDefaults.java` so `AUTO_DARK_WEB_CONTENT` defaults to `CONTENT_SETTING_BLOCK` (websites keep their own theme until the user opts in via Settings → Appearance → Theme → Darken websites).
- Disabled `IPH_AutoDarkUserEducationMessage` and `IPH_AutoDarkUserEducationMessageOptIn` in `BoneDefaults.DISABLED_FEATURES` so no auto-dark promo banner interrupts browsing.
