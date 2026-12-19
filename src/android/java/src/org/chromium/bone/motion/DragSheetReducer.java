// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.motion;

import static org.chromium.bone.motion.MathCurves.clamp01;
import static org.chromium.bone.motion.MathCurves.smoothstep;

import org.chromium.build.annotations.NullMarked;

/** Pure-Java pose & release math for Bone's 1-stage and 2-stage dock-anchored bottom sheets. */
@NullMarked
public final class DragSheetReducer {
    public enum ReleaseAction {
        EXPAND,
        REST,
        DISMISS,
    }

    public static final class Pose {
        public final float translationY, expandProgress, openProgress, scrimAlpha;
        public final float cardAlpha, contentAlpha, handleAlpha, dockAlpha;

        public Pose(
                float translationY, float expandProgress, float openProgress, float scrimAlpha,
                float cardAlpha, float contentAlpha, float handleAlpha, float dockAlpha) {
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

    public static Pose computePose(
            float y, float maxExpand, float closedY, float restHeight,
            boolean dockAnchored, boolean dismissPending) {
        float visualOffset;
        if (maxExpand > 0f && y < -maxExpand) visualOffset = -maxExpand + (y + maxExpand) * 0.14f;
        else if (maxExpand <= 0f && y < 0f) visualOffset = y * 0.12f;
        else if (dockAnchored && !dismissPending && y > closedY) visualOffset = closedY + (y - closedY) * 0.12f;
        else visualOffset = y;

        float translationY = maxExpand + visualOffset;
        float expandP = maxExpand > 0f ? clamp01(-visualOffset / maxExpand) : 0f;
        float openP = clamp01(1f - Math.max(0f, visualOffset) / Math.max(1f, dockAnchored ? closedY : restHeight));
        if (dockAnchored) {
            float cardP = smoothstep(0.08f, 0.40f, openP);
            float contentP = smoothstep(0.20f, 0.52f, openP);
            return new Pose(translationY, expandP, openP, openP, cardP, contentP, cardP, 1f);
        }
        return new Pose(translationY, expandP, openP, openP, 1f, 1f, 1f, 1f);
    }

    public static ReleaseAction resolveRelease(
            float y, float vyPx, float maxExpand, float dismissDistancePx,
            float dp, boolean singleMotionDismissFromExpanded) {
        float projected = y + vyPx * 0.18f;
        float dismissFling = 620f * dp;
        float expandFling = -460f * dp;
        if (maxExpand > 0f) {
            if (y < 0f) {
                if (singleMotionDismissFromExpanded
                        && (projected > dismissDistancePx || vyPx > 1150f * dp)) {
                    return ReleaseAction.DISMISS;
                }
                return vyPx < expandFling || (vyPx <= dismissFling && projected < -maxExpand * 0.42f)
                        ? ReleaseAction.EXPAND
                        : ReleaseAction.REST;
            }
            if (vyPx < expandFling && projected < -maxExpand * 0.25f) return ReleaseAction.EXPAND;
        }
        return vyPx > dismissFling || projected > dismissDistancePx
                ? ReleaseAction.DISMISS
                : ReleaseAction.REST;
    }

    public static boolean isDismissComplete(
            float currentY, float endY, boolean atRest, boolean dockAnchored, float dp) {
        if (atRest) return true;
        return dockAnchored ? currentY >= endY - 1.5f * dp : currentY >= endY * 0.92f;
    }
}
