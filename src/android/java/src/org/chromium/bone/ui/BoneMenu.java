// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Rect;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.chromium.base.ContextUtils;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Floating popover menu anchored cleanly above/below its trigger. */
@NullMarked
public final class BoneMenu {
    private static final DecelerateInterpolator EASE = new DecelerateInterpolator(2f);

    private static final class Item {
        final String label;
        final BoneIconDrawable.@Nullable Glyph glyph;
        final boolean destructive, enabled;
        final @Nullable Runnable action;

        Item(
                String label,
                BoneIconDrawable.@Nullable Glyph glyph,
                boolean destructive,
                boolean enabled,
                @Nullable Runnable action) {
            this.label = label;
            this.glyph = glyph;
            this.destructive = destructive;
            this.enabled = enabled;
            this.action = action;
        }
    }

    public static final class Builder {
        private final Context mContext;
        private @Nullable String mHeader;
        private @Nullable Runnable mHeaderAction;
        private boolean mForceDark;
        private final List<Item> mItems = new ArrayList<>();

        public Builder(Context context) {
            mContext = context;
        }

        public Builder header(@Nullable String text, @Nullable Runnable action) {
            mHeader = text;
            mHeaderAction = action;
            return this;
        }

        public Builder forceDark(boolean forceDark) {
            mForceDark = forceDark;
            return this;
        }

        public Builder add(String label, BoneIconDrawable.@Nullable Glyph glyph, Runnable action) {
            return add(label, glyph, true, action);
        }

        public Builder add(
                String label,
                BoneIconDrawable.@Nullable Glyph glyph,
                boolean enabled,
                Runnable action) {
            mItems.add(new Item(label, glyph, false, enabled, action));
            return this;
        }

        public Builder addDestructive(
                String label,
                BoneIconDrawable.@Nullable Glyph glyph,
                boolean enabled,
                Runnable action) {
            mItems.add(new Item(label, glyph, true, enabled, action));
            return this;
        }

        public boolean isEmpty() {
            return mItems.isEmpty();
        }

        public @Nullable BoneMenu show(@Nullable View anchor) {
            return showAboveRect(screenRectOf(anchor));
        }

        public @Nullable BoneMenu showAboveRect(@Nullable Rect anchorRect) {
            if (mItems.isEmpty()) return null;
            Activity activity = ContextUtils.activityFromContext(mContext);
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) return null;
            BoneMenu menu =
                    new BoneMenu(activity, mHeader, mHeaderAction, mItems, mForceDark, anchorRect);
            menu.present();
            return menu;
        }
    }

    private final Activity mActivity;
    private final BoneTheme mTheme;
    private final Dialog mDialog;
    private final LinearLayout mCard;
    private final View mScrim;
    private boolean mDismissing;

    private BoneMenu(
            Activity activity,
            @Nullable String header,
            @Nullable Runnable headerAction,
            List<Item> items,
            boolean forceDark,
            @Nullable Rect anchorRect) {
        mActivity = activity;
        mTheme = BoneTheme.of(activity, forceDark || BoneTheme.isNightMode(activity), false);

        FrameLayout root = new FrameLayout(activity);
        root.setClipChildren(false);
        root.setClipToPadding(false);

        mScrim = new View(activity);
        mScrim.setBackgroundColor(mTheme.dark ? 0x42000000 : 0x28000000);
        mScrim.setAlpha(0f);
        mScrim.setOnClickListener(v -> dismissAnimated(null));
        root.addView(mScrim, new FrameLayout.LayoutParams(-1, -1));

        mCard = BoneUiKit.col(activity);
        mCard.setClickable(true);
        mCard.setPadding(0, mTheme.dp(6), 0, mTheme.dp(6));
        BoneSurfaces.applyRoundedCard(
                mCard, mTheme.menuBg, mTheme.sheetRim, mTheme.hairlinePx(),
                mTheme.dp(BoneTheme.CARD_RADIUS_DP), BoneTheme.MENU_ELEVATION_DP * mTheme.dp);

        if (!TextUtils.isEmpty(header)) {
            TextView hdr = BoneUiKit.singleLineText(activity, header, 12f, mTheme.subInk, BoneTheme.TYPE_MEDIUM);
            hdr.setPadding(mTheme.dp(16), mTheme.dp(8), mTheme.dp(16), mTheme.dp(8));
            if (headerAction != null) {
                hdr.setBackground(BoneSurfaces.rippleRow(mTheme.ripple));
                hdr.setClickable(true);
                hdr.setOnClickListener(v -> dismissAnimated(headerAction));
            }
            mCard.addView(hdr, BoneUiKit.lp(-1, -2));
            View div = BoneUiKit.hairlineDivider(activity, mTheme, 0);
            ((LinearLayout.LayoutParams) div.getLayoutParams()).bottomMargin = mTheme.dp(2);
            mCard.addView(div);
        }

        for (Item item : items) {
            LinearLayout row = BoneUiKit.row(activity, Gravity.CENTER_VERTICAL);
            row.setPadding(mTheme.dp(16), 0, mTheme.dp(18), 0);
            row.setAlpha(item.enabled ? 1f : 0.38f);
            if (item.enabled && item.action != null) {
                row.setBackground(BoneSurfaces.rippleRow(mTheme.ripple));
                BoneUiKit.onClickHaptic(row, () -> dismissAnimated(item.action));
            }
            int rowInk = item.destructive ? mTheme.destructive : mTheme.ink;
            if (item.glyph != null) {
                LinearLayout.LayoutParams icLp = BoneUiKit.lp(mTheme.dp(19), mTheme.dp(19));
                icLp.setMarginEnd(mTheme.dp(13));
                row.addView(
                        BoneUiKit.iconView(activity, mTheme.dp, item.glyph, 19f, 1.75f, rowInk),
                        icLp);
            }
            row.addView(
                    BoneUiKit.singleLineText(activity, item.label, 14.5f, rowInk, BoneTheme.TYPE_MEDIUM),
                    BoneUiKit.lpWeight(0, -2, 1f));
            mCard.addView(row, BoneUiKit.lp(-1, mTheme.dp(46)));
        }

        int screenW = activity.getResources().getDisplayMetrics().widthPixels;
        int screenH = activity.getResources().getDisplayMetrics().heightPixels;
        int menuW = Math.min(mTheme.dp(256), Math.max(mTheme.dp(208), screenW - mTheme.dp(32)));
        FrameLayout.LayoutParams cardLp =
                new FrameLayout.LayoutParams(menuW, ViewGroup.LayoutParams.WRAP_CONTENT);

        int margin = mTheme.dp(12);
        if (anchorRect != null && anchorRect.width() > 0 && anchorRect.height() > 0) {
            int center = anchorRect.centerX();
            int left =
                    center > screenW * 0.62f
                            ? anchorRect.right - menuW
                            : (center < screenW * 0.38f ? anchorRect.left : center - menuW / 2);
            cardLp.leftMargin = Math.max(margin, Math.min(screenW - menuW - margin, left));
            if (anchorRect.top < screenH * 0.45f) {
                cardLp.gravity = Gravity.TOP | Gravity.START;
                cardLp.topMargin = Math.max(mTheme.dp(48), anchorRect.bottom + mTheme.dp(8));
            } else {
                cardLp.gravity = Gravity.BOTTOM | Gravity.START;
                int bottomFromScreen = Math.max(mTheme.dp(24), screenH - anchorRect.top + mTheme.dp(10));
                cardLp.bottomMargin =
                        Math.min(bottomFromScreen, Math.max(mTheme.dp(24), screenH - mTheme.dp(140)));
            }
        } else {
            cardLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            cardLp.bottomMargin = mTheme.dp(112);
        }
        root.addView(mCard, cardLp);

        mDialog =
                BoneUiKit.createDialog(
                        activity,
                        root,
                        mTheme.dark,
                        WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED,
                        () -> dismissAnimated(null),
                        () -> mDismissing = true,
                        null);
    }

    public void dismiss() {
        mDismissing = true;
        BoneUiKit.dismissQuietly(mDialog);
    }

    private void present() {
        mDialog.show();
        mCard.setAlpha(0f);
        mCard.setScaleX(0.92f);
        mCard.setScaleY(0.92f);
        mCard.setTranslationY(mTheme.dp(10));
        mScrim.animate().alpha(1f).setDuration(140L).start();
        mCard.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(150L)
                .setInterpolator(EASE)
                .start();
    }

    private void dismissAnimated(@Nullable Runnable after) {
        if (mDismissing) return;
        mDismissing = true;
        mScrim.animate().alpha(0f).setDuration(100L).start();
        mCard.animate()
                .alpha(0f)
                .scaleX(0.94f)
                .scaleY(0.94f)
                .translationY(mTheme.dp(6))
                .setDuration(105L)
                .setInterpolator(EASE)
                .withEndAction(
                        () -> {
                            BoneUiKit.dismissQuietly(mDialog);
                            if (after != null
                                    && !mActivity.isFinishing()
                                    && !mActivity.isDestroyed()) {
                                after.run();
                            }
                        })
                .start();
    }

    private static @Nullable Rect screenRectOf(@Nullable View anchor) {
        if (anchor == null || anchor.getWidth() <= 0 || anchor.getHeight() <= 0) return null;
        int[] loc = new int[2];
        anchor.getLocationOnScreen(loc);
        return new Rect(loc[0], loc[1], loc[0] + anchor.getWidth(), loc[1] + anchor.getHeight());
    }
}
