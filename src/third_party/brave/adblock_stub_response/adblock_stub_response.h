// Copyright (c) 2019 The Brave Authors. All rights reserved.
// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this file,
// You can obtain one at https://mozilla.org/MPL/2.0/.

// Lifted from brave-core
// components/brave_shields/content/browser/adblock_stub_response.h
// @ 63e2f70a1f557fc7afde0e77f793bcfef5385223; Bone changes: include guard and
// include paths.

#ifndef BONE_THIRD_PARTY_BRAVE_ADBLOCK_STUB_RESPONSE_ADBLOCK_STUB_RESPONSE_H_
#define BONE_THIRD_PARTY_BRAVE_ADBLOCK_STUB_RESPONSE_ADBLOCK_STUB_RESPONSE_H_

#include <optional>
#include <string>

#include "services/network/public/mojom/url_response_head.mojom-forward.h"

namespace network {
struct ResourceRequest;
}  // namespace network

namespace brave_shields {

// Intercepts certain requests and blocks them by silently returning 200 OK
// and not allowing them to hit the network.
void MakeStubResponse(const std::optional<std::string>& data_url,
                      const network::ResourceRequest& request,
                      network::mojom::URLResponseHeadPtr* response,
                      std::string* data);

}  // namespace brave_shields

#endif  // BONE_THIRD_PARTY_BRAVE_ADBLOCK_STUB_RESPONSE_ADBLOCK_STUB_RESPONSE_H_
