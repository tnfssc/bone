// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.ui;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.view.ViewOutlineProvider;

import org.chromium.build.annotations.NullMarked;

/**
 * Unified surface, rim, elevation, outline-clip, and ripple factories replacing 20+ inline
 * {@link GradientDrawable}/{@link RippleDrawable} copies across Bone's sheets and controls.
 */
@NullMarked
public final class BoneSurfaces {
    private BoneSurfaces() {}

    public static GradientDrawable roundedRect(int fill, int radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radiusPx);
        return d;
    }

    public static GradientDrawable roundedRect(int fill, int stroke, int strokePx, int radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radiusPx);
        if (stroke != Color.TRANSPARENT && strokePx > 0) {
            d.setStroke(strokePx, stroke);
        }
        return d;
    }

    public static GradientDrawable oval(int fill, int stroke, int strokePx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fill);
        if (stroke != Color.TRANSPARENT && strokePx > 0) {
            d.setStroke(strokePx, stroke);
        }
        return d;
    }

    /**
     * Applies Bone's canonical bottom-sheet surface (28dp top corners, hairline rim, 20dp
     * elevation, rounded outline clip) and returns the mutable background drawable so callers can
     * animate its alpha cleanly during dock-anchored transitions.
     */
    public static GradientDrawable applyBottomSheet(View sheet, BoneTheme theme) {
        float r = BoneTheme.SHEET_TOP_RADIUS_DP * theme.dp;
        GradientDrawable base = new GradientDrawable();
        base.setCornerRadii(new float[] {r, r, r, r, 0f, 0f, 0f, 0f});
        base.setColor(theme.sheetBg);
        base.setStroke(theme.hairlinePx(), theme.sheetRim);
        sheet.setBackground(base);
        sheet.setElevation(BoneTheme.SHEET_ELEVATION_DP * theme.dp);
        sheet.setClipToOutline(true);
        sheet.setOutlineProvider(
                new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(
                                0, 0, view.getWidth(), view.getHeight() + Math.round(r), r);
                    }
                });
        return base;
    }

    /**
     * Applies Bone's floating frosted card surface (all-around 26dp corners, hairline rim, 16dp
     * elevation) used by the QR result sheet.
     */
    public static GradientDrawable applyFloatingCard(View card, BoneTheme theme, int fill) {
        float r = BoneTheme.FLOATING_CARD_RADIUS_DP * theme.dp;
        GradientDrawable base = new GradientDrawable();
        base.setCornerRadius(r);
        base.setColor(fill);
        base.setStroke(theme.hairlinePx(), theme.sheetRim);
        card.setBackground(base);
        card.setElevation(16f * theme.dp);
        card.setClipToOutline(true);
        card.setOutlineProvider(
                new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
                    }
                });
        return base;
    }

    /** Applies rounded clip-to-outline to any card container (grouped lists, menus, pills). */
    public static void applyRoundedCard(
            View view, int fill, int stroke, int strokePx, float radiusPx, float elevationPx) {
        view.setBackground(roundedRect(fill, stroke, strokePx, Math.round(radiusPx)));
        if (elevationPx > 0f) view.setElevation(elevationPx);
        view.setClipToOutline(true);
        view.setOutlineProvider(
                new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View v, Outline outline) {
                        outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radiusPx);
                    }
                });
    }

    public static Drawable rippleRounded(int fill, int ripple, int radiusPx) {
        GradientDrawable content = roundedRect(fill, radiusPx);
        GradientDrawable mask = roundedRect(Color.WHITE, radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(ripple), content, mask);
    }

    public static Drawable rippleRoundedBordered(
            int fill, int stroke, int strokePx, int ripple, int radiusPx) {
        GradientDrawable content = roundedRect(fill, stroke, strokePx, radiusPx);
        GradientDrawable mask = roundedRect(Color.WHITE, radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(ripple), content, mask);
    }

    public static Drawable rippleOval(int fill, int stroke, int strokePx, int ripple) {
        GradientDrawable content = oval(fill, stroke, strokePx);
        GradientDrawable mask = oval(Color.WHITE, Color.TRANSPARENT, 0);
        return new RippleDrawable(ColorStateList.valueOf(ripple), content, mask);
    }

    public static Drawable rippleRow(int ripple) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        return new RippleDrawable(ColorStateList.valueOf(ripple), null, mask);
    }

    /** Subtle top-border highlight layer for elevated dark popovers/cards when requested. */
    public static Drawable withSubtleTopSheen(GradientDrawable base, float radiusPx) {
        GradientDrawable sheen =
                new GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[] {0x12FFFFFF, 0x00FFFFFF});
        sheen.setCornerRadius(radiusPx);
        return new LayerDrawable(new Drawable[] {base, sheen});
    }
}
