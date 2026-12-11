---
name: Malware and phishing pages are blocked at the top level with Bone's page
description: Provisional owner call (2026-12-10) to drop Safe Browsing's settings and rely on the bundled badware lists; how a top-level page on them is stopped (DocumentThrottle, a second engine of "documents" lists) and how to reverse it
---

Provisional, built 2026-12-10 for the owner to confirm. Reverse in one place: drop `"documents": true` from
`src/adblock/data/lists.json` (no document engine, nothing blocked at the top level) or the one hook line in
`chrome/browser/chrome_content_browser_client_navigation_throttles.cc`; the Safe Browsing / Safety check settings come
back by removing their keys from `BoneSettings.HIDDEN`.

- **Why a throttle** [read]: `AdblockURLLoaderFactory::Match` never blocks a main frame (it would only show a bare
  network error) and the proxy does not see redirects of a navigation. So the bundled ubo-badware and URLhaus lists
  only ever blocked subresources of a bad site, never the site itself.
- **What it does** [read]: `DocumentThrottle` (src/adblock/document_throttle.cc), added for outermost main-frame
  http(s) navigations, defers WillStartRequest and WillRedirectRequest, asks `AdblockService::MatchDocument` on the
  engine sequence (a second engine built from the lists marked `"documents"` in lists.json, as a "main_frame"
  first-party request), then resumes or cancels with `BLOCK_REQUEST`, `ERR_BLOCKED_BY_CLIENT` and Bone's own page:
  host (escaped), the list names, "Go back" (history.back, or window.close for a fresh tab), and the way through:
  Site controls > Permissions > Intrusive ads switch on (the same per-site ADS setting that lets ads through, checked before the
  engine).
- **Lists** [read]: ubo-badware (GPL-3.0) and URLhaus (CC0-1.0, the AdGuard Home variant) were already bundled for
  subresources; the audit's proposal to "add" them was wrong. Pure `||host^` rules match documents in adblock-rust.
  A phishing list is not added, see `finding-phishing-list-not-added.md`.
- Cost: one thread hop per top-level navigation; it queues behind the engine load at startup like every proxied
  request already does.

Checked on the emulator 2026-12-10 (review 2 item S3) [device]: "Go back" in a tab opened by an intent (history
length 1) closes the tab, because Blink lets a script close a window whose history has one entry
(`DOMWindow::Close`, `dom_window.cc:653`); the review's claim that it did nothing was wrong. The page's way through
read "Site controls, Intrusive ads, Allow", but Site controls shows only a "Permissions" row (summary "Intrusive ads
blocked") whose subpage has the "Intrusive ads" switch; the text now says "menu, Site controls, Permissions, turn on
Intrusive ads".
