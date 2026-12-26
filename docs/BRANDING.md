# Branding

Bone is built from plain Chromium, whose user-visible name is "Chromium" in some places and "Chrome" or "Google
Chrome" in many others. Bone renames all of them to "Bone" with a script, the same way Koan does
(`~/Code/koan/scripts/branding.py`): branding is generated from upstream's own files at build time, never kept as
patches, so a Chromium bump costs a re-run, not a rebase of hundreds of string edits.

```sh
scripts/apply_branding.sh            # render the icons, then rebrand chromium/src (idempotent)
scripts/apply_branding.sh --revert   # put upstream's files back (before sync.sh or apply_patches.sh reverse)
scripts/apply_branding.sh --list     # the chromium/src files branding owns
scripts/apply_branding.sh --counts   # per-file rewrite counts, to refresh EXPECTED_REWRITES after a bump
```

Order after a sync: `apply_patches.sh apply`, then `apply_branding.sh`, then `build.sh`. The script saves each
file's upstream copy in `.branding-pristine/` (gitignored) the first time it touches it and always rewrites from that
copy, so re-runs are no-ops and `--revert` is exact. `apply_patches.sh export` skips every file `--list` prints, so
branding never leaks into `patches/`.

## What it changes

- **Strings.** In 23 `.grd`/`.grdp` files (Android UI, `chromium_strings.grd`, settings, site settings,
  permissions, autofill, passwords and others), the product name inside `<message>` bodies: `Google Chrome`,
  `Chrome` and `Chromium` become `Bone`. Not touched: "Chrome Web Store", "Chrome OS", "Chrome Enterprise", "Chrome
  Remote Desktop", "The Chromium Authors", "Chromium open source project", the `END_LINK_CHROMIUM` placeholder, and
  anything outside a message body (ids, descriptions, comments). Policy descriptions are not in the list (admins read
  them against Chrome's docs). Gemini/Glic/actor strings are skipped: those features are off.
- **Copyright.** The About page's "Legal information" line (`IDS_LEGAL_INFORMATION_SUMMARY`) says "The Chromium
  Authors" instead of "Google LLC": Bone is not Google's.
- **Launcher label and widgets.** `res_chromium_base/values/channel_constants.xml`: app name "Bone", "Bone
  bookmarks", "Bone search", "Bone quick action search".
- **Launcher shortcut.** `res_template/xml/launchershortcuts.xml`: the long-press shortcut upstream labels "New
  tab" (`@string/menu_new_tab`) points at `bone_search_shortcut`, "Search", a string added to
  `channel_constants.xml`. Bone has no new tab page to open; the shortcut opens the search box. The incognito
  shortcut keeps upstream's "New Incognito tab". The edit fails loudly when the upstream attribute is gone.
- **Icons**, all from `branding/mark.svg` (one `<path id="mark">` on a 24-unit box, a geometric "b" in ink
  `#2a2520`; background bone `#e8dcc4`). Rendered with `rsvg-convert` into `branding/out/` (gitignored), then
  copied in:
  - `res_chromium_base/mipmap-*/app_icon.png` (legacy, 48 dp): bone circle with the mark.
  - `mipmap-*/layered_app_icon.png` and `layered_app_icon_background.png` (108 dp): full-bleed bone with the mark.
    Both carry the whole icon because the launcher uses `ic_launcher_round.xml`, whose foreground is transparent
    (upstream bakes its logo into the background PNG), while `ic_launcher.xml` puts the foreground PNG over white.
  - `drawable/themed_app_icon.xml`: the mark as the Android 13+ monochrome layer.
  - `ic_chrome.xml` (notification small icon and similar) and `settings_chrome_product_24dp.xml` (About row): the
    mark, tinted.
  - `components/browser_ui/media/.../chrome_product_vd_24.xml`: the media notification's small icon (upstream's own
    white logo, not `ic_chrome`), the mark in plain white.

The mark is an original placeholder, not a designed logo. Replace `branding/mark.svg` (keep the `id="mark"` path)
and re-run; every size comes from that one file.

## Failing loudly

Upstream renames and rewords strings and moves resources. The script stops the build instead of shipping
half-branded output when:

- a file in its list is missing, or a replaced PNG is no longer listed in `chrome/android/BUILD.gn` (so Bone's copy
  would silently not ship);
- a string file gets fewer rewrites than `EXPECTED_REWRITES` records (more is a note: refresh the number with
  `--counts`);
- an anchor message (About page title, menu button label, `IDS_PRODUCT_NAME`, the sad-tab restart line) is gone or
  no longer names the product, or the copyright message no longer has its holder.

## Package id

`org.bone.browser` for release builds, `org.bone.browser.dev` for the dev profiles (`chrome_public_manifest_package`
in `config/args/dev-*.gn`; the `.dev` suffix lets a dev build sit next to a release one).

The Google Play build is `page.sharath.bone` (owner's choice, 2026-12-26), set by `scripts/build.sh` when
`BONE_PLAY_BUILD=true`; GitHub releases stay `org.bone.browser`, so the two install side by side. A published app's package
id can never change: Play, F-Droid and every installed copy identify the app by it, and a new id is a new app with
no update path or data. Changing the id also means a fresh install on a device (different app, different data).

## First run and data sent home

There is no first-run flow. Chromium's FRE is Chrome's: Google's terms of service, a sign-in offer and the line "Chrome
sends usage and crash data to Google". In a Chromium (non-Google-branded) build that line is not even true:

- Metrics upload is compiled out: `MetricsServiceAccessor::IsMetricsReportingEnabled` returns false unless
  `BUILDFLAG(GOOGLE_CHROME_BRANDING)` [read].
- Crash upload has no URL: the Java minidump uploader's crash server URL is null when not Chrome-branded [read].

So uploads are already off properly, at compile time; there is nothing for a user to consent to, and Bone has no
terms or account to offer. `BoneDefaults` seeds `first_run_flow = true`, which makes
`FirstRunFlowSequencer.checkIfFirstRunIsNecessary` return false; `FirstRunUtils.cacheFirstRunPrefs()` then sets
the native EULA-accepted pref, so every "after first run" path behaves normally. A fresh install opens straight on
the new tab page [device, 2026-12-09].

## Caveats

- **Translations.** Grit identifies a message by a fingerprint of its English text, so a rewritten message has no
  translation and shows in English in every locale. Bone is English-only for those strings until it ships its own
  `.xtb` rewrite (the same substitution applied to the matching translation files). Unchanged
  messages keep their translations.
- **Not rebranded:** "You and Google > Google services" in Settings (sign-in is off; the section is upstream's),
  "Help & feedback" (opens Google's help), and the Chrome Web Store / Chrome OS names (other products).
- String edits don't touch generated headers (grit writes only changed outputs), so a branding change repacks
  resources and doesn't trigger a big C++ rebuild.

## Finding strings

How the list was built, for the next sweep: dump the built APK's English strings with
`third_party/android_sdk/public/build-tools/<ver>/aapt2 dump resources out/<profile>/apks/ChromePublic.apk`,
keep entries containing Chrome/Chromium (348 non-policy hits at 159.0.8154.58), and map each resource name back to its
`IDS_` message (`foo_bar` ↔ `IDS_FOO_BAR`) to find the source `.grd`/`.grdp`. Native UI strings (WebUI pages, error
pages) need the same search over `chrome/app/*.grd*` and `components/*.grd*`.

That second search has not been done. `components/error_page_strings.grdp` was added after the offline page read
"Chrome will let you know when this page is ready" (seen on the emulator, 2026-12-10). A dry run of
`rebrand_messages` over the remaining `components/*.grd*` still finds the name in files with pages Android shows, not
yet checked message by message: `security_interstitials_strings.grdp` (29), `page_info_strings.grdp` (22),
`omnibox_strings.grdp` (21), `search_engine_choice_strings.grdp` (16), `ssl_errors_strings.grdp` (6),
`permissions_strings.grdp` (4), `history_strings.grdp` (2), `browsing_data_strings.grdp`,
`heavy_ad_intervention_strings.grdp` and `pdf_strings.grdp` (1 each).
