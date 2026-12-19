// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.switcher;

import static org.chromium.bone.motion.MathCurves.clamp;
import static org.chromium.bone.motion.MathCurves.clamp01;
import static org.chromium.bone.motion.MathCurves.lerp;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Pure-Java geometry, hit-testing, dock-lift, domain-slide, and thumbnail planner for Recent Tabs. */
@NullMarked
public final class DeckGeometry {
    public static final float PROTO_WIDTH = 390f;
    public static final int INVALID_TAB_ID = -1;

    public static final class FrameMetrics {
        public final float width, height, pageTop, pageHeight, s, s1;
        public final float targetScale, baseScale, radius, originX, bandCenterY, unit;

        FrameMetrics(
                float w, float h, float pageTop, float pageH, float s, float s1,
                float targetScale, float baseScale, float radius,
                float originX, float bandCenterY, float unit) {
            this.width = w;
            this.height = h;
            this.pageTop = pageTop;
            this.pageHeight = pageH;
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

    public static final class CardPose {
        public final int index;
        public final float d, absD, x, y, scaleX, scaleY, alpha, dimAlpha;

        public CardPose(
                int index, float d, float absD, float x, float y,
                float scaleX, float scaleY, float alpha, float dimAlpha) {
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

    public static final class DomainSlideResult {
        public final int baseTabId, incomingTabId;
        public final float progress;

        public DomainSlideResult(int baseTabId, int incomingTabId, float progress) {
            this.baseTabId = baseTabId;
            this.incomingTabId = incomingTabId;
            this.progress = progress;
        }
    }

    public static final class DockMotionResult {
        public final float sw, cardBottomDeltaY, cardScale, followX;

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
            float widthPx, float heightPx, float contentOffsetPx,
            float bottomControlsHeightPx, float bottomChromeHeightPx, float rawSw) {
        float unit = computeUnit(widthPx, heightPx);
        float pageTop = Math.max(0f, contentOffsetPx);
        float pageHeight = Math.max(1f, heightPx - pageTop - bottomControlsHeightPx);
        float s = clamp(rawSw, -0.06f, 1.1f);
        float s1 = clamp01(s);
        float topChrome = pageTop + 52f * unit;
        float availH = Math.max(96f * unit, heightPx - topChrome - bottomChromeHeightPx - 44f * unit);
        float minScale = widthPx > heightPx ? 0.30f : 0.48f;
        float targetScale = clamp(availH / Math.max(1f, pageHeight), minScale, 0.72f);
        return new FrameMetrics(
                widthPx, heightPx, pageTop, pageHeight, s, s1,
                targetScale, 1f - (1f - targetScale) * s, 28f * s1 * unit,
                widthPx * 0.5f, topChrome + availH * 0.5f, unit);
    }

    public static @Nullable CardPose computeCardPose(
            FrameMetrics f, int index, float cardShift, float cardLift,
            float deckPos, float bucketOffsetX) {
        float d = (index + cardShift) - deckPos;
        if (d < -5.2f || d > 2.6f) return null;

        float stackX, depthScale, dimAlpha;
        if (d >= 0f) {
            stackX = d * (f.width * f.targetScale * 0.88f + 16f * f.unit);
            depthScale = 1f;
            dimAlpha = 0f;
        } else {
            float leftD = -d;
            stackX = -(float) (154f * (1.0 - Math.exp(-leftD * 0.76)) + 15f * leftD) * f.unit;
            depthScale = (float) Math.pow(0.945, leftD);
            dimAlpha = clamp(leftD * 0.14f, 0f, 0.48f) * f.s1;
        }

        float cx = lerp(d * (f.width + 14f * f.unit), stackX, f.s1);
        float scale = lerp(1f, depthScale, f.s1) * f.baseScale;
        float x = f.originX + cx - f.width * scale * 0.5f + bucketOffsetX;
        float y = lerp(f.pageTop, f.bandCenterY - f.pageHeight * scale * 0.5f, f.s1) + cardLift * f.unit;
        float alpha = (cardLift < 0f ? Math.max(0f, 1f + cardLift / 520f) : 1f)
                * (d < -3.4f ? Math.max(0f, 1f - (-d - 3.4f) / 1.8f) : 1f);
        return alpha <= 0.01f ? null : new CardPose(index, d, Math.abs(d), x, y, scale, scale, alpha, dimAlpha);
    }

    public static int hitTestCard(
            FrameMetrics f, int count, float[] shifts, float[] lifts,
            float deckPos, float bucketOffsetX, float touchX, float touchY, int fallbackIndex) {
        if (count <= 0) return -1;
        for (int i = count - 1; i >= 0; i--) {
            CardPose p = computeCardPose(f, i, shifts[i], lifts[i], deckPos, bucketOffsetX);
            if (p != null
                    && touchX >= p.x && touchX <= p.x + f.width * p.scaleX
                    && touchY >= p.y && touchY <= p.y + f.pageHeight * p.scaleY) {
                return p.index;
            }
        }
        return fallbackIndex;
    }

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
            if (openIdx < 0 || Math.abs(pos - openIdx) < 0.015f
                    || (openIdx == 0 && pos <= 0f) || (openIdx == n - 1 && pos >= n - 1)) {
                return new DomainSlideResult(openTabId, INVALID_TAB_ID, 0f);
            }
        }
        if (pos < 0f) return new DomainSlideResult(tabIds[0], INVALID_TAB_ID, clamp01(-pos));
        if (pos > n - 1) return new DomainSlideResult(tabIds[n - 1], INVALID_TAB_ID, -clamp01(pos - (n - 1)));

        int anchor = Math.max(0, Math.min(n - 1, Math.round(pos)));
        float diff = pos - anchor;
        if (Math.abs(diff) < 0.002f) return new DomainSlideResult(tabIds[anchor], INVALID_TAB_ID, 0f);
        int neighbor = diff > 0f ? anchor + 1 : anchor - 1;
        return new DomainSlideResult(
                tabIds[anchor], neighbor >= 0 && neighbor < n ? tabIds[neighbor] : INVALID_TAB_ID, -diff);
    }

    public static DockMotionResult computeDockMotion(
            FrameMetrics f, float frontLiftUnits, boolean frontClosing, float followX) {
        float s1 = f.s1;
        float cardScale = 1f - (1f - f.targetScale) * s1;
        float cardH = f.pageHeight * cardScale;
        float cardBottom = lerp(f.pageTop, f.bandCenterY - 0.5f * cardH, s1) + cardH;
        float liftPx = frontClosing ? 0f : frontLiftUnits * f.unit;
        return new DockMotionResult(s1, (cardBottom - (f.pageTop + f.pageHeight)) + liftPx, cardScale, followX);
    }

    public static List<Integer> planThumbnails(
            int[] activeTabIds, List<CardPose> activePoses,
            int[] peerTabIds, List<CardPose> peerPoses, float deckPos, int maxSlots) {
        LinkedHashSet<Integer> wanted = new LinkedHashSet<>();
        addByFocus(wanted, activeTabIds, activePoses);
        addByFocus(wanted, peerTabIds, peerPoses);
        if (activeTabIds.length > 0) {
            int front = Math.max(0, Math.min(activeTabIds.length - 1, Math.round(deckPos)));
            for (int d = 1; d <= 2; d++) {
                if (front - d >= 0) wanted.add(activeTabIds[front - d]);
                if (front + d < activeTabIds.length) wanted.add(activeTabIds[front + d]);
            }
        }
        List<Integer> list = new ArrayList<>(wanted);
        return list.size() > maxSlots ? new ArrayList<>(list.subList(0, maxSlots)) : list;
    }

    private static void addByFocus(LinkedHashSet<Integer> out, int[] ids, List<CardPose> poses) {
        if (poses.isEmpty()) return;
        List<CardPose> sorted = new ArrayList<>(poses);
        sorted.sort((a, b) -> Float.compare(a.absD, b.absD));
        for (CardPose p : sorted) out.add(ids[p.index]);
    }
}
