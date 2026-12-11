# Bone UI v2 Rewrite Checkpoint (paused 2026-12-10 22:08+04 for user gaming)

## Current State (all code cleanly saved on disk, zero background processes running)

Bone UI v2 was built from scratch on top of the existing compiled Chromium 159 checkout (`chromium/src` + `chromium-rel/src`), replacing `BoneBar` (922 lines) + `BoneBubble` (1,066 lines) + `BoneThemeSync` + `BoneToolbarTheme` with:

- `BoneEmptyTabPage.java`: Direct `NativePage` implementation returned from `NativePageFactory.buildNewTabPage()` on phones (zero Feed/logo/tiles/fakebox inflation, full-bleed background).
- `BoneThumbnails.java`: Keeps `[prev, next, prev2, next2]` warm in GPU `ThumbnailCache` via `StaticLayout.updateVisibleIdsCheckingLiveLayer()` + `--thumbnails=6` + proactive captures before search and after page load settles.
- `BoneImeSync.java` (`//bone/android:ui_java`): Bridges 120Hz `WindowInsetsAnimation` IME height into `ToolbarPositionController.updateViewOffset()`.
- `BoneBar.java` (slimmed to ~220 lines): Minimal toolbar-host contract (`ToolbarPhone` stays `INVISIBLE` at rest; `TopToolbarOverlayCoordinator.isSceneOverlayTreeShowing()` returns `false`; `ToolbarControlContainer.isCapturingDisabled()` returns `true`).
- `BoneDockView.java`: Standalone native 5-button floating dock (custom vector icons, live tab count, smooth switcher dark blend, `RootUiCoordinator.getAppMenuHandler().showAppMenu(anchor, false, true)`).
- `BoneChromeView.java`: Unified bottom chrome (`BoneDockView` + floating dark domain pill + unified touch/swipe/band arbiter).
- `BoneSearchController.java`: Explicit `CLOSED`/`OPENING`/`OPEN`/`CLOSING` state machine + 120Hz `WindowInsetsAnimationListener` driving `BoneImeSync`, `OmniboxSuggestionsContainer` GPU translation, and Back/chevron dismiss while preserving suggestion scroll.
- `BoneBrowser.java` (slimmed to ~450 lines) + `BoneSwitcherLayout.java` (`setProgressListener` for live `sw` dock/status-bar tint).
- `chrome/android/modules/chrome_feature_modules.gni`: Dropped unused `xr_module_desc` (~20 MB saved, zero C++ rebuild).
- Deleted obsolete patches: `MenuButton.java.patch`, `NewTabPage.java.patch`, `NewTabPageCoordinator.java.patch`.

## Already Verified Live on Emulator (`dev-x64`)
- Mid-swipe left/right between `github.com` and `google.com`: BOTH adjacent tabs rendered crisp & full-res mid-swipe, dock rock-still, zero blank tab (`03c-mid-swipe-left-to-google.png`).
- Card switcher (`09-tabs-direct.png`): dark `#0B0B0D` background, both rendered cards, dark `#1C1C1F` floating dock, dark status bar.
- AppMenu (`13-menu-940.png`): opens cleanly above standalone `⋮` button with pruned Bone items.
- Single Back closes search cleanly (`06-after-single-back.png`); scrolling suggestions hides keyboard and keeps suggestions open (`08-suggestions-scrolled.png`).

## 3 Polish Edits Just Written (Not Yet Rebuilt/Tested)
1. `BoneChromeView.java` + `BoneSearchController.java`: Hide dock & pill immediately on `setSearchActive(true)` (no overlap at `frac=0` of IME show).
2. `BoneEmptyTabPage.java`: Switched from `BasicNativePage` to direct `NativePage` with full-bleed background (eliminates black bottom strip on empty state).
3. Need to re-verify keyboard down-chevron tap (`108, 2315`) + capture mid-rise IME animation frames proving 120Hz lockstep!

## Exact Resume Steps (when 3-hour scheduled task fires)
1. Remember CPU hygiene: cap all builds (`nice -n 10 ionice -c 3 autoninja -j 4`) and emulator (`-cores 2 -memory 2560`), stop emulator whenever not actively verifying.
2. Export patches (`scripts/apply_patches.sh export && check`) and build `dev-x64` (`-j 4`).
3. Boot CPU-capped emulator (`bone-v2-emu`), install `dev-x64`, and verify:
   - Cold start empty state: full-bleed background (no black strip), auto-opens search cleanly.
   - Mid-rise IME sync frames + `BoneSearchController` lockstep logs: dock hidden at frame 0, real search box rises 1:1 with keyboard (no overlap, no lag).
   - Mid-swipe right (`google.com` -> `github.com`) AND mid-swipe left (`github.com` -> `google.com`) both show real rendered neighbor tabs (never blank).
   - Keyboard down-chevron (`v`), single Back, scrolled suggestions, AppMenu, Tabs switcher + swipe-up into switcher + flick-close + undo, dark/light mode toggle, rotation, incognito, HTTP/HTTPS security indicator, pill long-press menu.
   - Shut down emulator after verification.
4. Run a thorough code & UX review (subagent or self-audit) of all v2 Java files + patches; fix any real findings.
5. Investigate & test APK size reduction (zero C++ recompile!):
   - `xr_module_desc` already dropped (-20 MB).
   - Test `android:extractNativeLibs="true"` + `library_always_compress = [ ".so" ]` on `dev-x64` on Android 36.1 emulator first to confirm install & launch work cleanly; if verified, apply to `rel-arm64` (crushes APK from ~278 MB to ~135–145 MB directly!).
6. Sync `src/` and all updated upstream Java/GN files into `/home/tnfssc/Code/bone/chromium-rel/`, build `rel-arm64` (`nice -n 10 ionice -c 3 autoninja -j 4`), verify signature (`apksigner verify`), `minSdkVersion=35`, `arm64-v8a`, copy to `out/bone-rel-arm64.apk` (+ `.mapping`), check if it fits on Hoard or compress `.xz` and upload to Hoard (no long-running local servers unless asked!).
7. Update `docs/REBASE.md` and `.agents/notes/` (never commit or push unless asked).
