# Bone UI v2 Architecture (2026-12-11)

Verified in source (`src/android/`, `chromium/src/`) and live on Android 36.1 emulator (`dev-x64`).

## Why v2 replaced v1

v1 mutated `ToolbarPhone`'s internal views (`BoneBar` 922 lines), overlaid a fake search-box morph (`BoneBubble` 1,066 lines), and captured compositor toolbar bitmaps. That caused four structural failure classes:
1. **NTP flash on cold start / new tab**: Chrome inflated `NewTabPage` (Discover Feed, logo, shortcuts, fakebox) and v1 tried to hide its children afterward.
2. **Blank adjacent tab on horizontal swipe**: `StaticLayout.updateVisibleIdsCheckingLiveLayer()` wiped `visible_ids_` to empty during browsing, so `ThumbnailCache::PruneCache`/`Put` evicted neighbor thumbnails.
3. **Input box lagging behind keyboard**: v1 hid the real search bar behind a synthetic morph rectangle while Chromium's `ToolbarPositionController.updateViewOffset()` snapped on frame 0 and `DeferredIMEWindowInsetApplicationCallback` deferred height updates.
4. **Solid white/black band behind the floating pill**: `ToolbarPhone` reserved ~90 dp in `BottomControlsStacker`, putting a solid strip behind a rounded floating pill.

## v2 Architecture

- **`BoneEmptyTabPage`**: Direct `NativePage` + `InvalidationAwareThumbnailProvider` returned from `NativePageFactory.buildNewTabPage()` on phones. Full-bleed themed background, zero Feed/logo/tiles/fakebox inflation. Removed `NewTabPage.java.patch` and `NewTabPageCoordinator.java.patch`.
- **`BoneDockView` + `BoneChromeView`**: Standalone native Android 5-button translucent floating glass dock (`0xD4` alpha + crisp rim + real 8 dp pill elevation shadow) and floating domain pill sitting directly above `ToolbarControlContainer`.
  - `ToolbarPositionController`'s `mBottomToolbarLayer.getHeight()` returns `0` on phones (`BoneBar.floatingBottomBar`), so web pages render **full-bleed edge-to-edge** behind the translucent floating pill with zero solid strip underneath.
  - Zero-IPC `GestureStateListener` (`onScrollStarted`, `onVerticalScrollDirectionChanged`, `onScrollEnded`) smoothly tucks the floating dock away on downward scroll and brings it back on upward scroll or at top.
  - `ToolbarPhone` stays `View.INVISIBLE` at rest (natural height, zero compositor toolbar layer via `TopToolbarOverlayCoordinator.isSceneOverlayTreeShowing() == false` and zero software captures via `ToolbarControlContainer.isCapturingDisabled() == true`), becoming `View.VISIBLE` only while search is active.
  - `BoneDockView` always computes icon contrast from the resolved glass surface itself, handles narrow split-screen widths in `onMeasure`, and `BoneChromeView` respects landscape 3-button nav & display cutout insets.
- **`BoneSearchController` + `BoneImeSync`**: Single explicit state machine (`CLOSED`/`OPENING`/`OPEN`/`CLOSING`) registering an `InsetObserver.WindowInsetsAnimationListener`. Drives `BoneImeSync.keyboardHeight(...)` (applied after `shouldIgnoreKeyboardHeightInResizeMode()` so both show and hide stay glued to the keyboard at 120Hz), immediately dismisses on animated hide end (zero dead-touch window), preserves suggestion scroll (`BoneSuggestions.setKeyboardHiddenByScroll` set only on actual scroll-hide invocation), and guards orientation changes.
- **`BoneThumbnails`**: Keeps `[prev, next, prev2, next2]` warm in GPU `ThumbnailCache` via `StaticLayout.updateVisibleIdsCheckingLiveLayer()`, `--thumbnails=6` (`BoneInitHook`), and proactive captures before search and 350ms after page load settles.
- **APK Size Reduction (zero C++ rebuild)**:
  - Dropped unused `xr_module_desc` in `chrome/android/modules/chrome_feature_modules.gni` (~19.5 MB saved).
  - Enabled `android:extractNativeLibs="true"` (`AndroidManifest.xml`), `library_always_compress = [ ".so" ]` (`chrome/android/BUILD.gn`), and `_COMPRESS_LEVEL = 6` (`apkbuilder.py`). Verified 16 KB ELF `PT_LOAD` alignment (`0x4000`/`0x10000`) on `libchrome.so` and verified install + `ZygotePreload` + sandboxed renderers on Android 36.1 emulator.
