---
name: Scriptlet and redirect resources assembled at build time with Chromium's node
description: How Bone builds adblock-rust's resources (uBO scriptlets + redirect resources + Brave's resources.json) from pinned, hash-checked sources with Chromium's own node instead of the adblock-rs npm binding, and which resources are left out (decided 2026-12-09)
---

- Sources live in `src/adblock/data/resources/`, fetched by `scripts/fetch_filter_lists.py` and listed in
  `src/adblock/data/resources.json` with a commit and a per-file sha256. There are two:
  - `gorhill/uBlock` `src/js/resources/`, `src/web_accessible_resources/` and four helper modules. GPL-3.0, 92
    files.
  - `brave/adblock-resources` `dist/resources.json`. MPL-2.0.
- `//bone/adblock/data:resources` runs `make_resources.mjs` with `//third_party/node`. It checks every hash, imports
  uBO's ES modules the way Brave's crx-packager does, and serialises scriptlets with `fn.toString()`. It writes a
  brotli JSON asset: 236 resources, 2.06 MB, 352 KB compressed.
- `AdblockService` loads that asset with `Engine::use_resources` (added to the lifted bridge) after the engine is
  ready. That takes 16-43 ms on the emulator. Resources are not in the serialised DAT.
- Not the adblock-rs npm binding: it would need a native npm build. Chromium's node and the uBO modules are enough.
- Left out, matching crx-packager:
  - redirect resources that take `params`, which adblock-rust can't express;
  - `google-ima-dai.js`, which crx-packager filters out by name without giving a reason. `google-ima.js`, the IMA
    SDK stub, is included.
- `requiresTrust` scriptlets are marked `permission: 1`. The lists are loaded with `permission_mask = 1`, so uBO's
  trusted scriptlets run for them, as in Brave.
- Licence: shipping uBO's GPL-3.0 scriptlets in the APK carries the same open question as the GPL lists (see
  integration-plan "Filter-list licences"). Brave's `resources.json` is MPL-2.0. Some of its scripts are adapted from
  third parties (TwitchAdSolutions-derived `vaft`, and others). Their per-file origins are not audited.
