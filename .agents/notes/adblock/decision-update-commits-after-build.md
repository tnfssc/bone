---
name: A downloaded list is taken only after an engine builds with it; a build that never returns drops it
description: Why ListUpdater keeps new copies pending until the rebuild succeeds, what the building.json marker does after a crash or kill mid-build, and the fallback to bundled lists at startup (review 2 item C4, decided 2026-12-10 by an agent while the owner was away)
---

Decided 2026-12-10 by the agent fixing review 2; the owner was away. Code: `list_updater.cc` (`pending_`,
`OnRebuilt`), `engine_loader.cc` (marker around the build), `adblock_service.cc` (`AcceptedCopies`, `LoadEngine`),
`list_state.cc` (`RejectUnfinishedBuild`).

The rule this keeps: a failed or half-finished update never leaves less blocking than the bundled lists.

Before: `OnValidated` wrote the new copy into `state.json` at once; the rebuild came after the round, and
`OnRebuilt` deleted the old copy whatever the build returned. A copy the engine could not be built from was then
the one `state.json` named, and the next start had no engine at all (`LoadEngineFromLists` → nullopt). Today
`add_filter_list` only fails on invalid UTF-8, which `Validate` already refuses
([finding-parse-accepts-garbage.md](finding-parse-accepts-garbage.md)), so this needed a future adblock-rust or a
bug of Bone's; the worse, untested case was a crash (Rust panics abort; an OOM) while parsing a hostile list, which
repeated about a minute after every start, when the updater fetched the same bytes again.

Now:
- **Pending until built.** A changed list's new state sits in `pending_`; the rebuild uses committed and pending
  copies; only `Engines::ok()` (each engine that was asked for came back) moves pending into `states_`, saves
  `state.json` and lets `DeleteUnused` remove the old copy. On failure the engines in use stay, the new copies are
  deleted, the list counts a failure and its sha256 goes into `rejected_sha256`, so the same bytes are refused
  without another build ("an engine build failed on this copy before"); the list's next version is tried normally.
  A kill before the build finishes leaves `state.json` as it was; the new file is swept at the next start.
- **Marker.** `LoadEngineFromLists` writes `bone_adblock_lists/building.json` (list id → sha256 of each copy it
  uses) before it preprocesses and parses copies on a DAT-cache miss, and deletes it when the build returns. One
  found by `AcceptedCopies` at the next start means the process died inside the build. Copies in it that
  `state.json` does not name (an update's new copies) get `rejected_sha256`; if all of them were in use (a startup
  build died, e.g. a new adblock-rust choking on an old copy), all are dropped back to the bundled lists. Then the
  engine is built.
- **Startup fallback.** If an engine still cannot be built with the copies, `LoadEngine` builds it from the bundled
  lists alone.

Cost: a kill during a rebuild (Android killing the app in the background, 1-3 s window) rejects that version of the
lists that changed; they stay on their previous copy until the maintainers publish the next one (hours for
quick-fixes, a day or so for EasyList). A kill during a startup cache-miss build drops all copies to bundled. Both
are rare and both stay at or above the bundled floor. A refused copy is still downloaded at each back-off step
(30 min doubling, capped at the list's interval) until the list changes, since its validators are not kept; at
most ~5 full downloads a day for one list. Not chosen: retry counters per copy (more state for a case
that costs one list version).

Seen on the emulator 2026-12-10 [device, dev-x64, `bone_audit`, local list server, hour = 10 s]: a 6.7 MB
quick-fixes download, app force-stopped 2 s into its rebuild; next start logged "an engine build with downloaded
lists did not finish, dropping its new copies", loaded the previous copy's engine from the DAT cache (probe rule
still applied), and each later fetch of those bytes was "rejected: an engine build failed on this copy before". The
build-failure branch of `OnRebuilt` (adblock-rust refusing lists) could not be triggered from outside and was only
read; the marker logic is unit-tested (`list_state_unittest.cc`).
