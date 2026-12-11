---
name: Patch workflow for the Chromium series
description: Proposed apply/export/bump workflow, branding, args.gn, licence and stack-on-Vanadium verdict, from reading Vanadium, Titanium, Cromite, ungoogled-chromium and brave-core source (2026-12-09)
---

> Status 2026-12-09: research input, partly not adopted. Bone does not stack on Vanadium and uses Koan's per-file
> patch layout instead of a series file; see `decision-patched-chromium.md`. The findings on rebranding, GN args,
> version bumps, licences and which patches are worth picking still stand.

Status: proposal. Owner decisions listed at the end. `(inferred)` marks things not read in source.

Studied at (shallow clones in `.tmp/patch-study/`, scratch, may vanish; URLs are the durable evidence):
- Vanadium tag `159.0.8154.58.0` (f776abbd70ba) https://github.com/GrapheneOS/Vanadium
- Titanium (ex-Helium) b6a348897bff, 2026-12-02 https://github.com/jqssun/android-titanium-browser
- Cromite 3724efc6ede3, 2026-09-19, still on 153.0.8010.37 (`build/RELEASE`) https://github.com/uazo/cromite
- ungoogled-chromium 643d2e496b5d, 158.0.8127.107 https://github.com/ungoogled-software/ungoogled-chromium
- brave-core master 63e2f70a1f55 via `gh api`, pins Chromium 160.0.8195.11 in `package.json`

## What each project does

| | Vanadium | Titanium | Cromite | ungoogled | Brave |
|---|---|---|---|---|---|
| Unit | 1 commit per change, 313 patches, 122 MB | Vanadium + 197-line `patch.sh` of `sed` | 1 per feature, 327 patches | 1 per change, 112 in `patches/series` | 1 per upstream file, 1625 patches |
| Order | number in filename | Vanadium order, then sed | `build/cromite_patches_list.txt` | quilt `series` | none needed (per file) |
| Apply | `git am --whitespace=nowarn --keep-non-patch` | same, after `rm` of unwanted Vanadium patches | `git am` with `FILE:` trailer injected | GNU `patch -p1 --ignore-whitespace --forward`, no fuzz allowed | `git apply`, `.patchinfo` stamps |
| Regenerate | whole dir re-exported per bump (`git format-patch --zero-commit`) | n/a | `export-single-patch.sh`: `format-patch --full-index --zero-commit`, then strips `index` lines | `quilt push -a --refresh` | `pnpm run update_patches` from working-tree diff |
| New code | `vanadium/` dir created by patches | `titanium/` (renamed Vanadium dir) + `extensions/` copied in | inside patches | `third_party/ungoogled/` via patch | separate repo at `src/brave` |

Evidence: `vanadium/args.gn`, `vanadium/generate-release`, `vanadium/tools/common/apply_subprojects_patches.py`;
`helium/build.sh`, `helium/patch.sh`, `helium/.github/workflows/build.yml`; `cromite/tools/*.sh`,
`cromite/tools/images/cromite-source/apply-cromite-patches.sh`, `cromite/.github/workflows/check-git-apply.yaml`;
`ungoogled/docs/developing.md`, `ungoogled/docs/design.md`, `ungoogled/devutils/validate_patches.py`;
brave `docs/patching_and_chromium_src.md`, `docs/best-practices/patches.md`, `docs/plaster.md`,
`docs/chromium_version_upgrade.md`, `build/BUILD.gn` (config `brave_chromium_src_support`).

GrapheneOS build docs (https://grapheneos.org/build#browser-and-webview): checkout tag, `git am ../patches/*.patch`,
then `gclient sync -D`, `gn args`, `chrt -b 0 autoninja ... vanadium_browser_apk`, `../generate-release out`.

## Practices that cut rebase conflicts, best first

1. **New code in its own directory, upstream files get one-line hooks.** Vanadium: `vanadium/chromium_src/<mirror
   path>/...` holds Java/C++/GN; upstream gets `import(...ext_sources.gni)` + `sources += ...` (patch 0040 touches
   11 lines of `chrome/android/BUILD.gn` and makes every later Java file addition a zero-upstream-diff change).
   Brave rules: `sources += brave_sources` from a gni, never several deps on one upstream target, no multiline
   patches, `#define BRAVE_FOO_H` hook macros (`docs/best-practices/patches.md` PATCH-004..007).
2. **Conflict padding in shared lists.** Every Vanadium `*_ext_*.gni` wraps each list in three identical comment
   lines ("Three lines of code for minimizing conflicts in rebasing changes"), so two patches appending to the same
   list never share diff context. Cheap, copy it.
3. **Flip defaults in one place.** Vanadium has ~78 one-line `disable-X-by-default` patches; Titanium instead injects
   `feature_overrides.EnableFeature(...)` into `ChromeBrowserFieldTrials::RegisterFeatureOverrides`
   (`chrome/browser/chrome_browser_field_trials.cc:136`). One hook calling `bone::RegisterFeatureOverrides()` in
   our dir keeps upstream untouched; a removed feature is a compile error, not a silent no-op.
4. **Generated edits are scripts, not patches.** Vanadium's string rebrand is 2 patches of 793k lines (0001/0002),
   produced by a documented `sed -ri 's/\b(Google )?Chrom(e|ium)\b/Vanadium/g'` over grd/xtb lists. ungoogled
   keeps domain substitution as a reversible post-step and forbids baking it into patches. Brave's plaster
   (`rewrite/*.yaml`) is a regex rewrite with a required match `count`, which fails loudly. Titanium's plain `sed`
   silently does nothing when upstream text moves: avoid that form.
5. **Stable names + series file, not numbers.** Vanadium's M159 port commit renamed 111 patches with 100% identical
   content just because numbering shifted (`git show --name-status 4644a40`). Cromite/ungoogled insert by editing
   one line of the series file.
6. **Intent tags in subjects.** Vanadium `[tmp]`, `[upstream]`, `[bugfix]`; its subproject applier auto-skips
   failing `[tmp]`/`[upstream]` patches (landed upstream). Cromite `:NOEXPORT:` marks commits never exported.
7. **Sub-repos get separate series.** `v8`, `third_party/*/src` are separate git repos in a gclient checkout, so a
   `git am` on src cannot touch them. Vanadium keeps `subprojects_patches/<repo path>/` applied per repo; Cromite
   instead re-commits v8/skia/devtools/boringssl into src as `:NOEXPORT:` blobs (heavy).
8. **Java has no shadowing.** Brave rewrites bytecode with ASM (heavy). Vanadium uses static `*Hooks` classes in
   its dir plus one call line upstream (`LaunchIntentDispatcherHooks.java`, `PrivacySettingsExt.java`). Use that.
   C++ header shadowing via one `-iquote //bone/chromium_src` config (Brave `build/BUILD.gn`) is cheap; `.cc`
   replacement needs Brave's siso `redirect_cc` handler, skip it.

## Proposed layout in this repo

```
CHROMIUM_VERSION            # upstream tag (already exists)
VANADIUM_VERSION            # e.g. 159.0.8154.58.0, only if stacking (recommended, see verdict)
vanadium.exclude            # globs of Vanadium patches we drop, one reason comment per line
engine/                     # our new code; symlinked to chromium/src/bone (inferred to work; test on first build)
  chromium_src/<mirror>/    # hook targets: *_ext_*.gni, *Hooks.java, feature overrides
  android/java/res_bone_base/  # icons, channel_constants.xml (app name)
patches/series              # order; '#' comments; groups: build, branding, defaults, ui, extensions, fixes
patches/<group>/<name>.patch
patches/subprojects/<repo path>/series + *.patch
rewrite/*.py or *.yaml      # counted regex rewrites (rebrand strings), run after patches, never exported
build/args/{common,dev,release}.gn
scripts/{sync,apply,export,bump,check,build}.sh
```

Why a symlinked overlay instead of new files inside patches (Vanadium style): our gesture UI will be most of the
code; as real files it has normal blame, review and history, and rebases never touch it. `chromium/src/bone` goes
in `src/.git/info/exclude`. Fallback if GN/siso dislike the symlink: rsync copy in `apply.sh` (inferred risk).

## Patch file convention

Each patch is `git format-patch --zero-commit --no-signature -N -p` output (no stat: less churn). Header:

```
Subject: [PATCH] ui: route toolbar swipes to BoneGestureHandler

Why this change exists, what to do if it conflicts.

License: GPL-2.0-or-later
Patch-Name: ui/toolbar-swipe-hook.patch
```

`License:` per patch is Cromite's convention (163 GPL-3.0-only, 128 GPL-2.0-or-later); it makes licence audits
grep-able. `Patch-Name:` is the export key (Cromite's `FILE:` trailer idea, kept instead of stripped).

## Scripts (spec)

All run against `chromium/src` only; `sync.sh` already resets it, so apply must always follow sync.

`apply.sh` (idempotent; stamp = hash of versions + patch files + rewrites):
1. `git -C src am --abort` if mid-am; `checkout -B bone <tag>`; `reset --hard`; `clean -fd` (no `-x`); reset each
   patched sub-repo to its DEPS revision. Set local `user.name/email` (shallow `--no-history` checkout has none).
2. If stacking: shallow-fetch Vanadium tag into `.tmp/vanadium`, `git am --whitespace=nowarn --keep-non-patch`
   every patch not matched by `vanadium.exclude`; run its `apply_subprojects_patches.py`; run its
   `filter_list_download.py` hooks from Vanadium's `.gclient`. Tag `bone-base`.
3. Ensure overlay symlink. `git am -3` each `patches/series` entry; on failure stop and print the patch name,
   `git am --show-current-patch=diff`, and the conflicting files.
4. Subproject series per repo. 5. Rewrites with match-count asserts, committed as `:NOEXPORT: generated rebrand`.

`export.sh`: `format-patch` over `bone-base..bone` minus `:NOEXPORT:` commits; write each to its `Patch-Name`
(new commits without one get a slug from the subject and are flagged); rewrite `series` in commit order; delete
orphans. Round-trip check: re-apply exported series onto `bone-base` in a temp branch, `git diff --quiet` vs
`bone`. Catches lost hunks, which Cromite checks with `lsdiff` comparisons in `apply-single-patch.sh`.

`bump.sh NEW`:
1. Check Android stable via `https://chromiumdash.appspot.com/fetch_releases?channel=Stable&platform=Android&num=1`
   (works, returned 159.0.8154.58 today) and, if stacking, that Vanadium tag `NEW.0` exists.
2. In src: fetch OLD and NEW tags `--depth 1`; build `bone` on OLD by `apply.sh` (clean by definition, no deps
   sync needed); build `bone-base-new` = NEW + Vanadium(NEW).
3. `git rebase --onto bone-base-new bone-base bone` with `rerere.enabled=true`. Each conflict is an ordinary 3-way
   merge with the patch intent in the commit message: the step agents handle. Prefer this to `git am -3` because
   it works without index blobs and gives `git range-diff` for review (inferred to be smoother than Cromite's
   `git apply --reject` + `wiggle`).
4. Write NEW to `CHROMIUM_VERSION`, `sync.sh`, `apply.sh`, build `dev`, smoke test, `export.sh`.
5. Commit in the Brave/Vanadium idiom: `chore(engine): update to NEW`, then `fix(patches): port patches to NEW`
   with `git range-diff` summary in the body.

`check.sh` (CI, no gclient sync): fetch src tag `--depth 1` (~1.5 GB `.git` locally), apply src series, fail on
error. Mirrors Cromite `check-git-apply.yaml`, which also auto-exports and opens a "[AUTO] Patches auto-rebase" PR.
ungoogled's `validate_patches.py` goes further and fetches only touched files from gitiles, DEPS-aware.

Automation worth copying:
- Titanium: cron (`0 0 */16 * *`) bumps the Vanadium submodule to its latest tag, builds on a self-hosted
  runner, signs, releases to GitHub with `actions/attest-build-provenance`.
- Cromite: bot PR with mechanically re-exported patches; history shows "Patches for v153 (mechanical)" followed by
  "Patches for v153 (ai-rebased)", so AI conflict resolution is already used there.
- Brave: `tools/cr/brockit.py` drives bumps and commits "Upgrade / Conflict-resolved patches / Update patches /
  Updated strings".
- Vanadium: bot account `vanadium-staging` commits "Update/port patches for X", lag after Chromium tag was 1-2
  days for patch releases and 4-6 days for milestones (157.0.8103.50 -> 158.0.8127.107 -> 159.0.8154.58, tag
  dates from gitiles vs Vanadium tag commits).

## Rebranding mechanics

- Package: GN arg `chrome_public_manifest_package` (all three; default `org.chromium.chrome` in
  `chrome/android/chrome_public_apk_tmpl.gni:27`, `android_channel` would append a suffix only to the default).
- App name: `values/channel_constants.xml` in a `res_<brand>_base` dir; Vanadium 0004 adds `res_vanadium_base/` and
  swaps the 18-entry lists in `chrome/android/BUILD.gn` (two places). Cromite overwrites `res_chromium_base` PNGs
  in place (binary diffs). Titanium recolours Vanadium's icons with ImageMagick at build time.
- Strings: Vanadium sed over grd/xtb (above). Cromite edits a handful of grd lines by hand in
  `Cromite-Branding.patch`. For us: a counted rewrite, not a 500k-line patch.
- Version code: Chromium derives it from BUILD/PATCH, so a second release on the same Chromium needs an increment.
  Vanadium 0016 adds `ext_version_enabled`/`ext_version_increment`. Needed for Play re-uploads.
- Vanadium 0125 `original-package org.chromium.chrome` is only for its own install migration: exclude.

Vanadium `args.gn` (verbatim, tag 159.0.8154.58.0):

```gn
target_os = "android"
# change to x64 for x86_64 targets
target_cpu = "arm64"
enable_android_secondary_abi = false
android_channel = "stable"
ext_version_enabled = true
ext_version_increment = "0"
is_component_build = false
is_debug = false
is_official_build = true
symbol_level = 1
disable_fieldtrial_testing_config = true
dfmify_dev_ui = false
use_login_database_as_backend = true
ffmpeg_branding = "Chrome"
proprietary_codecs = true
is_cfi = true
use_cfi_cast = true
enable_vr = false
enable_arcore = false
enable_openxr = false
enable_cardboard = false
enable_remoting = false
enable_reporting = false
chrome_public_manifest_package = "app.vanadium.browser"
system_webview_package_name = "app.vanadium.webview"
config_apk_package = "app.vanadium.config"
config_apk_certdigest = "c6adb8b83c6d4c17d292afde56fd488a51d316ff8f2c11c5410223bff8a7dbb3"
config_apk_version_name = "229"
config_apk_version_code = "229"
config_apk_is_debug = false
android_static_analysis = "off"
use_siso = true
v8_enable_drumbrake = true
v8_drumbrake_bounds_checks = true
```
(comment lines between settings trimmed)

Cromite `build/cromite.gn_args`, Android-relevant lines (verbatim; file is a GN fragment passed via `gn gen --args`
with `target_os`/`target_cpu` prepended by CI):

```gn
android_channel="stable"
blink_symbol_level=1
build_contextual_search=false
dcheck_always_on=false
disable_fieldtrial_testing_config=true
enable_hangout_services_extension=false
enable_mdns=false
enable_remoting=false
enable_reporting=false
enable_vr=false
exclude_unwind_tables=false
icu_use_data_file=true
is_component_build=false
is_debug=false
is_official_build=true
rtc_build_examples=false
symbol_level=1
treat_warnings_as_errors=true
use_official_google_api_keys=false
use_rtti=false
enable_arcore=false
enable_openxr=false
enable_cardboard=false
is_high_end_android=true
proprietary_codecs=true
ffmpeg_branding="Chrome"
enable_av1_decoder=true
enable_dav1d_decoder=true
media_use_openh264 = false
enable_platform_aac_audio = true
enable_platform_h264_video = true
enable_platform_hevc = true
enable_platform_dolby_vision = false
enable_platform_encrypted_dolby_vision = false
enable_platform_dts_audio = false
use_v8_context_snapshot = false
enable_bound_session_credentials = false
safe_browsing_use_unrar = false
enable_request_header_integrity = false
enable_precompiled_headers = false
build_tflite_with_xnnpack = false
build_litert_with_xnnpack = false
# inside if (target_os == "android") { ... }
  use_debug_fission=true
  chrome_public_manifest_package = "org.cromite.cromite"
  system_webview_package_name="org.cromite.webview"
  chrome_pgo_phase = 2
  use_errorprone_java_compiler = false
  dfmify_dev_ui = false
  android_keystore_path = "/home/lg/working_dir/cromite.keystore"   # when USE_KEYSTORE set
  android_keystore_name = "cromite"
  android_keystore_password = getenv("KEYSTORE_PASSWORD")
  disable_android_lint = true
  include_both_v8_snapshots = false
  include_both_v8_snapshots_android_secondary_abi = false
  generate_linker_map = true
```

Titanium `args.gn` adds the one that matters for extensions: `is_desktop_android = true` (upstream arg in
`build/config/chrome_build.gni:37`; sets `enable_desktop_android_extensions` in
`extensions/buildflags/buildflags.gni`). It also enables the whole desktop-Android feature block, which
`patch.sh` trims with `#if 0`.

Proposed `build/args/release.gn` for us: Vanadium's set minus `config_apk_*`/`system_webview_*`, plus our package,
`enable_android_secondary_abi = false` explicitly (upstream default is `is_official_build`, `build/config/android/
abi.gni:33`, which would build a 32-bit ABI too; **superseded**: that breaks `gn gen` for plain `chrome_public_*` at
this pin, see `release-secondary-abi.md`), `chrome_pgo_phase` left at default (2 for official arm64,
`build/config/compiler/pgo/pgo.gni:26-32`; `.gclient` already sets `checkout_pgo_profiles`). `is_cfi` is not default
on Android (`build/config/sanitizers/sanitizers.gni:58`); keep Vanadium's `true` if stacking.

Targets and signing:
- `chrome_public_bundle` -> `apks/ChromePublic.aab` for Play; `chrome_public_apk` for GitHub/F-Droid. minSdk 29
  (`docs/android_build_instructions.md`). Vanadium builds its own `vanadium_browser_apk` (min_sdk 34, patch 0025);
  Titanium and Brave use the `chrome_public_*` targets. Brave converts the AAB to a universal APK
  (`build/android/BUILD.gn` `sign_app_convert_aab_to_apk`).
- Signing: Vanadium `apksigner` from `third_party/android_sdk` with a pkcs12 keystore (`generate-release`);
  Titanium `apksigner` (APK) and `jarsigner` (AAB) from CI secrets, with the bundled JDK on PATH; Cromite GN
  `android_keystore_*` args. Titanium says GitHub and Play builds update into each other, so it uploads its own
  key to Play App Signing (inferred).
- WebView, Monochrome, Trichrome: irrelevant for a standalone Play browser. Trichrome shares native code with a
  WebView via a static shared library; Monochrome is a browser + system WebView provider. Both only pay off when
  you also ship the system WebView (GrapheneOS). Vanadium dropped its trichrome browser args in Nov 2026
  ("Remove obsolete trichrome build args").

## Licence

Facts read: Vanadium `LICENSE` = GPL-2.0-only plus notes allowing Apache-2.0 and FTL combination but explicitly
not GPLv3 code. Titanium `LICENSE` = bare GPLv2 text, no "or later" notice (treat as GPL-2.0-only, inferred).
Cromite patches carry `License:` lines: 163 GPL-3.0-only, 128 GPL-2.0-or-later, 36 none. ungoogled BSD-3-Clause
(Cromite relabels its ungoogled-derived patches GPL-3.0-only; take them from ungoogled instead). brave-core MPL-2.0;
MPL-2.0 permits combination with GPL-2.0-or-later as a secondary licence unless a file opts out (inferred from the
MPL text, not checked per file).

Recommendation: our own code and patches GPL-2.0-or-later, with the same Apache-2.0/FTL combination exceptions
Vanadium grants (Chromium links Apache-2.0 code, and plain GPLv2 is not Apache-compatible). The shipped app is then
GPL-2.0-only as a whole. That pool holds Vanadium, Titanium, Cromite's GPL-2.0-or-later half, ungoogled, Brave and
adblock-rust. Cost: Cromite's GPL-3.0-only patches and GPL-3 code (eyeo, uAssets code) are off limits. Lists such as
uAssets are data fetched at runtime, not shipped (needs legal check). "or later" keeps a GPL-3 switch open if
Vanadium is ever dropped.

Worth borrowing:
- Vanadium (free when stacking): hardening flags 0009-0015; versionCode increment 0016; field trials and
  variations off 0071-0074; metrics, sign-in, autofill server, Omaha, privacy sandbox, optimization guides off;
  HTTPS-only 0126; partitioning 0130-0131; WebRTC IP policy 0109; local password manager restore 0264-0276 (no GMS
  backend in public builds); bookmarks import/export 0277; close tabs on exit 0161; external links in incognito
  0162-0167; predictive back off 0282 (relevant to gestures); subresource filter on all sites 0205.
- Titanium (GPL-2.0): extensions on phones = `is_desktop_android = true` + `patch.sh` "ext:" blocks (toolbar
  container on phone layout, popup anchoring and full-screen popups, MV2 re-enable, Opera/Edge store installs,
  incognito extensions, extension process priority); DevTools and task manager on phones; flag unexpiry; five
  crbug workarounds (two incognito use-after-free).
- Cromite GPL-2.0-or-later: `Experimental-support-for-extensions-on-Android`, `Add-setting-to-clear-data-on-exit`,
  `Enable-Global-Privacy-Control`, fonts/media/input fingerprinting mitigations, `Use-list-mode-for-tab-switcher`,
  `Enable-snackbar-swipe`, `Android-Toolbar-Scroll-Ablation-setting`, `Temp-disable-predictive-back-gesture`.
- Not borrowable under this pool: Cromite `Move-navigation-bar-to-bottom` (GPL-3.0-only),
  `Bromite-subresource-adblocker`, `Disable-fetching-of-all-field-trials`. Bottom bar alternative: upstream has
  `chrome::android::kAndroidBottomBar` (flag `android-bottom-bar`, disabled, `chrome_feature_list.cc:727`).
- Brave: techniques (plaster counts, patch rules) and adblock-rust, not code wholesale.

## Stack on Vanadium? Verdict: yes, as a pinned input with an exclude list

For: Vanadium ports ~313 patches within 1-6 days of each Chromium tag by a funded team; hardening and privacy
defaults come free; its extension points (`*_ext_*.gni` with padding, `*Hooks` classes, `ChromeExtFeatureList`)
are exactly the hook infrastructure we would build; Titanium proves a solo maintainer can ship on Play this way
(CI-driven bumps, ~200 lines of local changes). Our own rebase load is then only our patches.

Against: our release waits for Vanadium's port (days, fine for a 2-week cadence, worse for emergency security
releases: then ship upstream tag + our series without Vanadium, inferred feasible only if our patches don't depend
on Vanadium hooks); licence locked to GPL-2.0-only; we inherit choices (DuckDuckGo default search 0124, strict
site isolation memory cost, Chrome client-hint branding 0136).

GrapheneOS assumptions to exclude or neutralise (start from Titanium `build.sh` rm globs):
- Config APK and its signature check (0176-0209, 0293-0296): Titanium drops the init patches
  (`*configs-from-config-app*`, `*config-app-parsing*`) and forces the parser's `verifyPackage` to false.
- OS-specific APIs: 0180-0181 custom OS APIs/permissions, 0213-0217 OS connectivity-check setting, 0233-0234
  dynamic-code restriction via seccomp, 0279 JITless per OS config, 0295 hardened_malloc madvise, 0304 GrapheneOS
  coarse location (Titanium guards with SDK >= 31), 0306 LNA prompts (Titanium: SDK >= 37), 0129 MTE.
- Distribution-specific: 0127-0128 component updates via vanadium.app, 0125 original-package, 0001-0005 branding.
- Titanium also drops PDF, language-list, JS-optimizer, toolbar-button, new-tab-card, predictive-back and
  `for-content-public` patches (`helium/build.sh` rm globs).
- WebView-only patches (~21) can stay: never built.

Keep Vanadium's internal names (`//vanadium/...`) instead of Titanium's global `sed vanadium->titanium` over
patch text; only user-visible strings need our name.

## Owner decisions needed

1. Stack on Vanadium (recommended) or own series cherry-picking from it.
2. Licence: GPL-2.0-or-later + Apache/FTL exceptions for our code; app GPL-2.0-only. Legal check advised.
3. Package name, app name, icon; Play App Signing key custody.
4. Extensions on phones in v1 (`is_desktop_android` pulls desktop-Android defaults and Titanium-sized fixes).
5. Default search engine (Vanadium: DuckDuckGo) and EEA choice-screen rules.
6. `proprietary_codecs`/`ffmpeg_branding="Chrome"` (all three ship it; H.264/AAC patent exposure).
7. minSdk 29 (`chrome_public_*`) vs 34 (Vanadium target); ABIs arm64 only or + armv7 (Titanium ships both).
8. CFI on (Vanadium) vs off (size, build time).
