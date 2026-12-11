---
name: Floating bottom bar blocked tab-modal dialogs behind the scrim when bottom controls height is 0
description: Why site permission prompts and JS dialogs darkened the screen without appearing in 3-button nav / 0-chin states, and the BrowserControlsManager hook fix (2026-12-12)
---

## Root cause

Bone's v2 floating bottom dock sets `ToolbarPositionController`'s `mBottomToolbarLayer.getHeight()` to `0` (`BoneBar.floatingBottomBar`), keeping `mControlsPosition == ControlsPosition.BOTTOM` so web content renders full-bleed behind the translucent dock.

Whenever no other `BottomControlsStacker` layer contributes non-zero height — e.g. 3-button navigation (no `EdgeToEdgeBottomChin`), hidden gesture pill (`bottomInset == 0`), keyboard open, landscape, or multi-window — `BrowserControlsManager.getBottomControlsHeight()` is `0`.

In upstream `BrowserControlsManager.java`:

- `getBrowserControlHiddenRatio()` delegates to `getBottomControlHiddenRatio()` when `mControlsPosition == ControlsPosition.BOTTOM`.
- `getBottomControlHiddenRatio()` returns `1.0f` whenever `getBottomControlsHeight() == 0`.
- `ChromeTabModalPresenter.showDialogContainer()` gates `runEnterAnimation()` on `BrowserControlsUtils.areBrowserControlsFullyVisible(mBrowserControlsVisibilityManager)` (`getBrowserControlHiddenRatio() == 0.f`), setting `mRunEnterAnimationOnCallback = true` otherwise, and still calls `mScrimManager.showScrim(mScrimModel)` unconditionally.

Result: the scrim darkened the screen and obscured tab content, while `tab_modal_dialog_container` stayed `View.GONE` forever (`onControlsOffsetChanged` can never make `getBottomControlHiddenRatio()` return `0.f` when height is `0`). Affected all `ModalDialogType.TAB` prompts: site permissions (mic, camera, location, notifications), JS `alert`/`confirm`/`prompt`, etc.

## Fix

Patched `chrome/android/java/src/org/chromium/chrome/browser/fullscreen/BrowserControlsManager.java` (`getBrowserControlHiddenRatio()`): when `mControlsPosition == ControlsPosition.BOTTOM && getBottomControlsHeight() == 0 && BoneBar.floatingBottomBar(mActivity)`, return `0.f`.

- Leaves `getBottomControlHiddenRatio()` untouched for callers that specifically ask whether a bottom-controls layer is present (`BottomSheetManager`, `ChromeActionModeHandler`, `BottomAttachedUiObserver`).
- Leaves gesture-nav states with an active `EdgeToEdgeBottomChin` (`getBottomControlsHeight() > 0`) and tablets (`BoneBar.floatingBottomBar == false`) untouched.

## Verification

Reproduced and verified live on `bone_arc` emulator (Android 36.1, `dev-x64`):
- Before fix, 3-button nav: tapping "Request Microphone" dimmed the screen (`ScrimView` visible) while `tab_modal_dialog_container` remained `GONE` (`0,0-0,0`).
- After fix, 3-button nav: site permission dialog appeared centered immediately, tapping "Allow this time" launched Android's `GrantPermissionsActivity`, and dismissing triggered Bone's rationale modal.
- Gesture nav (top of page and scrolled down): location/mic permission dialogs continued working normally.
