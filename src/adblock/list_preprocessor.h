// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#ifndef BONE_ADBLOCK_LIST_PREPROCESSOR_H_
#define BONE_ADBLOCK_LIST_PREPROCESSOR_H_

#include <string>
#include <string_view>

// Plain C++ (no //base) so it can be checked on the host against
// data/make_lists.py, which does the same to the bundled lists at build time.

namespace bone::adblock {

struct PreprocessedList {
  // False when the `!#if`/`!#else`/`!#endif` nesting is broken; `error` says
  // where. A list that fails here is never used.
  bool ok = false;
  std::string error;
  // Rule lines, each ending in '\n': `!#if` blocks evaluated with Bone's
  // conditions, `!#include`, comments, blank lines and (unless
  // `own_scriptlets`) `+js(brave-*)` rules dropped.
  std::string text;
  int rules = 0;
};

// Exactly what make_lists.py does to one list (see `preprocess` there).
PreprocessedList PreprocessList(std::string_view raw, bool own_scriptlets);

// The list's own `! Expires: <n> hours|days` in hours, from its header (the
// comment lines before the first rule); 0 when it has none.
int ExpiresHours(std::string_view raw);

// Whether `raw` starts like a filter list: its first non-blank line is a
// `!` comment or an `[Adblock ...]` header. An HTML error page, JSON or a
// captive portal's text does not.
bool LooksLikeFilterList(std::string_view raw);

}  // namespace bone::adblock

#endif  // BONE_ADBLOCK_LIST_PREPROCESSOR_H_
