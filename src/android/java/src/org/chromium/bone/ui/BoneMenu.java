// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.chromium.bone.ui.BoneIconDrawable.Glyph;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Floating context menu anchored above or below a triggering view. */
@NullMarked
public final class BoneMenu {
    private record Item(Glyph glyph, String label, Runnable action, boolean destructive, boolean dividerBefore) {}

    private static final int EDGE_DP = 14;
    private static final int GAP_DP = 10;

    private final Context mContext;
    private final List<Item> mItems = new ArrayList<>();
    private @Nullable String mHeader;
    private boolean mForceDark;
    private @Nullable Dialog mDialog;
    private @Nullable LinearLayout mCard;
    private @Nullable View mScrim;
    private boolean mDismissing;

    public BoneMenu(Context ctx) { mContext = ctx; }

    public BoneMenu forceDark(boolean v) { mForceDark = v; return this; }
    public BoneMenu header(@Nullable String h) { mHeader = h; return this; }

    public BoneMenu add(Glyph glyph, String label, Runnable action) {
        return add(glyph, label, action, false, false);
    }

    public BoneMenu add(Glyph glyph, String label, Runnable action, boolean destructive, boolean dividerBefore) {
        mItems.add(new Item(glyph, label, action, destructive, dividerBefore));
        return this;
    }

    public void show(View anchor) {
        if (mItems.isEmpty()) return;
        BoneTheme t = BoneTheme.of(mContext, mForceDark || BoneTheme.isNightMode(mContext), false);
        FrameLayout root = new FrameLayout(mContext);
        mScrim = new View(mContext);
        mScrim.setBackgroundColor(t.dark ? 0x52000000 : 0x33000000);
        mScrim.setAlpha(0f);
        mScrim.setOnClickListener(v -> dismissAnimated(null));
        root.addView(mScrim, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout card = BoneUiKit.col(mContext);
        mCard = card;
        card.setPadding(0, t.dp(6), 0, t.dp(6));
        card.setBackground(BoneUiKit.roundedRect(t.menuBg, t.surfaceBorder, t.hairlinePx(), t.dp(18)));
        card.setElevation(t.dp(18));
        card.setClipToOutline(true);
        card.setAlpha(0f);

        if (mHeader != null && !mHeader.isEmpty()) {
            TextView h = BoneUiKit.singleLine(mContext, mHeader, 12f, t.subInk, BoneTheme.TYPE_MEDIUM);
            h.setPadding(t.dp(16), t.dp(6), t.dp(16), t.dp(6));
            card.addView(h, BoneUiKit.lp(-1, -2));
            card.addView(BoneUiKit.divider(mContext, t, 0));
        }

        for (int i = 0; i < mItems.size(); i++) {
            Item it = mItems.get(i);
            if (it.dividerBefore && i > 0) card.addView(BoneUiKit.divider(mContext, t, 0));
            int ink = it.destructive ? t.destructive : t.ink;
            LinearLayout row = BoneUiKit.row(mContext, Gravity.CENTER_VERTICAL);
            row.setPadding(t.dp(15), t.dp(12), t.dp(18), t.dp(12));
            row.setClickable(true);
            row.setFocusable(true);
            row.setBackground(BoneUiKit.rippleRow(t.ripple));
            LinearLayout.LayoutParams iLp = BoneUiKit.lp(t.dp(20), t.dp(20));
            iLp.setMarginEnd(t.dp(12));
            row.addView(BoneUiKit.iconView(mContext, t, it.glyph, 18f, 1.85f, ink), iLp);
            row.addView(BoneUiKit.singleLine(mContext, it.label, 14.5f, ink, BoneTheme.TYPE_MEDIUM));
            row.setOnClickListener(v -> dismissAnimated(it.action));
            card.addView(row, BoneUiKit.lp(-1, -2));
        }

        int sw = mContext.getResources().getDisplayMetrics().widthPixels;
        int sh = mContext.getResources().getDisplayMetrics().heightPixels;
        int maxW = Math.min(t.dp(280), sw - t.dp(EDGE_DP * 2));
        card.measure(
                View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(sh, View.MeasureSpec.AT_MOST));
        int mw = Math.max(card.getMeasuredWidth(), Math.min(t.dp(216), maxW));
        int mh = card.getMeasuredHeight();

        int[] loc = new int[2];
        anchor.getLocationOnScreen(loc);
        int edge = t.dp(EDGE_DP), gap = t.dp(GAP_DP);
        int x = Math.max(edge, Math.min(loc[0] + (anchor.getWidth() - mw) / 2, sw - mw - edge));
        boolean above = loc[1] - gap - mh >= edge || loc[1] > sh / 2;
        int y = above ? Math.max(edge, loc[1] - gap - mh) : Math.min(sh - mh - edge, loc[1] + anchor.getHeight() + gap);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(mw, -2);
        lp.leftMargin = x;
        lp.topMargin = y;
        root.addView(card, lp);
        card.setPivotX(mw * 0.5f);
        card.setPivotY(above ? mh : 0f);
        card.setScaleX(0.92f);
        card.setScaleY(0.92f);

        mDialog = BoneUiKit.createDialog(
                mContext, root, t.dark, WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING,
                () -> dismissAnimated(null), null);
        mDialog.show();
        animate(true, null);
    }

    public void dismiss() {
        mDismissing = true;
        BoneUiKit.dismissQuietly(mDialog);
    }

    private void dismissAnimated(@Nullable Runnable after) {
        if (mDismissing) return;
        mDismissing = true;
        animate(false, () -> {
            BoneUiKit.dismissQuietly(mDialog);
            if (after != null) after.run();
        });
    }

    private void animate(boolean show, @Nullable Runnable onEnd) {
        long dur = show ? 130L : 95L;
        if (mScrim != null) mScrim.animate().alpha(show ? 1f : 0f).setDuration(dur).start();
        if (mCard != null) {
            mCard.animate()
                    .alpha(show ? 1f : 0f)
                    .scaleX(show ? 1f : 0.94f)
                    .scaleY(show ? 1f : 0.94f)
                    .setDuration(dur)
                    .setInterpolator(new DecelerateInterpolator(2f))
                    .withEndAction(onEnd)
                    .start();
        } else if (onEnd != null) {
            onEnd.run();
        }
    }
}
