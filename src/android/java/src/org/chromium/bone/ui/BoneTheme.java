// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;

import org.chromium.build.annotations.NullMarked;

/**
 * Canonical design tokens for Bone's Obsidian (dark), Alabaster (light), and Private (incognito)
 * surfaces. Unifies color, rim, ripple, scrim, elevation, corner radius, and cached {@link
 * Typeface} values that previously drifted across 11 UI files.
 */
@NullMarked
public final class BoneTheme {
    // Cached Typeface instances (never call Typeface.create inside per-row/per-frame builders).
    public static final Typeface TYPE_REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);
    public static final Typeface TYPE_MEDIUM =
            Typeface.create("sans-serif-medium", Typeface.NORMAL);
    public static final Typeface TYPE_MEDIUM_BOLD =
            Typeface.create("sans-serif-medium", Typeface.BOLD);
    public static final Typeface TYPE_BOLD = Typeface.create("sans-serif", Typeface.BOLD);
    public static final Typeface TYPE_MONO = Typeface.MONOSPACE;

    // Canonical radii & geometry tokens (dp).
    public static final float SHEET_TOP_RADIUS_DP = 28f;
    public static final float FLOATING_CARD_RADIUS_DP = 26f;
    public static final float CARD_RADIUS_DP = 20f;
    public static final float CONTROL_RADIUS_DP = 16f;
    public static final float CHIP_RADIUS_DP = 999f;
    public static final float HANDLE_WIDTH_DP = 36f;
    public static final float HANDLE_HEIGHT_DP = 4f;
    public static final float HAIRLINE_DP = 0.75f;
    public static final float SHEET_ELEVATION_DP = 20f;
    public static final float MENU_ELEVATION_DP = 18f;
    public static final float TABLET_BREAKPOINT_DP = 560f;
    public static final float TABLET_SHEET_WIDTH_DP = 460f;

    // Shared semantic status accents.
    public static final int EMERALD_DARK = 0xFF34D399;
    public static final int EMERALD_LIGHT = 0xFF15803D;
    public static final int SHIELD_ON_DOT = 0xFF22C55E;
    public static final int SHIELD_OFF_DOT = 0xFFF59E0B;
    public static final int WARNING = 0xFFFBBF24;
    public static final int DANGER = 0xFFEF4444;

    public final float dp;
    public final boolean dark;
    public final boolean incognito;

    public final int canvasBg;
    public final int sheetBg;
    public final int sheetRim;
    public final int menuBg;
    public final int cardBg;
    public final int surfaceBg;
    public final int surfaceBorder;
    public final int hairline;
    public final int ink;
    public final int subInk;
    public final int ripple;
    public final int scrim;
    public final int handle;
    public final int destructive;
    public final int emerald;
    public final int emeraldFill;
    public final int emeraldStroke;

    private BoneTheme(float dp, boolean dark, boolean incognito) {
        this.dp = dp;
        this.dark = dark;
        this.incognito = incognito;

        if (incognito) {
            canvasBg = 0xFF120D1C;
            sheetBg = 0xFF1A1426;
            sheetRim = 0x26C4B5FD;
            menuBg = 0xFA201830;
            cardBg = 0xFF231B33;
            surfaceBg = 0xFF271F3A;
            surfaceBorder = 0x24C4B5FD;
            hairline = 0x1CC4B5FD;
            ink = 0xFFF5F5F8;
            subInk = 0xFFAFA4C8;
            ripple = 0x22FFFFFF;
            scrim = 0x7A000000;
            handle = 0x42C4B5FD;
            destructive = 0xFFF87171;
            emerald = EMERALD_DARK;
            emeraldFill = 0x2222C55E;
            emeraldStroke = 0x5522C55E;
        } else if (dark) {
            canvasBg = 0xFF0D0D11;
            sheetBg = 0xFF15151A;
            sheetRim = 0x20FFFFFF;
            menuBg = 0xFA1B1B22;
            cardBg = 0xFF1E1E26;
            surfaceBg = 0xFF23232C;
            surfaceBorder = 0x1AFFFFFF;
            hairline = 0x14FFFFFF;
            ink = 0xFFF4F4F7;
            subInk = 0xFF9898A6;
            ripple = 0x20FFFFFF;
            scrim = 0x7A000000;
            handle = 0x3AFFFFFF;
            destructive = 0xFFF87171;
            emerald = EMERALD_DARK;
            emeraldFill = 0x2222C55E;
            emeraldStroke = 0x5522C55E;
        } else {
            canvasBg = 0xFFF2F2F6;
            sheetBg = 0xFFF5F5F8;
            sheetRim = 0x1A000000;
            menuBg = 0xFAFFFFFF;
            cardBg = 0xFFFFFFFF;
            surfaceBg = 0xFFFFFFFF;
            surfaceBorder = 0x14000000;
            hairline = 0x12000000;
            ink = 0xFF151519;
            subInk = 0xFF6B6B76;
            ripple = 0x14000000;
            scrim = 0x52000000;
            handle = 0x28000000;
            destructive = 0xFFDC2626;
            emerald = EMERALD_LIGHT;
            emeraldFill = 0x1816A34A;
            emeraldStroke = 0x4416A34A;
        }
    }

    /** Resolves theme from system night-mode configuration and incognito flag. */
    public static BoneTheme resolve(Context context, boolean incognito) {
        boolean dark = incognito || isNightMode(context);
        return new BoneTheme(context.getResources().getDisplayMetrics().density, dark, incognito);
    }

    /** Resolves theme with an explicit dark override (e.g., always-dark switcher/QR surfaces). */
    public static BoneTheme of(Context context, boolean dark, boolean incognito) {
        return new BoneTheme(
                context.getResources().getDisplayMetrics().density,
                incognito || dark,
                incognito);
    }

    /** Single canonical system night-mode check across the entire codebase. */
    public static boolean isNightMode(Context context) {
        int uiMode = context.getResources().getConfiguration().uiMode;
        return (uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    /** Canonical Rec.709 luminance test for picking light vs dark foreground ink. */
    public static boolean isDarkColor(int color) {
        double luma =
                (0.2126 * Color.red(color) + 0.7152 * Color.green(color) + 0.0722 * Color.blue(color))
                        / 255.0;
        return luma < 0.52;
    }

    public int dp(float value) {
        return Math.round(value * dp);
    }

    public int hairlinePx() {
        return Math.max(1, dp(HAIRLINE_DP));
    }
}
