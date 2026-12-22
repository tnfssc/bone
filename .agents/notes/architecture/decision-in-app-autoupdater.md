# Decision: In-App Auto-Updater (`org.chromium.bone.update`)

## Context

Bone distributes signed ARM64 APKs via GitHub Releases (`tnfssc/bone`) with Obtainium-native
SemVer tags (`vX.Y.Z` for stable, `vX.Y.Z-nightlyN` for daily prereleases) and `SHA256SUMS.txt`.
Users who install Bone directly (without Obtainium) need a native, zero-clutter in-app
auto-updater with channel switching and cryptographic verification.

## Decision

Implement the updater 100% inside `//bone` (`src/android/java/src/org/chromium/bone/update/`)
with **zero upstream Chromium patches**:

1. **Zero manifest patches**: Upstream `chrome/android/java/AndroidManifest.xml` already declares
   `android.permission.REQUEST_INSTALL_PACKAGES`. `PackageInstaller` status callbacks use a
   process-local dynamic `BroadcastReceiver` registered with `Context.RECEIVER_NOT_EXPORTED`
   and an explicit-package `PendingIntent.FLAG_MUTABLE`.
2. **Pure-Java core (`BoneUpdateLogic`)**:
   - SemVer + nightly ordering matching `scripts/version.py`:
     `X.Y.Z-dev < X.Y.Z-nightly1 < X.Y.Z-nightly2 < ... < X.Y.Z < X.Y.(Z+1)-nightly1`, plus
     legacy 4-part Chromium version upgrade support (`v0.3.1` and earlier).
   - Minimal RFC 8259 JSON parser for GitHub Releases API responses so real release JSON parsing,
     channel filtering, `SHA256SUMS.txt` parsing, and HTTPS allowlist checks are all verified in
     <50ms by `scripts/test_core.sh` (`BoneUpdateLogicTest`).
   - Strict HTTPS allowlist (`api.github.com`, `github.com`, `objects.githubusercontent.com`,
     `release-assets.githubusercontent.com`, `github-releases.githubusercontent.com`,
     `codeload.github.com`) enforced across every redirect hop.
3. **Android controller (`BoneUpdater`)**:
   - Throttled background check every 12 hours (6s post-startup delay; zero cold-start impact;
     online-only; silent on background errors).
   - Mandatory SHA-256 verification: fetches `SHA256SUMS.txt` first, computes SHA-256 in a single
     streaming pass while downloading to `<cacheDir>/bone_updates/<tag>.apk.part`, deletes on
     mismatch, and validates package identity (`org.bone.browser`) via `getPackageArchiveInfo`
     before opening a `PackageInstaller.Session` with `USER_ACTION_NOT_REQUIRED` (falling back
     automatically to `STATUS_PENDING_USER_ACTION` confirmation prompt).
   - Automatically resumes installation on `onResumeWithNative` after granting
     `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES`.
4. **Deliberate Bone UX**:
   - Non-intrusive swipeable `BoneToast` (once per release tag) with `"Update"` action that
     opens Control Center directly into `Settings → Updates` via `PageStack.pushImmediate`.
   - Subtle emerald `"Update"` pill on the Control Center `Settings` row when an update is ready.
   - Dedicated in-card `Updates` sub-page inside `BoneSettings` with live download progress bar,
     release notes preview, `Stable | Nightly` channel picker, and `Auto-check for updates` toggle.
