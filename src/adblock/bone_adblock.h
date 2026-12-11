// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#ifndef BONE_ADBLOCK_BONE_ADBLOCK_H_
#define BONE_ADBLOCK_BONE_ADBLOCK_H_

#include <memory>

#include "bone/adblock/adblock_features.h"
#include "content/public/browser/content_browser_client.h"

class ChromeContentBrowserClientParts;

namespace content {
class BrowserContext;
class NavigationThrottleRegistry;
class RenderFrameHost;
}  // namespace content

namespace net {
class IsolationInfo;
}

namespace network {
class URLLoaderFactoryBuilder;
}

namespace bone::adblock {

// Called first in ChromeContentBrowserClient::WillCreateURLLoaderFactory (one
// upstream line). Puts AdblockURLLoaderFactory in front of the factory being
// built, for documents, workers, service workers and sub-frame navigations.
void MaybeProxyURLLoaderFactory(
    content::BrowserContext* browser_context,
    content::RenderFrameHost* frame,
    content::ContentBrowserClient::URLLoaderFactoryType type,
    const net::IsolationInfo& isolation_info,
    network::URLLoaderFactoryBuilder& factory_builder);

// Called from CreateAndAddChromeThrottlesForNavigation (one upstream line):
// adds DocumentThrottle to outermost main-frame navigations, which keeps
// pages on the malware and phishing lists from loading.
void MaybeAddDocumentThrottle(content::NavigationThrottleRegistry& registry);

// Called once from ChromeContentBrowserClient's constructor (one upstream
// line): the part that exposes mojom::CosmeticFilters to renderers.
std::unique_ptr<ChromeContentBrowserClientParts> CreateBrowserClientPart();

}  // namespace bone::adblock

#endif  // BONE_ADBLOCK_BONE_ADBLOCK_H_
