---
name: Google Play variant (bone_play_build)
description: Why Play gets a separate build and a repacked bundle, what differs from the GitHub APK, and what installed users can't do (2026-12-26)
---

- Play policy: an app may not update itself outside Play. `bone_play_build = true` swaps in
  `src/android/distribution/play/.../BoneDistribution.java` (`SELF_UPDATE = false`), so R8 can drop the updater.
  A GN arg and //bone code only; no upstream patch.
- `scripts/make_aab.py` repacks the APK as a one-module AAB with splits off, instead of Chromium's bundle target
  (feature modules, more patches). Assets stored uncompressed in the APK stay so: Chromium maps them.
- The script removes `REQUEST_INSTALL_PACKAGES` from the bundle's manifest. Cost: opening a downloaded APK from the
  Play build can't start an install.
- It also removes `FOREGROUND_SERVICE_{CAMERA,MICROPHONE,MEDIA_PROJECTION}`, each of which Play reviews with a video.
  Checked 2027-01-01 in Chromium 160 source and on an Android 16 emulator: `AndroidEnableBackgroundMediaCapturing` and
  `UserMediaScreenCapturing` are off by default, calls never start a foreground service, `getDisplayMedia` is missing.
  Calls work the same without them.
- `QUERY_ALL_PACKAGES` stays: Play names browsers as a permitted use.
- The Play build is `page.sharath.bone`, a separate app from GitHub's `org.bone.browser` (`../branding/package-id.md`).
- GitHub APKs up to v0.3.9 are signed with Chromium's **public** debug key (SHA-256 `32a2fc74...`). Anyone can sign an
  APK those installs accept as an update.
