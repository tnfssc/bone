// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#include "bone/browser/bone_location_bar.h"

#include "url/gurl.h"

namespace bone {

bool LocationBarShowsDomainOnly(const GURL& url) {
  // Web pages only, like upstream's show_domain_only: chrome://, file:,
  // data: and the like keep their full text, since their host says little.
  return url.SchemeIsHTTPOrHTTPS();
}

}  // namespace bone
