// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#ifndef BONE_ADBLOCK_ADBLOCK_FEATURES_H_
#define BONE_ADBLOCK_ADBLOCK_FEATURES_H_

#include "base/feature_list.h"

class GURL;

namespace bone::adblock {

// Kill switch for Bone's ad and tracker blocking (on by default).
BASE_DECLARE_FEATURE(kBoneAdblock);

// Cosmetic filtering and scriptlets (on by default; needs kBoneAdblock).
// Off leaves network blocking only, for bisecting page breakage and for
// measuring what the cosmetic side costs.
BASE_DECLARE_FEATURE(kBoneCosmeticFiltering);

// Fetching newer copies of the bundled filter lists from their own URLs (on
// by default; needs kBoneAdblock). Off keeps the lists the APK shipped with
// and any copies downloaded earlier.
BASE_DECLARE_FEATURE(kBoneAdblockListUpdates);

// Whether frames get cosmetic filtering and scriptlets at all.
bool CosmeticFilteringEnabled();

// Whether Page info offers its "Ads" switch (ContentSettingsType::ADS) for
// `url`: on every web page Bone filters. Called from
// ChromePageInfoDelegate::IsSubresourceFilterActivated, which upstream only
// answers yes for sites Chrome's own Safe Browsing ad filter activated on.
bool ShowsAdsSwitch(const GURL& url);

}  // namespace bone::adblock

#endif  // BONE_ADBLOCK_ADBLOCK_FEATURES_H_
