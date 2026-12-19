// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.shell;

import static org.chromium.bone.motion.MathCurves.clamp;
import static org.chromium.bone.motion.MathCurves.clamp01;
import static org.chromium.bone.motion.MathCurves.easeOutQuad;
import static org.chromium.bone.motion.MathCurves.lerp;
import static org.chromium.bone.motion.MathCurves.smoothstep;

import org.chromium.build.annotations.NullMarked;

/** Pure-Java state & continuity curve reducer for Bone's browsing shell (`BoneChromeView` + `BoneDockView`). */
@NullMarked
public final class ShellStateReducer {
    public static final float DOCK_TOUCH_PASSTHROUGH_SW = 0.15f;
    public static final float DOCK_FADE_START_SW = 0.22f;
    public static final float DOCK_FADE_END_SW = 0.58f;
    public static final float TOAST_SWITCHER_THRESHOLD_SW = 0.25f;
    public static final float DARK_STATUS_BAR_SW = 0.35f;

    public static final class DockPose {
        public final float alpha, scale, translationX, translationY;
        public final boolean visible, passThroughTouch;

        public DockPose(float alpha, float scale, float tx, float ty, boolean passThroughTouch) {
            this.alpha = alpha;
            this.visible = alpha > 0.01f;
            this.scale = scale;
            this.translationX = tx;
            this.translationY = ty;
            this.passThroughTouch = passThroughTouch;
        }
    }

    public static final class DomainSlidePose {
        public final float currentTx, currentAlpha, incomingTx, incomingAlpha;
        public final boolean showIncoming;

        public DomainSlidePose(float curTx, float curAlpha, float incTx, float incAlpha, boolean showInc) {
            this.currentTx = curTx;
            this.currentAlpha = curAlpha;
            this.incomingTx = incTx;
            this.incomingAlpha = incAlpha;
            this.showIncoming = showInc;
        }
    }

    /** Shadow state machine mirroring Chromium's horizontal {@code ToolbarSwipeLayout}. */
    public static final class ToolbarSwipeShadow {
        public boolean active, animating, committed, swipeRight;
        public float offsetPx, animStart, animEnd;
        public long animStartMs, animDurationMs;

        public void start(boolean swipeRight) {
            clear();
            this.active = true;
            this.swipeRight = swipeRight;
        }

        public float updateOffset(float tx, float width) {
            float w = Math.max(1f, width);
            float offsetStart = swipeRight ? 0f : w;
            offsetPx = clamp(offsetStart + tx, 0f, w) - offsetStart;
            return offsetPx / w;
        }

        public float applyFlingKick(float tx, float vx, float width) {
            float w = Math.max(1f, width);
            return updateOffset(tx + clamp(vx / 30f, -w * 0.5f, w * 0.5f), w);
        }

        public boolean finish(float width, float dp, boolean hasIncoming, long nowMs) {
            float w = Math.max(1f, width);
            float commitDist = Math.min(90f * dp, w / 3f);
            float start = offsetPx / w;
            float end = hasIncoming && Math.abs(offsetPx) > commitDist ? Math.signum(offsetPx) : 0f;
            animating = true;
            committed = end != 0f;
            animStart = start;
            animEnd = end;
            animStartMs = nowMs;
            animDurationMs = Math.max(80L, Math.round(500f * Math.abs(end - start)));
            return committed;
        }

        public float stepAnimation(long nowMs) {
            if (!animating) return 0f;
            float raw = clamp01((nowMs - animStartMs) / (float) Math.max(1L, animDurationMs));
            float progress = lerp(animStart, animEnd, easeOutQuad(raw));
            if (raw >= 1f && (!committed || (nowMs - animStartMs) >= animDurationMs + 500L)) {
                clear();
                return 0f;
            }
            return progress;
        }

        public void clear() {
            active = animating = committed = false;
            offsetPx = animStart = animEnd = 0f;
            animStartMs = animDurationMs = 0L;
        }
    }

    private ShellStateReducer() {}

    public static DockPose computeDockPose(
            boolean showDock,
            float searchHide,
            float collapse,
            float sw,
            float cardBottomDeltaY,
            float cardScale,
            float followX,
            int dockBottomMarginPx,
            float dockTravelPx,
            float dp) {
        float hide = clamp01(searchHide);
        float col = clamp01(collapse);
        float swC = clamp01(sw);
        float swFade = 1f - smoothstep(DOCK_FADE_START_SW, DOCK_FADE_END_SW, swC);
        float alpha = showDock
                ? Math.max(0f, 1f - 1.25f * hide) * Math.max(0f, 1f - 1.35f * col) * swFade
                : 0f;
        boolean passThrough = swC > DOCK_TOUCH_PASSTHROUGH_SW || hide > 0.2f;
        float baseTy = col * dockTravelPx + 12f * dp * hide;
        if (swC > 0.001f) {
            float sc = clamp(cardScale, 0.5f, 1f);
            float tx = followX * Math.min(1f, swC / 0.12f);
            float liftY = cardBottomDeltaY + dockBottomMarginPx * (1f - sc);
            return new DockPose(alpha, sc, tx, baseTy + liftY, passThrough);
        }
        return new DockPose(alpha, 1f, 0f, baseTy, passThrough);
    }

    public static DomainSlidePose computeDomainSlide(
            float progress, float innerSlotWidth, boolean hasIncoming) {
        float p = clamp(progress, -1f, 1f);
        if (Math.abs(p) < 0.001f) return new DomainSlidePose(0f, 1f, 0f, 0f, false);
        float slotW = Math.max(1f, innerSlotWidth);
        if (!hasIncoming) return new DomainSlidePose(p * slotW * 0.18f, 1f, 0f, 0f, false);
        float travel = slotW * 0.90f;
        float curAlpha = clamp01(1f - Math.abs(p) * 1.75f);
        float incNorm = p > 0f ? (p - 1f) : (p + 1f);
        float incAlpha = clamp01(1f - Math.abs(incNorm) * 1.75f);
        return new DomainSlidePose(p * travel, curAlpha, incNorm * travel, incAlpha, incAlpha > 0.001f);
    }
}
