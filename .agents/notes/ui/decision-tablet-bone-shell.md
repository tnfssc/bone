---
name: Bone floating shell on tablets (sw600dp+)
description: Enabled Bone's floating dock, 3D card switcher, Control Center, and Search on tablets via 7 XML resource patches and 540dp centered max-width chrome
---

## Decision (2026-12-26)

Tablets (`sw >= 600dp`, e.g. Huawei MatePad 11.5 S 2026) previously fell back to Chromium's stock `ToolbarTablet` + top tab strip because Bone hooks `ToolbarPhone` and `BoneSwitcherLayout`/`BoneEmptyTabPage` opted out on tablets.

## How it works

1. **7 tiny upstream XML resource patches (0 Java upstream patches, 0 C++ rebuilds):**
   - `ui/android/java/res/values-sw600dp/values.xml` & `values-sw1200dp/values.xml`: `min_screen_width_bucket` → `1` so every Chromium component consistently uses the phone chrome pipeline (`ToolbarPhone`, `LocationBarPhone`, `LayoutManagerChromePhone`, `ToolbarPositionController`, `BoneBrowser`, `BoneSwitcherLayout`, `BoneEmptyTabPage`, `BoneToast`) without risking `ToolbarTablet` casts or null `StripLayoutHelperManager`.
   - `chrome/browser/ui/android/toolbar/java/res/values-sw600dp/dimens.xml`: `tab_strip_height` & `tab_strip_reserved_top_padding` → `0dp`.
   - `chrome/android/java/res/values-sw600dp/dimens.xml`: `control_container_height` → `@dimen/default_action_bar_height`.
   - `chrome/android/java/res/values-sw600dp/styles.xml`: removed opaque `statusBarColor` override from `Theme.Chromium.TabbedMode` for edge-to-edge transparency matching phones.
   - `chrome/browser/ui/android/omnibox/java/res/layout-sw600dp/location_bar.xml`: match phone `layout/location_bar.xml` (adds `@layout/omnibox_back_button` and `optional_button_location_bar_stub`, while keeping the `GONE` `suggestions_container_placeholder` `ViewStub` so `LocationBarMediator` still compiles). Without this, Android's resource loader selects `layout-sw600dp/location_bar.xml` on tablets even when `min_screen_width_bucket = 1`, leaving `LocationBarPhone.mBackButton == null` and crashing immediately in `LocationBarPhone.setBackButtonVisibility` (`v0.3.7` crash, fixed in `v0.3.8`).
   - `chrome/android/java/res/layout-sw600dp/find_toolbar.xml`: inflate `FindToolbarPhone` instead of `FindToolbarTablet` to match the phone chrome pipeline.
2. **Centered `540dp` wide-screen chrome rail (`BoneBar.MAX_CHROME_WIDTH_DP` / `BoneBar.wideSidePadPx`):**
   - Zero pixel change on phones (`avail <= 540dp`).
   - On tablets (`avail > 540dp`), centers the floating dock (`BoneChromeView`), Control Center / History / Downloads / Settings sheets (`BoneSheetHost`, with crisp left/right hairline borders when centered), 120Hz Search overlay (`BoneSearchController`), Find bar (`BoneFindBar`), and 3D switcher bottom pill + Recently Closed list (`BoneSwitcherLayout`) to a matching `540dp` centered rail, re-centering automatically on rotation.
