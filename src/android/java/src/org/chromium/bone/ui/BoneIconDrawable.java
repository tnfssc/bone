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

/**
 * Single crisp Canvas vector {@link Drawable} registry replacing 15+ duplicated per-sheet icon
 * classes across Bone (menus, Control Center, History, Downloads, QR, Settings, and Dock).
 */
@NullMarked
public final class BoneIconDrawable extends Drawable {
    public enum Glyph {
        COPY,
        SHARE,
        PIN,
        PIN_FILLED,
        PASTE,
        RELOAD,
        BACK_ARROW,
        BACK_CHEVRON,
        FORWARD,
        PLUS,
        PRIVATE,
        QR,
        QR_SCAN_CORNERS,
        CLOSE,
        DUPLICATE,
        RESTORE,
        FIND,
        HISTORY,
        DOWNLOADS,
        DOWNLOAD_TRAY,
        SETTINGS,
        SHIELD,
        MOON,
        DESKTOP,
        OPEN_APP,
        CHEVRON_RIGHT,
        TRASH,
        DOTS_VERTICAL,
        DOTS_HORIZONTAL,
        CHECK,
        TORCH_OFF,
        TORCH_ON,
    }

    private final Glyph mGlyph;
    private final float mDp;
    private final int mSizePx;
    private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private final RectF mRect = new RectF();

    public BoneIconDrawable(float dp, Glyph glyph) {
        this(dp, glyph, 20f, 1.8f);
    }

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

    public BoneIconDrawable setStrokeWidthDp(float strokeDp) {
        mStroke.setStrokeWidth(strokeDp * mDp);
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
        float cx = b.exactCenterX();
        float cy = b.exactCenterY();
        float r = s * 0.36f;

        switch (mGlyph) {
            case COPY:
                mRect.set(cx - r * 0.2f, cy - r * 0.25f, cx + r * 0.9f, cy + r * 0.9f);
                c.drawRoundRect(mRect, 2.2f * mDp, 2.2f * mDp, mStroke);
                mPath.reset();
                mPath.moveTo(cx - r * 0.35f, cy + r * 0.3f);
                mPath.lineTo(cx - r * 0.85f, cy + r * 0.3f);
                mPath.lineTo(cx - r * 0.85f, cy - r * 0.85f);
                mPath.lineTo(cx + r * 0.3f, cy - r * 0.85f);
                mPath.lineTo(cx + r * 0.3f, cy - r * 0.45f);
                c.drawPath(mPath, mStroke);
                break;

            case SHARE:
                c.drawLine(cx, cy + r * 0.15f, cx, cy - r * 0.85f, mStroke);
                mPath.reset();
                mPath.moveTo(cx - r * 0.48f, cy - r * 0.38f);
                mPath.lineTo(cx, cy - r * 0.88f);
                mPath.lineTo(cx + r * 0.48f, cy - r * 0.38f);
                c.drawPath(mPath, mStroke);
                mPath.reset();
                mPath.moveTo(cx - r * 0.82f, cy + r * 0.12f);
                mPath.lineTo(cx - r * 0.82f, cy + r * 0.82f);
                mPath.lineTo(cx + r * 0.82f, cy + r * 0.82f);
                mPath.lineTo(cx + r * 0.82f, cy + r * 0.12f);
                c.drawPath(mPath, mStroke);
                break;

            case PIN:
                c.drawLine(cx - r * 0.55f, cy - r * 0.78f, cx + r * 0.55f, cy - r * 0.78f, mStroke);
                mPath.reset();
                mPath.moveTo(cx - r * 0.40f, cy - r * 0.78f);
                mPath.lineTo(cx - r * 0.58f, cy + r * 0.08f);
                mPath.lineTo(cx + r * 0.58f, cy + r * 0.08f);
                mPath.lineTo(cx + r * 0.40f, cy - r * 0.78f);
                c.drawPath(mPath, mStroke);
                c.drawLine(cx, cy + r * 0.08f, cx, cy + r * 0.88f, mStroke);
                break;

            case PIN_FILLED:
                mPath.reset();
                mPath.moveTo(cx - r * 0.56f, cy - r * 0.82f);
                mPath.lineTo(cx + r * 0.56f, cy - r * 0.82f);
                mPath.lineTo(cx + r * 0.42f, cy - r * 0.55f);
                mPath.lineTo(cx + r * 0.62f, cy + r * 0.08f);
                mPath.lineTo(cx + r * 0.16f, cy + r * 0.08f);
                mPath.lineTo(cx, cy + r * 0.90f);
                mPath.lineTo(cx - r * 0.16f, cy + r * 0.08f);
                mPath.lineTo(cx - r * 0.62f, cy + r * 0.08f);
                mPath.lineTo(cx - r * 0.42f, cy - r * 0.55f);
                mPath.close();
                c.drawPath(mPath, mFill);
                break;

            case PASTE:
                mRect.set(cx - r * 0.78f, cy - r * 0.58f, cx + r * 0.78f, cy + r * 0.88f);
                c.drawRoundRect(mRect, 2.2f * mDp, 2.2f * mDp, mStroke);
                mRect.set(cx - r * 0.38f, cy - r * 0.88f, cx + r * 0.38f, cy - r * 0.44f);
                c.drawRoundRect(mRect, 1.5f * mDp, 1.5f * mDp, mStroke);
                break;

            case RELOAD:
                mRect.set(cx - r * 0.78f, cy - r * 0.78f, cx + r * 0.78f, cy + r * 0.78f);
                c.drawArc(mRect, -45f, 290f, false, mStroke);
                mPath.reset();
                mPath.moveTo(cx + r * 0.42f, cy - r * 0.88f);
                mPath.lineTo(cx + r * 0.82f, cy - r * 0.42f);
                mPath.lineTo(cx + r * 0.34f, cy - r * 0.32f);
                c.drawPath(mPath, mStroke);
                break;

            case BACK_ARROW:
                c.drawLine(cx + r * 0.82f, cy, cx - r * 0.78f, cy, mStroke);
                mPath.reset();
                mPath.moveTo(cx - r * 0.22f, cy - r * 0.58f);
                mPath.lineTo(cx - r * 0.82f, cy);
                mPath.lineTo(cx - r * 0.22f, cy + r * 0.58f);
                c.drawPath(mPath, mStroke);
                break;

            case BACK_CHEVRON:
                mPath.reset();
                mPath.moveTo(cx + r * 0.32f, cy - r * 0.65f);
                mPath.lineTo(cx - r * 0.38f, cy);
                mPath.lineTo(cx + r * 0.32f, cy + r * 0.65f);
                c.drawPath(mPath, mStroke);
                break;

            case FORWARD:
                c.drawLine(cx - r * 0.82f, cy, cx + r * 0.78f, cy, mStroke);
                mPath.reset();
                mPath.moveTo(cx + r * 0.22f, cy - r * 0.58f);
                mPath.lineTo(cx + r * 0.82f, cy);
                mPath.lineTo(cx + r * 0.22f, cy + r * 0.58f);
                c.drawPath(mPath, mStroke);
                break;

            case PLUS:
                c.drawLine(cx - r * 0.78f, cy, cx + r * 0.78f, cy, mStroke);
                c.drawLine(cx, cy - r * 0.78f, cx, cy + r * 0.78f, mStroke);
                break;

            case PRIVATE:
                c.drawLine(cx - r * 0.90f, cy - r * 0.14f, cx + r * 0.90f, cy - r * 0.14f, mStroke);
                mPath.reset();
                mPath.moveTo(cx - r * 0.58f, cy - r * 0.14f);
                mPath.lineTo(cx - r * 0.36f, cy - r * 0.74f);
                mPath.lineTo(cx + r * 0.36f, cy - r * 0.74f);
                mPath.lineTo(cx + r * 0.58f, cy - r * 0.14f);
                c.drawPath(mPath, mStroke);
                c.drawCircle(cx - r * 0.42f, cy + r * 0.42f, r * 0.28f, mStroke);
                c.drawCircle(cx + r * 0.42f, cy + r * 0.42f, r * 0.28f, mStroke);
                c.drawLine(cx - r * 0.14f, cy + r * 0.42f, cx + r * 0.14f, cy + r * 0.42f, mStroke);
                break;

            case QR: {
                float q = r * 0.82f;
                float box = r * 0.62f;
                mRect.set(cx - q, cy - q, cx - q + box, cy - q + box);
                c.drawRoundRect(mRect, 1.4f * mDp, 1.4f * mDp, mStroke);
                mRect.set(cx + q - box, cy - q, cx + q, cy - q + box);
                c.drawRoundRect(mRect, 1.4f * mDp, 1.4f * mDp, mStroke);
                mRect.set(cx - q, cy + q - box, cx - q + box, cy + q);
                c.drawRoundRect(mRect, 1.4f * mDp, 1.4f * mDp, mStroke);
                float dot = Math.max(1.3f * mDp, r * 0.16f);
                c.drawCircle(cx + q - box * 0.62f, cy + q - box * 0.62f, dot, mFill);
                c.drawCircle(cx + q - box * 0.15f, cy + q - box * 0.15f, dot, mFill);
                break;
            }

            case QR_SCAN_CORNERS: {
                float q = r * 0.85f;
                float arm = r * 0.44f;
                // Top-left
                c.drawLine(cx - q, cy - q + arm, cx - q, cy - q, mStroke);
                c.drawLine(cx - q, cy - q, cx - q + arm, cy - q, mStroke);
                // Top-right
                c.drawLine(cx + q - arm, cy - q, cx + q, cy - q, mStroke);
                c.drawLine(cx + q, cy - q, cx + q, cy - q + arm, mStroke);
                // Bottom-left
                c.drawLine(cx - q, cy + q - arm, cx - q, cy + q, mStroke);
                c.drawLine(cx - q, cy + q, cx - q + arm, cy + q, mStroke);
                // Bottom-right
                c.drawLine(cx + q - arm, cy + q, cx + q, cy + q, mStroke);
                c.drawLine(cx + q, cy + q, cx + q, cy + q - arm, mStroke);
                // Center scan line
                c.drawLine(cx - r * 0.48f, cy, cx + r * 0.48f, cy, mStroke);
                break;
            }

            case CLOSE:
                c.drawLine(cx - r * 0.62f, cy - r * 0.62f, cx + r * 0.62f, cy + r * 0.62f, mStroke);
                c.drawLine(cx + r * 0.62f, cy - r * 0.62f, cx - r * 0.62f, cy + r * 0.62f, mStroke);
                break;

            case DUPLICATE:
                mRect.set(cx - r * 0.80f, cy - r * 0.80f, cx + r * 0.35f, cy + r * 0.35f);
                c.drawRoundRect(mRect, 2.2f * mDp, 2.2f * mDp, mStroke);
                mRect.set(cx - r * 0.25f, cy - r * 0.25f, cx + r * 0.85f, cy + r * 0.85f);
                c.drawRoundRect(mRect, 2.2f * mDp, 2.2f * mDp, mStroke);
                break;

            case RESTORE:
                mRect.set(cx - r * 0.78f, cy - r * 0.78f, cx + r * 0.78f, cy + r * 0.78f);
                c.drawArc(mRect, 225f, -270f, false, mStroke);
                mPath.reset();
                mPath.moveTo(cx - r * 0.42f, cy - r * 0.88f);
                mPath.lineTo(cx - r * 0.82f, cy - r * 0.42f);
                mPath.lineTo(cx - r * 0.34f, cy - r * 0.32f);
                c.drawPath(mPath, mStroke);
                break;

            case FIND:
                c.drawCircle(cx - r * 0.18f, cy - r * 0.18f, r * 0.60f, mStroke);
                c.drawLine(
                        cx + r * 0.26f, cy + r * 0.26f, cx + r * 0.84f, cy + r * 0.84f, mStroke);
                break;

            case HISTORY:
                c.drawCircle(cx, cy, r * 0.82f, mStroke);
                c.drawLine(cx, cy - r * 0.44f, cx, cy + r * 0.04f, mStroke);
                c.drawLine(cx, cy + r * 0.04f, cx + r * 0.38f, cy + r * 0.26f, mStroke);
                break;

            case DOWNLOADS:
            case DOWNLOAD_TRAY:
                c.drawLine(cx, cy - r * 0.84f, cx, cy + r * 0.28f, mStroke);
                mPath.reset();
                mPath.moveTo(cx - r * 0.46f, cy - r * 0.14f);
                mPath.lineTo(cx, cy + r * 0.34f);
                mPath.lineTo(cx + r * 0.46f, cy - r * 0.14f);
                c.drawPath(mPath, mStroke);
                mPath.reset();
                mPath.moveTo(cx - r * 0.82f, cy + r * 0.42f);
                mPath.lineTo(cx - r * 0.82f, cy + r * 0.82f);
                mPath.lineTo(cx + r * 0.82f, cy + r * 0.82f);
                mPath.lineTo(cx + r * 0.82f, cy + r * 0.42f);
                c.drawPath(mPath, mStroke);
                break;

            case SETTINGS: {
                float y1 = cy - r * 0.48f;
                float y2 = cy + r * 0.48f;
                c.drawLine(cx - r * 0.85f, y1, cx + r * 0.85f, y1, mStroke);
                c.drawLine(cx - r * 0.85f, y2, cx + r * 0.85f, y2, mStroke);
                c.drawCircle(cx - r * 0.25f, y1, r * 0.24f, mFill);
                c.drawCircle(cx + r * 0.28f, y2, r * 0.24f, mFill);
                break;
            }

            case SHIELD:
                mPath.reset();
                mPath.moveTo(cx, cy - r * 0.90f);
                mPath.lineTo(cx + r * 0.78f, cy - r * 0.56f);
                mPath.lineTo(cx + r * 0.72f, cy + r * 0.14f);
                mPath.quadTo(cx + r * 0.56f, cy + r * 0.68f, cx, cy + r * 0.92f);
                mPath.quadTo(cx - r * 0.56f, cy + r * 0.68f, cx - r * 0.72f, cy + r * 0.14f);
                mPath.lineTo(cx - r * 0.78f, cy - r * 0.56f);
                mPath.close();
                c.drawPath(mPath, mStroke);
                mPath.reset();
                mPath.moveTo(cx - r * 0.30f, cy + r * 0.04f);
                mPath.lineTo(cx - r * 0.06f, cy + r * 0.28f);
                mPath.lineTo(cx + r * 0.36f, cy - r * 0.20f);
                c.drawPath(mPath, mStroke);
                break;

            case MOON:
                mPath.reset();
                mPath.moveTo(cx + r * 0.20f, cy - r * 0.82f);
                mPath.cubicTo(
                        cx - r * 0.55f,
                        cy - r * 0.74f,
                        cx - r * 0.88f,
                        cy + r * 0.08f,
                        cx - r * 0.30f,
                        cy + r * 0.66f);
                mPath.cubicTo(
                        cx + r * 0.14f,
                        cy + r * 1.02f,
                        cx + r * 0.74f,
                        cy + r * 0.72f,
                        cx + r * 0.84f,
                        cy + r * 0.24f);
                mPath.cubicTo(
                        cx + r * 0.22f,
                        cy + r * 0.36f,
                        cx - r * 0.22f,
                        cy - r * 0.16f,
                        cx + r * 0.20f,
                        cy - r * 0.82f);
                mPath.close();
                c.drawPath(mPath, mStroke);
                break;

            case DESKTOP:
                mRect.set(cx - r * 0.88f, cy - r * 0.70f, cx + r * 0.88f, cy + r * 0.38f);
                c.drawRoundRect(mRect, 2.2f * mDp, 2.2f * mDp, mStroke);
                c.drawLine(cx, cy + r * 0.38f, cx, cy + r * 0.78f, mStroke);
                c.drawLine(cx - r * 0.44f, cy + r * 0.78f, cx + r * 0.44f, cy + r * 0.78f, mStroke);
                break;

            case OPEN_APP:
                mPath.reset();
                mPath.moveTo(cx + r * 0.05f, cy - r * 0.74f);
                mPath.lineTo(cx - r * 0.76f, cy - r * 0.74f);
                mPath.lineTo(cx - r * 0.76f, cy + r * 0.76f);
                mPath.lineTo(cx + r * 0.74f, cy + r * 0.76f);
                mPath.lineTo(cx + r * 0.74f, cy - r * 0.05f);
                c.drawPath(mPath, mStroke);
                c.drawLine(cx - r * 0.08f, cy + r * 0.08f, cx + r * 0.78f, cy - r * 0.78f, mStroke);
                mPath.reset();
                mPath.moveTo(cx + r * 0.26f, cy - r * 0.78f);
                mPath.lineTo(cx + r * 0.78f, cy - r * 0.78f);
                mPath.lineTo(cx + r * 0.78f, cy - r * 0.26f);
                c.drawPath(mPath, mStroke);
                break;

            case CHEVRON_RIGHT:
                mPath.reset();
                mPath.moveTo(cx - r * 0.28f, cy - r * 0.56f);
                mPath.lineTo(cx + r * 0.32f, cy);
                mPath.lineTo(cx - r * 0.28f, cy + r * 0.56f);
                c.drawPath(mPath, mStroke);
                break;

            case TRASH:
                c.drawLine(cx - r * 0.80f, cy - r * 0.52f, cx + r * 0.80f, cy - r * 0.52f, mStroke);
                c.drawLine(cx - r * 0.30f, cy - r * 0.82f, cx + r * 0.30f, cy - r * 0.82f, mStroke);
                mPath.reset();
                mPath.moveTo(cx - r * 0.60f, cy - r * 0.52f);
                mPath.lineTo(cx - r * 0.48f, cy + r * 0.82f);
                mPath.lineTo(cx + r * 0.48f, cy + r * 0.82f);
                mPath.lineTo(cx + r * 0.60f, cy - r * 0.52f);
                c.drawPath(mPath, mStroke);
                break;

            case DOTS_VERTICAL: {
                float dot = Math.max(1.4f * mDp, r * 0.20f);
                c.drawCircle(cx, cy - r * 0.62f, dot, mFill);
                c.drawCircle(cx, cy, dot, mFill);
                c.drawCircle(cx, cy + r * 0.62f, dot, mFill);
                break;
            }

            case DOTS_HORIZONTAL: {
                float dot = Math.max(1.5f * mDp, r * 0.21f);
                c.drawCircle(cx - r * 0.64f, cy, dot, mFill);
                c.drawCircle(cx, cy, dot, mFill);
                c.drawCircle(cx + r * 0.64f, cy, dot, mFill);
                break;
            }

            case CHECK:
                mPath.reset();
                mPath.moveTo(cx - r * 0.65f, cy + r * 0.04f);
                mPath.lineTo(cx - r * 0.16f, cy + r * 0.54f);
                mPath.lineTo(cx + r * 0.68f, cy - r * 0.46f);
                c.drawPath(mPath, mStroke);
                break;

            case TORCH_OFF:
            case TORCH_ON:
                mPath.reset();
                mPath.moveTo(cx + r * 0.14f, cy - r * 0.90f);
                mPath.lineTo(cx - r * 0.58f, cy + r * 0.10f);
                mPath.lineTo(cx + r * 0.02f, cy + r * 0.10f);
                mPath.lineTo(cx - r * 0.14f, cy + r * 0.90f);
                mPath.lineTo(cx + r * 0.58f, cy - r * 0.10f);
                mPath.lineTo(cx - r * 0.02f, cy - r * 0.10f);
                mPath.close();
                if (mGlyph == Glyph.TORCH_ON) {
                    c.drawPath(mPath, mFill);
                } else {
                    c.drawPath(mPath, mStroke);
                }
                break;
        }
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
