# Android ARM64 CI on Free GitHub Actions Runners (2026-12-11)

Modeled after Koan's `$0/month` chained-slice Linux CI (`koan-browser/koan`), adapted for Bone's Android 15+ ARM64 target and SHA-256 Git repository (`tnfssc/bone`).

## Architecture

```
fetch (ubuntu-24.04) ──► build-01 ──► … ──► build-08 ──► check ──► cleanup
  (small Android sync,     (~5 h slice,                   (verify   (prune bases
   prune, patches,          zstd out/                      APK)      after 12 h
   branding, gn gen)        handoff)                                 grace)
                                                                       │
                                              release.yml ◄────────────┴──► android-nightly.yml
                                      (vX.Y.Z Obtainium release)             (rolling nightly)
```

- **Profile:** [config/args/ci-arm64.gn](../../../config/args/ci-arm64.gn) — matches `rel-arm64.gn` (`is_debug=false`, `dcheck_always_on=false`, `is_java_debug=false`, R8 shrinking, `android_channel="stable"`, `org.bone.browser`, `default_min_sdk_version=35`) except `is_official_build=false` (no ThinLTO/PGO so linking fits comfortably inside 16 GB RAM + 4 GB swap on free 4-core `ubuntu-24.04` runners). Explicitly sets `enable_android_secondary_abi=true` because `android_channel="stable"` + `is_java_debug=false` defines `//chrome/android:validate_expectations` during `gn gen` (verified locally: `gn gen` passes in 5 s, and `chrome_public_apk` still packages arm64 only).
- **SHA-256 Git checkout:** `tnfssc/bone` uses SHA-256 git object format, which breaks `actions/checkout`. Every job uses inline `git init --object-format=sha256` + `git fetch --depth=1 origin "$REF"` + `git checkout --force FETCH_HEAD` (verified against branch `main`, tag `v0.1.4`, and raw 64-char SHA-256 commits), and `trusted_base.sh` accepts 40-to-64 hex commit SHAs (`^[0-9a-f]{40,64}$`).
- **Android-safe pruning:** `scripts/ci/prune_chromium_source.py` strips test data, web tests, benchmarks, fuzzers, `rust-src`, `ios`, and `chromecast`, while explicitly keeping `third_party/jdk`, `third_party/android_*`, `chrome/android`, and `android_webview`.
- **Incremental base reuse & keepalive:** Trusted `main` (`android-nightly.yml`) and `vX.Y.Z` (`release.yml`) runs keep `bone-android-source.tar.zst` and `bone-android-out-final.tar.zst` for 14 days. Subsequent builds run `scripts/ci/incremental.sh`, preserving base mtimes and rebuilding only changed files (~25–45 min end-to-end instead of ~8–10 h cold). `android-nightly.yml` skips when nothing changed AND the warm base is under 10 days old, automatically refreshing before the 14-day artifact expiry so release tags stay fast.
- **Release publishing (`release.yml`):** Triggers on `push: tags: ['v[0-9]+.[0-9]+.[0-9]+']` and `workflow_dispatch`. If the user already created the release in GitHub's UI, uploads `bone-arm64-v8a.apk` and `SHA256SUMS.txt` with `--clobber`; if the tag was pushed via git, creates the non-prerelease Obtainium-compatible GitHub Release automatically.
- **APK signing:** Defaults to Chromium's deterministic debug keystore (matching `v0.1.x` for seamless Obtainium updates). If `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_NAME`, and `ANDROID_KEYSTORE_PASSWORD` secrets are configured in GitHub Settings, `scripts/ci/package_apk.sh` re-signs the APK at package time using Chromium's bundled `apksigner` without ever putting secrets into cached build artifacts.
