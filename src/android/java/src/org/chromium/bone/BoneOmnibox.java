// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.os.SystemClock;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.chrome.browser.omnibox.FuseboxSessionState;
import org.chromium.chrome.browser.omnibox.LocationBarDataProvider;
import org.chromium.chrome.browser.omnibox.suggestions.OmniboxLoadUrlParams;
import org.chromium.chrome.browser.tab.Tab;

/** Routes "+" searches into new tabs and guards Bone's hidden omnibox against stray focus. */
@NullMarked
public final class BoneOmnibox {
    private static boolean sNewTabSearch;
    private static long sNewTabLoadMs;

    private BoneOmnibox() {}

    public static void setNewTabSearch(boolean newTab) {
        sNewTabSearch = newTab;
        if (newTab) sNewTabLoadMs = 0L;
    }
    public static boolean isNewTabSearch() { return sNewTabSearch; }
    public static boolean consumeRecentNewTabLoad() {
        boolean recent = sNewTabLoadMs != 0L && SystemClock.uptimeMillis() - sNewTabLoadMs <= 700L;
        sNewTabLoadMs = 0L;
        return recent;
    }
    public static boolean disallowsUnanimatedFocus(boolean isTablet) { return !isTablet; }
    public static boolean usesTransparentFocusScrim(boolean isTablet) { return !isTablet; }

    public static @Nullable FuseboxSessionState sessionToRestore(
            @Nullable Tab prevTab, LocationBarDataProvider dp, boolean isTablet) {
        if (isTablet) return FuseboxSessionState.from(dp);
        if (prevTab != null && !prevTab.isDestroyed()) {
            FuseboxSessionState st = prevTab.getUserDataHost().getUserData(FuseboxSessionState.class);
            if (st != null && st.isSessionActive()) st.deactivate();
        }
        FuseboxSessionState cur = FuseboxSessionState.from(dp);
        if (cur != null && cur.isSessionActive()) cur.deactivate();
        return null;
    }

    public static OmniboxLoadUrlParams route(OmniboxLoadUrlParams p) {
        if (!sNewTabSearch) {
            if (p.openInNewTab && !p.openInBackground) sNewTabLoadMs = SystemClock.uptimeMillis();
            return p;
        }
        sNewTabSearch = false;
        if (!p.openInBackground) sNewTabLoadMs = SystemClock.uptimeMillis();
        if (p.openInNewTab || p.openInNewWindow) return p;
        OmniboxLoadUrlParams.Builder b = new OmniboxLoadUrlParams.Builder(p.url, p.transitionType)
                .setInputStartTimestamp(p.inputStartTimestamp)
                .setOpenInNewTab(true)
                .setOpenInBackground(p.openInBackground)
                .setPostData(p.postData)
                .setExtraHeaders(p.extraHeaders)
                .setIsRecentlyClosedTab(p.isRecentlyClosedTab);
        if (p.callback != null) b.setAutocompleteLoadCallback(p.callback);
        return b.build();
    }
}
