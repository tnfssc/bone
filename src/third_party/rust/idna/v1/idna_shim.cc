// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#include "bone/third_party/rust/idna/v1/idna_shim.h"

#include <string_view>

#include "base/compiler_specific.h"
#include "base/containers/span.h"
#include "base/strings/string_view_util.h"
#include "url/url_canon.h"
#include "url/url_canon_stdstring.h"

namespace bone::idna {

bool domain_to_ascii(rust::Slice<const uint8_t> domain, rust::String& out) {
  // SAFETY: rust::Slice guarantees `size()` valid bytes at `data()`.
  std::string_view host = base::as_string_view(
      UNSAFE_BUFFERS(base::span(domain.data(), domain.size())));
  std::string canonical;
  url::StdStringCanonOutput output(&canonical);
  url::CanonHostInfo info;
  url::CanonicalizeHostVerbose(host, url::Component(0, host.size()), &output,
                               &info);
  output.Complete();
  if (info.family == url::CanonHostInfo::BROKEN) {
    return false;
  }
  out = rust::String(canonical);
  return true;
}

}  // namespace bone::idna
