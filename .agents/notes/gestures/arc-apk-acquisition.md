---
name: Arc Search APK acquisition
description: Arc Search Android APK is gone from public mirrors (DMCA); the copy we have is an owner-supplied, re-signed and patched 1.12.0 base split (checked 2026-12-09)
---

Package id `company.thebrowser.arc`, confirmed from the Play listing. On 2026-12-09 Play still serves v1.12.11,
updated Oct 19, 2026. Delisting is due 2026-12-22.

Public mirrors no longer have it:
- APKMirror: HTTP 451. Page says the app was removed after a DMCA takedown by The Browser Company of New York, Inc.
- APKPure: 410 on the download page; `d.apkpure.com/b/{APK,XAPK}/company.thebrowser.arc` returns 404.
- iodroid: 410. Uptodown: 404 (Android listing gone; iOS listing only). Aptoide API: "not found".
- soft112 only links to Play. apkz and Aptoide web sit behind a Cloudflare JS challenge; apkcombo fails TLS from
  this network. Wayback CDX holds no archived Arc APK at the APKPure, APKCombo or Uptodown download hosts.

What we have: the owner supplied `reference/arc/apk/company.thebrowser.arc_1.12.0_81.apk` (1.12.0 build 81, sha256
`28ae20d9b776f6535b569f1ffd93cad6bdade5c91025a4fb5045e5ca258ee5da`, source unknown). It is **not a genuine Play
build**:
- Signed only with the public AOSP test key (`CN=Android, O=Android, EMAILADDRESS=android@android.com`, cert
  SHA-256 `a40da80a59d170caa950cf15c18c454d47a39b26989d8b640ecd745ba71bf5dc`). Anyone can sign with it, so the
  signature says nothing about origin. No second copy exists to compare.
- Modified: two injected dex files fake Google Play licensing responses, and binder `enforceInterface` calls in the
  main dex are redirected to them. Nothing else injected was found, but the rest cannot be proven stock.
- Base split only (no native libs, no density resources). It runs only with a hand-made companion split; see
  `arc-android-teardown.md` "Test setup and caveats".

Treat it as untrusted: emulator only (`bone_arc` AVD), never on a real device with accounts.

A genuine copy still needs Google Play with a signed-in account (the `bone_arc` AVD has the Play image; Play shows
only "Sign in", `reference/arc/screens/00-play-store-signin-required.png`); then `adb shell pm path` + `adb pull`
gets all splits. Anonymous Play download tools (Aurora token dispenser, apkeep) were deliberately not used: against
Play's terms; ruled out for this project on 2026-12-09.
