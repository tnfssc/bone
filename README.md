# Bone

A gesture-first mobile browser built as a thin layer on upstream Chromium for **Android 15+ (ARM64)**.

One hand, bottom of the screen, everything reachable by a swipe. Full-bleed pages under a monochrome liquid-glass floating dock, built-in Rust ad blocker, Brave Search by default, background media playback, and zero telemetry unless you opt in.

- **Website:** [bone.sharath.page](https://bone.sharath.page)
- **Releases:** [github.com/tnfssc/bone/releases](https://github.com/tnfssc/bone/releases)

## Download & Auto-Updates

- **Direct APK (Android 15+, ARM64):** [`bone-arm64-v8a.apk`](https://github.com/tnfssc/bone/releases/latest/download/bone-arm64-v8a.apk)
- **Install & auto-update with [Obtainium](https://obtainium.imranr.dev/):**
  - **[Add Bone to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium%3A%2F%2Fapp%2F%7B%22id%22%3A%22org.bone.browser%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Ftnfssc%2Fbone%22%2C%22author%22%3A%22tnfssc%22%2C%22name%22%3A%22Bone%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Afalse%2C%5C%22fallbackToOlderReleases%5C%22%3Atrue%2C%5C%22filterReleaseTitlesByRegEx%5C%22%3A%5C%22%5C%22%2C%5C%22filterReleaseNotesByRegEx%5C%22%3A%5C%22%5C%22%2C%5C%22verifyLatestTag%5C%22%3Afalse%2C%5C%22sortMethodChoice%5C%22%3A%5C%22date%5C%22%2C%5C%22useLatestAssetDateAsReleaseDate%5C%22%3Afalse%2C%5C%22releaseTitleAsVersion%5C%22%3Afalse%2C%5C%22trackOnly%5C%22%3Afalse%2C%5C%22versionExtractionRegEx%5C%22%3A%5C%22%5C%22%2C%5C%22matchGroupToUse%5C%22%3A%5C%22%5C%22%2C%5C%22versionDetection%5C%22%3Afalse%2C%5C%22releaseDateAsVersion%5C%22%3Afalse%2C%5C%22useVersionCodeAsOSVersion%5C%22%3Afalse%2C%5C%22apkFilterRegEx%5C%22%3A%5C%22arm64-v8a%5C%5C%5C%5C.apk%24%5C%22%2C%5C%22invertAPKFilter%5C%22%3Afalse%2C%5C%22autoApkFilterByArch%5C%22%3Atrue%2C%5C%22appName%5C%22%3A%5C%22%5C%22%2C%5C%22shizukuPretendToBeGooglePlay%5C%22%3Afalse%2C%5C%22allowInsecure%5C%22%3Afalse%2C%5C%22exemptFromBackgroundUpdates%5C%22%3Afalse%2C%5C%22skipUpdateNotifications%5C%22%3Afalse%2C%5C%22about%5C%22%3A%5C%22Gesture-first%20mobile%20browser%20on%20Chromium%20for%20Android%2015%2B%20%28ARM64%29.%5C%22%7D%22%7D)**
  - Or paste `https://github.com/tnfssc/bone` directly in Obtainium (releases publish a single `bone-arm64-v8a.apk` asset with SemVer tags `vX.Y.Z`).

## Highlights

- **Floating Liquid-Glass Dock:** Edge-to-edge web pages behind a translucent 5-button bottom bar and floating domain pill that hide together on scroll.
- **Gestures:** Swipe sideways on the bar to switch tabs while the dock stays still; flick up for the dark 3D card switcher; flick cards away with a floating frosted-glass Undo toast; 120Hz `WindowInsetsAnimation` keyboard-synced search.
- **Built-in Ad & Malware Blocker:** Powered by `adblock-rust` with EasyList, EasyPrivacy, uBlock Origin, Brave, and URLHaus lists (cosmetic filtering + YouTube scriptlets + automatic list updates).
- **Privacy & Opt-In Defaults:** Brave Search by default; search suggestions, page preloading, third-party cookies, hyperlink auditing, Google sign-in, Discover feed, and usage/crash telemetry are all off by default.
- **Background Playback:** Audio and video keep playing with the screen locked or Bone backgrounded.

## Building from Source

```sh
scripts/sync.sh                                # fetch Chromium at CHROMIUM_VERSION
scripts/apply_patches.sh apply                 # link //bone and apply hook patches
scripts/apply_branding.sh                      # apply Bone name and geometric icon
scripts/build.sh rel-arm64 chrome_public_apk   # build release ARM64 APK (dev-arm64 for dev)
```

See [docs/REBASE.md](docs/REBASE.md) and [docs/BRANDING.md](docs/BRANDING.md) for architecture and maintenance details.

## Publishing an Obtainium-Compatible Release

**Automatic via GitHub Actions (recommended):** push a SemVer tag (`git tag v0.2.0 && git push origin v0.2.0`) or create a release on GitHub—`.github/workflows/release.yml` automatically builds `bone-arm64-v8a.apk` on free runners (reusing the warm incremental base from `android-nightly.yml`) and attaches `bone-arm64-v8a.apk` + `SHA256SUMS.txt`.

**Manual local release:**

```sh
scripts/release.sh v0.2.0 out/bone-rel-arm64.apk
```

Every release uses a clean SemVer tag (`vX.Y.Z`), stays non-prerelease, and attaches `bone-arm64-v8a.apk` plus `SHA256SUMS.txt`.

## License

Bone's own code is MIT ([LICENSE](LICENSE)). Bundled third-party components and filter lists retain their own licenses.
