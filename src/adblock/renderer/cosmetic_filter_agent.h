// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#ifndef BONE_ADBLOCK_RENDERER_COSMETIC_FILTER_AGENT_H_
#define BONE_ADBLOCK_RENDERER_COSMETIC_FILTER_AGENT_H_

#include <string>
#include <vector>

#include "base/memory/weak_ptr.h"
#include "bone/adblock/common/cosmetic_filters.mojom.h"
#include "content/public/renderer/render_frame_observer.h"
#include "content/public/renderer/render_frame_observer_tracker.h"
#include "v8/include/v8-forward.h"

namespace bone::adblock {

// Applies cosmetic filters and scriptlets to one frame's documents (Brave's
// cosmetic_filters design, uBO semantics):
//   - ReadyToCommitNavigation: one sync call to the browser for the
//     document's resources, so they are at hand at document start;
//   - RunScriptsAtDocumentStart (document element created, before any page
//     script): scriptlets run in the page's main world, hide rules go in as a
//     user stylesheet (beats the page's `!important`), and content_cosmetic.js
//     starts in an isolated world to hide generic class/id matches and run
//     procedural filters as the DOM grows.
class CosmeticFilterAgent
    : public content::RenderFrameObserver,
      public content::RenderFrameObserverTracker<CosmeticFilterAgent> {
 public:
  explicit CosmeticFilterAgent(content::RenderFrame* render_frame);
  CosmeticFilterAgent(const CosmeticFilterAgent&) = delete;
  CosmeticFilterAgent& operator=(const CosmeticFilterAgent&) = delete;

  // Applies the resources fetched for the committed document. May delete
  // the frame (and this) through page script.
  void RunScriptsAtDocumentStart();

  // content::RenderFrameObserver:
  void ReadyToCommitNavigation(
      blink::WebDocumentLoader* document_loader) override;
  void DidCreateScriptContext(v8::Local<v8::Context> context,
                              int32_t world_id) override;
  void OnDestruct() override;

 private:
  ~CosmeticFilterAgent() override;

  // Called by content_cosmetic.js (bone_cf.*).
  void QueryClassIds(const std::vector<std::string>& classes,
                     const std::vector<std::string>& ids);
  void InjectStylesheet(const std::string& css);

  void SendClassIdQuery();
  void OnHiddenClassIdSelectors(const std::string& css);

  // Fetched for the committing document, applied at its document start.
  mojom::CosmeticResourcesPtr pending_;

  // State of the current document.
  std::vector<std::string> exceptions_;
  bool query_in_flight_ = false;
  std::vector<std::string> queued_classes_;
  std::vector<std::string> queued_ids_;
  int queries_ = 0;

  // Invalidated on every navigation, so late answers for an old document are
  // dropped.
  base::WeakPtrFactory<CosmeticFilterAgent> weak_factory_{this};
};

}  // namespace bone::adblock

#endif  // BONE_ADBLOCK_RENDERER_COSMETIC_FILTER_AGENT_H_
