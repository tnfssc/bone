---
name: Chromium Android build host on CachyOS
description: Which host packages an Android-only Chromium build really needs on Arch/CachyOS, pitfalls, container option, build times and fast dev GN args (2026-12-09)
---

`(inferred)` marks things not read in source or measured here.

Host as found: CachyOS, kernel 7.0.3, AMD Ryzen 9 7940HS = 8 cores / 16 threads (laptop part, not 16 cores),
30 GB RAM + 30.6 GB zram swap, `/home` btrfs `compress=zstd:3`, 345 GB free. Python 3.14.4 is a mise shim at
`~/.local/share/mise/shims/python3`; JDK 26 at `/usr/bin/java`; Docker is rootless 29.6.2 (overlayfs) via mise shim.

## What the tree brings itself (read in `chromium/src` at 159.0.8154.58)

- GN actions run `//third_party/cpython3/host/bin/python3` (`.gn:15`), CPython 3.11.9 (`DEPS` `cpython3_version`).
  System Python only runs gclient hooks whose action starts with `python3`.
- Java: `build/android/gyp/util/build_utils.py` uses `third_party/jdk` (bundled), not the system JDK.
- gperf: CIPD package for `host_os == "linux"` (`DEPS` `src/third_party/gperf/cipd`), used by
  `third_party/blink/renderer/build/scripts/scripts.gni`. GrapheneOS still lists host gperf; no longer needed.
- Clang, Rust, Android SDK/NDK, siso/ninja, node: hooks/CIPD.
- Host tools link against `build/linux/debian_bullseye_amd64-sysroot` (`DEPS`, condition `checkout_linux`; gclient
  sets that from the host OS even with `target_os = ["android"]`, inferred from gclient semantics).

So `install-build-deps.sh` mostly installs desktop `-dev` libraries an Android build never links. It is apt-only;
do not run it. Upstream's Arch line (`docs/linux/build_instructions.md:641`) is for desktop Linux builds.

## Host packages actually needed

Already installed: `base-devel git git-lfs python perl curl unzip file rsync lsb-release xz zstd lib32-glibc
lib32-gcc-libs` (multilib enabled in `/etc/pacman.conf`). That matches GrapheneOS's Vanadium list (git-lfs, gperf,
32-bit glibc, 32-bit gcc runtime; https://grapheneos.org/build). lib32 is used by 32-bit host tools (v8 snapshot
for arm32 or a secondary ABI); an arm64-only build with `enable_android_secondary_abi = false` should not need it
(inferred), but it is there anyway.

Missing and worth adding: `zip` (GrapheneOS lists it for AOSP; Chromium's Android steps use Python `zipfile`, so
optional, inferred). Install needs sudo: `sudo pacman -S --needed zip`. Nothing else is required.

## Arch/CachyOS pitfalls

- Hooks run under mise Python 3.14. Chromium infra is itself migrating to 3.14 (issue 586521681 mentions V8 CI
  breakage from it), so risk is low. If a hook fails, put `chromium/src/third_party/cpython3/host/bin` first on
  `PATH` in `scripts/env.sh` after the first sync (inferred fix).
- System JDK 26: harmless for the build. Run `apksigner`/`keytool` with `third_party/jdk/current/bin` on `PATH`,
  as Titanium's `build.sh` does, and do not export `JAVA_HOME` to JDK 26 in build shells (inferred precaution).
- Memory: official builds use ThinLTO; `build/toolchain/concurrent_links.gni` auto-limits links with
  `--reserve_mem_gb=10` per link, so 1-2 concurrent links here. Expect zram use during links; don't run other big
  jobs. Run builds as `chrt -b 0 autoninja ...` (GrapheneOS docs) to keep the desktop usable.
- btrfs: `chattr +C chromium/src/out` before the first build avoids CoW fragmentation on large link outputs (and
  disables compression for them). If snapper/timeshift snapshot `/home`, make `chromium/` its own subvolume next
  time it is recreated so 100+ GB is not snapshotted (both inferred).
- Laptop thermals: 7940HS drops clocks under sustained all-core load; plug in, performance profile.
- `install-build-deps.sh --unsupported` still calls apt; no point trying.

## Container: optional, not first choice

Titanium (`build.sh`) and Cromite (`tools/images/build-deps/Dockerfile`) build on Ubuntu with
`install-build-deps.sh --android --no-prompt`. Equivalent here: Ubuntu 24.04 image, same command, bind-mount
`/home/tnfssc/Code/bone` at the same path, `--cpus 16`. Rootless Docker maps container root to the host user, so
files stay owned by the user (inferred from rootless mode). Use it for CI reproducibility or if a hook breaks on
Arch. Natively the host already has everything, and the container adds overlay/namespace overhead and a second
place to keep caches.

## Build times (estimates, not measured)

- Data points: chromium-dev 2023, official arm64 `chrome_public_apk`, 12-core i9, 128 GB: ~90 min
  (https://groups.google.com/a/chromium.org/g/chromium-dev/c/B2Ksygz_ZYk). Full arm32 build on 8C/16T Xeon
  E5-2660: ~6.5 h (https://lobste.rs/s/iri1te/chromium_has_compilation_time_problem).
- This laptop (inferred): first dev build 2-4 h; first official (ThinLTO + PGO + CFI, `symbol_level = 1`) 4-8 h;
  official relink after a small change 20-60 min. Dev incremental: Java-only change a few minutes with
  `is_java_debug`; one C++ file in `chrome/browser` with component build ~2-10 min.
- Remote execution (`use_remoteexec`) needs an REAPI backend; Cromite self-hosts BuildGrid/goma
  (`tools/images/terraform-buildgrid`). Not worth it for now. Incremental APK install appears gone
  (no `build/android/incremental_install` in this tree).

## Fast dev args (`out/Dev/args.gn`)

From `docs/android_build_instructions.md` "Faster Builds" and `build/config/android/config.gni`:

```gn
target_os = "android"
target_cpu = "arm64"            # "x64" for the emulator
is_debug = false
# is_component_build is rejected on Android at this pin (BUILDCONFIG.gn:180 assert); leave it unset
dcheck_always_on = true
symbol_level = 0
blink_symbol_level = 0
v8_symbol_level = 0
is_java_debug = true            # skips R8; incompatible with is_official_build
android_static_analysis = "off" # default for non-official is "build_server" (lint/errorprone in background)
treat_warnings_as_errors = false
use_siso = true                 # default already
# same package/codec/feature args as release, with a ".dev" package suffix so both install side by side
```

Release args: `config/args/rel-*.gn`, reasons in `release-profile.md`. `enable_android_secondary_abi = false` breaks
`gn gen` with official + stable + 64-bit (see `release-secondary-abi.md`); leave it at its default.
