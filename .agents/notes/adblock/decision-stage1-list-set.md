---
name: Stage 1 filter-list set
description: Why Bone ships Brave's two default hidden list bundles (24 lists) with env_mobile on, what licences that brings into the APK, and how to change it (decided 2026-12-09, owner may reverse)
---

Bone ships Brave's "Brave Default Adblock Filters" + "Brave Default Privacy Filters" bundles from
`brave/adblock-resources` `filter_lists/list_catalog.json`, in Brave's order: uBO filters (+2020..2026, general,
badware, resource-abuse, unbreak, quick-fixes, link-shorteners, privacy), EasyList, EasyPrivacy, URLhaus, Brave
unbreak/specific/social/lists-unbreak/android-specific/sugarcoat. Manifest: `src/adblock/data/lists.json`.

Why: the set Brave Android ships on phones today, tuned against adblock-rust, so webcompat is known-good; it is
what uBO users get by default too. Left out: Brave's "First Party" list (needs Brave's two-engine leniency, which
Bone skips), cookie-notice and app-promo lists (visible opt-ins in Brave; mostly cosmetic, useless before stage 2).

Fetched from Brave's mirror (`brave/adblock-lists-mirror`, branch `lists`, file = md5 of the source URL), pinned
by commit in `lists.json`, not from each upstream: one host, one commit, reproducible. `make_lists.py` applies
uBO's `!#if` preprocessor with Brave's conditions plus `env_mobile` true (Bone is a phone browser; uBO mobile
rules apply), `env_mv3`/`ext_ubol`/`cap_ipaddress` false; drops `!#include`; strips `+js(brave-*)` outside Brave
lists, as crx-packager does.

Licences in the APK: 15 lists GPL-3.0 (uAssets), 2 GPL-3.0-or-later OR CC-BY-SA-3.0+ (EasyList/Privacy),
1 CC0-1.0 (URLhaus), 6 MPL-2.0 (Brave). **The APK carries GPL-3.0 data**; see integration-plan's licence section.
Owner decision; dropping all uAssets lists would remove most GPL-only data but loses the best-maintained rules.
