// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#include "bone/adblock/browser_client_part.h"

#include "base/functional/bind.h"
#include "bone/adblock/adblock_features.h"
#include "bone/adblock/adblock_service.h"
#include "bone/adblock/bone_adblock.h"
#include "bone/adblock/cosmetic_filters_host.h"
#include "chrome/browser/content_settings/host_content_settings_map_factory.h"
#include "components/content_settings/core/browser/host_content_settings_map.h"
#include "content/public/browser/render_process_host.h"
#include "services/service_manager/public/cpp/binder_registry.h"

namespace bone::adblock {

std::unique_ptr<ChromeContentBrowserClientParts> CreateBrowserClientPart() {
  return std::make_unique<BrowserClientPart>();
}

BrowserClientPart::BrowserClientPart() = default;
BrowserClientPart::~BrowserClientPart() = default;

void BrowserClientPart::ExposeInterfacesToRenderer(
    service_manager::BinderRegistry* registry,
    blink::AssociatedInterfaceRegistry* associated_registry,
    content::RenderProcessHost* render_process_host) {
  if (!CosmeticFilteringEnabled()) {
    return;
  }
  scoped_refptr<HostContentSettingsMap> settings =
      base::WrapRefCounted(HostContentSettingsMapFactory::GetForProfile(
          render_process_host->GetBrowserContext()));
  registry->AddInterface<mojom::CosmeticFilters>(
      base::BindRepeating(&CosmeticFiltersHost::Bind, std::move(settings)),
      AdblockService::Get().task_runner());
}

}  // namespace bone::adblock
