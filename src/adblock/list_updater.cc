// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#include "bone/adblock/list_updater.h"

#include <algorithm>
#include <set>
#include <string>
#include <string_view>
#include <utility>
#include <vector>

#include "base/command_line.h"
#include "base/feature_list.h"
#include "base/files/file_enumerator.h"
#include "base/files/file_util.h"
#include "base/files/important_file_writer.h"
#include "base/functional/bind.h"
#include "base/functional/callback_helpers.h"
#include "base/logging.h"
#include "base/rand_util.h"
#include "base/strings/string_number_conversions.h"
#include "base/strings/string_split.h"
#include "base/strings/string_util.h"
#include "base/strings/to_string.h"
#include "base/strings/stringprintf.h"
#include "base/task/thread_pool.h"
#include "base/timer/elapsed_timer.h"
#include "bone/adblock/adblock_features.h"
#include "bone/adblock/adblock_service.h"
#include "bone/adblock/data/list_catalog.h"
#include "bone/adblock/engine_loader.h"
#include "bone/adblock/list_preprocessor.h"
#include "chrome/browser/browser_process.h"
#include "content/public/browser/network_service_instance.h"
#include "crypto/sha2.h"
#include "net/base/load_flags.h"
#include "net/base/net_errors.h"
#include "net/http/http_request_headers.h"
#include "net/http/http_response_headers.h"
#include "net/http/http_util.h"
#include "net/url_request/redirect_info.h"
#include "net/traffic_annotation/network_traffic_annotation.h"
#include "services/network/public/cpp/network_connection_tracker.h"
#include "services/network/public/cpp/resource_request.h"
#include "services/network/public/cpp/shared_url_loader_factory.h"
#include "services/network/public/cpp/simple_url_loader.h"
#include "services/network/public/mojom/url_response_head.mojom.h"
#include "url/origin.h"
#include "url/url_constants.h"

namespace bone::adblock {

namespace {

constexpr net::NetworkTrafficAnnotationTag kTrafficAnnotation =
    net::DefineNetworkTrafficAnnotation("bone_adblock_list_update", R"(
        semantics {
          sender: "Bone ad blocker"
          description:
            "Downloads a newer copy of one of the public filter lists the ad "
            "blocker ships with (uBlock Origin's, EasyList, EasyPrivacy, "
            "URLhaus, Brave's), from the list's own public URL, so that ad "
            "and tracker blocking keeps up with the sites it covers."
          trigger:
            "About a minute after startup and then on a timer, when a list's "
            "own declared lifetime ('! Expires:', 4 hours to 7 days) has run "
            "out. Requests are conditional, so an unchanged list costs a 304."
          data:
            "None beyond the request itself: no cookies, no identifiers, no "
            "browsing data. The list host sees the device's IP address and "
            "the browser's user agent."
          destination: OTHER
          destination_other:
            "The list maintainers' hosts: ublockorigin.github.io, "
            "easylist.to, malware-filter.gitlab.io, curbengh.github.io, "
            "raw.githubusercontent.com."
          user_data {
            type: NONE
          }
          internal {
            contacts {
              owners: "//bone/adblock"
            }
          }
          last_reviewed: "2026-12-10"
        }
        policy {
          cookies_allowed: NO
          setting:
            "Turned off with the ad blocker itself "
            "(--disable-features=BoneAdblock) or on its own "
            "(--disable-features=BoneAdblockListUpdates)."
          policy_exception_justification: "Not implemented."
        })");

#if !defined(OFFICIAL_BUILD)
// Dev builds only: fetch every list from <server><id>.txt instead of its own
// URL, e.g. --bone-adblock-list-server=http://10.0.2.2:8765/ on the emulator.
constexpr char kServerSwitch[] = "bone-adblock-list-server";
// Dev builds only: one hour of the updater's clock lasts this many seconds
// (expiry, back-off, the startup delay), e.g. --bone-adblock-list-hour=10.
constexpr char kHourSwitch[] = "bone-adblock-list-hour";
#endif

constexpr base::TimeDelta kRequestTimeout = base::Seconds(60);

// In hours of the updater's clock.
constexpr double kStartupDelayHours = 1.0 / 60;  // + up to as much again.
constexpr double kMinIntervalHours = 4;
constexpr double kMaxIntervalHours = 7 * 24;
constexpr double kDefaultIntervalHours = 5 * 24;  // No `! Expires:`.
constexpr double kBackoffHours = 0.5;             // Doubles per failure.
constexpr double kOfflineRetryHours = 0.5;

// A copy whose rule count fell below half the previous copy's is taken for a
// broken download, not a list maintainers shrank. Lists this small or smaller
// can change wholesale.
constexpr int kShrinkCheckMinRules = 20;

constexpr char kDownloadSuffix[] = ".download";
constexpr char kCopySuffix[] = ".txt";

// `delay` ± 10%, so devices that synced once drift apart.
base::TimeDelta Jitter(base::TimeDelta delay) {
  return delay * (0.9 + 0.2 * base::RandDouble());
}

std::string Sha256(std::string_view data) {
  return base::HexEncodeLower(crypto::SHA256Hash(base::as_byte_span(data)));
}

}  // namespace

// The saved state, checked against the catalogue and the files.
struct ListUpdater::Loaded {
  ListStates states;
  // A copy the engine was loaded with is gone (damaged, or older than this
  // APK's bundled list): the engine must be rebuilt.
  bool copies_dropped = false;
};

// A downloaded body, checked.
struct ListUpdater::Validation {
  bool ok = false;
  std::string error;
  // Same bytes as the copy in use; nothing to rebuild.
  bool same = false;
  std::string file;
  std::string sha256;
  int rules = 0;
  int expires_hours = 0;
};

struct ListUpdater::Engines {
  // Which were asked for; a build that was asked for and is missing failed.
  bool main_wanted = false;
  bool documents_wanted = false;
  std::optional<rust::Box<::adblock::Engine>> main;
  std::optional<rust::Box<::adblock::Engine>> documents;

  bool ok() const {
    return (!main_wanted || main) && (!documents_wanted || documents);
  }
};

namespace {

// File sequence. Reads state.json and drops what can no longer be used.
ListUpdater::Loaded LoadState(base::FilePath dir) {
  ListUpdater::Loaded loaded;
  base::CreateDirectory(dir);
  ListStates states = ReadListStates(dir);
  bool changed = false;
  // Lists no longer in the catalogue are already left out.
  for (auto it = states.begin(); it != states.end();) {
    const BundledList& list = *FindBundledList(it->first);
    if (!Updatable(list)) {
      loaded.copies_dropped |= !it->second.file.empty();
      it = states.erase(it);
      changed = true;
      continue;
    }
    ListState& state = it->second;
    if (!state.file.empty()) {
      std::string raw;
      const char* drop = nullptr;
      if (!UsesCopy(list, state)) {
        // AdblockService did not load it either.
        drop = "older than the bundled copy";
      } else if (!base::ReadFileToStringWithMaxSize(
                     dir.AppendASCII(state.file), &raw, kMaxListBytes) ||
                 Sha256(raw) != state.sha256) {
        drop = "damaged";
        loaded.copies_dropped = true;
      }
      if (drop) {
        LOG(WARNING) << "Bone adblock: dropping " << it->first << " copy, "
                     << drop;
        // Back to the bundled copy, which the next check replaces.
        std::string rejected = std::move(state.rejected_sha256);
        state = ListState();
        state.rejected_sha256 = std::move(rejected);
        changed = true;
      }
    }
    ++it;
  }
  // Downloads cut short and copies nothing refers to.
  std::set<std::string> keep;
  for (const auto& [id, state] : states) {
    if (!state.file.empty()) {
      keep.insert(state.file);
    }
  }
  base::FileEnumerator files(dir, false, base::FileEnumerator::FILES);
  for (base::FilePath path = files.Next(); !path.empty(); path = files.Next()) {
    const std::string name = path.BaseName().AsUTF8Unsafe();
    if (!keep.contains(name) && !IsStateFileName(name)) {
      base::DeleteFile(path);
    }
  }
  if (changed) {
    WriteListStates(dir, states);
  }
  loaded.states = std::move(states);
  return loaded;
}

// File sequence. Checks a downloaded body and, if it is a new list, keeps it
// as <id>-<sha256 prefix>.txt.
ListUpdater::Validation Validate(base::FilePath dir,
                                 base::FilePath download,
                                 std::string id,
                                 bool own_scriptlets,
                                 int previous_rules,
                                 std::string previous_sha256,
                                 std::string rejected_sha256) {
  ListUpdater::Validation result;
  std::string raw;
  const bool read =
      base::ReadFileToStringWithMaxSize(download, &raw, kMaxListBytes);
  base::DeleteFile(download);
  if (!read) {
    result.error = "unreadable download";
    return result;
  }
  if (raw.starts_with("\xEF\xBB\xBF")) {
    raw.erase(0, 3);
  }
  if (raw.empty()) {
    result.error = "empty";
    return result;
  }
  if (!base::IsStringUTF8AllowingNoncharacters(raw)) {
    result.error = "not UTF-8";
    return result;
  }
  // No list has them; rules and selectors with one would reach the engine
  // and pages as they are.
  if (raw.find('\0') != std::string::npos) {
    result.error = "contains NUL bytes";
    return result;
  }
  if (!LooksLikeFilterList(raw)) {
    result.error = "not a filter list";
    return result;
  }
  PreprocessedList preprocessed = PreprocessList(raw, own_scriptlets);
  if (!preprocessed.ok) {
    result.error = "does not parse: " + preprocessed.error;
    return result;
  }
  result.rules = preprocessed.rules;
  if (previous_rules >= kShrinkCheckMinRules &&
      result.rules * 2 < previous_rules) {
    result.error = base::StringPrintf("shrank from %d to %d rules",
                                      previous_rules, result.rules);
    return result;
  }
  result.expires_hours = ExpiresHours(raw);
  result.sha256 = Sha256(raw);
  if (result.sha256 == previous_sha256) {
    result.same = true;
    result.ok = true;
    return result;
  }
  if (result.sha256 == rejected_sha256) {
    result.error = "an engine build failed on this copy before";
    return result;
  }
  result.file = CopyFileName(id, result.sha256);
  if (!base::ImportantFileWriter::WriteFileAtomically(
          dir.AppendASCII(result.file), raw)) {
    result.error = "cannot write";
    return result;
  }
  result.ok = true;
  return result;
}

// File sequence. Deletes copies the state no longer names.
void DeleteUnused(base::FilePath dir, std::set<std::string> keep) {
  base::FileEnumerator files(dir, false, base::FileEnumerator::FILES);
  for (base::FilePath path = files.Next(); !path.empty(); path = files.Next()) {
    const std::string name = path.BaseName().AsUTF8Unsafe();
    if (!keep.contains(name) && !IsStateFileName(name) &&
        !name.ends_with(kDownloadSuffix)) {
      base::DeleteFile(path);
    }
  }
}

// Background thread.
ListUpdater::Engines BuildEngines(ListCopies copies,
                                  bool main,
                                  bool documents) {
  base::ElapsedTimer timer;
  ListUpdater::Engines engines;
  engines.main_wanted = main;
  engines.documents_wanted = documents;
  if (main) {
    engines.main = LoadEngineFromLists(EngineKind::kMain, copies);
  }
  if (documents) {
    engines.documents = LoadEngineFromLists(EngineKind::kDocuments, copies);
  }
  LOG(INFO) << "Bone adblock: engines "
            << (engines.ok() ? "rebuilt" : "NOT rebuilt")
            << " from updated lists in " << timer.Elapsed().InMilliseconds()
            << " ms";
  return engines;
}

}  // namespace

// static
ListUpdater& ListUpdater::Get() {
  static base::NoDestructor<ListUpdater> instance;
  return *instance;
}

ListUpdater::ListUpdater()
    : hour_(base::Hours(1)),
      file_task_runner_(base::ThreadPool::CreateSequencedTaskRunner(
          {base::MayBlock(), base::TaskPriority::BEST_EFFORT,
           base::TaskShutdownBehavior::BLOCK_SHUTDOWN})) {
  DETACH_FROM_SEQUENCE(sequence_checker_);
#if !defined(OFFICIAL_BUILD)
  const base::CommandLine& command_line =
      *base::CommandLine::ForCurrentProcess();
  if (command_line.HasSwitch(kServerSwitch)) {
    server_ = GURL(command_line.GetSwitchValueASCII(kServerSwitch));
  }
  int seconds = 0;
  if (base::StringToInt(command_line.GetSwitchValueASCII(kHourSwitch),
                        &seconds) &&
      seconds > 0) {
    hour_ = base::Seconds(seconds);
  }
#endif
}

ListUpdater::~ListUpdater() = default;

void ListUpdater::Start() {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  if (started_ || !base::FeatureList::IsEnabled(kBoneAdblockListUpdates)) {
    return;
  }
  std::optional<base::FilePath> dir = ListsDir();
  if (!dir) {
    return;
  }
  started_ = true;
  dir_ = *dir;
  if (server_.is_valid() || hour_ != base::Hours(1)) {
    LOG(WARNING) << "Bone adblock: list updates from "
                 << (server_.is_valid() ? server_.spec() : "the list hosts")
                 << ", one hour = " << hour_;
  }
  not_before_ = base::Time::Now() + Hours(kStartupDelayHours) +
                base::RandTimeDeltaUpTo(Hours(kStartupDelayHours));
  busy_ = true;
  // Checking the saved copies reads and hashes a few MB: not during startup.
  base::SequencedTaskRunner::GetCurrentDefault()->PostDelayedTask(
      FROM_HERE,
      base::BindOnce(
          [](base::WeakPtr<ListUpdater> self) {
            if (!self) {
              return;
            }
            self->file_task_runner_->PostTaskAndReplyWithResult(
                FROM_HERE, base::BindOnce(&LoadState, self->dir_),
                base::BindOnce(&ListUpdater::OnLoaded, self));
          },
          weak_factory_.GetWeakPtr()),
      Hours(kStartupDelayHours));
}

void ListUpdater::OnLoaded(Loaded loaded) {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  states_ = std::move(loaded.states);
  const base::Time now = base::Time::Now();
  for (const BundledList& list : kBundledLists) {
    if (!Updatable(list)) {
      continue;
    }
    ListState& state = states_[list.id];
    if (state.file.empty()) {
      // The bundled copy is in use.
      state.fetched = BundledTime();
      state.rules = list.rules;
      state.expires_hours = list.expires_hours;
      if (state.next.is_null()) {
        state.next = BundledTime() + Interval(state);
      }
    }
    // A clock that jumped back, or a state saved with another test clock.
    state.next = std::min(state.next, now + Interval(state));
    VLOG(1) << "Bone adblock: " << list.id << ": "
            << (state.file.empty() ? std::string("bundled") : state.file)
            << ", " << state.rules << " rules, checked "
            << (state.checked.is_null() ? std::string("never")
                                        : base::ToString(now - state.checked) +
                                              " ago")
            << ", next in " << (state.next - now) << ", " << state.failures
            << " failures" << (state.last_error.empty() ? "" : ", last: ")
            << state.last_error;
  }
  busy_ = false;
  if (loaded.copies_dropped) {
    main_changed_ = documents_changed_ = true;
    busy_ = true;
    Rebuild();
    return;
  }
  Schedule();
}

void ListUpdater::Schedule() {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  if (busy_) {
    return;
  }
  base::Time next = base::Time::Max();
  for (const auto& [id, state] : states_) {
    next = std::min(next, state.next);
  }
  if (next.is_max()) {
    return;
  }
  next = std::max(next, not_before_);
  VLOG(1) << "Bone adblock: next list check in "
          << (next - base::Time::Now());
  timer_.Start(FROM_HERE, next,
               base::BindOnce(&ListUpdater::OnTimer, base::Unretained(this)));
}

void ListUpdater::OnTimer() {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  const base::Time now = base::Time::Now();
  if (network::NetworkConnectionTracker* tracker =
          content::GetNetworkConnectionTracker();
      tracker && tracker->IsOffline()) {
    VLOG(1) << "Bone adblock: offline, lists checked later";
    not_before_ = now + Hours(kOfflineRetryHours);
    Schedule();
    return;
  }
  // Lists due soon come along, so checks bunch into few wake-ups.
  for (const BundledList& list : kBundledLists) {
    auto it = states_.find(list.id);
    if (it != states_.end() &&
        it->second.next <= now + Interval(it->second) / 10) {
      queue_.push_back(list.id);
    }
  }
  if (queue_.empty()) {
    Schedule();
    return;
  }
  busy_ = true;
  changed_ = unchanged_ = failed_ = 0;
  unreachable_hosts_.clear();
  FetchNext();
}

void ListUpdater::FetchNext() {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  if (queue_.empty()) {
    FinishRound();
    return;
  }
  id_ = queue_.front();
  queue_.pop_front();
  urls_ = UrlsFor(id_);
  url_index_ = 0;
  StartRequest();
}

void ListUpdater::StartRequest() {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  const GURL url(urls_[url_index_]);
  if (!Allowed(url)) {
    TryNextUrl("not HTTPS");
    return;
  }
  // A host that did not answer this round (no network behind the Wi-Fi, a
  // blocked host) is not waited on again for each of its lists.
  if (unreachable_hosts_.contains(std::string(url.host()))) {
    TryNextUrl("host did not answer this round");
    return;
  }
  const ListState& state = states_[id_];
  auto request = std::make_unique<network::ResourceRequest>();
  request->url = url;
  request->method = net::HttpRequestHeaders::kGetMethod;
  // No cookies sent or stored; the HTTP cache is skipped so the validators
  // below are the only ones (and no "no-cache" reaches the list's CDN).
  request->credentials_mode = network::mojom::CredentialsMode::kOmit;
  request->load_flags = net::LOAD_DISABLE_CACHE;
  // SetHeader CHECKs its values; the validators are checked when read
  // (SafeValidator), and once more here.
  if (state.url == url.spec()) {
    if (!state.etag.empty() && net::HttpUtil::IsValidHeaderValue(state.etag)) {
      request->headers.SetHeader(net::HttpRequestHeaders::kIfNoneMatch,
                                 state.etag);
    }
    if (!state.last_modified.empty() &&
        net::HttpUtil::IsValidHeaderValue(state.last_modified)) {
      request->headers.SetHeader(net::HttpRequestHeaders::kIfModifiedSince,
                                 state.last_modified);
    }
  }
  scoped_refptr<network::SharedURLLoaderFactory> factory =
      g_browser_process ? g_browser_process->shared_url_loader_factory()
                        : nullptr;
  if (!factory) {
    TryNextUrl("no network");
    return;
  }
  loader_ =
      network::SimpleURLLoader::Create(std::move(request), kTrafficAnnotation);
  loader_->SetTimeoutDuration(kRequestTimeout);
  loader_->SetRetryOptions(1,
                           network::SimpleURLLoader::RETRY_ON_NETWORK_CHANGE);
  loader_->SetOnRedirectCallback(base::BindRepeating(
      &ListUpdater::OnRedirect, weak_factory_.GetWeakPtr()));
  loader_->DownloadToFile(
      factory.get(),
      base::BindOnce(&ListUpdater::OnDownloaded, weak_factory_.GetWeakPtr()),
      dir_.AppendASCII(id_ + kDownloadSuffix), kMaxListBytes);
}

void ListUpdater::OnRedirect(const GURL& url_before_redirect,
                             const net::RedirectInfo& redirect_info,
                             const network::mojom::URLResponseHead& head,
                             std::vector<std::string>* removed_headers) {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  // Lists may run scriptlets in every page: HTTPS all the way, or nothing.
  if (Allowed(redirect_info.new_url)) {
    return;
  }
  // Deleting the loader cancels the request; it does not call back.
  loader_.reset();
  base::SequencedTaskRunner::GetCurrentDefault()->PostTask(
      FROM_HERE,
      base::BindOnce(&ListUpdater::TryNextUrl, weak_factory_.GetWeakPtr(),
                     "redirected to " +
                         std::string(redirect_info.new_url.scheme()) + ":"));
}

void ListUpdater::OnDownloaded(base::FilePath path) {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  std::unique_ptr<network::SimpleURLLoader> loader = std::move(loader_);
  const net::HttpResponseHeaders* headers =
      loader->ResponseInfo() ? loader->ResponseInfo()->headers.get() : nullptr;
  const int code = headers ? headers->response_code() : 0;
  // Last-Modified is a date with a comma: read it as one value, not a list.
  etag_ = last_modified_ = std::string();
  if (headers) {
    etag_ = SafeValidator(
        headers->EnumerateHeader(nullptr, "ETag").value_or(""));
    last_modified_ = SafeValidator(
        headers->EnumerateHeader(nullptr, "Last-Modified").value_or(""));
  }
  if (code == 304) {
    ListState& state = states_[id_];
    VLOG(1) << "Bone adblock: " << id_ << " unchanged (304) at "
            << urls_[url_index_];
    state.checked = base::Time::Now();
    state.failures = 0;
    state.last_error.clear();
    if (!etag_.empty()) {
      state.etag = etag_;
    }
    if (!last_modified_.empty()) {
      state.last_modified = last_modified_;
    }
    state.next = state.checked + Jitter(Interval(state));
    ++unchanged_;
    FinishList();
    return;
  }
  if (path.empty()) {
    if (!headers) {
      unreachable_hosts_.insert(std::string(GURL(urls_[url_index_]).host()));
    }
    TryNextUrl(code && loader->NetError() == net::ERR_HTTP_RESPONSE_CODE_FAILURE
                   ? base::StringPrintf("HTTP %d", code)
                   : net::ErrorToShortString(loader->NetError()));
    return;
  }
  const BundledList* list = FindBundledList(id_);
  const ListState& state = states_[id_];
  file_task_runner_->PostTaskAndReplyWithResult(
      FROM_HERE,
      base::BindOnce(&Validate, dir_, path, id_, list->own_scriptlets,
                     state.rules,
                     state.file.empty() ? std::string(list->sha256)
                                        : state.sha256,
                     state.rejected_sha256),
      base::BindOnce(&ListUpdater::OnValidated, weak_factory_.GetWeakPtr()));
}

void ListUpdater::OnValidated(Validation validation) {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  if (!validation.ok) {
    TryNextUrl("rejected: " + validation.error);
    return;
  }
  const base::Time now = base::Time::Now();
  // A new copy is taken only once an engine has been built with it
  // (OnRebuilt); until then the one in use stays, in memory and on disk.
  ListState updated = states_[id_];
  updated.url = urls_[url_index_];
  updated.etag = etag_;
  updated.last_modified = last_modified_;
  updated.checked = now;
  updated.failures = 0;
  updated.last_error.clear();
  if (validation.same) {
    VLOG(1) << "Bone adblock: " << id_ << " unchanged (same bytes) at "
            << updated.url;
    ++unchanged_;
  } else {
    LOG(INFO) << "Bone adblock: " << id_ << " downloaded from " << updated.url
              << ", " << updated.rules << " -> " << validation.rules
              << " rules";
    updated.file = validation.file;
    updated.sha256 = validation.sha256;
    updated.rules = validation.rules;
    updated.expires_hours = validation.expires_hours;
    updated.fetched = now;
    updated.rejected_sha256.clear();
    main_changed_ = true;
    documents_changed_ |= FindBundledList(id_)->documents;
    ++changed_;
  }
  updated.next = now + Jitter(Interval(updated));
  if (validation.same) {
    states_[id_] = std::move(updated);
  } else {
    pending_[id_] = std::move(updated);
  }
  FinishList();
}

void ListUpdater::TryNextUrl(std::string error) {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  LOG(WARNING) << "Bone adblock: " << id_ << " not updated from "
               << urls_[url_index_] << ": " << error;
  if (++url_index_ < urls_.size()) {
    StartRequest();
    return;
  }
  ListState& state = states_[id_];
  state.failures = std::min(state.failures + 1, kMaxFailures);
  state.last_error = std::move(error);
  state.next = base::Time::Now() +
               std::min(Backoff(state.failures), Interval(state));
  // The copy in use, bundled or downloaded earlier, stays.
  ++failed_;
  FinishList();
}

void ListUpdater::FinishList() {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  SaveState();
  FetchNext();
}

void ListUpdater::FinishRound() {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  LOG(INFO) << "Bone adblock: lists checked, " << changed_ << " updated, "
            << unchanged_ << " unchanged, " << failed_ << " failed";
  if (main_changed_ || documents_changed_) {
    Rebuild();
    return;
  }
  busy_ = false;
  Schedule();
}

void ListUpdater::Rebuild() {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  ListCopies copies;
  for (const ListStates* states : {&states_, &pending_}) {
    for (const auto& [id, state] : *states) {
      if (!state.file.empty()) {
        copies[id] = {dir_.AppendASCII(state.file), state.sha256};
      }
    }
  }
  // Low priority: the old engine keeps blocking meanwhile.
  base::ThreadPool::PostTaskAndReplyWithResult(
      FROM_HERE,
      {base::MayBlock(), base::TaskPriority::BEST_EFFORT,
       base::TaskShutdownBehavior::SKIP_ON_SHUTDOWN},
      base::BindOnce(&BuildEngines, std::move(copies), main_changed_,
                     documents_changed_),
      base::BindOnce(&ListUpdater::OnRebuilt, weak_factory_.GetWeakPtr()));
  main_changed_ = documents_changed_ = false;
}

void ListUpdater::OnRebuilt(Engines engines) {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  if (engines.ok()) {
    for (auto& [id, state] : pending_) {
      states_[id] = std::move(state);
    }
    AdblockService& service = AdblockService::Get();
    service.task_runner()->PostTask(
        FROM_HERE, base::BindOnce(&AdblockService::ReplaceEngines,
                                  base::Unretained(&service),
                                  std::move(engines.main),
                                  std::move(engines.documents)));
  } else {
    // Blocking goes on with the engines and lists in use. The new copies are
    // not tried again; the next version of each list is.
    const base::Time now = base::Time::Now();
    for (const auto& [id, update] : pending_) {
      LOG(ERROR) << "Bone adblock: " << id << " copy not taken, the engine "
                 << "could not be built with it";
      ListState& state = states_[id];
      state.failures = std::min(state.failures + 1, kMaxFailures);
      state.last_error = "engine build failed";
      state.rejected_sha256 = update.sha256;
      state.next = now + std::min(Backoff(state.failures), Interval(state));
    }
    // Freeing an engine takes a while; not on the UI thread.
    base::ThreadPool::PostTask(
        FROM_HERE,
        {base::TaskPriority::BEST_EFFORT,
         base::TaskShutdownBehavior::SKIP_ON_SHUTDOWN},
        base::DoNothingWithBoundArgs(std::move(engines)));
  }
  pending_.clear();
  SaveState();
  std::set<std::string> keep;
  for (const auto& [id, state] : states_) {
    if (!state.file.empty()) {
      keep.insert(state.file);
    }
  }
  file_task_runner_->PostTask(
      FROM_HERE, base::BindOnce(&DeleteUnused, dir_, std::move(keep)));
  busy_ = false;
  Schedule();
}

void ListUpdater::SaveState() {
  DCHECK_CALLED_ON_VALID_SEQUENCE(sequence_checker_);
  file_task_runner_->PostTask(
      FROM_HERE, base::BindOnce(base::IgnoreResult(&WriteListStates), dir_,
                                states_));
}

std::vector<std::string> ListUpdater::UrlsFor(const std::string& id) const {
  if (server_.is_valid()) {
    return {server_.Resolve(id + kCopySuffix).spec()};
  }
  return base::SplitString(FindBundledList(id)->update_urls, " ",
                           base::TRIM_WHITESPACE, base::SPLIT_WANT_NONEMPTY);
}

base::TimeDelta ListUpdater::Interval(const ListState& state) const {
  const double hours =
      state.expires_hours > 0 ? state.expires_hours : kDefaultIntervalHours;
  return Hours(std::clamp(hours, kMinIntervalHours, kMaxIntervalHours));
}

bool ListUpdater::Allowed(const GURL& url) const {
  if (url.SchemeIs(url::kHttpsScheme)) {
    return true;
  }
  // Dev builds: the local test server, which is plain HTTP.
  return server_.is_valid() &&
         url::Origin::Create(url).IsSameOriginWith(server_);
}

base::TimeDelta ListUpdater::Backoff(int failures) const {
  const double hours =
      kBackoffHours * (1 << std::clamp(failures - 1, 0, 10));
  return Jitter(Hours(std::min(hours, kMaxIntervalHours)));
}

base::TimeDelta ListUpdater::Hours(double hours) const {
  return hour_ * hours;
}

}  // namespace bone::adblock
