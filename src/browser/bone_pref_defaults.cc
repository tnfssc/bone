// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#include "bone/browser/bone_pref_defaults.h"

#include "base/values.h"
#include "build/build_config.h"
#include "chrome/common/pref_names.h"
#include "components/autofill/core/common/autofill_prefs.h"
#include "components/content_settings/core/browser/cookie_settings.h"
#include "components/content_settings/core/common/pref_names.h"
#include "components/embedder_support/pref_names.h"
#include "components/password_manager/core/common/password_manager_pref_names.h"
#include "components/payments/core/payment_prefs.h"
#include "components/prefs/pref_registry_simple.h"
#include "components/privacy_sandbox/privacy_sandbox_prefs.h"
#include "components/safe_browsing/core/common/safe_browsing_prefs.h"
#include "components/signin/public/base/signin_pref_names.h"
#include "components/translate/core/browser/translate_pref_names.h"
#include "components/unified_consent/pref_names.h"

#if BUILDFLAG(IS_ANDROID)
#include "components/feed/core/shared_prefs/pref_names.h"
#endif

namespace bone {

void SetProfilePrefDefaults(PrefRegistrySimple* registry) {
  // "Allow Chrome sign-in" off in Settings > Google services. Every Android
  // sign-in and sync promo (NTP, bookmarks, recent tabs, settings row) checks
  // it through SigninManager.isSigninAllowed(); unmanaged and false, the
  // settings row is hidden rather than shown as "disabled by administrator".
  registry->SetDefaultPrefValue(::prefs::kSigninAllowed, base::Value(false));

  // Third-party cookies blocked everywhere, not only in incognito (upstream's
  // default). Bone ships an ad blocker and leans private; an embedded sign-in
  // that breaks can be allowed per site (Site settings > Third-party
  // cookies). Provisional, the owner's call (chrome-surface-audit.md).
  registry->SetDefaultPrefValue(
      ::prefs::kCookieControlsMode,
      base::Value(static_cast<int>(
          content_settings::CookieControlsMode::kBlockThirdParty)));

  // All telemetry, keystroke reporting, speculative preloading, and background
  // pings are strictly opt-in (off by default).
  // "Improve search suggestions": do not send omnibox keystrokes until opted in.
  registry->SetDefaultPrefValue(::prefs::kSearchSuggestEnabled,
                                base::Value(false));
  // "Preload pages": NetworkPredictionOptions::kDisabled == 2 (no speculative
  // DNS/HTTP fetches to unclicked links unless opted in).
  registry->SetDefaultPrefValue(::prefs::kNetworkPredictionOptions,
                                base::Value(2));
  // Hyperlink auditing (<a ping>) beacons off by default.
  registry->SetDefaultPrefValue(::prefs::kEnableHyperlinkAuditing,
                                base::Value(false));
  // Alternate error pages (Link Doctor lookups on navigation failures) off.
  registry->SetDefaultPrefValue(embedder_support::kAlternateErrorPagesEnabled,
                                base::Value(false));
  // "Make searches and browsing better" (URL-keyed anonymized telemetry) off.
  registry->SetDefaultPrefValue(
      unified_consent::prefs::kUrlKeyedAnonymizedDataCollectionEnabled,
      base::Value(false));
  // Safe Browsing extended scout reporting off.
  registry->SetDefaultPrefValue(::prefs::kSafeBrowsingScoutReportingEnabled,
                                base::Value(false));
  // User feedback submissions off by default.
  registry->SetDefaultPrefValue(::prefs::kUserFeedbackAllowed,
                                base::Value(false));
  // Do not let sites probe saved payment methods unless opted in.
  registry->SetDefaultPrefValue(payments::kCanMakePaymentEnabled,
                                base::Value(false));
  // Privacy Sandbox ad-targeting / measurement APIs off by default.
  registry->SetDefaultPrefValue(::prefs::kPrivacySandboxM1TopicsEnabled,
                                base::Value(false));
  registry->SetDefaultPrefValue(::prefs::kPrivacySandboxM1FledgeEnabled,
                                base::Value(false));
  registry->SetDefaultPrefValue(::prefs::kPrivacySandboxM1AdMeasurementEnabled,
                                base::Value(false));

  // No Google Translate offers: it needs an API key Bone can't ship, so the
  // offer could never work. Its settings are hidden too (BoneSettings.java).
  registry->SetDefaultPrefValue(translate::prefs::kOfferTranslateEnabled,
                                base::Value(false));

  // Leak detection checks credentials against Google's service, and there is
  // no password store to check. Hidden in Settings; this keeps the state
  // honest.
  registry->SetDefaultPrefValue(
      password_manager::prefs::kPasswordLeakDetectionEnabled,
      base::Value(false));

  // Safe Browsing off. In this build it protects from nothing: on Android its
  // URL checks go to Play services' handler, which public Chromium does not
  // have, so every check answers "safe". What still runs with it on sends to
  // Google: password-reuse and OTP phishing pings and Crowd Deny lookups for
  // notification prompts. Bone's malware and phishing blocking is its own
  // (DocumentThrottle, bundled lists) and its settings are hidden. Provisional
  // (config/decision-safe-browsing-off.md).
  registry->SetDefaultPrefValue(::prefs::kSafeBrowsingEnabled,
                                base::Value(false));

#if BUILDFLAG(IS_ANDROID)
  // Passwords and other autofill come from the Android autofill service the
  // user picked (Bitwarden, 1Password, ...): Settings > Autofill settings >
  // "Autofill using another service". Public Chromium has no working password
  // store on Android (Google Password Manager needs Play services' backend),
  // so this is the only route to saved passwords. With Google's service as
  // the system provider, upstream falls back to its own autofill.
  registry->SetDefaultPrefValue(
      autofill::prefs::kAutofillUsingPlatformAutofill, base::Value(true));

  // Touch to Search off: it is Google's, inert with Brave as the default
  // engine, and would wake up if the user picked Google. "false" is what its
  // own switch writes.
  registry->SetDefaultPrefValue(
      ::prefs::kContextualSearchEnabled,
      base::Value(::prefs::kContextualSearchDisabledValue));

  // No Discover feed, whatever the search engine: FeedService::IsEnabled()
  // reads this pref, so no feed fetches either. (With Brave as the default
  // engine the feed is hidden anyway, through ntp_snippets_by_dse.enable, but
  // that comes back if the user picks Google.) Policy-only pref, no UI.
  registry->SetDefaultPrefValue(feed::prefs::kEnableSnippets,
                                base::Value(false));
#endif
}

}  // namespace bone
