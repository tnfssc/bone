---
name: Document-start work runs from ContentRendererClient::RunScriptsAtDocumentStart
description: Why Bone's scriptlets, hide stylesheet and isolated-world script run from a one-line hook in ChromeContentRendererClient::RunScriptsAtDocumentStart and not from RenderFrameObserver::DidCreateDocumentElement, which looks equivalent but runs under a ScriptForbiddenScope (found on the emulator, 2026-12-09)
---

`RenderFrameObserver::DidCreateDocumentElement` fires from `FrameLoader::DispatchDocumentElementAvailable()`, which
opens a `ScriptForbiddenScope` (`third_party/blink/renderer/core/loader/frame_loader.cc`). Scripts passed to
`WebLocalFrame::ExecuteScript` / `ExecuteScriptInIsolatedWorld` from there still compile (DevTools lists them),
then silently never run: no exception, no console message. The first stage-2/3 build used that observer method. On
the device the hide stylesheet worked, but no scriptlet and no isolated-world script ever ran.
`ytInitialPlayerResponse` stayed a data property. CDP's `Debugger.scriptParsed` showed the 70 KB scriptlet
source in the page's context anyway.

`HTMLHtmlElement` calls `RunScriptsAtDocumentElementAvailable()` right after, outside the scope. Content forwards
that to `ContentRendererClient::RunScriptsAtDocumentStart`. Bone adds one line there, outside the
`ENABLE_EXTENSIONS_CORE` guard: `bone::adblock::RunScriptsAtDocumentStart(render_frame)`. The agent is found with
`RenderFrameObserverTracker`. WebView's document-start scripts (`AwContentRendererClient`) and Brave
(`cosmetic_filters_js_render_frame_observer`) use the same point.

Considered and not taken: `RenderFrameObserver::DidClearWindowObject`. It is earlier (before the document element)
and needs no patch, but it also fires for context re-initialisation, and no Chromium embedder runs page-affecting
scripts from it.

Check after a rebase: on m.youtube.com, `Object.getOwnPropertyDescriptor(window, 'ytInitialPlayerResponse')` must
have a `get` (uBO's `set` trap).
