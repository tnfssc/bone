// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#include "bone/adblock/renderer/cosmetic_filter_agent.h"

#include <utility>

#include "base/functional/bind.h"
#include "base/logging.h"
#include "base/no_destructor.h"
#include "base/strings/strcat.h"
#include "base/timer/elapsed_timer.h"
#include "bone/adblock/renderer/cosmetic_script.h"
#include "content/public/renderer/render_frame.h"
#include "content/public/renderer/render_thread.h"
#include "gin/converter.h"
#include "gin/function_template.h"
#include "mojo/public/cpp/bindings/remote.h"
#include "third_party/blink/public/platform/scheduler/web_agent_group_scheduler.h"
#include "third_party/blink/public/platform/web_isolated_world_info.h"
#include "third_party/blink/public/platform/web_security_origin.h"
#include "third_party/blink/public/platform/web_string.h"
#include "third_party/blink/public/platform/web_url.h"
#include "third_party/blink/public/web/web_css_origin.h"
#include "third_party/blink/public/web/web_document.h"
#include "third_party/blink/public/web/web_document_loader.h"
#include "third_party/blink/public/web/web_local_frame.h"
#include "third_party/blink/public/web/web_script_source.h"
#include "url/gurl.h"
#include "url/origin.h"
#include "v8/include/v8-context.h"
#include "v8/include/v8-function.h"
#include "v8/include/v8-object.h"

namespace bone::adblock {

namespace {

// Bone's isolated world for content_cosmetic.js. The highest id embedders may
// use (blink's kEmbedderWorldIdLimit is 1 << 29): far from Chrome's own ids
// (chrome/common/chrome_isolated_world_ids.h) and the extension range above
// them, without patching that widely included header.
constexpr int32_t kIsolatedWorldId = (1 << 29) - 1;

void EnsureIsolatedWorld() {
  static bool initialized = false;
  if (initialized) {
    return;
  }
  initialized = true;
  blink::WebIsolatedWorldInfo info;
  info.security_origin =
      blink::WebSecurityOrigin::Create(GURL("chrome://bone-adblock/"));
  // No CSP of its own, so the page's does not apply to the world either.
  info.content_security_policy = blink::WebString::FromUtf8("");
  info.human_readable_name = blink::WebString::FromUtf8("Bone ad block");
  blink::SetIsolatedWorldInfo(kIsolatedWorldId, info);
}

// One pipe per renderer process (the browser binds it process-wide), used
// from the main thread only.
mojom::CosmeticFilters* CosmeticFilters() {
  static base::NoDestructor<mojo::Remote<mojom::CosmeticFilters>> remote;
  if (!remote->is_bound()) {
    content::RenderThread::Get()->BindHostReceiver(
        remote->BindNewPipeAndPassReceiver());
    remote->reset_on_disconnect();
  }
  return remote->get();
}

// The site an origin belongs to, as a URL. An opaque origin (a sandboxed
// frame or document, a data: frame) has none of its own; it belongs to the
// origin that created it, its precursor, as on the network side
// (AdblockURLLoaderFactory::Match).
GURL OriginUrl(const url::Origin& origin) {
  return origin.GetTupleOrPrecursorTupleIfOpaque().GetURL();
}

// The URL whose rules apply to a document: its own for http(s) documents,
// otherwise (about:blank, about:srcdoc, data:, blob:, ...) the origin it
// inherits or was created by.
GURL RulesUrl(const GURL& document_url, blink::WebLocalFrame* frame) {
  if (document_url.SchemeIsHTTPOrHTTPS()) {
    return document_url;
  }
  if (document_url.SchemeIsBlob() || document_url.SchemeIsFileSystem()) {
    return OriginUrl(url::Origin::Create(document_url));
  }
  return OriginUrl(url::Origin(frame->GetSecurityOrigin()));
}

// Most class and id names sent to the browser in one query; the rest wait
// for the next.
constexpr size_t kMaxNamesPerQuery = 1000;
// Most names waiting in the renderer; a page that keeps minting new ones
// beyond this is not followed further until the next document.
constexpr size_t kMaxQueuedNames = 10000;

}  // namespace

CosmeticFilterAgent::CosmeticFilterAgent(content::RenderFrame* render_frame)
    : content::RenderFrameObserver(render_frame),
      content::RenderFrameObserverTracker<CosmeticFilterAgent>(render_frame) {}

CosmeticFilterAgent::~CosmeticFilterAgent() = default;

void CosmeticFilterAgent::OnDestruct() {
  delete this;
}

void CosmeticFilterAgent::ReadyToCommitNavigation(
    blink::WebDocumentLoader* document_loader) {
  weak_factory_.InvalidateWeakPtrs();
  pending_.reset();
  exceptions_.clear();
  query_in_flight_ = false;
  queued_classes_.clear();
  queued_ids_.clear();
  queries_ = 0;

  blink::WebLocalFrame* frame = render_frame()->GetWebFrame();
  const GURL url = RulesUrl(GURL(document_loader->GetUrl()), frame);
  if (!url.SchemeIsHTTPOrHTTPS()) {
    return;
  }
  // The top-level site, for the per-site switch. Before this commit a main
  // frame's origin is still the previous document's, so use the URL.
  const GURL top_frame_url =
      render_frame()->IsMainFrame()
          ? url
          : OriginUrl(url::Origin(frame->Top()->GetSecurityOrigin()));

  base::ElapsedTimer timer;
  mojom::CosmeticResourcesPtr resources;
  if (!CosmeticFilters()->GetResources(url, top_frame_url, &resources)) {
    return;
  }
  VLOG(1) << "Bone adblock: resources for " << url.host() << " in "
          << timer.Elapsed().InMicroseconds() << " us"
          << (resources ? "" : " (off)");
  pending_ = std::move(resources);
}

void CosmeticFilterAgent::RunScriptsAtDocumentStart() {
  if (!pending_) {
    return;
  }
  mojom::CosmeticResourcesPtr resources = std::move(pending_);
  blink::WebLocalFrame* frame = render_frame()->GetWebFrame();
  base::ElapsedTimer timer;
  base::WeakPtr<CosmeticFilterAgent> self = weak_factory_.GetWeakPtr();
  const std::string host(GURL(frame->GetDocument().Url()).host());

  // Scriptlets first, in the main world, before any page script. Running
  // them from here rather than through an inline <script> keeps them out of
  // the DOM and out of reach of the page's CSP and Trusted Types.
  if (!resources->scriptlets.empty()) {
    frame->ExecuteScript(blink::WebScriptSource(
        blink::WebString::FromUtf8(resources->scriptlets)));
    if (!self) {
      return;
    }
  }
  const base::TimeDelta scriptlets_time = timer.Elapsed();

  if (!resources->stylesheet.empty()) {
    frame->GetDocument().InsertStyleSheet(
        blink::WebString::FromUtf8(resources->stylesheet), nullptr,
        blink::WebCssOrigin::kUser);
  }
  const base::TimeDelta css_time = timer.Elapsed() - scriptlets_time;

  exceptions_ = std::move(resources->exceptions);
  if (!resources->generichide || !resources->procedural_filters.empty()) {
    EnsureIsolatedWorld();
    const std::string script = base::StrCat(
        {"(", kCosmeticScript, ")({generichide:",
         resources->generichide ? "true" : "false", ",procedural:",
         resources->procedural_filters.empty() ? "null"
                                               : resources->procedural_filters,
         "});"});
    frame->ExecuteScriptInIsolatedWorld(
        kIsolatedWorldId,
        blink::WebScriptSource(blink::WebString::FromUtf8(script)),
        blink::BackForwardCacheAware::kAllow);
    if (!self) {
      return;
    }
  }
  VLOG(1) << "Bone adblock: document start for " << host << ": "
          << resources->scriptlets.size() << " bytes scriptlets in "
          << scriptlets_time.InMicroseconds() << " us, "
          << resources->stylesheet.size() << " bytes css in "
          << css_time.InMicroseconds() << " us, total "
          << timer.Elapsed().InMicroseconds() << " us";
}

void CosmeticFilterAgent::DidCreateScriptContext(v8::Local<v8::Context> context,
                                                 int32_t world_id) {
  if (world_id != kIsolatedWorldId) {
    return;
  }
  v8::Isolate* isolate =
      render_frame()->GetWebFrame()->GetAgentGroupScheduler()->Isolate();
  v8::HandleScope handle_scope(isolate);
  v8::Context::Scope context_scope(context);
  v8::Local<v8::Object> bridge = v8::Object::New(isolate);
  auto add = [&](const char* name, auto callback) {
    bridge
        ->Set(context, gin::StringToSymbol(isolate, name),
              gin::CreateFunctionTemplate(isolate, std::move(callback))
                  ->GetFunction(context)
                  .ToLocalChecked())
        .Check();
  };
  add("queryClassIds", base::BindRepeating(&CosmeticFilterAgent::QueryClassIds,
                                           weak_factory_.GetWeakPtr()));
  add("injectStylesheet",
      base::BindRepeating(&CosmeticFilterAgent::InjectStylesheet,
                          weak_factory_.GetWeakPtr()));
  context->Global()
      ->Set(context, gin::StringToSymbol(isolate, "bone_cf"), bridge)
      .Check();
}

void CosmeticFilterAgent::QueryClassIds(const std::vector<std::string>& classes,
                                        const std::vector<std::string>& ids) {
  auto append = [](std::vector<std::string>& queue,
                   const std::vector<std::string>& names) {
    for (const std::string& name : names) {
      if (queue.size() >= kMaxQueuedNames) {
        return;
      }
      queue.push_back(name);
    }
  };
  append(queued_classes_, classes);
  append(queued_ids_, ids);
  if (!query_in_flight_) {
    SendClassIdQuery();
  }
}

void CosmeticFilterAgent::InjectStylesheet(const std::string& css) {
  render_frame()->GetWebFrame()->GetDocument().InsertStyleSheet(
      blink::WebString::FromUtf8(css), nullptr, blink::WebCssOrigin::kUser);
}

void CosmeticFilterAgent::SendClassIdQuery() {
  if (queued_classes_.empty() && queued_ids_.empty()) {
    return;
  }
  query_in_flight_ = true;
  ++queries_;
  // At most kMaxNamesPerQuery of each; the rest go once this one is answered.
  auto take = [](std::vector<std::string>& queue) {
    if (queue.size() <= kMaxNamesPerQuery) {
      return std::exchange(queue, {});
    }
    std::vector<std::string> batch(
        std::make_move_iterator(queue.begin()),
        std::make_move_iterator(queue.begin() + kMaxNamesPerQuery));
    queue.erase(queue.begin(), queue.begin() + kMaxNamesPerQuery);
    return batch;
  };
  CosmeticFilters()->HiddenClassIdSelectors(
      take(queued_classes_), take(queued_ids_),
      exceptions_,
      base::BindOnce(&CosmeticFilterAgent::OnHiddenClassIdSelectors,
                     weak_factory_.GetWeakPtr()));
}

void CosmeticFilterAgent::OnHiddenClassIdSelectors(const std::string& css) {
  query_in_flight_ = false;
  if (!css.empty()) {
    InjectStylesheet(css);
  }
  VLOG(2) << "Bone adblock: class/id query " << queries_ << ": " << css.size()
          << " bytes css";
  SendClassIdQuery();
}

}  // namespace bone::adblock
