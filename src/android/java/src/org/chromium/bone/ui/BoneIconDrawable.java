// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

/** Compact vector {@link Drawable} registry driven by a tiny [-100..100] path-command DSL. */
@NullMarked
public final class BoneIconDrawable extends Drawable {
    /**
     * Commands (space-separated tokens, coords in hundredths of radius):
     * M x y (move), L x y (line), Q cx cy x y (quad), B c1x c1y c2x c2y x y (cubic),
     * Z (close & stroke), F (close & fill), S (stroke path),
     * R l t r b radDp (roundRect), C x y rad (stroke circle), D x y rad (fill dot),
     * A rad startDeg sweepDeg (arc).
     */
    public enum Glyph {
        COPY("R -18 -22 86 86 2.2 M -34 26 L -84 26 -84 -84 26 -84 26 -42 S"),
        SHARE("M 0 15 L 0 -85 S M -48 -38 L 0 -88 48 -38 S M -82 12 L -82 82 82 82 82 12 S"),
        PIN("M -52 -78 L 52 -78 S M 0 10 L 0 88 S M -38 -78 L -54 10 54 10 38 -78 S"),
        PIN_FILLED("M -54 -80 L 54 -80 40 -52 54 10 12 10 0 88 -12 10 -54 10 -40 -52 F"),
        PASTE("M -42 -60 L -78 -60 -78 86 78 86 78 -60 42 -60 S R -38 -86 38 -42 1.6"),
        RELOAD("A 76 18 312 M 66 -84 L 66 -38 20 -38 S"),
        RESTORE("A 76 162 -312 M -66 -84 L -66 -38 -20 -38 S"),
        BACK_CHEVRON("M 32 -65 L -38 0 32 65 S"),
        CHEVRON_RIGHT("M -28 -56 L 32 0 -28 56 S"),
        PLUS("M -78 0 L 78 0 S M 0 -78 L 0 78 S"),
        CLOSE("M -62 -62 L 62 62 S M 62 -62 L -62 62 S"),
        PRIVATE("M -90 -10 L 90 -10 S M -62 -10 L -42 -72 0 -58 42 -72 62 -10 S C -42 46 28 C 42 46 28 M -14 46 L 14 46 S"),
        QR("R -82 -82 -20 -20 1.5 R 20 -82 82 -20 1.5 R -82 20 -20 82 1.5 M 24 24 L 80 24 S M 24 80 L 54 80 S M 80 54 L 80 80 S"),
        FIND("C -18 -18 60 M 26 26 L 84 84 S"),
        HISTORY("C 0 0 82 M 0 -44 L 0 4 38 26 S"),
        DOWNLOADS("M 0 -84 L 0 28 S M -46 -14 L 0 34 46 -14 S M -82 42 L -82 82 82 82 82 42 S"),
        SETTINGS("M -85 -48 L 85 -48 S M -85 48 L 85 48 S D -25 -48 24 D 28 48 24"),
        SHIELD("M 0 -88 L 76 -56 72 12 Q 56 68 0 90 Q -56 68 -72 12 L -76 -56 Z M -30 4 L -6 28 36 -20 S"),
        MOON("M 18 -82 B -62 -74 -92 12 -32 68 B 14 102 74 74 84 22 B 26 42 -26 -8 18 -82 Z"),
        DESKTOP("R -88 -70 88 38 2.2 M 0 38 L 0 78 S M -44 78 L 44 78 S"),
        DOTS_VERTICAL("D 0 -62 20 D 0 0 20 D 0 62 20"),
        DOTS_HORIZONTAL("D -64 0 21 D 0 0 21 D 64 0 21"),
        CHECK("M -65 4 L -16 54 68 -46 S");

        final String[] tokens;
        Glyph(String dsl) { tokens = dsl.split(" "); }
    }

    private final Glyph mGlyph;
    private final float mDp;
    private final int mSizePx;
    private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private final RectF mRect = new RectF();

    public BoneIconDrawable(float dp, Glyph glyph, float sizeDp, float strokeDp) {
        mDp = dp;
        mGlyph = glyph;
        mSizePx = Math.round(sizeDp * dp);
        mStroke.setStyle(Paint.Style.STROKE);
        mStroke.setStrokeWidth(strokeDp * dp);
        mStroke.setStrokeCap(Paint.Cap.ROUND);
        mStroke.setStrokeJoin(Paint.Join.ROUND);
        mFill.setStyle(Paint.Style.FILL);
    }

    public BoneIconDrawable setColor(int color) {
        mStroke.setColor(color);
        mFill.setColor(color);
        invalidateSelf();
        return this;
    }

    @Override public int getIntrinsicWidth() { return mSizePx; }
    @Override public int getIntrinsicHeight() { return mSizePx; }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        float s = Math.min(b.width(), b.height());
        if (s <= 0f) return;
        float cx = b.exactCenterX(), cy = b.exactCenterY(), r = s * 0.36f / 100f;
        String[] t = mGlyph.tokens;
        int i = 0;
        while (i < t.length) {
            switch (t[i++]) {
                case "M":
                    mPath.reset();
                    mPath.moveTo(cx + r * f(t[i++]), cy + r * f(t[i++]));
                    break;
                case "L":
                    while (i + 1 < t.length && isNum(t[i])) {
                        mPath.lineTo(cx + r * f(t[i++]), cy + r * f(t[i++]));
                    }
                    break;
                case "Q":
                    mPath.quadTo(
                            cx + r * f(t[i++]), cy + r * f(t[i++]),
                            cx + r * f(t[i++]), cy + r * f(t[i++]));
                    break;
                case "B":
                    mPath.cubicTo(
                            cx + r * f(t[i++]), cy + r * f(t[i++]),
                            cx + r * f(t[i++]), cy + r * f(t[i++]),
                            cx + r * f(t[i++]), cy + r * f(t[i++]));
                    break;
                case "S": c.drawPath(mPath, mStroke); break;
                case "Z": mPath.close(); c.drawPath(mPath, mStroke); break;
                case "F": mPath.close(); c.drawPath(mPath, mFill); break;
                case "R": {
                    mRect.set(
                            cx + r * f(t[i++]), cy + r * f(t[i++]),
                            cx + r * f(t[i++]), cy + r * f(t[i++]));
                    float rad = f(t[i++]) * mDp;
                    c.drawRoundRect(mRect, rad, rad, mStroke);
                    break;
                }
                case "C":
                    c.drawCircle(cx + r * f(t[i++]), cy + r * f(t[i++]), r * f(t[i++]), mStroke);
                    break;
                case "D": {
                    float x = cx + r * f(t[i++]), y = cy + r * f(t[i++]);
                    c.drawCircle(x, y, Math.max(1.3f * mDp, r * f(t[i++])), mFill);
                    break;
                }
                case "A": {
                    float rad = r * f(t[i++]);
                    mRect.set(cx - rad, cy - rad, cx + rad, cy + rad);
                    c.drawArc(mRect, f(t[i++]), f(t[i++]), false, mStroke);
                    break;
                }
            }
        }
    }

    private static float f(String s) { return Float.parseFloat(s); }
    private static boolean isNum(String s) { char c = s.charAt(0); return c == '-' || (c >= '0' && c <= '9'); }

    @Override public void setAlpha(int a) { mStroke.setAlpha(a); mFill.setAlpha(a); invalidateSelf(); }
    @Override public void setColorFilter(@Nullable ColorFilter cf) {
        mStroke.setColorFilter(cf); mFill.setColorFilter(cf); invalidateSelf();
    }
    @Override @SuppressWarnings("deprecation") public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
