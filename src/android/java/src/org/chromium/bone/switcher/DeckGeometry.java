// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.switcher;

import org.chromium.bone.motion.MathCurves;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java geometry, hit-testing, dock-lift, domain-slide, and thumbnail-priority math for Bone's
 * Recent Tabs card stack ({@code BoneSwitcherLayout}).
 *
 * <p>Preserves bit-for-bit v3.7 physical continuity and iOS Recent Apps horizontal overlapping
 * stack geometry while being 100% deterministic and host-JVM unit-tested.
 */
@NullMarked
public final class DeckGeometry {
    public static final float PROTO_WIDTH = 390f;
    public static final int INVALID_TAB_ID = -1;

    /** Frame-level viewport and card-band metrics computed once per compositor frame. */
    public static final class FrameMetrics {
        public final float width;
        public final float height;
        public final float pageTop;
        public final float pageHeight;
        public final float s;
        public final float s1;
        public final float targetScale;
        public final float baseScale;
        public final float radius;
        public final float originX;
        public final float bandCenterY;
        public final float unit;

        FrameMetrics(
                float width,
                float height,
                float pageTop,
                float pageHeight,
                float s,
                float s1,
                float targetScale,
                float baseScale,
                float radius,
                float originX,
                float bandCenterY,
                float unit) {
            this.width = width;
            this.height = height;
            this.pageTop = pageTop;
            this.pageHeight = pageHeight;
            this.s = s;
            this.s1 = s1;
            this.targetScale = targetScale;
            this.baseScale = baseScale;
            this.radius = radius;
            this.originX = originX;
            this.bandCenterY = bandCenterY;
            this.unit = unit;
        }
    }

    /** Computed screen-space pose of a single visible card in the deck. */
    public static final class CardPose {
        public final int index;
        public final float d;
        public final float absD;
        public final float x;
        public final float y;
        public final float scaleX;
        public final float scaleY;
        public final float alpha;
        public final float dimAlpha;

        public CardPose(
                int index,
                float d,
                float absD,
                float x,
                float y,
                float scaleX,
                float scaleY,
                float alpha,
                float dimAlpha) {
            this.index = index;
            this.d = d;
            this.absD = absD;
            this.x = x;
            this.y = y;
            this.scaleX = scaleX;
            this.scaleY = scaleY;
            this.alpha = alpha;
            this.dimAlpha = dimAlpha;
        }
    }

    /** Symmetric 1:1 URL slide snapshot anchored to {@code Math.round(pos)}. */
    public static final class DomainSlideResult {
        public final int baseTabId;
        public final int incomingTabId;
        public final float progress;

        public DomainSlideResult(int baseTabId, int incomingTabId, float progress) {
            this.baseTabId = baseTabId;
            this.incomingTabId = incomingTabId;
            this.progress = progress;
        }
    }

    /** Live lifting-card bottom-edge metrics used to ride the browsing dock up with the card. */
    public static final class DockMotionResult {
        public final float sw;
        public final float cardBottomDeltaY;
        public final float cardScale;
        public final float followX;

        public DockMotionResult(float sw, float cardBottomDeltaY, float cardScale, float followX) {
            this.sw = sw;
            this.cardBottomDeltaY = cardBottomDeltaY;
            this.cardScale = cardScale;
            this.followX = followX;
        }
    }

    private DeckGeometry() {}

    public static float computeUnit(float widthPx, float heightPx) {
        float shortSide = Math.min(widthPx, heightPx);
        return Math.max(1f, shortSide > 0f ? shortSide : widthPx) / PROTO_WIDTH;
    }

    public static FrameMetrics computeFrame(
            float widthPx,
            float heightPx,
            float contentOffsetPx,
            float bottomControlsHeightPx,
            float bottomChromeHeightPx,
            float rawSw) {
        float unit = computeUnit(widthPx, heightPx);
        float pageTop = Math.max(0f, contentOffsetPx);
        float pageHeight = Math.max(1f, heightPx - pageTop - bottomControlsHeightPx);
        float s = MathCurves.clamp(rawSw, -0.06f, 1.1f);
        float s1 = MathCurves.clamp01(s);

        float topChrome = pageTop + 52f * unit;
        float availH = Math.max(96f * unit, heightPx - topChrome - bottomChromeHeightPx - 44f * unit);
        float minScale = widthPx > heightPx ? 0.30f : 0.48f;
        float targetScale = MathCurves.clamp(availH / Math.max(1f, pageHeight), minScale, 0.72f);
        float baseScale = 1f - (1f - targetScale) * s;
        float radius = 28f * s1 * unit;
        float originX = widthPx * 0.5f;
        float bandCenterY = topChrome + availH * 0.5f;
        return new FrameMetrics(
                widthPx,
                heightPx,
                pageTop,
                pageHeight,
                s,
                s1,
                targetScale,
                baseScale,
                radius,
                originX,
                bandCenterY,
                unit);
    }

    /**
     * Computes card {@code index}'s 2D pose (strictly 2D scale + translation for {@code cc::slim}).
     * Older cards ({@code d < 0}) shingle cleanly to the left behind the focused card; newer cards
     * ({@code d >= 0}) space cleanly side-by-side to the right.
     */
    public static @Nullable CardPose computeCardPose(
            FrameMetrics f,
            int index,
            float cardShift,
            float cardLift,
            float deckPos,
            float bucketOffsetX) {
        float d = (index + cardShift) - deckPos;
        float ad = Math.abs(d);
        if (d < -5.2f || d > 2.6f) return null;

        float stackX;
        float depthScale;
        float dimAlpha;
        if (d >= 0f) {
            float rightPitch = f.width * f.targetScale * 0.88f + 16f * f.unit;
            stackX = d * rightPitch;
            depthScale = 1f;
            dimAlpha = 0f;
        } else {
            float leftD = -d;
            stackX = -(float) (154f * (1.0 - Math.exp(-leftD * 0.76)) + 15f * leftD) * f.unit;
            depthScale = (float) Math.pow(0.945, leftD);
            dimAlpha = MathCurves.clamp(leftD * 0.14f, 0f, 0.48f) * f.s1;
        }

        float flatX = d * (f.width + 14f * f.unit);
        float cx = MathCurves.lerp(flatX, stackX, f.s1);

        float scale = MathCurves.lerp(1f, depthScale, f.s1) * f.baseScale;
        float cardW = f.width * scale;
        float cardH = f.pageHeight * scale;
        float x = f.originX + cx - cardW * 0.5f + bucketOffsetX;

        float y0 = f.pageTop;
        float y1 = f.bandCenterY - cardH * 0.5f;
        float y = MathCurves.lerp(y0, y1, f.s1) + cardLift * f.unit;

        float liftAlpha = cardLift < 0f ? Math.max(0f, 1f + cardLift / 520f) : 1f;
        float depthAlpha = d < -3.4f ? Math.max(0f, 1f - (-d - 3.4f) / 1.8f) : 1f;
        float alpha = liftAlpha * depthAlpha;
        if (alpha <= 0.01f) return null;

        return new CardPose(index, d, ad, x, y, scale, scale, alpha, dimAlpha);
    }

    /**
     * Front-to-back hit test matching monotonic z-order ({@code N-1} front down to {@code 0} back).
     * Returns the hit card index, or {@code fallbackIndex} if the touch missed all cards.
     */
    public static int hitTestCard(
            FrameMetrics f,
            int count,
            float[] shifts,
            float[] lifts,
            float deckPos,
            float bucketOffsetX,
            float touchX,
            float touchY,
            int fallbackIndex) {
        if (count <= 0) return -1;
        for (int i = count - 1; i >= 0; i--) {
            CardPose p = computeCardPose(f, i, shifts[i], lifts[i], deckPos, bucketOffsetX);
            if (p == null) continue;
            float w = f.width * p.scaleX;
            float h = f.pageHeight * p.scaleY;
            if (touchX >= p.x && touchX <= p.x + w && touchY >= p.y && touchY <= p.y + h) {
                return p.index;
            }
        }
        return fallbackIndex;
    }

    /**
     * Computes symmetric domain-slide progress across midpoint {@code 0.5} with end-card
     * rubber-band and settling {@code openTabId} lock-in.
     */
    public static @Nullable DomainSlideResult computeDomainSlide(
            int[] tabIds, float pos, int openTabId, boolean settlingNoBarDrag) {
        int n = tabIds.length;
        if (n == 0) return null;

        if (openTabId != INVALID_TAB_ID && settlingNoBarDrag) {
            int openIdx = -1;
            for (int i = 0; i < n; i++) {
                if (tabIds[i] == openTabId) {
                    openIdx = i;
                    break;
                }
            }
            if (openIdx < 0
                    || Math.abs(pos - openIdx) < 0.015f
                    || (openIdx == 0 && pos <= 0f)
                    || (openIdx == n - 1 && pos >= n - 1)) {
                return new DomainSlideResult(openTabId, INVALID_TAB_ID, 0f);
            }
        }

        if (pos < 0f) {
            return new DomainSlideResult(tabIds[0], INVALID_TAB_ID, MathCurves.clamp01(-pos));
        }
        if (pos > n - 1) {
            return new DomainSlideResult(
                    tabIds[n - 1], INVALID_TAB_ID, -MathCurves.clamp01(pos - (n - 1)));
        }

        int anchor = Math.max(0, Math.min(n - 1, Math.round(pos)));
        float diff = pos - anchor;
        if (Math.abs(diff) < 0.002f) {
            return new DomainSlideResult(tabIds[anchor], INVALID_TAB_ID, 0f);
        }
        int neighbor = diff > 0f ? anchor + 1 : anchor - 1;
        int incomingId = (neighbor >= 0 && neighbor < n) ? tabIds[neighbor] : INVALID_TAB_ID;
        return new DomainSlideResult(tabIds[anchor], incomingId, -diff);
    }

    /** Computes the lifting front card's bottom-edge delta for physical browsing-dock attachment. */
    public static DockMotionResult computeDockMotion(
            FrameMetrics f, float frontLiftUnits, boolean frontClosing, float followX) {
        float s1 = f.s1;
        float cardScale = 1f - (1f - f.targetScale) * s1;
        float cardH = f.pageHeight * cardScale;
        float cardTop = MathCurves.lerp(f.pageTop, f.bandCenterY - 0.5f * cardH, s1);
        float cardBottom = cardTop + cardH;
        float restBottom = f.pageTop + f.pageHeight;
        float liftPx = frontClosing ? 0f : frontLiftUnits * f.unit;
        return new DockMotionResult(s1, (cardBottom - restBottom) + liftPx, cardScale, followX);
    }

    /**
     * Plans priority-ordered thumbnail tab IDs (active visible sorted by {@code |d|}, peer visible
     * sorted by {@code |d|}, then {@code front ± 1, ± 2} neighbors) capped to {@code maxSlots}.
     */
    public static List<Integer> planThumbnails(
            int[] activeTabIds,
            List<CardPose> activePoses,
            int[] peerTabIds,
            List<CardPose> peerPoses,
            float deckPos,
            int maxSlots) {
        List<CardPose> byFocus = new ArrayList<>(activePoses);
        byFocus.sort((a, b) -> Float.compare(a.absD, b.absD));
        List<Integer> wanted = new ArrayList<>();
        for (CardPose p : byFocus) {
            int id = activeTabIds[p.index];
            if (!wanted.contains(id)) wanted.add(id);
        }
        if (!peerPoses.isEmpty()) {
            List<CardPose> peerFocus = new ArrayList<>(peerPoses);
            peerFocus.sort((a, b) -> Float.compare(a.absD, b.absD));
            for (CardPose p : peerFocus) {
                int id = peerTabIds[p.index];
                if (!wanted.contains(id)) wanted.add(id);
            }
        }
        if (activeTabIds.length > 0) {
            int front = Math.max(0, Math.min(activeTabIds.length - 1, Math.round(deckPos)));
            for (int d = 1; d <= 2; d++) {
                int left = front - d;
                if (left >= 0 && !wanted.contains(activeTabIds[left])) {
                    wanted.add(activeTabIds[left]);
                }
                int right = front + d;
                if (right < activeTabIds.length && !wanted.contains(activeTabIds[right])) {
                    wanted.add(activeTabIds[right]);
                }
            }
        }
        if (wanted.size() > maxSlots) {
            return new ArrayList<>(wanted.subList(0, maxSlots));
        }
        return wanted;
    }
}
