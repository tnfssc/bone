// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#include "bone/adblock/renderer/bone_adblock_renderer.h"

#include "base/feature_list.h"
#include "bone/adblock/adblock_features.h"
#include "bone/adblock/renderer/cosmetic_filter_agent.h"

namespace bone::adblock {

void OnRenderFrameCreated(content::RenderFrame* render_frame) {
  if (CosmeticFilteringEnabled()) {
    new CosmeticFilterAgent(render_frame);  // Deletes itself in OnDestruct().
  }
}

void RunScriptsAtDocumentStart(content::RenderFrame* render_frame) {
  if (CosmeticFilterAgent* agent = CosmeticFilterAgent::Get(render_frame)) {
    agent->RunScriptsAtDocumentStart();
  }
}

}  // namespace bone::adblock
