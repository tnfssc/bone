---
name: Feature flags and defaults Bone sets
description: Every flag, param, app pref and native pref default Bone sets, with upstream default at 159.0.8154.58, why, and where; how the startup hook applies them and why it had to move; parity-map corrections (built and checked on the emulator 2026-12-09)
---

Tags: **[read]** = seen in source at 159.0.8154.58. **[inferred]** = reasoning, not built or run. **[device]** =
checked on the `bone_arc` emulator (x86_64, Android 16) with a dev-x64 build, 2026-12-09.

**Correction (2026-12-09, [device]):** in patch set 1 no feature switch reached native. Upstream calls
`ApplicationInitHook` at the end of `attachBaseContext()`, but `performBrowserProcessPreloading()` earlier in the same
method loads the native library and, in non-Chrome-branded builds, creates the native FeatureList
(`SplitChromeApplication.loadNativeLibraryAndInitFeatureList`, `InitializeFeatureList.initializeFeatureList()`).
The switches then sat in the native command line (so `chrome://version` showed them) but the FeatureList had none:
`chrome://version/?show-variations-cmd` decoded to an empty disable list and "Variations Source: default seed".
Symptoms seen: Gemini button and panel present with `Glic` "disabled", `show_domain_only` no effect. Java cached
flags were seeded, so Java and native disagreed (Java bottom bar on, native `AndroidBottomBar` off). Fix: patch
`SplitCompatApplication` to call the hook just before `performBrowserProcessPreloading()` (`docs/REBASE.md`).
Verified after the fix: Gemini gone, domain-only shown, focused new-tab omnibox, swipe-down hide all live.

## Where things are set

- Features, params, cached-flag seeds, app prefs: `src/android/java/src/org/chromium/bone/BoneDefaults.java` (data),
  applied by `BoneInitHook.java` through upstream's `ApplicationInitHook` ServiceLoader point, zero upstream lines.
- Native profile pref defaults: `src/browser/bone_pref_defaults.cc`, called from `RegisterProfilePrefs()` in
  `chrome/browser/profiles/pref_service_builder_utils.cc` (patch).
- Search engine: two C++ patches, see `search/brave-default-patch.md`.
- GN: `disable_fieldtrial_testing_config = true` in `config/args/*.gn` (already there) so Bone's defaults are the
  only experiment arms.

How the hook works [read, device]: with Bone's patch, `SplitCompatApplication.attachBaseContext()` calls
`ServiceLoaderUtil.maybeCreate(ApplicationInitHook.class)` in the browser process right after
`CommandLineInitUtil.initCommandLine` and before `performBrowserProcessPreloading()` loads native and builds the
FeatureList. `BoneInitHook` then:

1. Appends Bone's entries to the Java `--enable-features` / `--disable-features` (merging with any already there;
   a feature already named there is left alone, so a developer's command-line file wins). Java switches reach native
   at library load; native `CommandLine` keeps the last value of a repeated switch (no duplicate handler installed).
   `FeatureList::InitFromCommandLine` registers disables first, so a disable beats any enable, chrome://flags
   included; a chrome://flags disable beats a Bone enable.
2. Writes `Chrome.Flags.CachedFlag.<Name>` (true/false) and `Chrome.Flags.FeatureParamCached.<Feature>:<param>`
   (typed) **once per Bone value**: on a first install, and on an update that adds an entry or changes its value.
   What was written is recorded, key → value, in the app's own SharedPreferences file `bone_seeded_defaults` (Chrome's
   prefs file asserts on keys not registered in `ChromePreferenceKeys` when DCHECKs are on). Native caches the real
   values at the end of every run, so between Bone updates the cache is native's (chrome://flags keeps working).
   Features the developer's command-line file names are skipped. Keys for features Java doesn't cache are written
   too; nothing reads them. (Until 2026-12-10 this was "if absent", which on an upgrade left an older run's cached
   value in place for the first start: the Homepage row showed until the second start [device, old build:
   `.tmp/reviewfix1/hp-before-old.png`].)
3. Writes the app prefs **if absent**, through `ChromeSharedPreferences`; the user's later change wins. Forced app
   prefs (`FORCED_APP_PREFS`) are written at every start: only for settings Bone hides.

`scripts/check_defaults.py` (run at the end of `sync.sh`) fails when a feature or param named here is no longer
declared upstream [read: tested with a made-up name and param, both reported].

Why seeding matters more than the parity map said [read: `CachedFlag.java:66-79`]: in non-official builds Java
cached flags default to `defaultValueInTests` (which mirrors the testing config) whatever
`disable_fieldtrial_testing_config` says. So in a dev build, before seeding, Java thought `AndroidBottomBar` and
`Glic` were on while native had them off.

## Flags

| Flag | Bone | Upstream default | Java side | Why |
|---|---|---|---|---|
| `AndroidBottomBar` | **off** (was on in patch set 1) | off (`chrome_feature_list.cc:727`) | CachedFlag, default false (true in tests/non-official) | Chrome's bar under the address bar made the bottom two rows. Off so the bottom is one row, the bottom-anchored toolbar, where upstream's swipe gestures live. Explicit because the Java default is on in non-official builds. See `gestures/bottom-bar-status.md`. |
| `NotificationPermissionVariant` | on | off (`chrome_feature_list.cc:939`) | native read (`getFieldTrialParamByFeatureAs*`) | Params only, see below: no first-run notification prompt. |
| ↳ `always_show_rationale_before_requesting_permission` | false | true (`NotificationPermissionController.java`) | native param | No "Chrome notifications make things easier" sheet; the ask is the plain Android prompt. |
| ↳ `initial_prompt_delay_days` | 7 | 0 | native param | First ask waits a week. Startup and in-context asks (downloads, incognito) share this gate, so in-context asks wait too; sites' own requests are separate. Max 2 asks, 7 days apart (upstream defaults). [device: no prompt on first run] |
| `BrowserControlsExtraHideGestures` | on | off (`cc/base/features.cc:354`) | MutableFlagWithSafeDefault (pre-native false) | Swipe down on the bottom toolbar hides the controls; swipe up already opens the switcher. [device: works] |
| `AndroidOmniboxFocusedNewTabPage` | on | off (`chrome_feature_list.cc:753`) | native read (`NewTabPageCreationState.java:35`) | Keyboard up on a user-opened new tab. Not on the startup NTP (needs a hook, per parity map). [device: works; the focused field moves to the top] |
| `DarkenWebsitesCheckboxInThemesSetting` | on | off (`components/content_settings/core/common/features.cc:14`) | native read | Force-dark checkbox in Theme settings (parity row "Force dark"). |
| `Glic` | off | **on** on Android (`chrome/common/chrome_features.cc:541`) | CachedFlag, default true | Gemini kill switch: bar slot, context menu, tab-switcher entries. [device: the "Ask Gemini" bar button follows `GlicEnabling.isEnabledForProfile` (native `kGlic`); gone once the switch reached native] |
| `AimEnabled` (`omnibox::kAimEnabled`) | off | on (`components/omnibox/browser/aim_eligibility_service_features.cc:11`) | native only | AI Mode kill switch: covers Google and third-party-DSE entry points (`IsAimAllowedByFeatureAndPolicy`, `aim_eligibility_service.cc:440`) and stops the eligibility request to `www.google.com/async/folae` (Koan measured that request on desktop; Android not measured). |
| `NewTabPageCustomizationV2` | on (already on), params below | on (`components/segmentation_platform/public/features.cc:234`) | native; `show_tip_bottom_sheet` is a Java cached param | Themes stay in Customize; nothing pushes them. |
| ↳ `show_tip_bottom_sheet` | false | true | BooleanCachedFeatureParam | No "Now you can customize your homepage" sheet (Google art) on the second NTP. [device: seen on 2026-12-09 before the change] |
| ↳ `show_promo` | false | true | native param | No theme promo card (a magic-stack module; modules are off anyway). |
| `IPH_NewTabPageThemeCustomization` | off | on | native IPH | With the sheet off, `NtpCustomizationPromoManager.canShowCustomizationIph` lets this bubble show instead. |
| `IPH_SiteControls` | off | on | native IPH (`SiteControlsIphController`, from `StatusMediator` while `AndroidPageInfoAsAppMenuItem` is on) | "View site information and permissions" bubble on the menu button, telling Chrome users that Page info moved from the lock to the menu. Bone users never had it on the lock, so it read as a bubble pointing at the wrong button. [device: gone, 2026-12-10] |
| `PriceChangeModule` | off | on (`chrome_feature_list.cc:966`) | CachedFlag, default true | NTP price-change module. Rest of commerce (`kShoppingList`, `kPriceInsights`) is off by default with no Finch, so nothing more to do. |
| `HomeButtonRemoval` | on, params `remove_home_button_everywhere=true`, `apply_to_all_countries=true` | off | BooleanCachedFeatureParams | No home button, Homepage settings row or its search entry (chrome-surface-audit F1). [device 2026-12-10: gone on a fresh install, and on an upgrade install from the first start since cached values are seeded once per value (seen with a poisoned cached param)] |
| `AndroidTipsNotifications` | off | on (`components/segmentation_platform/public/features.cc:202`) | native | No Chrome tips notifications (Lens, quick delete, Enhanced SB). [read] |
| `AllowMultipleMediaNotifications` | on | off | native/Java | One media notification per playing tab, not only the last (media/decision-background-play-defaults.md). [read] |
| `stop-in-background` | off | on | native | Media keeps its session when the app is backgrounded (same decision). [device 2026-12-10: audio and video play on behind HOME and with the screen off] |
| `ContextualPageActions` | off | on (`components/segmentation_platform/public/features.cc:56`) | native (`AdaptiveToolbarFeatures.isContextualPageActionsEnabled`) | Contextual page actions (reader mode, price tracking, translate) would inflate a sixth button into Bone's five-place bar through the toolbar's optional button stub. The pref below only turns off the user's toolbar shortcut. [read; never triggered on the emulator] |
| `ToolbarPhoneAnimationRefactor` | off (pinned) | off (`chrome_feature_list.cc:1031`) | CachedFlag, default false | Reworks `ToolbarPhone`'s location bar layout and focus-animation paths around Bone's hooks. Pinned so an upstream default flip does not silently bypass them. [read] |
| `ControlsInBrowserToolbarSwipeMock` | off (pinned) | off | CachedFlag, default false | Makes `ToolbarSwipeLayout` slide the real toolbar view with the page, so the bar would not stay still (`BoneToolbarSwipe.pinToolbar`). Pinned for the same reason. [read] |
| switch `--disable-background-media-suspend` (`BoneDefaults.SWITCHES`, appended by `BoneInitHook` unless present) | set | absent | command line | Without it the renderer suspends media in background tabs. [device 2026-12-10, as above] |

Not set, on purpose:
- Swipe-anywhere back/forward: owner's prototype uses edge-only back for now; it also needs code.
- `StartSurfaceReturnTime` param 0 (search on every cold start): owner's open question; Chrome's 4 h stays.
- `EnableSwipeToSwitchPane`: in the parity map's flip list, but horizontal swipes on Hub grid cards already close
  tabs; left off until tried on a device.
- `ClankGlicContextMenu`, `Aim3pEntrypoint`: already off by default, or covered by a kill switch
  above, once the testing config is disabled.
- `--disable-fre`: Bone skips the FRE by the `first_run_flow` pref instead (app prefs below), which keeps every
  "first run done" path normal. Superseded the earlier "FRE left alone".
- `SigninLevelUpButton` off: does not remove the NTP account circle, it swaps in the older `IdentityDiscController`,
  which always shows on the NTP [device]. A hook in `TopToolbarCoordinator` does it instead.

## App prefs (Java, if absent; `Chrome.Toolbar.TopAnchored` forced at every start)

| Key | Bone | Upstream | Why / caveat |
|---|---|---|---|
| `Chrome.Toolbar.TopAnchored` | int 3 = `ToolbarPositionAndSource.BOTTOM_SETTINGS`, **forced every start** (since 2026-12-10) | absent → `TOP_SETTINGS` (`AddressBarPreference`) | Address bar at the bottom. Forced because Bone has no top bar and hides Settings > Address bar; only an older build (or a stray write) could have stored "top", and the bar then sat at the top for good [read: no runtime path in this build sets it; Find in page moves the bar up and back without writing it, device]. The local-state mirror `omnibox.is_omnibox_in_bottom_position` is filled from it on first read (`computeToolbarPositionAndSource`). A pref *default* in local state would not count (`hasPrefPath`), so it has to be this seed. Legacy boolean form is migrated by upstream; Bone writes the int. |
| `Chrome.Tab.ArchiveTimeDeltaHours` | 7 × 24 | 21 × 24 (`TabArchiveSettings.java:45`) | Auto-archive after 7 days (set 2026-12-09 instead of Arc's 1 day, which the settings screen misreports). **Caveat for 1 day** [read]: the settings radio only has Never/7/14/21 and picks the closest, so it shows "Never" while archiving is on at 1 day; tapping "Never" turns archiving off. Fix is the XS options patch (parity map). Archive passes run at tab-model init and every 7 days, so "1 day" mostly takes effect at cold start (per parity map, `TabArchiverImpl`; not re-read). |
| `homepage` (`HOMEPAGE_ENABLED`) | false | absent → true on phones (`HomepageManager.getPrefHomepageEnabled`) | Hides the Home button on the bottom toolbar. |
| `Chrome.HomeModules.Enabled` (`HOME_MODULE_CARDS_ENABLED`) | false | absent → true | No NTP cards (magic stack: tips, safety check, tab resumption). User turns them back on in the NTP's Customize sheet. [device: gone] |
| `first_run_flow` (`FIRST_RUN_FLOW_COMPLETE`) | true | absent → FRE shows | No first run. Chromium's FRE is Chrome's: Google ToS, sign-in offer, "sends usage and crash data to Google", untrue here (non-branded builds compile metrics upload out, `MetricsServiceAccessor::IsMetricsReportingEnabled`; no crash upload URL, `MinidumpUploader`). `FirstRunFlowSequencer.checkIfFirstRunIsNecessary` returns false; `FirstRunUtils.cacheFirstRunPrefs()` then sets the native EULA pref. [device: fresh install opens straight on the NTP] Details: `docs/BRANDING.md`. |
| `Chrome.AdaptiveToolbarCustomization.Enabled` (`ADAPTIVE_TOOLBAR_CUSTOMIZATION_ENABLED`) | false | absent → true (`AdaptiveToolbarPrefs.isCustomizationPreferenceEnabled`) | No toolbar shortcut button (upstream showed New tab next to the address bar), so the bar is address, Tabs, Menu as in the prototype. Forced at every start since 2026-12-10 (second review §8): Settings > Toolbar shortcut is hidden, so a `true` from an older build could never be undone. [device: gone] |

## Hooks that replace a flag (details in `docs/REBASE.md`)

| Behaviour | Bone code | Why not the flag |
|---|---|---|
| Address bar shows the domain only when not editing (web pages; full URL on edit; security icon untouched) | `src/browser/bone_location_bar.cc`, called from `location_bar_model_android.cc` | `AndroidBottomBar:show_domain_only` needs the bottom app bar on. |
| Drag the bar past the last tab: does what "+" does (search, tab made on submit), "+ Search" label while dragging | `src/android/java/src/org/chromium/bone/BoneToolbarSwipe.java`, called from `ToolbarSwipeLayout.swipeUpdated()/swipeFinished()` | No upstream flag. |
| Bar stays at the bottom on the NTP and while typing; NTP has no fakebox | `BoneBar.keepsBarAtBottom()`, called from `ToolbarPositionController`, `NewTabPage`, `NewTabPageCoordinator` | Upstream forces the top in both states, no flag. |
| Tab count left of the pill, menu right | `BoneBar` from `ToolbarPhone` | Layout order is fixed in XML. |
| Address bubble above the bar, slides to the bottom edge when the bar scrolls away, grows into the search box; reload/forward, "+", QR buttons | `BoneBubble`, `BoneBrowser` from `ChromeActivity.initializeCompositorContent()`; `BoneBar` from `ToolbarPhone` | No such bar or collapsed state upstream; bottom-controls min-height keeps a strip of the bar's texture and shrinks the viewport. |
| "+" and every new-tab-page entry open search; the result opens in a new tab made on submit | `BoneOmnibox` from `LocationBarNavigator.loadUrl()`; `BoneBrowser.searchInsteadOfNtp()` from `ChromeTabCreator.launchNtp()` | No upstream option. |
| Suggestions bottom-up, best match right above the bar | `BoneSuggestions` from `AutocompleteCoordinator.whenLoaded()` | No reversed-list option upstream. |
| No account circle on the NTP | `BoneBar.showsAccountButton()` from `TopToolbarCoordinator` | See `SigninLevelUpButton` above. |
| NTP shortcuts are the user's own sites only (no Google popular sites, no gstatic download) | `src/browser/bone_ntp.cc` from `ShouldCreatePopularSites()` | Android always creates PopularSites; no switch or pref. |

## Native pref defaults (`SetDefaultPrefValue`)

| Pref | Bone | Upstream | Why |
|---|---|---|---|
| `signin.allowed` (`prefs::kSigninAllowed`) | false | true (`primary_account_manager.cc:346`) | No Google sign-in; every Android sign-in/sync promo checks `SigninManagerImpl.isSigninAllowed()` [read: NTP, bookmarks, recent tabs promos]; unmanaged false hides the settings row (`SignInPreference.update`). User can re-enable in Google services settings. |
| `ntp_snippets.enable` (`feed::prefs::kEnableSnippets`) | false | true (`components/feed/core/shared_prefs/pref_names.cc:27`) | Discover feed off whatever the DSE (`FeedService::IsEnabled`). With Brave the feed is already hidden via `ntp_snippets_by_dse.enable`, but that returns if the user picks Google. Policy pref, no user toggle. |
| `profile.cookie_controls_mode` (`prefs::kCookieControlsMode`) | 1 (block third-party) | 0 (block in incognito only) | Provisional owner call. [device 2026-12-10: "Third-party cookies are blocked" on a fresh profile] |
| `translate.enabled` (`translate::prefs::kOfferTranslateEnabled`) | false | true | Translate can't work without a Google API key; settings hidden too. Provisional owner call. [read] |
| `profile.password_manager_leak_detection` (`password_manager::prefs::kPasswordLeakDetectionEnabled`) | false | true | Google service, no password store; row hidden. [read] |
| `autofill.using_virtual_view_structure` (`autofill::prefs::kAutofillUsingPlatformAutofill`) | true | false | Passwords via the Android autofill service. Upstream rewrites it at every start from availability, so it only sticks when a third-party service is already the system one. Provisional owner call. [device 2026-12-10: reads "Autofill with Google" on an emulator with Google's service] |
| `search.contextual_search_enabled` (`prefs::kContextualSearchEnabled`) | `"false"` | `""` | Touch to Search is Google's. [read] |
| `safebrowsing.enabled` (`prefs::kSafeBrowsingEnabled`) | false | true (`safe_browsing_prefs.cc`) | Fails open on Android without Play services' handler, so it protects nothing; what still runs (PhishGuard, Crowd Deny lookups) talks to Google. Settings hidden; Bone blocks bad pages itself. Provisional, see `decision-safe-browsing-off.md`. [read] |

## What the parity map got wrong or missed

- The `ApplicationInitHook` is **not** "before the native library loads" in non-branded builds: native and the
  FeatureList are created earlier in `attachBaseContext()` (correction at the top). Its "zero upstream lines" claim
  cost one reorder patch.
- `show_domain_only` alone never trims: native also requires `IsToolbarUiRefactorEnabled()`, i.e. Chrome's bottom
  app bar actually on. Bone uses its own hook instead (below).
- `Glic` is **enabled by default on Android** (`chrome_features.cc:541`), not only by the testing config. Turning
  the testing config off does not remove Gemini; the explicit disable is required.
- Pref defaults via `browser_prefs.cc` `RegisterProfilePrefs` (`:2111`) are too early for `signin.allowed`: it is
  registered later by `IdentityManagerFactory` through `RegisterProfilePrefsForServices`, and
  `SetDefaultPrefValue` DCHECKs on an unregistered pref. The hook belongs at the end of `RegisterProfilePrefs` in
  `pref_service_builder_utils.cc` (Koan's place too).
- `ApplicationInitHook` dep slot: `//chrome/android:delegate_public_impl_java` exists but lands in the chrome split
  of a bundle, where the base-classloader ServiceLoader lookup in `attachBaseContext` can't see it. The right slot is
  the `add_upstream_only_deps` block in `chrome_public_apk_tmpl.gni` (base module).
- Java cached-flag defaults in non-official builds follow `defaultValueInTests`, not the plain default (above).
- `omnibox::kAimEnabled` is the better switch than `kAim3pEntrypoint`: it gates both entry points and the request.
- Tab archive at 1 day is zero-code, but the settings UI misreports it (above).
- `Chrome.Toolbar.TopAnchored` is now an int (`ToolbarPositionAndSource`), not a boolean.

## Checked on the device (2026-12-09)

Built, installed, `pm clear`, first run: FRE (Chrome-branded, untouched), then NTP with no notification prompt and no
Gemini entry anywhere (bottom bar gone, app menu has none). One bottom row on web pages. Bone's features show in
`chrome://version/?show-variations-cmd`. Still not checked: price-change module, AI Mode request, force-dark
checkbox, archive timing, sign-in promos beyond the NTP (an account-circle button still sits on the NTP).

Later the same day ([device], package `org.bone.browser.dev`, fresh install): no FRE, NTP shows only "Add new"
shortcut and the bottom bar, no account circle, no cards. Settings still has a "You and Google > Google services"
section (upstream; sign-in is off) and Help & feedback (goes to Google's help); left as is.
