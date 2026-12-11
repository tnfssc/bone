---
name: All telemetry and network suggestions opt-in by default
description: Owner decision (2026-12-11) — search suggestions, speculative preloading, hyperlink auditing, and all reporting/telemetry prefs default to off
---

Owner requirement (2026-12-11): every telemetry, reporting, keystroke-suggestion, and speculative-network feature in Bone must be strictly opt-in (off by default).

## Profile pref defaults (`src/browser/bone_pref_defaults.cc`) [read in source]

All set via `PrefRegistrySimple::SetDefaultPrefValue()` in `bone::SetProfilePrefDefaults()` after Chromium registers its profile prefs:

- `::prefs::kSearchSuggestEnabled = false` — "Improve search suggestions" (omnibox keystrokes are not sent to Brave/search engine unless the user toggles it on in Settings > Privacy and security).
- `::prefs::kNetworkPredictionOptions = 2` (`NetworkPredictionOptions::kDisabled`) — "Preload pages" off (no speculative DNS/HTTP preloads of unclicked links).
- `::prefs::kEnableHyperlinkAuditing = false` — `<a ping>` beacon telemetry off.
- `embedder_support::kAlternateErrorPagesEnabled = false` — Link Doctor alternate error page lookups off.
- `unified_consent::prefs::kUrlKeyedAnonymizedDataCollectionEnabled = false` — "Make searches and browsing better" off.
- `::prefs::kSafeBrowsingScoutReportingEnabled = false` — Safe Browsing extended reporting off.
- `::prefs::kUserFeedbackAllowed = false` — Google feedback reporting off.
- `payments::kCanMakePaymentEnabled = false` — sites cannot probe saved payment methods unless opted in.
- `::prefs::kPrivacySandboxM1TopicsEnabled = false`, `kPrivacySandboxM1FledgeEnabled = false`, `kPrivacySandboxM1AdMeasurementEnabled = false` — Privacy Sandbox ad APIs off.

## Local / Android usage & crash reporting [read in source]

- `PrivacyPreferencesManagerImpl.isUsageAndCrashReportingPermittedByUser()` already defaults to `false` (`ChromePreferenceKeys.PRIVACY_METRICS_REPORTING_PERMITTED_BY_USER`), and Bone skips Google's First-Run Experience so it is never enabled silently.
