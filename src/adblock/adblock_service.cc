// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#include "bone/adblock/adblock_service.h"

#include <cinttypes>
#include <cstdint>
#include <string>
#include <utility>
#include <vector>

#include "base/files/file_path.h"
#include "base/functional/bind.h"
#include "base/functional/callback_helpers.h"
#include "base/logging.h"
#include "base/task/thread_pool.h"
#include "bone/adblock/data/list_catalog.h"
#include "bone/adblock/list_state.h"
#include "bone/adblock/list_updater.h"
#include "content/public/browser/browser_task_traits.h"
#include "content/public/browser/browser_thread.h"
#include "net/base/registry_controlled_domains/registry_controlled_domain.h"
#include "url/gurl.h"
#include "url/origin.h"

namespace bone::adblock {

namespace {

// The downloaded copies ListUpdater accepted earlier (state.json), which
// replace their bundled lists. Runs before ListUpdater starts, so nothing
// else touches state.json meanwhile.
ListCopies AcceptedCopies() {
  ListCopies copies;
  std::optional<base::FilePath> dir = ListsDir();
  if (!dir) {
    return copies;
  }
  ListStates states = ReadListStates(*dir);
  if (std::optional<BuildMarker> marker = ReadBuildMarker(*dir)) {
    // The last run died building an engine from downloaded lists; do not
    // build with the copies that may have done it again.
    LOG(WARNING) << "Bone adblock: an engine build with downloaded lists "
                    "did not finish, dropping its new copies";
    if (RejectUnfinishedBuild(*marker, states)) {
      WriteListStates(*dir, states);
    }
    DeleteBuildMarker(*dir);
  }
  for (const auto& [id, state] : states) {
    const BundledList* list = FindBundledList(id);
    if (list && UsesCopy(*list, state)) {
      copies[id] = {dir->AppendASCII(state.file), state.sha256};
    }
  }
  return copies;
}

}  // namespace

// static
AdblockService& AdblockService::Get() {
  static base::NoDestructor<AdblockService> instance;
  return *instance;
}

AdblockService::AdblockService()
    : task_runner_(base::ThreadPool::CreateSequencedTaskRunner(
          {base::MayBlock(), base::TaskPriority::USER_BLOCKING,
           base::TaskShutdownBehavior::SKIP_ON_SHUTDOWN})) {
  DETACH_FROM_SEQUENCE(sequence_checker_);
  // Posted before any proxy is bound to the same sequence, so the first
  // request waits for the engine.
  task_runner_->PostTask(FROM_HERE, base::BindOnce(&AdblockService::LoadEngine,
                                                   base::Unretained(this)));
}

AdblockService::~AdblockService() = default;

void AdblockService::LoadEngine() {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  // adblock-rust asks Chromium for registrable domains (eTLD+1).
  ::adblock::set_domain_resolver();

  const ListCopies copies = AcceptedCopies();
  // Network and cosmetic rules (scriptlets are cosmetic rules too).
  engine_ = LoadEngineFromLists(EngineKind::kMain, copies);
  // Network rules only: it answers one question, whether a page may load.
  document_engine_ = LoadEngineFromLists(EngineKind::kDocuments, copies);
  // Downloaded copies never cost the bundled lists' protection.
  if (!copies.empty() && (!engine_ || !document_engine_)) {
    LOG(ERROR) << "Bone adblock: engine not built with downloaded lists, "
                  "using the bundled ones";
    if (!engine_) {
      engine_ = LoadEngineFromLists(EngineKind::kMain, {});
    }
    if (!document_engine_) {
      document_engine_ = LoadEngineFromLists(EngineKind::kDocuments, {});
    }
  }

  // Lists are checked for updates only once the engine they feed exists.
  content::GetUIThreadTaskRunner({})->PostTask(
      FROM_HERE, base::BindOnce([] { ListUpdater::Get().Start(); }));
}

void AdblockService::ReplaceEngines(
    std::optional<rust::Box<::adblock::Engine>> engine,
    std::optional<rust::Box<::adblock::Engine>> document_engine) {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  // Freeing an engine takes a while; not on the sequence that matches.
  auto old = std::make_unique<
      std::pair<std::optional<rust::Box<::adblock::Engine>>,
                std::optional<rust::Box<::adblock::Engine>>>>();
  if (engine) {
    old->first = std::exchange(engine_, std::move(engine));
  }
  if (document_engine) {
    old->second = std::exchange(document_engine_, std::move(document_engine));
  }
  LOG(INFO) << "Bone adblock: engine replaced ("
            << (old->first ? "lists" : "") << (old->second ? " documents" : "")
            << ")";
  base::ThreadPool::PostTask(
      FROM_HERE,
      {base::TaskPriority::BEST_EFFORT,
       base::TaskShutdownBehavior::SKIP_ON_SHUTDOWN},
      base::DoNothingWithBoundArgs(std::move(old)));
}

AdblockService::MatchResult AdblockService::Match(const GURL& url,
                                                  std::string_view request_type,
                                                  const url::Origin& source,
                                                  const std::string& method) {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  MatchResult match;
  if (!engine_) {
    return match;
  }
  const url::SchemeHostPort& source_tuple =
      source.GetTupleOrPrecursorTupleIfOpaque();
  const bool third_party = !net::registry_controlled_domains::SameDomainOrHost(
      url, url::Origin::Create(source_tuple.GetURL()),
      net::registry_controlled_domains::INCLUDE_PRIVATE_REGISTRIES);
  ::adblock::BlockerResult result = (*engine_)->matches(
      url.spec(), std::string(url.host()), source_tuple.host(),
      std::string(request_type), third_party, method,
      /*previously_matched_rule=*/false, /*force_check_exceptions=*/true);
  ++checked_;
  if (!result.matched) {
    return match;
  }
  ++blocked_;
  match.block = true;
  if (result.redirect.has_value) {
    match.redirect = std::string(result.redirect.value);
  }
  VLOG(1) << "Bone adblock: "
          << (match.redirect.empty() ? "blocked" : "redirected") << " "
          << request_type << " " << url.spec() << " from "
          << source_tuple.Serialize() << " (" << blocked_ << "/" << checked_
          << ")";
  return match;
}

bool AdblockService::MatchDocument(const GURL& url) {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  if (!document_engine_) {
    return false;
  }
  const std::string host(url.host());
  // A top-level page is its own first party. Exceptions are checked, so an
  // `@@` rule in the same lists still lets a page through.
  ::adblock::BlockerResult result = (*document_engine_)->matches(
      url.spec(), host, host, "main_frame", /*third_party=*/false, "GET",
      /*previously_matched_rule=*/false, /*force_check_exceptions=*/true);
  if (result.matched) {
    VLOG(1) << "Bone adblock: blocked page " << url.spec();
  }
  return result.matched;
}

std::optional<std::string> AdblockService::UrlCosmeticResources(
    const GURL& url) {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  if (!engine_) {
    return std::nullopt;
  }
  return std::string((*engine_)->url_cosmetic_resources(url.spec()));
}

std::vector<std::string> AdblockService::HiddenClassIdSelectors(
    const std::vector<std::string>& classes,
    const std::vector<std::string>& ids,
    const std::vector<std::string>& exceptions) {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  std::vector<std::string> selectors;
  if (!engine_) {
    return selectors;
  }
  ::adblock::VecStringResult result =
      (*engine_)->hidden_class_id_selectors(classes, ids, exceptions);
  if (result.result_kind != ::adblock::ResultKind::Success) {
    return selectors;
  }
  selectors.reserve(result.value.size());
  for (const rust::String& selector : result.value) {
    selectors.emplace_back(selector);
  }
  return selectors;
}

}  // namespace bone::adblock
