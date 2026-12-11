// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#ifndef BONE_ADBLOCK_LIST_UPDATER_H_
#define BONE_ADBLOCK_LIST_UPDATER_H_

#include <deque>
#include <memory>
#include <optional>
#include <set>
#include <string>
#include <vector>

#include "base/files/file_path.h"
#include "base/memory/scoped_refptr.h"
#include "base/memory/weak_ptr.h"
#include "base/no_destructor.h"
#include "base/sequence_checker.h"
#include "base/task/sequenced_task_runner.h"
#include "base/time/time.h"
#include "base/timer/wall_clock_timer.h"
#include "bone/adblock/list_state.h"
#include "url/gurl.h"

namespace net {
struct RedirectInfo;
}

namespace network {
class SimpleURLLoader;
namespace mojom {
class URLResponseHead;
}
}

namespace bone::adblock {

// Keeps the bundled filter lists current by fetching each from its own public
// URL (lists.json "update_urls"), the way uBlock Origin does; Bone runs no
// server (adblock/decision-list-updates-from-source.md).
//
// Each list is checked when its own `! Expires:` says (at least 4 hours, at
// most 7 days apart, 5 days if it says nothing), with conditional requests,
// one request at a time, and a doubling back-off after failures. A downloaded
// copy replaces the bundled list only if it looks like a filter list, its
// `!#if` blocks balance and it kept at least half its rules; otherwise the
// copy in use (the bundled one at worst) stays. After a round with changes,
// the engines are rebuilt on a background thread and swapped into
// AdblockService; protection never pauses. New copies are taken (state.json)
// only once that build succeeded. Lists come over HTTPS only, redirects
// included.
//
// UI thread. Files live in <user-data>/bone_adblock_lists (list_state.h).
class ListUpdater {
 public:
  static ListUpdater& Get();

  ListUpdater(const ListUpdater&) = delete;
  ListUpdater& operator=(const ListUpdater&) = delete;

  // Called once the engine has first loaded. Reads the saved state and
  // schedules the first check about a minute later (never during startup).
  void Start();

  // Results of the steps that run off the UI thread (list_updater.cc).
  struct Loaded;
  struct Validation;
  struct Engines;

 private:
  friend class base::NoDestructor<ListUpdater>;

  ListUpdater();
  ~ListUpdater();

  void OnLoaded(Loaded loaded);
  void Schedule();
  void OnTimer();
  void FetchNext();
  void StartRequest();
  void OnRedirect(const GURL& url_before_redirect,
                  const net::RedirectInfo& redirect_info,
                  const network::mojom::URLResponseHead& head,
                  std::vector<std::string>* removed_headers);
  void OnDownloaded(base::FilePath path);
  void OnValidated(Validation validation);
  void TryNextUrl(std::string error);
  void FinishList();
  void FinishRound();
  void Rebuild();
  void OnRebuilt(Engines engines);
  void SaveState();

  std::vector<std::string> UrlsFor(const std::string& id) const;
  // Whether a list may be fetched from `url`, the first or a redirect: HTTPS
  // only (dev builds: or the test server).
  bool Allowed(const GURL& url) const;
  base::TimeDelta Interval(const ListState& state) const;
  base::TimeDelta Backoff(int failures) const;
  // `hours` of wall time, or of the shortened test clock.
  base::TimeDelta Hours(double hours) const;

  // Dev builds: lists come from `server_` + "<id>.txt" and an hour lasts
  // `hour_` (command-line switches, see list_updater.cc).
  GURL server_;
  base::TimeDelta hour_;

  scoped_refptr<base::SequencedTaskRunner> file_task_runner_;
  base::FilePath dir_;
  // What is in use: state.json.
  ListStates states_;
  // Copies downloaded this round, taken into `states_` once the engines are
  // rebuilt with them.
  ListStates pending_;
  bool started_ = false;
  bool busy_ = false;
  base::Time not_before_;
  base::WallClockTimer timer_;

  // The round in progress.
  std::deque<std::string> queue_;
  std::string id_;
  std::vector<std::string> urls_;
  size_t url_index_ = 0;
  std::unique_ptr<network::SimpleURLLoader> loader_;
  // Hosts that gave no response this round.
  std::set<std::string> unreachable_hosts_;
  std::string etag_;
  std::string last_modified_;
  bool main_changed_ = false;
  bool documents_changed_ = false;
  int changed_ = 0;
  int unchanged_ = 0;
  int failed_ = 0;

  SEQUENCE_CHECKER(sequence_checker_);
  base::WeakPtrFactory<ListUpdater> weak_factory_{this};
};

}  // namespace bone::adblock

#endif  // BONE_ADBLOCK_LIST_UPDATER_H_
