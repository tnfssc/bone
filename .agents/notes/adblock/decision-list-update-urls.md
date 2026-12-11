---
name: Where each filter list is fetched from on the device
description: The update URL chosen for each bundled list (lists.json "update_urls") and why; uBO lists from the uAssets GitHub Pages origin, not uBO's CDN (decided 2026-12-10 by the stage 4 agent, owner away)
---

Decided 2026-12-10 by the agent that built the updater; the owner was away. The URLs live in
`src/adblock/data/lists.json` (`update_urls`, first URL first, the rest only when it fails); `url` stays the source
the bundled copy came from through Brave's mirror.

| Lists | Update URL | Why |
|---|---|---|
| uBO filters, 2020…2026, general, badware, resource-abuse, unbreak, quick-fixes, link-shorteners, privacy (14) | `https://ublockorigin.github.io/uAssets/filters/<file>.txt` | uBO's own `contentURL` for these lists in `gorhill/uBlock` `assets/assets.json` [read 2026-12-10]: GitHub Pages of the uAssets repo, current with `master`, served by Fastly with ETag, gzip, `max-age=600` [seen with curl]. Same bytes as the raw `master` files the bundled copies came from, one file per list as Bone bundles them. |
| EasyList, EasyPrivacy | `https://easylist.to/easylist/<file>.txt`, then `https://ublockorigin.github.io/uAssets/thirdparties/<file>.txt` | easylist.to is the maintainers' subscription URL (ETag, gzip, `max-age=7200`) [seen]; uBO's mirror (its `contentURL`) as the fallback. |
| URLhaus (AdGuard Home format) | `https://malware-filter.gitlab.io/malware-filter/urlhaus-filter-agh-online.txt`, then `https://curbengh.github.io/malware-filter/…` | Mirrors 1 and 2 in the maintainer's README table [read]. Mirror `malware-filter.pages.dev` hung from this machine, so it is left out. |
| Brave unbreak, specific, social, lists-unbreak, android-specific, sugarcoat | `https://raw.githubusercontent.com/brave/adblock-lists/master/…` | The maintainers' repository, the same URL Brave's own `list_catalog.json` names. Brave serves lists to its browser through its component updater, which Bone does not use; there is no client CDN for these. |
| Bone filters (`bone.txt`) | none, bundle-only | Bone's own rules; never from the network (decision-list-updates-from-source.md). |

Every list except Bone's has a public source; none is bundle-only for lack of one.

Not chosen:
- **uBO's CDN (`ublockorigin.github.io/uAssetsCDN/filters/*.min.txt`)**, which uBO prefers for updates: those full
  files are rebuilt rarely and kept current by uBO's own diff patches (`! Diff-Path:`, `Diff-Expires: 317 minutes`).
  On 2026-12-10 the CDN's `quick-fixes.min.txt` was from 2026-12-09 16:25 while the Pages copy was from
  2026-12-10 00:54 [seen]. Without a diff-patch client Bone would fetch stale lists. The CDN `filters.min.txt`
  also merges the `!#include`d sublists, which would not map onto Bone's per-list sections.
- **raw.githubusercontent.com for uAssets**: uBO itself moved its origin URLs to GitHub Pages; Pages is the URL meant
  for clients.
- **Brave's mirror or S3 buckets**: Brave's infrastructure, which Bone should not lean on.

If a host disappears, that list silently stops updating and the bundled copy (or the last good download) stays.
Re-check this table against `assets.json` when refreshing the bundled lists.
