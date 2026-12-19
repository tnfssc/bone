// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.shell;

import org.chromium.bone.motion.MathCurves;
import org.chromium.build.annotations.NullMarked;

/**
 * Pure-Java state & geometry reducer for Bone's browsing shell ({@code BoneChromeView} + {@code
 * BoneDockView}). Centralizes every v3.7 physical-continuity threshold and curve in one audited,
 * host-JVM unit-tested location.
 */
@NullMarked
public final class ShellStateReducer {
    /** Switcher progress above which the lifted browsing dock passes touches straight through. */
    public static final float DOCK_TOUCH_PASSTHROUGH_SW = 0.15f;

    /** Switcher progress band across which the lifting browsing dock stays 100% crisp, then fades. */
    public static final float DOCK_FADE_START_SW = 0.22f;

    public static final float DOCK_FADE_END_SW = 0.58f;

    /** Switcher progress at which the switcher bottom bar begins rising from below screen edge. */
    public static final float SWITCHER_BAR_RISE_START_SW = 0.28f;

    public static final float SWITCHER_BAR_RISE_END_SW = 0.85f;

    /** Switcher progress at which toast clearance switches from browsing dock to switcher bar. */
    public static final float TOAST_SWITCHER_THRESHOLD_SW = 0.25f;

    /** Switcher progress at which the status bar switches to dark-canvas light icons. */
    public static final float DARK_STATUS_BAR_SW = 0.35f;

    public static final class DockPose {
        public final float alpha;
        public final boolean visible;
        public final float scale;
        public final float translationX;
        public final float translationY;
        public final boolean passThroughTouch;

        public DockPose(
                float alpha,
                float scale,
                float translationX,
                float translationY,
                boolean passThroughTouch) {
            this.alpha = alpha;
            this.visible = alpha > 0.01f;
            this.scale = scale;
            this.translationX = translationX;
            this.translationY = translationY;
            this.passThroughTouch = passThroughTouch;
        }
    }

    public static final class DomainSlidePose {
        public final float currentTx;
        public final float currentAlpha;
        public final float incomingTx;
        public final float incomingAlpha;
        public final boolean showIncoming;

        public DomainSlidePose(
                float currentTx,
                float currentAlpha,
                float incomingTx,
                float incomingAlpha,
                boolean showIncoming) {
            this.currentTx = currentTx;
            this.currentAlpha = currentAlpha;
            this.incomingTx = incomingTx;
            this.incomingAlpha = incomingAlpha;
            this.showIncoming = showIncoming;
        }
    }

    /** Shadow state machine mirroring Chromium's internal horizontal {@code ToolbarSwipeLayout}. */
    public static final class ToolbarSwipeShadow {
        public boolean active;
        public boolean animating;
        public boolean committed;
        public boolean swipeRight;
        public float offsetPx;
        public float animStart;
        public float animEnd;
        public long animStartMs;
        public long animDurationMs;

        public void start(boolean swipeRight) {
            this.active = true;
            this.animating = false;
            this.committed = false;
            this.swipeRight = swipeRight;
            this.offsetPx = 0f;
        }

        /** Updates drag offset clamped to {@code [0, width]} or {@code [-width, 0]}. */
        public float updateOffset(float tx, float width) {
            float w = Math.max(1f, width);
            float offsetStart = swipeRight ? 0f : w;
            offsetPx = MathCurves.clamp(offsetStart + tx, 0f, w) - offsetStart;
            return offsetPx / w;
        }

        /** Adds fling velocity kick ({@code vx / 30f}, clamped to {@code ±w/2}). */
        public float applyFlingKick(float tx, float vx, float width) {
            float w = Math.max(1f, width);
            float kickRange = w * 0.5f;
            float kickX = MathCurves.clamp(vx / 30f, -kickRange, kickRange);
            return updateOffset(tx + kickX, w);
        }

        /** Decides commit vs snap-back and begins quadratic ease-out settle animation. */
        public boolean finish(float width, float dp, boolean hasIncoming, long nowMs) {
            float w = Math.max(1f, width);
            float commitDist = Math.min(90f * dp, w / 3f);
            float start = offsetPx / w;
            float end = 0f;
            boolean didCommit = false;
            if (hasIncoming && offsetPx > commitDist) {
                end = 1f;
                didCommit = true;
            } else if (hasIncoming && offsetPx < -commitDist) {
                end = -1f;
                didCommit = true;
            }
            animating = true;
            committed = didCommit;
            animStart = start;
            animEnd = end;
            animStartMs = nowMs;
            animDurationMs = Math.max(80L, Math.round(500f * Math.abs(end - start)));
            return didCommit;
        }

        /** Steps settle animation; returns normalized progress in {@code [-1, 1]}. */
        public float stepAnimation(long nowMs) {
            if (!animating) return 0f;
            float raw =
                    MathCurves.clamp01(
                            (nowMs - animStartMs) / (float) Math.max(1L, animDurationMs));
            float eased = MathCurves.easeOutQuad(raw);
            float progress = MathCurves.lerp(animStart, animEnd, eased);
            if (raw >= 1f) {
                if (!committed || (nowMs - animStartMs) >= animDurationMs + 500L) {
                    clear();
                    return 0f;
                }
            }
            return progress;
        }

        public void clear() {
            active = false;
            animating = false;
            committed = false;
            offsetPx = 0f;
            animStart = 0f;
            animEnd = 0f;
            animStartMs = 0L;
            animDurationMs = 0L;
        }
    }

    private ShellStateReducer() {}

    /**
     * Computes browsing dock pose (alpha, scale, translation, touch pass-through) from all active
     * shell axes. Preserves 100% of v3.7's physical dock-lift & slight-up URL contrast curves.
     */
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
        float hide = MathCurves.clamp01(searchHide);
        float col = MathCurves.clamp01(collapse);
        float swClamped = MathCurves.clamp01(sw);

        // Stays 100% crisp across slight-up + horizontal tab swipe (sw <= 0.22), then dissolves
        // smoothly (0.22 -> 0.58) as the switcher bottom bar rises from below the screen edge.
        float swFade = 1f - MathCurves.smoothstep(DOCK_FADE_START_SW, DOCK_FADE_END_SW, swClamped);
        float alpha =
                showDock
                        ? Math.max(0f, 1f - 1.25f * hide)
                                * Math.max(0f, 1f - 1.35f * col)
                                * swFade
                        : 0f;

        boolean passThrough = swClamped > DOCK_TOUCH_PASSTHROUGH_SW || hide > 0.2f;
        float baseTy = col * dockTravelPx + 12f * dp * hide;

        if (swClamped > 0.001f) {
            float sc = MathCurves.clamp(cardScale, 0.5f, 1f);
            float followWeight = Math.min(1f, swClamped / 0.12f);
            float tx = followX * followWeight;
            float liftY = cardBottomDeltaY + dockBottomMarginPx * (1f - sc);
            return new DockPose(alpha, sc, tx, baseTy + liftY, passThrough);
        }
        return new DockPose(alpha, 1f, 0f, baseTy, passThrough);
    }

    /**
     * Computes symmetric 1:1 horizontal domain-slide transforms inside {@code BoneDockView}'s inner
     * padded slot width ({@code travel = 0.90 * slotW}, symmetric center-distance fade {@code
     * clamp(1 - dist * 1.75, 0, 1)}, end-card rubber-band {@code 0.18 * slotW}).
     */
    public static DomainSlidePose computeDomainSlide(
            float progress, float innerSlotWidth, boolean hasIncoming) {
        float p = MathCurves.clamp(progress, -1f, 1f);
        if (Math.abs(p) < 0.001f) {
            return new DomainSlidePose(0f, 1f, 0f, 0f, false);
        }
        float slotW = Math.max(1f, innerSlotWidth);
        if (!hasIncoming) {
            float rubber = p * slotW * 0.18f;
            return new DomainSlidePose(rubber, 1f, 0f, 0f, false);
        }
        float travel = slotW * 0.90f;
        float curTx = p * travel;
        float curDist = Math.abs(p);
        float curAlpha = MathCurves.clamp01(1f - curDist * 1.75f);

        float incNorm = p > 0f ? (p - 1f) : (p + 1f);
        float incTx = incNorm * travel;
        float incDist = Math.abs(incNorm);
        float incAlpha = MathCurves.clamp01(1f - incDist * 1.75f);
        return new DomainSlidePose(curTx, curAlpha, incTx, incAlpha, incAlpha > 0.001f);
    }
}
