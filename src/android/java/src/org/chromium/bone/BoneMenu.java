// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Rect;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.chromium.base.ContextUtils;
import org.chromium.bone.ui.BoneDialogWindow;
import org.chromium.bone.ui.BoneIconDrawable;
import org.chromium.bone.ui.BoneSurfaces;
import org.chromium.bone.ui.BoneTheme;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Bone's unified floating popover menu. Always opens cleanly above its anchor (or below when the
 * anchor sits in the upper half of the screen), backed by {@link BoneTheme}, {@link
 * BoneIconDrawable}, and {@link BoneDialogWindow}.
 */
@NullMarked
public final class BoneMenu {
    public static final int ICON_NONE = 0;
    public static final int ICON_COPY = 1;
    public static final int ICON_SHARE = 2;
    public static final int ICON_PIN = 3;
    public static final int ICON_PASTE = 4;
    public static final int ICON_RELOAD = 5;
    public static final int ICON_BACK = 6;
    public static final int ICON_FORWARD = 7;
    public static final int ICON_PLUS = 8;
    public static final int ICON_PRIVATE = 9;
    public static final int ICON_QR = 10;
    public static final int ICON_CLOSE = 11;
    public static final int ICON_DUPLICATE = 12;
    public static final int ICON_RESTORE = 13;
    public static final int ICON_FIND = 14;
    public static final int ICON_HISTORY = 15;
    public static final int ICON_DOWNLOADS = 16;
    public static final int ICON_SETTINGS = 17;

    private static final class Item {
        final String label;
        final BoneIconDrawable.@Nullable Glyph glyph;
        final boolean destructive;
        final boolean enabled;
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

        public Builder add(String label, int icon, Runnable action) {
            mItems.add(new Item(label, glyphFor(icon), false, true, action));
            return this;
        }

        public Builder add(String label, int icon, boolean enabled, Runnable action) {
            mItems.add(new Item(label, glyphFor(icon), false, enabled, action));
            return this;
        }

        public Builder addDestructive(String label, int icon, boolean enabled, Runnable action) {
            mItems.add(new Item(label, glyphFor(icon), true, enabled, action));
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

        mCard = new LinearLayout(activity);
        mCard.setOrientation(LinearLayout.VERTICAL);
        mCard.setClickable(true);
        mCard.setPadding(0, mTheme.dp(6), 0, mTheme.dp(6));
        BoneSurfaces.applyRoundedCard(
                mCard,
                mTheme.menuBg,
                mTheme.sheetRim,
                mTheme.hairlinePx(),
                mTheme.dp(BoneTheme.CARD_RADIUS_DP),
                BoneTheme.MENU_ELEVATION_DP * mTheme.dp);

        if (!TextUtils.isEmpty(header)) {
            TextView hdr = new TextView(activity);
            hdr.setText(header);
            hdr.setTextColor(mTheme.subInk);
            hdr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            hdr.setTypeface(BoneTheme.TYPE_MEDIUM);
            hdr.setSingleLine(true);
            hdr.setEllipsize(TextUtils.TruncateAt.END);
            hdr.setPadding(mTheme.dp(16), mTheme.dp(8), mTheme.dp(16), mTheme.dp(8));
            if (headerAction != null) {
                hdr.setBackground(BoneSurfaces.rippleRow(mTheme.ripple));
                hdr.setClickable(true);
                hdr.setOnClickListener(v -> dismissAnimated(headerAction));
            }
            mCard.addView(hdr, new LinearLayout.LayoutParams(-1, -2));

            View div = new View(activity);
            div.setBackgroundColor(mTheme.hairline);
            LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(-1, mTheme.hairlinePx());
            divLp.bottomMargin = mTheme.dp(2);
            mCard.addView(div, divLp);
        }

        for (Item item : items) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(mTheme.dp(16), 0, mTheme.dp(18), 0);
            row.setAlpha(item.enabled ? 1f : 0.38f);
            if (item.enabled && item.action != null) {
                row.setBackground(BoneSurfaces.rippleRow(mTheme.ripple));
                row.setClickable(true);
                row.setOnClickListener(
                        v -> {
                            BoneHaptics.tick(v);
                            dismissAnimated(item.action);
                        });
            }

            int rowInk = item.destructive ? mTheme.destructive : mTheme.ink;
            if (item.glyph != null) {
                ImageView iv = new ImageView(activity);
                iv.setImageDrawable(
                        new BoneIconDrawable(mTheme.dp, item.glyph, 19f, 1.75f).setColor(rowInk));
                LinearLayout.LayoutParams icLp =
                        new LinearLayout.LayoutParams(mTheme.dp(19), mTheme.dp(19));
                icLp.setMarginEnd(mTheme.dp(13));
                row.addView(iv, icLp);
            }

            TextView tv = new TextView(activity);
            tv.setText(item.label);
            tv.setTextColor(rowInk);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            tv.setTypeface(BoneTheme.TYPE_MEDIUM);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));
            mCard.addView(row, new LinearLayout.LayoutParams(-1, mTheme.dp(46)));
        }

        int screenW = activity.getResources().getDisplayMetrics().widthPixels;
        int screenH = activity.getResources().getDisplayMetrics().heightPixels;
        int menuW = Math.min(mTheme.dp(256), Math.max(mTheme.dp(208), screenW - mTheme.dp(32)));
        FrameLayout.LayoutParams cardLp =
                new FrameLayout.LayoutParams(menuW, ViewGroup.LayoutParams.WRAP_CONTENT);

        int margin = mTheme.dp(12);
        if (anchorRect != null && anchorRect.width() > 0 && anchorRect.height() > 0) {
            int center = anchorRect.centerX();
            int left;
            if (center > screenW * 0.62f) {
                left = anchorRect.right - menuW;
            } else if (center < screenW * 0.38f) {
                left = anchorRect.left;
            } else {
                left = center - menuW / 2;
            }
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
                BoneDialogWindow.create(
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
        BoneDialogWindow.dismissQuietly(mDialog);
    }

    private void present() {
        mDialog.show();
        mCard.setAlpha(0f);
        mCard.setScaleX(0.92f);
        mCard.setScaleY(0.92f);
        mCard.setTranslationY(mTheme.dp(10));
        DecelerateInterpolator ease = new DecelerateInterpolator(2f);
        mScrim.animate().alpha(1f).setDuration(140L).start();
        mCard.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(150L)
                .setInterpolator(ease)
                .start();
    }

    private void dismissAnimated(@Nullable Runnable after) {
        if (mDismissing) return;
        mDismissing = true;
        DecelerateInterpolator ease = new DecelerateInterpolator(2f);
        mScrim.animate().alpha(0f).setDuration(100L).start();
        mCard.animate()
                .alpha(0f)
                .scaleX(0.94f)
                .scaleY(0.94f)
                .translationY(mTheme.dp(6))
                .setDuration(105L)
                .setInterpolator(ease)
                .withEndAction(
                        () -> {
                            BoneDialogWindow.dismissQuietly(mDialog);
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

    private static BoneIconDrawable.@Nullable Glyph glyphFor(int icon) {
        switch (icon) {
            case ICON_COPY:
                return BoneIconDrawable.Glyph.COPY;
            case ICON_SHARE:
                return BoneIconDrawable.Glyph.SHARE;
            case ICON_PIN:
                return BoneIconDrawable.Glyph.PIN;
            case ICON_PASTE:
                return BoneIconDrawable.Glyph.PASTE;
            case ICON_RELOAD:
                return BoneIconDrawable.Glyph.RELOAD;
            case ICON_BACK:
                return BoneIconDrawable.Glyph.BACK_ARROW;
            case ICON_FORWARD:
                return BoneIconDrawable.Glyph.FORWARD;
            case ICON_PLUS:
                return BoneIconDrawable.Glyph.PLUS;
            case ICON_PRIVATE:
                return BoneIconDrawable.Glyph.PRIVATE;
            case ICON_QR:
                return BoneIconDrawable.Glyph.QR;
            case ICON_CLOSE:
                return BoneIconDrawable.Glyph.CLOSE;
            case ICON_DUPLICATE:
                return BoneIconDrawable.Glyph.DUPLICATE;
            case ICON_RESTORE:
                return BoneIconDrawable.Glyph.RESTORE;
            case ICON_FIND:
                return BoneIconDrawable.Glyph.FIND;
            case ICON_HISTORY:
                return BoneIconDrawable.Glyph.HISTORY;
            case ICON_DOWNLOADS:
                return BoneIconDrawable.Glyph.DOWNLOADS;
            case ICON_SETTINGS:
                return BoneIconDrawable.Glyph.SETTINGS;
            default:
                return null;
        }
    }
}
