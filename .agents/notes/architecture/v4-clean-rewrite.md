# Bone v4 Clean Architecture Rewrite

## Goals & Score Rule
Rewrite the ~21k-line flat Java UI layer (`org.chromium.bone`) accumulated across v3.0–v3.7 into small, cohesive, single-responsibility modules with fast host-JVM unit tests — reducing net maintained LOC while keeping **100% of v3.7's physical continuity & visual design** and **zero upstream Chromium patch churn**.

## Verified Scorecard (`main` `1bb0075` → `refactor/bone-v4-architecture`)
- **Bone Java LOC**: `21,044` → `19,977` (**`-1,067` net lines**; `>4,450` lines of duplicated legacy UI, icons, dialogs, springs, parsers, and dead code eliminated, replaced by lean shared core & UI-kit modules).
- **Deleted dead / redundant files**: `BonePinDockView.java` (`-438 L`), `BoneSpring.java` (`-65 L`), plus 15+ duplicated inner Canvas icon classes and 5 divergent modal dialog implementations.
- **Biggest module reductions**:
  - `BoneControlCenter`: `1,897` → `791` (`-1,106 L`)
  - `BoneQrSheet`: `1,626` → `819` (`-807 L`)
  - `BoneDownloadsSheet`: `1,626` → `1,043` (`-583 L`)
  - `BoneHistorySheet`: `1,238` → `724` (`-514 L`)
  - `BoneMenu`: `621` → `375` (`-246 L`)
  - `BoneChromeView`: `1,563` → `1,339` (`-224 L`)
  - `BoneDockView`: `888` → `685` (`-203 L`)
  - `BonePinStore`: `507` → `317` (`-190 L`)
  - `BoneSettings`: `941` → `794` (`-147 L`)
  - `BoneSearchController`: `1,342` → `1,263` (`-79 L`)
- **Upstream Chromium patches**: `0` patches added or modified.
- **Host-JVM unit tests**: `scripts/test_core.sh` — 20 tests passing in `<100 ms` with zero Android/GN build dependency.
- **Emulator walkthrough verified** (`dev-x64` on `bone_audit` API 35 AVD, zero logcat exceptions): pure horizontal swipe, 2D slight-up+sideways swipe, Recent Tabs lift + bucket scrub + drag down, Dark & Light Control Center + History/Downloads zero-overlap slides + expand/single-motion dismiss, Search overlay, and upgraded Settings Accent spring sheet.

## Implemented Package Architecture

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
└── org.chromium.bone.data
    └── BoneQrPayloadParser.java   # pure URL/Wi-Fi/vCard/MeCard classifier + DISALLOWED_SCHEMES guard

//bone/android:ui_java (Android Views + //base, zero chrome_java deps; public_deps = [ ":core_java" ])
├── org.chromium.bone.motion.SpringDriver
├── org.chromium.bone.ui
│   ├── BoneTheme.java             # single dark/light/incognito palette, typography, spacing & density tokens
│   ├── BoneSurfaces.java          # unified bottom-sheet, floating-card, rounded-card, and ripple drawables
│   ├── BoneIconDrawable.java      # single vector glyph registry (replaces 15+ duplicated Canvas icon classes)
│   ├── BoneUiKit.java             # dragHandle, iconCircleButton, groupedCard, actionPill, emptyState, QrBubble
│   ├── BoneBitmapContrast.java    # monochrome favicon contrast detector (shared by Search & History)
│   ├── BoneDialogWindow.java      # edge-to-edge API 35 translucent Dialog + predictive Back
│   ├── BoneSheetHost.java         # unified spring modal sheet (BOTTOM_DOCKED, DOCK_ANCHORED_EXPANDABLE, FLOATING_CARD)
│   ├── BonePageStack.java         # zero-overlap full-width side-by-side navigation viewport
│   └── SheetPage.java             # clean sub-page contract implemented by History & Downloads
└── org.chromium.bone.{BoneAccent, BoneBar, BoneHaptics, BoneImeSync, BoneMenu, BoneToast}

//chrome/android:chrome_java (bone_chrome_java_sources — thin Chromium adapters & upstream-hooked facades)
├── org.chromium.bone.data.BoneSiteControls   # Ad Shield, Darken, Desktop, Pin, installed non-browser app resolver
└── Upstream-hooked public facades kept ABI-stable:
    BoneAppMenu, BoneBrowser, BoneChromeView, BoneContextMenu, BoneControlCenter, BoneDockView,
    BoneDownloadsSheet, BoneEmptyTabPage, BoneHistorySheet, BonePinStore, BoneQrSheet,
    BoneSearchController, BoneSettings, BoneSwitcherLayout, BoneSwitcherSceneLayer, BoneThumbnails
```

## Real Bugs Fixed During the Rewrite
1. **Jan-1 year-rollover History bucket bug** (`BoneFormatters.dateBucket`): replaced `dayOfYear` subtraction with `Calendar`-based local midnight math so Dec 31 → Jan 1 classifies as `"Yesterday"`.
2. **Control Center frame-0 window-inset jump** (`BoneSheetHost.show()`): seeded system-bar insets synchronously from the host Activity window before the first measure/layout pass so bottom nav padding never pops `+63px` mid-open.
3. **Post-`finishToPage()` stale frame update** (`BoneSwitcherLayout.updateLayout()`): guarded with `if (!isActive()) return;` after `finishToPage()` so `updateViews()`/`notifyProgress()` never execute on a torn-down switcher layout.
4. **SegmentPill drag state isolation** (`BoneSwitcherLayout`): introduced `mPillDragging` so `SegmentPillView` stops mutating `mBarMode` owned by the browsing-bar swipe handler.
5. **Upgraded standalone Downloads & Settings pickers**: both now run on `BoneSheetHost(BOTTOM_DOCKED)` with full-body spring drag-to-dismiss and API 35 predictive Back.
