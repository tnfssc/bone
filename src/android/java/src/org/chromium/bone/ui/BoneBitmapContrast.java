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

/** 6x6 pixel-sampling monochrome favicon contrast analyzer. */
@NullMarked
public final class BoneBitmapContrast {
    private BoneBitmapContrast() {}

    public static int monochromeTintColor(@Nullable Bitmap bitmap, boolean darkSurface) {
        if (bitmap == null || bitmap.isRecycled()) return 0;
        int w = bitmap.getWidth(), h = bitmap.getHeight();
        if (w <= 0 || h <= 0) return 0;

        int opaque = 0, chromatic = 0;
        float lumaSum = 0f, minLuma = 1f, maxLuma = 0f;
        int stepX = Math.max(1, w / 6), stepY = Math.max(1, h / 6);
        for (int y = stepY / 2; y < h; y += stepY) {
            for (int x = stepX / 2; x < w; x += stepX) {
                int px = bitmap.getPixel(x, y);
                if (Color.alpha(px) < 80) continue;
                int r = Color.red(px), g = Color.green(px), b = Color.blue(px);
                if (Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) > 28) chromatic++;
                float luma = (0.299f * r + 0.587f * g + 0.114f * b) / 255f;
                lumaSum += luma;
                if (luma < minLuma) minLuma = luma;
                if (luma > maxLuma) maxLuma = luma;
                opaque++;
            }
        }
        if (opaque == 0 || chromatic * 5 > opaque) return 0;
        float avg = lumaSum / opaque;
        if (!darkSurface && avg > 0.80f && minLuma > 0.60f) return 0xFF18181F;
        if (darkSurface && avg < 0.20f && maxLuma < 0.40f) return 0xFFF2F2F7;
        return 0;
    }

    public static void applyFavicon(ImageView view, Bitmap bitmap, boolean darkSurface) {
        view.setImageBitmap(bitmap);
        int tint = monochromeTintColor(bitmap, darkSurface);
        if (tint != 0) view.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
        else view.clearColorFilter();
    }

    public static @Nullable Bitmap unwrapBitmap(@Nullable Drawable d) {
        for (int i = 0; i < 4 && d != null; i++) {
            if (d instanceof BitmapDrawable bd) return bd.getBitmap();
            if (d instanceof DrawableWrapper w) d = w.getDrawable();
            else if (d instanceof LayerDrawable l && l.getNumberOfLayers() > 0) {
                d = l.getDrawable(l.getNumberOfLayers() - 1);
            } else {
                break;
            }
        }
        return null;
    }
}
