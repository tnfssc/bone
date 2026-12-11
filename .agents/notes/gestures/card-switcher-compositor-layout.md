---
name: Card switcher is a compositor Layout that takes every Hub request
description: Why Bone's tab switcher is BoneSwitcherLayout (a //bone compositor Layout with its own native scene layer, new LayoutType BONE_SWITCHER) instead of a restyled Hub or an Android view overlay, what it hooks, and what it costs
---

Decided and built 2026-12-10; supersedes "No finger-following swipe-up" (`swipe-up-not-interactive.md`) and decision
16 in `bottom-bar-status.md`.

## Shape

- `src/android/java/src/org/chromium/bone/BoneSwitcherLayout.java`: a `Layout` (same base as ToolbarSwipeLayout).
  Springs (`BoneSpring`, the prototype's K 230 / damping 0.9), gestures, card geometry, titles. Numbers are the
  prototype's "Cards" variant in prototype px (`u = short side of the screen / 380`, so landscape keeps portrait
  sizes; with width the header and card tops left the screen in landscape [seen on emulator 2026-12-10]).
- `BoneSwitcherSceneLayer` (Java + `src/android/switcher/bone_switcher_scene_layer.cc`): draws N cards, each a
  `cc::slim` layer with scale transform, rounded-corner clip, opacity, a fill colour and upstream's `ContentLayer`
  (live layer for the current tab, cached thumbnail for the rest). Read in source: upstream has no scene layer that
  draws more than two tabs or scales them (`ToolbarSwipeSceneLayer` draws two, unscaled; `TabListSceneLayer` is gone
  in 159), and `cc::slim::Layer` supports `SetTransform` + `SetRoundedCorner` clipping the subtree.
- Titles and the "N tabs" header are plain Android views over the compositor, moved per frame. They can lag the
  cards by a frame while scrolling (views and compositor draw separately); not visible in stills, judge on a device.

## Hooks (all in LayoutManagerChrome unless noted)

- Created in the constructor (`BoneSwitcherLayout.create`, null on tablets so tablets keep the Hub), `init()` in
  `init()`.
- `showLayout()`: a `LayoutType.HUB` request goes to `interceptShowLayout`: shows the switcher, or, when it already
  shows (tab-count button), opens the centred card. `initHubLayout()` is never reached, so the Hub, HubManager and
  its panes are never created on phones.
- `getLayoutForType()`: HUB and BONE_SWITCHER both return the switcher (covers `setNextLayout(getLayoutForType(HUB))`
  in LayoutManagerChromePhone).
- The bar's swipe handler is wrapped (`wrapSwipeHandler`): an upward swipe from the page, and every swipe while the
  switcher shows, go to the switcher; everything else to upstream untouched. The collapsed pill uses the same handler.
- Back: LayoutManagerImpl is the `SCENE_OVERLAY` back handler; `handleBackPress()` and
  `getHandleBackPressChangedSupplier()` are overridden to add the switcher after upstream's scene overlays.
- `LayoutType.java`: new `BONE_SWITCHER = 16`. A new type rather than reporting HUB: about 40 upstream observers act
  on HUB (toolbar goes into tab-switcher mode, ActivityTabProvider drops the current tab, status/nav bar colours,
  Hub-only assumptions in IncognitoTabbedSnapshotController). With an unknown type they all leave the browser as it
  is, like during a toolbar swipe; the bar stays visible and current.
- Build: Bone Java compiled into `chrome_java` and its JNI into `chrome_jni_headers` via
  `src/android/chrome_java_sources.gni` (a separate `generate_jni` srcjar in chrome_java collides on `GEN_JNI`);
  native `//bone/android:switcher_native` linked from `chrome/browser/android:android`.

## Behaviour choices

- Layout state follows the springs: LayoutManagerImpl calls doneShowing/doneHiding when `isRunningAnimations()` is
  false (read in source), so "hide" starts only once the page has grown back fully; until then every animation can be
  caught. A hide requested by upstream (e.g. menu > New tab) grows the page back, then hands over.
- Opening a card that is not the current tab selects it at release, not at the end, so its live page can load during
  the grow animation.
- Back returns to the tab the switcher was opened from; the tab-count button and a tap open the card under the
  finger / at the centre (prototype).
- Closing a card goes through `TabRemover.closeTabs(allowUndo=true)`, so upstream's undo snackbar and bookkeeping work.
- Tabs created while the switcher shows (menu > New tab) hand over to upstream's NewTabAnimationLayout, which replaces
  the switcher without a hide (`setIsActive(false)` cleans up).
- Thumbnails: see `switcher-thumbnail-cache.md`. Only the tab current when the switcher showed draws its live page;
  every other card, including one that becomes current while the switcher shows (after closing the centred card, or
  while opening), stays on its thumbnail. LayoutManagerImpl sets the live flag on whatever tab is current each frame
  (read in source), and a tab that has to load first showed a white card for about a second (`close2-sheet.png`
  before, `close3-sheet.png` after).
- A finger landing on a still-moving row stops it, then the gesture is decided by direction as usual: sideways drags
  the row, up closes the card under the finger, down opens it, a plain tap only stops the row. The prototype instead
  makes every touch on a moving row a sideways drag; on the emulator that swallowed a flick-close made while the row
  was still settling (~0.5 s after a fling), which reads as the switcher ignoring the finger.

## Seen on the emulator (2026-12-10, 1080x2400)

Evidence in `.tmp/shots/switcher1/` and `.tmp/shots/switcher2/`: finger-tracked entry from the bar (`strip1.png`)
and from the collapsed pill (`strip-t3.png`); sideways scroll, snap, tap open, tab-count button, back
(`strip2.png`); short release returns, slow push-up springs back (`strip3.png`); flick-up close with undo snackbar
(`strip4.png`, `strip-t1.png`); push-down open (`strip-t1.png`); Undo puts the card back; 20+ tabs under fast flings
and closes with no crash and content on every visible card (`stress.mp4`); incognito card at the end of the row and
opening a regular card from it (`strip-t4.png`, `strip-t4b.png`); menu > New tab from the switcher (`strip-t5.png`);
closing the last card (`strip-t6.png`); flick-close right after a fling, 4 of 4 (`catch.mp4`); a whole session
of the gestures (`final-gestures.mp4`).

System bars over the switcher (2026-12-10, decision 6 in `product/open-decisions-2026-12-10.md`): while it shows,
the status bar takes the switcher's colour through upstream's scrim input (`StatusBarColorController
.onScrimColorChanged`). The bar goes dark with light icons (`BoneThemeSync.showDark`) on two providers: the one the
toolbar view draws from (read with `BoneToolbarTheme`; with NTP theming on it is a second "adjusted" provider, so
tinting only the public one darkened the pill and left the icons dark [emulator]) and RootUiCoordinator's public
one, which upstream's `BottomUiThemeColorProvider` turns into the bottom controls' colour, the colour of the
navigation bar strip under the bar. Each is saved on the way in and given back on the way out, because upstream's
sources only re-emit when their own colour changes. A current tab that changes under the switcher (the last
incognito card closed) gets its colour pushed by `ToolbarManager.refreshSelectedTab` straight to the toolbar, past
the providers, so Bone re-darkens through `ToolbarManager.onThemeColorChanged` too. The bar over the switcher is the
compositor's bitmap of the toolbar, re-taken after each change (`doSynchronousLayout(true)`).

Tried and dropped [emulator]: notifying the bottom controls' colour directly left the strip dark after leaving (it
has no "none" to give back); the edge-to-edge colour helper does nothing here, Android 16 enforces edge-to-edge and
the bottom chin that paints that colour draws only in browsing layouts (`EdgeToEdgeUtils.isBottomChinAllowed`) [read].

Looked wrong, left alone: the bar stays visible and shows the current tab's state, including the
incognito bar while an incognito tab is current (bar task); the bar's tab count counts the current model only while
the header counts both.
