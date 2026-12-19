// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;

import org.chromium.build.annotations.NullMarked;

/** Canonical design tokens for Bone's Obsidian (dark), Alabaster (light), and Private surfaces. */
@NullMarked
public final class BoneTheme {
    public static final Typeface TYPE_REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);
    public static final Typeface TYPE_MEDIUM =
            Typeface.create("sans-serif-medium", Typeface.NORMAL);
    public static final Typeface TYPE_MEDIUM_BOLD =
            Typeface.create("sans-serif-medium", Typeface.BOLD);
    public static final Typeface TYPE_BOLD = Typeface.create("sans-serif", Typeface.BOLD);
    public static final Typeface TYPE_MONO = Typeface.MONOSPACE;

    public static final float SHEET_TOP_RADIUS_DP = 28f;
    public static final float FLOATING_CARD_RADIUS_DP = 26f;
    public static final float CARD_RADIUS_DP = 20f;
    public static final float CONTROL_RADIUS_DP = 16f;
    public static final float HANDLE_WIDTH_DP = 36f;
    public static final float HANDLE_HEIGHT_DP = 4f;
    public static final float HAIRLINE_DP = 0.75f;
    public static final float SHEET_ELEVATION_DP = 20f;
    public static final float MENU_ELEVATION_DP = 18f;
    public static final float TABLET_BREAKPOINT_DP = 560f;
    public static final float TABLET_SHEET_WIDTH_DP = 460f;

    public static final int EMERALD_DARK = 0xFF34D399;
    public static final int EMERALD_LIGHT = 0xFF15803D;
    public static final int SHIELD_ON_DOT = 0xFF22C55E;
    public static final int SHIELD_OFF_DOT = 0xFFF59E0B;
    public static final int WARNING = 0xFFFBBF24;
    public static final int DANGER = 0xFFEF4444;

    // [canvasBg, sheetBg, sheetRim, menuBg, cardBg, surfaceBg, surfaceBorder, hairline,
    //  ink, subInk, ripple, scrim, handle, destructive, emerald, emeraldFill, emeraldStroke]
    private static final int[] PRIVATE = {
        0xFF120D1C, 0xFF1A1426, 0x26C4B5FD, 0xFA201830, 0xFF231B33, 0xFF271F3A,
        0x24C4B5FD, 0x1CC4B5FD, 0xFFF5F5F8, 0xFFAFA4C8, 0x22FFFFFF, 0x7A000000,
        0x42C4B5FD, 0xFFF87171, EMERALD_DARK, 0x2222C55E, 0x5522C55E,
    };
    private static final int[] DARK = {
        0xFF0D0D11, 0xFF15151A, 0x20FFFFFF, 0xFA1B1B22, 0xFF1E1E26, 0xFF23232C,
        0x1AFFFFFF, 0x14FFFFFF, 0xFFF4F4F7, 0xFF9898A6, 0x20FFFFFF, 0x7A000000,
        0x3AFFFFFF, 0xFFF87171, EMERALD_DARK, 0x2222C55E, 0x5522C55E,
    };
    private static final int[] LIGHT = {
        0xFFF2F2F6, 0xFFF5F5F8, 0x1A000000, 0xFAFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF,
        0x14000000, 0x12000000, 0xFF151519, 0xFF6B6B76, 0x14000000, 0x52000000,
        0x28000000, 0xFFDC2626, EMERALD_LIGHT, 0x1816A34A, 0x4416A34A,
    };

    public final float dp;
    public final boolean dark;
    public final boolean incognito;
    public final int canvasBg, sheetBg, sheetRim, menuBg, cardBg, surfaceBg, surfaceBorder;
    public final int hairline, ink, subInk, ripple, scrim, handle, destructive;
    public final int emerald, emeraldFill, emeraldStroke;

    private BoneTheme(float dp, boolean dark, boolean incognito) {
        this.dp = dp;
        this.dark = dark;
        this.incognito = incognito;
        int[] p = incognito ? PRIVATE : (dark ? DARK : LIGHT);
        canvasBg = p[0]; sheetBg = p[1]; sheetRim = p[2]; menuBg = p[3];
        cardBg = p[4]; surfaceBg = p[5]; surfaceBorder = p[6]; hairline = p[7];
        ink = p[8]; subInk = p[9]; ripple = p[10]; scrim = p[11];
        handle = p[12]; destructive = p[13]; emerald = p[14]; emeraldFill = p[15];
        emeraldStroke = p[16];
    }

    public static BoneTheme resolve(Context context, boolean incognito) {
        return of(context, isNightMode(context), incognito);
    }

    public static BoneTheme of(Context context, boolean dark, boolean incognito) {
        return new BoneTheme(
                context.getResources().getDisplayMetrics().density, incognito || dark, incognito);
    }

    public static boolean isNightMode(Context context) {
        return (context.getResources().getConfiguration().uiMode
                        & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    public static boolean isDarkColor(int color) {
        return (0.2126 * Color.red(color) + 0.7152 * Color.green(color) + 0.0722 * Color.blue(color))
                < 132.6;
    }

    public int dp(float value) {
        return Math.round(value * dp);
    }

    public int hairlinePx() {
        return Math.max(1, dp(HAIRLINE_DP));
    }
}
