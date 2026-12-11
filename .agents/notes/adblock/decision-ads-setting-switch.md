---
name: Per-site ad block switch reuses Chromium's ADS setting
description: How the per-site off switch works (ContentSettingsType::ADS, Page info toggle via two IsSubresourceFilterActivated hooks), what the UI says, and its wording problem (built and checked on the emulator 2026-12-09)
---

ALLOW in `ContentSettingsType::ADS` for the top-level origin turns Bone's network blocking off for that page and
everything it loads; default BLOCK. Read per request on the engine sequence. Global: Settings > Site settings >
Intrusive ads > "Any site you visit can show any ad to you"; an explicit per-site BLOCK still wins.

Reaching a per-site toggle on Android needed two hooks, both early returns of
`bone::adblock::ShowsAdsSwitch(url)` (feature on and http/https):
- `ChromePageInfoDelegate::IsSubresourceFilterActivated`: Page info ("Site controls") lists the Intrusive ads
  row. Without it the row only shows on sites Safe Browsing flagged.
- `ChromePermissionsClient::IsSubresourceFilterActivated`: Page info's Permissions subpage embeds
  `SingleWebsiteSettings`, whose `setUpAdsPreference` drops the toggle unless this is true.
The Android "Intrusive ads" category page has only the global radios plus a list of existing exceptions; no "add
site" button.

Problem: the UI keeps Chrome's wording ("Intrusive ads", "Not allowed"), and with the second hook the per-site page
also shows "This site shows intrusive or misleading ads" on every site. Fixing that needs Java/string patches;
the plan puts the real toggle in Bone's own gesture UI, which can write the same setting. Owner may prefer to drop
both hooks (−10 upstream lines) and keep only the global switch until then.

Side effect: Chromium's subresource_filter also reads `ADS`; it stays inert without Safe Browsing activation lists
[inferred], so ALLOW should change nothing else.

Opaque top levels (added 2026-12-10, review item 7) [read]: the switch is looked up for the top-level site's
precursor when the top document's origin is opaque (CSP `sandbox`, sandboxed frames), on both sides: the network
proxy already did (`GetTupleOrPrecursorTupleIfOpaque`), the cosmetic path now sends the precursor too
(`cosmetic_filter_agent.cc` `OriginUrl`). When no web site is left to look up (a non-web precursor), both follow the
global default (`GetDefaultContentSetting(ADS)`) instead of skipping the check, which had left ads blocked on such
pages even with ads allowed everywhere. See `finding-opaque-origin-cosmetics.md`.
