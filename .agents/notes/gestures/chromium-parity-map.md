---
name: Chromium parity map for the Arc baseline
description: For each Arc Search baseline behaviour, what Chrome Android already does at 159.0.8154.58, behind which flag/pref/GN arg, and the smallest change that gets Bone there; hardest gaps with hook points; zero-code flag flips (researched 2026-12-09)
---

Tags: **[read]** = seen in source at the pin. **[inferred]** = reasoning, not verified in source or on a device.
Paths are under `chromium/src/`. "CFL.java" = `chrome/browser/flags/android/java/src/org/chromium/chrome/browser/flags/ChromeFeatureList.java`,
"cfl.cc" = `chrome/browser/flags/android/chrome_feature_list.cc`. Sizes: XS < 10 upstream lines, S < 50 lines total,
M = days (some //bone code), L = new UI in //bone, weeks.

## Read this first: two things change every row

1. **Non-branded builds apply `testing/variations/fieldtrial_testing_config.json` by default** [read:
   `components/variations/service/BUILD.gn:14-28`, `variations_field_trial_creator.cc:144-156`]. 547 studies list
   `android`. The first arm turns on, among others, `AndroidBottomBar` (with education, Gemini toggle),
   `BrowserControlsExtraHideGestures`, `Glic*`, `HomeButtonRemoval`, `EnableSwipeToSwitchPane`,
   `ClankGlicContextMenu` [read: parsed the JSON]. So a plain Bone build would ship Google's experiment arms.
   Set GN `disable_fieldtrial_testing_config = true` in release args and choose every default explicitly.
2. **Java cached flags lag one run.** `CachedFlag.isEnabled()` reads SharedPreferences
   `Chrome.Flags.CachedFlag.<Name>` written from native on the previous run, else the Java default in CFL.java
   [read: `components/cached_flags/.../CachedFlag.java:99-130`]. A native-only override shows up on the second
   launch. Any override of a `CachedFlag`/`Cached*FeatureParam` must also seed those keys before first read (see
   "Where to override").

## Device check (2026-12-09) — where the emulator disagreed

Checked on the `bone_arc` emulator (software GPU, so timing is not representative); details and recordings in
`bottom-bar-status.md`.

- **Init hook timing** (item 9 below): `ApplicationInitHook` runs after native load and FeatureList creation in
  non-branded builds, so command-line features set there were ignored. Fixed by a reorder patch in
  `SplitCompatApplication`; see `config/feature-flags.md`.
- **`AndroidBottomBar` + bottom omnibox = two stacked rows**, and with the bar on the omnibox row also gets a back
  button and Share. Bone turns the bar off and uses the bottom toolbar alone (one row: address, Tabs, Menu).
- **`show_domain_only` needs the bottom bar on** (`IsToolbarUiRefactorEnabled()` in
  `location_bar_model_android.cc`), not just the param. Bone has its own 4-line hook.
- Sideways swipe on the bottom toolbar: works, page follows the finger, ±1 tab. Past the last tab: rubber band
  (now a Bone hook opens a new tab with search focused).
- Swipe up on the bottom toolbar: opens the Hub, but as a jump once past a threshold, not finger-following.
- Swipe down on it (`BrowserControlsExtraHideGestures`): hides the bar in place. Works.
- Scroll: bar hides completely on scroll down, returns on scroll up. No shrunken state.
- Pull-to-refresh: works, spinner follows the pull, reload on release.
- System back gesture (gesture nav): goes back in history; on the emulator it shows the arrow bubble, no
  previous-page preview.
- The toolbar jumps to the **top** on the NTP and whenever the omnibox is focused (as read in
  `calculateStateTransition`), so on the NTP the bottom of the screen is empty and bottom swipes hit the page.

## Parity table

| Baseline behaviour | Upstream at the pin | Flag / pref / arg, default, where | Verdict | Size |
|---|---|---|---|---|
| Bottom bar with tabs, +, menu; no URL | **New `AndroidBottomBar`**: a bottom app bar layer (`LayerType.BOTTOM_APP_BAR`) with Home, Gemini (GLIC), **New tab in the centre**, Tab switcher, App menu; no URL [read: `BottomBarCoordinator.createActionConfigs`, `bottom_bar_layout.xml`]. Hidden while omnibox focused or Hub showing [read: `BottomBarMediator:233`]. Buttons not user-configurable except Gemini toggle (`BOTTOM_BAR_GLIC_BUTTON_ENABLED`) and Home (follows homepage on/off). Separate from address-bar position. | Feature `AndroidBottomBar` DISABLED (cfl.cc:727; CachedFlag default false CFL.java:1033). Params CFL.java:2133-2192: `default_user_enabled` true, `education_enabled` true, `keep_app_menu_in_toolbar` false, `show_glic_setting_toggle` true, `show_update_badge` true, `bottom_bar_height_dp` 56 (48-60), `ntp_scroll_off_enabled` true, `show_bottom_bar_on_gts` false. User pref `BOTTOM_BAR_ENABLED` (SharedPrefs). Phones only (`BottomBarConfigUtils.isBottomBarEligible`). | **Not used (device, 2026-12-09):** stacks under the bottom omnibox as a second row. Config for Chrome's order (Home, Gemini, +, Tabs, Menu → with Home/Gemini off: +, Tabs, Menu). Arc order (Tabs, +, Menu) = small hook: reorder `createActionConfigs` + resource overlay of `bottom_bar_layout.xml` (`resource_overlay = true`, `build/config/android/rules.gni:739`) [inferred that centring logic copes] | S |
| Address bar at bottom | Omnibox row can sit at the bottom (`ToolbarPositionController`). Default top. Moves to **top** whenever NTP-with-fakebox, Hub, omnibox focus or find-in-page shows [read: `calculateStateTransition`]. `show_domain_only` param shows domain only [read: chrome_feature_list.h:404], **but only while the bottom app bar is on** (`IsToolbarUiRefactorEnabled()`, device-confirmed). | SharedPrefs `Chrome.Toolbar.TopAnchored` + local state `omnibox.is_omnibox_in_bottom_position` (default false, `omnibox_prefs.cc:55`); neither set → `AddressBarPreference.DEFAULT_POSITION_AND_SOURCE = TOP_SETTINGS` [read]. A pref *default* does not count as "set" [inferred from `HasPrefPath` semantics]. | Config: seed `TOOLBAR_TOP_ANCHORED` on first run from //bone (zero upstream lines) | XS |
| Bar collapses on scroll | Both bottom layers (omnibox row and bottom bar) are `DEFAULT_SCROLL_OFF` [read: `ToolbarPositionController:323`, `BottomBarContainerCoordinator:214`], driven on the compositor by cc `BrowserControlsOffsetManager`; views are captured to `ScrollingBottomViewResourceFrameLayout` so they move with the page. Snap on scroll end: `kBrowserControlsScrollSnapAnimation` ENABLED on Android (`cc/base/features.cc:329`). Layers marked `NEVER_SCROLL_OFF` give a min height. | `AndroidToolbarScrollAblation` DISABLED (keep). | Config. A thin "collapsed to domain" strip (Safari/Arc style) is new UI on the min-height mechanism | — / M |
| Swipe bar left/right switches tabs | `ToolbarSwipeHandler` → `ToolbarSwipeLayout`, finger-following, compositor-rendered; ±1 in model order, **no wrap-around**; off on low-end devices [read: `LayoutManagerChrome:442-640`, `ToolbarSwipeLayout:295-323`, `DeviceClassManager:43`]. Attached **only to the omnibox control container** (`ChromeActivity:2737-2742`); works when that row is at the bottom. **`BottomBarView` has no swipe handling** (consumes touches) [read: `BottomBarView.java:67-78`]. | none | Config when omnibox row is at bottom. Hook to give the bottom bar the same `SwipeHandler` (attach `SwipeGestureListener` in `ToolbarManager.enableBottomBar` or `ChromeActivity:2741`) | XS |
| Swipe up on bar → tab switcher; swipe down hides bar | With toolbar at bottom, swipe **up** opens Hub, swipe down nothing (`canSwipeToShowTabSwitcher`) [read]. With `BrowserControlsExtraHideGestures`, the opposite swipe hides controls (`canSwipeToHideControls`) [read]. | `BrowserControlsExtraHideGestures` DISABLED (`cc/base/features.cc:354`, Java MutableFlag CFL.java:1824) | Config | — |
| Launch with keyboard up (toggleable) | `StartSurfaceReturnTime` shows an NTP on launcher start after N s; `AndroidOmniboxFocusedNewTabPage` focuses the omnibox on new NTPs but **only for explicit user launches** (`TabLaunchTypeUtils.isExplicitUserNtpLaunch` excludes `FROM_STARTUP`) [read: `NewTabPageCreationTracker:61`, `TabLaunchTypeUtils:432`]. | `StartSurfaceReturnTime` cached ON; param `start_surface_return_time_on_tablet_seconds` 14400, used on phones too (`ReturnToChromeUtil.shouldShowTabSwitcher`) [read]. `AndroidOmniboxFocusedNewTabPage` DISABLED (cfl.cc:753). | Config (param 0, flag on) + XS hook to also focus on the startup NTP; toggle = one Bone setting writing the param seed | XS |
| Long-press + for voice | Bottom-bar actions are `PropertyModel`s in `ActionRegistry`; `ActionButtonBinder` honours `ON_LONG_PRESS_CALLBACK` [read: `ActionButtonBinder:73`]. `NEW_TAB` press set in `ToolbarManager.initializeWithNative` (`:2768-2777`). Voice = `VoiceRecognitionHandler` → system `RecognizerIntent` (needs a recognizer app; `VoicePlateIntegration` has no public impl) [read]. | none | Small hook: //bone sets `ON_LONG_PRESS_CALLBACK` on `ActionId.NEW_TAB` | S |
| "New tab" = search field over current page | Chrome opens an NTP (`TabCreatorUtil.launchNtp`). Omnibox already supports commit-to-new-tab (`OmniboxLoadUrlParams.openInNewTab`, decided in `AutocompleteMediator:833,1569`) [read]. Focusing omnibox **forces the bar to top** [read: `ToolbarPositionControllerTest.testUpdatePositionChangesWithOmniboxFocusState`], though dropdown/keyboard code already lays out for a bottom bar (`OmniboxSuggestionsDropdownEmbedderImpl:333,446`, `ToolbarPositionController:776`) [read]. | none | Small hooks: (1) override NEW_TAB press → focus omnibox empty, (2) `|| bone pending` in the two `openInNewTab` expressions, (3) keep-bottom-on-focus predicate in `calculateStateTransition` [inferred to work end-to-end] | M |
| NTP replacement / removal | NTP is a native page. Feed off automatically when DSE ≠ Google (`FeedSurfaceMediator:172` writes `ENABLE_SNIPPETS_BY_DSE = isDefaultSearchEngineGoogle`) [read]. `ChromeNativeUrlOverriding` DISABLED. | — | With the hook above the NTP is rarely seen; leave it | — |
| Auto-archive inactive tabs | **Shipped** (tab declutter, no feature gate). Enabled by default on phones (`!BuildConfig.IS_FOR_TEST`), 21 days, settings radio 0/7/14/21 days, auto-delete 90 days off by default, duplicate-tab archiving on phones [read: `TabArchiveSettings.java`, `TabArchiveTimeDeltaPreference:32`]. Passes at tab-model init and every **7 days** (`getDeclutterIntervalTimeDeltaHours`), skipped if user "inactive" [read: `TabArchiverImpl:110-150,722-742`]. UI: archived-tabs card in Hub → `ArchivedTabsDialogCoordinator` (restore/close/select, **no search**) [read]; omnibox/Hub search does not cover archived tabs [read: no `archiv` in omnibox sources]. | SharedPrefs `TAB_DECLUTTER_ARCHIVE_TIME_DELTA_HOURS` (hours!), `TAB_DECLUTTER_ARCHIVE_ENABLED` | Default 1 day = seed pref (zero code). Arc's 12h/1d/3d/7d/30d = XS patch of options array + strings. Shorter recheck interval = XS. Searchable archive = M | XS / M |
| Incognito hidden from switcher and history | Incognito tabs live in their own Hub pane; no history [read: `PaneId.INCOGNITO_TAB_SWITCHER`]. | — | Config (already) | — |
| Swipe anywhere on page for back/forward | Web pages: `OverscrollRefresh::OnOverscrolled` starts history nav only for swipes starting within 24 dp of an edge **and only when the system is not in gesture navigation** (touchpad swipes work anywhere) [read: `ui/android/overscroll_refresh.cc:115-145`]. Native pages: `NavigationHandler.shouldTriggerUi`, 24 dp edges [read]. In gesture-nav mode back is the system back + predictive-back transition (`enableOnBackInvokedCallback="true"`, transitions if RAM ≥ threshold) → **no forward gesture at all** on most phones [read + inferred]. Overscroll-based trigger only fires when the page can't scroll horizontally, which limits accidental fires. | `AndroidTouchpadOverscrollHistoryNavigation` ENABLED (touchpad only) | Small hook: one condition in `overscroll_refresh.cc` and one in `NavigationHandler.shouldTriggerUi` → `bone::` predicate (+ setting) | S |
| Swipe right on first page archives tab; opposite swipe undoes | None. Back with no history → `BackPressHandler.Type.MINIMIZE_APP_AND_CLOSE_TAB` [read]; edge swipe with nothing to go back shows a glow (`canNavigate` false) [read]. | — | Hook in `NavigationHandler` release path and the minimize/close handler → //bone archive + snackbar undo | M |
| Carousel switcher, swipe up closes | Hub with grid only; `TabListMode` has GRID, BOTTOM_STRIP, VERTICAL; carousel and list are `_DEPRECATED` [read]. Grid closes on horizontal swipe (`TabSwipeHandler.getSwipeFlags` START\|END) and scrolls vertically, so swipe-up-close conflicts with grid scroll. Panes pluggable via `PaneListBuilder.registerPane` but `PaneId` is a fixed IntDef [read]. Pane swipe: `EnableSwipeToSwitchPane` DISABLED. | `DisableGridTabSwitcher` (large screens only) | New UI in //bone: own pane/layout reusing `TabListMediator` data; hook to register it in `ChromeTabbedActivity:1323` | L |
| Flick up on tab button toggles last two tabs | None [read: no such gesture in `TabSwitcherActionProvider`]. | — | Small hook on the TAB_SWITCHER action view + MRU lookup in //bone [inferred] | S |
| Tab groups, close gestures, undo | Groups, swipe-close, undo snackbar all present [read: `tab_management/`]. | — | Config | — |
| Reader mode | `ReaderModeManager`: toolbar contextual page action on regular tabs, message on incognito/CCT; distilled view in a bottom sheet; a11y pref "Simplified view" forces offer (`Pref.READER_FOR_ACCESSIBILITY`) [read]. Distiller renamed `components/web_distiller`. | Pref `reader_for_accessibility` false | Config (+ an app-menu entry if wanted) | — / S |
| Link preview on long-press | Context menu item "Preview page" → ephemeral tab bottom sheet; on unless low-end (`EphemeralTabCoordinator.isSupported`) [read]. | — | Config. Peek directly on long-press = S hook in context menu | — / S |
| Pull-to-refresh on release, cancellable | Same: refresh fires in `SwipeRefreshLayout.release` only if past threshold; pulling back cancels [read: `third_party/android_swipe_refresh/.../SwipeRefreshLayout.java:554-561`]. Respects `overscroll-behavior`. Off only via `--disable-pull-to-refresh-effect`. | — | Config (none) | — |
| Force dark | `DarkenWebsitesCheckboxInThemesSetting` adds the checkbox in Theme settings; per-site via content setting `AUTO_DARK_WEB_CONTENT` [read]. Blink `WebContentsForceDark` global. | DISABLED (`components/content_settings/core/common/features.cc:14`) | Config | — |
| Per-host desktop mode | Content setting `REQUEST_DESKTOP_SITE` with site exceptions [read: mojom:271]. | default on | Config | — |
| Predictive back, 120 Hz | Predictive back on [read: manifest:240]. 120 Hz not checked. | — | Config | — |
| Ads, trackers, cookie banners | None upstream [read: no cookie-banner code]. | — | Ad-block plan (`adblock/integration-plan.md`, cookie lists, `$removeparam`) | L (planned) |
| Share strips URL trackers | None upstream [read: grep for tracking-param stripping found only Google's own `utm` use]. | — | S hook in share path calling //bone stripper | S |
| Pinch to summarize | AI, dead in Arc too. Out of scope. | — | — | — |

Count: of 24 behaviour rows (excluding out-of-scope), **11 are config only** (flag, pref seed, param, or already
upstream), **8 are small hooks** (XS/S, one or two upstream lines into //bone), **4 need real //bone UI or logic**
(search-in-place M, first-page archive M, searchable archive M, carousel L), plus ad block (separate plan).

## Hardest gaps and the hooks I would use

1. **Superseded (device, 2026-12-09): Bone uses the bottom-anchored toolbar alone, not Chrome's bottom bar**
   (two rows on device; see `bottom-bar-status.md`). Original text kept for the reasoning:
   **Arc bar = Chrome's bottom bar with Arc's gestures.** Don't build a new bar. Enable `AndroidBottomBar`
   (Home and Gemini hidden → +, Tabs, Menu). Hooks:
   - `ToolbarManager.enableBottomBar()` (`chrome/android/.../toolbar/ToolbarManager.java:2658`): one call
     `BoneBottomBar.attach(bottomAppBarContainer, mLayoutManager.getToolbarSwipeHandler(), mActionRegistry)` that
     adds the swipe listener and later overrides NEW_TAB press/long-press. Must run after
     `initializeWithNative` sets `ON_PRESS_CALLBACK` (`:2771`), or the override is overwritten [read order;
     inferred fix].
   - Arc order (tabs left) = reorder in `BottomBarCoordinator.createActionConfigs` + layout overlay. Optional.
   - Hide the omnibox row on web pages (Arc shows no URL) = new visibility rule in `ToolbarPositionController`
     layer visibility; larger, and losing the URL has security cost. Recommend instead: omnibox row at bottom with
     `show_domain_only=true`, both rows scroll off together.
2. **Search in place.** Three short hooks: NEW_TAB press → `LocationBarCoordinator.setUrlBarFocus(...)` with empty
   text and a //bone "pending new tab" flag; `AutocompleteMediator` `openInNewTab` (`:833`, `:1569`) ORs that
   flag; `ToolbarPositionController.calculateStateTransition` keeps BOTTOM on focus when a //bone predicate says
   so. Dropdown already handles BOTTOM [read]; how it looks above the keyboard is unverified on device.
3. **Swipe-anywhere history nav + first-page archive.** `ui/android/overscroll_refresh.cc:136` add
   `|| bone::SwipeAnywhereEnabled()` for touchscreen (still requires overscroll, still honours
   `overscroll-behavior-x`); `NavigationHandler.shouldTriggerUi` same for native pages. First-page archive: in
   `NavigationHandler` when `canNavigate(false)` is false at release, and in the
   `MINIMIZE_APP_AND_CLOSE_TAB` back handler, call //bone to archive (move to archived model via
   `TabArchiver`-style path) and show undo. Gesture-nav phones keep system back at the edges; mid-page swipes
   become Bone's.
4. **Carousel switcher.** Only real L item. Grid scroll axis makes swipe-up-close impossible there. A Bone pane
   (horizontal `RecyclerView` over `TabListMediator`'s model, ItemTouchHelper UP to close) registered by a hook
   at `ChromeTabbedActivity:1323` in place of `PaneId.TAB_SWITCHER`. Hub shrink/expand animation and back
   handling come free [inferred]. Defer until the bar and nav gestures feel right on device.

## Flag flips with the most for zero code

All via the //bone init hook below (no upstream lines once that hook exists):

- GN: `disable_fieldtrial_testing_config = true` (stop inheriting 547 experiment arms).
- ~~Enable `AndroidBottomBar`~~ (dropped after the device check: two rows; Bone disables it) with `education_enabled=false`, `show_glic_setting_toggle=false`,
  `show_update_badge=false`, `default_user_enabled=true`, `show_domain_only=true`.
- Seed `Chrome.Toolbar.TopAnchored` = bottom (address bar at bottom, swipe-up-for-tabs, swipe-sideways-for-tabs
  all on the bottom row).
- Enable `BrowserControlsExtraHideGestures` (swipe down on bar hides it).
- Enable `AndroidOmniboxFocusedNewTabPage`; `StartSurfaceReturnTime` param
  `start_surface_return_time_on_tablet_seconds=0` if Bone wants search-on-launch.
- Seed `TAB_DECLUTTER_ARCHIVE_TIME_DELTA_HOURS=24`.
- Enable `DarkenWebsitesCheckboxInThemesSetting`, `EnableSwipeToSwitchPane`.
- Disable `Glic`, `ClankGlicContextMenu`, `HomeButtonRemoval` stays off (home pref off instead),
  `omnibox::kAim3pEntrypoint` (ENABLED by default; with a non-Google DSE it alone gates the AI Mode entrypoint,
  `omnibox_field_trial.cc:659`) [read gate; UI effect inferred], `PriceChangeModule`.
- Pref default `signin.allowed=false` (`primary_account_manager.cc:346`); all sign-in promos check it via
  `SigninManagerImpl.isSigninAllowed` [read].

## Where to override defaults (item 9)

Best to worst:

1. **Java `ApplicationInitHook` via `@ServiceImpl`** — **needs a reorder patch (device, 2026-12-09)**: upstream
   calls it after the native FeatureList exists in non-branded builds. Originally thought zero upstream lines; needs the //bone Java target in the
   APK deps (one GN line, unless a dep slot exists [inferred]). Runs in `SplitCompatApplication.attachBaseContext`
   after `CommandLineInitUtil.initCommandLine` [read: `SplitCompatApplication.java:284`]. There it can:
   - append `--enable-features=AndroidBottomBar:default_user_enabled/true,...` and `--disable-features=...` to
     the Java `CommandLine`; Java args are copied to native in `CommandLine.switchToNativeImpl` [read], and
     `VariationsFieldTrialCreator` applies command-line features first, so they win over seed and testing config
     [read: `variations_field_trial_creator.cc:305-313`];
   - seed `Chrome.Flags.CachedFlag.<Name>` and `Chrome.Flags.FeatureParamCached.<Feature>:<param>` so first run
     matches [read key formats]; seed app prefs only if absent (toolbar position, bottom bar, archive hours).
   - Caveats [inferred]: chrome://flags also writes `--enable-features`; check merging on device; overrides show in
     chrome://version.
   Other ServiceLoader hooks with no upstream impl: `ProcessInitializationHandler` (subclass; pre/post-native and
   per-profile init, `ProcessInitializationHandler.java:200`), `AppHooks` [read].
2. **C++ `ChromeBrowserFieldTrials::RegisterFeatureOverrides`** (`chrome/browser/chrome_browser_field_trials.cc:136`):
   one-line call into `//bone`. Enable/disable only (`variations::FeatureOverrides` has no params) and lower
   precedence than command line, seed and testing config [read]. Fine for native-only flags.
3. **Pref defaults**: one-line hooks in `RegisterProfilePrefs` / `RegisterLocalState`
   (`chrome/browser/prefs/browser_prefs.cc:2111`, `:1783`) calling `registry->SetDefaultPrefValue`
   (`components/prefs/pref_registry.h:99`). Covers `signin.allowed`, `reader_for_accessibility`, etc.
   **Correction (2026-12-09):** `browser_prefs.cc` is too early for prefs registered by keyed services
   (`signin.allowed` comes from `IdentityManagerFactory`); Bone hooks the end of `RegisterProfilePrefs` in
   `chrome/browser/profiles/pref_service_builder_utils.cc`. See `config/feature-flags.md`.
4. Editing Java defaults in CFL.java or C++ `BASE_FEATURE` lines: avoid; those files churn every milestone.

## Things to turn off or hide (item 10)

| Surface | Mechanism | Kind |
|---|---|---|
| Google experiment arms | `disable_fieldtrial_testing_config = true` | GN arg |
| Sign-in / sync promos (NTP, bookmarks, recent tabs, autofill, toolbar sign-in button) | `signin.allowed` default false | pref default (hook 3) |
| First-run (ToS, sign-in, metrics) | `--disable-fre` from hook 1, then Bone's own onboarding [inferred acceptable] | command line |
| Discover feed | automatic with Brave default (`ENABLE_SNIPPETS_BY_DSE`) | none |
| Gemini (Glic button, context menu, bottom bar slot) | `Glic`, `ClankGlicContextMenu` off (testing config turns them on; **`Glic` is also on by default on Android**, `chrome_features.cc:541`, corrected 2026-12-09); needs sign-in anyway [inferred] | flag |
| AI Mode entrypoint for 3P DSE | `omnibox::kAim3pEntrypoint` off | flag |
| Price tracking / commerce NTP module | `PriceChangeModule` off; commerce needs sign-in [inferred] | flag |
| Lens, HaTS surveys, Read Aloud, voice plate, Google help | `ServiceLoaderUtil.maybeCreate` with no public impl → absent [read list; inferred hidden] | none |
| Bottom bar education / IPH | `AndroidBottomBar` param `education_enabled=false` | param |
| Home button | homepage pref off (keeps + centred) | pref |
| Default-browser promo | keep (`DefaultBrowserPromoAndroid2` ENABLED) | — |

## Open questions for the owner

- Address bar row at the bottom with domain only (safer, near-zero code) vs Arc's URL-less bar (custom
  visibility rule, phishing cost). Recommendation: domain only.
- Search-on-launch every cold start, or only after N hours (Chrome's 4 h default)?
