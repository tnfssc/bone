---
name: Bar stays still on tab swipe and clears the system gesture strip
description: Owner feedback from the real phone (2026-12-10) that the bar slid with tab swipes and clashed with home/app-switch gestures; what Bone changed (pinned toolbar overlay, inset-based lift, 56dp pill, full-width touch band) and the measured gesture boundaries before and after
---

**Owner, 2026-12-10, on a real phone** (first build on their device): "it feels fine, but i didnt expect the bottom bar
to slide across when switching tabs. also it prolly needs to be bigger or smth bcz its interfering with my home
gestures which also switch apps when swiping at the bottom of screen".

## What changed

- **Bar stays put during a sideways tab swipe** [device]. Upstream's ToolbarSwipeLayout draws one toolbar copy per
  sliding page (`TopToolbarOverlayCoordinator.setXOffset`) [read]. `BoneToolbarSwipe.pinToolbar()` (one hook call
  after upstream places both) keeps the from-tab's copy at x 0 and hides the other. Bone's bar texture has no
  address in it, so both copies were the same picture. The bubble is its own view and never moved, but it used to
  fade out mid-swipe: `hasPage()` read the activity tab, null during a swipe; it now reads the selected tab, so the
  bubble stays and only its label changes once the tab does. Evidence: `.tmp/barfix/f12.png` (finger held
  mid-swipe, then released), `e1-swipe.mp4` / `e1-sheet.png` (before the bubble fix).
- **Lift from the real insets, not a constant** (`BoneBar.gestureLift`). Toolbar = 4dp + 56dp pill + lift, with lift =
  `mandatorySystemGestures.bottom − navigationBars.bottom + 8dp` when the first is larger, else 0 (three-button nav:
  no lift). Emulator (Pixel image, gesture nav, 420dpi): mandatory 84px (32dp), nav bar 63px (24dp), so lift
  = 8dp + 8dp = 16dp, toolbar 76dp (was 56dp). The page loses 20dp. The lift is the toolbar's bottom padding so it
  survives upstream's WRAP_CONTENT while typing; the fixed height goes through `BoneBar.toolbarHeight()` from
  ToolbarPhone's two height resets.
- **Bigger target**: pill 46dp → 56dp (prototype's `.bar`), buttons 56 → 60dp wide and full pill height (upstream's
  tab and menu buttons too), "+" 52×36 → 56×40.
- **Touch band like the prototype's bar zone**: with the bar shown, a swipe anywhere across the width from the
  bubble's top down to the pill is the bar's, so swipes there switch tabs / open the switcher. Since 2026-12-10
  (later the same day) a tap beside the bubble goes to the page: the band is shared through an intercept
  (`decision-band-taps-reach-page.md`); before that it did nothing. Collapsed bar: bubble only, as before, and the
  collapsed bubble now rests 8dp above the gesture strip, not above the nav bar.

## Gotcha

Setting the toolbar's height from a layout listener made it flip 56dp ↔ 76dp on every search close (upstream resets to
its resource on focus change); the resize mid-layout tripped `UrlBar.layout()`'s assert and crashed the dcheck build
[device]. Fixed by hooking the reset itself (`toolbarHeight`), so the height never changes.

## Measured (emulator-5554, `adb input swipe`, 250→850 px sideways and 700 px up at each y; screen 2400 px tall)

Script `.tmp/cleanup1/gz/probe.sh`, results `before.tsv` / `after.tsv` there.

- System takes both sideways (quick switch) and upward (home) swipes from y ≥ 2316; Bone gets them at y ≤ 2312 (after;
  before, at coarser steps: system ≥ 2320, Bone ≤ 2310): exactly the reported mandatory gesture inset top (2316). The boundary is the system's; Bone can't move
  it, only keep its target away from it.
- Before: pill 2203–2324 px, so its bottom 8px (3dp) were inside the system's strip; a thumb aiming at the pill's lower
  half was a coin toss. Sideways at bubble height but beside the bubble went to the page (history back), not tabs.
- After: pill 2148–2295 px; its bottom is 21px (8dp) clear of the strip, pill centre 95px (36dp) above it. Bone gets
  sideways and upward swipes from 2040 (bubble top) to 2312, including beside the bubble; 2020 goes to the page.
- Smallest lift: 8dp (mandatory − nav) only puts the pill's edge on the boundary, with no room for a thumb's contact
  centre landing low. The extra 8dp margin is a judgement for fingers, not something `input swipe` can measure; with
  the 56dp pill it leaves the whole pill and 8dp under it Bone's. Owner to judge on the phone.

## Follow-up from the phone (`x9-pro`, 2026-12-10 afternoon)

Owner reported on the first ARM64 release APK:
1. **Menu icon shifting left/right when dragging to switch tabs:** confirmed in `f12.png` (measured 16 px shift at 1080px width) and `MenuButton.java:131-135`. `BoneBar.install()` widened `MenuButton` (`menu_button_wrapper`) to `60dp` while leaving its child `mMenuImageButton` at 48dp centered inside (`getLeft() = 6dp`) with `paddingEnd`. `MenuButton.updateImageResources()` sets compositor-overlay bounds to `(paddingLeft, paddingTop, child.width - paddingRight, child.height - paddingBottom)` without adding `child.getLeft()/Top()`, so the three-dots icon jumped ~6dp left whenever the compositor texture replaced the live view (tab swipe / scroll) and back right when released. Fixed in `BoneBar.install()` (no upstream patch) by sizing `menu`'s children to `MATCH_PARENT x MATCH_PARENT` (`Gravity.CENTER`), clearing padding, and applying `selectableItemBackgroundBorderless`.
2. **Still catching the home gesture & bar needed to be slightly larger/higher:** on OEM Android 15+ builds, `mandatorySystemGestures.bottom` can equal `navigationBars.bottom` (or `nav` can be 0 when the gesture pill is hidden), which tripped `if (gestures <= nav) return 0` and gave **0dp** lift. Fixed `BoneBar.gestureLift()` and `BoneBubble.bottomInset()` to detect gesture nav via `gestures > nav || systemGestures.left > 0 || systemGestures.right > 0`, raised `GESTURE_MARGIN_DP` 8 → 16dp, and raised `PILL_DP` 56 → 60dp.
3. **`+ Search` edge hint:** replaced the 1-frame scale/alpha snap on arm/disarm in `BoneToolbarSwipe.updateNewTabHint()` with continuous scale + a 120ms animation on threshold cross.
