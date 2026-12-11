---
name: Bottom bar status against the prototype
description: What Bone's bottom bar does on the emulator (bone_arc, Chromium 159.0.8154.58, 2026-12-09, third pass and five-button rebuild 2026-12-10) behaviour by behaviour against design/prototype/gestures.html, the decisions taken to get there and why, and the remaining gaps ranked by effort
---

Checked on emulator-5554 (AVD bone_arc). Evidence lives in `.tmp/shots/bar/` (first pass: before-*.png, final-*.png, g1..g7-*.png, *.mp4) and `.tmp/shots/bar2/` (second pass, later the same day: a*, i1-*, b*, c* and item1-drag-past-twice.mp4), and `.tmp/shots/bar3/` (third pass, 2026-12-10: 1-* glitches, 2-suggest-* suggestions, 3-* collapsed bar and its recordings, 5-* incognito ad block), and `.tmp/shots/bar4/` (five-button rebuild, 2026-12-10: numbered stills, *-sheet.png contact sheets of the mp4s).

## What the bar is now

Since the 2026-12-10 rebuild (`decision-five-button-bar.md`): a floating rounded bar with five buttons (reload/forward/stop, tab count, accent "+", QR, menu) and, above it, the address bubble with the bare domain (`address-bubble.md`). Tapping the bubble grows it into the search box above the keyboard while the bar drops away. Still upstream's toolbar anchored at the bottom, not AndroidBottomBar. The rows below marked "(before rebuild)" describe the earlier one-row bar and are kept for its evidence.

## Behaviour vs prototype

| Prototype behaviour | Device result | Notes |
|---|---|---|
| Five-button floating bar + address bubble | Works | `6-start.png`. Reload dims on the empty state, native pages and in the switcher; becomes forward with forward history, stop while loading. |
| (before rebuild) One bar: tabs, domain pill, menu | Works | Single row, tab count left of the pill (`BoneBar` from `ToolbarPhone`). Flat full-width bar, not floating. |
| Pill shows domain only | Works | Through the //bone hook in `location_bar_model_android.cc`. The bubble marks HTTP with an amber warning sign before the domain and dangerous pages with a red chip (`address-bubble.md`); the accessibility text still says "Connection is not secure". |
| Tap bubble: grows into search box above keyboard, bar drops away | Works | `tap1`/`tap3` sheets: no jump; page stays until the keyboard settles, then backdrop and suggestions fade in and upstream's field takes over. Close: bubble shrinks back (`close1`). |
| "+": search, result in a new tab made on submit; Menu > New tab does the same | Works | `3-plus-*`, `12-newtab-result-bar.png` (17→18 tabs), `12-sw-plus.png` / `swplus` sheet from the switcher. |
| No tabs: "No open tabs" with search over it; result loads there | Works | `14-fresh-s.png`, `14-pair.png`, `lastclose` sheet. Back after the first page leaves the app, never to the empty state. Undo of the last close restores the tab and closes the empty state (`18-undo-pair.png`; crashed before the fix, `PendingTabClosureManager` assertion when closing from inside `tabClosureUndone`). |
| QR scan | Partly | `13-qr-*`: permission, Camera2 preview, Play services detector loads. Decoding not tried (no code in the emulator scene). Needs Play services. |
| (before rebuild) Tap pill opens search, full URL when editing | Works | Bar stays at the bottom, above the keyboard. Suggestions stack upward from the bar: best match directly above it (`BoneSuggestions`, decision 9; `2-suggest-bone.png`, `2-suggest-bottom-ty.png`). Field opens empty with a current-page row; its pencil gives the full URL. Dragging the list up hides the keyboard and the list drops to the bar (`2-suggest-fingerup.png`). |
| Sideways swipe switches tabs, page follows finger | Works | `swipe-sideways.mp4`. One tab per swipe, rubber band at the ends. |
| Drag past last tab does what "+" does | Works | `6-pastlast.png`, `menuswipe` sheet ("+ Search" hint, springs back, search opens). Swipes may start on any button including menu (`finding-menu-button-opens-on-down.md`). |
| (before rebuild) Drag past last tab creates a new tab with search focused | Works (Bone hook) | `swipe-past-last.mp4`. Short drags, first-tab-backwards and normal switching unaffected. A "+ New tab" pill shows at the end edge while dragging, faint until the drag would commit, then solid (`a5-hint-short.png`, `a5-hint-armed.png`). Repeated drags don't stack empty tabs: from an empty new tab the drag springs back, and other empty new tabs are closed as the fresh one opens (`item1-drag-past-twice.mp4`, `i1-*.png`). |
| Swipe up opens switcher | Works | Bone's card switcher (carousel), follows the finger from the bar and the collapsed pill; short release returns to the page (decision 16, `card-switcher-compositor-layout.md`; `.tmp/shots/switcher1/strip1.png`, `.tmp/shots/switcher2/strip-t3.png`). The Hub is never shown on phones. |
| Collapse on scroll down, return on scroll up | Works | `scroll1` sheet: bar slides away, the same bubble slides to the bottom edge; scroll up brings both back. Tapping beside the collapsed bubble does nothing (prototype brings the bar back). |
| (before rebuild) Collapse on scroll down, return on scroll up | Works | Bar scrolls away with the page, then a small ink pill with the domain fades in at the bottom centre (`BoneMiniBar`, decision 13; `3-mini-2.png`, `3-scroll.mp4`). Scroll up: pill fades as the bar returns. Tap: bar comes back (`3-mini-tap.png`). Swipe sideways on the pill switches tabs with the usual page-follows-finger animation (`3-pill-swipe.mp4`); past the last tab it opens a new tab as on the bar; swipe up opens the card switcher (was the Hub in `3-pill-swipe-up-hub.png`). No pill in the switcher, on the NTP, while typing or in fullscreen video (last one by code, not checked on the device). No page re-layout: ~27 Android view frames over ~10 s of scrolling, all from pill fades and bar transitions. |
| Swipe down on bar hides it | Works | BrowserControlsExtraHideGestures. |
| Pull-to-refresh | Works | `pull-refresh.mp4`. |
| System back | Works | Real link navigation goes back correctly. Emulator shows the arrow bubble, no previous-page preview. Script-initiated navigations get skipped by Chrome's history intervention (expected). |
| NTP | Works | Bar at the bottom is the search field; the page has no fakebox, no account circle, no cards, no Google popular sites, no theme sheet. Only the user's own shortcuts ("Add new" on a fresh profile) (`c1-first-run.png`). |

## Decisions and why

1. **AndroidBottomBar off; bottom toolbar alone.** The owner's hypothesis held: the bottom toolbar already gives one row. AndroidBottomBar added a second row plus Gemini, and its Java default is on in non-official builds, so it must be explicitly disabled.
2. **Moved `ApplicationInitHook` earlier (SplitCompatApplication patch).** Non-Chrome-branded builds create the FeatureList in `performBrowserProcessPreloading()`, before upstream's hook call. Every feature switch in BoneDefaults was being silently ignored. This was the root cause of both the "Glic disabled but sparkle shown" and the "show_domain_only no effect" reports.
3. **Domain-only through a //bone hook, not show_domain_only.** That param only works with AndroidBottomBar on. The hook returns true for http/https only, so other schemes keep their full display.
4. **Notification prompt: OS prompt only, first ask after 7 days.** Turned on NotificationPermissionVariant with the rationale off and `initial_prompt_delay_days=7`, so a first run has no prompt. In-context asks wait as well.
5. **Adaptive toolbar shortcut off** via pref `Chrome.AdaptiveToolbarCustomization.Enabled=false`. It adds an extra button (share/voice/etc.) to the bar, which the prototype does not have.
6. **Past-last new tab uses `launchNtp(FROM_CHROME_UI)`.** That path selects the tab synchronously and AndroidOmniboxFocusedNewTabPage focuses search, so the hook is 5 upstream lines.
7. **FRE skipped** (superseded "FRE left alone"): see `config/feature-flags.md` and `docs/BRANDING.md`.
8. **Bar at the bottom on the NTP and while typing is a constant** (`BoneBar.keepsBarAtBottom()`), not tied to the user's address-bar setting. A user who picks "top" in settings still gets the NTP without a fakebox (tablet-like). Tie it to the setting if that matters.
9. **Suggestions bottom-up** (supersedes "keep upstream's top-down order", 2026-12-10). See `suggestions-bottom-up.md`.
10. **No fakebox on the NTP** rather than a second search box mid-page: with the bar at the bottom, upstream's phone NTP would show both; Bone uses the tablet path (`isInSingleUrlBarMode` false) and hides the box.
11. **Account circle hidden by a hook**, not by `SigninLevelUpButton` off (that swaps in the old identity disc, which always shows on the NTP).
12. **"+ New tab" hint is a plain Android view** in the compositor's content container, in Bone's ink/bone colours, not drawn by the compositor. Cheap, no scene-layer changes; it does not slide with the page.
13. **Collapsed bar is a separate overlay view, not bottom-controls min-height.** See `collapsed-bar-overlay.md`.
14. **NTP search icon fix:** `ToolbarPhone.getLocationBarOffsetForFocusAnimation()` returns 0 on the NTP when the bar stays at the bottom. Upstream shifts the URL left on the NTP to make room for the fakebox's search icon; Bone has no fakebox, so after any focus and unfocus on an NTP (menu- or drag-opened) the bar's own icon was pushed out of view. One upstream line (`1-ntp-drag-after.png`).
15. **Site-information IPH off** (`IPH_SiteControls` in BoneDefaults). It tells Chrome users Page info moved from the lock to the menu; Bone users never had it on the lock (`1-iph-before.png`, `1-iph-after.png`).
16. **Card switcher replaces the Hub on phones** (superseded "no finger-following swipe-up", 2026-12-10). See
    `card-switcher-compositor-layout.md`, `decision-switcher-incognito-groups-last-tab.md`,
    `switcher-thumbnail-cache.md`.

17. **Five-button bar inside ToolbarPhone** (2026-12-10, supersedes 6, 12's label text and 13). See
    `decision-five-button-bar.md`, `address-bubble.md`, `decision-plus-search-new-tab-on-submit.md`,
    `decision-empty-state-is-dressed-ntp.md`, `finding-qr-scan-needs-play-services.md`,
    `finding-menu-button-opens-on-down.md`, `finding-focus-needs-browsing-layout.md`.

## Remaining gaps, by effort

- Owner on a real phone, 2026-12-10: bar slid with tab swipes and clashed with home/app-switch gestures. Fixed and
  measured, `decision-bar-clears-system-gestures.md`. Seen there: in the swipe texture the pill's left end shows a
  small bump (hidden address field background drawn into the texture, inferred), not in the live view.

- After the rebuild (2026-12-10): bubble label does not slide with a sideways swipe (now intended: the bar stays
  still too, owner's call); switcher header and bar count
  the empty-state tab as 1; "+" mode shows upstream's current-page row; the bubble now covers ~40 dp of page above
  the bar (page bottom-fixed content is covered more than before); a snackbar covers the bubble while shown;
  fixed 2026-12-10 [device, `.tmp/cleanup2/`]: Menu > New Incognito tab opens the search box over the incognito
  page; the bar counts regular plus incognito tabs like the switcher header (5 with one incognito tab); upstream's
  tab-group strip is never created (`BoneBar.showsTabGroupStrip`). Still open: the tab button's long-press menu
  offers "New tab" and "Add tab to new group". Seen fine: dark theme (`19-dark-pair.png`), incognito bar and status bar dark,
  switcher keeps the dark bar for an incognito tab, status bar dark over the switcher.
- Default-browser QA pass 2026-12-10 [seen on emulator], not fixed:
  - **M:** closing the last incognito card in the switcher leaves the bar's icons in the incognito tint (near
    invisible on the light pill) and the nav bar black until a reload or navigation; Close tab from the tab button
    does not. Fixed 2026-12-10: cause [read] is that upstream's theme providers follow the activity tab, null in
    any layout but browsing, so the model switch under the switcher re-tinted the bar half-way. Bone now colours
    the bar dark itself while the switcher shows and gives back what it had (`BoneThemeSync`,
    `card-switcher-compositor-layout.md`).
  - **M:** split screen: a ghost copy of the pill ~16dp above the real bar. Read: the container's height does reach
    ToolbarPositionController (`ToolbarControlContainer.onSizeChanged`), so the likely cause is a stale toolbar
    capture drawn at the old height after the gesture lift changes. Reproduced 2026-12-10 [emulator]: it is the
    compositor's bitmap of the toolbar, re-taken only when the content changes. Fix: `BoneBar.fitToGestures`
    re-takes it (`ControlContainer.doSynchronousLayout(true)`) whenever it changes the bar's height or padding.
    Seen after the fix [emulator]: no ghost in the top split pane, after scrolling, or after leaving split screen.
  - **S:** display size changed while running: the bar keeps the old density's sizes (pill clipped) until restart.
    Not reproduced 2026-12-10 with a `wm density` round trip [emulator]; the same re-take covers a stale bitmap.
  - **S:** switcher titles ignore the font scale (sizes in switcher units, not sp).
  - **S:** lookalike-domain interstitial: bubble says "about:blank".
  - **S:** typing `view-source:http://…` in search runs a Brave search for it. Bone's omnibox code only picks the
    target tab (`BoneOmnibox.route`); upstream's classifier treats view-source as a URL [read]. Traced 2026-12-10:
    upstream's, see `search/finding-view-source-search-default.md`.
  - **S:** first PDF opened shows upstream's "You can download PDFs here" IPH over the menu button.
  - ~~**S:** a cancelled touch past the last tab can still open search.~~ Fixed 2026-12-10 (second review T2): the
    old reading here was wrong, `swipeCancelled` is never called; Bone notes CANCEL itself, see
    `finding-swipe-cancel-not-reported.md` [emulator].

- QA pass 2 (2026-12-10, `.tmp/qa2/`) [emulator], seen and left alone:
  - **S:** fresh install shows no first run on purpose (`BoneDefaults` marks it complete); it lands on "No open
    tabs" with Search. Nothing there says Chrome or Google.
  - **S:** with no tabs, the tab button's accessibility label is the menu's ("Customize and control Bone").
  - **S:** the incognito new tab page says sites collect data "including Google" (upstream string).
  - **S:** branding misses Chrome in native strings beyond the error page; list in `docs/BRANDING.md`.
  - Upstream's, test-only: an adb BACK key that closes search leaves the key-up unseen by
    `ChromeTabbedActivity`, so its long-press timer opens "Show full history". The back gesture does not.

## Earlier gaps


- Done 2026-12-09 (second pass): no stacked empty NTPs, tab count on the left, bar at the bottom on NTP and focus, "+ New tab" hint, branding (`docs/BRANDING.md`).
- Done 2026-12-10 (third pass): NTP search icon (14), IPH (15), suggestions bottom-up (9), collapsed pill (13).
- **S:** headers and group gaps in the bottom-up list are coded but not seen on the device (a fresh profile has no grouped zero-suggest). The collapsed pill does not slide with the bar; it fades in once the bar has fully gone. Fullscreen-video and page-keyboard cases of the pill checked by code only.
- Done 2026-12-10: finger-following carousel switcher (16).
- **S:** status bar stays light over the dark switcher; bar stays visible in the switcher.
- **L:** floating rounded bar design.
