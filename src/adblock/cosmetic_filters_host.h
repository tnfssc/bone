// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#ifndef BONE_ADBLOCK_COSMETIC_FILTERS_HOST_H_
#define BONE_ADBLOCK_COSMETIC_FILTERS_HOST_H_

#include <string>
#include <vector>

#include "base/memory/scoped_refptr.h"
#include "base/sequence_checker.h"
#include "bone/adblock/common/cosmetic_filters.mojom.h"
#include "mojo/public/cpp/bindings/pending_receiver.h"

class HostContentSettingsMap;
class GURL;

namespace bone::adblock {

// Browser side of mojom::CosmeticFilters, one per renderer process. Bound and
// run on AdblockService's engine sequence, like the URLLoaderFactory proxy:
// the renderer's calls reach the engine without passing through the UI or IO
// thread.
class CosmeticFiltersHost : public mojom::CosmeticFilters {
 public:
  // Engine sequence. Self-owned: lives as long as the renderer's pipe.
  static void Bind(scoped_refptr<HostContentSettingsMap> settings,
                   mojo::PendingReceiver<mojom::CosmeticFilters> receiver);

  explicit CosmeticFiltersHost(scoped_refptr<HostContentSettingsMap> settings);
  CosmeticFiltersHost(const CosmeticFiltersHost&) = delete;
  CosmeticFiltersHost& operator=(const CosmeticFiltersHost&) = delete;
  ~CosmeticFiltersHost() override;

  // mojom::CosmeticFilters:
  void GetResources(const GURL& url,
                    const GURL& top_frame_url,
                    GetResourcesCallback callback) override;
  void HiddenClassIdSelectors(const std::vector<std::string>& classes,
                              const std::vector<std::string>& ids,
                              const std::vector<std::string>& exceptions,
                              HiddenClassIdSelectorsCallback callback) override;

 private:
  // Whether ads are allowed for the top-level site (or, with no web site to
  // look up, globally): Bone's ad blocking is then off.
  bool AdsAllowed(const GURL& top_frame_url) const;

  // The per-site switch (ContentSettingsType::ADS) for the profile of the
  // renderer this host serves; null in tests.
  const scoped_refptr<HostContentSettingsMap> settings_;

  SEQUENCE_CHECKER(sequence_checker_);
};

}  // namespace bone::adblock

#endif  // BONE_ADBLOCK_COSMETIC_FILTERS_HOST_H_
