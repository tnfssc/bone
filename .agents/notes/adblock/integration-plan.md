---
name: Ad block integration plan
description: Recommended architecture (adblock-rust in the browser process, modelled on brave-core), staged plan with upstream hooks, new files, what to lift, rejected alternatives (researched 2026-12-09 against Chromium 159.0.8154.58 and brave-core master @63e2f70, which targets Chromium 160.0.8195.11; corrected after stages 1-3 were built the same day)
---

Tags: **[read]** = seen in source. **[inferred]** = my reasoning, not verified in source or on a device.
**[built]** = corrected after building; what was actually done is in [stage1-status.md](stage1-status.md) and
[stage2-3-status.md](stage2-3-status.md).
Line counts are `wc -l` of brave-core master, tests excluded. Study clones: `.tmp/adblock-study/`.

## Recommendation

Embed `adblock-rust` 0.13.6 (MPL-2.0) in the browser process through a small `cxx` bridge. Hook Chromium in four
places: URLLoaderFactory proxy, renderer frame observer, frame interface binder, browser-wide service. Lift Brave's
FFI crate, cosmetic/scriptlet renderer code and list pipeline. Drop the rest of `brave_shields`.

Why:
- Only option that runs uBO-syntax scriptlets (`json-prune*`, `trusted-*`, `set`) at document start in the main
  world with no extension system. Current YouTube rules need exactly that (see YouTube section).
- Brave Android ships this same design on phones today. Lowest-risk proven path.
- MPL-2.0 is file-level copyleft: lifted files stay MPL, our own files can use any licence.
- Rust is on by default in M159 Android builds (`enable_rust = build_with_chromium`, `build/config/rust.gni`).
  `rust_static_library` supports `cxx_bindings` [read].
- adblock-rust's shared deps already match M159's vendored versions: regex 1.13.1, memchr 2.8.3, serde 1.0.229,
  serde_json 1.0.154, base64 0.23.1, bitflags 2.13.2, itertools 0.14.0, cxx 1.0.205 [read: both Cargo.lock files].
  Reason: Brave bumps in step with Chromium.
  **[built]** Versions match, but three can't be used as Chromium builds them:
  - `regex` is `testonly`.
  - `aho_corasick` has `allow_unsafe = false` and doesn't compile for x86_64.
  - `bitflags` lacks the `serde` feature adblock needs.

  Bone rebuilds these from Chromium's vendored source (~0.5 MB of duplicate regex code). See
  [decision-rust-vendoring.md](decision-rust-vendoring.md).

## How brave-core does it (map)

Engine core, `components/brave_shields/core/` [read]:
- `common/adblock/rs/` (Rust FFI crate `adblock-cxx`, ~840 lines): `lib.rs` (cxx bridge), `engine.rs`,
  `filter_set.rs`, `resource_storage.rs`, `convert.rs`, `result.rs`. Bridge exposes `FilterSet`, `Engine`
  (`matches`, `get_csp_directives`, `url_cosmetic_resources`, `hidden_class_id_selectors`, `serialize`,
  `deserialize`, `use_resource_storage`) and `BraveCoreResourceStorage`. Returns custom result structs because
  Chromium forbids C++ exceptions.
- `common/adblock/resolver/` (~50 lines): gives adblock-rust Chromium's
  `net::registry_controlled_domains`. This avoids the `addr`/PSL crate: `embedded-domain-resolver` is off.
- `browser/ad_block_engine.{h,cc}` (450): wraps `rust::Box<adblock::Engine>`.
  `ad_block_engine_wrapper.{h,cc}` (470): default engine + additional engine. First-party leniency: the default
  engine returns non-`important` matches only for third-party or aggressive requests.
- `browser/ad_block_service.{h,cc}` (840): owns the engine via `base::SequenceBound` on a dedicated task runner.
  `AsyncCallAndReplyWithResult` hops there and back per request.
- Filter sources (~1,900): `ad_block_*filters_provider*`, `ad_block_component_*`, `ad_block_subscription_*`,
  `filter_list_catalog_entry`, `ad_block_*resource_provider`. Lists and `resources.json` arrive as Brave
  component-updater CRXs (`ad_block_component_installer.cc`, Brave keys in `brave_shield_constants.h`).
- `browser/ad_block_dat_cache_manager.cc` (150): writes serialized engines to `<profile>/adblock_cache/engine{0,1}.dat`
  for fast startup.
- Per-site settings: `brave_shields_utils.cc` (889) and `brave_shields_settings_service.cc` (480). Stored as new
  content-settings types (`BRAVE_SHIELDS`, `BRAVE_ADS`, `BRAVE_TRACKERS`, `BRAVE_COSMETIC_FILTERING`, ...), each a
  Chromium patch.

Network interception, `browser/net/` [read]:
- `BraveContentBrowserClient::WillCreateURLLoaderFactory` (`browser/brave_content_browser_client.cc:1388`) calls
  `BraveProxyingURLLoaderFactory::MaybeProxyRequest` before chaining to Chrome's. M159
  `ChromeContentBrowserClient::WillCreateURLLoaderFactory` (`chrome/browser/chrome_content_browser_client.cc:6971`)
  has the identical signature.
- `brave_proxying_url_loader_factory.{h,cc}` (1,244) proxies every loader: redirects, headers, stub responses.
  `resource_context_data.{h,cc}` (247) owns proxies per BrowserContext. `brave_request_handler_impl.cc` (332) runs a
  chain of "network delegate helpers".
- `brave_ad_block_tp_network_delegate_helper.cc` (507) is the ad-block step. It hops to the engine sequence, maps
  `blink::mojom::ResourceType` to adblock request types (`content/browser/ad_block_request_type_util.cc`, 54), and
  sets `blocked_by` / `mock_data_url` (redirect resources) / `new_url_spec` (`$removeparam`). CNAME uncloaking
  re-checks via `NetworkContext::ResolveHost`. **It forces aggressive (first-party) blocking when the initiator is
  youtube.com.**
- `brave_ad_block_csp_network_delegate_helper.cc` (125): `$csp` injection. `adblock_stub_response.cc` (175): fake
  responses for `$redirect`. `brave_proxying_web_socket.cc` (536): WebSocket blocking.
- eyeo's SDK hooks the same way (`components/adblock/content/browser/adblock_url_loader_factory.cc` in Cromite's
  patch) [read]. Two independent engines chose URLLoaderFactory proxying.

Cosmetic filtering and scriptlets, `components/cosmetic_filters/` (~6,100 incl. TS) [read]:
- `common/cosmetic_filters.mojom`: `CosmeticFiltersResources.UrlCosmeticResources` is a `[Sync]` call.
  `HiddenClassIdSelectors` is async.
- `browser/cosmetic_filters_resources.cc` (132): implementation, bound on the engine task runner. Registered in
  `RegisterBrowserInterfaceBindersForFrame`.
- `renderer/cosmetic_filters_js_render_frame_observer.cc` (141): makes the sync call in
  `ReadyToCommitNavigation` (`kCosmeticFilteringSyncLoad`, on by default). Applies rules from
  `ContentRendererClient::RunScriptsAtDocumentStart`. Sets an isolated world (`ISOLATED_WORLD_ID_BRAVE_INTERNAL`)
  with an empty CSP "so that the main world's CSP is not used".
- `renderer/cosmetic_filters_js_handler.cc` (937): injects scriptlets by running, in the isolated world, a script
  that adds an inline `<script>` holding the `injected_script` to the page and removes it at once. Hide rules go into
  an adopted stylesheet. The generic class/id pump and procedural filters run from `resources/data/content_cosmetic.ts`
  (900) and `procedural_filters.ts` (692). Also forces first-party cosmetic filtering on youtube.com.
- [inferred] Main-world scripts inserted from an isolated world are checked against the isolated world's CSP. That
  is how scriptlets get past YouTube's CSP / Trusted Types. Verify on device.

Lists and resources [read]:
- Catalog: `brave/adblock-resources` `filter_lists/list_catalog.json` (63 entries, MPL-2.0).
- Default hidden lists:
  - "Brave Default Adblock Filters": uBO filters + 2020..2026 + general/badware/resource-abuse/unbreak/
    quick-fixes/link-shorteners, EasyList, URLhaus, Brave unbreak/specific/social/android-specific/sugarcoat.
  - "Brave Default Privacy Filters": EasyPrivacy, uBO privacy.
  - "Brave First Party Adblock Filters".
- Default visible lists: cookie notices (Fanboy CookieMonster + uBO cookies + Brave), mobile app promo.
- `permission_mask: 1` on all of these grants uBO "trusted" scriptlets.
- Default set on 2026-12-09: 26 sources, 7.1 MB, ~181k rules, 2.1 MB gzipped (measured).
- Pipeline in `brave/brave-core-crx-packager` (MPL-2.0):
  - Lists: fetch from Brave's mirror repo, strip `+js(brave-*)` from non-Brave lists, drop rules incompatible with
    the engine, sanity-check, concatenate per catalog entry into `list.txt`, sign as CRX.
  - `resources.json` = uBO `src/js/resources/scriptlets.js` + `web_accessible_resources` (GPL-3.0, from a uBlock
    submodule) + `brave/adblock-resources` `dist/resources.json` (Brave scriptlets incl. `brave-yt-sabr-fix.js`,
    `brave-video-bg-play.js`). Assembled with the `adblock-rs` npm binding.
- Delivery: Brave's own component-update server.

## Rust crates in M159 and what adding adblock costs

Process [read: `third_party/rust/README-importing-new-crates.md`]:
1. Add to `third_party/rust/chromium_crates_io/Cargo.toml`.
2. `tools/crates/run_gnrt.py vendor` fetches into `chromium_crates_io/vendor/` (in-tree) and applies `patches/`.
3. `run_gnrt.py gen` writes `third_party/rust/<crate>/<epoch>/BUILD.gn` (`cargo_crate`) + `README.chromium`.
4. Per-crate knobs go in `gnrt_config.toml`: `allow_unsafe`, `license_files`, `build_script_outputs`, `group`,
   `extra_kv`.

Notes:
- `.cargo/config.toml` sets `global-min-publish-age = "14 days"`.
- `cargo vet` / `supply-chain/` and the OWNERS review are upstream CQ gates. They do not bind a patch series.
  Treat them as a checklist only.
- Build scripts are not run. Crates with `build.rs` need gnrt config. Brave's `gnrt_config.toml` has working entries
  for `adblock`, `selectors` (`build_script_outputs`), `flatbuffers` (`allow_unstable_features = ["trusted_len"]`),
  `seahash`, `servo_arc` [read]. Copy them.

How Brave vendors [read]:
- Separate workspace `//brave/third_party/rust/chromium_crates_io`. Its `[patch.crates-io]` points `adblock-cxx` at
  `components/brave_shields/core/common/adblock/rs`.
- Four patches repoint gnrt at it (`tools-crates-gnrt-lib-paths.rs.patch` changes `RUST_THIRD_PARTY_DIR`).
- `build-rust-cargo_crate.gni.patch` widens visibility.
- Its own `idna` shim crate (`third_party/rust/idna/v1/crate`, cxx call to Chromium's IDN code) replaces
  `idna`+`idna_adapter`.

New crates M159 lacks [read: dependency walk of Brave's Cargo.lock vs M159 Cargo.lock]:
- Without `css-validation`: `adblock`, `arrayvec`, `flatbuffers`, `percent-encoding`, `rustc-hash`, `seahash`,
  `thiserror` 1.x + `thiserror-impl` 1.x (M159 has 2.x), `idna` (Brave shim, or real `idna` + `idna_adapter`).
  `flatbuffers`' build-deps `rustc_version`/`semver` too unless gnrt config sidesteps them [inferred].
  About 9-11 crates, ~330 KB compressed source.
- With `css-validation` (Brave enables it), add: `cssparser`, `cssparser-macros`, `selectors`, `servo_arc`,
  `precomputed-hash`, `derive_more` + `-impl`, `dtoa`, `dtoa-short`, `new_debug_unreachable`, `phf*` (5), `rand`,
  `rand_chacha`, `ppv-lite86` (build-time for phf_codegen). About 17 more.
- Licences: MIT/Apache/MPL only (crates.io metadata). No GPL in the Rust tree.

Carrying it in a patch series. Patch `Cargo.toml` / `Cargo.lock` / `gnrt_config.toml` and commit `vendor/` +
generated `BUILD.gn`. `Cargo.lock` is rewritten by upstream crate rolls every milestone, so that hunk will conflict
on most rebases. Pick one:
- (a) A `scripts/rust-vendor.sh` step after `apply-patches` re-runs `gnrt add/vendor/gen` against the fresh
  checkout. Version unification is automatic; crates.io is needed at build time, cache `vendor/`. **Recommended.**
- (b) Copy Brave's separate-workspace setup (4 gnrt patches + visibility patch). Stable across rebases, more to
  carry.
- (c) Hand-written `cargo_crate` BUILD.gn for ~10 crates under our own dir. No gnrt. Manual bumps.

**[built]** Took (c) plus `scripts/fetch_rust_crates.py` (sha256-pinned crates.io fetch into a gitignored dir). It
needed the visibility patch from (b), one line in `cargo_crate.gni`. (a) would have rewritten Chromium's own
`Cargo.lock`/vendor tree inside the checkout.

Also:
- `flatbuffers`' `build.rs` only sets `cfg(nightly)`, so no `rustc_version`/`semver` were needed.
- crates.io `idna` would need ICU4X UTS-46 data that Chromium's Android build lacks. Bone wrote its own shim, like
  Brave's.

## Architecture (target)

```
browser process (UI thread)               engine sequence (SequenceBound, single-thread engine)
 ChromeContentBrowserClient                BoneAdblockEngine
  WillCreateURLLoaderFactory ──proxy──►     rust::Box<adblock::Engine>  (adblock-cxx bridge)
  RegisterBrowserInterfaceBindersForFrame   matches / url_cosmetic_resources / hidden_class_id_selectors
   └─ CosmeticFiltersResources ([Sync]) ─► (bound on engine sequence)
 GlobalFeatures / BrowserProcessImpl
  └─ BoneAdblockService: load baked lists from APK assets → FilterSet → Engine; later updater + DAT cache
renderer
 ChromeContentRendererClient::RenderFrameCreated → CosmeticFiltersObserver
  ReadyToCommitNavigation: sync UrlCosmeticResources(url)
  RunScriptsAtDocumentStart: scriptlets (main world) + hide CSS; then class/id pump (isolated world)
```

**[built]** Stage 1 differs:
- No `SequenceBound`, no GlobalFeatures/BrowserProcessImpl hook. `AdblockService` is a lazy `NoDestructor`
  singleton that owns a `SequencedTaskRunner`.
- The proxy itself is bound on that sequence, so there is no per-request UI hop
  ([decision-proxy-on-engine-sequence.md](decision-proxy-on-engine-sequence.md)).
- The DAT cache landed in stage 1.

Our code lives in a new top-level `//bone/` dir. Files we add are new, so they never conflict on rebase. Patches
touch upstream files only at the listed hooks. Choices:
- One engine, uBO semantics: block first-party too, `important` honoured. Skip Brave's two-engine first-party
  leniency. It is extra code, and uBO uses these lists that way anyway [inferred: webcompat roughly like uBO's].
- No component updater. It needs an Omaha-protocol server; Chromium's `update_client` POSTs, so a static bucket
  can't answer [inferred from protocol, not re-read in M159]. A plain `SimpleURLLoader` fetcher is enough.

## Stage 1: network blocking from lists baked into the APK

Goal: ads and trackers blocked on first launch, offline, no settings.

**[built]** Actual hooks:
- `chrome_content_browser_client.cc` +3, `chrome/browser/BUILD.gn` +1.
- `cargo_crate.gni` +1/1 changed.
- Optional per-site switch: page_info and permissions, +9/1 changed.

Not needed:
- No service-creation hook.
- No `chrome/android/BUILD.gn` change. The asset is an `android_assets` target (its name must end in `_assets`,
  `java_resource_patterns`) in the deps of `//bone/android:base_module_java`.

Layout is `src/adblock/` and `src/third_party/{brave,rust}/`, not `//bone/components/...`. Lists are committed (24
files, 6.9 MB), not downloaded at build time. The build step only preprocesses and brotli-compresses them (1.5 MB
asset).

Planned upstream hooks (patches):
- `chrome/browser/chrome_content_browser_client.cc`: `WillCreateURLLoaderFactory`, call
  `bone::adblock::MaybeProxy(...)` first (~10 lines).
- `chrome/browser/global_features.{h,cc}` or `BrowserProcessImpl::PreMainMessageLoopRun`: create the service
  (~15 lines).
- `chrome/browser/BUILD.gn` dep on `//bone/components/adblock/browser`. `chrome/android/BUILD.gn` adds the list asset
  target (~5 lines).
- Rust vendoring per option (a)/(b)/(c) above.

New files:
- `//bone/components/adblock/rs/`: `Cargo.toml`, `BUILD.gn` (`rust_static_library` + `cxx_bindings`), `src/lib.rs`
  and friends. **Lift** Brave's `adblock-cxx` (MPL-2.0). Trim to `FilterSet`, `Engine::matches`, resources,
  serialize/deserialize; drop iOS content-blocking and debug/regex admin.
- `//bone/components/adblock/resolver/` (lift, ~50 lines).
- `//bone/components/adblock/browser/`:
  - `adblock_service.{h,cc}`: SequenceBound engine; reads `assets/adblock/list.txt` via
    `base::android::OpenApkAsset` (Titanium uses the same API for bundled assets [read]); builds `FilterSet` with
    `permission_mask=1` off the UI thread.
  - `adblock_engine.{h,cc}`: lift a trimmed `ad_block_engine.cc`.
  - `request_type.{h,cc}`: lift `ad_block_request_type_util.cc`.
  - `proxying_url_loader_factory.{h,cc}`: new and small. Proxy `CreateLoaderAndStart`. Post url / initiator /
    resource type to the engine sequence. If matched and not excepted, call
    `client->OnComplete(net::ERR_BLOCKED_BY_CLIENT)`; otherwise forward to the real factory. Handle `Clone`.
    Model on Brave's file, but no header/redirect machinery yet.
- `//bone/components/adblock/data/`: build step that downloads pinned list sources at build time, preprocesses the
  way crx-packager does, and emits `list.txt` as an APK asset (~2 MB compressed).

Limits: redirects into ad hosts are not re-checked (needs a per-loader proxy, stage 3). No WebSockets. No CNAME.
Ships no update path, so lists age with the APK.

Size: ~1.5-2k lines own/lifted C++/Rust + ~15 lines of upstream patches + vendored crates.

Test: `chrome://net-export` or DevTools shows `ERR_BLOCKED_BY_CLIENT` on doubleclick/googlesyndication;
d3ward/toolz-style test pages. **[built]** d3ward's toolz page is archived. adblock-tester.com works: 97/100 in
stage 1, the only miss is cosmetic.

## Stage 2: cosmetic filtering

**[built]** Actual hooks:
- 5 lines in 3 files: `chrome_content_browser_client.cc` +1, `chrome_content_renderer_client.cc` +3,
  `chrome/renderer/BUILD.gn` +1.
- No isolated-world-id patch: Bone uses `(1 << 29) - 1`, see
  [decision-isolated-world-id.md](decision-isolated-world-id.md).
- No binder patch: a `ChromeContentBrowserClientParts` subclass exposes the interface per process on the engine
  sequence, which also keeps the `[Sync]` call safe in prerendered pages. See
  [decision-cosmetic-binder-process-scoped.md](decision-cosmetic-binder-process-scoped.md).
- `RunScriptsAtDocumentStart` is needed, as planned below. `RenderFrameObserver::DidCreateDocumentElement` runs under
  a `ScriptForbiddenScope`, where scripts silently don't run. Only the function body's extension call is guarded, so
  our call is one line. See [decision-document-start-hook.md](decision-document-start-hook.md).
- Bone wrote its own observer, host and `content_cosmetic.js` (MIT) after Brave's design. It lifted only
  `procedural_filters.ts` and `scriptlet_constants`, and transpiles the TS at build time with Chromium's
  node/TypeScript (no grit).
- No `css-validation`: [decision-css-without-validation.md](decision-css-without-validation.md).

Planned upstream hooks:
- `chrome/common/chrome_isolated_world_ids.h`: add `ISOLATED_WORLD_ID_BONE_ADBLOCK` before
  `ISOLATED_WORLD_ID_EXTENSIONS` (~2 lines).
- `chrome/browser/chrome_browser_interface_binders.cc` `PopulateChromeFrameBinders`: bind
  `CosmeticFiltersResources` to the engine sequence (~10 lines).
- `chrome/renderer/chrome_content_renderer_client.cc`: create the observer in `RenderFrameCreated`. Forward
  `RunScriptsAtDocumentStart`. That function is `#if ENABLE_EXTENSIONS_CORE`-only today, so add our call outside the
  guard (~15 lines).
- `chrome/renderer/BUILD.gn`, `chrome/browser/BUILD.gn` deps.

New files (lift, MPL-2.0):
- `cosmetic_filters.mojom` (drop picker bits).
- `cosmetic_filters_resources.cc`.
- `cosmetic_filters_js_render_frame_observer.cc`.
- `cosmetic_filters_js_handler.cc`, trimmed: drop element picker, de-AMP, Brave prefs.
- `content_cosmetic.ts` + `procedural_filters.ts`, built with Chromium's TS tooling or checked in as compiled JS
  [inferred: simplest is compiled JS + grit].
- Rust: add `url_cosmetic_resources` / `hidden_class_id_selectors` to the bridge.
- Decide on `css-validation`. Brave turns it on, which adds ~17 crates. Brave's injector already wraps each
  `insertRule` in try/catch, so invalid selectors fail closed without it [inferred].

Size: ~2.5k lines, mostly lifted + ~30 lines of upstream patches.

## Stage 3: scriptlets, redirects, YouTube

- Build a `resources.json` the way crx-packager does (uBO `scriptlets.js` + `web_accessible_resources` + Brave's
  `dist/resources.json`). Bake it into the APK. Load it with `new_resource_storage` + `use_resource_storage`.
  **[built]** Assembled at build time by `make_resources.mjs` under Chromium's node from pinned, hash-checked uBO
  and Brave sources (no adblock-rs npm binding). Loaded with a new bridge method `Engine::use_resources`, not
  Brave's resource storage. See [decision-resources-built-with-node.md](decision-resources-built-with-node.md).
- Scriptlet injection already flows from stage 2 (`injected_script` in `UrlCosmeticResources`). Choice of mechanism:
  - Keep Brave's isolated-world → inline `<script>` trick (proven on YouTube).
  - Or call `WebLocalFrame::ExecuteScript` in the main world directly at document start [inferred: also skips page
    CSP, and leaves no transient DOM node; unproven, test on YouTube before switching].
  **[built]** `ExecuteScript`, verified on m.youtube.com: CSP and Trusted Types don't stop it, and ad placements
  are stripped. See [decision-scriptlets-execute-script.md](decision-scriptlets-execute-script.md).
- Force aggressive network matching and first-party cosmetic on youtube.com, as Brave does (~10 lines).
  **[built]** Not needed: Bone applies uBO semantics everywhere (first party blocked and hidden), so YouTube is not
  a special case.
- `$redirect` / `$redirect-rule`: lift `adblock_stub_response.cc` (175). Serve `mock_data_url` from the proxy.
  **[built]** Lifted; the proxy writes the stub into a data pipe. Blocked requests also set
  `should_collapse_initiator`.
- `$removeparam`: honour `rewritten_url` for GET/HEAD/OPTIONS (Brave's rule). **[built]** Not done.
- The proxy must now wrap each `URLLoader` to re-check redirects (`FollowRedirect`). Grow toward Brave's
  1,244-line proxy only as needed. **[built]** Not done; server redirects into ad hosts are still unchecked.
- Optional: `$csp` via Brave's 125-line helper.

Upstream hooks: none new beyond stages 1-2.

Size: ~800-1,200 lines + resources (~1.5 MB JSON).

**Stage 3 without stage 4 rots in days.** YouTube fixes ship in uBO `quick-fixes.txt` ("Expires: 8 hours") [read].
Land the updater with or before stage 3. **[built]** Stage 3 shipped first, with lists and resources from
2026-12-09. What the updater must deliver is in [stage2-3-status.md](stage2-3-status.md) ("What stage 4 must
deliver"). In short: refresh at least every 8 hours, and publish uBO/Brave scriptlet resources together with the
lists as one versioned unit. **[superseded 2026-12-10]** Lists now update on their own from their
sources; resources only with the APK (stage4-status.md).

## Stage 4: list updates, per-site toggle, hardening

**Superseded (2026-12-10):** the updater below (CI job, signed bundle, bucket) was not built. Lists are fetched on
the device from their own URLs instead: [decision-list-updates-from-source.md](decision-list-updates-from-source.md),
built as described in [stage4-status.md](stage4-status.md). The old plan, kept for the record:

Updater, with no Google or Brave infrastructure:
- A CI job in our repo (GitHub Actions cron, every ~6 h) runs a port of crx-packager's `generateAdBlockRustDataFiles`
  logic.
- It publishes `list.txt`, `resources.json` and `manifest.json` (version, sha256, size, `min_engine_version`) to a
  static bucket (GitHub Releases/Pages or R2), with a detached Ed25519 or ECDSA signature.
- In the browser: `bone/components/adblock/browser/list_updater.{h,cc}`.
  - `network::SimpleURLLoader` on the system network context; startup + 6 h timer, `If-None-Match`.
  - Verify the signature with `//crypto` [inferred: exact M159 verifier API not checked]. Write atomically under
    `<user-data>/adblock/`.
  - Rebuild the engine off-thread and swap it in.
- No cookies, no identifiers.
- Lift `ad_block_dat_cache_manager.cc` to cache the serialized engine. Startup then skips the parse. Key the cache
  by crate version + list sha [inferred: serialized format not stable across adblock-rust versions].
  **[built]** Done in stage 1 without lifting:
  - The cache is keyed by the asset hash.
  - adblock-rust rejects DATs from another crate version itself.
  - Parse takes 0.21–0.23 s and the cache load 30–40 ms on the emulator.

Per-site toggle:
- Reuse the existing `ContentSettingsType::ADS` (`"subresource-filter"`, default BLOCK, ALLOW/BLOCK, top-origin
  scope, registered for Android; `content_settings_registry.cc:274`) [read]. Android Site Settings already has an
  `ADS` category (`SiteSettingsCategory.java`) [read].
- ALLOW skips network and cosmetic blocking for that top origin.
- The browser reads it in the proxy (snapshot at factory creation) and in `UrlCosmeticResources`.
- This avoids a new content-settings type, which needs mojom enum + registry + histogram enum + Java category
  patches.
- Risk: subresource_filter also reads `ADS`. It stays inert without Safe Browsing activation [inferred]. Whether
  the Android category is visible without subresource-filter UI gating is unverified.
- Toggle UI belongs in bone's own gesture UI, not Chrome's page-info.
- **[built]** Done in stage 1 (network only).
  - The Android category is visible, but it has only the global radios and an exception list, no "add site".
  - A per-site toggle appears in Page info only when two `IsSubresourceFilterActivated` methods return true:
    `ChromePageInfoDelegate` and `ChromePermissionsClient`. Upstream gates them on
    `GetSiteActivationFromMetadata`. Bone patches both, +4 lines each.
  - Side effect: Chrome's "This site shows intrusive or misleading ads" text. See
    [decision-ads-setting-switch.md](decision-ads-setting-switch.md).

Hardening (later):
- WebSockets via `CreateWebSocket` / `WillInterceptWebSocket` (lift `brave_proxying_web_socket.cc`, 536).
- CNAME uncloaking (lift from the tp helper).
- Service-worker requests are already covered by `WillCreateURLLoaderFactory` (`kServiceWorkerSubResource`)
  [inferred].

Size: ~1-1.5k lines + CI script ~300 lines.

## YouTube: what the rules need [read: uAssets `quick-fixes.txt`, `filters*.txt`, EasyList, Brave lists, 2026-12-09]

- Scriptlets used on youtube.com:
  - `trusted-edit-inbound-object` on `JSON.stringify`: rewrites attestation / client context
  - `trusted-rpfr` / `trusted-replace-xhr-response` / `json-prune-fetch-response` / `json-prune-xhr-response`:
    strip `adPlacements`, `adSlots`, `playerAds` from `/player` and `/playlist` responses
  - `json-prune`, `set`, `trusted-prevent-dom-bypass`, `nano-stb`, `acs`, `rmnt`
  - Brave's own `brave-youtube-*`, `brave-video-bg-play`, `brave-yt-sabr-fix`
- They must run in the page's main world before page scripts, i.e. at document start. They hook
  `fetch`/`XMLHttpRequest`/`JSON`.
- Rules churn: quick-fixes expires every 8 h. New scriptlet names appear in uBO first, then in `resources.json`.
  adblock-rust treats scriptlets as named resources, so new ones need a resources update, not an engine update [read:
  resources are loaded from JSON].
- Pure network blocking does little on YouTube: ads are first-party, in-band JSON.
- Support by option:

  | Option | YouTube scriptlets |
  |---|---|
  | adblock-rust (this plan) | yes |
  | uBOL extension | yes (MAIN-world `registerContentScripts` at `document_start` [read: `scripting-manager.js`]), but rules update only with extension releases (~weekly, [read: uBOL-home releases]) |
  | subresource_filter | no |
  | DNR alone | no |
  | eyeo/Cromite | ABP snippets, not uBO `+js()` syntax; uBO lists' YouTube rules don't apply [inferred from patch grep] |

## Filter-list licences and what they imply

- uAssets: GPL-3.0. uBO scriptlets / web_accessible_resources (inside `resources.json`): GPL-3.0.
- EasyList / EasyPrivacy / Fanboy: GPL-3.0+ or CC BY-SA 3.0+.
- URLhaus filter: CC0 + MIT. (Brave's catalog uses the AdGuard Home variant, `urlhaus-filter-agh-online.txt`:
  `||host^` lines, which adblock-rust parses as network rules.) Brave lists, adblock-resources, adblock-rust, crx-packager: MPL-2.0.
- Chromium: BSD.

Shipping GPL-3 data and JS inside the APK is simplest if the app is GPL-3.0-or-later. MPL-2.0 permits that
combination (MPL §3.3 secondary licence); BSD is compatible. A permissive app licence would lean on a
"mere aggregation" reading for the bundled scriptlets. **Owner decision; get legal advice if not GPL.**

## Rejected alternatives

- **Chromium `components/subresource_filter`** (Bromite's old engine, Cromite's legacy path; Bromite patch 86 KB):
  URL rules only, no cosmetic or scriptlets. Cromite's own doc: "does not currently support CSS rules; as a result
  some sites will show ads" [read]. Fails YouTube.
- **Cromite's eyeo SDK** (GPL-3.0 [read: file headers]):
  - Size: base patch 2.1 MB / 361 files on a 133 base, plus five more patches (~1.35 MB) [read].
  - Cromite strips header/CSP filters and some snippets [read: `docs/ADBLOCKING.md`].
  - ABP snippet syntax; no uBO scriptlets [inferred].
  - Cromite's upkeep has lagged (see `base-options.md`).
  - Bigger to carry than lifting ~6k lines from Brave, for less YouTube coverage.
- **declarativeNetRequest** (`extensions/browser/api/declarative_net_request`): `BUILD.gn` asserts
  `enable_extensions_core` [read]. That flag is false on Android unless `is_desktop_android` [read:
  `extensions/buildflags/buildflags.gni`]. DNR is network-only anyway.
- **Extensions on phones (`is_desktop_android = true`, Titanium's route) + bundled uBO Lite**:
  - Works: Titanium sets that arg on phones [read: `args.gn`] and preinstalls a CRX via a patch to
    `external_pref_loader.cc` [read: `patch.sh`]. Updates could come from a static update-manifest XML [inferred].
  - Against:
    - Turns on the whole desktop-Android feature set and extension stack, which Google is still reshaping each
      milestone. Titanium carries ~40 sed patches for phone UI fixes [read]. Bigger APK and memory [inferred].
    - uBOL is GPL-3.0, MV3 DNR-capped, with weekly rule cadence. Full uBO needs MV2, which Titanium re-enables by
      flipping `g_allow_mv2_for_testing` [read]. Upstream deletion risk.
    - Ad-block UI would be an extension popup, not native.
  - Keep it as a separate "extensions support" decision, not the ad-block path.
- **Fingerprinting-protection filter**: deleted upstream on 2025-11-25 ("[FPF] Delete FPF implementation") and not
  in M159 [read]. Not relevant.

## Risks

- Per-request UI → engine-sequence hop adds latency, as in Brave. A single-threaded engine on low-end phones could
  queue. Measure; option: bind proxies on the engine sequence [inferred]. **[built]** Proxies are bound on the
  engine sequence; there is no hop.
- Engine memory in the browser process with ~180k rules (Brave claims ~45 MB saved by the flatbuffer format).
  Measure on a low-RAM device. **[built]** On the emulator, with network rules only, the browser process is
  ~+10 MB PSS. Not yet measured on a phone.
- Rust vendoring conflicts on every Chromium bump (see options a/b/c).
- `[Sync]` renderer → browser IPC is a security-review pattern. Fine for a fork, but it blocks commit until the
  engine answers [read: Brave does it by default]. **[built]** 1-6 ms on the emulator, 34 ms worst seen while the
  engine sequence was busy matching requests.
- YouTube arms race: updater cadence and resource sync with uBO are the real product, not the engine.
- Hosting: our bucket becomes critical infrastructure. Signing-key custody needs a plan.
- Brave may break FFI-crate compatibility on adblock-rust minor bumps. Pin and bump deliberately.
