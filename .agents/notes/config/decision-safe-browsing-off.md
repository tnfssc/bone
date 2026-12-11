---
name: Safe Browsing pref defaults to off
description: Provisional call (2026-12-10, an agent while the owner was away) to default safebrowsing.enabled to false; what Safe Browsing does in Bone's build (nothing protective, a few Google pings), what turning it off loses, and how to reverse (review 2 items S2/P3)
---

Provisional, decided 2026-12-10 by the agent fixing review 2; the owner was away. Reverse: delete the
`kSafeBrowsingEnabled` line in `src/browser/bone_pref_defaults.cc` (and un-hide the settings rows in
`BoneSettings.HIDDEN`).

Context: the owner's call (provisional) was to hide Safe Browsing's settings and block malware/phishing pages with
Bone's own lists and page ([../adblock/decision-top-level-block-page.md](../adblock/decision-top-level-block-page.md)),
after the audit saw `testsafebrowsing.appspot.com` load with no warning
([chrome-surface-audit.md](chrome-surface-audit.md)). The pref itself stayed at upstream's `true`, with no UI left
to change it.

What Safe Browsing does in this build [read, Chromium 159, unless marked]:
- Android uses `safe_browsing_mode = 2`: no local database, every URL check goes to `RemoteSafeBrowsingDatabaseManager`
  and the Java `SafeBrowsingApiHandler` (`components/safe_browsing/buildflags.gni:23`,
  `services_delegate_android.cc:65`). Public Chromium never sets that handler (only tests call
  `SafeBrowsingApiBridge.setSafeBrowsingApiHandler`); a check then fails as non-recoverable and answers
  `SB_THREAT_TYPE_SAFE` (`safe_browsing_api_handler_bridge.cc:539-546`), and later checks are answered safe at once.
  So navigation, subresource, download and subresource-filter checks never flag anything. This is why the audit saw
  no interstitial.
- Hash-prefix real-time lookups need `GOOGLE_CHROME_BRANDING`; full-URL real-time lookups need Enhanced or
  "make searches and browsing better" (off). Client-side phishing detection has no model: the model download needs
  Google's internal API key. APK download pings are behind `kMaliciousApkDownloadCheck`, disabled.
- What still runs with the pref on, all to Google: PhishGuard pings to `sb-ssl.google.com/.../clientreport/login`
  on saved-password reuse and on OTP fields (`chrome_password_protection_service.cc:1761-1772`, `kOtpPhishGuard` on;
  saved-password reuse needs a password store, which Bone lacks, OTP [inferred] may fire), and full-hash lookups to
  `safebrowsing.googleapis.com` for origins on the Crowd Deny list when they ask for notifications (sent with the
  dummy API key, likely refused [inferred]).

So it protects nothing and its only live effects are requests to Google, against Bone's intent. Off matches the
hidden settings and stops those requests. Seen on the emulator: none (the requests need a password reuse, an OTP
field or a Crowd-Deny-listed site; not exercised).

What off costs [read]: Chromium's own "block JavaScript optimizers on unfamiliar sites" option needs Safe Browsing on
(`site_familiarity_utils.cc:46`); it is off by default anyway (`kMigrateToBlockV8OptimizerOnUnfamiliarSites`
disabled, the ESB path needs Enhanced). Safety Hub's "Safe Browsing is off" card would show, but Safety check is
hidden. Subresource filter and the abusive-popup blocker are inert either way (both wait for a Safe Browsing match).
Bone's own blocking (`DocumentThrottle`, the ad-block engines) does not read this pref.

Research for this note was done by a sub-agent reading source; the fail-open path, the PhishGuard gate and the
site-familiarity gate were re-read by the deciding agent.
