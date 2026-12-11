// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#ifndef BONE_ADBLOCK_LIST_STATE_H_
#define BONE_ADBLOCK_LIST_STATE_H_

#include <cstdint>
#include <map>
#include <optional>
#include <string>
#include <string_view>

#include "base/files/file_path.h"
#include "base/time/time.h"

namespace bone::adblock {

struct BundledList;

// The biggest list (EasyList) is ~2 MB; a file far past that is not a list.
inline constexpr int64_t kMaxListBytes = 16 * 1024 * 1024;

// Failed attempts in a row are counted up to this; the back-off stops growing
// long before.
inline constexpr int kMaxFailures = 100;

// What Bone knows about one bundled list's updates, persisted in
// <user-data>/bone_adblock_lists/state.json. Written by ListUpdater (UI
// thread, files on its file sequence); read once at engine load.
//
// state.json is input like any other: ReadListStates() only returns values
// that are safe to use as they are (file names that are copy names, HTTP
// validators that are valid header values, counts in range).
struct ListState {
  ListState();
  ListState(const ListState&);
  ListState& operator=(const ListState&);
  ~ListState();

  // The accepted downloaded copy, as fetched (not preprocessed), in the lists
  // directory: always CopyFileName(id, sha256). Empty: the bundled copy is in
  // use.
  std::string file;
  // sha256 (hex) of `file`'s bytes.
  std::string sha256;
  // When the copy in use was taken: the download time, or the bundled
  // copies' time.
  base::Time fetched;
  // Rule lines of the copy in use (for the "shrank" check on the next one).
  int rules = 0;
  // `! Expires:` of the copy in use, hours; 0 when it has none.
  int expires_hours = 0;

  // HTTP validators of the copy in use and the URL they belong to.
  std::string url;
  std::string etag;
  std::string last_modified;

  // Last time a server answered with this list (200 accepted or 304).
  base::Time checked;
  // When to try next.
  base::Time next;
  // Failed attempts in a row (network, HTTP status, or a copy rejected),
  // 0..kMaxFailures.
  int failures = 0;
  std::string last_error;

  // sha256 of a download that an engine build failed on, or that was being
  // built when the browser died. The same bytes are refused when downloaded
  // again; a different version of the list is tried as usual.
  std::string rejected_sha256;
};

using ListStates = std::map<std::string, ListState>;

// <user-data>/bone_adblock_lists, nullopt when there is no user-data dir.
std::optional<base::FilePath> ListsDir();

// When the bundled copies were taken (the mirror commit, list_catalog.h).
base::Time BundledTime();

// Whether `list` updates from the network at all (Bone's own list does not).
bool Updatable(const BundledList& list);

// The file a downloaded copy of list `id` with these bytes is kept in.
std::string CopyFileName(std::string_view id, std::string_view sha256);

// Whether the downloaded copy `state` names replaces the bundled `list` in an
// engine: there is one, `list` updates, and the copy is not older than this
// APK's bundled one. AdblockService and ListUpdater both go by this.
bool UsesCopy(const BundledList& list, const ListState& state);

// An ETag or Last-Modified value as read from a response or from state.json,
// or "" when it is not safe to send back: printable ASCII only (a subset of
// what net::HttpRequestHeaders::SetHeader CHECKs for) and at most 256 bytes.
std::string SafeValidator(std::string_view value);

// Blocking. Reads state.json; empty when it is missing or unreadable.
ListStates ReadListStates(const base::FilePath& dir);

// Blocking. Writes state.json atomically.
bool WriteListStates(const base::FilePath& dir, const ListStates& states);

// The engine build marker, building.json in the lists directory: the copies
// (list id -> sha256) of an engine build in progress. Written before an
// engine is built from downloaded copies and deleted when the build returns,
// so one found at startup means the browser died while building: a copy may
// crash the engine builder, and AdblockService drops it before building
// again (adblock/decision-update-commits-after-build.md).
using BuildMarker = std::map<std::string, std::string>;
// Blocking.
void WriteBuildMarker(const base::FilePath& dir, const BuildMarker& marker);
std::optional<BuildMarker> ReadBuildMarker(const base::FilePath& dir);
void DeleteBuildMarker(const base::FilePath& dir);

// Blocking. Takes `marker` (left by a build that never returned) into
// `states`: the copies it names that were never part of a finished build
// (not in `states`) are suspect; if every copy in it was, they all are (a new
// engine builder chokes on an old copy). Suspect copies stop being used and
// their bytes are refused from then on. Returns whether `states` changed.
bool RejectUnfinishedBuild(const BuildMarker& marker, ListStates& states);

// File names in the lists directory that are Bone's own bookkeeping, never
// deleted as stray files.
bool IsStateFileName(std::string_view name);

// The catalogue entry for `id`, or null.
const BundledList* FindBundledList(std::string_view id);

}  // namespace bone::adblock

#endif  // BONE_ADBLOCK_LIST_STATE_H_
