---
name: Google Play autopublish
description: Why tags publish to closed testing through a small script and keyless login, and what was compared (2027-01-01)
---

- A `v*` tag publishes to closed testing; production is promoted in Play Console, so users get the bundle testers ran.
- T3 Code (`pingdotgg/t3code`, read 2027-01-01) builds on merge, runs `eas submit` to the `internal` track. It also
  has a closed beta; no workflow moves builds there, so that step is presumably manual (inferred). Same shape here. EAS itself is for Expo apps and doesn't fit Chromium.
- Kept from T3: the job that runs build scripts gets no publishing credentials; a fresh job does.
- Login is Workload Identity Federation, which Google's auth action recommends over service account key files.
- `scripts/ci/play_publish.py` instead of `r0adkll/upload-google-play`: five API calls, no third-party code beside the
  token.
- This moves the upload key into GitHub (`google-play` environment, `v*` tags and `main` only). Before, it stayed on the
  owner's Mac. Play App Signing holds the real key, so a leaked upload key can be reset.
- The Play build is a separate workflow from `release.yml`: both builds use the same artifact names.
- Access set up 2027-01-01. Names are in `docs/PLAY_STORE.md`. The login is tied to the numeric repository id and the
  environment, so a renamed or re-created repo, a fork or another workflow without the environment can't use it.
- The service account can't release to production on purpose: a bad tag or a compromised workflow stops at testers.
- A workload identity pool can't be created in the first minutes of a new Google Cloud project
  (`IAM_PERMISSION_DENIED` for the owner); the same command worked later. Delayed permissions, inferred.
