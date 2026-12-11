---
name: Chrome surface audit (menus, settings, context menus, promos)
description: Every user-visible option the dev build (159.0.8154.58) still carries from Chrome, with keep/remove/move, reason, cheapest mechanism and how it was checked; three //bone filters plus prefs and flags cover the removals in ~10 upstream lines (walked on an emulator 2026-12-10)
---

Working list for the "remove unnecessary Chrome options" job. Walked on a fresh `bone_audit` emulator (x86_64,
Android 16, Play image, port 5558) with `out/dev-x64/apks/ChromePublic.apk` built 2026-12-10 00:49, package
`org.bone.browser.dev`. Screenshots and UI dumps: `.tmp/surface-audit/shots/` (gitignored; `NN-name.png` + `.xml`,
helper scripts beside them).

Tags: **[device]** seen on the emulator. **[read]** read in source at the pin. **[inferred]** reasoning only.
Paths are under `chromium/src/`. Paths to Bone classes that don't exist yet are proposals.

## Built 2026-12-10 (what the build does now)

Built and walked on emulator-5554 with `out/dev-x64` from the clean-up build (evidence `.tmp/cleanup2/`):
F1, F2, P1, H1, H2 (pruner, search-index pruning, help icons and the empty-search help link), H3, plus the group
strip off (`BoneBar.showsTabGroupStrip`) and the top-level malware page (`../adblock/decision-top-level-block-page.md`).
Seen [device]: menu (New Incognito tab, History, Site controls, Downloads, Bookmarks, Recent tabs, Share, Find in
page, Reading mode, Install, Desktop site, Settings; icon row bookmark + download); Settings main, Privacy, Legal
(only "Open source licenses"), Autofill, Languages, Appearance (only Theme), Tabs; Settings search finds nothing for
translate / safe / homepage, and its empty state has no help link; link long-press menu; fresh-profile first run
(no Homepage row, third-party cookies blocked). Corrections to the audit below, by what the build showed:

- The "Check out faster with autofill / Add payment method" card has no preference key and is the only way to add a
  first card (it opens the local editor). Kept, against row "Payments > Check out faster".
- ubo-badware and URLhaus were already bundled (for subresources only); nothing was "added" for owner's call 1.
- G1: no release profile exists yet, so Developer options still shows in dev builds (as intended).
- F1 on an upgrade install: the Homepage row shows until the second start (cached feature param); a fresh install
  never shows it.
- P1 autofill: upstream's `AutofillClientProvider` rewrites `kAutofillUsingPlatformAutofill` at every start from
  the Android autofill availability, so Bone's default only sticks when a third-party service is already the system
  one at first start; with Google's service (the emulator) it reads "Autofill with Google", disabled.
- Left over, not in this pass: the tab-switcher button's long-press menu still offers "New tab" and "Add tab to new
  group" (upstream `TabSwitcherActionMenu`), "Move to inactive section" in Tabs settings (kept per row 245).

Provisional owner calls, each reversed in one place: malware/phishing → `"documents": true` in
`src/adblock/data/lists.json` (+ Safe Browsing / Safety check keys in `BoneSettings.HIDDEN`); passwords →
`kAutofillUsingPlatformAutofill` in `src/browser/bone_pref_defaults.cc` and the GPM keys in `BoneSettings.HIDDEN`;
Translate → `translate.enabled` in bone_pref_defaults.cc and the Languages keys + `translate_id` in
`BoneSettings`/`BoneAppMenu`; third-party cookies → `kCookieControlsMode` in bone_pref_defaults.cc.

## Findings that change decisions

- **Safe Browsing does nothing** [device]: `testsafebrowsing.appspot.com/s/phishing.html` loads with no
  interstitial, while Settings says "Standard protection is on" and Safety check says "Safe Browsing is on". The
  Android check runs through a GMS-backed handler that public builds lack (traced 2026-12-10: no handler, every
  check fails open as "safe"). The UI claims a protection that isn't there. The pref now defaults to off:
  `decision-safe-browsing-off.md`.
- **No built-in password manager** [device + read]: Autofill and passwords > Google Password Manager says
  "Stopped working on this device"; tapping it asks to update Google Play services. Android passwords need the
  internal GMS backend: `password_manager_android_util::IsPasswordManagerAvailable` returns false without
  `IsInternalBackendPresent()` (`chrome/browser/password_manager/android/password_manager_android_util.cc:34`).
  The only route to saved passwords is Android's autofill framework (third-party managers), which Chromium supports
  behind the pref `autofill.using_virtual_view_structure` (default false, `components/autofill/core/common/autofill_prefs.cc:144`).
- **Translate is dead** [device + read]: no menu item or prompt on `fr.wikipedia.org`. Without a Google API key
  `TranslateManager` prevents all triggering (`components/translate/core/browser/translate_manager.cc:216,992`).
  The settings for it still show.
- **"Install" is only a shortcut** [device]: "Install and create shortcut" > Install opens Android's pin-shortcut
  sheet, so both options do the same thing (no WebAPK minting server).
- **Help goes to Google** [device]: menu "Help & feedback" opens `support.google.com` (Chrome's help centre); every
  Settings page has the same help icon, and settings search shows "Try searching the help center".
- **Settings search indexes sub-page rows** [device]: searching "password" lists Google Password Manager and the
  leak-detection toggle. Whatever is hidden must also leave the search index.
- Voice search works through the system recognizer [device: Google's on this image]; Lens, Read Aloud, Gemini
  context items, the Discover feed, and the Touch to Search bar (with Brave as DSE) are already absent [device].
- Downloads land in public `Download/` [device: `content://media/external/downloads`, owner Bone], though
  Settings > Downloads shows the app-private staging folder as the location (upstream quirk, left).
- Emulator crashed once (SwiftShader segfault in the emulator process) while opening an incognito tab; not
  reproduced after restart. Treat as emulator noise [inferred].

## Mechanisms (cheapest first)

Every removal below falls to one of these. Names of new Bone classes are proposals.

| # | Mechanism | Covers | Upstream lines |
|---|---|---|---|
| F1 | Feature `HomeButtonRemoval` with params `remove_home_button_everywhere=true`, `apply_to_all_countries=true` in `BoneDefaults.ENABLED_FEATURES` (Java `BooleanCachedFeatureParam`s, so seeded too) | Homepage settings row, its search entry, home button/menu item for good (`HomepageManager.isHomeButtonRemovalEverywhereEnabled`, `chrome/android/java/src/org/chromium/chrome/browser/homepage/HomepageManager.java:119`) | 0. **[device: row and search hit gone via command-line file]** |
| F2 | Feature `AndroidTipsNotifications` off in `BoneDefaults.DISABLED_FEATURES` | Chrome "tips" notifications (Lens, quick delete, bottom omnibox, Enhanced SB tips; `chrome/browser/tips/features/*.cc`). On by default (`components/segmentation_platform/public/features.cc:202`) | 0 [read] |
| P1 | Pref defaults in `src/browser/bone_pref_defaults.cc` (existing hook at the end of `RegisterProfilePrefs`) | see "Pref defaults" below | 0 |
| G1 | GN `android_channel = "stable"` in the release profile (none exists yet) | Developer options row: `DeveloperSettings.shouldShowDeveloperSettings` returns true for channel ≤ DEV, "default" included (`chrome/android/java/src/org/chromium/chrome/browser/tracing/settings/DeveloperSettings.java:48`). Keep it in dev profiles. Other effects of the channel not checked. | 0 [read] |
| H1 | **App-menu filter**: `BoneAppMenu.filter(modelList, context)` (bar-only rows hidden only where Bone's bar is installed) at the end of `TabbedAppMenuPropertiesDelegate.buildMenuModelList()` (`chrome/android/java/src/org/chromium/chrome/browser/tabbed_mode/TabbedAppMenuPropertiesDelegate.java:~307`), dropping `ListItem`s by `AppMenuItemProperties.MENU_ITEM_ID` and, inside the `icon_row_menu_id` item, the button models by id. Bone class goes in `bone_chrome_java_sources` (compiled into chrome_java, sees these classes; no BUILD change). Covers page, NTP, incognito and Hub menus (same method). | all app-menu removals | ~2 |
| H2 | **Settings filter**: one table `{fragment class name → pref keys}` in `BoneSettings`, used three ways: (a) `getSupportFragmentManager().registerFragmentLifecycleCallbacks(BoneSettings.pruner(), true)` in `SettingsActivity.onCreate` next to upstream's (`chrome/android/java/src/org/chromium/chrome/browser/settings/SettingsActivity.java:~242`), hiding keys on `onFragmentResumed`; (b) `BoneSettings.pruneIndex(indexData)` before `indexData.resolveIndex(...)` in `SettingsSearchCoordinator` (`chrome/android/java/src/org/chromium/chrome/browser/settings/search/SettingsSearchCoordinator.java:~1230`); ids are `fragmentClass + delimiter + key` (`PreferenceParser.createUniqueId`), and removing a header drops its subtree; (c) help icon: make `SettingsMenuHelper.onPrepareOptionsMenu` call `removeHelpMenuItems(menu)` always, not only when shown in a tab (`chrome/android/java/src/org/chromium/chrome/browser/settings/SettingsMenuHelper.java:~104`). | all settings removals, help icons | ~6 |
| H3 | **Context-menu filter**: `BoneContextMenu.filter(groupedItems)` before `buildContextMenu()` returns (`chrome/android/java/src/org/chromium/chrome/browser/contextmenu/ChromeContextMenuPopulator.java:556`), dropping by `ChromeContextMenuItem.Item` id. | link/image/page menu removals | ~2 |

Total for everything below: **~10 upstream lines in 5 Java files**, all in `chrome_java`; the rest is //bone code,
flags, prefs. No removal here needs a large patch; the large items are replacements (see "Deferred").

H2 caveats for the implementer [read + inferred]:
- Hide with `setVisible(false)` rather than `removePreference`. `MainSettings.updatePreferences()` re-adds removed
  keys it manages (`addPreferenceIfAbsent`, `MainSettings.java:748`) on every `onStart` and on observer callbacks;
  a present-but-invisible preference is not re-added. Upstream rarely calls `setVisible(true)` on these keys (check
  `GoogleServicesSettings` and `TabsSettings`, which do call `setVisible`).
- Pages that rebuild their screen on data changes (`AutofillPaymentMethodsFragment`, `AutofillProfilesFragment`)
  re-create preferences after resume; check on a device that a hidden row stays hidden after adding a card/address.
  If not, prune again from a `PreferenceGroup` hierarchy listener in the pruner, still no upstream line.
  Done 2026-12-10 (second review T5): `BoneSettings` re-prunes whenever a row view attaches to a hidden page's list,
  see `gestures/finding-settings-rows-reappear.md`.
- Hiding a whole page = hide its row in the parent and its header in the index; the fragment stays reachable only
  through intents nobody sends.

## Pref defaults (P1)

| Pref | Bone | Upstream | Why |
|---|---|---|---|
| `autofill.using_virtual_view_structure` (`autofill::prefs::kAutofillUsingPlatformAutofill`) | true | false | Third-party password managers (Bitwarden, 1Password, ...) fill in Bone out of the box. The only working password route. If the system autofill service is Google's, upstream already reports `ANDROID_AUTOFILL_SERVICE_IS_GOOGLE` and falls back (`AutofillClientProviderUtils.java:104`) [read]. Not tried on device. |
| `search.contextual_search_enabled` (`prefs::kContextualSearchEnabled`) | `"false"` | `""` (uninitialised) | Touch to Search is Google-only and inert with Brave [device], but turns on if the user picks Google. |
| `translate.enabled` (`translate::prefs::kOfferTranslateEnabled`) | false | true | Collapses the translate section and stops any offer; translation can't work without a key. Optional once H2 hides the section. |
| `profile.password_manager_leak_detection` | false | true | Leak check needs Google; the toggle is hidden by H2, this keeps the state honest. |
| `profile.cookie_controls_mode` (`content_settings::prefs::kCookieControlsMode`) | 1 (block third-party) **owner's call** | 0 (allowed) [device: "Third-party cookies are allowed"] | See owner's calls. |

Prefs are registered by keyed services; the existing hook runs after them (see `feature-flags.md`). Each new one
must be checked for a `SetDefaultPrefValue` DCHECK on first run [inferred safe for these, all registered by
`RegisterProfilePrefs` callees].

## 1. App menu, web page [device: `04-menu-page`, `05-...`]

Target with the bar rebuild (reload/forward, tabs, +, QR, menu; Share in the menu; no NTP): icon row (bookmark,
download) + New Incognito tab, History, Site controls, Downloads, Bookmarks, Share…, Find in page, Reading mode,
Install/shortcut, Desktop site, Settings: 11 rows instead of 17.

| Entry | Decision | Reason | Mechanism | Confirmed |
|---|---|---|---|---|
| Icon row: Back | remove | Back is the edge swipe | H1 (`back_menu_id` inside `icon_row_menu_id`) | device |
| Icon row: Forward | remove | On the bar's reload/forward slot | H1 (`forward_menu_id`) | device |
| Icon row: Bookmark star | keep | Only way to bookmark | — | device |
| Icon row: Download page | keep | Save page offline | — | device |
| Icon row: Refresh | remove | Bar + pull-to-refresh | H1 (`reload_menu_id`) | device |
| New tab | remove | "+" opens search; no NTP | H1 (`new_tab_menu_id`) | device |
| New Incognito tab | keep | Private browsing | — | device |
| Add tab to new group | remove | Card switcher has no groups; owner: mostly one tab | H1 (`add_to_group_menu_id`, `create_new_tab_group_menu_id`) | device |
| History | keep | People miss it | — | device |
| Delete browsing data (quick delete) | remove from menu | Also in History and Privacy; menu is to be short | H1 (`quick_delete_menu_id`, its divider) | device |
| Site controls (Page info) | keep | Permissions, cookies, Bone's per-site ad-block switch | — | device |
| Downloads | keep | | — | device |
| Bookmarks | keep | | — | device |
| Recent tabs | keep-but-move | Only "Recently closed" (no sync), useful to reopen a tab; belongs in Bone's switcher. Remove from menu when the switcher offers it | H1 (`recent_tabs_menu_id`) later | device |
| Share… | keep | Share left the bar for the menu | — | device |
| Find in page | keep | | — | device |
| Show Reading mode | keep | Reader view, local | — | device |
| Install and create shortcut | keep | Home-screen shortcut works; "Install" only makes a shortcut too (finding above). Making it one "Add to home screen" entry is cosmetic, defer | — | device |
| Desktop site | keep | | — | device |
| Settings | keep | | — | device |
| Help & feedback | remove | Opens Chrome's help on support.google.com | H1 (`help_id`, and `help_parent_menu_id` for submenus) | device |
| Translate | nothing to do | Absent without API key | — | device + read |
| Update Bone (`update_menu_id`) | nothing to do | No updater in public builds; never shows | — | inferred |
| New window / New Incognito window / Move to other window / Manage windows | remove | Phone browser; these appear in split-screen or desktop windowing (`TabbedAppMenuPropertiesDelegate.shouldShowNewWindow`, `:1670`) | H1 (`new_window_menu_id`, `new_incognito_window_menu_id`, `move_to_other_window_menu_id`, `manage_all_windows_menu_id`) | read |
| Get image descriptions | remove | Google server feature; shows only with TalkBack | H1 (`get_image_descriptions_id`) | read |
| Price tracking, Lens, Ask Google, Listen to feed, Paint preview, Extensions, Read aloud | nothing to do | Off by flag or no public impl | — | device (absent) + read |
| Open with (PDF), Open in app, Page zoom (a11y option), Dark-theme toggle (needs dark app theme), Managed by, Default browser promo item | keep | Conditional, local, useful when they show | — | read |

## 2. App menu, NTP / empty state [device: `02-menu-ntp`]

Same list as above minus page items, plus:

| Entry | Decision | Reason | Mechanism | Confirmed |
|---|---|---|---|---|
| Customize new tab page | remove | NTP is going away | H1 (`ntp_customization_id`) | device |
| Icon row on NTP | as page | | H1 | device |

## 3. App menu, incognito [device: `07-menu-incog-ntp`, `08-menu-incog-page`]

Same entries as the page menu minus Delete browsing data and Recent tabs (upstream hides both); same decisions.

## 4. Tab switcher (Hub) and toolbar long-press menus [device: `10`, `11`, `13`, `14`, `15`]

Superseded by the bar and switcher rebuild (`gestures/decision-button-bar-card-switcher.md`): these menus hang off
views Bone replaces. No separate work; listed so the rebuild doesn't port them.

| Surface | Entries seen | Decision |
|---|---|---|
| Hub menu (regular) | New tab, New Incognito tab, New tab group, Close all tabs, Select tabs, Delete browsing data, Settings | rebuild: keep Close all tabs and New Incognito tab in Bone's switcher; drop group/select |
| Hub menu (incognito) | New tab, New Incognito tab, New tab group, Close all Incognito tabs, Select tabs, Settings | same |
| Hub tab-card long-press | Add tab to new group, Add to bookmarks, Share, Pin tab, Mute site, Select tab, Close tab | rebuild decides; groups out |
| Hub panes | Standard tabs, Incognito tabs, Tab groups | Tab groups pane out with the Hub |
| Tab button long-press | Close tab, New tab, New Incognito tab, Add tab to new group | dies with the bar rebuild |
| Address bar long-press | Move address bar to the top, Copy link | dies with the bar rebuild; top position is not a Bone layout |

## 5. Context menus [device: `17-ctx-link`, `19-ctx-image`, `21/22-text-sel`, `58-img-ctx`, `55-share`]

| Entry | Decision | Reason | Mechanism | Confirmed |
|---|---|---|---|---|
| Link: Open in new tab | keep | | — | device |
| Link: Open in new tab in group | remove | No groups | H3 (`Item.OPEN_IN_NEW_TAB_IN_GROUP`) | device |
| Link: Open in Incognito tab | keep | | — | device |
| Link: Open in new window | remove | Single-window phone browser; shows on Android S+ while under the instance limit (`MultiWindowUtils.isLinkNavigationToNewWindowSupported`) | H3 (`Item.OPEN_IN_NEW_WINDOW`, `OPEN_IN_OTHER_WINDOW`, `OPEN_IN_INCOGNITO_WINDOW`) | device |
| Link: Preview page | keep | Arc-style peek (parity map) | — | device |
| Link: Copy link address / Copy link text | keep | | — | device |
| Link: Download link | keep | | — | device |
| Link: Add to reading list | remove | Reading list duplicates bookmarks; few settings | H3 (`Item.READ_LATER`) | device |
| Link: Share link | keep | | — | device |
| Image: Open image in new tab, Preview image, Copy image, Download image, Share image | keep | | — | device |
| Image: Search with Lens / Search image | nothing to do | Absent | — | device |
| Text selection: Copy, Select all, Web search, Share | keep | Web search runs the default engine | — | device |
| Text selection overflow: Read aloud, Ask Gemini | leave | Other installed apps' `PROCESS_TEXT` actions (Google app on this image), not Bone's | — | device |
| Touch to Search bar | off | See P1 `search.contextual_search_enabled` | P1 | device (inert with Brave) |
| Page (empty space) menu: Send to your devices, Translate | remove | Sync / no key. Menu only appears for mouse, keyboard or desktop-UA long-press (`shouldShowEmptySpaceContextMenu`, `:488`) | H3 (`Item.SEND_TAB_TO_SELF`, `Item.TRANSLATE`) | read |
| Page menu: Save page, Print, Share, QR code, Reading mode, Back/Forward/Reload | keep | | — | read |
| Share sheet: Copy link, Long Screenshot, Print, QR Code, Android targets | keep | All local | — | device |

## 6. Settings, main page [device: `30`, `31`]

| Entry | Decision | Reason | Mechanism | Confirmed |
|---|---|---|---|---|
| Search settings box | keep | Works; must follow H2's index pruning | H2b | device |
| Settings promo card (default-browser) | keep | Asks to make Bone default; good for Bone | — | read |
| "You and Google" header + Google services | remove (move one row) | Sign-in off; metrics compiled out; rest Google-only. "Improve search suggestions" moves to Privacy (below) | H2 (`MainSettings`: `account_and_google_services_section`, `google_services`, `sign_in`) | device |
| Search engine | keep | | — | device |
| Address bar (Top/Bottom) | remove | Bone's bar is bottom-only by design; top would break the gesture bar | H2 (`address_bar`) | device |
| Privacy and security | keep (trimmed, §7) | | — | device |
| Safety check | remove | Its checks are dead or false here: passwords (no backend), "Bone is up to date" (no updater), "Safe Browsing is on" (it isn't), and it offers "Sign in to Bone" while sign-in is off. Permission auto-revoke stays in Site settings | H2 (`safety_hub`) | device |
| Default browser | keep | | — | device |
| Autofill and passwords | keep (trimmed, §8) | | — | device |
| Tabs and tab groups | keep (trimmed) | Archive timing is a Bone feature | — | device |
| Homepage | remove | No home button, no NTP | F1 | device (flag tried) |
| Notifications | keep | Opens Android's app notification settings | — | device |
| Appearance | keep (trimmed) | | — | device |
| Accessibility | keep | All local, people need it | — | device |
| Site settings | keep | | — | device |
| Languages | keep (trimmed) | Accept-Language and app language | — | device |
| Downloads | keep | Location chooser (SD card) | — | device |
| Developer options | remove in release | Tracing only | G1 | read |
| About Bone | keep (trimmed) | | — | device |
| Help icon (top right, every page) | remove | Google help centre | H2c | device |
| Gemini settings (`glic`) | nothing to do | Hidden with `Glic` off | — | device (absent) |

## 7. Settings > Privacy and security [device: `36`, `37-priv-*`]

Fragment `org.chromium.chrome.browser.privacy.settings.PrivacySettings`.

| Entry | Decision | Reason | Mechanism | Confirmed |
|---|---|---|---|---|
| Delete browsing data (page: time range, history, cookies, cache, tabs, saved passwords, autofill, site settings) | keep | | — | device |
| Privacy Guide | remove | Guided tour of Google-centric toggles (SB, MSBB, sync) | H2 (`privacy_guide`) | device |
| Third-party cookies | keep | Default is owner's call | — | device |
| Send a "Do Not Track" request | keep | Cheap, local | — | device |
| Preload pages (No / Standard / Extended) | keep | Local setting; the Google prefetch proxy part fails silently [inferred] | — | device |
| Lock Incognito tabs when you leave | keep | | — | device |
| Safe Browsing (Enhanced / Standard / No protection) | remove | Does nothing (finding above) | H2 (`safe_browsing`) | device |
| Warn you if a password was compromised | remove | Needs Google + a password store | H2 (`password_leak_detection`) + P1 | device |
| Always use secure connections | keep | | — | device |
| Use secure DNS | keep | | — | device |
| JavaScript optimization & security | remove here | Duplicate of the Site settings category of the same name | H2 (`javascript_optimizer`) | device |
| Access payment methods (canMakePayment) | keep | Privacy toggle, local | — | device |
| "For more settings... go to Google Services" link | remove | Points at the removed page | H2 (`sync_and_services_link`) | device |
| Improve search suggestions (moved in) | keep-but-move | Only real row of Google services: sends typing to the DSE. Add as a `ChromeSwitchPreference` bound to `search.suggest_enabled` from the H2 pruner when Privacy resumes (//bone code, no extra upstream line) | H2 + //bone | device (row seen in Google services) |

## 8. Settings > Autofill and passwords [device: `38`, `40-gpm`, `41-autofill-*`]

Fragments `...autofill.settings.AutofillAndPasswordsFragment`, `...autofill.settings.AutofillPaymentMethodsFragment`,
`...autofill.settings.AutofillProfilesFragment`, `...autofill.settings.options.AutofillOptionsFragment`.

| Entry | Decision | Reason | Mechanism | Confirmed |
|---|---|---|---|---|
| Google Password Manager | remove | "Stopped working on this device" | H2 (`autofill_and_passwords_gpm`) | device |
| Sign-in promo on this page | nothing to do | Hidden with sign-in off | — | device (absent) |
| Payments > Save and fill payment methods, cards list, Add card | keep | Local cards work without Google [inferred] | — | device |
| Payments > Verify it's you, Save security codes, Add IBAN | keep | Local | — | device |
| Payments > Card benefits | remove | Google Pay server data | H2 (`card_benefits`) | device |
| Payments > "Check out faster with autofill / Add payment method" (Google Account card) | remove | Google Account upsell | H2 (key not read; find in `AutofillPaymentMethodsFragment`) | device |
| Payments > Payment apps | remove | Android payment apps, niche | H2 (`payment_apps`) | device |
| Payments > Loyalty cards | remove | "Manage in Google Wallet" | H2 (`loyalty_cards`) | device |
| Contact info > Addresses (save/fill, add) | keep | | — | device |
| Contact info > Verified email section | remove | Email-provider verification, Google-led, niche | H2 (`autofill_email_verification_*` keys in `AutofillProfilesFragment`) | device |
| Identity docs (licences, IDs, passports) | remove | Autofill AI, shown disabled here | H2 (`autofill_and_passwords_identity_docs`) | device |
| Travel (traveler numbers, vehicles) | remove | Same | H2 (`autofill_and_passwords_travel`; also `_shopping`, `_personal_context` if they appear) | device |
| Autofill settings > provider: "Autofill with Google" / "Autofill using another service" | keep, default to another service | The working password route; see P1 | P1 | device |
| Autofill settings > Smarter form understanding | remove | Google servers | H2 (`autofill_ai_category`, `autofill_ai_switch`) | device |
| Autofill settings > Verify it's you to autofill sensitive info | remove | Belongs to the AI docs removed above | H2 (`autofill_ai_authentication_switch`) | device |

## 9. Settings > other pages [device: `32`–`48`]

| Page > entry | Decision | Reason | Mechanism | Confirmed |
|---|---|---|---|---|
| Google services (whole page) | remove | see §6 | H2 | device |
| Search engine list (Google, Bing, DuckDuckGo, Ecosia, Brave) | keep | Choice is the point | — | device |
| Tabs > Move to inactive section (Never/7/14/21 days, archive duplicates, auto-close) | keep | Bone's archive defaults | — | device |
| Tabs > Automatically open tab groups from other devices | remove | Sync only | H2 (`auto_open_synced_tab_groups_switch`) | device |
| Appearance > Theme (System/Light/Dark, Darken websites) | keep | | — | device |
| Appearance > Toolbar shortcut | remove | Bar slots are fixed by Bone's design; pref already off | H2 (`AppearanceSettingsFragment`: `toolbar_shortcut`) | device |
| Accessibility (default zoom, saved zoom, zoom in menu, force zoom, simplified view, caret browsing, captions, touchpad swipe) | keep | | — | device |
| Languages > app language, preferred languages | keep | | — | device |
| Languages > Translation settings section | remove | Dead without key | H2 (`translation_settings_section`, `translate_switch`, `translation_advanced_settings_section`) + P1 `translate.enabled` | device |
| Downloads > Download location | keep | | — | device |
| About > Application version, Operating system | keep | | — | device |
| About > Legal > Open source licenses | keep | Licence duty | — | device |
| About > Legal > Google Terms of Service, "Bone & ChromeOS Additional Terms of Service", Google Privacy Policy | remove | Google's terms; the middle one is a branding-script artefact of "Chrome & ChromeOS" | H2 (`LegalInformationSettings`: `google_terms_of_service`, `chrome_additional_terms_of_service`, `privacy_policy`) | device |
| Developer options > Tracing | remove in release | G1 | G1 | read |
| Touch to Search page | goes with Google services | | H2 + P1 | device |

## 10. Settings > Site settings [device: `43`, `44-ss-*`]

All categories are Chromium's local content settings and work offline: All sites, Location, Camera, Microphone,
Notifications, Embedded content, Motion sensors, NFC, USB, Serial, HID, File editing, Clipboard, VR, AR, Your device
use, Local network, Apps on device, Third-party cookies, JavaScript, Pop-ups and redirects, Sound, Intrusive ads,
Protected content, Third-party sign-in, Auto-verify, On-device site data, Desktop site, Dark theme for sites,
Background sync, Automatic downloads, JavaScript optimization, Saved zoom, Data stored, Automatically remove
permissions. **Keep all**: it is one sub-page people reach only on purpose, and trimming categories saves nothing.
"Intrusive ads" is Bone's ad-block switch with Chrome's wording ("Blocked on some sites"), see
`adblock/decision-ads-setting-switch.md`; rewording is a string patch, deferred.

## 11. First run, promos, other screens

| Surface | Decision | Reason | Mechanism | Confirmed |
|---|---|---|---|---|
| First-run flow | already gone | `first_run_flow` seed | BoneDefaults | device (fresh install opens on the NTP) |
| Notification-permission ask | already delayed a week | | BoneDefaults | device (none on first run) |
| Chrome tips notifications | remove | Promo notifications for Lens, Enhanced SB, quick delete, bottom omnibox | F2 | read |
| Sign-in promos (bookmarks, recent tabs, NTP, settings) | already gone | `signin.allowed` false | — | device (none seen) |
| Incognito NTP text ("You've gone Incognito", 3P cookies card) | keep | Accurate; mentions Google in a general sentence only | — | device |
| History page (search, delete browsing data, CCT disclaimer) | keep | | — | device |
| Bookmarks page (Mobile bookmarks, Reading list folder) | keep | Reading list folder stays; only the link-menu entry goes | — | device |
| Downloads page (storage summary, settings gear) | keep | | — | device |
| Recent tabs page (Recently closed, Show full history) | keep-but-move | see §1 | — | device |
| Page info sheet (connection, cookies, permissions, last visited) | keep | | — | device |
| Voice search (omnibox mic) | keep | System recognizer; absent on phones without one [inferred] | — | device |
| Settings search "Try searching the help center" | remove | Google help | small: find the view in `SettingsSearchCoordinator` empty state; skip if it costs more than a line | device |
| Default-browser promo (menu item, settings card, messages) | keep | | — | read |

## Owner's calls (recommendation first)

1. **No phishing/malware protection exists.** Safe Browsing UI goes either way. Recommend adding malware and
   phishing lists to the ad-block engine (uBlock's "Badware risks" list, URLhaus malicious-URL list) so Bone blocks
   known-bad sites by its own means. Alternative: ship without and say so. *Built provisionally 2026-12-10: both
   lists turned out to be bundled already; what was missing was blocking the page itself
   (`../adblock/decision-top-level-block-page.md`). No phishing-specific list
   (`../adblock/finding-phishing-list-not-added.md`).*
2. **No built-in password store.** Recommend relying on Android autofill providers (P1 pref, zero code) and not
   restoring a local store now; a local store would be a picked patch from a fork (which fork carries one for M159
   was not checked) and is large to keep alive.
3. **Translate.** Recommend removing it outright; on-device translation is a large project and Google's needs a
   key Bone can't ship.
4. **Third-party cookies default.** Recommend block by default (P1 `profile.cookie_controls_mode = 1`): Bone is a
   privacy-leaning browser with an ad blocker; some embedded logins break, users can allow per site.

## Deferred (large or cosmetic)

- Reword "Intrusive ads" and the "Install" dialog (string/Java patches).
- Replace Hub menus and long-press menus: part of the switcher and bar rebuild.
- Phishing-specific list in the ad-block engine (owner's call 1; badware/URLhaus page block is built).
