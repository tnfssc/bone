// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.ui;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.LayerDrawable;
import android.widget.ImageView;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

/**
 * Shared 6x6 pixel-sampling monochrome favicon contrast analyzer.
 *
 * <p>Detects genuinely monochrome low-contrast favicons (e.g., black GitHub mark on dark card or
 * white mark on light card) while preserving two-tone/branded favicons such as Wikipedia's black
 * {@code [W]} on a white square ({@code minLuma > 0.60} on light / {@code maxLuma < 0.40} on dark).
 */
@NullMarked
public final class BoneBitmapContrast {
    private static final int DARK_TINT_ON_LIGHT = 0xFF18181F;
    private static final int LIGHT_TINT_ON_DARK = 0xFFF2F2F7;

    private BoneBitmapContrast() {}

    /**
     * Returns an ARGB tint color to apply with {@link PorterDuff.Mode#SRC_IN} if {@code bitmap} is
     * monochrome and blends into {@code darkSurface}, or {@code 0} if it should render untinted.
     */
    public static int monochromeTintColor(@Nullable Bitmap bitmap, boolean darkSurface) {
        if (bitmap == null || bitmap.isRecycled()) return 0;
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        if (w <= 0 || h <= 0) return 0;

        int opaque = 0;
        int chromatic = 0;
        float lumaSum = 0f;
        float minLuma = 1f;
        float maxLuma = 0f;
        int stepX = Math.max(1, w / 6);
        int stepY = Math.max(1, h / 6);

        for (int y = stepY / 2; y < h; y += stepY) {
            for (int x = stepX / 2; x < w; x += stepX) {
                int px = bitmap.getPixel(x, y);
                int a = Color.alpha(px);
                if (a < 80) continue;
                int r = Color.red(px);
                int g = Color.green(px);
                int b = Color.blue(px);
                int spread = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
                if (spread > 28) chromatic++;
                float luma = (0.299f * r + 0.587f * g + 0.114f * b) / 255f;
                lumaSum += luma;
                if (luma < minLuma) minLuma = luma;
                if (luma > maxLuma) maxLuma = luma;
                opaque++;
            }
        }
        if (opaque == 0 || chromatic * 5 > opaque) return 0;

        float avgLuma = lumaSum / opaque;
        if (!darkSurface && avgLuma > 0.80f && minLuma > 0.60f) {
            return DARK_TINT_ON_LIGHT;
        }
        if (darkSurface && avgLuma < 0.20f && maxLuma < 0.40f) {
            return LIGHT_TINT_ON_DARK;
        }
        return 0;
    }

    /** Applies a favicon bitmap to {@code view} with automatic monochrome contrast tinting. */
    public static void applyFavicon(ImageView view, Bitmap bitmap, boolean darkSurface) {
        view.setImageBitmap(bitmap);
        int tint = monochromeTintColor(bitmap, darkSurface);
        if (tint != 0) {
            view.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
        } else {
            view.clearColorFilter();
        }
    }

    /** Unwraps nested {@link DrawableWrapper}/{@link LayerDrawable} to find an underlying bitmap. */
    public static @Nullable Bitmap unwrapBitmap(@Nullable Drawable drawable) {
        Drawable current = drawable;
        for (int depth = 0; depth < 4 && current != null; depth++) {
            if (current instanceof BitmapDrawable bd) {
                return bd.getBitmap();
            }
            if (current instanceof DrawableWrapper wrapper) {
                current = wrapper.getDrawable();
            } else if (current instanceof LayerDrawable layers && layers.getNumberOfLayers() > 0) {
                current = layers.getDrawable(layers.getNumberOfLayers() - 1);
            } else {
                break;
            }
        }
        return null;
    }
}
