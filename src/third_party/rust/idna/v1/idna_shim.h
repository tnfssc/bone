// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#ifndef BONE_THIRD_PARTY_RUST_IDNA_V1_IDNA_SHIM_H_
#define BONE_THIRD_PARTY_RUST_IDNA_V1_IDNA_SHIM_H_

#include <cstdint>

#include "third_party/rust/cxx/v1/cxx.h"

namespace bone::idna {

// Called from Rust (src/lib.rs). Canonicalizes `domain` (UTF-8) with
// Chromium's host canonicalizer and writes the ASCII result to `out`.
bool domain_to_ascii(rust::Slice<const uint8_t> domain, rust::String& out);

}  // namespace bone::idna

#endif  // BONE_THIRD_PARTY_RUST_IDNA_V1_IDNA_SHIM_H_
