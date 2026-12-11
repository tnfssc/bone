// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#ifndef BONE_ADBLOCK_RENDERER_BONE_ADBLOCK_RENDERER_H_
#define BONE_ADBLOCK_RENDERER_BONE_ADBLOCK_RENDERER_H_

namespace content {
class RenderFrame;
}

namespace bone::adblock {

// Called from ChromeContentRendererClient::RenderFrameCreated (one upstream
// line): attaches the cosmetic filtering and scriptlet agent to the frame.
void OnRenderFrameCreated(content::RenderFrame* render_frame);

// Called from ChromeContentRendererClient::RunScriptsAtDocumentStart (one
// upstream line): the document element exists and, unlike in
// RenderFrameObserver::DidCreateDocumentElement, scripts may run (Blink
// dispatches that one under a ScriptForbiddenScope). `render_frame` may be
// gone when this returns, as with every document start script.
void RunScriptsAtDocumentStart(content::RenderFrame* render_frame);

}  // namespace bone::adblock

#endif  // BONE_ADBLOCK_RENDERER_BONE_ADBLOCK_RENDERER_H_
