// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#ifndef BONE_BROWSER_BONE_PREF_DEFAULTS_H_
#define BONE_BROWSER_BONE_PREF_DEFAULTS_H_

class PrefRegistrySimple;

namespace bone {

// Bone's defaults for profile prefs that live in native: Google sign-in off
// (which hides every sign-in and sync promo) and no Discover feed. Defaults
// only: the user's own choice and enterprise policy still win.
//
// Called at the end of RegisterProfilePrefs()
// (chrome/browser/profiles/pref_service_builder_utils.cc), after upstream and
// every keyed service have registered their prefs: signin.allowed is
// registered by IdentityManagerFactory, so browser_prefs.cc is too early.
void SetProfilePrefDefaults(PrefRegistrySimple* registry);

}  // namespace bone

#endif  // BONE_BROWSER_BONE_PREF_DEFAULTS_H_
