---
name: Android engine base options
description: Chromium fork vs fork-of-fork vs System WebView vs GeckoView, facts as of 2026-12-09; no decision recorded yet
---

No decision made yet. Facts gathered under a search rate cap; items marked unverified came from model memory.

Chromium facts:
- 2-week milestones since M153 (2026-09-08), weekly security updates.
  https://developer.chrome.com/blog/chrome-two-week-release
- Android target builds on Linux x86-64 only, 100GB+ disk, >16GB RAM recommended.
  https://chromium.googlesource.com/chromium/src/+/main/docs/android_build_instructions.md
- Browser features (tabs, downloads, autofill, permissions UI) live in `chrome`, not `content`. Replacing the
  Clank UI means rebuilding them. UI code is Java/Views on GN, not Gradle.
- No supported content-layer embedding API on Android besides WebView. WebLayer is gone.

Forks:
- Solo upkeep failure mode: Cromite (GPL-3) last release 2026-09-15, open unpatched-CVE issue.
  https://github.com/uazo/cromite/issues/2991
- Solo upkeep success: Titanium (GPL-2.0, Vanadium + small patch set, on Play, has extensions on phones).
  https://github.com/jqssun/android-helium-browser
- Brave: current milestone, ad block and iOS app in same repo, MPL-2.0 (license file not fetched), much to strip.
- Vanadium GPL-2.0. Kiwi archived Jan 2025. Mulch ended Dec 2024.
- All GPL forks rule out closed source.

System WebView + native Kotlin UI:
- Ships in DuckDuckGo Android (Apache-2.0) and Via.
- Missing: Push API, Notifications API, PWA install, extension host.
- Engine version is whatever the device has.
- Passkeys: androidx.webkit 1.12 `setWebAuthenticationSupport()`; browser-wide use unverified.
  https://developer.android.com/identity/sign-in/credential-manager-webview
- DuckDuckGo: leaving WebView later "will require a full rewrite on many of our features".
  https://github.com/duckduckgo/Android/issues/7128

GeckoView: only supported bundled-engine embedding API on Android, has real extension host. Not Chromium.

iOS: WebKit mandatory outside EU and Japan; no Blink browser shipped. iOS port is WKWebView whichever Android base
is picked, so a WebView-shaped Android app carries over and a Clank fork's UI does not.

Gesture constraint: `systemGestureExclusionRects` capped at 200dp per edge (unfetched, high confidence), so
edge-swipe back/forward fights system back. Tab swipes belong on the bar.
