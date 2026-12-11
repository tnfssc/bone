// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

#ifndef BONE_BROWSER_BONE_NTP_H_
#define BONE_BROWSER_BONE_NTP_H_

namespace bone {

// Whether the new tab page may fill its shortcut tiles with "popular sites":
// a regional list Chromium downloads from www.gstatic.com (or a baked-in copy)
// and shows until the user's own history has enough sites. Bone says no, so
// the tiles are only sites the user visited (and any they pinned), and the
// download never happens.
//
// Called from ShouldCreatePopularSites() in
// chrome/browser/ntp_tiles/chrome_most_visited_sites_factory.cc.
bool NtpShowsPopularSites();

}  // namespace bone

#endif  // BONE_BROWSER_BONE_NTP_H_
