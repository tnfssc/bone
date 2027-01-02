# Switcher empty-state re-entrancy white screen and first-swipe card close

## 1. White screen on empty state after swiping up on the bar

**Observed (on device, v0.1.4):** With 0 open tabs, open Bone, collapse the keyboard (landing on `"No open tabs"`), and swipe up on the bottom bar. The content area turns solid `#FFFFFF` white with no `"No open tabs"` text while the dark status bar, `"Search"` pill, and dark floating dock remain visible.

**Root cause (verified in `LayoutManagerImpl.java` and `BoneSwitcherLayout.java`):**
- `BoneSwitcherLayout.wrapSwipeHandler` and `BoneBrowser.toggleSwitcher()` allowed entering `LayoutType.BONE_SWITCHER` even when 0 real tabs existed (`mCards.isEmpty()`).
- Inside `LayoutManagerImpl.startShowing(mBoneSwitcher, animate)`, `layout.show(time, animate)` runs *before* `mHost.setContentOverlayVisibility(layout.shouldDisplayContentOverlay(), ...)` and `onStartedShowing(layout.getLayoutType())`.
- `BoneSwitcherLayout.show()` called `syncCards()` and `openEmptyStateOnce()` synchronously, which called `mManager.showLayout(LayoutType.BROWSING, false)` **re-entrantly** inside `startShowing(mBoneSwitcher)`.
- The nested `startShowing(mStaticLayout)` set `setContentOverlayVisibility(true)` (attaching `BoneEmptyTabPage`), then `mBoneSwitcher.show()` returned to the outer `startShowing(mBoneSwitcher)`, which immediately executed `setContentOverlayVisibility(false)` — detaching `BoneEmptyTabPage` while `StaticLayout` remained active and exposing the un-thumbnailed white `CompositorView` / `StaticTabSceneLayer` surface.

**Fix (original v0.1.4):** Blocked entering `LayoutType.BONE_SWITCHER` when `!hasRealTabs()` and deferred empty fallback out of `show()`.

**Superseded (2027-01-01, see `decision-incognito-stays-private-on-close-all.md`):** With the 3-bucket `Tabs | Private | Closed` switcher and dedicated empty hints (`"No open tabs"` / `"No private tabs"`), users need to swipe up from the bottom bar (or tap Tabs) with 0 open tabs to reach `Closed` tabs or switch between `Tabs` and `Private`. The re-entrancy white screen is now avoided directly by never calling `openEmptyStateOnce()` / `showLayout(BROWSING)` from `BoneSwitcherLayout.show()` or `syncCards()` — an empty switcher stays open cleanly and returns smoothly to `BoneEmptyTabPage` on swipe-down or Back.

## 2. First upward swipe on a card in the tab overview didn't close it

**Observed:** Opening the tab overview via upward bar swipe and immediately swiping up on the card did not close it; a second swipe was required.

**Root cause (`BoneSwitcherLayout.java` `CardFilter.decide()`):**
- `decide()` required `dy < 0 && mSw.atRest()` to enter `MODE_CLOSE`.
- `BoneSpring` (`K=230, Z=0.9, eps=0.001`) settles visually within ~220 ms (`mSw.x >= 0.97`) but takes ~650–850 ms to satisfy `|x - t| < 0.001 && |v| < 0.008`.
- Swiping up on a card during that settling tail fell through to `MODE_SW`, clamping `mSw` against `1.08f` instead of lifting the card.

**Fix:**
- Enter `MODE_CLOSE` when `dy < 0 && (mSw.atRest() || (mSw.t >= 0.5f && mSw.x >= 0.35f))` (and keep `mSw.to(1f)` settling cleanly), while still letting downward swipes (`dy > 0`) or upward swipes during a close-back-to-page (`mSw.t <= 0`) drive `MODE_SW`.
