// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.shell;

import static org.chromium.bone.TestRunner.assertEquals;
import static org.chromium.bone.TestRunner.assertFalse;
import static org.chromium.bone.TestRunner.assertFloatEquals;
import static org.chromium.bone.TestRunner.assertTrue;

import org.chromium.bone.TestRunner.Test;
import org.chromium.bone.shell.BoneShellState.DockPose;
import org.chromium.bone.shell.BoneShellState.Mode;

import java.util.Random;

/**
 * Exhaustive formal invariant & transition tests for {@link BoneShellState}.
 * Proves stale overlays cannot hijack dock pose or strand the URL bar mid-screen.
 */
public final class BoneShellStateTest {
    @Test
    public void findInPageHandoffRejectsLateControlCenterInsetPose() {
        BoneShellState s = new BoneShellState();

        // 1. Open Control Center over BROWSING and lift dock to middle of screen (-820px).
        long ccTok = s.enter(Mode.CONTROL_CENTER);
        assertTrue(s.setControlCenterPose(ccTok, -820f, 1f, 1f), "live CC pose accepted");
        DockPose ccPose = s.computeDockPose(true, false, false, false, false, false, 0f, 200f, 0f, 0f, 1f, 0f);
        assertTrue(ccPose.visible(), "dock visible in CC");
        assertFloatEquals(-820f, ccPose.ty(), 0.01f, "dock lifted in CC");
        assertFloatEquals(1f, ccPose.floatingMix(), 0.01f, "dock detached in CC");

        // 2. Tap Find in Page -> enters FIND (invalidates ccTok).
        long findTok = s.enter(Mode.FIND);
        assertEquals(Mode.FIND, s.mode(), "mode is FIND");
        assertFalse(s.isActive(ccTok, Mode.CONTROL_CENTER), "old CC token invalidated");

        // 3. Simulate IME opening 50ms later while old Control Center root is still fading out:
        //    late onApplyWindowInsets calls setControlCenterPose(ccTok, -820f, ...) and late exit(ccTok)!
        assertFalse(s.setControlCenterPose(ccTok, -820f, 1f, 1f), "stale CC pose MUST be rejected");
        assertFalse(s.exit(ccTok), "stale CC exit MUST NOT exit FIND");
        assertEquals(Mode.FIND, s.mode(), "still in FIND after stale callbacks");

        // 4. Close Find in Page -> returns cleanly to BROWSING with dock at exact rest Y = 0!
        assertTrue(s.exit(findTok), "FIND exits cleanly");
        assertEquals(Mode.BROWSING, s.mode(), "back in BROWSING");
        DockPose rest = s.computeDockPose(true, false, false, false, false, false, 0f, 200f, 0f, 0f, 1f, 0f);
        assertTrue(rest.visible(), "dock visible in BROWSING");
        assertFloatEquals(0f, rest.ty(), 0.001f, "dock MUST be at rest Y=0, never stuck mid-screen");
        assertFloatEquals(0f, rest.floatingMix(), 0.001f, "dock MUST be flat borderless at rest");
        assertFloatEquals(1f, rest.trayAlpha(), 0.001f, "docked tray MUST be opaque at rest");
        assertFloatEquals(0f, rest.elevationDp(), 0.001f, "elevation MUST be 0 at rest");
    }

    @Test
    public void fullModeTransitionMatrixMaintainsExclusiveOwnership() {
        Mode[] all = Mode.values();
        for (Mode a : all) {
            for (Mode b : all) {
                BoneShellState s = new BoneShellState();
                long tokA = s.enter(a);
                if (a == Mode.CONTROL_CENTER) {
                    assertTrue(s.setControlCenterPose(tokA, -600f, 1f, 1f), "pose in CC");
                }
                long tokB = s.enter(b);
                assertTrue(tokB > tokA, "monotonic token across " + a + " -> " + b);
                assertEquals(b, s.mode(), "mode updated to " + b);
                assertFalse(s.exit(tokA), "stale token A cannot exit " + b);
                assertFalse(s.setControlCenterPose(tokA, -500f, 1f, 1f), "stale token A cannot set pose in " + b);
                if (b != Mode.CONTROL_CENTER) {
                    assertFloatEquals(0f, s.ccDockOffsetY(), 0.001f, "CC offset cleared on " + a + " -> " + b);
                }
            }
        }
    }

    @Test
    public void switcherToControlCenterToFindPreservesFindAcrossBaseLayoutSync() {
        BoneShellState s = new BoneShellState();
        s.syncBaseLayout(true);
        assertEquals(Mode.SWITCHER, s.mode(), "in SWITCHER");

        long ccTok = s.enter(Mode.SWITCHER_CONTROL_CENTER);
        assertEquals(Mode.SWITCHER_CONTROL_CENTER, s.mode(), "CC over switcher");

        // User taps Find in Page -> switcher exits to BROWSING while Find opens.
        long findTok = s.enter(Mode.FIND);
        s.syncBaseLayout(false);
        assertEquals(Mode.FIND, s.mode(), "FIND survives switcher->browsing base sync");
        assertFalse(s.exit(ccTok), "old switcher CC exit ignored");

        // Dismiss Find -> returns to BROWSING (not SWITCHER!).
        assertTrue(s.exit(findTok), "FIND exits");
        assertEquals(Mode.BROWSING, s.mode(), "returns to BROWSING after switcher exit");
    }

    @Test
    public void adversarialFuzz10kTransitionsNeverStrandsDockInBrowsing() {
        BoneShellState s = new BoneShellState();
        Random rng = new Random(0xB04E033L);
        Mode[] modes = Mode.values();
        long[] history = new long[16];
        int hIdx = 0;

        for (int step = 0; step < 10_000; step++) {
            int op = rng.nextInt(6);
            switch (op) {
                case 0 -> {
                    Mode next = modes[rng.nextInt(modes.length)];
                    history[hIdx++ & 15] = s.enter(next);
                }
                case 1 -> {
                    long tok = rng.nextBoolean() ? s.token() : history[rng.nextInt(history.length)];
                    s.setControlCenterPose(tok, -900f * rng.nextFloat(), rng.nextFloat(), rng.nextFloat());
                }
                case 2 -> {
                    long tok = rng.nextBoolean() ? s.token() : history[rng.nextInt(history.length)];
                    s.exit(tok);
                }
                case 3 -> s.syncBaseLayout(rng.nextBoolean());
                case 4 -> {
                    // Simulate Find/Search handoff followed immediately by stale pose write.
                    long prev = s.token();
                    s.enter(rng.nextBoolean() ? Mode.FIND : Mode.SEARCH);
                    assertFalse(s.setControlCenterPose(prev, -777f, 1f, 1f), "stale pose rejected in fuzz");
                }
                default -> s.enter(Mode.BROWSING);
            }

            // Hard invariants checked after EVERY step:
            if (s.mode() != Mode.CONTROL_CENTER) {
                assertFloatEquals(0f, s.ccDockOffsetY(), 0.001f, "non-CC offset must be 0");
                assertFloatEquals(0f, s.ccScrimAlpha(), 0.001f, "non-CC scrim must be 0");
            }
            if (s.mode() == Mode.BROWSING) {
                DockPose p = s.computeDockPose(true, false, false, false, false, false, 0f, 200f, 0f, 0f, 1f, 0f);
                assertTrue(p.visible(), "BROWSING rest dock must be visible");
                assertFloatEquals(0f, p.ty(), 0.001f, "BROWSING rest dock ty must be 0");
                assertFloatEquals(0f, p.tx(), 0.001f, "BROWSING rest dock tx must be 0");
                assertFloatEquals(0f, p.floatingMix(), 0.001f, "BROWSING rest dock must be flat");
                assertFloatEquals(1f, p.trayAlpha(), 0.001f, "BROWSING rest tray must be opaque");
                assertFloatEquals(0f, p.elevationDp(), 0.001f, "BROWSING rest elevation must be 0");
            }
            if (s.mode() == Mode.SEARCH || s.mode() == Mode.FIND) {
                DockPose p = s.computeDockPose(true, false, false, false, false, false, 0f, 200f, 0f, 0f, 1f, 0f);
                assertFalse(p.visible(), "dock must be hidden during " + s.mode());
                assertFloatEquals(0f, p.trayAlpha(), 0.001f, "tray must be hidden during " + s.mode());
            }
        }
    }

    @Test
    public void cursorVisibilityNeverStrandsBlinkingCursorWithoutKeyboard() {
        assertFalse(
                BoneShellState.shouldShowInputCursor(false, true, false, true, true),
                "closed overlay never shows cursor");
        assertTrue(
                BoneShellState.shouldShowInputCursor(true, true, false, true, false),
                "open overlay with visible soft keyboard shows cursor");
        assertFalse(
                BoneShellState.shouldShowInputCursor(true, false, false, true, false),
                "soft keyboard closed without hardware keyboard hides cursor");
        assertFalse(
                BoneShellState.shouldShowInputCursor(true, false, false, true, true),
                "soft keyboard shown then closed hides cursor even if hw keyboard present");
        assertFalse(
                BoneShellState.shouldShowInputCursor(true, false, true, false, true),
                "user scroll/step hide always hides cursor");
        assertTrue(
                BoneShellState.shouldShowInputCursor(true, false, false, false, true),
                "hardware-only typing without soft keyboard keeps cursor visible");
    }

    @Test
    public void searchResumeDismissesEmptySearchAndRestoresTypedQuery() {
        // Exact user repro: closed last tab -> empty search + IME -> Home -> reopen.
        assertEquals(
                BoneShellState.InputResumeAction.DISMISS,
                BoneShellState.searchResumeAction(false, true, false, false, false),
                "empty search after backgrounding on phone must dismiss cleanly");
        assertEquals(
                BoneShellState.InputResumeAction.DISMISS,
                BoneShellState.searchResumeAction(false, true, false, false, true),
                "empty search with soft IME before pause must dismiss even with hw keyboard");
        assertEquals(
                BoneShellState.InputResumeAction.DISMISS,
                BoneShellState.searchResumeAction(false, false, false, false, false),
                "empty search with no IME on phone must dismiss");
        assertEquals(
                BoneShellState.InputResumeAction.KEEP_IDLE,
                BoneShellState.searchResumeAction(false, false, false, false, true),
                "hardware-keyboard empty search without prior soft IME stays ready");

        // Half-typed query across app switch preserves text and restores keyboard cleanly.
        assertEquals(
                BoneShellState.InputResumeAction.RESTORE_KEYBOARD,
                BoneShellState.searchResumeAction(true, true, false, false, false),
                "typed query with prior IME restores keyboard");
        assertEquals(
                BoneShellState.InputResumeAction.KEEP_IDLE,
                BoneShellState.searchResumeAction(true, true, false, true, false),
                "typed query with keyboard hidden by scroll stays idle without popping IME");
        assertEquals(
                BoneShellState.InputResumeAction.KEEP_IDLE,
                BoneShellState.searchResumeAction(true, false, false, false, false),
                "typed query without prior IME stays idle");
    }
}
