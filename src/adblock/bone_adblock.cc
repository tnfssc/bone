// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#include "bone/adblock/bone_adblock.h"

#include <memory>
#include <utility>

#include "bone/adblock/adblock_url_loader_factory.h"
#include "bone/adblock/document_throttle.h"
#include "chrome/browser/content_settings/host_content_settings_map_factory.h"
#include "components/content_settings/core/browser/host_content_settings_map.h"
#include "content/public/browser/navigation_handle.h"
#include "content/public/browser/navigation_throttle_registry.h"
#include "content/public/browser/render_frame_host.h"
#include "content/public/browser/web_contents.h"
#include "net/base/isolation_info.h"
#include "services/network/public/cpp/url_loader_factory_builder.h"

namespace bone::adblock {

void MaybeProxyURLLoaderFactory(
    content::BrowserContext* browser_context,
    content::RenderFrameHost* frame,
    content::ContentBrowserClient::URLLoaderFactoryType type,
    const net::IsolationInfo& isolation_info,
    network::URLLoaderFactoryBuilder& factory_builder) {
  using Type = content::ContentBrowserClient::URLLoaderFactoryType;
  if (!base::FeatureList::IsEnabled(kBoneAdblock)) {
    return;
  }
  // A top-level navigation's own factory carries only the document request,
  // which is never blocked here (Match() allows main_frame; DocumentThrottle
  // handles blocked documents), so it is not proxied: no hop to the engine's
  // sequence on every page load.
  if (type == Type::kNavigation && frame &&
      !frame->GetParentOrOuterDocument()) {
    return;
  }
  switch (type) {
    case Type::kNavigation:
    case Type::kDocumentSubResource:
    case Type::kWorkerMainResource:
    case Type::kWorkerSubResource:
    case Type::kServiceWorkerScript:
    case Type::kServiceWorkerSubResource:
    case Type::kEarlyHints:
      break;
    case Type::kDownload:
    case Type::kPrefetch:
    case Type::kDevTools:
      return;
  }

  FactoryContext context;
  context.is_navigation = type == Type::kNavigation;
  if (isolation_info.top_frame_origin()) {
    context.top_frame_origin = isolation_info.top_frame_origin();
  } else if (frame) {
    context.top_frame_origin =
        frame->GetOutermostMainFrame()->GetLastCommittedOrigin();
  }
  if (context.is_navigation && frame) {
    if (content::RenderFrameHost* parent = frame->GetParentOrOuterDocument()) {
      context.parent_origin = parent->GetLastCommittedOrigin();
    }
  }
  context.settings = base::WrapRefCounted(
      HostContentSettingsMapFactory::GetForProfile(browser_context));

  auto [receiver, target] = factory_builder.Append();
  AdblockURLLoaderFactory::Create(std::move(context), std::move(receiver),
                                  std::move(target));
}

void MaybeAddDocumentThrottle(content::NavigationThrottleRegistry& registry) {
  if (!base::FeatureList::IsEnabled(kBoneAdblock)) {
    return;
  }
  content::NavigationHandle& handle = registry.GetNavigationHandle();
  if (!handle.IsInOutermostMainFrame()) {
    return;
  }
  scoped_refptr<HostContentSettingsMap> settings =
      base::WrapRefCounted(HostContentSettingsMapFactory::GetForProfile(
          handle.GetWebContents()->GetBrowserContext()));
  registry.AddThrottle(
      std::make_unique<DocumentThrottle>(registry, std::move(settings)));
}

}  // namespace bone::adblock
