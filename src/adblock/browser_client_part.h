// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#ifndef BONE_ADBLOCK_BROWSER_CLIENT_PART_H_
#define BONE_ADBLOCK_BROWSER_CLIENT_PART_H_

#include "chrome/browser/chrome_content_browser_client_parts.h"

namespace bone::adblock {

// Bone's ad block as a ChromeContentBrowserClient part (Chrome's own
// extension point for per-feature client code). Gives every renderer process
// a mojom::CosmeticFilters bound on the engine sequence. Process-scoped
// rather than frame-scoped: one pipe per renderer, and prerendered pages get
// their answer at once instead of hanging on a deferred frame binder.
class BrowserClientPart : public ChromeContentBrowserClientParts {
 public:
  BrowserClientPart();
  BrowserClientPart(const BrowserClientPart&) = delete;
  BrowserClientPart& operator=(const BrowserClientPart&) = delete;
  ~BrowserClientPart() override;

  // ChromeContentBrowserClientParts:
  void ExposeInterfacesToRenderer(
      service_manager::BinderRegistry* registry,
      blink::AssociatedInterfaceRegistry* associated_registry,
      content::RenderProcessHost* render_process_host) override;
};

}  // namespace bone::adblock

#endif  // BONE_ADBLOCK_BROWSER_CLIENT_PART_H_
