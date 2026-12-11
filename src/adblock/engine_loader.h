// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#ifndef BONE_ADBLOCK_ENGINE_LOADER_H_
#define BONE_ADBLOCK_ENGINE_LOADER_H_

#include <map>
#include <optional>
#include <string>

#include "base/files/file_path.h"
#include "bone/third_party/brave/adblock_cxx/src/lib.rs.h"

namespace bone::adblock {

// The engines AdblockService keeps.
enum class EngineKind {
  // Every list, all rule types: subresources, frames, cosmetics, scriptlets.
  kMain,
  // The lists marked "documents" (malware, phishing), network rules only:
  // whether a top-level page may load.
  kDocuments,
};

// A downloaded copy that replaces a bundled list: its file and sha256 (hex).
struct ListCopy {
  base::FilePath path;
  std::string sha256;
};
// By list id.
using ListCopies = std::map<std::string, ListCopy>;

// Blocking; any sequence. The engine of `kind` built from the bundled lists,
// with each list in `copies` replaced by that copy. Loaded from the serialized
// engine cache when one exists for exactly these inputs; otherwise built and
// cached. A copy whose file is missing or does not match its sha256 is left
// out (the bundled list is used) and nothing is cached. Main engines also get
// the scriptlet and redirect resources. nullopt when the APK's own data is
// unusable or adblock-rust refuses the lists. While it builds from copies, a
// build marker names them (list_state.h).
std::optional<rust::Box<::adblock::Engine>> LoadEngineFromLists(
    EngineKind kind,
    const ListCopies& copies);

}  // namespace bone::adblock

#endif  // BONE_ADBLOCK_ENGINE_LOADER_H_
