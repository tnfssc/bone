// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.shell;

import static org.chromium.bone.TestRunner.assertFalse;
import static org.chromium.bone.TestRunner.assertFloatEquals;
import static org.chromium.bone.TestRunner.assertTrue;

import org.chromium.bone.TestRunner.Test;

public final class ShellStateReducerTest {
    @Test
    public void dockStaysCrispThroughSlightUpTabSwipeThenDissolves() {
        // sw = 0.14 (slight-up + sideways swipe band): must remain 100% opaque & ride up with card.
        ShellStateReducer.DockPose slightUp =
                ShellStateReducer.computeDockPose(
                        true, 0f, 0f, 0.14f, -95f, 0.96f, 24f, 60, 200f, 2.625f);
        assertFloatEquals(1f, slightUp.alpha, 0.0001f, "slight-up dock stays 100% opaque");
        assertTrue(slightUp.translationY < -80f, "dock rides up with lifting card");
        assertFloatEquals(24f, slightUp.translationX, 0.1f, "full horizontal follow at sw >= 0.12");
        assertFalse(slightUp.passThroughTouch, "still owns touches at sw = 0.14");

        // sw = 0.40 (mid switcher lift): smoothly dissolving & passing touches through.
        ShellStateReducer.DockPose mid =
                ShellStateReducer.computeDockPose(
                        true, 0f, 0f, 0.40f, -300f, 0.85f, 0f, 60, 200f, 2.625f);
        assertTrue(mid.alpha > 0.1f && mid.alpha < 0.9f, "mid-lift smooth dissolve");
        assertTrue(mid.passThroughTouch, "passes touches through above 0.15");

        // sw = 0.60: completely dissolved.
        ShellStateReducer.DockPose high =
                ShellStateReducer.computeDockPose(
                        true, 0f, 0f, 0.60f, -500f, 0.78f, 0f, 60, 200f, 2.625f);
        assertFloatEquals(0f, high.alpha, 0.0001f, "dissolved above 0.58");
        assertFalse(high.visible, "invisible when alpha == 0");
    }

    @Test
    public void domainSlideIsSymmetricAndNonOverlappingAtMidpoint() {
        // At midpoint p = 0.5: both rows are equally distant (0.5) with low symmetric alpha
        // (~0.125), positioned 0.90*slotW apart (zero crowding).
        ShellStateReducer.DomainSlidePose mid =
                ShellStateReducer.computeDomainSlide(0.5f, 500f, true);
        assertFloatEquals(mid.currentAlpha, mid.incomingAlpha, 0.0001f, "symmetric midpoint alpha");
        assertFloatEquals(450f, mid.currentTx - mid.incomingTx, 0.1f, "0.90*slotW separation");
        assertTrue(mid.currentAlpha < 0.2f, "clean non-crowded midpoint crossfade");

        // At p = 0.99: incoming is centered & opaque, current is gone.
        ShellStateReducer.DomainSlidePose nearEnd =
                ShellStateReducer.computeDomainSlide(0.99f, 500f, true);
        assertFloatEquals(0f, nearEnd.currentAlpha, 0.001f, "outgoing invisible at 0.99");
        assertTrue(nearEnd.incomingAlpha > 0.95f, "incoming crisp at 0.99");

        // End-card rubber-band when no incoming tab exists.
        ShellStateReducer.DomainSlidePose endCard =
                ShellStateReducer.computeDomainSlide(0.5f, 500f, false);
        assertFalse(endCard.showIncoming, "no incoming on end card");
        assertFloatEquals(45f, endCard.currentTx, 0.1f, "18% rubber-band deflection");
        assertFloatEquals(1f, endCard.currentAlpha, 0.0001f, "full opacity on rubber-band");
    }

    @Test
    public void toolbarSwipeShadowCommitsAndWatchesTimeout() {
        ShellStateReducer.ToolbarSwipeShadow shadow = new ShellStateReducer.ToolbarSwipeShadow();
        shadow.start(true);
        float p = shadow.updateOffset(320f, 1080f);
        assertTrue(p > 0.25f, "normalized progress positive");
        boolean committed = shadow.finish(1080f, 2.625f, true, 1000L);
        assertTrue(committed, "320px > 90dp commits");
        assertTrue(shadow.animating, "animating settle");

        float mid = shadow.stepAnimation(1000L + shadow.animDurationMs / 2);
        assertTrue(mid > p && mid < 1f, "advancing smoothly toward +1");

        // After duration + 500ms watchdog, shadow auto-clears if upstream never notified.
        shadow.stepAnimation(1000L + shadow.animDurationMs + 550L);
        assertFalse(shadow.active, "watchdog clears stuck shadow");
        assertFalse(shadow.animating, "watchdog stops animation");
    }
}
