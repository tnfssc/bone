// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.content.Context;
import android.graphics.Canvas;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.chromium.bone.ui.BoneTheme;
import org.chromium.bone.ui.BoneUiKit;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.chrome.browser.tab_ui.InvalidationAwareThumbnailProvider;
import org.chromium.chrome.browser.ui.native_page.NativePage;
import org.chromium.chrome.browser.ui.native_page.NativePageHost;
import org.chromium.components.browser_ui.styles.ChromeColors;
import org.chromium.components.embedder_support.util.UrlConstants;

/** Minimal full-bleed empty-tab native page on phones (replaces Chrome's heavy NewTabPage). */
@NullMarked
public final class BoneEmptyTabPage implements NativePage, InvalidationAwareThumbnailProvider {
    private final FrameLayout mRoot;
    private final int mBg;
    private String mUrl = UrlConstants.NTP_URL;
    private boolean mCaptured;

    public static @Nullable NativePage maybeCreate(NativePageHost host, boolean isTablet) {
        return isTablet || !BoneBar.keepsBarAtBottom() ? null : new BoneEmptyTabPage(host);
    }

    private BoneEmptyTabPage(NativePageHost host) {
        Context ctx = host.getContext();
        BoneTheme t = BoneTheme.resolve(ctx, false);
        mBg = ChromeColors.getPrimaryBackgroundColor(ctx, false);
        mRoot = new FrameLayout(ctx);
        mRoot.setBackgroundColor(mBg);
        mRoot.setDefaultFocusHighlightEnabled(false);
        mRoot.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        TextView lbl = BoneUiKit.text(ctx, "No open tabs", 17f, t.subInk, BoneTheme.TYPE_REGULAR);
        lbl.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
        lp.bottomMargin = t.dp(48);
        mRoot.addView(lbl, lp);
    }

    @Override public View getView() { return mRoot; }
    @Override public String getTitle() { return "New tab"; }
    @Override public String getUrl() { return mUrl; }
    @Override public String getHost() { return UrlConstants.NTP_HOST; }
    @Override public int getBackgroundColor() { return mBg; }
    @Override public boolean needsToolbarShadow() { return false; }
    @Override public void updateForUrl(String url) { mUrl = url; }
    @Override public void destroy() {}
    @Override public boolean shouldCaptureThumbnail() { return !mCaptured; }
    @Override public void captureThumbnail(Canvas c) {
        if (mRoot.getWidth() > 0 && mRoot.getHeight() > 0) { mRoot.draw(c); mCaptured = true; }
    }
}
