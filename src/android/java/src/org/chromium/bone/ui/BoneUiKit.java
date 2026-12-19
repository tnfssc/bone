// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.chromium.bone.BoneAccent;
import org.chromium.bone.BoneHaptics;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

/**
 * Reusable primitive builders for Bone sheets and cards: drag handle, icon circle button, grouped
 * rounded card, hairline divider, uppercase section label, action pill, empty state, and Scan QR
 * floating bubble.
 */
@NullMarked
public final class BoneUiKit {
    /** Floating swipe-up-on-"+" Scan QR confirmation bubble shared by browsing dock and switcher. */
    public static final class QrBubble {
        public final LinearLayout view;
        private final GradientDrawable mBg;
        private final BoneIconDrawable mIcon;
        private final TextView mLabel;
        private final float mDp;

        public QrBubble(Context context, float dp) {
            mDp = dp;
            view = new LinearLayout(context);
            view.setOrientation(LinearLayout.HORIZONTAL);
            view.setGravity(Gravity.CENTER_VERTICAL);
            view.setPadding(
                    Math.round(15 * dp),
                    Math.round(11 * dp),
                    Math.round(16 * dp),
                    Math.round(11 * dp));
            mBg = BoneSurfaces.roundedRect(
                    0xF01C1C23, 0x2AFFFFFF, Math.max(1, Math.round(0.85f * dp)), Math.round(24 * dp));
            view.setBackground(mBg);
            view.setElevation(14f * dp);
            view.setOutlineProvider(
                    new android.view.ViewOutlineProvider() {
                        @Override
                        public void getOutline(View v, android.graphics.Outline outline) {
                            int h = v.getHeight();
                            outline.setRoundRect(0, 0, v.getWidth(), h, h * 0.5f);
                        }
                    });
            mIcon = new BoneIconDrawable(dp, BoneIconDrawable.Glyph.QR, 18f, 1.85f)
                    .setColor(0xFFF5F5F8);
            ImageView iv = new ImageView(context);
            iv.setImageDrawable(mIcon);
            LinearLayout.LayoutParams ivLp =
                    new LinearLayout.LayoutParams(Math.round(18 * dp), Math.round(18 * dp));
            ivLp.setMarginEnd(Math.round(8 * dp));
            view.addView(iv, ivLp);

            mLabel = new TextView(context);
            mLabel.setText("Scan QR");
            mLabel.setTextColor(0xFFF5F5F8);
            mLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            mLabel.setTypeface(BoneTheme.TYPE_MEDIUM_BOLD);
            view.addView(mLabel);
            view.setVisibility(View.INVISIBLE);
            view.setAlpha(0f);
        }

        /** Updates bubble pop/scale/color from {@code pop} in {@code [0, 1.15]}. */
        public void render(float pop, boolean armed, boolean incognito) {
            float qp = Math.max(0f, Math.min(1.15f, pop));
            if (qp <= 0.02f) {
                view.setVisibility(View.INVISIBLE);
                view.setAlpha(0f);
                return;
            }
            float t = Math.min(1f, qp);
            view.setVisibility(View.VISIBLE);
            view.setAlpha(Math.min(1f, t * 1.6f));
            view.setTranslationY((1f - t) * 26f * mDp - (armed ? 6f * mDp : 0f));
            float sc = 0.76f + (armed ? 0.31f : 0.24f) * t;
            view.setScaleX(sc);
            view.setScaleY(sc);
            Context ctx = view.getContext();
            int ink = armed ? BoneAccent.armedBubbleInk(ctx, incognito) : 0xFFF5F5F8;
            mBg.setColor(armed ? BoneAccent.armedBubbleFill(ctx, incognito) : 0xEB1A1A22);
            mBg.setStroke(
                    Math.max(1, Math.round(0.85f * mDp)),
                    armed ? BoneAccent.armedBubbleStroke(ctx, incognito) : 0x2EFFFFFF);
            mLabel.setTextColor(ink);
            mIcon.setColor(ink);
            view.invalidate();
        }
    }
    private BoneUiKit() {}

    /** Subtle centered 36x4dp interactive sheet drag handle inside a 96x18dp touch target. */
    public static FrameLayout dragHandle(
            Context context, BoneTheme theme, String contentDescription, @Nullable Runnable onTap) {
        FrameLayout hit = new FrameLayout(context);
        hit.setContentDescription(contentDescription);
        if (onTap != null) {
            hit.setOnClickListener(
                    v -> {
                        BoneHaptics.tick(v);
                        onTap.run();
                    });
        }
        View pill = new View(context);
        GradientDrawable bg = BoneSurfaces.roundedRect(theme.handle, theme.dp(2));
        pill.setBackground(bg);
        hit.addView(
                pill,
                new FrameLayout.LayoutParams(
                        theme.dp(BoneTheme.HANDLE_WIDTH_DP),
                        theme.dp(BoneTheme.HANDLE_HEIGHT_DP),
                        Gravity.CENTER));
        return hit;
    }

    /** Circular 36dp icon button with oval ripple (used for Back, Close, More, Rescan). */
    public static FrameLayout iconCircleButton(
            Context context,
            BoneTheme theme,
            BoneIconDrawable.Glyph glyph,
            int tint,
            int fill,
            int sizeDp,
            int iconDp,
            String contentDescription,
            Runnable onClick) {
        FrameLayout btn = new FrameLayout(context);
        btn.setContentDescription(contentDescription);
        btn.setBackground(BoneSurfaces.rippleOval(fill, Color.TRANSPARENT, 0, theme.ripple));
        btn.setClickable(true);
        btn.setFocusable(true);
        btn.setOnClickListener(
                v -> {
                    BoneHaptics.tick(v);
                    onClick.run();
                });
        ImageView iv = new ImageView(context);
        iv.setImageDrawable(new BoneIconDrawable(theme.dp, glyph, iconDp, 1.9f).setColor(tint));
        btn.addView(iv, new FrameLayout.LayoutParams(theme.dp(iconDp), theme.dp(iconDp), Gravity.CENTER));
        btn.setLayoutParams(new ViewGroup.LayoutParams(theme.dp(sizeDp), theme.dp(sizeDp)));
        return btn;
    }

    /** Vertical rounded card container (`20dp` radius, outline-clipped) for grouped list rows. */
    public static LinearLayout groupedCard(Context context, BoneTheme theme) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        BoneSurfaces.applyRoundedCard(
                card,
                theme.cardBg,
                theme.surfaceBorder,
                theme.hairlinePx(),
                theme.dp(BoneTheme.CARD_RADIUS_DP),
                0f);
        return card;
    }

    /** Horizontal hairline divider indented by {@code insetStartDp}. */
    public static View hairlineDivider(Context context, BoneTheme theme, int insetStartDp) {
        View line = new View(context);
        line.setBackgroundColor(theme.hairline);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, theme.hairlinePx());
        lp.setMarginStart(theme.dp(insetStartDp));
        line.setLayoutParams(lp);
        return line;
    }

    /** Uppercase tracked section heading (e.g., {@code "TODAY"}, {@code "YESTERDAY"}). */
    public static TextView sectionHeader(Context context, BoneTheme theme, String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setAllCaps(true);
        tv.setTextColor(theme.subInk);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setTypeface(BoneTheme.TYPE_MEDIUM_BOLD);
        tv.setLetterSpacing(0.06f);
        tv.setPadding(theme.dp(4), theme.dp(12), theme.dp(4), theme.dp(6));
        return tv;
    }

    /** Rounded 44dp icon + label action pill (e.g., Copy Link, Share). */
    public static LinearLayout actionPill(
            Context context,
            BoneTheme theme,
            BoneIconDrawable.Glyph glyph,
            String label,
            int bgColor,
            int fgColor,
            Runnable onClick) {
        LinearLayout pill = new LinearLayout(context);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(theme.dp(12), 0, theme.dp(12), 0);
        pill.setBackground(
                BoneSurfaces.rippleRounded(bgColor, theme.ripple, theme.dp(BoneTheme.CONTROL_RADIUS_DP)));
        pill.setClickable(true);
        pill.setOnClickListener(
                v -> {
                    BoneHaptics.tick(v);
                    onClick.run();
                });

        ImageView iv = new ImageView(context);
        iv.setImageDrawable(new BoneIconDrawable(theme.dp, glyph, 18f, 1.8f).setColor(fgColor));
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(theme.dp(18), theme.dp(18));
        icLp.setMarginEnd(theme.dp(8));
        pill.addView(iv, icLp);

        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextColor(fgColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tv.setTypeface(BoneTheme.TYPE_MEDIUM);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        pill.addView(tv, new LinearLayout.LayoutParams(-2, -2));
        return pill;
    }

    /** Centered empty-state block with circular icon badge, title, and muted subtitle. */
    public static LinearLayout emptyState(
            Context context,
            BoneTheme theme,
            BoneIconDrawable.Glyph glyph,
            String title,
            String subtitle) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(theme.dp(24), theme.dp(42), theme.dp(24), theme.dp(42));

        FrameLayout badge = new FrameLayout(context);
        badge.setBackground(BoneSurfaces.oval(theme.surfaceBg, theme.surfaceBorder, theme.hairlinePx()));
        ImageView iv = new ImageView(context);
        iv.setImageDrawable(new BoneIconDrawable(theme.dp, glyph, 24f, 1.9f).setColor(theme.subInk));
        badge.addView(iv, new FrameLayout.LayoutParams(theme.dp(24), theme.dp(24), Gravity.CENTER));
        box.addView(badge, new LinearLayout.LayoutParams(theme.dp(56), theme.dp(56)));

        TextView titleTv = new TextView(context);
        titleTv.setText(title);
        titleTv.setTextColor(theme.ink);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        titleTv.setTypeface(BoneTheme.TYPE_MEDIUM_BOLD);
        titleTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(-2, -2);
        titleLp.topMargin = theme.dp(14);
        box.addView(titleTv, titleLp);

        if (!subtitle.isEmpty()) {
            TextView subTv = new TextView(context);
            subTv.setText(subtitle);
            subTv.setTextColor(theme.subInk);
            subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            subTv.setTypeface(BoneTheme.TYPE_REGULAR);
            subTv.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-2, -2);
            subLp.topMargin = theme.dp(6);
            box.addView(subTv, subLp);
        }
        return box;
    }
}
