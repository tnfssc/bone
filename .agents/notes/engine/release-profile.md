---
name: Release build profile (rel-arm64)
description: What config/args/rel-arm64.gn turns on and off and why, which optimizations a public (non-internal) official Android 15+ ARM64 build gets at 159.0.8154.58, and what the first release builds cost on this machine (2026-12-10)
---

Profile: `config/args/rel-arm64.gn` (ARM64 phones, Android 15+ / `default_min_sdk_version = 35`; `rel-x64.gn` was removed on 2026-12-10 when the owner narrowed Bone to ARM64 only — see `decision-android-15-arm64-only.md`). Each arg carries its reason
in a comment. Built by hand in a copy of the tree (`chromium-rel/`), with `gn gen` + `autoninja` and depot_tools on
PATH, same as `scripts/build.sh` does; `scripts/build.sh rel-arm64` works on the main tree too.

## Optimizations, on or off [read in source unless marked]

| | x64 | arm64 | Why |
|---|---|---|---|
| ThinLTO | on | on | `use_thin_lto` default for official Android (`build/config/compiler/compiler.gni`). |
| PGO (`chrome_pgo_phase = 2`) | on, android-arm32 profile | on, `chrome/android/orderfiles/arm64/pgo_profile.arm64.profdata` | Official + high-end Android default (`build/config/compiler/pgo/pgo.gni`); profiles come with `checkout_pgo_profiles` in `.gclient`. Upstream picks the arm32 profile for non-desktop x64 (`pgo/BUILD.gn`). |
| AFDO | off | off | Only defaults on when PGO is off and not high-end; the two are exclusive (assert in `compiler/BUILD.gn`). |
| Orderfile | on (arm64 file) | on | Upstream sets `chrome_orderfile_path` only with `enable_chrome_android_internal`; the profiles point at `orderfiles/arm64/orderfile.arm64.out` (same CIPD package as the PGO profile). x64 uses it as upstream's internal emulator builds do. |
| CFI | off | off | Android default (`sanitizers.gni`); more link time and RAM. Vanadium turns it on. |
| R8 (Java optimize + obfuscate) | on | on | `is_java_debug = false`; mapping file next to the APK (`apks/ChromePublic.apk.mapping`), needed to read Java stack traces. |
| Resource optimization, PNG→WebP | on | on | Follow `!is_java_debug` (`build/config/android/config.gni`). |
| V8 context snapshot | off (default) | off (turned off) | See `release-v8-context-snapshot.md`. |
| 32-bit secondary ABI | not packaged | not packaged | Arg left on; see `release-secondary-abi.md`. |
| Symbols | 0 | 0 | Smaller link; native crash stacks need a rebuild with `symbol_level = 1` to symbolize. |

Official also means: not debuggable (`debuggable_apks = enable_wrap_sh && !is_official_build`), Java asserts off,
static analysis off. Stable channel: Developer options row hidden (`DeveloperSettings.shouldShowDeveloperSettings`,
`CHANNEL <= DEV`), no strict-mode checks, no trace-event bytecode rewriting or Java location rewriting.

Seen on the release x64 emulator build: `chrome_devtools_remote` is still open (CDP over `adb forward` works,
`/json/version` reports `Android-Package: org.bone.browser`), so the ad-block CDP checks work on release builds.

## Cost on this machine [seen]

- rel-x64 from scratch: 04:18 → 09:34 (5 h 16 min), sharing the machine with another agent's builds and emulator,
  with ananicy-cpp renicing clang to -4 (so `nice -n 19` did nothing) and 10–20 GB in zram swap. 61–76k steps.
  The libchrome ThinLTO link took 18.8 min at 6 GB RSS (`siso_metrics.json`).
- rel-x64 incremental after Bone Java/C++ and 7 upstream files changed: 14 min (09:47-10:02).
- rel-arm64 incremental after review-2 C++/Java fixes + `default_min_sdk_version = 35` (`android_ndk_api_level = 29`): 4 min 40 s (1,228 steps, ThinLTO cache warm).
- APK: rel-arm64 298 MB (`libchrome.so` 210 MB stored uncompressed, `arm64-v8a` only, `minSdkVersion = 35`); rel-x64 was 351 MB against 613 MB for dev-x64.
- Running two release builds at once on this 30 GB machine, plus other agents' emulators, ended in the OOM killer
  (swap here is zram, so it is RAM too). Agents run in systemd scopes with `OOMPolicy=stop`: one killed process
  stops the whole scope, builds included. Long builds and emulators that must survive go in their own unit:
  `systemd-run --user --unit=<name> --collect -p OOMPolicy=continue -p Nice=19 ...`. Emulators: `-memory 2048`.

## Release-only behaviour [seen, x64 emulator, 2026-12-10]

None found. The full walk-through (first start, bar, bubble with http warning, search, bar swipe, switcher dark
with status bar, card close with undo, short menu, pruned Settings and Settings search, incognito, ad blocking via
CDP, H.264 and YouTube video with scriptlets, link from another app as default browser, QR scanner, launcher
shortcut, dark-mode switch) behaved as on dev, with no ClassNotFound/NoSuchMethod/UnsatisfiedLink or missing
resources: R8 keeps the ServiceLoader hook (`BoneInitHook`), the switcher's JNI scene layer, inflated views and the
id/key-based filters. Evidence: `.tmp/rel-build/findings.md`, `shots/` (scratch).

Rough emulator numbers (swiftshader, 4 pinned threads, loaded host): cold start median 2.6 s release vs 2.8 s dev;
browser PSS with one tab 130 MB vs 216 MB; a DOM/layout/JS workload over CDP about 4.5x faster (median ~160 ms vs
~770 ms; dev has DCHECKs on).

Testing gotchas on a starved emulator: `input swipe` can fail to trigger flick gestures (use stepped
`input motionevent DOWN/MOVE/UP`); "isn't responding" dialogs (System UI, launcher, and FocusEvent ANRs for both dev
and release Bone) come from host load, not the app; incognito screenshots are black (FLAG_SECURE); the release
build still opens `chrome_devtools_remote`, but only some seconds after start. `adb forward` ports are host-global
(last forward wins): with several agents' emulators up, use a port nobody else picks (console port + 10000) and
check the CDP target is yours (load a URL with a token via `adb -s ... am start`, then find it in `/json/list`).
