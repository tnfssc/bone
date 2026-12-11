---
name: How often filter lists are checked, and on which networks
description: Expires-driven schedule with a 4 h floor and 7 day cap, startup delay, jitter, back-off, conditional requests, and why updates run on metered connections too (decided 2026-12-10 by the stage 4 agent, owner away)
---

Decided 2026-12-10 by the agent that built the updater; the owner was away. Code: `src/adblock/list_updater.cc`.

- **Interval per list** = its own `! Expires:` (the copy in use, bundled or downloaded), clamped to 4 hours..7 days;
  5 days when it has none (uAssets' yearly sublists and `filters-general`, which `filters.txt` includes, says
  5 days). Today: quick-fixes 8 h, Brave unbreak and URLhaus 12 h, Brave specific/social/android 2 days,
  EasyList/EasyPrivacy 4 days, most uBO lists 5 days, privacy/resource-abuse/sugarcoat 7 days.
  The 4 h floor protects hosts from a list that asks for less; uBO's quick-fixes still gets its 8 h.
- **Never-fetched lists** count from the bundled copies' date (`kBundledListsTime`, the mirror commit), so a fresh
  APK does not refetch 24 lists at once; an old APK fetches everything on the first check.
- **Startup**: the first check is 1-2 minutes after the engine first loads, never during cold start. After that a
  wall-clock timer (`base::WallClockTimer`, so device sleep does not stretch it) fires at the earliest due list,
  and lists due within a tenth of their interval come along, so checks bunch into few wake-ups.
- **Jitter** ±10% on every next time. **Back-off** after a failure: 30 min, doubling, capped at the list's interval.
  Offline: try again in 30 min without counting a failure.
- **Requests**: one at a time; `If-None-Match`/`If-Modified-Since` with the validators of the copy in use when the
  same URL is asked again; `LOAD_DISABLE_CACHE` only (not `BYPASS_CACHE`, which would send `no-cache` and make the
  list's CDN revalidate with its origin); 60 s timeout, one retry on network change.
- **Any connection, metered too.** All 24 lists gzip to ~2.1 MB in total; if every list changed at every interval
  that is ~630 KB/day (EasyList and EasyPrivacy are 1.2 MB of it every 4 days, quick-fixes ~60 KB/day) [host,
  gzip -6 of the bundled copies]. In practice many checks are 304s. That is about one news page a day, while
  YouTube blocking breaks within hours without quick-fixes, so waiting for Wi-Fi costs more than it saves.
  Revisit if lists are added (regional lists, annoyances).

Dev builds only (`!defined(OFFICIAL_BUILD)`): `--bone-adblock-list-server=<url>` fetches every list from
`<url><id>.txt`; `--bone-adblock-list-hour=<seconds>` makes one hour of this schedule last that many seconds.
`--disable-features=BoneAdblockListUpdates` turns updates off in any build.
