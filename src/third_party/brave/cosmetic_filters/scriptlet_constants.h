// Copyright (c) 2026 The Brave Authors. All rights reserved.
// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this file,
// You can obtain one at https://mozilla.org/MPL/2.0/.

// Lifted from brave-core components/cosmetic_filters/common/scriptlet_constants.h
// @ 63e2f70a1f557fc7afde0e77f793bcfef5385223; Bone changes: include guard.

#ifndef BONE_THIRD_PARTY_BRAVE_COSMETIC_FILTERS_SCRIPTLET_CONSTANTS_H_
#define BONE_THIRD_PARTY_BRAVE_COSMETIC_FILTERS_SCRIPTLET_CONSTANTS_H_

#include <string>

namespace cosmetic_filters {

// Builds the globals block that is prepended to injected scriptlets on all
// platforms. It defines:
//   - `scriptletGlobals`, a `Map` wrapped in a `Proxy` that some of uBlock
//     Origin's scriptlet resources rely on.
//   - `deAmpEnabled`, used by the de-amp scriptlet resource.
//
// `is_de_amp_enabled` toggles de-amping. `can_debug` enables uBlock Origin's
// scriptlet debug logging and is only set on non-iOS platforms.
std::string GetScriptletGlobalsScript(bool is_de_amp_enabled, bool can_debug);

}  // namespace cosmetic_filters

#endif  // BONE_THIRD_PARTY_BRAVE_COSMETIC_FILTERS_SCRIPTLET_CONSTANTS_H_
