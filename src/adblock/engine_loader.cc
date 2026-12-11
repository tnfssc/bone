// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#include "bone/adblock/engine_loader.h"

#include <cinttypes>
#include <cstdint>
#include <string>
#include <string_view>
#include <utility>
#include <vector>

#include "base/base_paths.h"
#include "base/containers/span.h"
#include "base/files/file.h"
#include "base/files/file_enumerator.h"
#include "base/files/file_util.h"
#include "base/files/important_file_writer.h"
#include "base/files/memory_mapped_file.h"
#include "base/functional/bind.h"
#include "base/hash/hash.h"
#include "base/logging.h"
#include "base/no_destructor.h"
#include "base/numerics/byte_conversions.h"
#include "base/path_service.h"
#include "base/strings/string_number_conversions.h"
#include "base/strings/string_util.h"
#include "base/strings/string_view_util.h"
#include "base/strings/stringprintf.h"
#include "base/task/sequenced_task_runner.h"
#include "base/task/thread_pool.h"
#include "base/timer/elapsed_timer.h"
#include "bone/adblock/data/list_catalog.h"
#include "bone/adblock/list_preprocessor.h"
#include "bone/adblock/list_state.h"
#include "build/build_config.h"
#include "crypto/sha2.h"
#include "third_party/brotli/include/brotli/decode.h"

#if BUILDFLAG(IS_ANDROID)
#include "base/android/apk_assets.h"
#endif

namespace bone::adblock {

namespace {

// Written by //bone/adblock/data:lists (make_lists.py): the preprocessed
// filter lists, each after a `! bone-list <id>` line, as an 8-byte
// little-endian uncompressed size followed by a brotli stream. Stored
// uncompressed in the APK so it can be mapped in place.
constexpr char kListsAsset[] = "assets/bone_adblock_lists.br";

// Written by the same step: only the lists marked "documents" in lists.json
// (malware and phishing sites), for top-level navigations.
constexpr char kDocumentsAsset[] = "assets/bone_adblock_documents.br";

// Written by //bone/adblock/data:resources (make_resources.mjs): scriptlet and
// redirect resources (adblock-rust's resources JSON), same framing.
constexpr char kResourcesAsset[] = "assets/bone_adblock_resources.br";

// uBO's "trusted" scriptlets (permission_mask 1), for the lists that may use
// them (BundledList::trusted).
constexpr uint8_t kTrustedMask = 1;

// Serialized engines are cached here, one file named after its inputs (the
// lists asset and the downloaded copies replacing some of its lists), so later
// starts skip parsing (Brave's DAT cache idea). adblock-rust checks its own
// version and a checksum when loading one. One directory per engine: writing
// a cache empties its directory.
constexpr char kCacheDir[] = "bone_adblock";
constexpr char kDocumentsCacheDir[] = "bone_adblock_documents";

// Bump when the way copies are combined with the asset changes, so engines
// cached by an older build are not reused.
constexpr int kComposeVersion = 1;

// A brotli asset (8-byte little-endian size + brotli stream), mapped from the
// APK.
class Asset {
 public:
  explicit Asset(const char* name) : name_(name) {}

  bool Open() {
#if BUILDFLAG(IS_ANDROID)
    base::MemoryMappedFile::Region region;
    int fd = base::android::OpenApkAsset(name_, &region);
    if (fd < 0) {
      LOG(ERROR) << "Bone adblock: " << name_ << " missing from the APK";
      return false;
    }
    if (!mapped_.Initialize(base::File(fd), region) ||
        mapped_.bytes().size() < 8) {
      LOG(ERROR) << "Bone adblock: cannot map " << name_;
      return false;
    }
    return true;
#else
    return false;
#endif
  }

  uint64_t Hash() const { return base::FastHash(mapped_.bytes()); }

  std::optional<std::string> Decompress() const {
    base::span<const uint8_t> data = mapped_.bytes();
    const uint64_t size = base::U64FromLittleEndian(data.first<8u>());
    base::span<const uint8_t> compressed = data.subspan(8u);
    std::string text(size, '\0');
    size_t decoded_size = text.size();
    if (BrotliDecoderDecompress(compressed.size(), compressed.data(),
                                &decoded_size,
                                reinterpret_cast<uint8_t*>(text.data())) !=
            BROTLI_DECODER_RESULT_SUCCESS ||
        decoded_size != size) {
      LOG(ERROR) << "Bone adblock: corrupt " << name_;
      return std::nullopt;
    }
    return text;
  }

 private:
  const char* const name_;
  base::MemoryMappedFile mapped_;
};

bool InKind(const BundledList& list, EngineKind kind) {
  return kind == EngineKind::kMain || list.documents;
}

// Names the engine built from `asset` with these copies.
std::string CacheName(const Asset& asset,
                      EngineKind kind,
                      const ListCopies& copies) {
  std::string inputs = base::NumberToString(kComposeVersion);
  for (const BundledList& list : kBundledLists) {
    auto it = copies.find(list.id);
    if (it != copies.end() && InKind(list, kind)) {
      inputs += base::StringPrintf(";%s=%s", list.id, it->second.sha256);
    }
  }
  return base::StringPrintf(
      "engine-%016" PRIx64 "-%016" PRIx64 "-%s.dat",
      static_cast<uint64_t>(asset.Hash()),
      static_cast<uint64_t>(base::FastHash(base::as_byte_span(inputs))),
      kind == EngineKind::kMain ? "all" : "net");
}

std::optional<base::FilePath> CacheDir(EngineKind kind) {
  base::FilePath cache;
  if (!base::PathService::Get(base::DIR_CACHE, &cache)) {
    return std::nullopt;
  }
  return cache.AppendASCII(kind == EngineKind::kMain ? kCacheDir
                                                     : kDocumentsCacheDir);
}

// Replaces whatever is cached with `dat`: the new file first (atomically),
// then every other file, so a kill at any point leaves a usable cache or
// none, never a half-written one.
void WriteCache(base::FilePath dir, std::string name, std::vector<uint8_t> dat) {
  if (!base::CreateDirectory(dir) ||
      !base::ImportantFileWriter::WriteFileAtomically(
          dir.AppendASCII(name), base::as_string_view(base::span(dat)))) {
    LOG(WARNING) << "Bone adblock: cannot write the engine cache";
    return;
  }
  base::FileEnumerator files(dir, false, base::FileEnumerator::FILES);
  for (base::FilePath path = files.Next(); !path.empty(); path = files.Next()) {
    if (path.BaseName().AsUTF8Unsafe() != name) {
      base::DeleteFile(path);
    }
  }
}

// Cache writes from the startup load and from list updates, in order, so a
// later engine's file is never deleted by an earlier one's write.
scoped_refptr<base::SequencedTaskRunner> CacheWriter() {
  static base::NoDestructor<scoped_refptr<base::SequencedTaskRunner>> runner(
      base::ThreadPool::CreateSequencedTaskRunner(
          {base::MayBlock(), base::TaskPriority::BEST_EFFORT,
           base::TaskShutdownBehavior::SKIP_ON_SHUTDOWN}));
  return *runner;
}

// The rule text of one downloaded copy, or nullopt if it is not the file
// that was accepted.
std::optional<std::string> ReadCopy(const BundledList& list,
                                    const ListCopy& copy) {
  std::string raw;
  if (!base::ReadFileToStringWithMaxSize(copy.path, &raw, kMaxListBytes)) {
    LOG(WARNING) << "Bone adblock: " << list.id << " copy missing";
    return std::nullopt;
  }
  if (base::HexEncodeLower(crypto::SHA256Hash(base::as_byte_span(raw))) !=
      copy.sha256) {
    LOG(WARNING) << "Bone adblock: " << list.id << " copy damaged";
    return std::nullopt;
  }
  PreprocessedList preprocessed = PreprocessList(raw, list.own_scriptlets);
  if (!preprocessed.ok) {
    return std::nullopt;
  }
  return std::move(preprocessed.text);
}

struct Composed {
  // Rule text for lists that may and may not use trusted scriptlets.
  std::vector<uint8_t> trusted;
  std::vector<uint8_t> untrusted;
  int copies_used = 0;
  // A copy could not be used; the result is not what `copies` asked for.
  bool degraded = false;
};

// The asset's lists, in order, each replaced by its downloaded copy if any.
std::optional<Composed> Compose(const Asset& asset,
                                EngineKind kind,
                                const ListCopies& copies) {
  std::optional<std::string> bundled = asset.Decompress();
  if (!bundled) {
    return std::nullopt;
  }
  const std::string_view text = *bundled;
  const std::string_view marker = kListSectionMarker;
  Composed composed;
  size_t pos = text.starts_with(marker) ? 0 : text.find(std::string("\n") +
                                                        kListSectionMarker);
  while (pos != std::string_view::npos) {
    if (text[pos] == '\n') {
      ++pos;
    }
    const size_t id_start = pos + marker.size();
    const size_t id_end = text.find('\n', id_start);
    if (id_end == std::string_view::npos) {
      break;
    }
    const std::string_view id = text.substr(id_start, id_end - id_start);
    size_t next = text.find(std::string("\n") + kListSectionMarker, id_end);
    const std::string_view section =
        text.substr(id_end + 1, next == std::string_view::npos
                                    ? std::string_view::npos
                                    : next + 1 - (id_end + 1));
    pos = next;

    const BundledList* list = FindBundledList(id);
    if (!list || !InKind(*list, kind)) {
      LOG(ERROR) << "Bone adblock: list " << id << " not in the catalogue";
      return std::nullopt;
    }
    std::vector<uint8_t>& out =
        list->trusted ? composed.trusted : composed.untrusted;
    auto copy = copies.find(list->id);
    if (copy != copies.end()) {
      if (std::optional<std::string> rules = ReadCopy(*list, copy->second)) {
        out.insert(out.end(), rules->begin(), rules->end());
        ++composed.copies_used;
        continue;
      }
      composed.degraded = true;
    }
    out.insert(out.end(), section.begin(), section.end());
  }
  return composed;
}

std::optional<rust::Box<::adblock::Engine>> Build(const Composed& composed,
                                                  EngineKind kind) {
  const bool network_only = kind == EngineKind::kDocuments;
  rust::Box<::adblock::FilterSet> filter_set = ::adblock::new_filter_set(false);
  const std::pair<const std::vector<uint8_t>*, uint8_t> groups[] = {
      {&composed.trusted, kTrustedMask}, {&composed.untrusted, 0}};
  for (const auto& [text, mask] : groups) {
    if (text->empty()) {
      continue;
    }
    ::adblock::AddFilterListResult added =
        filter_set->add_filter_list_with_options(*text, mask, network_only);
    if (added.result_kind != ::adblock::ResultKind::Success) {
      LOG(ERROR) << "Bone adblock: lists rejected: "
                 << std::string(added.error_message);
      return std::nullopt;
    }
  }
  ::adblock::BoxEngineResult result =
      ::adblock::engine_from_filter_set(std::move(filter_set));
  if (result.result_kind != ::adblock::ResultKind::Success) {
    LOG(ERROR) << "Bone adblock: engine build failed: "
               << std::string(result.error_message);
    return std::nullopt;
  }
  return std::move(result.value);
}

// Resources are not part of the serialized engine; they are loaded after it,
// from the cache or not, before the engine matches anything.
void LoadResources(::adblock::Engine& engine) {
  base::ElapsedTimer timer;
  Asset asset(kResourcesAsset);
  if (!asset.Open()) {
    return;
  }
  std::optional<std::string> json = asset.Decompress();
  if (!json) {
    return;
  }
  std::vector<uint8_t> bytes(json->begin(), json->end());
  if (!engine.use_resources(bytes)) {
    LOG(ERROR) << "Bone adblock: resources rejected";
    return;
  }
  LOG(INFO) << "Bone adblock: resources ready, " << bytes.size() << " bytes, "
            << timer.Elapsed().InMilliseconds() << " ms";
}

}  // namespace

std::optional<rust::Box<::adblock::Engine>> LoadEngineFromLists(
    EngineKind kind,
    const ListCopies& copies) {
  base::ElapsedTimer timer;
  const char* asset_name =
      kind == EngineKind::kMain ? kListsAsset : kDocumentsAsset;
  Asset asset(asset_name);
  if (!asset.Open()) {
    return std::nullopt;
  }
  const std::string cache_name = CacheName(asset, kind, copies);
  const std::optional<base::FilePath> cache_dir = CacheDir(kind);

  std::optional<rust::Box<::adblock::Engine>> engine;
  if (cache_dir) {
    if (std::optional<std::vector<uint8_t>> dat =
            base::ReadFileToBytes(cache_dir->AppendASCII(cache_name))) {
      rust::Box<::adblock::Engine> cached = ::adblock::new_engine();
      if (cached->deserialize(*dat)) {
        LOG(INFO) << "Bone adblock: " << asset_name << " engine ready from "
                  << "cache " << cache_name << ", " << dat->size()
                  << " bytes, " << timer.Elapsed().InMilliseconds() << " ms";
        engine = std::move(cached);
      } else {
        LOG(WARNING) << "Bone adblock: stale engine cache, rebuilding";
      }
    }
  }

  if (!engine) {
    // Downloaded rules go through Bone's preprocessor and adblock-rust's
    // parser here. If either crashes on them, the marker left behind makes
    // the next start drop the copy instead of crashing again.
    BuildMarker marker;
    for (const BundledList& list : kBundledLists) {
      auto it = copies.find(list.id);
      if (it != copies.end() && InKind(list, kind)) {
        marker[list.id] = it->second.sha256;
      }
    }
    const std::optional<base::FilePath> lists_dir =
        marker.empty() ? std::nullopt : ListsDir();
    if (lists_dir) {
      WriteBuildMarker(*lists_dir, marker);
    }
    std::optional<Composed> composed = Compose(asset, kind, copies);
    const base::TimeDelta read_time = timer.Elapsed();
    if (composed) {
      engine = Build(*composed, kind);
    }
    if (lists_dir) {
      DeleteBuildMarker(*lists_dir);
    }
    if (!engine) {
      return std::nullopt;
    }
    const size_t list_bytes =
        composed->trusted.size() + composed->untrusted.size();
    LOG(INFO) << "Bone adblock: " << asset_name << " engine built, "
              << list_bytes << " bytes of lists (" << composed->copies_used
              << " downloaded), read+decompress "
              << read_time.InMilliseconds() << " ms, total "
              << timer.Elapsed().InMilliseconds() << " ms";
    if (cache_dir && !composed->degraded) {
      rust::Vec<uint8_t> dat = (*engine)->serialize();
      if (!dat.empty()) {
        CacheWriter()->PostTask(
            FROM_HERE,
            base::BindOnce(&WriteCache, *cache_dir, cache_name,
                           std::vector<uint8_t>(dat.begin(), dat.end())));
      }
    }
  }

  if (kind == EngineKind::kMain) {
    LoadResources(**engine);
  }
  return engine;
}

}  // namespace bone::adblock
