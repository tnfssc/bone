// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.switcher;

import static org.chromium.bone.TestRunner.assertEquals;
import static org.chromium.bone.TestRunner.assertFloatEquals;
import static org.chromium.bone.TestRunner.assertTrue;

import org.chromium.bone.TestRunner.Test;

import java.util.ArrayList;
import java.util.List;

public final class DeckGeometryTest {
    private static DeckGeometry.FrameMetrics phoneFrame(float sw) {
        return DeckGeometry.computeFrame(1080f, 2400f, 63f, 0f, 240f, sw);
    }

    @Test
    public void cardShingleOrdersLeftAndRightCleanly() {
        DeckGeometry.FrameMetrics f = phoneFrame(1f);
        DeckGeometry.CardPose older = DeckGeometry.computeCardPose(f, 0, 0f, 0f, 1f, 0f);
        DeckGeometry.CardPose focused = DeckGeometry.computeCardPose(f, 1, 0f, 0f, 1f, 0f);
        DeckGeometry.CardPose newer = DeckGeometry.computeCardPose(f, 2, 0f, 0f, 1f, 0f);

        assertTrue(older != null && focused != null && newer != null, "all 3 cards visible");
        assertTrue(older.x < focused.x && focused.x < newer.x, "strict left-to-right ordering");
        assertTrue(older.scaleX < focused.scaleX, "older card scaled down behind front card");
        assertFloatEquals(focused.scaleX, newer.scaleX, 0.0001f, "newer card full scale");
        assertTrue(older.dimAlpha > 0f, "older card subtly dimmed");
        assertFloatEquals(0f, focused.dimAlpha, 0.0001f, "focused card undimmed");
        assertFloatEquals(0f, newer.dimAlpha, 0.0001f, "newer card undimmed");

        // Cards far outside [-5.2, 2.6] cull cleanly.
        assertEquals(null, DeckGeometry.computeCardPose(f, 0, 0f, 0f, 6.0f, 0f), "culled far left");
        assertEquals(null, DeckGeometry.computeCardPose(f, 10, 0f, 0f, 6.0f, 0f), "culled far right");
    }

    @Test
    public void hitTestRespectsMonotonicFrontToBackZOrder() {
        DeckGeometry.FrameMetrics f = phoneFrame(1f);
        float[] shifts = {0f, 0f};
        float[] lifts = {0f, 0f};
        DeckGeometry.CardPose back = DeckGeometry.computeCardPose(f, 0, 0f, 0f, 1f, 0f);
        DeckGeometry.CardPose front = DeckGeometry.computeCardPose(f, 1, 0f, 0f, 1f, 0f);
        assertTrue(back != null && front != null, "cards visible");

        // Touch in the overlap region (just inside front's left edge) MUST hit front card (index 1).
        float overlapX = front.x + 20f;
        float midY = front.y + f.pageHeight * front.scaleY * 0.5f;
        assertEquals(
                1,
                DeckGeometry.hitTestCard(f, 2, shifts, lifts, 1f, 0f, overlapX, midY, 1),
                "overlap hits front card");

        // Touch on the exposed left strip of card 0 hits card 0.
        float exposedBackX = back.x + 15f;
        assertEquals(
                0,
                DeckGeometry.hitTestCard(f, 2, shifts, lifts, 1f, 0f, exposedBackX, midY, 1),
                "exposed back strip hits card 0");
    }

    @Test
    public void domainSlideTransitionsSymmetricallyAcrossMidpointAndLocksOpenTab() {
        int[] tabs = {10, 20, 30};

        // At pos = 0.4: anchored on tab 10, incoming tab 20, progress = -0.4.
        DeckGeometry.DomainSlideResult beforeMid =
                DeckGeometry.computeDomainSlide(tabs, 0.4f, DeckGeometry.INVALID_TAB_ID, false);
        assertTrue(beforeMid != null, "beforeMid");
        assertEquals(10, beforeMid.baseTabId, "base before 0.5");
        assertEquals(20, beforeMid.incomingTabId, "incoming before 0.5");
        assertFloatEquals(-0.4f, beforeMid.progress, 0.0001f, "progress before 0.5");

        // At pos = 0.6: anchored on tab 20, incoming tab 10, progress = +0.4 (exact symmetric flip).
        DeckGeometry.DomainSlideResult afterMid =
                DeckGeometry.computeDomainSlide(tabs, 0.6f, DeckGeometry.INVALID_TAB_ID, false);
        assertTrue(afterMid != null, "afterMid");
        assertEquals(20, afterMid.baseTabId, "base after 0.5");
        assertEquals(10, afterMid.incomingTabId, "incoming after 0.5");
        assertFloatEquals(0.4f, afterMid.progress, 0.0001f, "progress after 0.5");

        // End-card overshoot (pos < 0) stays anchored on tab 10 with no incoming tab.
        DeckGeometry.DomainSlideResult rubber =
                DeckGeometry.computeDomainSlide(tabs, -0.3f, DeckGeometry.INVALID_TAB_ID, false);
        assertTrue(rubber != null, "rubber");
        assertEquals(10, rubber.baseTabId, "end card base");
        assertEquals(DeckGeometry.INVALID_TAB_ID, rubber.incomingTabId, "no incoming past start");
        assertFloatEquals(0.3f, rubber.progress, 0.0001f, "positive rubber progress");

        // Settling on end card with tiny overshoot locks cleanly to openTabId (no stale flash).
        DeckGeometry.DomainSlideResult locked =
                DeckGeometry.computeDomainSlide(tabs, -0.04f, 10, true);
        assertTrue(locked != null, "locked");
        assertEquals(10, locked.baseTabId, "locked to openTabId");
        assertFloatEquals(0f, locked.progress, 0.0001f, "zero slide once locked");
    }

    @Test
    public void dockMotionTracksLiftingCardBottomAndFrontLift() {
        DeckGeometry.FrameMetrics atRest = phoneFrame(0f);
        DeckGeometry.DockMotionResult rest = DeckGeometry.computeDockMotion(atRest, 0f, false, 0f);
        assertFloatEquals(0f, rest.cardBottomDeltaY, 0.5f, "zero delta at sw=0");
        assertFloatEquals(1f, rest.cardScale, 0.0001f, "scale 1 at sw=0");

        DeckGeometry.FrameMetrics lifted = phoneFrame(0.5f);
        DeckGeometry.DockMotionResult mid = DeckGeometry.computeDockMotion(lifted, -20f, false, 30f);
        assertTrue(mid.cardBottomDeltaY < -100f, "card bottom rises upward as sw grows");
        assertTrue(mid.cardScale < 1f && mid.cardScale > lifted.targetScale, "interpolated scale");
        assertFloatEquals(30f, mid.followX, 0.01f, "preserves horizontal follow");
    }

    @Test
    public void thumbnailPlannerPrioritizesFocusThenNeighborsAndCapsSlots() {
        DeckGeometry.FrameMetrics f = phoneFrame(1f);
        int[] ids = {1, 2, 3, 4, 5, 6};
        List<DeckGeometry.CardPose> poses = new ArrayList<>();
        for (int i = 0; i < ids.length; i++) {
            DeckGeometry.CardPose p = DeckGeometry.computeCardPose(f, i, 0f, 0f, 3f, 0f);
            if (p != null) poses.add(p);
        }
        List<Integer> plan =
                DeckGeometry.planThumbnails(ids, poses, new int[0], new ArrayList<>(), 3f, 4);
        assertEquals(4, plan.size(), "capped to maxSlots");
        assertEquals(4, plan.get(0).intValue(), "focused card (index 3 -> id 4) is highest priority");
    }
}
