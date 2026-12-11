// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.chromium.build.annotations.NullMarked;

/**
 * Bone's custom floating liquid-glass toast/snackbar treatment, hooked cleanly into Chromium's
 * {@code SnackbarView}.
 *
 * <p>Replaces Chrome's boxy bottom-edge rectangle with a compact monochrome frosted-glass pill
 * anchored safely above Bone's floating dock and domain pill (never covering the dock and never
 * crowding the top status bar).
 */
@NullMarked
public final class BoneToast {
    private static final int GLASS_BG = 0xE616161B;
    private static final int GLASS_RIM = 0x2EFFFFFF;
    private static final int GLASS_SHEEN_TOP = 0x1AFFFFFF;
    private static final int ACTION_FILL = 0x1FFFFFFF;
    private static final int TEXT_COLOR = 0xFFF4F4F6;
    private static final int ACTION_TEXT_COLOR = 0xFFFFFFFF;

    private BoneToast() {}

    /** Applies Bone's monochrome frosted-glass capsule styling to a Chromium SnackbarView. */
    public static void style(
            ViewGroup container, ViewGroup card, TextView message, TextView action) {
        Context context = container.getContext();
        if (!BoneBar.isInstalledIn(context)) return;
        float dp = context.getResources().getDisplayMetrics().density;

        GradientDrawable base = new GradientDrawable();
        base.setShape(GradientDrawable.RECTANGLE);
        base.setCornerRadius(999f * dp);
        base.setColor(GLASS_BG);
        base.setStroke(Math.max(1, Math.round(1f * dp)), GLASS_RIM);

        GradientDrawable sheen =
                new GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[] {GLASS_SHEEN_TOP, Color.TRANSPARENT});
        sheen.setShape(GradientDrawable.RECTANGLE);
        sheen.setCornerRadius(999f * dp);

        LayerDrawable bg = new LayerDrawable(new GradientDrawable[] {base, sheen});
        card.setBackground(bg);
        card.setMinimumHeight(Math.round(44f * dp));
        card.setElevation(10f * dp);
        card.setClipToOutline(true);
        card.setOutlineProvider(
                new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        int h = view.getHeight();
                        outline.setRoundRect(0, 0, view.getWidth(), h, h / 2f);
                    }
                });

        int padStart = Math.round(18f * dp);
        int padEnd = action.getVisibility() == View.VISIBLE ? Math.round(8f * dp) : padStart;
        int padV = Math.round(8f * dp);
        card.setPaddingRelative(padStart, padV, padEnd, padV);

        message.setTextColor(TEXT_COLOR);
        message.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        message.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        message.setPaddingRelative(0, 0, Math.round(8f * dp), 0);

        if (action.getVisibility() == View.VISIBLE) {
            GradientDrawable pill = new GradientDrawable();
            pill.setShape(GradientDrawable.RECTANGLE);
            pill.setCornerRadius(999f * dp);
            pill.setColor(ACTION_FILL);
            action.setBackground(pill);
            action.setTextColor(ACTION_TEXT_COLOR);
            action.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            action.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            action.setAllCaps(false);
            int aH = Math.round(14f * dp);
            int aV = Math.round(6f * dp);
            action.setPaddingRelative(aH, aV, aH, aV);
            action.setMinWidth(0);
            action.setMinimumWidth(0);
            action.setMinHeight(Math.round(32f * dp));
            action.setMinimumHeight(Math.round(32f * dp));
        }

        // Remove any heavy container shadow/padding so the inner glass pill floats cleanly.
        container.setBackground(null);
        container.setPadding(0, 0, 0, 0);
        container.setElevation(0f);
    }

    /**
     * Positions the floating toast pill safely above Bone's floating dock + URL pill (or above the
     * search bar when the keyboard is open), centered horizontally at compact wrap-content width.
     */
    public static boolean position(
            ViewGroup parent, ViewGroup container, FrameLayout.LayoutParams lp) {
        Context context = container.getContext();
        if (!BoneBar.isInstalledIn(context)) return false;
        float dp = context.getResources().getDisplayMetrics().density;

        int imeBottom = 0;
        int navBottom = 0;
        WindowInsets insets = container.getRootWindowInsets();
        if (insets != null) {
            imeBottom = insets.getInsets(WindowInsets.Type.ime()).bottom;
            navBottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
        }

        int bottomMargin;
        if (imeBottom > navBottom) {
            // Keyboard + bottom search bar open: hover 12dp above the focused search bar.
            int[] loc = new int[2];
            parent.getLocationInWindow(loc);
            int parentBottom = loc[1] + parent.getHeight();
            int windowBottom = container.getRootView().getHeight();
            int alreadyLifted = windowBottom > 0 ? Math.max(0, windowBottom - parentBottom) : 0;
            int imeOverlap = Math.max(0, imeBottom - alreadyLifted);
            bottomMargin = imeOverlap + Math.round(72f * dp);
        } else {
            // Browsing or card switcher: clear the floating dock + URL pill cleanly, with 14dp gap.
            int clearance = BoneBar.toastClearance(context);
            if (clearance <= 0) {
                clearance = navBottom + BoneBar.gestureLiftFor(container) + Math.round(72f * dp);
            }
            bottomMargin = clearance + Math.round(14f * dp);
        }

        int sideMargin = Math.round(20f * dp);
        int targetGravity = Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM;
        int targetWidth = FrameLayout.LayoutParams.WRAP_CONTENT;

        boolean changed =
                lp.width != targetWidth
                        || lp.gravity != targetGravity
                        || lp.bottomMargin != bottomMargin
                        || lp.leftMargin != sideMargin
                        || lp.rightMargin != sideMargin;
        if (changed) {
            lp.width = targetWidth;
            lp.gravity = targetGravity;
            lp.bottomMargin = bottomMargin;
            lp.leftMargin = sideMargin;
            lp.rightMargin = sideMargin;
            container.setLayoutParams(lp);
        }
        return true;
    }
}
