// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#include "bone/adblock/list_preprocessor.h"

#include <cctype>
#include <string>
#include <string_view>
#include <vector>

namespace bone::adblock {

namespace {

// make_lists.py's CONDITIONS: Brave's IF_CONDITIONS plus Bone's choices.
// Keep the two in step.
struct Condition {
  std::string_view name;
  bool value;
};
constexpr Condition kConditions[] = {
    {"ext_ublock", true},
    {"ext_devbuild", false},
    {"env_devbuild", false},
    {"env_chromium", true},
    {"env_edge", false},
    {"env_firefox", false},
    {"env_legacy", false},
    {"env_safari", false},
    {"cap_html_filtering", false},
    {"cap_user_stylesheet", true},
    {"false", false},
    {"ext_abp", false},
    {"adguard", false},
    {"adguard_app_android", false},
    {"adguard_app_ios", false},
    {"adguard_app_mac", false},
    {"adguard_app_windows", false},
    {"adguard_ext_android_cb", false},
    {"adguard_ext_chromium", true},
    {"adguard_ext_edge", false},
    {"adguard_ext_firefox", false},
    {"adguard_ext_opera", true},
    {"adguard_ext_safari", false},
    {"env_mobile", true},
    {"env_mv3", false},
    {"ext_ubol", false},
    {"cap_ipaddress", false},
};

enum State { kKeep, kDrop, kBoth };

// Python's str.isspace() for the ASCII range.
bool IsSpace(char c) {
  return c == ' ' || (c >= '\t' && c <= '\r') || (c >= '\x1c' && c <= '\x1f');
}

std::string_view Strip(std::string_view s) {
  while (!s.empty() && IsSpace(s.front())) {
    s.remove_prefix(1);
  }
  while (!s.empty() && IsSpace(s.back())) {
    s.remove_suffix(1);
  }
  return s;
}

// Calls `f(stripped_line)` for each line; stops early when `f` returns false.
template <typename F>
void ForEachLine(std::string_view text, F f) {
  while (!text.empty()) {
    const size_t end = text.find('\n');
    const std::string_view line =
        end == std::string_view::npos ? text : text.substr(0, end);
    if (!f(Strip(line))) {
      return;
    }
    if (end == std::string_view::npos) {
      return;
    }
    text.remove_prefix(end + 1);
  }
}

const bool* Lookup(std::string_view name) {
  for (const Condition& condition : kConditions) {
    if (condition.name == name) {
      return &condition.value;
    }
  }
  return nullptr;
}

bool StartsWithIgnoreCase(std::string_view s, std::string_view prefix) {
  if (s.size() < prefix.size()) {
    return false;
  }
  for (size_t i = 0; i < prefix.size(); ++i) {
    if (std::tolower(static_cast<unsigned char>(s[i])) != prefix[i]) {
      return false;
    }
  }
  return true;
}

}  // namespace

PreprocessedList PreprocessList(std::string_view raw, bool own_scriptlets) {
  PreprocessedList result;
  std::vector<State> stack;
  int line_number = 0;
  bool failed = false;
  result.text.reserve(raw.size());
  ForEachLine(raw, [&](std::string_view line) {
    ++line_number;
    const State state = stack.empty() ? kKeep : stack.back();
    if (line.starts_with("!#if ")) {
      if (state == kDrop) {
        stack.push_back(kDrop);
        return true;
      }
      std::string_view condition = Strip(line.substr(5));
      const bool negate = condition.starts_with('!');
      while (condition.starts_with('!')) {
        condition.remove_prefix(1);
      }
      const bool* value = Lookup(condition);
      if (!value) {
        stack.push_back(kBoth);
      } else {
        stack.push_back(*value != negate ? kKeep : kDrop);
      }
      return true;
    }
    if (line == "!#else") {
      if (stack.empty()) {
        result.error = "!#else without !#if at line " +
                       std::to_string(line_number);
        failed = true;
        return false;
      }
      const State top = stack.back();
      stack.pop_back();
      const State outer = stack.empty() ? kKeep : stack.back();
      if (outer == kDrop || top == kBoth) {
        stack.push_back(outer == kDrop ? kDrop : kBoth);
      } else {
        stack.push_back(top == kKeep ? kDrop : kKeep);
      }
      return true;
    }
    if (line == "!#endif") {
      if (stack.empty()) {
        result.error = "!#endif without !#if at line " +
                       std::to_string(line_number);
        failed = true;
        return false;
      }
      stack.pop_back();
      return true;
    }
    if (state == kDrop) {
      return true;
    }
    if (line.empty() || line.starts_with('!') ||
        line.starts_with("[Adblock")) {
      return true;
    }
    if (!own_scriptlets && line.find("+js(brave-") != std::string_view::npos) {
      return true;
    }
    result.text.append(line);
    result.text.push_back('\n');
    ++result.rules;
    return true;
  });
  if (failed) {
    result.text.clear();
    result.rules = 0;
    return result;
  }
  if (!stack.empty()) {
    result.error = "unterminated !#if";
    result.text.clear();
    result.rules = 0;
    return result;
  }
  result.ok = true;
  return result;
}

int ExpiresHours(std::string_view raw) {
  int hours = 0;
  int lines = 0;
  ForEachLine(raw, [&](std::string_view line) {
    if (++lines > 50) {
      return false;
    }
    if (line.empty()) {
      return true;
    }
    if (!line.starts_with('!') && !line.starts_with('[')) {
      return false;
    }
    // `! Expires: 4 days (update frequency)`
    std::string_view rest = Strip(line.substr(1));
    if (!StartsWithIgnoreCase(rest, "expires")) {
      return true;
    }
    rest = Strip(rest.substr(7));
    if (!rest.starts_with(':')) {
      return true;
    }
    rest = Strip(rest.substr(1));
    int n = 0;
    size_t digits = 0;
    while (digits < rest.size() && digits < 6 &&
           std::isdigit(static_cast<unsigned char>(rest[digits]))) {
      n = n * 10 + (rest[digits] - '0');
      ++digits;
    }
    if (digits == 0) {
      return true;
    }
    rest = Strip(rest.substr(digits));
    if (StartsWithIgnoreCase(rest, "h")) {
      hours = n;
    } else if (StartsWithIgnoreCase(rest, "d")) {
      hours = n * 24;
    } else {
      return true;
    }
    return false;
  });
  return hours;
}

bool LooksLikeFilterList(std::string_view raw) {
  // A UTF-8 byte order mark is allowed before the header.
  if (raw.starts_with("\xEF\xBB\xBF")) {
    raw.remove_prefix(3);
  }
  bool looks = false;
  ForEachLine(raw, [&](std::string_view line) {
    if (line.empty()) {
      return true;
    }
    looks = line.starts_with('!') || line.starts_with("[Adblock") ||
            line.starts_with("[uBlock");
    return false;
  });
  return looks;
}

}  // namespace bone::adblock
