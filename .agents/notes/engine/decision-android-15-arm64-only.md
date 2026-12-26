---
name: Android 15+ and ARM64 only
description: Owner decision (2026-12-10) to target only Android 15+ (API 35+) and ARM64, dropping older Android compat and non-ARM64 release builds
---

## Decision

1. **Minimum Android version: Android 15 (API 35).** Bone does not support or maintain compatibility for Android versions below 15.
2. **Target architecture: ARM64 only.** Bone does not build or ship non-ARM64 builds (no 32-bit arm, no x86/x86_64 release builds).

## How it is configured [read in Chromium 159 source and verified with `gn gen`]

- `config/args/dev-arm64.gn` and `config/args/rel-arm64.gn` set:
  ```gn
  default_min_sdk_version = 35
  android_ndk_api_level = 29
  ```
- Read in `chromium/src/build/config/android/config.gni`:
  - `default_min_sdk_version` drives `android:minSdkVersion` in `AndroidManifest.xml`, D8/R8 `--min-api`, Java desugaring, and lint (`config.gni:63`, `internal_rules.gni:1756, 2009`). Setting it to `35` drops pre-API-35 Java compat/desugaring and lets R8 constant-fold `Build.VERSION.SDK_INT` checks for API <= 35.
  - By default `android_ndk_api_level = default_min_sdk_version` (`config.gni:241`), which passes `--target=aarch64-linux-android35` to every C++ translation unit. Pinning `android_ndk_api_level = 29` keeps C++ on upstream Chromium's CI-tested NDK ABI (Chromium already resolves API 30–35 native APIs dynamically at runtime) and avoids an unnecessary full C++ recompile or untested NDK-35 C++ build breaks. Revisit only if Bone's own C++ needs a direct API 35 NDK symbol.
- `gn gen` verified passing for both `dev-arm64` and `rel-arm64` with `default_min_sdk_version = 35` and `android_ndk_api_level = 29` (2026-12-10).
- `config/args/rel-x64.gn` and `out/bone-rel-x64.*` removed. `config/args/dev-x64.gn` kept only as an internal host-only KVM emulator test profile (also set to `default_min_sdk_version = 35`, `android_ndk_api_level = 29`) pending owner confirmation if even local x86_64 emulator runs should be dropped.
- `enable_android_secondary_abi` stays at its official default in `rel-arm64.gn` purely to avoid breaking upstream's `//chrome/android:validate_expectations` during `gn gen`; `chrome_public_apk` still builds and packages zero 32-bit code (see `release-secondary-abi.md`).

## Update (2026-12-26): Lowered minimum SDK to Android 12 (API 31)

Owner requested supporting Android 12+ (API 31+) — including HarmonyOS 4.x tablets such as the Huawei MatePad 11.5 S (2026), whose AOSP layer maps to Android 12 (API 31). ARM64-only release builds remain unchanged.

- Updated `default_min_sdk_version = 31` across `config/args/{ci-arm64,rel-arm64,dev-arm64,dev-x64}.gn` while keeping `android_ndk_api_level = 29`.
- Guarded Bone's API 33–34 Java calls for API 31–32 compatibility:
  - `BoneUiKit.java`: guarded `HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE`/`DEACTIVATE` (API 34 -> `CLOCK_TICK`), moved `OnBackInvokedDispatcher` (API 33) behind `@RequiresApi(33)` `Api33Back` with `Dialog.setOnKeyListener(KEYCODE_BACK)` fallback for dialogs and `ComponentActivity.getOnBackPressedDispatcher()` fallback via shared `BoneUiKit.registerOverlayBack(...)` for `BoneSheetHost`, `BoneFindBar`, and `BoneSearchController`.
  - `BoneUpdater.java`: guarded `Intent.getParcelableExtra(String, Class)` and `Context.registerReceiver(..., RECEIVER_NOT_EXPORTED)` (API 33), and replaced `ByteArrayOutputStream.toString(Charset)` (API 33) with `new String(out.toByteArray(), StandardCharsets.UTF_8)`.
- `scripts/ci/package_apk.sh` now asserts `minSdkVersion:'31'` (or `sdkVersion:'31'`) via `aapt2 dump badging` on every CI/nightly/release APK.

## Code simplified for Android 15+ (original 2026-12-10 notes)

- `src/android/java/src/org/chromium/bone/BoneHaptics.java`: removed `Build.VERSION.SDK_INT >= UPSIDE_DOWN_CAKE` branches; uses `GESTURE_THRESHOLD_ACTIVATE` / `GESTURE_THRESHOLD_DEACTIVATE` directly.
- `src/android/java/src/org/chromium/bone/BoneBar.java`: removed `Build.VERSION.SDK_INT >= R` branches and deprecated `getMandatorySystemGestureInsets()` / `getSystemWindowInsetBottom()` / `getStableInsetBottom()` fallbacks; uses `WindowInsets.Type.mandatorySystemGestures()`, `WindowInsets.Type.ime()`, and `WindowInsets.Type.navigationBars()` directly.
