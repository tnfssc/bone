---
name: Ad block stage 1 status
description: What stage 1 (network blocking from lists baked into the APK) built, file origins and licences, rebuild-from-clean steps, measurements, emulator verification, known breakage, and what stage 2 needs (built and checked on the bone_arc emulator, Chromium 159.0.8154.58, 2026-12-09)
---

Tags: **[device]** = checked on `bone_arc` (x86_64 emulator, Android 16, swiftshader) with a dev-x64 build.
**[host]** = measured on the build machine. **[read]** = seen in source. **[inferred]** = not checked.

## What it does

Every subresource, worker, service-worker and sub-frame request from a web page is matched against Brave's
default adblock + privacy lists (24 lists, ~175k rules). Matches fail with `net::ERR_BLOCKED_BY_CLIENT`. No
settings. Main-frame navigations are never blocked. Off switch: Chromium's `ADS` content setting ("Intrusive ads").

Decisions, one per note: [list set](decision-stage1-list-set.md), [raw lists + DAT cache](decision-raw-lists-dat-cache.md),
[proxy on the engine sequence](decision-proxy-on-engine-sequence.md), [Rust vendoring](decision-rust-vendoring.md),
[uBO semantics, network only](decision-ubo-semantics-network-only.md), [per-site switch via ADS](decision-ads-setting-switch.md).

## Architecture

```
UI thread                                    engine sequence (ThreadPool SequencedTaskRunner,
ChromeContentBrowserClient                    MayBlock, USER_BLOCKING, SKIP_ON_SHUTDOWN)
 WillCreateURLLoaderFactory (patch, 1 call)
  bone::adblock::MaybeProxyURLLoaderFactory   AdblockService (NoDestructor singleton)
   - snapshot top/parent origin, settings map   LoadEngine (first task): APK asset → DAT cache or parse
   - factory_builder.Append()                   ShouldBlock → rust::Box<adblock::Engine>::matches
   - PostTask(Create) ─────────────────────►  AdblockURLLoaderFactory (self-owned, bound here)
                                                CreateLoaderAndStart: ADS setting → ShouldBlock →
                                                  OnComplete(ERR_BLOCKED_BY_CLIENT) or forward to target
```

- Threading: the proxy's receivers are bound on the engine sequence, so `CreateLoaderAndStart` arrives there
  directly from the renderer's pipe. No UI or IO thread runs engine code, and there is no per-request hop.
  Brave instead hops UI → engine → UI per request (`AsyncCallAndReplyWithResult`) [read]. Bone's way is simpler
  and saves two hops. Cost: every request from proxied factories, main frame included, crosses this one sequence.
  On a cold first launch they queue behind `LoadEngine` (≤0.25 s, below).
- `HostContentSettingsMap::GetContentSetting` runs on the engine sequence. It is documented as callable from any
  thread [read]. After profile shutdown the providers are shut down. A request arriving that late is not expected
  [inferred].
- Factory types proxied: navigation (sub-frames only), document subresource, worker main/sub, service-worker
  script/sub, early hints. Skipped: download, prefetch, devtools. The switch in `bone_adblock.cc` has no default.
- `adblock-rust` features `full-regex-handling` and `single-thread`. Registrable domains come from Chromium's
  `net::registry_controlled_domains` (Brave's resolver). IDNA comes from Chromium's `//url` via Bone's idna shim.

## Files, origin, licence

| Path | Origin | Licence |
|---|---|---|
| `src/adblock/` (`bone_adblock`, `adblock_service`, `adblock_url_loader_factory`, `adblock_features`, `BUILD.gn`) | Bone | MIT |
| `src/adblock/data/{lists.json,make_lists.py,BUILD.gn}` | Bone | MIT |
| `src/adblock/data/lists/*.txt` (24) | Brave's mirror of the upstream lists, commit `1df4106c`, fetched 2026-12-09T13:15Z | per list: uBO 15× GPL-3.0; EasyList, EasyPrivacy `GPL-3.0-or-later OR CC-BY-SA-3.0+`; URLhaus CC0-1.0; Brave 6× MPL-2.0 |
| `src/third_party/brave/` (`adblock_cxx`, `adblock_resolver`) | brave-core `63e2f70a` (`components/brave_shields/core/common/adblock/{rs,resolver}`), trimmed; table in its README | MPL-2.0 (headers kept, `LICENSE` there) |
| `src/third_party/rust/` (`bone_cargo_crate.gni`, per-crate `BUILD.gn`, `idna/v1` shim, README) | Bone | MIT |
| `src/third_party/rust/vendor/` (gitignored) | crates.io via `scripts/fetch_rust_crates.py` | crate licences: MIT/Apache-2.0 (adblock is MPL-2.0) |
| `scripts/fetch_rust_crates.py`, `scripts/fetch_filter_lists.py`, `scripts/build.sh` (+1 line) | Bone | MIT |
| Upstream patches (7 files, 14 added + 2 changed lines) | Bone | BSD (Chromium's) |

Upstream patches: `chrome/browser/chrome_content_browser_client.cc` (+3), `chrome/browser/BUILD.gn` (+1),
`build/rust/cargo_crate.gni` (1 changed, +1), `chrome/browser/ui/page_info/chrome_page_info_delegate.cc` (+4),
`chrome/browser/ui/page_info/BUILD.gn` (1 changed), `chrome/browser/permissions/chrome_permissions_client.cc` (+4),
`chrome/browser/permissions/BUILD.gn` (+1). Reasons are in `docs/REBASE.md`.

## Rebuild from a clean checkout

```sh
scripts/sync.sh                                  # Chromium per CHROMIUM_VERSION
scripts/apply_patches.sh apply                   # links chromium/src/bone, applies patches/
nice -n 19 ionice -c 3 scripts/build.sh dev-x64 chrome_public_apk
```

- `build.sh` runs `scripts/fetch_rust_crates.py` first. That needs network to `static.crates.io` once. It fetches
  8 crates, checks each sha256 against `src/third_party/brave/adblock_cxx/Cargo.lock`, and extracts them to
  `src/third_party/rust/vendor/`. Re-running is a no-op. `--check` verifies without fetching.
- Checked: deleting `vendor/` and re-running gave a byte-identical tree [host].
- Neither cargo nor gnrt is needed to build. Cargo is only for bumping pins (see `src/third_party/rust/README.md`).
- Filter lists are committed. The build step (`//bone/adblock/data:lists`) preprocesses them with
  `make_lists.py` and Chromium's host `brotli`.
- To refresh the lists: `scripts/fetch_filter_lists.py [--commit <mirror sha>]`. It rewrites `lists/*.txt` and the
  sha256, bytes, commit and date in `lists.json`. Review the diff, then commit.

## Measurements

- **APK.** Asset `bone_adblock_lists.br` is 1,537,669 bytes, stored uncompressed (6.0 MB of text, ~175k rules,
  of which ~44k cosmetic lines are parsed and dropped). Rust code in `libchrome.so` is at least 0.76 MB. That is
  a sum of demangled symbols by crate (aho_corasick 272 KB, regex_automata 263 KB, adblock 149 KB, flatbuffers
  44 KB, rest small) and misses generic instantiations named after std/serde. Total APK delta is roughly
  2.3–2.5 MB [host, inferred for compressed .so share]. The dev APK itself is 615 MB (unstripped Java/dev
  settings), so a total-size diff would mean nothing.
- **Engine load** [device; the emulator is slower than a phone]. Off the UI thread, on the engine sequence.
  - First launch (parse): 212–233 ms, of which read + brotli decompress is 40–43 ms.
  - Later launches (DAT cache in `DIR_CACHE/bone_adblock/`, 5,983,885 bytes): 30–40 ms.
  - Host: parse 80 ms, deserialize 2 ms [host].
- **Memory.** Browser-process total PSS after loading example.com, 3 runs each [device]:
  - Enabled: 151.7–151.9 MB. `--disable-features=BoneAdblock`: 141.7–141.9 MB.
  - So about **+10 MB**, of which about +7 MB is the "Unknown" (PartitionAlloc) bucket, and native heap is
    unchanged.
- **Page loads** [device, CDP, 12–14 s window]:

  | Page | Blocking on | Blocking off (ADS allowed) |
  |---|---|---|
  | theverge.com | 185–191 requests, 14–15 blocked, load event 1.7–1.8 s | 478 requests, 0 blocked, 16 iframes, no load event within 12 s |
  | edition.cnn.com | 111 requests, 25 blocked, load 10.4 s | 130 requests, 0 blocked, no load event within 12 s |

  With blocking on, first-party text was the same (Verge 9,332 chars, CNN 9,108).

## Verified on the device

Method: `adb forward tcp:9222 localabstract:chrome_devtools_remote`, then a CDP script
(`.tmp/adblock-verify/cdp_report.mjs`, scratch) drives the existing tab. It counts `Network.loadingFailed` with
`net::ERR_BLOCKED_BY_CLIENT` and samples page text, images and iframes. Blocks are also logged with
`--vmodule=adblock_service=1` (VLOG lines in logcat, e.g. "blocked script https://micro.rubiconproject.com/...").

- **adblock-tester.com:** 97/100, 29 blocked of 40 requests. The one miss is "Block visibility ad unit not empty",
  a cosmetic check for stage 2.
- **CNN:** 25 blocked (doubleclick, adnxs, rubicon, fwmrm, chartbeat, optimizely, imasdk, onetrust ...).
- **Daily Mail:** 22 blocked; load 1.3 s; 12.5k chars of text, 66 images.
- **The Verge:** 14–15 blocked (doubleclick, amazon-adsystem, gpt, rubicon, permutive, concert.io).
- **Wikipedia:** 1 blocked (an events beacon).
- **GitHub:** 5 blocked (collector.github.com).
- **Hacker News:** 0 blocked, page normal.
- **Per-site switch.** Site controls (Page info) > Permissions > "Intrusive ads" toggle. Turning it on for
  theverge.com gave 0 blocked, while CNN in the same session still blocked 23. Turning it back off restored
  15 blocked.
- **Global switch.** Settings > Site settings > Intrusive ads > "Any site you visit can show any ad to you" gave
  CNN 0 blocked, while theverge.com, with an explicit "Not allowed" exception, still blocked 14. Restored to the
  default afterwards and the exception removed.
- **DAT cache.** Written on first run and used on later launches (log line "engine ready from cache").

Not verified:
- A real phone (arm64), and low-RAM devices.
- WebSocket requests (not proxied).
- Service-worker-initiated fetches specifically.
- Incognito.
- Behaviour when the lists asset is missing or corrupt. The code logs and allows everything.

## Known breakage and limits

- **`$redirect` rules without resources become plain blocks.** For example `imasdk.googleapis.com` (Google IMA)
  is blocked on CNN and Daily Mail, so their video players may fail where uBO would serve a stub. This is fixed
  by stage 3 resources.
- **First-party blocking (uBO semantics).** The Verge's own `ad-block-service-worker.js`, metrics and GTM paths are
  blocked. No visible breakage seen; Brave's two-engine leniency would let these through.
- **Not done yet:**
  - No cosmetic filtering, so empty ad slots remain.
  - No scriptlets, so nothing on YouTube.
  - No redirect re-check: a request that redirects to an ad host is not re-matched.
  - No CNAME uncloaking.
  - No WebSockets.
  - No list updates: the lists age with the APK.
- **Wrong wording in the UI.** Once the toggle is shown, the per-site page also shows Chrome's line "This site
  shows intrusive or misleading ads", and the setting is still called "Intrusive ads". Both are misleading for a
  general blocker. Fixing that needs Java/string patches or Bone's own UI.
- Cold first launch: the first requests wait for the engine parse (≤0.25 s on the emulator).

## What stage 2 needs

- Parse cosmetic rules. Today `add_filter_list_with_options(..., network_only = true)` drops them. Switch to
  `false`; the cache name already encodes `-net` versus `-all`. That raises DAT size (host: 6.1 MB → 9.1 MB) and
  memory.
- The bridge already keeps `url_cosmetic_resources` and `hidden_class_id_selectors`. They are unused, and must be
  called on the engine sequence (`AdblockService` owns the engine there).
- Hooks per `integration-plan.md` stage 2:
  - an isolated world id
  - a frame binder for `CosmeticFiltersResources`, bound to `AdblockService`'s task runner
  - a renderer observer
- The `ADS` check must also gate cosmetic resources. `AdblockURLLoaderFactory` reads it per request; cosmetic code
  should read it for the top frame's origin.
- Decide on `css-validation`: 17 more crates, vendored the same way (`FETCHED` table + hand-written BUILD.gn).
- Stage 3 needs `resource_storage.rs` back from brave-core, and a resources build step next to `make_lists.py`.
