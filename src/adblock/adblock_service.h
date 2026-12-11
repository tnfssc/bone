// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#ifndef BONE_ADBLOCK_ADBLOCK_SERVICE_H_
#define BONE_ADBLOCK_ADBLOCK_SERVICE_H_

#include <optional>
#include <string>
#include <string_view>
#include <vector>

#include "base/memory/scoped_refptr.h"
#include "base/no_destructor.h"
#include "base/sequence_checker.h"
#include "base/task/sequenced_task_runner.h"
#include "bone/adblock/engine_loader.h"
#include "bone/third_party/brave/adblock_cxx/src/lib.rs.h"

class GURL;

namespace url {
class Origin;
}

namespace bone::adblock {

// Browser-wide owner of the adblock-rust engine (one engine, shared by all
// profiles). Every engine call runs on one sequence, `task_runner()`: the
// engine is loaded there at startup from the filter lists baked into the APK
// (or the newer copies ListUpdater downloaded), and the URLLoaderFactory
// proxies are bound there, so matching never runs on the UI or IO thread and
// requests that arrive while the engine is still loading queue behind the load
// instead of slipping through. Engines rebuilt after an update are built
// elsewhere and swapped in with ReplaceEngines(), between two requests.
class AdblockService {
 public:
  // Creates the service (and starts loading the engine) on first call.
  static AdblockService& Get();

  AdblockService(const AdblockService&) = delete;
  AdblockService& operator=(const AdblockService&) = delete;

  const scoped_refptr<base::SequencedTaskRunner>& task_runner() const {
    return task_runner_;
  }

  struct MatchResult {
    // The request must not reach the network.
    bool block = false;
    // When blocked: a data: URL with a neutered replacement (uBO's
    // `$redirect=` resources, e.g. google-ima.js) to answer with instead of
    // failing the request. Empty to fail it.
    std::string redirect;
  };

  // Engine sequence only. Whether a request to `url` of adblock type
  // `request_type` ("script", "image", "sub_frame", ...; see
  // adblock::request) made from a document at `source` should be blocked.
  MatchResult Match(const GURL& url,
                    std::string_view request_type,
                    const url::Origin& source,
                    const std::string& method);

  // Engine sequence only. Whether the page at `url` is on a malware or
  // phishing list (the lists marked "documents" in data/lists.json) and so
  // must not load as a top-level page.
  bool MatchDocument(const GURL& url);

  // Engine sequence only. adblock-rust's cosmetic resources for a document
  // at `url` (UrlSpecificResources as JSON: hide_selectors,
  // procedural_actions, exceptions, injected_script, generichide), or
  // nullopt when there is no engine.
  std::optional<std::string> UrlCosmeticResources(const GURL& url);

  // Engine sequence only. Generic hide selectors triggered by these class
  // names and ids, minus `exceptions`.
  std::vector<std::string> HiddenClassIdSelectors(
      const std::vector<std::string>& classes,
      const std::vector<std::string>& ids,
      const std::vector<std::string>& exceptions);

  // Engine sequence only. Swaps in engines rebuilt from updated lists; a
  // nullopt keeps that engine. Requests already matched keep their answer;
  // the next one uses the new engine.
  void ReplaceEngines(
      std::optional<rust::Box<::adblock::Engine>> engine,
      std::optional<rust::Box<::adblock::Engine>> document_engine);

 private:
  friend class base::NoDestructor<AdblockService>;

  AdblockService();
  ~AdblockService();

  void LoadEngine();

  const scoped_refptr<base::SequencedTaskRunner> task_runner_;
  std::optional<rust::Box<::adblock::Engine>> engine_;
  // Top-level pages only (MatchDocument).
  std::optional<rust::Box<::adblock::Engine>> document_engine_;
  uint64_t checked_ = 0;
  uint64_t blocked_ = 0;

  SEQUENCE_CHECKER(sequence_checker_);
};

}  // namespace bone::adblock

#endif  // BONE_ADBLOCK_ADBLOCK_SERVICE_H_
