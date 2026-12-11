// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#ifndef BONE_BROWSER_BONE_LOCATION_BAR_H_
#define BONE_BROWSER_BONE_LOCATION_BAR_H_

class GURL;

namespace bone {

// Whether the Android address bar, while not being edited, shows only the
// host of `url` (en.wikipedia.org, not en.wikipedia.org/wiki/Bone). Editing
// still starts from the full URL, and the security icon and its "Not secure"
// / "Dangerous" states are untouched: only the display text is trimmed.
//
// Upstream has the same trim behind AndroidBottomBar:show_domain_only, but only
// while Chrome's bottom app bar is on, which Bone turns off. Called from
// LocationBarModelAndroid::ShouldTrimDisplayUrlAfterHostName()
// (chrome/browser/ui/android/toolbar/location_bar_model_android.cc).
bool LocationBarShowsDomainOnly(const GURL& url);

}  // namespace bone

#endif  // BONE_BROWSER_BONE_LOCATION_BAR_H_
