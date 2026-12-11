---
name: Ad block stages 2 and 3 status
description: What stages 2 (cosmetic filtering) and 3 (scriptlets, redirect resources) built, file origins and licences, device measurements, how it was verified, known breakage, and what stage 4 must deliver for YouTube to keep working (built and checked on the bone_arc emulator, Chromium 159.0.8154.58, 2026-12-09)
---

Tags: **[device]** = checked on `bone_arc` (x86_64 emulator, Android 16, swiftshader) with a dev-x64 build over CDP.
**[host]** = measured on the build machine. **[read]** = seen in source. **[inferred]** = not checked.

Decisions, one per note:
- [document-start hook](decision-document-start-hook.md)
- [process-scoped binder](decision-cosmetic-binder-process-scoped.md)
- [scriptlets via ExecuteScript](decision-scriptlets-execute-script.md)
- [resources built with node](decision-resources-built-with-node.md)
- [no css-validation](decision-css-without-validation.md)
- [generic hiding at start, collapse](decision-cosmetic-start-and-collapse.md)
- [isolated world id](decision-isolated-world-id.md)
- [uBO semantics](decision-ubo-semantics-network-only.md), updated for stage 2

Related build finding: [no H.264/AAC in Bone builds](../config/finding-no-proprietary-codecs.md).

## What it does

For every http(s) document, and every `about:blank`/`srcdoc`/`blob:` document under one, the renderer gets this
site's cosmetic resources from the engine before commit and applies them at document start, before any page
script:
1. uBO/Brave scriptlets run in the page's main world.
2. Hide rules are inserted as a user stylesheet. This covers site rules and adblock-rust's ~560 misc generic
   selectors, unless `generichide`.
3. `content_cosmetic.js` starts in an isolated world. It reports every class/id seen (initial tree and
   `MutationObserver`) for EasyList-style generic `##.class`/`###id` rules, and runs procedural filters.

Blocked requests whose filter has `$redirect=` are answered with the named neutered resource instead of failing,
e.g. `google-ima.js` for the IMA SDK, `googletagmanager_gtm.js`, `noop.js`. Other blocked requests now collapse
their `<img>`/frame.

The `ADS` setting turns all of this off for a top-level site (per-site toggle) or everywhere (global). Frames are
judged by their top-level site. `--disable-features=BoneCosmeticFiltering` turns off stages 2-3 only.

## Architecture

```
renderer main thread                                  browser: engine sequence (AdblockService's runner)
CosmeticFilterAgent (RenderFrameObserver, per frame)
 ReadyToCommitNavigation ── [Sync] GetResources(url, top_url) ──► CosmeticFiltersHost (bound per process via
                                                                    BrowserClientPart::ExposeInterfacesToRenderer)
                                                                   ADS setting → Engine::url_cosmetic_resources
                                                                   → CSS string, wrapped scriptlets, procedural JSON
 RunScriptsAtDocumentStart (ChromeContentRendererClient, 1 line)
  1. WebLocalFrame::ExecuteScript(scriptlets)          main world
  2. InsertStyleSheet(css, kUser)
  3. ExecuteScriptInIsolatedWorld((1<<29)-1, content_cosmetic.js + procedural_filters.ts)
      bone_cf.queryClassIds ── HiddenClassIdSelectors (async, 1 in flight) ──► Engine::hidden_class_id_selectors
      bone_cf.injectStylesheet ◄─────────────── CSS ──────────────────────────
AdblockURLLoaderFactory (engine sequence, stage 1)
 Match → block (should_collapse_initiator) | redirect → brave_shields::MakeStubResponse → data pipe
AdblockService: lists asset → DAT cache or parse (all rule types) → use_resources(resources asset)
```

No engine work on the UI, IO or renderer main thread. The renderer main thread does wait on the `[Sync]` call (see
measurements).

## Files, origin, licence

| Path | Origin | Licence |
|---|---|---|
| `src/adblock/common/{cosmetic_filters.mojom,BUILD.gn}` | Bone (interface shape after Brave's `cosmetic_filters.mojom`) | MIT |
| `src/adblock/{cosmetic_filters_host,browser_client_part}.{h,cc}`; changes to `adblock_service`, `adblock_url_loader_factory`, `adblock_features`, `bone_adblock.h`, `BUILD.gn` | Bone | MIT |
| `src/adblock/renderer/` (`bone_adblock_renderer`, `cosmetic_filter_agent`, `content_cosmetic.js`, `make_cosmetic_script.mjs`, `BUILD.gn`) | Bone (design after Brave's `cosmetic_filters_js_render_frame_observer`/`content_cosmetic.ts`, no code copied) | MIT |
| generated `cosmetic_script.h` | `content_cosmetic.js` + transpiled `procedural_filters.ts` | MIT + MPL-2.0 parts |
| `src/adblock/data/{make_resources.mjs,resources.json}`, `make_lists.py` (sha256 check), `BUILD.gn`, `scripts/fetch_filter_lists.py` | Bone | MIT |
| `src/third_party/brave/adblock_stub_response/` | brave-core `63e2f70a` `components/brave_shields/content/browser/adblock_stub_response.{h,cc}` | MPL-2.0 |
| `src/third_party/brave/cosmetic_filters/{scriptlet_constants.{h,cc},procedural_filters.ts}` | brave-core `63e2f70a` `components/cosmetic_filters/{common,resources/data}/` | MPL-2.0 |
| `src/third_party/brave/adblock_cxx/src/{lib,engine}.rs` | lifted (stage 1), + `use_resources` | MPL-2.0 |
| `src/adblock/data/lists/*.txt` (24) | Brave's mirror `7565eba8` (2026-12-09T14:21Z), fetched 14:33Z | as stage 1 (uBO GPL-3.0; EasyList/EasyPrivacy GPL-3.0+ or CC BY-SA 3.0+; URLhaus CC0; Brave MPL-2.0) |
| `src/adblock/data/resources/ubo/` (92 files: scriptlets, `web_accessible_resources`, helpers, `LICENSE.txt`) | `gorhill/uBlock` `d68bab05` (2026-12-09T02:00Z) | GPL-3.0 |
| `src/adblock/data/resources/brave/{dist/resources.json,LICENSE}` | `brave/adblock-resources` `a86585bd` (2026-12-08T06:18Z) | MPL-2.0; some scripts adapted from third parties, per-file origin not audited |

The table in `src/third_party/brave/README.md` lists every lifted file. Upstream patches for stages 2-3 add 5 lines
in 3 files:
- `chrome/browser/chrome_content_browser_client.cc` +1 (`extra_parts_.push_back(bone::adblock::CreateBrowserClientPart())`);
- `chrome/renderer/chrome_content_renderer_client.cc` +3 (include, `OnRenderFrameCreated`, `RunScriptsAtDocumentStart`);
- `chrome/renderer/BUILD.gn` +1.

No `content/`, `third_party/blink` or mojom-wide header was touched, and no global GN arg.

Rebuild from clean: `sync.sh` + `apply_patches.sh apply` + branding + `build.sh`. Lists and resources are committed
and checked by sha256 at build time (`make_lists.py`, `make_resources.mjs`). Node and TypeScript come from
`//third_party/node`.

## Measurements

Emulator (x86_64, swiftshader); single device, so read these as orders of magnitude.

- **Engine** [device]:
  - Parse of all rule types: 543 ms (cache miss after the list refresh); load from the DAT cache: 54 ms.
  - DAT 8.8 MB (stage 1, network only: 6.0 MB).
  - `use_resources` (2.06 MB JSON): 16-43 ms.
  - Host build: 102 ms parse, 2.3 ms deserialize [host].
- **Selector queries** [host]:
  - `url_cosmetic_resources`: 36-254 µs (example.com 65 µs, m.youtube.com 130 µs).
  - `hidden_class_id_selectors` for 256 names: 6.5 µs.
- **Selector queries** [device]: `GetResources` on the engine sequence (engine + JSON parse + CSS build) took 0.9-4.4 ms.
- **Sync call as the renderer sees it** [device]:
  - Usually 1.2-5.7 ms.
  - Worst seen 34 ms: a YouTube iframe while the engine sequence was busy matching that page's requests. The renderer
    main thread blocks for this long.
- **Document start per frame** [device]:
  - Scriptlets 6-25 ms. This includes creating the main-world context: 10 KB on dailymail, 56 KB on CNN, 70 KB on
    YouTube.
  - Stylesheet 1.3-2.6 ms.
  - Isolated world (context + 24 KB script) ~7-12 ms.
  - Total 8-40 ms in the main frame, 15-25 ms in each `about:blank` ad iframe.
  - Wikipedia gets no rules (`generichide`), so it costs 11 µs.
- **IPC per page load** [device]: 1 sync call per frame, ~14-26 async class/id calls per page across all frames.
- **First contentful paint** [device], median of warm runs, network blocking on in both, cache disabled, stage 1 =
  `--disable-features=BoneCosmeticFiltering`:

  | Page | Stage 1 (5 runs) | Stages 2-3 (3 runs) |
  |---|---|---|
  | en.m.wikipedia.org/wiki/Bone | 900 ms | 644 ms |
  | edition.cnn.com | 908 ms | 1004 ms |
  | m.youtube.com watch | 528 ms | 548 ms |

  Read it as: no visible cost on Wikipedia (noise), ~+20 ms on YouTube, ~+100 ms on CNN. CNN's
  DOMContentLoaded got faster, 6.5 s → 4.6 s.
- **Memory** [device], PSS after forced GC, CNN loaded, interleaved runs:
  - Browser 252.6 → 252.4 MB (no change).
  - Renderers 357.3/357.6 → 367.0/364.9 MB (~+8 MB).
  - YouTube, without forced GC: renderers ~280 → ~285 MB.
  - Without forced GC, CNN readings swung ±50 MB; ignore those.
  - Stage-1 engine (network only) vs now was not measured side by side.

## Verification method

- Scratch tools in `.tmp/s23/verify/` (gitignored):
  - `cdp.mjs` (CDP over `adb forward tcp:9222 localabstract:chrome_devtools_remote`). Commands: `report`, `slots`
    (visible/empty ad-like boxes), `shot`, `tap` (trusted input), `yt` / `../ytads.sh` (player response ad fields),
    `scripts`, `iso` (evaluate in "Bone ad block" world).
  - `restart.sh` (command line + restart), `../perf.sh`, `../mem.sh`, `../news.sh`, `ui.sh` (uiautomator taps).
- Logs: `--vmodule=adblock_service=1,cosmetic_filters_host=1,cosmetic_filter_agent=2`. It needs
  `am set-debug-app --persistent org.bone.browser.dev` for `/data/local/tmp/chrome-command-line` to be read.
- Baseline: `--disable-features=BoneAdblock` (nothing) or `--disable-features=BoneCosmeticFiltering` (stage 1).

Results:
- **adblock-tester.com** [device]: 96/100, 22/22 checks pass.
  - The stage-1 miss, Flash banner "Block visibility", now passes: the site rules `adblock-tester.com##embed[width="240"]`
    and `##object[width="240"]` apply.
  - Stage 1 scored 97. Three "Script loading" checks (AdSense `adsbygoogle.js`, gtag, Custom) now read "⚠️ most
    likely passed" because the lists redirect them to stubs instead of failing them. The tester docks a point for
    that. uBO with these lists does the same.
- **CNN** [device]:
  - 21 blocked + 3 redirected (Adobe launch, chartbeat, `gpt.js`).
  - 0 visible empty ad boxes; without ad block, 8 empty `ad-slot`s, a top ad bar and ad iframes.
  - Text 8994 vs 9006 chars.
  - Video: "Couldn't Play Content 1K-0003" both with and without ad block. Cause: no H.264 in the build.
  - IMA is blocked, not redirected, on CNN: the lists redirect `ima3.js` only on listed sites, as uBO does.
- **Daily Mail** [device]: 20 blocked, 0 visible ad boxes; without ad block, a dozen or more visible `aside.dmg-ads` boxes and an
  "Advertisement" gap. Text intact.
- **The Independent** [device]: 22 blocked. The Taboola feed and the sticky bottom ad are gone. Its own membership
  modal shows either way.
- **IMA stub** [device], nrl.com video page:
  - `ima3.js` redirected (log "redirected script ...ima3.js"), `google.ima` present (stub, 24 keys).
  - The player UI initialises, the same as without ad block.
  - Playback fails both ways: no H.264.
- **YouTube** (m.youtube.com, no account) [device]:
  - Without ad block, YouTube served no pre-roll to this emulator in 7 videos. Each player response carried one
    `AD_PLACEMENT_KIND_END` placement plus `playerAds`. Seeking to the end showed a 16 s post-roll (`ad-showing`).
  - With ad block, `adPlacements`/`playerAds`/`adSlots` were empty in all 7, on first load and after an in-app hop to
    a related video. Seeking to the end showed no post-roll.
  - Playback was normal (readyState 4, 24 s played in 25 s), and there was no anti-adblock wall or error.
  - Pre-roll blocking itself is unobserved, because YouTube sent none either way.
- **Web apps and normal sites** [device]:
  - Google Maps renders the map (panning not tried). The 42 blocked requests are `maps/preview/log204` and `play.google.com/log`
    telemetry.
  - Excalidraw loads with its editor UI (simpleanalytics and sentry blocked).
  - Hacker News and Wikipedia are unchanged.
  - Reddit loads. Its procedural `remove-attr` rule fired on a test node within 400 ms.
  - Generic class/id: test divs `.ad-slot`, `#google_ads`, `.sponsored-post` inserted after load were hidden within
    500 ms; `.article-body` was untouched.
- **Switches** [device], through the UI:
  - Per-site Intrusive ads → Allowed on CNN: 0 blocked, all frames log "(off)", 14 empty ad slots back.
  - Same on m.youtube.com: `AD_PLACEMENT_KIND_END` and `playerAds` back.
  - Other sites unaffected meanwhile.
  - Global "Any site ... can show any ad": Daily Mail 0 blocked, no cosmetic resources. CNN and YouTube kept their
    explicit Not-allowed exceptions and stayed filtered.
  - Restored to the default and exceptions removed afterwards.
  - Oddity: the first Daily Mail load right after flipping global showed 2 blocked requests, the reload 0. Likely a
    request already in flight.

## Known breakage and limits

- None seen on the pages above beyond what the same pages do without ad block.
- 15-25 ms of main-thread work per `about:blank` ad iframe on ad-heavy pages.
- The isolated world costs ~7-12 ms per frame even with few rules.
- The `[Sync]` call can stall a renderer while the engine sequence is busy (34 ms seen).
- Not done:
  - `$removeparam`, `$csp`, `$redirect-rule` beyond what adblock-rust folds into `redirect`.
  - Re-checking server redirects into ad hosts.
  - WebSockets, CNAME uncloaking.
  - The element picker; any UI for cosmetic exceptions.
- The tester score is 96, not 97 (redirect stubs, see above).

## Incognito (verified 2026-12-10)

On emulator-5554, incognito tab, through CDP (incognito windows are FLAG_SECURE, so adb screenshots are black): CNN had 21 requests blocked, 37 ad elements hidden by cosmetic filters, 0 visible empty ad slots, and the "Bone ad block" isolated world present; on m.youtube.com the scriptlet accessor on `ytInitialPlayerResponse` was in place and the ad arrays empty. No code change needed: the off-the-record profile goes through the same `WillCreateURLLoaderFactory` hook and its `HostContentSettingsMap` reads fine. Evidence: `.tmp/shots/bar3/5-incognito-cnn-cdp.png`, `5-incognito-cnn-report.json`.

## Not verified

- A real arm64 phone or low-RAM device.
- Prerendered pages: the process-scoped binder was chosen for them but never exercised.
- www.youtube.com desktop mode.
- Pre-roll on YouTube (none served).
- Video playback behind the IMA stub (no H.264 in the build).
- Long sessions with many SPA hops.
- Pages whose scriptlets break the site (none hit).
- `$redirect` for media/XHR types other than scripts.

## What stage 4 must deliver for YouTube to keep working

Written before the updater decision. Points 2 and 4 assumed a Bone-run signed bundle and were dropped with it
(decision-list-updates-from-source.md): resources update with the APK only, and an unknown scriptlet costs just
its own rule (finding-unknown-scriptlet-dropped.md). What was built: [stage4-status.md](stage4-status.md).

YouTube is kept ad-free by scriptlets, not network rules. They live in lists with short declared lifetimes
(`! Expires:` in the shipped copies):

| List | Expires | YouTube `+js` rules |
|---|---|---|
| uBO quick-fixes | 8 hours | 41 |
| Brave unbreak | 12 hours | 6 |
| URLhaus | 12 hours | 0 |
| Brave specific, social, android-specific | 2 days | 6 (specific) |
| EasyList, EasyPrivacy | 4 days | 0 |
| uBO filters, unbreak, badware, link-shorteners | 5 days | 14 (filters) |
| uBO privacy, resource-abuse, Brave sugarcoat | 7 days | 2 (privacy) |
| uBO filters-2020…2026, general | none | 7 |

Stage 4 has to:
1. **Refresh at least every 8 hours** (quick-fixes; uBO honours `Expires`). A 4-6 h check with conditional
   requests leaves room for a missed cycle. The baked APK copy is only a cold-start fallback; it is dated
   2026-12-09.
2. **Ship scriptlet resources with the lists, as one versioned unit.**
   - quick-fixes targets the scriptlets of current uBO (`gorhill/uBlock` master: `src/js/resources/*.js`) and Brave's
     current `resources.json`.
   - A rule naming a scriptlet, alias or argument the bundled resources lack is silently dropped by adblock-rust. The
     page then simply shows ads.
   - So the updater must rebuild `resources` (same `make_resources.mjs` logic) from the uBO commit current when the
     lists are fetched, and publish both together.
3. **Swap engine and resources off-thread.**
   - Build the new engine off the UI/IO threads, call `use_resources`, then swap.
   - Renderers need nothing: each navigation asks the engine afresh.
   - Rewrite the DAT cache, which is keyed by asset hash today and needs a key for downloaded data.
4. **Verify signature and hash before use.** Keep the baked data if a download is bad, and refuse data built for
   another adblock-rust version (DAT format) or with an unknown resource shape.
5. **Watch for breakage, not just ads.** uBO ships YouTube fixes in both directions (unbreak rules and new
   scriptlets), so a stale half-update (lists without resources, or the reverse) is worse than no update.
