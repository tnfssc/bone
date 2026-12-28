---
name: Recent Tabs bottom white-line class and Search/Find resume cursor-IME class
description: Root causes and whole-class fixes for stray white bars/lines below tabs in BoneSwitcherLayout and stranded cursor/ghost keyboard after backgrounding Search or Find
---

## 1. Recent Tabs white line / bottom bar class (2026-12-28)

### Symptom & Live Reproduction
On Android 12–16 (reproduced on API 36.1 x86_64 emulator on `github.com` and `example.com`), opening Recent Tabs (`LayoutType.BONE_SWITCHER`) showed a bright white 63px bar across the bottom of the screen (in light mode) and could expose white fill strips/fringes at the bottom edge of dark tab cards (e.g. `github.com`).

### Root Causes (Read in Source & Verified Live)
1. **`EdgeToEdgeUtils.shouldDrawToBottomEdge` omitted `LayoutType.BONE_SWITCHER`** (`EdgeToEdgeUtils.java:587-592`):
   - Upstream includes `LayoutType.HUB`, so Chrome's switcher stays edge-to-edge without padding `android.R.id.content`.
   - Bone uses `LayoutType.BONE_SWITCHER` (16), so for any webpage not opted into `viewport-fit=cover` (e.g. `github.com`), entering Recent Tabs flipped `mIsDrawingToBottomEdge` from `true` to `false`, adding `bottomPadding = navBottom` to `contentView` and shrinking `CompositorViewHolder` + `WebContents` mid-transition.
2. **`EdgeToEdgeBottomChinSceneLayer` kept compositing over `BoneSwitcherSceneLayer`** (`EdgeToEdgeBottomChinSceneLayer.java:191-196`, `EdgeToEdgeBottomChinMediator.java:318-329`):
   - `ChromeFeatureList.sBottomControlsJankImprovement` is disabled by default (`chrome_feature_list.cc:798`), so `isSceneOverlayTreeShowing()` returned `mIsVisible` (`mYOffset < HEIGHT`) instead of checking `mCanShow`.
   - Upstream assumed entering the switcher hides the bottom toolbar so `BOTTOM_CHIN`'s `VISIBLE_IF_OTHERS_VISIBLE` turns off `mIsVisible`. Because Bone keeps its bottom toolbar layer visible in `BottomControlsStacker` during `BONE_SWITCHER`, `mCanShow` flipped `false` while `mIsVisible` stayed `true` — painting the light/themed bottom chin `SceneOverlay` (`rgb(248,246,252)` white in light mode, `#1E2327` on `github.com/torvalds/linux`) straight across `y=2337..2400` over Recent Tabs' `#0B0B0D` background.
3. **`BoneSwitcherSceneLayer` always drew `card.fill` (often `Color.WHITE`) behind `card.content` without matching drawable bounds** (`bone_switcher_scene_layer.cc`, `BoneSwitcherLayout.java`):
   - `ThumbnailLayer::UpdateSizes` truncates float `scaled_content_size_` to `int` while `PutCard` rounded up (`height + 0.5f`), and thumbnails captured at a different viewport height (bar hidden, chin delta, IME) left an uncovered bottom strip showing `card.fill`.
   - Even when live/thumbnail heights matched, `card.fill` (`Color.WHITE` fallback / light root background behind dark hero content like `github.com`) bled at fractional switcher scales (`0.48–0.72`) and rounded corners.
4. **System nav bar pill appearance & upstream hairline resurrection** (`BoneBrowser.java`):
   - `setSwitcherStatusBar` darkened the status bar via `StatusBarColorController` without clearing `APPEARANCE_LIGHT_NAVIGATION_BARS` while Recent Tabs was open.
   - `ToolbarManager.setToolbarShadowVisibility(View.VISIBLE)` could re-show `R.id.toolbar_hairline` unless its alpha is also locked to `0f`.

### Whole-Class Fix
- `patches/chrome/browser/ui/android/edge_to_edge/java/src/org/chromium/chrome/browser/ui/edge_to_edge/EdgeToEdgeUtils.java.patch`: include `LayoutType.BONE_SWITCHER` in `shouldDrawToBottomEdge` alongside `LayoutType.HUB`.
- `patches/chrome/browser/ui/android/edge_to_edge/java/src/org/chromium/chrome/browser/ui/edge_to_edge/EdgeToEdgeBottomChinSceneLayer.java.patch`: return `mCanShow && mIsVisible` in `isSceneOverlayTreeShowing()` and request render when `mCanShow` changes so the chin never composites when disallowed.
- `src/android/switcher/bone_switcher_scene_layer.cc` + `BoneSwitcherLayout.java`: inspect the actual drawable bounds of the live `SurfaceLayer` or `ThumbnailLayer`; tighten live-card clip to the live surface when slightly shorter, cover-scale thumbnails cleanly (absorbing truncation/chin/bar deltas), hide `card.fill` whenever content covers the card, and default transparent card backgrounds to dark neutral `0xFF141418`.
- `src/android/java/src/org/chromium/bone/BoneBrowser.java`: zero `toolbar_hairline` alpha at init and switch `APPEARANCE_LIGHT_NAVIGATION_BARS` to light-on-dark while Recent Tabs is active.

### Follow-up: 1px Unrounded White Line Sticking Out Under Bottom Rounded Corners (2026-12-28)
- **Symptom (confirmed on phone screenshot + live emulator repro at `1080x2352`):** On a light webpage (`github.com` in light mode) inside a dark browser, a crisp 1px horizontal white line spanned the **full unrounded card width** directly at the bottom row of the card, sticking out past both bottom rounded corners (`y=1579, x=[129..788]` while the rounded corners above curved in to `x=[182..735]`).
- **Root cause (read in source & reproduced pixel-for-pixel with a `#ff00ff` quad at `y = window.innerHeight`):**
  1. `cc::slim::LayerTreeImpl::DrawChildrenAndAppendQuads` (`cc/slim/layer_tree_impl.cc:956, 969`) computes the rounded-corner mask `rounded_corner_bounds` in fractional float target pixels (e.g. `bottom = 1806.99` / `1579.35`), while computing the rectangular `clip_rect` via `gfx::ToEnclosingRect(...)` (`bottom = ceil(...) = 1807` / `1580`) — leaving a sub-pixel sliver outside `rounded_corner_bounds`.
  2. When `SurfaceAggregator` merges a live webpage's `SurfaceDrawQuad` into the root pass (`is_fast_rounded_corner = true`), any child quad starting at/below `clip_bounds.height()` (such as Chromium's below-viewport gutter `SolidColorDrawQuad` from `LayerTreeHostImpl::AppendQuadsToFillScreen`, `EmitGutterQuadsIfNecessary`, or a tile/element starting at `y_target >= rounded_corner_bounds.bottom()`) lands inside that sub-pixel sliver.
  3. `QuadRoundedCornersBoundsIntersects` (`components/viz/common/viz_utils.cc:115-137`, called by both `DirectRenderer::ShouldApplyRoundedCorner` and `OverlayCandidateFactory::ShouldApplyRoundedCorner`) only checked `rounded_corner_bounds.CornerBoundingRect(c).Intersects(target_quad)` — it never checked `!rounded_corner_bounds.rect().Contains(target_quad)`. Because `target_quad.y() >= corner.bottom()`, all 4 corner intersections returned `false`, so `SkiaRenderer` skipped `clipRRect(rounded_corner_bounds)` and only applied the rectangular `ToEnclosingRect` scissor, letting the white gutter quad paint across the full unrounded card width on the last pixel row.
  4. Additionally, `TabbedNavigationBarColorController` only handled `LayoutType.HUB`, leaving `mActiveTab.getBackgroundColor()` (`#FFFFFF` on light pages) painted on the nav bar/divider on non-chin Android 12–14 / 3-button configs when entering `LayoutType.BONE_SWITCHER`.
- **Whole-class fix:**
  - `patches/components/viz/common/viz_utils.cc.patch`: return `true` in `QuadRoundedCornersBoundsIntersects` whenever `!target_quad.IsEmpty() && !rounded_corner_bounds.rect().Contains(target_quad)`. Fixes all 4 edges, all websites, all gesture frames, software/Skia/overlay paths, and every screen size/DPI.
  - `patches/chrome/android/java/src/org/chromium/chrome/browser/tabbed_mode/TabbedNavigationBarColorController.java.patch`: track `LayoutType.BONE_SWITCHER` so non-chin/3-button nav bar stays `#0B0B0D` with transparent divider while Recent Tabs is open.

---

## 2. Search / Find ghost keyboard & stranded cursor across Home / resume (2026-12-28)

### Symptom & Live Reproduction
Open a tab -> close the last tab (empty Search opens with focused `EditText` + keyboard) -> press Home -> reopen Bone: Android shows a stale keyboard briefly then drops it, leaving Search open with a blinking cursor (`mServedView=EditText`, `mInputShown=false`).

### Root Causes
1. Neither `BoneSearchController` nor `BoneFindBar` observed Activity pause/stop/resume (`PauseResumeWithNativeObserver` / `StartStopWithNativeObserver`):
   - Going Home left `mOpen = true`, `mInput` focused, and IME open in Android's task snapshot (causing the ~1s ghost keyboard bounce on return).
2. `BoneSearchController` only checked `mDismissIfKbClosed` inside `WindowInsetsAnimationListener.onEnd`, never in `onKeyboardInsetChanged(0)`, `onInsetChanged()`, or `onWindowFocusChanged(true)`. When the IME closed while backgrounded (`!hasWindowFocus()`) or without an inset animation, Search stayed stuck open with a blinking cursor.
3. Neither `BoneSearchController` nor `BoneFindBar` synced `EditText.setCursorVisible(...)` with keyboard availability (scroll-to-hide, Find `stepMatch()`, pause/resume).

### Whole-Class Fix
- `src/android/java/src/org/chromium/bone/shell/BoneShellState.java`: pure-Java `shouldShowInputCursor(...)` invariant and `searchResumeAction(...)` policy, unit-tested in `BoneShellStateTest.java`.
- `src/android/java/src/org/chromium/bone/shell/BoneSearchController.java`:
  - Observe `PauseResumeWithNativeObserver`, `StartStopWithNativeObserver`, and `OnWindowFocusChangeListener`.
  - On `onPauseWithNative`: if input is empty, dismiss Search immediately (before Android captures the task/Recents snapshot so returning from Home never flashes a ghost keyboard); if text was typed, hide keyboard and turn cursor off while preserving the query.
  - On `onStopWithNative`: fallback dismiss if input is empty.
  - On `onResumeWithNative`: apply `BoneShellState.searchResumeAction(...)` (dismiss empty search, restore keyboard cleanly for typed queries, or sync cursor visibility).
  - Schedule `mDismissIfKbClosed` and call `syncCursorVisibility()` across ALL IME-close paths (`onEnd`, `onKeyboardInsetChanged`, `onInsetChanged`, `onWindowFocusChanged`).
- `src/android/java/src/org/chromium/bone/shell/BoneFindBar.java`:
  - Same `PauseResumeWithNativeObserver` + `syncCursorVisibility()` invariant across pause/resume, `stepMatch()`, inset updates, and tap-to-edit.
