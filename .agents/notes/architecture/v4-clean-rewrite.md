# Bone v4 Clean Architecture Rewrite

## Goals & Score Rule
Rewrite and deeply consolidate the ~21k-line flat Java UI layer (`org.chromium.bone`) accumulated across v3.0–v3.7 into small, cohesive, single-responsibility packages with fast host-JVM unit tests — aggressively reducing net maintained LOC while keeping **100% of v3.7's physical continuity, gestures, and visual design** and **zero upstream Chromium patch churn**.

## Verified Scorecard (`main` `1bb0075` → `refactor/bone-v4-architecture`)
- **Bone Java LOC**: `21,044` → `15,496` (**`-5,548` net lines / `-26.4%`** across 44 cohesive files in 6 packages; zero upstream Chromium patches touched).
- **Deleted dead / redundant files**: `BonePinDockView.java` (`-438 L`), `BoneSpring.java` (`-65 L`), plus 15+ duplicated inner Canvas icon classes, 5 divergent modal dialog implementations, and dead `BoneAppMenu`/`BonePinStore`/`BoneBar`/`BoneDockView`/`BoneSearchController`/`BoneMenu`/`BoneIconDrawable` branches.
- **Per-module reductions (`main` → v4)**:
  - `shell/BoneControlCenter`: `1,897` → `550` (`-1,347 L`, `-71%`)
  - `BoneSwitcherLayout`: `3,712` → `2,473` (`-1,239 L`, `-33%`)
  - `qr/BoneQrSheet`: `1,626` → `581` (`-1,045 L`, `-64%`)
  - `BoneDownloadsSheet`: `1,626` → `820` (`-806 L`, `-50%`)
  - `BoneHistorySheet`: `1,238` → `553` (`-685 L`, `-55%`)
  - `shell/BoneChromeView`: `1,563` → `999` (`-564 L`, `-36%`)
  - `shell/BoneSearchController`: `1,390` → `973` (`-417 L`, `-30%`)
  - `BoneBrowser`: `1,581` → `1,200` (`-381 L`, `-24%`)
  - `shell/BoneDockView`: `888` → `511` (`-377 L`, `-42%`)
  - `ui/BoneMenu`: `621` → `277` (`-344 L`, `-55%`)
  - `BoneSettings`: `941` → `622` (`-319 L`, `-34%`)
  - `switcher/BonePinStore`: `507` → `254` (`-253 L`, `-50%`)
  - `qr/BoneQrScanner`: `701` → `526` (`-175 L`, `-25%`)
  - `BoneAppMenu`: `126` → `74` (`-52 L`, `-41%`)
- **Upstream Chromium patches**: `0` patches added or modified (`git diff main -- patches/` is empty).
- **Host-JVM unit tests**: `scripts/test_core.sh` — **20 passed, 0 failed (<80 ms)** with zero Android/GN build dependency.
- **Defaults check**: `python3 scripts/check_defaults.py` — `DEFAULTS_OK 21 features, 5 params`.
- **Emulator walkthrough verified** (`dev-x64` on `bone_audit` API 35 AVD, zero logcat exceptions): pure horizontal swipe, 2D slight-up+sideways swipe with 1:1 domain slide, Recent Tabs lift + bucket scrub (`Tabs | Private | Closed`) + drag down, Dark & Light Control Center (live dock lift, History/Downloads zero-overlap side-by-side slides, system Back, expand, single-motion dismiss), Search overlay, and Settings (`Appearance` → `Accent color` spring sheet, `Tabs and tab groups` → `Auto-close inactive tabs` spring sheet).

## Implemented 6-Package Architecture

```
//bone/android:core_java (pure Java, zero Android/Chrome deps — host-JVM tested via scripts/test_core.sh)
├── org.chromium.bone.motion
│   ├── Spring1D.java              # K=230, Z=0.9 spring + 3x substep + dt clamp + tail snap + shift
│   ├── MathCurves.java            # clamp, lerp, smoothstep, easeOutQuad, argbLerp
│   ├── VelocityEstimator.java     # unified Ema + Windowed velocity trackers
│   └── DragSheetReducer.java      # 1-stage & 2-stage dock-anchored sheet pose, release, dismiss math
├── org.chromium.bone.ui
│   └── BoneFormatters.java        # cleanHost, stripWww, rollover-safe dateBucket, formatBytes, formatRemaining
├── org.chromium.bone.shell
│   └── ShellStateReducer.java     # v3.7 sw ramps, dock pose, DomainSlidePose, ToolbarSwipeShadow
├── org.chromium.bone.switcher
│   └── DeckGeometry.java          # FrameMetrics, CardPose, hitTestCard, domainSlide, dockMotion, planThumbnails
└── org.chromium.bone.qr
    └── BoneQrPayloadParser.java   # pure URL/Wi-Fi/vCard/MeCard classifier + DISALLOWED_SCHEMES guard

//bone/android:ui_java (Android Views + //base, zero chrome_java deps; public_deps = [ ":core_java" ])
├── org.chromium.bone.motion.SpringDriver
├── org.chromium.bone.ui
│   ├── BoneAccent.java            # accent palette tokens, persistence, change listeners
│   ├── BoneBitmapContrast.java    # monochrome favicon contrast detector (shared by Search & History)
│   ├── BoneHaptics.java           # unified haptic feedback & armed-threshold helper
│   ├── BoneIconDrawable.java      # single vector glyph registry (replaces 15+ duplicated Canvas icon classes)
│   ├── BoneMenu.java              # floating anchor context menu on BoneSurfaces + BoneIconDrawable
│   ├── BonePageStack.java         # zero-overlap full-width side-by-side navigation viewport
│   ├── BoneSheetHost.java         # unified spring modal sheet (BOTTOM_DOCKED, DOCK_ANCHORED_EXPANDABLE, FLOATING_CARD) + Page contract
│   ├── BoneSurfaces.java          # unified bottom-sheet, floating-card, rounded-card, and ripple drawables
│   ├── BoneTheme.java             # single dark/light/incognito palette, typography, spacing & density tokens
│   └── BoneUiKit.java             # edge-to-edge Dialog helper, dragHandle, iconCircleButton, groupedCard, actionPill, emptyState, searchBar, filterChips, QrBubble
└── org.chromium.bone.{BoneBar, BoneImeSync, BoneToast}

//chrome/android:chrome_java (bone_chrome_java_sources — thin Chromium adapters & upstream-hooked facades)
├── org.chromium.bone.shell.{BoneChromeView, BoneControlCenter, BoneDockView, BoneSearchController, BoneSiteControls}
├── org.chromium.bone.switcher.BonePinStore
├── org.chromium.bone.qr.{BoneQrScanner, BoneQrSheet}
└── org.chromium.bone (17 upstream-hooked entrypoints kept ABI-stable in root package):
    BoneAppMenu, BoneBar, BoneBrowser, BoneContextMenu, BoneDefaults, BoneDownloadsSheet,
    BoneEmptyTabPage, BoneHistorySheet, BoneImeSync, BoneInitHook, BoneOmnibox, BoneSettings,
    BoneSuggestions, BoneSwitcherLayout, BoneSwitcherSceneLayer, BoneThumbnails, BoneToast
```

## Real Bugs Fixed During the Rewrite
1. **`MotionEvent` leak in `BoneSheetHost.DragSheetLayout`**: `addRawMovement()` now recycles temporary `MotionEvent.obtain()` copies immediately after passing them to `VelocityTracker`.
2. **Jan-1 year-rollover History bucket bug** (`BoneFormatters.dateBucket`): replaced `dayOfYear` subtraction with `Calendar`-based local midnight math so Dec 31 → Jan 1 classifies as `"Yesterday"`.
3. **Control Center frame-0 window-inset jump** (`BoneSheetHost.show()`): seeded system-bar insets synchronously from the host Activity window before the first measure/layout pass so bottom nav padding never pops `+63px` mid-open.
4. **Post-`finishToPage()` stale frame update** (`BoneSwitcherLayout.updateLayout()`): guarded with `if (!isActive()) return;` after `finishToPage()` so `updateViews()`/`notifyProgress()` never execute on a torn-down switcher layout.
5. **SegmentPill drag state isolation** (`BoneSwitcherLayout`): introduced `mPillDragging` so `SegmentPillView` stops mutating `mBarMode` owned by the browsing-bar swipe handler.
6. **Upgraded standalone Downloads & Settings pickers**: both run on `BoneSheetHost(BOTTOM_DOCKED)` with full-body spring drag-to-dismiss and API 35 predictive Back.
