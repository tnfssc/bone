---
name: Cosmetic filter mojo interface bound per renderer process via ChromeContentBrowserClientParts
description: Why Bone's CosmeticFilters interface is exposed process-wide through a ChromeContentBrowserClientParts subclass on the engine sequence, not as a frame binder as Brave does (decided 2026-12-09)
---

- `bone.adblock.mojom.CosmeticFilters` (`src/adblock/common/cosmetic_filters.mojom`) is registered in
  `BrowserClientPart::ExposeInterfacesToRenderer`. The registry entry is `AddInterface(..., engine task runner)`, so
  `GetResources` and `HiddenClassIdSelectors` run on the engine sequence. The UI and IO threads never touch the engine.
- The part is added by one line at the end of `ChromeContentBrowserClient`'s constructor (`extra_parts_.push_back`).
  No `chrome_browser_interface_binders.cc` patch is needed.
- Why not a frame binder (Brave's `RegisterBrowserInterfaceBindersForFrame`):
  - Frame binders not on the prerender policy list are deferred in prerendered pages. A `[Sync]` call would then
    block the renderer until activation.
  - A process binder isn't subject to that.
  - Each call carries the URLs it needs (document URL and top-level URL), so the browser doesn't need the frame.
- Cost: the browser trusts the renderer-supplied URLs. A compromised renderer could ask for another site's rules or
  get rules despite a per-site ALLOW. The rules are public lists, so nothing leaks, and the network block (browser-side
  origins) is unaffected.
- The renderer holds one `mojo::Remote` per process (`CosmeticFilters()` in `cosmetic_filter_agent.cc`), main
  thread only.
