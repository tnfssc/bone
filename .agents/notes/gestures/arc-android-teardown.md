---
name: Arc Search Android teardown
description: First-hand static and in-emulator teardown of Arc Search for Android 1.12.0 (build 81), gesture by gesture, with paths to screenshots and recordings (2026-12-09)
---

Status: complete for what this setup allows (see caveats and "Not tested"). Paths are relative to the repo
root. "Observed" = seen in the emulator; "inferred" is marked inline.
Screens: `reference/arc/screens/`, recordings: `reference/arc/recordings/`.

## Test setup and caveats (read first)

- APK: `reference/arc/apk/company.thebrowser.arc_1.12.0_81.apk`, supplied by the owner. sha256
  `28ae20d9b776f6535b569f1ffd93cad6bdade5c91025a4fb5045e5ca258ee5da`. Version 1.12.0 (81), not final 1.12.11.
- **Not a genuine Play build.** Signed (v3 only) with the public AOSP test key: DN `CN=Android, O=Android,
  EMAILADDRESS=android@android.com`, cert SHA-256 `a40da80a59d170caa950cf15c18c454d47a39b26989d8b640ecd745ba71bf5dc`.
  That key's private half ships in AOSP, so the signature proves nothing. Contents are modified: two injected
  4.8 KB dex files (`classes3.dex` `Lfqw/huf/p;`, `classes4.dex` `Ljne/hgj/r;`, zip dates 2025-06-27/28) that fake
  Google Play licensing (`ILicenseResultListener`, `LICENSE_DATA`, `GR=10&VT=`), and every `Parcel.enforceInterface`
  call in `classes.dex` is rewired to them. Rest of the app looks like stock 1.12.0 but cannot be proven so.
- It is the **base split only**: manifest has `requiredSplitTypes="base__abi,base__density"`, no `lib/`, and
  ~98 drawables live only in the missing density split. Plain `adb install` fails with
  `INSTALL_FAILED_MISSING_SPLIT`.
- To run it I installed it with one hand-built split, `.tmp/arc-teardown/stub/config.stub.apk` (signed with the same
  public test key so the session accepts it), carrying:
  - x86_64 stand-ins for `libadblock_jni.so` (never blocks, logs calls under tag `boneshim`) and
    `libsodium_jni.so` (returns null; sync only). Without them `ArcApplication.onCreate` crashes with
    `UnsatisfiedLinkError: libadblock_jni.so`.
  - Magenta placeholder squares labelled with the hex resource id for the 98 missing drawables. **Any magenta
    square with a hex label in a screenshot is a placeholder, not Arc's art.**
  - `libArc.so` (Swift: `HTML2Markdown`) and `libsentry.so` stay missing; Arc wraps that load in `runCatching`.
- Consequences: network ad blocking cannot be observed (engine stubbed). Browse for Me / AI and sync are dead
  server-side since 2026-11-23 anyway. No Google account on the emulator. Emulator: `bone_arc` AVD,
  android-36.1 Play image x86_64, 1080x2400 @ 420 dpi, headless, swiftshader GPU (animations may be slower than a
  phone; durations below are from screenrecord timestamps).

## Engine and stack (static, confirmed at runtime)

- Engine: **Android System WebView**. Evidence: `org/chromium/support_lib_boundary/*` (androidx.webkit boundary
  interfaces), no GeckoView or Chromium classes, no bundled engine libs, and at first launch the system starts
  `com.google.android.webview:sandboxed_process0` for the app; uiautomator shows an `android.webkit.WebView` node.
  APK is 18.7 MB.
- UI: **Jetpack Compose** (launcher activity `company.thebrowser.arc.composable.ArcActivity`, 587 compose classes;
  material3, animation-graphics). Glance for home-screen widgets. No Flutter/RN.
- Native (from dex `System.loadLibrary` and `assets/cargo_licenses.json`): `libArc` (Swift on Android:
  `swift/HTML2Markdown`), `libadblock_jni` (Rust, crate `adblock` 0.9.2 = Brave adblock-rust, plus `jni` 0.21.1,
  `psl`), `libsodium_jni` (sync crypto), `liblanguage_id_l2c_jni` (ML Kit language id), `libsentry`.
- Other: Firebase Auth/Firestore (sync), Segment analytics, LaunchDarkly feature flags, Sentry (with rrweb session
  replay classes), jtokkit (`p50k_base.tiktoken`), jsoup, tflite language id.
- minSdk 29, targetSdk 35. Permissions: INTERNET, ACCESS_NETWORK_STATE, RECORD_AUDIO, QUERY_ALL_PACKAGES,
  READ_GSERVICES, WAKE_LOCK, RECEIVE_BOOT_COMPLETED, FOREGROUND_SERVICE. Activities: `ArcActivity`,
  `BrowserActivity`, `ViewBrowsableActivity` (http/https VIEW), `ProcessTextActivity`, `WidgetActivity`.

## Ad block (static)

- Network: `AdBlockNative.createEngine(String rules) -> long`, `check(long, url, sourceUrl, requestType) -> int`.
  Two engines created at app start, fed the raw obfuscated assets (seen: 1,726,280 and 1,402,925 bytes), so the Rust
  side de-obfuscates. Assets are XOR 0x42:
  - `assets/ad_blocking.txt`: EasyList, version 202411272351 (27 Nov 2024), ~62.8k rules, 22.5k cosmetic `##`.
  - `assets/tracker_blocking.txt`: EasyPrivacy, version 202411272359, ~53k rules.
  - `assets/banner_blocking.css`: ~12k lines of cookie-banner selectors (cosmetic hide), injected as CSS.
  - No list update URL found; lists are frozen in the APK (inferred: lists two years stale by shutdown).
- Decoded copies: `.tmp/arc-teardown/dec/`.

## Search engines (static)

Built-in list with suggest endpoints: Google (`google.com/search?q=%s&hl=%s`, suggest `client=firefox`), Bing,
DuckDuckGo, Ecosia, Kagi, Perplexity. Browse for Me: `https://b4m.arc.net/?q=%s&hl=%s&entryPoint=`.
Default observed: Google (09-search-results.png).

## First run (observed)

1. Splash/intro "Get what you want twice as fast." → "Let's go" (01-first-run.png).
2. "Meet your new favorite browser": block trackers, auto-archive, keep logins (Google passwords), "Swipe anywhere
   to go back" (02-onboarding-2.png).
3. "Let Arc search and summarize for you" with canned Browse for Me demo from bundled JSON (03, 04).
4. "Get what you need, without the noise": Block ads toggle, on by default (05).
5. "Never see another ad." default-browser prompt, Skip / Set default (06).
6. Lands on the search sheet, **keyboard up, cursor in field**, mic and incognito ("Unchecked") toggles at the
   field's right, suggestion list with "Browse for me" chips per row (07). No bottom bar until a tab exists.

## Bottom bar (observed)

Layout with a tab open (09-search-results.png): bar ~210 px tall at y 2190-2400 (1080x2400 screen), below the
WebView, not overlaid. Three targets: left tabs button (icon is a tiny stacked preview of tab thumbnails), centre
pill `+` (the only long-clickable view), right `^` ("Details"). **No URL, title or progress text** in the bar; a thin
multicolour gradient line runs along its top edge. A floating Arc/Google pill (Browse for Me vs Google) sits above
the bar bottom-right on Google result pages.

- Tap `+` → search sheet slides up over a dimmed page, keyboard up, cursor in field (10-plus-tap.png,
  r01-plus-tap.mp4, sheet-in ~350 ms). Back key → keyboard hides first; sheet stays (11-plus-dismiss-back.png).
- Long-press `+` → voice mode: purple full-width sheet with a smiley, "Hi! How can I help?", mic pill
  (28, 29). Needs RECORD_AUDIO (system prompt first time). With no speech it closes itself after ~5 s
  (r06-plus-longpress.mp4). Speech result not testable (emulator has no audio input).
- Swipe right along the bar (finger left→right) → switch to the next-older tab. The incoming tab arrives as a
  rounded card sliding in from the left over the current page, which dims; it then expands to full screen
  (r02-bar-swipe.mp4, ~470 ms first switch; 16-18). Swipe left at the newest tab → nothing, no rubber band.
- Slow drag on the bar → the card tracks the finger (19-bar-drag-mid.png); release short of ~1/3 width → snaps
  back, no switch (20).
- **Tab order is most-recently-used, not creation order.** Opened Google → Wikipedia → HN; after swiping back to
  Google, the switcher showed HN, Wikipedia, Google left→right; later Google, Wikipedia after visiting Wikipedia.
  Swiping the bar therefore walks recency, and the order shifts under you once you land on a tab.
- Tap tabs button → tab switcher (r03, ~170 ms). Long-press tabs button → same as tap, no menu (r05, 27).

## Tab switcher (observed)

21-tab-switcher.png. Android-recents-style horizontal carousel: one large rounded card centred (~68% width,
~63% height) with favicon + title above it, neighbours peeking at the sides; most-recent tab at the right end.
Background is a soft pastel gradient. Bar becomes: left desktop-monitor icon ("Sync", Arc desktop sync, dead),
centre `+`, right gear (Settings).

- Horizontal swipe → scroll carousel (22, 23).
- Tap card or long-press card → opens that tab (no context menu) (26).
- Close: **flick a card up fast** → card flies off, neighbours close the gap (25). A slower/shorter upward swipe
  makes the card follow and shrink, then spring back without closing (r04-switcher-close-swipe-up.mp4, ~1.5 s
  round trip). No close button on cards; no swipe-down action.
- "Clear All Tabs" button (archive-box icon) under the carousel; seen only with 2 tabs open, not with 3
  (25; trigger not pinned down). Not tapped. Closed tabs go to Settings → Archive, not deleted.
- System back from a tab with no history → app goes to background (Android default), not the switcher.
- Tap `^` → "page menu" bottom sheet over a dimmed page (32-menu.png, r07-menu.mp4). Top pill: back `<`,
  forward `>`, host (`en.wikipedia.org`), copy-link, reload. Grid: Summarize (AI, dead), Pin, Find, Share. Rows:
  Translate, Zoom 100% with `+`/`-`, Desktop Site checkbox (off), Site Settings. **Back/forward live only here.**
- Tap the host in that sheet → URL editor: full URL pre-selected, clear button, keyboard up, recent pages listed
  below (33-menu-host-tap.png).
- Swipe up from `^`, from the tabs button, or anywhere on the bar → nothing beyond a press ripple
  (r08-bar-swipe-up.mp4, r09-menu-swipe-up.mp4). No iOS-style flick-up tab toggle on Android.

## Navigation and page gestures (observed)

- System back (left-edge swipe, gesture nav) with page history → WebView goes back, scroll position restored
  (46, 47, r13-edge-back.mp4). Only the system's arrow chevron shows during the drag: **no predictive-back peek of
  the previous page**, the page does not move.
- System back with no page history → app goes to background (Android default). Tab stays open.
- System back with search sheet open → first hides keyboard, second closes the sheet.
- Horizontal swipe on page content (fast fling or slow drag, from x≈150-300) → nothing, page does not move
  (r12-swipe-anywhere-back.mp4, 45). So onboarding's "Swipe anywhere to go back" is not true on this build with
  default settings (check Settings section for a toggle).
- Scroll down → bottom bar slides fully off-screen, page gets the full height (39-scrolled-down.png). It hides
  within ~130 ms once a scroll starts, i.e. a threshold-triggered animation, not tied to scroll offset
  (inferred from r10-scroll-collapse.mp4). Small scroll up (~400 px) → bar slides back in, ~130-150 ms (40).
  Nothing else is on screen while collapsed (no mini URL strip).
- Pull down at page top → stock Material circular refresh spinner drops in over the page; release past threshold
  → reload (41-pull-mid.png, 42, r11-pull-refresh.mp4). Page content does not stretch or move.
- Long-press link or image link → page blurs, small card near the finger: URL, "Open in new tab",
  "Copy link address". Nothing else: no preview, share, incognito, download or save-image (48-link-longpress.png,
  r14-link-longpress.mp4). "Open in new tab" switches to the new tab immediately (foreground) (49).
- Long-press plain text → stock WebView selection toolbar: Copy, Share, Select all, Web search, overflow (50).
- Launch or return to the app (warm resume included) → search sheet over the last tab, keyboard up, recent
  pages/history listed under the field (12-relaunch.png, 31-warm-resume.png, 51-resume-after-home.png: also after Home and back, every time).

## Settings and defaults (observed, 52-63)

Reached only from the tab switcher's gear (no settings entry in the `^` menu). "App Settings", full list top to
bottom with defaults:

- Gift Arc Search to a Friend → Android share sheet with the Play link (62).
- Sync: Sync with Arc Desktop, "Sign in" → email/password form, "Arc Sync requires an Arc for Desktop account"
  (63). Dead server-side since 2026-11-23; not tested.
- Global: Global Site Settings → Block Ads **on**, Block Cookie Banners **on**, Block Trackers **on** (60). Per-site
  overrides live in the `^` menu's Site Settings.
- Defaults: Set Arc as Default Browser; Change App Icon (9 choices, first selected; art is placeholder here, 61);
  Search Engines (58): "Default Search Experience" = **Web Search (Google)** vs Browse For Me; "Default Search
  Engine" = **Google**, Bing, DuckDuckGo, Ecosia, Perplexity, Kagi, + Add Search Engine; Languages (59): preferred
  English (US), Browse For Me language Automatic.
- Storage: Archive (list "Previously Archived Tabs"; a tab closed in the switcher shows up here, 57); Archive
  Inactive Tabs: 12 hours / **1 day** / 3 days / 7 days / 30 days, no "never" (55); Clear Browsing Data: Clear
  History, Clear Cache, Clear Cookies and Site Data, each a one-tap row, no time range (56); Downloads.
- Options: Auto-Open Keyboard **on**, Always Open App Links **off**, Allow Google Translate **off** (54).
- Support: Contact the Team, Privacy Policy, Show Onboarding, Open Source Licenses, version "1.12.0 (81)".
- **No setting for swipe-to-go-back, bar behaviour, theme/dark mode, text size, or homepage.**

## Incognito (observed, 64-68)

- Toggle: the glasses icon at the right of the search field ("Unchecked"/"Checked"). On → the sheet turns dark,
  an "Incognito" label appears beside the icon, centre text "You've gone incognito", and the recent list is empty.
- Incognito tab: dark bottom bar and dark `+` pill. Its switcher card is solid black (no thumbnail) on a darker
  gradient background, and it sits **in the same carousel** as normal tabs (not hidden, not a separate space). The
  tabs-button preview also shows a black tile.
- Toggle is sticky: the next `+` from an incognito tab opens the sheet already in incognito (67).
- Incognito pages are kept out of history (68).

## Haptics (observed via `dumpsys vibrator_manager`)

Tap `+`, tap tabs button, tap a switcher card → `CLICK` (constant 3). Carousel scroll settling on a card →
`TEXTURE_TICK` (constant 4). Long-press `+` (voice), link, image or text → `HEAVY_CLICK` (LONG_PRESS).
**No haptic** for: bar swipe tab switch, `^` tap, flick-to-close a tab, pull-to-refresh, bar collapse.

## Ad block at runtime (partly observed)

- With the stand-in engine, `AdBlockNative.check` is called **twice per request** (ads engine + trackers
  engine), with `requestType="*"` on every call: Arc passes no resource type (consistent with WebView's
  `shouldInterceptRequest`). On dailymail.co.uk: 838 checks in 15 s, including doubleclick, adnxs, rubicon,
  pubmatic, amazon-adsystem, permutive, id5 (69, logs under tag `boneshim`).
- Per-site toggles: `^` → Site Settings → "<host> settings": Block Ads, Block Cookie Banners, Block Trackers,
  "Go to App Settings" (70).
- Actual blocking quality: **not observable** here (engine stubbed). Lists in the APK are from Nov 2024.

## Dead or degraded after the Nov 2026 shutdown / in this setup

- Browse for Me: "Loading Error. There was a problem with your query." (71). Summarize: AI, same backend
  (inferred dead, not tapped). Voice mode opens but cannot be judged (no mic audio in emulator).
- Sync with Arc Desktop: sign-in form only; not attempted.
- Search suggestions (Google) work; plain search, tabs, archive, incognito, settings, site settings all work.
- Due to this setup, not the shutdown: missing art (placeholders), no real ad blocking, no Swift `libArc`
  (HTML2Markdown, used by AI features).
- Not tested: auto-archive actually firing (needs clock change; emulator Play image has no root), Find in page,
  Translate, downloads, default-browser flow, widgets, app links.

## What feels bad or broken (to beat, not copy)

- Back/forward are two taps deep (`^` → sheet) and there is **no in-content swipe back**, despite onboarding
  promising "Swipe anywhere to go back". System back gives no predictive peek of the previous page.
- Tab order is MRU and reshuffles after each visit, so bar swipes and the carousel never have a stable spatial
  order; "swipe right twice" lands somewhere different each time.
- Bar swipe has no haptic and no edge feedback at the newest tab; you cannot tell a no-op from a missed swipe.
- Closing a tab needs a hard flick; a normal upward swipe springs back. No close button, no undo seen, no haptic.
- No URL or title anywhere on the page view; checking where you are means opening the `^` sheet.
- Every app open (even a quick Home → back) throws the search sheet and keyboard over the page; with Auto-Open
  Keyboard on (default) this costs a back press almost every time you return to read.
- Link long-press menu is minimal: no preview, share, open-in-incognito, open-in-background, or save image.
- Incognito tabs mix into the normal carousel and incognito mode is sticky for new searches.
- Settings are only reachable from the tab switcher; no theme, text size, or gesture settings at all.
- Auto-archive has no "never" option; default 1 day.
- Built on System WebView: ad block sees no resource types (`requestType="*"`), filter lists frozen in the APK
  (EasyList/EasyPrivacy from Nov 2024), no extension or web-push story.
- Bar hide/show is a ~130 ms snap triggered by scroll direction, not tied to scroll offset (inferred), so it can
  pop in and out on small scroll jitters.
