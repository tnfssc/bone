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

/** Single crisp Canvas vector {@link Drawable} registry for all Bone UI glyphs. */
@NullMarked
public final class BoneIconDrawable extends Drawable {
    public enum Glyph {
        COPY, SHARE, PIN, PIN_FILLED, PASTE, RELOAD, BACK_ARROW, BACK_CHEVRON, FORWARD, PLUS,
        PRIVATE, QR, QR_SCAN_CORNERS, CLOSE, DUPLICATE, RESTORE, FIND, HISTORY, DOWNLOADS,
        SETTINGS, SHIELD, MOON, DESKTOP, OPEN_APP, CHEVRON_RIGHT, DOTS_VERTICAL, DOTS_HORIZONTAL,
        CHECK, TORCH_OFF, TORCH_ON,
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

    @Override
    public int getIntrinsicWidth() {
        return mSizePx;
    }

    @Override
    public int getIntrinsicHeight() {
        return mSizePx;
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        float s = Math.min(b.width(), b.height());
        if (s <= 0f) return;
        float cx = b.exactCenterX(), cy = b.exactCenterY(), r = s * 0.36f;

        switch (mGlyph) {
            case COPY:
                box(c, cx, cy, r, -0.2f, -0.25f, 0.9f, 0.9f, 2.2f);
                poly(c, cx, cy, r, false, mStroke, -0.35f, 0.3f, -0.85f, 0.3f, -0.85f, -0.85f,
                        0.3f, -0.85f, 0.3f, -0.45f);
                break;
            case SHARE:
                segs(c, cx, cy, r, 0, 0.15f, 0, -0.85f);
                poly(c, cx, cy, r, false, mStroke, -0.48f, -0.38f, 0, -0.88f, 0.48f, -0.38f);
                poly(c, cx, cy, r, false, mStroke, -0.82f, 0.12f, -0.82f, 0.82f, 0.82f, 0.82f,
                        0.82f, 0.12f);
                break;
            case PIN:
                segs(c, cx, cy, r, -0.55f, -0.78f, 0.55f, -0.78f, 0, 0.08f, 0, 0.88f);
                poly(c, cx, cy, r, false, mStroke, -0.4f, -0.78f, -0.58f, 0.08f, 0.58f, 0.08f,
                        0.4f, -0.78f);
                break;
            case PIN_FILLED:
                poly(c, cx, cy, r, true, mFill, -0.56f, -0.82f, 0.56f, -0.82f, 0.42f, -0.55f,
                        0.62f, 0.08f, 0.16f, 0.08f, 0, 0.9f, -0.16f, 0.08f, -0.62f, 0.08f,
                        -0.42f, -0.55f);
                break;
            case PASTE:
                box(c, cx, cy, r, -0.78f, -0.58f, 0.78f, 0.88f, 2.2f);
                box(c, cx, cy, r, -0.38f, -0.88f, 0.38f, -0.44f, 1.5f);
                break;
            case RELOAD:
            case RESTORE: {
                float dir = mGlyph == Glyph.RELOAD ? 1f : -1f;
                mRect.set(cx - r * 0.78f, cy - r * 0.78f, cx + r * 0.78f, cy + r * 0.78f);
                c.drawArc(mRect, dir > 0 ? -45f : 225f, dir > 0 ? 290f : -270f, false, mStroke);
                poly(c, cx, cy, r, false, mStroke,
                        dir * 0.42f, -0.88f, dir * 0.82f, -0.42f, dir * 0.34f, -0.32f);
                break;
            }
            case BACK_ARROW:
            case FORWARD: {
                float dir = mGlyph == Glyph.FORWARD ? 1f : -1f;
                segs(c, cx, cy, r, -dir * 0.82f, 0, dir * 0.78f, 0);
                poly(c, cx, cy, r, false, mStroke,
                        dir * 0.22f, -0.58f, dir * 0.82f, 0, dir * 0.22f, 0.58f);
                break;
            }
            case BACK_CHEVRON:
                poly(c, cx, cy, r, false, mStroke, 0.32f, -0.65f, -0.38f, 0, 0.32f, 0.65f);
                break;
            case CHEVRON_RIGHT:
                poly(c, cx, cy, r, false, mStroke, -0.28f, -0.56f, 0.32f, 0, -0.28f, 0.56f);
                break;
            case PLUS:
                segs(c, cx, cy, r, -0.78f, 0, 0.78f, 0, 0, -0.78f, 0, 0.78f);
                break;
            case CLOSE:
                segs(c, cx, cy, r, -0.62f, -0.62f, 0.62f, 0.62f, 0.62f, -0.62f, -0.62f, 0.62f);
                break;
            case PRIVATE:
                segs(c, cx, cy, r, -0.9f, -0.14f, 0.9f, -0.14f, -0.14f, 0.42f, 0.14f, 0.42f);
                poly(c, cx, cy, r, false, mStroke, -0.58f, -0.14f, -0.36f, -0.74f, 0.36f, -0.74f,
                        0.58f, -0.14f);
                c.drawCircle(cx - r * 0.42f, cy + r * 0.42f, r * 0.28f, mStroke);
                c.drawCircle(cx + r * 0.42f, cy + r * 0.42f, r * 0.28f, mStroke);
                break;
            case QR: {
                box(c, cx, cy, r, -0.82f, -0.82f, -0.2f, -0.2f, 1.4f);
                box(c, cx, cy, r, 0.2f, -0.82f, 0.82f, -0.2f, 1.4f);
                box(c, cx, cy, r, -0.82f, 0.2f, -0.2f, 0.82f, 1.4f);
                float d = Math.max(1.3f * mDp, r * 0.16f);
                c.drawCircle(cx + r * 0.4356f, cy + r * 0.4356f, d, mFill);
                c.drawCircle(cx + r * 0.727f, cy + r * 0.727f, d, mFill);
                break;
            }
            case QR_SCAN_CORNERS:
                for (float sx : new float[] {-1f, 1f}) {
                    for (float sy : new float[] {-1f, 1f}) {
                        poly(c, cx, cy, r, false, mStroke,
                                sx * 0.85f, sy * 0.41f, sx * 0.85f, sy * 0.85f,
                                sx * 0.41f, sy * 0.85f);
                    }
                }
                segs(c, cx, cy, r, -0.48f, 0, 0.48f, 0);
                break;
            case DUPLICATE:
                box(c, cx, cy, r, -0.8f, -0.8f, 0.35f, 0.35f, 2.2f);
                box(c, cx, cy, r, -0.25f, -0.25f, 0.85f, 0.85f, 2.2f);
                break;
            case FIND:
                c.drawCircle(cx - r * 0.18f, cy - r * 0.18f, r * 0.6f, mStroke);
                segs(c, cx, cy, r, 0.26f, 0.26f, 0.84f, 0.84f);
                break;
            case HISTORY:
                c.drawCircle(cx, cy, r * 0.82f, mStroke);
                poly(c, cx, cy, r, false, mStroke, 0, -0.44f, 0, 0.04f, 0.38f, 0.26f);
                break;
            case DOWNLOADS:
                segs(c, cx, cy, r, 0, -0.84f, 0, 0.28f);
                poly(c, cx, cy, r, false, mStroke, -0.46f, -0.14f, 0, 0.34f, 0.46f, -0.14f);
                poly(c, cx, cy, r, false, mStroke, -0.82f, 0.42f, -0.82f, 0.82f, 0.82f, 0.82f,
                        0.82f, 0.42f);
                break;
            case SETTINGS:
                segs(c, cx, cy, r, -0.85f, -0.48f, 0.85f, -0.48f, -0.85f, 0.48f, 0.85f, 0.48f);
                c.drawCircle(cx - r * 0.25f, cy - r * 0.48f, r * 0.24f, mFill);
                c.drawCircle(cx + r * 0.28f, cy + r * 0.48f, r * 0.24f, mFill);
                break;
            case SHIELD:
                mPath.reset();
                mPath.moveTo(cx, cy - r * 0.9f);
                mPath.lineTo(cx + r * 0.78f, cy - r * 0.56f);
                mPath.lineTo(cx + r * 0.72f, cy + r * 0.14f);
                mPath.quadTo(cx + r * 0.56f, cy + r * 0.68f, cx, cy + r * 0.92f);
                mPath.quadTo(cx - r * 0.56f, cy + r * 0.68f, cx - r * 0.72f, cy + r * 0.14f);
                mPath.lineTo(cx - r * 0.78f, cy - r * 0.56f);
                mPath.close();
                c.drawPath(mPath, mStroke);
                poly(c, cx, cy, r, false, mStroke, -0.3f, 0.04f, -0.06f, 0.28f, 0.36f, -0.2f);
                break;
            case MOON:
                mPath.reset();
                mPath.moveTo(cx + r * 0.2f, cy - r * 0.82f);
                mPath.cubicTo(cx - r * 0.55f, cy - r * 0.74f, cx - r * 0.88f, cy + r * 0.08f,
                        cx - r * 0.3f, cy + r * 0.66f);
                mPath.cubicTo(cx + r * 0.14f, cy + r * 1.02f, cx + r * 0.74f, cy + r * 0.72f,
                        cx + r * 0.84f, cy + r * 0.24f);
                mPath.cubicTo(cx + r * 0.22f, cy + r * 0.36f, cx - r * 0.22f, cy - r * 0.16f,
                        cx + r * 0.2f, cy - r * 0.82f);
                mPath.close();
                c.drawPath(mPath, mStroke);
                break;
            case DESKTOP:
                box(c, cx, cy, r, -0.88f, -0.7f, 0.88f, 0.38f, 2.2f);
                segs(c, cx, cy, r, 0, 0.38f, 0, 0.78f, -0.44f, 0.78f, 0.44f, 0.78f);
                break;
            case OPEN_APP:
                poly(c, cx, cy, r, false, mStroke, 0.05f, -0.74f, -0.76f, -0.74f, -0.76f, 0.76f,
                        0.74f, 0.76f, 0.74f, -0.05f);
                segs(c, cx, cy, r, -0.08f, 0.08f, 0.78f, -0.78f);
                poly(c, cx, cy, r, false, mStroke, 0.26f, -0.78f, 0.78f, -0.78f, 0.78f, -0.26f);
                break;
            case DOTS_VERTICAL:
            case DOTS_HORIZONTAL: {
                boolean vert = mGlyph == Glyph.DOTS_VERTICAL;
                float d = Math.max((vert ? 1.4f : 1.5f) * mDp, r * (vert ? 0.2f : 0.21f));
                float step = r * (vert ? 0.62f : 0.64f);
                for (int i = -1; i <= 1; i++) {
                    c.drawCircle(vert ? cx : cx + i * step, vert ? cy + i * step : cy, d, mFill);
                }
                break;
            }
            case CHECK:
                poly(c, cx, cy, r, false, mStroke, -0.65f, 0.04f, -0.16f, 0.54f, 0.68f, -0.46f);
                break;
            case TORCH_OFF:
            case TORCH_ON:
                poly(c, cx, cy, r, true, mGlyph == Glyph.TORCH_ON ? mFill : mStroke,
                        0.14f, -0.9f, -0.58f, 0.1f, 0.02f, 0.1f, -0.14f, 0.9f,
                        0.58f, -0.1f, -0.02f, -0.1f);
                break;
        }
    }

    private void segs(Canvas c, float cx, float cy, float r, float... p) {
        for (int i = 0; i < p.length; i += 4) {
            c.drawLine(cx + r * p[i], cy + r * p[i + 1], cx + r * p[i + 2], cy + r * p[i + 3], mStroke);
        }
    }

    private void poly(
            Canvas c, float cx, float cy, float r, boolean close, Paint paint, float... p) {
        mPath.reset();
        mPath.moveTo(cx + r * p[0], cy + r * p[1]);
        for (int i = 2; i < p.length; i += 2) mPath.lineTo(cx + r * p[i], cy + r * p[i + 1]);
        if (close) mPath.close();
        c.drawPath(mPath, paint);
    }

    private void box(
            Canvas c, float cx, float cy, float r, float l, float t, float ri, float b, float rad) {
        mRect.set(cx + r * l, cy + r * t, cx + r * ri, cy + r * b);
        c.drawRoundRect(mRect, rad * mDp, rad * mDp, mStroke);
    }

    @Override
    public void setAlpha(int alpha) {
        mStroke.setAlpha(alpha);
        mFill.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        mStroke.setColorFilter(colorFilter);
        mFill.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
