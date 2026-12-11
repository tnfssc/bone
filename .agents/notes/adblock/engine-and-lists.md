---
name: Ad block engine and filter lists
description: Why adblock-rust is the candidate engine on either base, what WebView limits, and list licensing (researched 2026-12-09)
---

Candidate engine on either base: Brave's adblock-rust. MPL-2.0, active, network + cosmetic + scriptlets in uBO
syntax, converts lists to iOS content-blocker rules. https://github.com/brave/adblock-rust
- No official Kotlin or Swift bindings; adblock-rust-ffi stale since 2023. Own a thin JNI layer.
- Brave claims ~45 MB saved (75% cut) with ~100k default filters.

YouTube ads are blocked by uBO scriptlets (`json-prune`, `trusted-replace-xhr-response`, `set`) injected at
document start, plus fast list updates. Engines without that fail on YouTube. Per-browser results unverified.

Chromium fork: put engine in browser process, model on brave-core `components/brave_shields`.
- Chromium's subresource filter alone is URL-only, too weak.
- Cromite's blocker is the eyeo SDK with GPLv3 headers; avoid unless shipping under GPL.

WebView:
- `shouldInterceptRequest` gives URL, main-frame flag, method, headers. No resource type, no body. Runs off the
  UI thread but blocks each request.
- Service workers need `ServiceWorkerClientCompat`. WebSocket interception unverified.
- `addDocumentStartJavaScript` needs the `DOCUMENT_START_SCRIPT` feature (device WebView version), is scoped by
  origin rules, must be registered before load.
- DuckDuckGo Android does it this way but only tracker blocking + element hiding, not EasyList.
- Android adblock libraries (AdblockAndroid, libadblockplus-android) dead since 2021.

Extensions on Android: Chrome ships none and Kiwi is archived. In M159, though, `is_desktop_android = true` builds
the extension stack for phones (Titanium does this). Rejected as the ad-block path; see `integration-plan.md`.

iOS: WKContentRuleList hard cap 150,000 rules per list.

Lists: EasyList/EasyPrivacy GPLv3+ or CC BY-SA 3.0+; uAssets and AdGuard GPL-3.0; Brave lists MPL-2.0. Whether
GPL list data affects a closed-source app is unresolved; needs legal advice if closed. Serve lists from own
infrastructure; EasyList expires every 4 days.

Play Store: browsers blocking ads inside themselves have been tolerated; current policy wording unverified.
