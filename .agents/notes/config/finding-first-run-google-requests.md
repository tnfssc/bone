---
name: First-run requests to Google
description: What a clean Bone 0.3.9 profile sends to Google in its first 80 seconds, from a net log (2026-12-26); the privacy page and Play data safety answers depend on it
---

Seen with `--log-net-log` on an Android 15 arm64 emulator, clean profile, opening only example.com [device]:

- `update.googleapis.com` and `edgedl.me.gvt1.com`: Chromium's component updater.
- `www.googleapis.com/certificateprovisioning/v1/devicecertificates/create`, user agent "Widevine CDM": device
  provisioning, sent twice without any protected video being opened.
- `accounts.google.com/ListAccounts`: sent although Google sign-in is off (`kSigninAllowed = false`).
- `clients2.google.com/time/1/current`: network time.

Not covered: anything later than 80 seconds, push messaging, and usage or crash reporting when turned on.
If one of these is turned off, update `web/privacy.html` and the data safety row in `docs/PLAY_STORE.md`.
