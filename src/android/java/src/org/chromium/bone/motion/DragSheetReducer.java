// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.motion;

import org.chromium.build.annotations.NullMarked;

/**
 * Pure-Java state/pose math for Bone's spring-driven bottom sheets (1-stage dismissible sheets and
 * 2-stage expandable + dock-anchored sheets like Control Center).
 */
@NullMarked
public final class DragSheetReducer {
    /** Action decided when the user releases a vertical sheet drag. */
    public enum ReleaseAction {
        EXPAND,
        REST,
        DISMISS,
    }

    /** Computed visual pose for a sheet at spring position {@code y}. */
    public static final class Pose {
        public final float translationY;
        public final float expandProgress;
        public final float openProgress;
        public final float scrimAlpha;
        public final float cardAlpha;
        public final float contentAlpha;
        public final float handleAlpha;
        public final float dockAlpha;

        public Pose(
                float translationY,
                float expandProgress,
                float openProgress,
                float scrimAlpha,
                float cardAlpha,
                float contentAlpha,
                float handleAlpha,
                float dockAlpha) {
            this.translationY = translationY;
            this.expandProgress = expandProgress;
            this.openProgress = openProgress;
            this.scrimAlpha = scrimAlpha;
            this.cardAlpha = cardAlpha;
            this.contentAlpha = contentAlpha;
            this.handleAlpha = handleAlpha;
            this.dockAlpha = dockAlpha;
        }
    }

    private DragSheetReducer() {}

    /**
     * Computes visual pose for a sheet with resting offset {@code 0}, upward expansion up to {@code
     * -maxExpand}, and dismissed position {@code closedY}.
     *
     * <p>When {@code dockAnchored} is true (Control Center Home), the card background blooms over
     * {@code openP: 0.08 -> 0.40} and controls below the dock bloom over {@code openP: 0.20 ->
     * 0.52}, keeping the floating bottom dock crisp at {@code alpha = 1f} with zero ghosting below
     * the landing bar.
     */
    public static Pose computePose(
            float y,
            float maxExpand,
            float closedY,
            float restHeight,
            boolean dockAnchored,
            boolean dismissPending) {
        float visualOffset;
        if (maxExpand > 0f && y < -maxExpand) {
            visualOffset = -maxExpand + (y + maxExpand) * 0.14f;
        } else if (maxExpand <= 0f && y < 0f) {
            visualOffset = y * 0.12f;
        } else if (dockAnchored && !dismissPending && y > closedY) {
            visualOffset = closedY + (y - closedY) * 0.12f;
        } else {
            visualOffset = y;
        }

        float translationY = maxExpand + visualOffset;
        float expandP =
                maxExpand > 0f ? MathCurves.clamp01(-visualOffset / maxExpand) : 0f;
        float denom = Math.max(1f, dockAnchored ? closedY : restHeight);
        float openP = MathCurves.clamp01(1f - Math.max(0f, visualOffset) / denom);

        if (dockAnchored) {
            float cardP = MathCurves.smoothstep(0.08f, 0.40f, openP);
            float contentP = MathCurves.smoothstep(0.20f, 0.52f, openP);
            return new Pose(translationY, expandP, openP, openP, cardP, contentP, cardP, 1f);
        }
        return new Pose(translationY, expandP, openP, openP, 1f, 1f, 1f, 1f);
    }

    /**
     * Decides whether releasing a drag at position {@code y} with velocity {@code vyPx} (downward
     * positive) should expand, settle to rest, or dismiss in one continuous motion.
     */
    public static ReleaseAction resolveRelease(
            float y,
            float vyPx,
            float maxExpand,
            float dismissDistancePx,
            float dp,
            boolean singleMotionDismissFromExpanded) {
        float projected = y + vyPx * 0.18f;
        float dismissFling = 620f * dp;
        float strongDismissFling = 1150f * dp;
        float expandFling = -460f * dp;

        if (maxExpand > 0f) {
            if (y < 0f) {
                if (singleMotionDismissFromExpanded
                        && (projected > dismissDistancePx || vyPx > strongDismissFling)) {
                    return ReleaseAction.DISMISS;
                }
                if (vyPx < expandFling || (vyPx <= dismissFling && projected < -maxExpand * 0.42f)) {
                    return ReleaseAction.EXPAND;
                }
                return ReleaseAction.REST;
            }
            if (vyPx < expandFling && projected < -maxExpand * 0.25f) {
                return ReleaseAction.EXPAND;
            }
        }

        if (vyPx > dismissFling || projected > dismissDistancePx) {
            return ReleaseAction.DISMISS;
        }
        return ReleaseAction.REST;
    }

    /**
     * Returns whether a dismissing spring has effectively reached its target (tighter tolerance for
     * dock-anchored handoff so the live bottom bar never jumps by >1.5dp on swap).
     */
    public static boolean isDismissComplete(
            float currentY, float endY, boolean atRest, boolean dockAnchored, float dp) {
        if (atRest) return true;
        if (dockAnchored) return currentY >= endY - 1.5f * dp;
        return currentY >= endY * 0.92f;
    }
}
