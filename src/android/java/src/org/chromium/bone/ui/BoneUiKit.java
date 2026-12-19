// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.ui;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedDispatcher;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

import java.util.function.Consumer;

/**
 * Shared UI builders, edge-to-edge translucent {@link Dialog} wiring, and reusable widgets for all
 * Bone sheets, menus, cards, and overlays.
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
            view = row(context, Gravity.CENTER_VERTICAL);
            view.setPadding(
                    Math.round(15 * dp), Math.round(11 * dp), Math.round(16 * dp), Math.round(11 * dp));
            mBg = BoneSurfaces.roundedRect(
                    0xF01C1C23, 0x2AFFFFFF, Math.max(1, Math.round(0.85f * dp)), Math.round(24 * dp));
            view.setBackground(mBg);
            view.setElevation(14f * dp);
            view.setOutlineProvider(BoneSurfaces.PILL_OUTLINE);

            mIcon = new BoneIconDrawable(dp, BoneIconDrawable.Glyph.QR, 18f, 1.85f)
                    .setColor(0xFFF5F5F8);
            ImageView iv = new ImageView(context);
            iv.setImageDrawable(mIcon);
            LinearLayout.LayoutParams ivLp = lp(Math.round(18 * dp), Math.round(18 * dp));
            ivLp.setMarginEnd(Math.round(8 * dp));
            view.addView(iv, ivLp);

            mLabel = text(context, "Scan QR", 13.5f, 0xFFF5F5F8, BoneTheme.TYPE_MEDIUM_BOLD);
            view.addView(mLabel);
            view.setVisibility(View.INVISIBLE);
            view.setAlpha(0f);
        }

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

    // ---------------------------------------------------------------------------------------
    // Edge-to-edge translucent Dialog factory (Android 15+ cutout + predictive back).

    public static Dialog createDialog(
            Context context,
            View contentView,
            boolean darkBars,
            int softInputMode,
            Runnable onBack,
            @Nullable Runnable onCancel,
            @Nullable Runnable onDismiss) {
        Dialog dialog =
                new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar) {
                    @Override
                    @SuppressWarnings("deprecation")
                    public void onBackPressed() {
                        onBack.run();
                    }
                };
        dialog.setContentView(contentView);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        dialog.getOnBackInvokedDispatcher()
                .registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, onBack::run);
        if (onCancel != null) dialog.setOnCancelListener(d -> onCancel.run());
        if (onDismiss != null) dialog.setOnDismissListener(d -> onDismiss.run());
        configureWindow(dialog.getWindow(), darkBars, softInputMode);
        return dialog;
    }

    @SuppressWarnings("deprecation")
    public static void configureWindow(@Nullable Window window, boolean darkBars, int softInputMode) {
        if (window == null) return;
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        window.setNavigationBarContrastEnforced(false);
        window.setDecorFitsSystemWindows(false);
        window.setSoftInputMode(softInputMode);
        WindowManager.LayoutParams wlp = window.getAttributes();
        wlp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        wlp.windowAnimations = 0;
        window.setAttributes(wlp);
        WindowInsetsController ctrl = window.getInsetsController();
        if (ctrl != null) {
            int lightFlags =
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
            ctrl.setSystemBarsAppearance(darkBars ? 0 : lightFlags, lightFlags);
        }
    }

    public static void dismissQuietly(@Nullable Dialog dialog) {
        if (dialog == null || !dialog.isShowing()) return;
        try {
            dialog.dismiss();
        } catch (IllegalArgumentException ignored) {
        }
    }

    // ---------------------------------------------------------------------------------------
    // Compact View-builder DSL.

    public static TextView text(
            Context ctx, @Nullable CharSequence label, float sp, int color, Typeface tf) {
        TextView tv = new TextView(ctx);
        if (label != null) tv.setText(label);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTypeface(tf);
        return tv;
    }

    public static TextView singleLineText(
            Context ctx, @Nullable CharSequence label, float sp, int color, Typeface tf) {
        TextView tv = text(ctx, label, sp, color, tf);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        return tv;
    }

    public static ImageView iconView(
            Context ctx, float dp, BoneIconDrawable.Glyph glyph, float sizeDp, float strokeDp, int tint) {
        ImageView iv = new ImageView(ctx);
        iv.setImageDrawable(new BoneIconDrawable(dp, glyph, sizeDp, strokeDp).setColor(tint));
        return iv;
    }

    public static LinearLayout row(Context ctx, int gravity) {
        LinearLayout ll = new LinearLayout(ctx);
        ll.setOrientation(LinearLayout.HORIZONTAL);
        ll.setGravity(gravity);
        return ll;
    }

    public static LinearLayout col(Context ctx) {
        LinearLayout ll = new LinearLayout(ctx);
        ll.setOrientation(LinearLayout.VERTICAL);
        return ll;
    }

    public static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    public static LinearLayout.LayoutParams lpWeight(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    public static void onClickHaptic(View view, Runnable action) {
        view.setClickable(true);
        view.setOnClickListener(
                v -> {
                    BoneHaptics.tick(v);
                    action.run();
                });
    }

    public static void onTextChanged(EditText edit, Consumer<String> listener) {
        edit.addTextChangedListener(
                new TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int st, int c, int a) {}

                    @Override
                    public void onTextChanged(CharSequence s, int st, int b, int c) {
                        listener.accept(s == null ? "" : s.toString());
                    }

                    @Override
                    public void afterTextChanged(Editable s) {}
                });
    }

    public static void copyToClipboard(Context ctx, String label, String value) {
        ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(label, value));
    }

    public static void setMarginsIfChanged(View v, int l, int t, int r, int b) {
        if (!(v.getLayoutParams() instanceof ViewGroup.MarginLayoutParams lp)) return;
        if (lp.leftMargin == l && lp.topMargin == t && lp.rightMargin == r && lp.bottomMargin == b) {
            return;
        }
        lp.setMargins(l, t, r, b);
        v.setLayoutParams(lp);
    }

    // ---------------------------------------------------------------------------------------
    // Reusable sheet primitives.

    public static FrameLayout dragHandle(
            Context ctx, BoneTheme theme, String desc, @Nullable Runnable onTap) {
        FrameLayout hit = new FrameLayout(ctx);
        hit.setContentDescription(desc);
        if (onTap != null) onClickHaptic(hit, onTap);
        View pill = new View(ctx);
        pill.setBackground(BoneSurfaces.roundedRect(theme.handle, theme.dp(2)));
        hit.addView(
                pill,
                new FrameLayout.LayoutParams(
                        theme.dp(BoneTheme.HANDLE_WIDTH_DP),
                        theme.dp(BoneTheme.HANDLE_HEIGHT_DP),
                        Gravity.CENTER));
        return hit;
    }

    public static FrameLayout iconCircleButton(
            Context ctx,
            BoneTheme theme,
            BoneIconDrawable.Glyph glyph,
            int tint,
            int fill,
            int sizeDp,
            int iconDp,
            String desc,
            Runnable onClick) {
        FrameLayout btn = new FrameLayout(ctx);
        btn.setContentDescription(desc);
        btn.setBackground(BoneSurfaces.rippleOval(fill, Color.TRANSPARENT, 0, theme.ripple));
        btn.setFocusable(true);
        onClickHaptic(btn, onClick);
        btn.addView(
                iconView(ctx, theme.dp, glyph, iconDp, 1.9f, tint),
                new FrameLayout.LayoutParams(theme.dp(iconDp), theme.dp(iconDp), Gravity.CENTER));
        btn.setLayoutParams(new ViewGroup.LayoutParams(theme.dp(sizeDp), theme.dp(sizeDp)));
        return btn;
    }

    /** 36dp circular vertical-dots menu trigger used on History & Downloads list rows. */
    public static FrameLayout moreButton(
            Context ctx, BoneTheme theme, String desc, Runnable onClick) {
        return iconCircleButton(
                ctx,
                theme,
                BoneIconDrawable.Glyph.DOTS_VERTICAL,
                theme.subInk,
                Color.TRANSPARENT,
                36,
                16,
                desc,
                onClick);
    }

    /** Standard sheet top bar with optional leading back button, title/subtitle, and trailing button. */
    public static LinearLayout sheetHeader(
            Context ctx,
            BoneTheme theme,
            String title,
            @Nullable TextView subtitleOut,
            BoneIconDrawable.@Nullable Glyph leadingGlyph,
            String leadingDesc,
            @Nullable Runnable onLeading,
            @Nullable View trailing) {
        LinearLayout bar = row(ctx, Gravity.CENTER_VERTICAL);
        if (leadingGlyph != null && onLeading != null) {
            FrameLayout back =
                    iconCircleButton(
                            ctx, theme, leadingGlyph, theme.ink, theme.surfaceBg, 36, 17, leadingDesc, onLeading);
            LinearLayout.LayoutParams bLp = lp(theme.dp(36), theme.dp(36));
            bLp.setMarginEnd(theme.dp(10));
            bar.addView(back, bLp);
        }
        LinearLayout titleCol = col(ctx);
        titleCol.addView(singleLineText(ctx, title, 20f, theme.ink, BoneTheme.TYPE_BOLD));
        if (subtitleOut != null) titleCol.addView(subtitleOut);
        bar.addView(titleCol, lpWeight(0, -2, 1f));
        if (trailing != null) bar.addView(trailing);
        return bar;
    }

    public static LinearLayout groupedCard(Context ctx, BoneTheme theme) {
        LinearLayout card = col(ctx);
        BoneSurfaces.applyRoundedCard(
                card, theme.cardBg, theme.surfaceBorder, theme.hairlinePx(),
                theme.dp(BoneTheme.CARD_RADIUS_DP), 0f);
        return card;
    }

    public static View hairlineDivider(Context ctx, BoneTheme theme, int insetStartDp) {
        View line = new View(ctx);
        line.setBackgroundColor(theme.hairline);
        LinearLayout.LayoutParams lp = lp(-1, theme.hairlinePx());
        lp.setMarginStart(theme.dp(insetStartDp));
        line.setLayoutParams(lp);
        return line;
    }

    public static TextView sectionHeader(Context ctx, BoneTheme theme, String label) {
        TextView tv = text(ctx, label, 11.5f, theme.subInk, BoneTheme.TYPE_MEDIUM_BOLD);
        tv.setAllCaps(true);
        tv.setLetterSpacing(0.06f);
        tv.setPadding(theme.dp(4), theme.dp(12), theme.dp(4), theme.dp(6));
        return tv;
    }

    public static LinearLayout actionPill(
            Context ctx,
            BoneTheme theme,
            BoneIconDrawable.Glyph glyph,
            String label,
            int bgColor,
            int fgColor,
            Runnable onClick) {
        LinearLayout pill = row(ctx, Gravity.CENTER);
        pill.setPadding(theme.dp(12), 0, theme.dp(12), 0);
        pill.setBackground(
                BoneSurfaces.rippleRounded(bgColor, theme.ripple, theme.dp(BoneTheme.CONTROL_RADIUS_DP)));
        onClickHaptic(pill, onClick);

        LinearLayout.LayoutParams icLp = lp(theme.dp(18), theme.dp(18));
        icLp.setMarginEnd(theme.dp(8));
        pill.addView(iconView(ctx, theme.dp, glyph, 18f, 1.8f, fgColor), icLp);
        pill.addView(singleLineText(ctx, label, 13.5f, fgColor, BoneTheme.TYPE_MEDIUM), lp(-2, -2));
        return pill;
    }

    public static LinearLayout emptyState(
            Context ctx, BoneTheme theme, BoneIconDrawable.Glyph glyph, String title, String subtitle) {
        LinearLayout box = col(ctx);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(theme.dp(24), theme.dp(42), theme.dp(24), theme.dp(42));

        FrameLayout badge = new FrameLayout(ctx);
        badge.setBackground(BoneSurfaces.oval(theme.surfaceBg, theme.surfaceBorder, theme.hairlinePx()));
        badge.addView(
                iconView(ctx, theme.dp, glyph, 24f, 1.9f, theme.subInk),
                new FrameLayout.LayoutParams(theme.dp(24), theme.dp(24), Gravity.CENTER));
        box.addView(badge, lp(theme.dp(56), theme.dp(56)));

        TextView titleTv = text(ctx, title, 16f, theme.ink, BoneTheme.TYPE_MEDIUM_BOLD);
        titleTv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tLp = lp(-2, -2);
        tLp.topMargin = theme.dp(14);
        box.addView(titleTv, tLp);

        if (!subtitle.isEmpty()) {
            TextView subTv = text(ctx, subtitle, 13f, theme.subInk, BoneTheme.TYPE_REGULAR);
            subTv.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams sLp = lp(-2, -2);
            sLp.topMargin = theme.dp(6);
            box.addView(subTv, sLp);
        }
        return box;
    }
}
