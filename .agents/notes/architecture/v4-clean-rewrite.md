# Bone v4 Clean Architecture Rewrite

## Goals & Score Rule
Aggressively simplify and consolidate the ~21k-line flat Java UI layer (`org.chromium.bone`) accumulated across v3.0–v3.7 into a lean, cohesive, single-responsibility architecture with fast host-JVM unit tests — cutting maintained code by **>60%** while keeping **95–99% of v0.2.0 / v3.7's physical continuity, gestures, and visual design** and **zero upstream Chromium patch churn**.

## Verified Scorecard (`main` `1bb0075` → `refactor/bone-v4-architecture`)
- **Production Bone Java LOC**: `21,044` → `15,496` (pass 1) → **`8,220`** across **32 files** in **6 packages** (**`-12,824` net lines / `-60.9%` vs `main`**).
- **Unit tests**: `285` LOC across 3 files (`scripts/test_core.sh`: **12 passed, 0 failed in 71 ms**, zero Android/GN dependency).
- **Upstream Chromium patches**: **`0` lines touched** (`git diff main -- patches/` is completely empty).
- **Defaults check**: `python3 scripts/check_defaults.py` — `DEFAULTS_OK 21 features, 5 params`.
- **Per-subsystem reductions (`main` → final)**:
  - `BoneSwitcherLayout`: `3,712` → `1,410` (`-2,302 L`, `-62%`)
  - `shell/BoneControlCenter`: `1,897` → `424` (`-1,473 L`, `-78%`)
  - `qr/BoneQrSheet` + parser: `1,626` → `269` (`-1,357 L`, `-83%`)
  - `BoneDownloadsSheet`: `1,626` → `324` (`-1,302 L`, `-80%`)
  - `shell/BoneChromeView`: `1,563` → `416` (`-1,147 L`, `-73%`)
  - `shell/BoneSearchController`: `1,390` → `392` (`-998 L`, `-72%`)
  - `BoneHistorySheet`: `1,238` → `303` (`-935 L`, `-76%`)
  - `BoneBrowser`: `1,581` → `696` (`-885 L`, `-56%`)
  - `BoneSettings`: `941` → `290` (`-651 L`, `-69%`)
  - `shell/BoneDockView`: `888` → `359` (`-529 L`, `-60%`)
  - `qr/BoneQrScanner`: `701` → `196` (`-505 L`, `-72%`)
  - `ui/BoneMenu`: `621` → `160` (`-461 L`, `-74%`)
  - `switcher/BonePinStore`: `507` → `145` (`-362 L`, `-71%`)
  - Deleted dead/bloated files: `BonePinDockView`, `BoneSpring`, `Spring1D`, `VelocityEstimator`, `MathCurves`, `DragSheetReducer`, `SpringDriver`, `BoneAccent`, `BoneSurfaces`, `BoneHaptics`, `BoneBitmapContrast`, `BonePageStack`, `BoneSiteControls`, `ShellStateReducer`, `BoneQrPayloadParser`.

## Final 6-Package Architecture (32 files, 8,220 LOC)

```
//bone/android:core_java (pure Java, zero Android/Chrome deps — host-JVM tested via scripts/test_core.sh)
├── org.chromium.bone.motion.BoneMotion     (169 L) # Spring (K=230, Z=0.9), Vel, math curves, SheetPose/release/dismiss
├── org.chromium.bone.ui.BoneFormatters     ( 67 L) # cleanHost, stripWww, LocalDate dateBucket, formatBytes, formatRemaining
└── org.chromium.bone.switcher.DeckGeometry (139 L) # 4 Java records + hitTestCard, domainSlide, dockMotion, planThumbnails

//bone/android:ui_java (Android Views + //base, zero chrome_java deps; public_deps = [ ":core_java" ])
├── org.chromium.bone.ui
│   ├── BoneTheme.java          (165 L) # dark/light/incognito palette + 8 accent tokens + persistence/listeners
│   ├── BoneIconDrawable.java   (154 L) # compact [-100..100] path-DSL vector glyph registry
│   ├── BoneUiKit.java          (378 L) # surfaces, haptics, SpringDriver, edge-to-edge Dialog, listRow, renderDateGroups, sheetHeader, emptyState
│   ├── BoneMenu.java           (160 L) # fluent floating anchor menu on BoneUiKit + BoneIconDrawable
│   └── BoneSheetHost.java      (539 L) # unified spring modal sheet + embedded height-locked PageStack + Page contract
└── org.chromium.bone.{BoneBar (170), BoneImeSync (64), BoneToast (108)}

//chrome/android:chrome_java (bone_chrome_java_sources — thin Chromium adapters & upstream-hooked facades)
├── org.chromium.bone.shell.{BoneChromeView (416), BoneControlCenter (424), BoneDockView (359), BoneSearchController (392)}
├── org.chromium.bone.switcher.BonePinStore (145)
├── org.chromium.bone.qr.{BoneQrScanner (196), BoneQrSheet (269)}
└── org.chromium.bone (17 upstream-hooked entrypoints kept ABI-stable in root package):
    BoneAppMenu (74), BoneBar (170), BoneBrowser (696), BoneContextMenu (56), BoneDefaults (226),
    BoneDownloadsSheet (324), BoneEmptyTabPage (63), BoneHistorySheet (303), BoneImeSync (64),
    BoneInitHook (189), BoneOmnibox (52), BoneSettings (290), BoneSuggestions (116),
    BoneSwitcherLayout (1,410), BoneSwitcherSceneLayer (49), BoneThumbnails (58), BoneToast (108)
```

## Intentional Low-Impact Cuts (~97–99% Feel Parity Preserved)
- **Kept 100% of core gestures & continuity**: 1:1 horizontal tab swipe, 2D slight-up + sideways swipe with live 1:1 URL domain slide, Recent Tabs 3-bucket switcher (`Tabs | Private | Closed`) + pinned tab continuity & swipe-up bounce-back + drag-down return + card long-press menu (`Pin/Unpin`, `Copy Link`, `Close Tab`, `Close Other Tabs`), Dark & Light Control Center (live dock handoff, 4 quick toggles `Shield / Darken / Desktop / Pin`, `Copy Link / Share`, zero-overlap `History` & `Downloads` slides, System Back, expand tray with `New Private Tab / Scan QR Code / Reload Page`, single-motion dismiss), Search overlay with 120Hz `BoneImeSync` & crisp suggestion cards, Settings pruning & `Accent color` / `Auto-close inactive tabs` spring sheets, QR scanner + result sheet.
- **Intentionally trimmed low-ROI edge chrome**:
  - Manual hide-dock toggle & `MultiFingerRevealWatch` (scroll-collapse stays).
  - Duplicate `+` QR floating bubble & redundant dock long-press menus (long-press domain = Copy Link, long-press `+` = Scan QR, Control Center expand tray = Scan QR / New Private Tab / Reload).
  - Peer dual-deck pre-render during bucket swipe (single-deck slide + fast `syncCards()`).
  - Downloads filter-chip strip & custom canvas progress bar (uses native horizontal `ProgressBar` + shared `BoneUiKit.listRow` / `renderDateGroups`).
  - Camera2 manual capture pipeline in `BoneQrScanner` (uses Play Services `CameraSource` + `SurfaceView`).
  - Heavy per-frame Search overlay `PreDraw` DOM-thrash & async RenderEffect blur bitmap (clean dark/light scrim behind `OmniboxSuggestionsContainer` + `BoneImeSync`).
  - Synchronous UI-thread `PackageManager` "Open in App" IPC in Control Center.

## Real Bugs Caught & Fixed During Rewrite + Emulator Audit
1. **Stale domain flash on 2D slight-up+sideways settle** (`BoneSwitcherLayout.notifyProgress`): stopped clearing `slide` early while `sw == 0 && mBarMode == MODE_NONE` before `finishToPage()` switched tabs.
2. **API 35 duplicate Back dismissal** (`BoneUiKit.createDialog` + `BoneSheetHost.PageStack.pop`): removed duplicate `OnKeyListener(KEYCODE_BACK)` alongside `OnBackInvokedDispatcher` and guarded `pop()` while `mPopping`, so System Back from History/Downloads returns to Control Center Home instead of dismissing the entire sheet.
3. **Search scrim z-order dimming suggestions** (`BoneSearchController.showScrim`): inserted scrim strictly behind both `OmniboxSuggestionsContainer` and `mControls` (`scrimTargetIndex`) so suggestion cards render at full contrast.
4. **Control Center `OnPreDrawListener` presentation & switcher settle tail** (`BoneSheetHost.show()`, `BoneSwitcherLayout.updateLayout()`): moved frame-0 presentation out of `onLayout()` into `OnPreDrawListener` and tightened switcher close tail (`0.015f`) so dock taps immediately after dragging down from Recent Tabs are never swallowed.
5. **Settings root pruning ghost animation** (`BoneSettings`): added `list.setItemAnimator(null)`, `onFragmentStarted`, and `list.post(() -> prune(f))` so removed Google rows never flash or leave blank cards.
6. **Orphan pin leak** (`BonePinStore`): replaced manual CSV prefs with `SharedPreferences.getStringSet` and pruned dead pin IDs on sync.
7. **Jan-1 year-rollover History/Downloads date bucket bug** (`BoneFormatters.dateBucket`): uses `java.time.LocalDate` local midnight math instead of `dayOfYear` subtraction.

## Emulator Verification (`dev-x64` on `bone_audit` API 35 AVD)
- Walkthrough video (Hoard): `https://hoard.sharath.page/t/s/f/424z7/bone-v5-lean-walkthrough.mp4`
- Verified frame-by-frame with **zero logcat exceptions**:
  - Horizontal swipe & 2D slight-up+sideways swipe with 1:1 domain slide and zero stale flash.
  - Recent Tabs 3-bucket switcher (`Tabs | Private | Closed`) + drag-down return.
  - Dark & Light Control Center: live dock handoff, History slide + `< Back`, Downloads slide + System Back, upward expand tray, single-motion dismiss.
  - Search overlay: crisp high-contrast suggestion cards over dark scrim.
  - Tab pinning: Control Center `Pin` → immediate dock pin badge → Recent Tabs `"Pinned · github.com"` continuity → swipe-up bounce-back protection.
  - Settings: cleanly pruned Obsidian root (`Brave` search, zero Google clutter), `Appearance → Accent color` 8-swatch spring sheet, `Tabs and tab groups → Auto-close inactive tabs` spring sheet.
