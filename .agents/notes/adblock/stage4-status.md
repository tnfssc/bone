---
name: Ad block stage 4 status (filter list updates)
description: What the on-device list updater does, files and data flow, what was seen on the emulator for each case (first fetch, 304, live update, six failure kinds, restart, real hosts), regression and cold start numbers, and what is coded but not seen (built and checked on emulator-5554, Chromium 159.0.8154.58, 2026-12-10)
---

Tags: **[device]** seen on emulator-5554 (`bone_arc`, x86_64, Android 16) with a dev-x64 build. **[host]** on the
build machine. **[read]** in source. **[inferred]** not checked.

Decisions, one per note:
- [lists from their own URLs, no Bone server](decision-list-updates-from-source.md) (made before this stage)
- [which URL per list](decision-list-update-urls.md)
- [schedule, conditional requests, metered networks](decision-list-update-schedule.md)
- [trusted scriptlets per list](decision-trusted-scriptlets-per-list.md)
- [DAT cache key with downloaded copies](decision-raw-lists-dat-cache.md) (updated)
- [new copies taken only after a successful build; crash marker](decision-update-commits-after-build.md) (review 2)
- [HTTPS only, redirects included; unreachable hosts skipped per round](decision-https-only-list-fetches.md) (review 2)

Findings: [unknown scriptlet is dropped alone](finding-unknown-scriptlet-dropped.md),
[adblock-rust parses garbage](finding-parse-accepts-garbage.md).

## What it does

All 25 public lists update from their maintainers' URLs; only Bone's own `bone.txt` is bundle-only. Each list is
checked when its own `! Expires:` runs out (4 h..7 days, 5 days if none; quick-fixes 8 h), one request at a time,
conditional, no cookies, on any network, over HTTPS only (redirects too,
[decision-https-only-list-fetches.md](decision-https-only-list-fetches.md)). A download replaces the copy in use
only if it is UTF-8 without NUL bytes, starts like a filter list, its `!#if` blocks balance and it kept at least
half the rules; otherwise the copy in use stays (the bundled one at worst) and the list backs off (30 min
doubling, capped at its interval). After a round with changes both engines are rebuilt on a BEST_EFFORT thread and
swapped into the engine sequence between two requests; only then are the new copies taken into `state.json`
([decision-update-commits-after-build.md](decision-update-commits-after-build.md)). `state.json` is read as
untrusted input ([finding-validators-and-setheader-check.md](finding-validators-and-setheader-check.md)).

Nothing is shown to the user. Bone has no ad-block page of its own to put a "lists updated" line on, and adding one
to Chrome's "Intrusive ads" settings page would be an upstream Java patch for a line few would read.
`--vmodule=list_updater=1` logs each list's state at startup.

## Files and flow

| Path | What |
|---|---|
| `src/adblock/list_updater.{h,cc}` | UI-thread scheduler and fetcher (`SimpleURLLoader` on the system network context, `WallClockTimer`), validation and file writes on its own BEST_EFFORT sequence, rebuild on the thread pool |
| `src/adblock/list_state.{h,cc}` | `<user-data>/bone_adblock_lists/state.json` (per list: copy file, sha256, rules, Expires, validators, URL, checked, next, failures, last error) |
| `src/adblock/engine_loader.{h,cc}` | Moved out of `adblock_service.cc`: asset → sections, swap in copies (sha256-checked, preprocessed), trusted/untrusted groups, DAT cache, resources |
| `src/adblock/list_preprocessor.{h,cc}` | C++ port of `make_lists.py`'s `!#if`/comment/`+js(brave-*)` handling, `Expires`, header check; plain C++ |
| `src/adblock/data/make_lists.py` | `! bone-list <id>` section markers; writes `list_catalog.h` (ids, update URLs, trust, Expires, rule count, sha256, bundled date) |
| `src/adblock/data/lists.json` | `update_urls`, `trusted` |
| `adblock_service.{h,cc}` | loads with accepted copies, starts the updater after the first load, `ReplaceEngines` (old engines freed off the sequence) |
| `adblock_features` | `BoneAdblockListUpdates` (on) |

Copies are stored raw as `<id>-<sha256[:16]>.txt` (written with `ImportantFileWriter`), so a later APK with another
preprocessor re-reads them. A new APK whose bundled list is newer than a copy drops the copy, already at engine load (`UsesCopy`, shared by `AdblockService::AcceptedCopies` and `LoadState`; until review 2 item L4 the first start after an update built with the stale copies and rebuilt a minute later). Upstream patches: none
added (all in `//bone`; GN deps only inside `//bone`). Totals in docs/REBASE.md unchanged: 136 added, 18 changed, 43
files.

The C++ preprocessor gives byte-identical output to `make_lists.py` on all 25 bundled lists [host,
`.tmp/listupd1/pptest`].

## Seen on the emulator (local server, `--bone-adblock-list-hour=10`)

Server: `.tmp/listupd1/scripts/listserver.py` on the host (ETag, Last-Modified, 304, faults per list), test page with
a `.bone-update-probe` div and a `/bone-probe-ad.js` script.

- **First fetch** [device]: 24 requests, all 200, all byte-identical to the bundle → "unchanged (same bytes)", no
  rebuild. Requests carried no Cookie and no Accept-Language; UA is the reduced Chrome UA.
- **304** [device]: next quick-fixes check sent `If-None-Match` and `If-Modified-Since`, server answered 304.
- **Live update** [device]: two rules added to quick-fixes on the server → "updated, 324 -> 326 rules", engine
  rebuilt (1.0-1.4 s, BEST_EFFORT, emulator under load ~60) and replaced; a reload in the same process (same pid)
  hid the probe div and blocked the probe script, which loaded before.
- **Failures**, each on quick-fixes holding a good downloaded copy [device]; each logged, the engine not replaced,
  the probe stayed hidden and blocked (last good copy kept):
  - truncated body (Content-Length 2x the bytes sent): `ERR_CONTENT_LENGTH_MISMATCH`
  - HTML error page with 200: `rejected: not a filter list`
  - shrunk to 3 rules: `rejected: shrank from 326 to 3 rules`
  - unterminated `!#if`: `rejected: does not parse: unterminated !#if`
  - HTTP 500: `HTTP 500`
  - non-UTF-8 bytes: `rejected: not UTF-8`
  - Back-off between those attempts: 16, 21, 43, 80, 78 s (≈ 10, 20, 40 s and the 80 s interval cap, plus probe
    time).
- **Bundled floor** [device]: URLhaus (HTML) and Brave unbreak (shrunk 898 → 3) still on their bundled copies were
  rejected and stayed bundled; after the fault was cleared quick-fixes recovered on its next try.
- **Documents list** [device]: a rule added to URLhaus → both engines rebuilt ("replaced (lists documents)"), and a
  top-level visit to that host showed Bone's "Site blocked" page.
- **Restart** [device]: after force-stop, both engines loaded from the DAT cache under the new names
  (`…-61d9c1c8355f1acf-all.dat`), state listed the quick-fixes and URLhaus copies with their checked times and next
  checks in the future; no request at startup; the probe stayed hidden/blocked.
- **Kill switch** [device]: `--disable-features=BoneAdblockListUpdates` kept the downloaded copies and fetched nothing.

## Real hosts (once, 2026-12-10 06:15, `--bone-adblock-list-hour=60`)

All 24 URLs answered 200 with a valid list [device]: 16 differed from the bundled copies (uAssets Pages files carry
a real `Last modified:` where raw `master` has `%timestamp%`, so even unchanged uBO lists differ by bytes),
7 were byte-identical (filters-general and the six Brave lists), 0 failed; ubo-privacy came in a second round 8 min
later along with a real 304 from ublockorigin.github.io for quick-fixes (the wait overran; 2 extra requests).
Rebuild with 17 copies: 1.1 s. Log: `.tmp/listupd1/real-fetch-full.log`.

## Regression and cold start [device], real current lists (17 copies), updates off

- adblock-tester.com: 96/100, same as stages 2-3.
- CNN: 19 blocked + chartbeat/gpt.js redirected on a full load (stages 2-3: 21 + 3); one earlier partial load saw
  only 2 of 59 requests blocked, CNN serving a lighter page that time.
- Daily Mail: 25 blocked, 0 visible empty ad slots.
- Cold start, `am start -W` TotalTime to an http page, 12 warm runs each interleaved with the previous APK, host
  load ~55-60 from a parallel release build: median 2898 ms before, 3016 ms after, run spread 2.4-3.8 s, so no
  difference that this machine can resolve. Engine ready from the DAT cache: median 212 ms both. The updater reads
  and hashes its copies only after the startup delay (~1 min), not during startup.
- First start after installing a new APK (cache miss): engine built in 2.4-2.9 s under this load, both builds;
  with copies it also reads and hashes ~6 MB of copies.

## Not verified

- **YouTube**: m.youtube.com shows this emulator a bot wall, so whether today's quick-fixes keeps YouTube ad-free
  was not checked.
- A copy damaged on disk, or dropped because a newer APK bundles a newer list (coded in `LoadState`; the app is not
  debuggable and the image has no root, so its files could not be edited).
- Offline handling, fallback to a second URL (the dev server switch gives one URL), a clock jump, WallClockTimer
  across device sleep.
- A real arm64 phone; memory during a rebuild (two engines exist for ~1 s).
- The traffic annotation is not in Chromium's `annotations.xml`; the auditor is not run for Bone.

## Known limits

- Scriptlet resources update only with the APK; a list rule naming a newer scriptlet is dropped (that rule only).
- uBO's diff updates are not implemented; every changed list is downloaded whole (~2.1 MB for all, gzip).
- (Fixed 2026-12-10) uBO's `filters-mobile.txt`, which `ubo-filters` `!#include`s under `env_mobile`, is now its
  own list `ubo-filters-mobile`, fetched from uAssets because Brave's mirror does not carry it; see
  [decision-ubo-mobile-from-uassets.md](decision-ubo-mobile-from-uassets.md). Bundle is 26 lists, 25 public.

## Build

Phone APK: `out/bone-dev-arm64.apk` (dev-arm64, 2026-12-10 06:46 +04). Not run on a phone. The emulator's app data
was left holding copies from the local test server (the probe and test URLhaus rules); the next real check or a
newer APK replaces them.
