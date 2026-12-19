// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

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
    private final int mBackgroundColor;
    private String mUrl = UrlConstants.NTP_URL;
    private boolean mCaptured;

    public static @Nullable NativePage maybeCreate(NativePageHost host, boolean isTablet) {
        return (isTablet || !BoneBar.keepsBarAtBottom()) ? null : new BoneEmptyTabPage(host);
    }

    private BoneEmptyTabPage(NativePageHost host) {
        Context context = host.getContext();
        mBackgroundColor = ChromeColors.getPrimaryBackgroundColor(context, false);
        mRoot = new FrameLayout(context);
        mRoot.setBackgroundColor(mBackgroundColor);
        mRoot.setDefaultFocusHighlightEnabled(false);
        mRoot.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));

        TextView label = new TextView(context);
        label.setText("No open tabs");
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        label.setGravity(Gravity.CENTER);
        TypedArray a = context.obtainStyledAttributes(new int[] {android.R.attr.textColorSecondary});
        ColorStateList color = a.getColorStateList(0);
        a.recycle();
        if (color != null) label.setTextColor(color);
        float dp = context.getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
        lp.bottomMargin = Math.round(48 * dp);
        label.setAlpha(0f);
        label.setTranslationY(10f * dp);
        label.animate().alpha(1f).translationY(0f).setDuration(180).start();
        mRoot.addView(label, lp);
    }

    @Override public View getView() { return mRoot; }
    @Override public String getTitle() { return "New tab"; }
    @Override public String getUrl() { return mUrl; }
    @Override public String getHost() { return UrlConstants.NTP_HOST; }
    @Override public int getBackgroundColor() { return mBackgroundColor; }
    @Override public boolean needsToolbarShadow() { return false; }
    @Override public void updateForUrl(String url) { mUrl = url; }
    @Override public void destroy() {}
    @Override public boolean shouldCaptureThumbnail() { return !mCaptured; }

    @Override
    public void captureThumbnail(Canvas canvas) {
        if (mRoot.getWidth() > 0 && mRoot.getHeight() > 0) {
            mRoot.draw(canvas);
            mCaptured = true;
        }
    }
}
