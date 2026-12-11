// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#include "bone/adblock/list_state.h"

#include <cstdlib>
#include <string>

#include "base/files/file_util.h"
#include "base/files/scoped_temp_dir.h"
#include "base/strings/strcat.h"
#include "base/strings/string_util.h"
#include "bone/adblock/data/list_catalog.h"
#include "testing/gtest/include/gtest/gtest.h"

namespace bone::adblock {
namespace {

constexpr char kSha[] =
    "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
constexpr char kOtherSha[] =
    "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";

const char* UpdatableId() {
  for (const BundledList& list : kBundledLists) {
    if (Updatable(list)) {
      return list.id;
    }
  }
  return nullptr;
}

const char* SecondUpdatableId() {
  bool first = true;
  for (const BundledList& list : kBundledLists) {
    if (Updatable(list)) {
      if (!first) {
        return list.id;
      }
      first = false;
    }
  }
  return nullptr;
}

const char* BundleOnlyId() {
  for (const BundledList& list : kBundledLists) {
    if (!Updatable(list)) {
      return list.id;
    }
  }
  return nullptr;
}

class ListStateTest : public testing::Test {
 protected:
  void SetUp() override {
    // No PathService here (a plain executable on Android has no Java side).
    const char* tmp = getenv("TMPDIR");
    ASSERT_TRUE(dir_.CreateUniqueTempDirUnderPath(
        base::FilePath(tmp && *tmp ? tmp : "/data/local/tmp")));
  }

  void WriteState(const std::string& json) {
    ASSERT_TRUE(base::WriteFile(dir_.GetPath().AppendASCII("state.json"), json));
  }

  // One list entry, `fields` being the inside of its JSON object.
  void WriteEntry(const std::string& id, const std::string& fields) {
    WriteState(base::StrCat(
        {R"({"version": 1, "lists": {")", id, R"(": {)", fields, "}}}"}));
  }

  base::ScopedTempDir dir_;
};

TEST_F(ListStateTest, MissingOrGarbageFileIsEmpty) {
  EXPECT_TRUE(ReadListStates(dir_.GetPath()).empty());
  WriteState("\x01\xff not json {{{");
  EXPECT_TRUE(ReadListStates(dir_.GetPath()).empty());
  WriteState(R"({"version": 2, "lists": {}})");
  EXPECT_TRUE(ReadListStates(dir_.GetPath()).empty());
  WriteState(R"({"version": 1, "lists": []})");
  EXPECT_TRUE(ReadListStates(dir_.GetPath()).empty());
  WriteState(R"([1, 2, 3])");
  EXPECT_TRUE(ReadListStates(dir_.GetPath()).empty());
}

TEST_F(ListStateTest, ValidatorsThatSetHeaderWouldCheckOnAreDropped) {
  const std::string id = UpdatableId();
  WriteEntry(id, R"("etag": "\"a\"\r\nCookie: x", "last_modified": "Mon\u0000")");
  ListState state = ReadListStates(dir_.GetPath()).at(id);
  EXPECT_EQ("", state.etag);
  EXPECT_EQ("", state.last_modified);

  WriteEntry(id, base::StrCat({R"("etag": ")", std::string(300, 'x'),
                               R"(", "last_modified": "café")"}));
  state = ReadListStates(dir_.GetPath()).at(id);
  EXPECT_EQ("", state.etag);
  EXPECT_EQ("", state.last_modified);

  WriteEntry(id, R"("etag": "W/\"5f-a1\"",)"
                 R"( "last_modified": "Wed, 09 Dec 2026 10:00:00 GMT")");
  state = ReadListStates(dir_.GetPath()).at(id);
  EXPECT_EQ("W/\"5f-a1\"", state.etag);
  EXPECT_EQ("Wed, 09 Dec 2026 10:00:00 GMT", state.last_modified);
}

TEST_F(ListStateTest, SafeValidator) {
  EXPECT_EQ("\"abc\"", SafeValidator("\"abc\""));
  EXPECT_EQ("", SafeValidator("a\nb"));
  EXPECT_EQ("", SafeValidator("a\rb"));
  EXPECT_EQ("", SafeValidator(std::string("a\0b", 3)));
  EXPECT_EQ("", SafeValidator("a\tb"));
  EXPECT_EQ("", SafeValidator("\x80"));
  EXPECT_EQ("", SafeValidator(std::string(257, 'x')));
  EXPECT_EQ(std::string(256, 'x'), SafeValidator(std::string(256, 'x')));
}

TEST_F(ListStateTest, CountsAreClamped) {
  const std::string id = UpdatableId();
  WriteEntry(id, R"("failures": -5, "rules": -1, "expires_hours": -3)");
  ListState state = ReadListStates(dir_.GetPath()).at(id);
  EXPECT_EQ(0, state.failures);
  EXPECT_EQ(0, state.rules);
  EXPECT_EQ(0, state.expires_hours);

  WriteEntry(id, R"("failures": 2147483647, "rules": 2147483647)");
  state = ReadListStates(dir_.GetPath()).at(id);
  EXPECT_EQ(kMaxFailures, state.failures);
  EXPECT_LE(state.rules, 10'000'000);

  // Not ints at all.
  WriteEntry(id, R"("failures": 1e300, "rules": "many", "next": "soon")");
  state = ReadListStates(dir_.GetPath()).at(id);
  EXPECT_EQ(0, state.failures);
  EXPECT_EQ(0, state.rules);
  EXPECT_TRUE(state.next.is_null());
}

TEST_F(ListStateTest, OnlyCopyNamesAreFiles) {
  const std::string id = UpdatableId();
  const std::string good = CopyFileName(id, kSha);
  EXPECT_EQ(id + "-" + std::string(16, 'a') + ".txt", good);

  WriteEntry(id, base::StrCat({R"("file": ")", good, R"(", "sha256": ")",
                               kSha, "\""}));
  EXPECT_EQ(good, ReadListStates(dir_.GetPath()).at(id).file);

  for (const std::string& file :
       {std::string("../../shared_prefs/x.xml"), std::string("/etc/hosts"),
        std::string("state.json"), std::string(".hidden"),
        CopyFileName(id, kOtherSha), std::string("caf\xc3\xa9.txt"),
        good + "\\u0000"}) {
    WriteEntry(id, base::StrCat({R"("file": ")", file, R"(", "sha256": ")",
                                 kSha, "\""}));
    ListState state = ReadListStates(dir_.GetPath()).at(id);
    EXPECT_EQ("", state.file) << file;
    EXPECT_EQ("", state.sha256) << file;
  }

  // The name fits but the hash is not one.
  const std::string upper(64, 'A');
  WriteEntry(id, base::StrCat({R"("file": ")", CopyFileName(id, upper),
                               R"(", "sha256": ")", upper, "\""}));
  EXPECT_EQ("", ReadListStates(dir_.GetPath()).at(id).file);
}

TEST_F(ListStateTest, UnknownListsAndOddEntriesAreLeftOut) {
  const std::string id = UpdatableId();
  WriteState(base::StrCat({R"({"version": 1, "lists": {"no-such-list": {},)",
                           R"("../x": {}, ")", id,
                           R"(": 7, ")", SecondUpdatableId(),
                           R"(": {"rejected_sha256": "nope"}}})"}));
  ListStates states = ReadListStates(dir_.GetPath());
  ASSERT_EQ(1u, states.size());
  EXPECT_EQ("", states.at(SecondUpdatableId()).rejected_sha256);
}

TEST_F(ListStateTest, RoundTrip) {
  const std::string id = UpdatableId();
  ListStates states;
  ListState& state = states[id];
  state.file = CopyFileName(id, kSha);
  state.sha256 = kSha;
  state.fetched = BundledTime() + base::Hours(1);
  state.rules = 1234;
  state.expires_hours = 8;
  state.url = "https://example.org/list.txt";
  state.etag = "\"e\"";
  state.last_modified = "Wed, 09 Dec 2026 10:00:00 GMT";
  state.checked = state.fetched;
  state.next = state.fetched + base::Hours(8);
  state.failures = 3;
  state.last_error = "HTTP 500";
  state.rejected_sha256 = kOtherSha;
  ASSERT_TRUE(WriteListStates(dir_.GetPath(), states));
  ListState read = ReadListStates(dir_.GetPath()).at(id);
  EXPECT_EQ(state.file, read.file);
  EXPECT_EQ(state.sha256, read.sha256);
  EXPECT_EQ(state.fetched, read.fetched);
  EXPECT_EQ(state.rules, read.rules);
  EXPECT_EQ(state.expires_hours, read.expires_hours);
  EXPECT_EQ(state.url, read.url);
  EXPECT_EQ(state.etag, read.etag);
  EXPECT_EQ(state.last_modified, read.last_modified);
  EXPECT_EQ(state.next, read.next);
  EXPECT_EQ(state.failures, read.failures);
  EXPECT_EQ(state.last_error, read.last_error);
  EXPECT_EQ(state.rejected_sha256, read.rejected_sha256);
}

TEST_F(ListStateTest, UsesCopy) {
  const BundledList& list = *FindBundledList(UpdatableId());
  ListState state;
  EXPECT_FALSE(UsesCopy(list, state));
  state.file = CopyFileName(list.id, kSha);
  state.sha256 = kSha;
  state.fetched = BundledTime() - base::Seconds(1);
  // Older than what this APK bundles.
  EXPECT_FALSE(UsesCopy(list, state));
  state.fetched = BundledTime();
  EXPECT_TRUE(UsesCopy(list, state));
  if (const char* bundle_only = BundleOnlyId()) {
    EXPECT_FALSE(UsesCopy(*FindBundledList(bundle_only), state));
  }
}

TEST_F(ListStateTest, BuildMarker) {
  EXPECT_FALSE(ReadBuildMarker(dir_.GetPath()));
  WriteBuildMarker(dir_.GetPath(), {{UpdatableId(), kSha}});
  std::optional<BuildMarker> marker = ReadBuildMarker(dir_.GetPath());
  ASSERT_TRUE(marker);
  EXPECT_EQ(kSha, marker->at(UpdatableId()));
  DeleteBuildMarker(dir_.GetPath());
  EXPECT_FALSE(ReadBuildMarker(dir_.GetPath()));

  // Damaged, it still says a build never returned.
  ASSERT_TRUE(
      base::WriteFile(dir_.GetPath().AppendASCII("building.json"), "{\"a\":"));
  marker = ReadBuildMarker(dir_.GetPath());
  ASSERT_TRUE(marker);
  EXPECT_TRUE(marker->empty());
  EXPECT_TRUE(IsStateFileName("building.json"));
  EXPECT_TRUE(IsStateFileName("state.json"));
  EXPECT_FALSE(IsStateFileName(CopyFileName(UpdatableId(), kSha)));
}

TEST_F(ListStateTest, UnfinishedUpdateDropsOnlyTheNewCopy) {
  const std::string old_id = UpdatableId();
  const std::string new_id = SecondUpdatableId();
  ListStates states;
  states[old_id].file = CopyFileName(old_id, kSha);
  states[old_id].sha256 = kSha;
  states[new_id].file = CopyFileName(new_id, kSha);
  states[new_id].sha256 = kSha;
  states[new_id].etag = "\"old\"";
  // The update round downloaded kOtherSha for new_id and died building.
  EXPECT_TRUE(RejectUnfinishedBuild(
      {{old_id, kSha}, {new_id, kOtherSha}, {"no-such-list", kSha}}, states));
  EXPECT_EQ(kSha, states[old_id].sha256);
  EXPECT_EQ("", states[old_id].rejected_sha256);
  // The copy in use stays; only the new bytes are refused.
  EXPECT_EQ(kSha, states[new_id].sha256);
  EXPECT_EQ("\"old\"", states[new_id].etag);
  EXPECT_EQ(kOtherSha, states[new_id].rejected_sha256);
  EXPECT_FALSE(states.contains("no-such-list"));
}

TEST_F(ListStateTest, UnfinishedStartupBuildDropsEveryCopy) {
  const std::string a = UpdatableId();
  const std::string b = SecondUpdatableId();
  ListStates states;
  for (const std::string& id : {a, b}) {
    states[id].file = CopyFileName(id, kSha);
    states[id].sha256 = kSha;
  }
  // Every copy in the marker was in use: a startup build died on them.
  EXPECT_TRUE(RejectUnfinishedBuild({{a, kSha}, {b, kSha}}, states));
  for (const std::string& id : {a, b}) {
    EXPECT_EQ("", states[id].file);
    EXPECT_EQ(kSha, states[id].rejected_sha256);
    EXPECT_FALSE(states[id].last_error.empty());
  }
  EXPECT_FALSE(RejectUnfinishedBuild({}, states));
}

}  // namespace
}  // namespace bone::adblock
