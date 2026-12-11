---
name: Filter lists update straight from their public sources
description: Stage 4 updater decision (2026-12-10, made by the orchestrating agent while the owner was away; owner can reverse): no Bone-run CI or bucket, each list is fetched on device from its own URL
---

Decided 2026-12-10 by the orchestrating agent, not by the owner. The owner had been asked earlier where list
updates should be hosted and never answered; they then left for eight hours with "make sane decisions and move
forward". Built the same day: [stage4-status.md](stage4-status.md).

Decision: Bone fetches each bundled filter list from the list's own public URL (the ones in `src/adblock/data/
lists.json`), on a timer, the way uBlock Origin does. Bone runs no CI job, bucket or signing key for lists. This
replaces the "CI job publishes a signed bundle to a static bucket" plan in `integration-plan.md` (stage 4).

Why: the bundled lists go stale fast (uBO quick-fixes says "Expires: 8 hours", so YouTube blocking rots within
hours of a build), and hosting is the one thing a single owner plus agents cannot keep alive unattended. Fetching
from source needs nothing from Bone after the APK ships.

What it gives up, to be weighed again before a public release:
- No signature of Bone's own: integrity is TLS to the list host, same as uBO. A compromised list host can push
  rules to users.
- The list hosts see the user's IP on each fetch. No cookies or identifiers should be sent.
- Scriptlet resources (`resources.json`) are built with node at build time and cannot be rebuilt on device, so a
  list update can reference a scriptlet the APK does not have. Lists update between releases; resources update
  with the APK.
- A list host that disappears or changes format silently stops that list updating; the bundled copy stays as the
  floor.

Constraints for the build: conditional requests, a floor on the interval and backoff so Bone never hammers a host;
a fetched list replaces the bundled one only if it parses and is not absurdly smaller; the bundled copy is the
fallback; Bone-owned lists (the YouTube background-play rule) never come from the network.
