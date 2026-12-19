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

/** Unified surface, rim, elevation, outline-clip, and ripple factories for Bone views. */
@NullMarked
public final class BoneSurfaces {
    /** Reusable oval outline provider for circular buttons and badges. */
    public static final ViewOutlineProvider OVAL_OUTLINE =
            new ViewOutlineProvider() {
                @Override
                public void getOutline(View v, Outline outline) {
                    outline.setOval(0, 0, v.getWidth(), v.getHeight());
                }
            };

    /** Reusable full-pill outline provider ({@code radius = height / 2}). */
    public static final ViewOutlineProvider PILL_OUTLINE =
            new ViewOutlineProvider() {
                @Override
                public void getOutline(View v, Outline outline) {
                    outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), v.getHeight() * 0.5f);
                }
            };

    private BoneSurfaces() {}

    public static ViewOutlineProvider roundRectOutline(float radiusPx) {
        return new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radiusPx);
            }
        };
    }

    public static ViewOutlineProvider cappedPillOutline(float maxRadiusPx) {
        return new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline outline) {
                outline.setRoundRect(
                        0, 0, v.getWidth(), v.getHeight(), Math.min(v.getHeight() * 0.5f, maxRadiusPx));
            }
        };
    }

    public static GradientDrawable roundedRect(int fill, int radiusPx) {
        return roundedRect(fill, Color.TRANSPARENT, 0, radiusPx);
    }

    public static GradientDrawable roundedRect(int fill, int stroke, int strokePx, int radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radiusPx);
        if (stroke != Color.TRANSPARENT && strokePx > 0) d.setStroke(strokePx, stroke);
        return d;
    }

    public static GradientDrawable oval(int fill, int stroke, int strokePx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fill);
        if (stroke != Color.TRANSPARENT && strokePx > 0) d.setStroke(strokePx, stroke);
        return d;
    }

    public static GradientDrawable applyBottomSheet(View sheet, BoneTheme theme) {
        float r = BoneTheme.SHEET_TOP_RADIUS_DP * theme.dp;
        GradientDrawable base = roundedRect(theme.sheetBg, theme.sheetRim, theme.hairlinePx(), 0);
        base.setCornerRadii(new float[] {r, r, r, r, 0f, 0f, 0f, 0f});
        sheet.setBackground(base);
        sheet.setElevation(BoneTheme.SHEET_ELEVATION_DP * theme.dp);
        sheet.setClipToOutline(true);
        sheet.setOutlineProvider(
                new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View v, Outline o) {
                        o.setRoundRect(0, 0, v.getWidth(), v.getHeight() + Math.round(r), r);
                    }
                });
        return base;
    }

    public static GradientDrawable applyFloatingCard(View card, BoneTheme theme, int fill) {
        float r = BoneTheme.FLOATING_CARD_RADIUS_DP * theme.dp;
        GradientDrawable base =
                roundedRect(fill, theme.sheetRim, theme.hairlinePx(), Math.round(r));
        card.setBackground(base);
        card.setElevation(16f * theme.dp);
        card.setClipToOutline(true);
        card.setOutlineProvider(roundRectOutline(r));
        return base;
    }

    public static void applyRoundedCard(
            View view, int fill, int stroke, int strokePx, float radiusPx, float elevationPx) {
        view.setBackground(roundedRect(fill, stroke, strokePx, Math.round(radiusPx)));
        if (elevationPx > 0f) view.setElevation(elevationPx);
        view.setClipToOutline(true);
        view.setOutlineProvider(roundRectOutline(radiusPx));
    }

    public static Drawable rippleRounded(int fill, int ripple, int radiusPx) {
        return rippleRoundedBordered(fill, Color.TRANSPARENT, 0, ripple, radiusPx);
    }

    public static Drawable rippleRoundedBordered(
            int fill, int stroke, int strokePx, int ripple, int radiusPx) {
        return new RippleDrawable(
                ColorStateList.valueOf(ripple),
                roundedRect(fill, stroke, strokePx, radiusPx),
                roundedRect(Color.WHITE, radiusPx));
    }

    public static Drawable rippleOval(int fill, int stroke, int strokePx, int ripple) {
        return new RippleDrawable(
                ColorStateList.valueOf(ripple),
                oval(fill, stroke, strokePx),
                oval(Color.WHITE, Color.TRANSPARENT, 0));
    }

    public static Drawable rippleRow(int ripple) {
        return new RippleDrawable(ColorStateList.valueOf(ripple), null, roundedRect(Color.WHITE, 0));
    }

    public static Drawable withSubtleTopSheen(GradientDrawable base, float radiusPx) {
        GradientDrawable sheen =
                new GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0x12FFFFFF, 0});
        sheen.setCornerRadius(radiusPx);
        return new LayerDrawable(new Drawable[] {base, sheen});
    }
}
