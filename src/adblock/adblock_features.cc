// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#include "bone/adblock/adblock_features.h"

#include "url/gurl.h"

namespace bone::adblock {

BASE_FEATURE(kBoneAdblock, base::FEATURE_ENABLED_BY_DEFAULT);
BASE_FEATURE(kBoneCosmeticFiltering, base::FEATURE_ENABLED_BY_DEFAULT);
BASE_FEATURE(kBoneAdblockListUpdates, base::FEATURE_ENABLED_BY_DEFAULT);

bool CosmeticFilteringEnabled() {
  return base::FeatureList::IsEnabled(kBoneAdblock) &&
         base::FeatureList::IsEnabled(kBoneCosmeticFiltering);
}

bool ShowsAdsSwitch(const GURL& url) {
  return base::FeatureList::IsEnabled(kBoneAdblock) &&
         url.SchemeIsHTTPOrHTTPS();
}

}  // namespace bone::adblock
