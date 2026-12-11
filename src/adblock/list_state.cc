// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#include "bone/adblock/list_state.h"

#include <algorithm>
#include <string>
#include <utility>

#include "base/files/file_util.h"
#include "base/files/important_file_writer.h"
#include "base/json/json_reader.h"
#include "base/json/json_writer.h"
#include "base/json/values_util.h"
#include "base/path_service.h"
#include "base/strings/strcat.h"
#include "base/strings/string_util.h"
#include "base/values.h"
#include "bone/adblock/data/list_catalog.h"
#include "chrome/common/chrome_paths.h"

namespace bone::adblock {

namespace {

constexpr char kDirName[] = "bone_adblock_lists";
constexpr char kStateFile[] = "state.json";
constexpr char kBuildMarkerFile[] = "building.json";
constexpr int kStateVersion = 1;
// state.json is a few KB; anything far bigger is not ours.
constexpr size_t kMaxStateBytes = 1 << 20;
constexpr size_t kMaxValidatorBytes = 256;

std::string GetString(const base::DictValue& dict, std::string_view key) {
  const std::string* value = dict.FindString(key);
  return value ? *value : std::string();
}

base::Time GetTime(const base::DictValue& dict, std::string_view key) {
  return base::ValueToTime(dict.Find(key)).value_or(base::Time());
}

int GetCount(const base::DictValue& dict, std::string_view key, int max) {
  return std::clamp(dict.FindInt(key).value_or(0), 0, max);
}

bool IsSha256(std::string_view hex) {
  return hex.size() == 64 && std::ranges::all_of(hex, [](char c) {
           return base::IsAsciiDigit(c) || (c >= 'a' && c <= 'f');
         });
}

std::optional<base::DictValue> ReadJsonDict(const base::FilePath& path) {
  std::string json;
  if (!base::ReadFileToStringWithMaxSize(path, &json, kMaxStateBytes)) {
    return std::nullopt;
  }
  return base::JSONReader::ReadDict(json, base::JSON_PARSE_CHROMIUM_EXTENSIONS);
}

bool WriteJson(const base::FilePath& dir,
               const char* name,
               const base::DictValue& root) {
  std::optional<std::string> json =
      base::WriteJsonWithOptions(root, base::JSONWriter::OPTIONS_PRETTY_PRINT);
  return json && base::CreateDirectory(dir) &&
         base::ImportantFileWriter::WriteFileAtomically(dir.AppendASCII(name),
                                                        *json);
}

}  // namespace

ListState::ListState() = default;
ListState::ListState(const ListState&) = default;
ListState& ListState::operator=(const ListState&) = default;
ListState::~ListState() = default;

std::optional<base::FilePath> ListsDir() {
  base::FilePath user_data;
  if (!base::PathService::Get(chrome::DIR_USER_DATA, &user_data)) {
    return std::nullopt;
  }
  return user_data.AppendASCII(kDirName);
}

base::Time BundledTime() {
  return base::Time::UnixEpoch() + base::Seconds(kBundledListsTime);
}

bool Updatable(const BundledList& list) {
  return *list.update_urls != '\0';
}

std::string CopyFileName(std::string_view id, std::string_view sha256) {
  return base::StrCat({id, "-", sha256.substr(0, 16), ".txt"});
}

bool UsesCopy(const BundledList& list, const ListState& state) {
  return Updatable(list) && !state.file.empty() &&
         state.fetched >= BundledTime();
}

std::string SafeValidator(std::string_view value) {
  if (value.size() > kMaxValidatorBytes ||
      !std::ranges::all_of(value, [](char c) { return c >= 0x20 && c < 0x7f; })) {
    return std::string();
  }
  return std::string(value);
}

ListStates ReadListStates(const base::FilePath& dir) {
  ListStates states;
  std::optional<base::DictValue> root =
      ReadJsonDict(dir.AppendASCII(kStateFile));
  if (!root || root->FindInt("version") != kStateVersion) {
    return states;
  }
  const base::DictValue* lists = root->FindDict("lists");
  if (!lists) {
    return states;
  }
  for (const auto [id, value] : *lists) {
    const base::DictValue* dict = value.GetIfDict();
    if (!dict || !FindBundledList(id)) {
      continue;
    }
    ListState state;
    state.file = GetString(*dict, "file");
    state.sha256 = GetString(*dict, "sha256");
    // A copy is only ever the file its own name says, in the lists directory.
    if (!IsSha256(state.sha256) ||
        state.file != CopyFileName(id, state.sha256)) {
      state.file.clear();
      state.sha256.clear();
    }
    state.fetched = GetTime(*dict, "fetched");
    state.rules = GetCount(*dict, "rules", 10'000'000);
    state.expires_hours = GetCount(*dict, "expires_hours", 10'000'000);
    state.url = GetString(*dict, "url");
    // Sent back as request headers, which CHECK their values.
    state.etag = SafeValidator(GetString(*dict, "etag"));
    state.last_modified = SafeValidator(GetString(*dict, "last_modified"));
    state.checked = GetTime(*dict, "checked");
    state.next = GetTime(*dict, "next");
    state.failures = GetCount(*dict, "failures", kMaxFailures);
    state.last_error = GetString(*dict, "last_error");
    state.rejected_sha256 = GetString(*dict, "rejected_sha256");
    if (!IsSha256(state.rejected_sha256)) {
      state.rejected_sha256.clear();
    }
    states.emplace(id, std::move(state));
  }
  return states;
}

bool WriteListStates(const base::FilePath& dir, const ListStates& states) {
  base::DictValue lists;
  for (const auto& [id, state] : states) {
    base::DictValue dict;
    if (!state.file.empty()) {
      dict.Set("file", state.file);
      dict.Set("sha256", state.sha256);
    }
    dict.Set("fetched", base::TimeToValue(state.fetched));
    dict.Set("rules", state.rules);
    dict.Set("expires_hours", state.expires_hours);
    if (!state.url.empty()) {
      dict.Set("url", state.url);
    }
    if (!state.etag.empty()) {
      dict.Set("etag", state.etag);
    }
    if (!state.last_modified.empty()) {
      dict.Set("last_modified", state.last_modified);
    }
    dict.Set("checked", base::TimeToValue(state.checked));
    dict.Set("next", base::TimeToValue(state.next));
    dict.Set("failures", state.failures);
    if (!state.last_error.empty()) {
      dict.Set("last_error", state.last_error);
    }
    if (!state.rejected_sha256.empty()) {
      dict.Set("rejected_sha256", state.rejected_sha256);
    }
    lists.Set(id, std::move(dict));
  }
  base::DictValue root;
  root.Set("version", kStateVersion);
  root.Set("lists", std::move(lists));
  return WriteJson(dir, kStateFile, root);
}

void WriteBuildMarker(const base::FilePath& dir, const BuildMarker& marker) {
  base::DictValue root;
  for (const auto& [id, sha256] : marker) {
    root.Set(id, sha256);
  }
  WriteJson(dir, kBuildMarkerFile, root);
}

std::optional<BuildMarker> ReadBuildMarker(const base::FilePath& dir) {
  const base::FilePath path = dir.AppendASCII(kBuildMarkerFile);
  if (!base::PathExists(path)) {
    return std::nullopt;
  }
  // A marker that cannot be read still says a build never returned.
  BuildMarker marker;
  if (std::optional<base::DictValue> root = ReadJsonDict(path)) {
    for (const auto [id, value] : *root) {
      if (value.is_string() && IsSha256(value.GetString())) {
        marker[id] = value.GetString();
      }
    }
  }
  return marker;
}

void DeleteBuildMarker(const base::FilePath& dir) {
  base::DeleteFile(dir.AppendASCII(kBuildMarkerFile));
}

bool RejectUnfinishedBuild(const BuildMarker& marker, ListStates& states) {
  auto in_use = [&](const std::string& id, const std::string& sha256) {
    auto it = states.find(id);
    return it != states.end() && !it->second.file.empty() &&
           it->second.sha256 == sha256;
  };
  const bool all_in_use = std::ranges::all_of(
      marker, [&](const auto& entry) { return in_use(entry.first, entry.second); });
  bool changed = false;
  for (const auto& [id, sha256] : marker) {
    if (!FindBundledList(id) || (!all_in_use && in_use(id, sha256))) {
      continue;
    }
    ListState& state = states[id];
    if (state.sha256 == sha256) {
      // Back to the bundled copy; the next check fetches the list again and
      // refuses these bytes.
      state = ListState();
    }
    state.rejected_sha256 = sha256;
    state.last_error = "engine build did not finish with this copy";
    changed = true;
  }
  return changed;
}

bool IsStateFileName(std::string_view name) {
  return name == kStateFile || name == kBuildMarkerFile;
}

const BundledList* FindBundledList(std::string_view id) {
  for (const BundledList& list : kBundledLists) {
    if (id == list.id) {
      return &list;
    }
  }
  return nullptr;
}

}  // namespace bone::adblock
