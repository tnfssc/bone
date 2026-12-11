---
name: Scriptlets run with WebLocalFrame::ExecuteScript in the main world
description: Bone injects uBO/Brave scriptlets with WebLocalFrame::ExecuteScript at document start instead of Brave's isolated-world-inserts-inline-script trick; verified on m.youtube.com against its CSP and Trusted Types (decided and checked 2026-12-09)
---

- `CosmeticFilterAgent::RunScriptsAtDocumentStart` calls `frame->ExecuteScript(scriptlets)` before inserting the
  stylesheet and starting the isolated world.
- The script is adblock-rust's `injected_script`. The host wraps it in a function scope, after Brave's
  `scriptletGlobals` prelude (lifted `scriptlet_constants.cc`).
- Brave instead runs a script in its isolated world that adds an inline `<script>` and removes it at once.
- `ExecuteScript` doesn't go through CSP or Trusted Types and leaves no DOM node, so the page can't see a
  `<script>` flash by.
- On the device, m.youtube.com, with its CSP and Trusted Types:
  - the scriptlets ran (`set` trapped `ytInitialPlayerResponse`);
  - `adPlacements`/`playerAds` were gone from the player response;
  - playback was normal.
- Cost: running scriptlets forces the main-world V8 context to exist at document start. It costs 6-25 ms per frame on
  the emulator for 10-70 KB of scriptlets (log line "document start for"). Pages with scripts would create that
  context anyway.
- Frames without an http(s) URL (`about:blank`, `srcdoc`, `blob:`) get the rules of the origin they inherit, as uBO
  does. On ad-heavy pages that means several 15-25 ms runs in ad iframes. Owner may want to skip scriptlets in
  inherited-origin frames if that cost matters more than the coverage.
