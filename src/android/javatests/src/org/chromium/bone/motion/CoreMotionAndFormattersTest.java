// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.motion;

import static org.chromium.bone.TestRunner.assertEquals;
import static org.chromium.bone.TestRunner.assertFalse;
import static org.chromium.bone.TestRunner.assertFloatEquals;
import static org.chromium.bone.TestRunner.assertTrue;

import org.chromium.bone.TestRunner.Test;
import org.chromium.bone.ui.BoneFormatters;

import java.util.Calendar;
import java.util.TimeZone;

public final class CoreMotionAndFormattersTest {
    @Test
    public void springConvergesAndClampsLargeDt() {
        Spring1D s = new Spring1D(0f);
        s.to(1f);
        assertFalse(s.atRest(), "spring should not be at rest after setting new target");
        // Huge hitch dt (2.0s) must clamp to 0.034s and stay stable.
        s.advance(2.0f);
        assertTrue(s.position() > 0f && s.position() < 1.5f, "clamped hitch must remain stable");
        for (int i = 0; i < 120; i++) {
            s.advance(1f / 60f);
        }
        assertTrue(s.atRest(), "spring should settle within 2s");
        assertFloatEquals(1f, s.position(), 0.0001f, "settled position");
    }

    @Test
    public void springPreservesVelocityOnMidFlightInterrupt() {
        Spring1D s = new Spring1D(0f);
        s.to(100f);
        for (int i = 0; i < 6; i++) s.advance(1f / 60f);
        float velBefore = s.velocity();
        assertTrue(velBefore > 0f, "velocity should be positive moving toward +100");
        s.to(0f);
        assertFloatEquals(velBefore, s.velocity(), 0.0001f, "retaining velocity on interrupt");
    }

    @Test
    public void springSnapIfWithinEliminatesSubpixelTails() {
        Spring1D s = new Spring1D(0f);
        s.set(0.004f);
        s.to(0f, 0.02f);
        assertTrue(s.snapIfWithin(0.005f, 0.05f), "should snap tiny tail");
        assertTrue(s.atRest(), "should be at rest after snap");
        assertFloatEquals(0f, s.position(), 0.0001f, "snapped position");
    }

    @Test
    public void velocityEstimatorsTrackConstantMotion() {
        VelocityEstimator.Ema ema = new VelocityEstimator.Ema();
        ema.reset(0f, 0L);
        for (int t = 16; t <= 160; t += 16) {
            ema.addSample(t * 1.0f, t); // 1000 units/s
        }
        assertFloatEquals(1000f, ema.velocity(), 5f, "EMA velocity");

        VelocityEstimator.Windowed win = new VelocityEstimator.Windowed(90L);
        for (int t = 0; t <= 120; t += 15) {
            win.addSample(t * 2.0f, t); // 2000 units/s
        }
        assertFloatEquals(2000f, win.velocity(), 1f, "windowed velocity");
    }

    @Test
    public void dragSheetDockAnchoredMorphMatchesV37Curves() {
        // At closed bottom dock (y == closedY -> openP == 0): dock crisp, card & content invisible.
        DragSheetReducer.Pose closed =
                DragSheetReducer.computePose(800f, 200f, 800f, 900f, true, false);
        assertFloatEquals(0f, closed.openProgress, 0.001f, "closed openP");
        assertFloatEquals(0f, closed.cardAlpha, 0.001f, "card hidden at dock");
        assertFloatEquals(0f, closed.contentAlpha, 0.001f, "content hidden at dock (no ghost)");
        assertFloatEquals(1f, closed.dockAlpha, 0.001f, "dock stays crisp");

        // At 15% lift (openP == 0.15): card is blooming (>0) while content stays 0 (no toggle ghost).
        DragSheetReducer.Pose early =
                DragSheetReducer.computePose(680f, 200f, 800f, 900f, true, false);
        assertTrue(early.cardAlpha > 0f, "card surface blooming at 15%");
        assertFloatEquals(0f, early.contentAlpha, 0.001f, "toggles still hidden below 20%");

        // At rest (y == 0 -> openP == 1): everything fully visible.
        DragSheetReducer.Pose rest =
                DragSheetReducer.computePose(0f, 200f, 800f, 900f, true, false);
        assertFloatEquals(1f, rest.cardAlpha, 0.001f, "card full at rest");
        assertFloatEquals(1f, rest.contentAlpha, 0.001f, "content full at rest");
        assertFloatEquals(0f, rest.expandProgress, 0.001f, "unexpanded at rest");

        // Single-motion strong downward fling from expanded dismisses directly.
        DragSheetReducer.ReleaseAction action =
                DragSheetReducer.resolveRelease(-120f, 4000f, 200f, 250f, 2.625f, true);
        assertEquals(DragSheetReducer.ReleaseAction.DISMISS, action, "single-motion dismiss");
    }

    @Test
    public void cleanHostStripsWwwAndScheme() {
        assertEquals("en.wikipedia.org", BoneFormatters.cleanHost("https://en.wikipedia.org/wiki/A"), "wiki");
        assertEquals("github.com", BoneFormatters.cleanHost("https://www.github.com/tnfssc/bone"), "www strip");
        assertEquals("example.com", BoneFormatters.cleanHost("WWW.example.com:8443/path?q=1"), "case-insensitive www");
        assertEquals("", BoneFormatters.cleanHost("   "), "blank");
    }

    @Test
    public void dateBucketHandlesNewYearBoundary() {
        TimeZone utc = TimeZone.getTimeZone("UTC");
        Calendar jan1 = Calendar.getInstance(utc);
        jan1.set(2027, Calendar.JANUARY, 1, 10, 0, 0);
        Calendar dec31 = Calendar.getInstance(utc);
        dec31.set(2026, Calendar.DECEMBER, 31, 22, 0, 0);
        Calendar dec28 = Calendar.getInstance(utc);
        dec28.set(2026, Calendar.DECEMBER, 28, 12, 0, 0);
        Calendar dec20 = Calendar.getInstance(utc);
        dec20.set(2026, Calendar.DECEMBER, 20, 12, 0, 0);

        long now = jan1.getTimeInMillis();
        assertEquals("Today", BoneFormatters.dateBucket(now, now, true, utc), "same day");
        assertEquals(
                "Yesterday",
                BoneFormatters.dateBucket(dec31.getTimeInMillis(), now, true, utc),
                "Dec 31 on Jan 1 must be Yesterday");
        assertEquals(
                "This Week",
                BoneFormatters.dateBucket(dec28.getTimeInMillis(), now, true, utc),
                "within 7 days");
        assertEquals(
                "Earlier",
                BoneFormatters.dateBucket(dec28.getTimeInMillis(), now, false, utc),
                "without This Week");
        assertEquals(
                "Earlier",
                BoneFormatters.dateBucket(dec20.getTimeInMillis(), now, true, utc),
                "older than 7 days");
    }

    @Test
    public void mathCurvesLerpAndSmoothstep() {
        assertFloatEquals(0f, MathCurves.smoothstep(0.2f, 0.5f, 0.1f), 0.0001f, "below edge0");
        assertFloatEquals(0.5f, MathCurves.smoothstep(0.2f, 0.6f, 0.4f), 0.0001f, "midpoint");
        assertFloatEquals(1f, MathCurves.smoothstep(0.2f, 0.5f, 0.8f), 0.0001f, "above edge1");
        assertEquals(0x80808080, MathCurves.argbLerp(0x00000000, 0xFFFFFFFF, 0.5f), "argb mid");
    }
}
