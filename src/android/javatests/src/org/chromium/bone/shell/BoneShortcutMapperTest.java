// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.shell;

import static org.chromium.bone.TestRunner.assertEquals;
import static org.chromium.bone.TestRunner.assertFalse;
import static org.chromium.bone.TestRunner.assertTrue;

import org.chromium.bone.TestRunner.Test;
import org.chromium.bone.shell.BoneShortcutMapper.Action;
import org.chromium.bone.shell.BoneShortcutMapper.Key;
import org.chromium.bone.shell.BoneShortcutMapper.Surface;

/** Unit tests for {@link BoneShortcutMapper}. */
public final class BoneShortcutMapperTest {
    @Test
    public void escapeDismissesOverlaysButPassesThroughInBrowsing() {
        assertEquals(
                Action.NONE,
                BoneShortcutMapper.mapPreDispatch(Surface.BROWSING, Key.ESCAPE, false, false, false, false),
                "Esc in browsing passes to page/fullscreen/stop");
        for (Surface s : new Surface[] {Surface.SEARCH, Surface.FIND, Surface.CONTROL_CENTER, Surface.SWITCHER}) {
            assertEquals(
                    Action.DISMISS_OVERLAY,
                    BoneShortcutMapper.mapPreDispatch(s, Key.ESCAPE, false, false, false, false),
                    "Esc dismisses " + s);
            assertEquals(
                    Action.NONE,
                    BoneShortcutMapper.mapPreDispatch(s, Key.ESCAPE, true, false, false, false),
                    "Ctrl+Esc does not dismiss " + s);
        }
    }

    @Test
    public void searchOverlayNavigationAndTextEditingPreserved() {
        assertEquals(
                Action.SEARCH_STEP_UP,
                BoneShortcutMapper.mapPreDispatch(Surface.SEARCH, Key.DPAD_UP, false, false, false, false),
                "Up steps suggestion");
        assertEquals(
                Action.SEARCH_STEP_DOWN,
                BoneShortcutMapper.mapPreDispatch(Surface.SEARCH, Key.DPAD_DOWN, false, false, false, false),
                "Down steps suggestion");
        assertEquals(
                Action.SEARCH_TAB_NEXT,
                BoneShortcutMapper.mapPreDispatch(Surface.SEARCH, Key.TAB, false, false, false, false),
                "Tab advances");
        assertEquals(
                Action.SEARCH_TAB_PREV,
                BoneShortcutMapper.mapPreDispatch(Surface.SEARCH, Key.TAB, false, false, true, false),
                "Shift+Tab reverses");
        assertEquals(
                Action.SEARCH_ACCEPT_INLINE_OR_PASS,
                BoneShortcutMapper.mapPreDispatch(Surface.SEARCH, Key.DPAD_RIGHT, false, false, false, false),
                "Right accepts inline or passes to EditText");
        assertEquals(
                Action.SEARCH_ACTIVATE,
                BoneShortcutMapper.mapPreDispatch(Surface.SEARCH, Key.ENTER, false, false, false, false),
                "Enter activates selection or submits");

        // Text editing shortcuts must NEVER be stolen in pre-dispatch or key-down.
        for (Key k : new Key[] {Key.A, Key.OTHER}) {
            assertEquals(
                    Action.NONE,
                    BoneShortcutMapper.mapPreDispatch(Surface.SEARCH, k, true, false, false, false),
                    "Ctrl+" + k + " passes through pre-dispatch");
            assertEquals(
                    Action.NONE,
                    BoneShortcutMapper.mapKeyDown(Surface.SEARCH, k, true, false, false, false),
                    "Ctrl+" + k + " passes through keyDown");
        }
        assertEquals(
                Action.NONE,
                BoneShortcutMapper.mapPreDispatch(Surface.SEARCH, Key.DPAD_LEFT, false, false, false, false),
                "Left arrow moves caret in search input");
    }

    @Test
    public void findOverlayStepsMatchesForwardAndBackward() {
        assertEquals(
                Action.FIND_NEXT,
                BoneShortcutMapper.mapPreDispatch(Surface.FIND, Key.ENTER, false, false, false, false),
                "Enter steps next in find");
        assertEquals(
                Action.FIND_PREV,
                BoneShortcutMapper.mapPreDispatch(Surface.FIND, Key.ENTER, false, false, true, false),
                "Shift+Enter steps prev in find");
        assertEquals(
                Action.FIND_NEXT,
                BoneShortcutMapper.mapPreDispatch(Surface.FIND, Key.G, true, false, false, false),
                "Ctrl+G steps next in find");
        assertEquals(
                Action.FIND_PREV,
                BoneShortcutMapper.mapPreDispatch(Surface.FIND, Key.G, true, false, true, false),
                "Ctrl+Shift+G steps prev in find");
        assertEquals(
                Action.FIND_NEXT,
                BoneShortcutMapper.mapPreDispatch(Surface.FIND, Key.F3, false, false, false, false),
                "F3 steps next in find");
        assertEquals(
                Action.FIND_PREV,
                BoneShortcutMapper.mapPreDispatch(Surface.FIND, Key.F3, false, false, true, false),
                "Shift+F3 steps prev in find");
        assertEquals(
                Action.FIND_REFOCUS,
                BoneShortcutMapper.mapPreDispatch(Surface.FIND, Key.F, true, false, false, false),
                "Ctrl+F refocuses open find bar");
    }

    @Test
    public void switcherDeckNavigationAndClose() {
        assertEquals(
                Action.SWITCHER_STEP_LEFT,
                BoneShortcutMapper.mapPreDispatch(Surface.SWITCHER, Key.DPAD_LEFT, false, false, false, false),
                "Left moves switcher deck");
        assertEquals(
                Action.SWITCHER_STEP_RIGHT,
                BoneShortcutMapper.mapPreDispatch(Surface.SWITCHER, Key.DPAD_RIGHT, false, false, false, false),
                "Right moves switcher deck");
        assertEquals(
                Action.SWITCHER_OPEN_CENTERED,
                BoneShortcutMapper.mapPreDispatch(Surface.SWITCHER, Key.ENTER, false, false, false, false),
                "Enter opens centered card");
        assertEquals(
                Action.SWITCHER_OPEN_CENTERED,
                BoneShortcutMapper.mapPreDispatch(Surface.SWITCHER, Key.SPACE, false, false, false, false),
                "Space opens centered card");
        assertEquals(
                Action.SWITCHER_CLOSE_CENTERED,
                BoneShortcutMapper.mapPreDispatch(Surface.SWITCHER, Key.DEL, false, false, false, false),
                "Backspace closes centered card");
        assertEquals(
                Action.SWITCHER_CLOSE_CENTERED,
                BoneShortcutMapper.mapPreDispatch(Surface.SWITCHER, Key.FORWARD_DEL, false, false, false, false),
                "Delete closes centered card");
    }

    @Test
    public void ctrlAndMetaPrimaryShortcutsMatchAcrossBrowsingActions() {
        for (boolean useMeta : new boolean[] {false, true}) {
            boolean ctrl = !useMeta;
            boolean meta = useMeta;
            String p = useMeta ? "Cmd+" : "Ctrl+";
            assertEquals(Action.FOCUS_ADDRESS_BAR, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.L, ctrl, false, false, meta), p + "L");
            assertEquals(Action.FOCUS_SEARCH, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.K, ctrl, false, false, meta), p + "K");
            assertEquals(Action.FOCUS_SEARCH, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.E, ctrl, false, false, meta), p + "E");
            assertEquals(Action.OPEN_NEW_TAB, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.T, ctrl, false, false, meta), p + "T");
            assertEquals(Action.REOPEN_CLOSED_TAB, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.T, ctrl, false, true, meta), p + "Shift+T");
            assertEquals(Action.OPEN_NEW_PRIVATE_TAB, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.N, ctrl, false, true, meta), p + "Shift+N");
            assertEquals(Action.CLOSE_TAB, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.W, ctrl, false, false, meta), p + "W");
            assertEquals(Action.OPEN_FIND, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.F, ctrl, false, false, meta), p + "F");
            assertEquals(Action.FIND_NEXT, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.G, ctrl, false, false, meta), p + "G");
            assertEquals(Action.FIND_PREV, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.G, ctrl, false, true, meta), p + "Shift+G");
            assertEquals(Action.RELOAD, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.R, ctrl, false, false, meta), p + "R");
            assertEquals(Action.RELOAD_BYPASS_CACHE, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.R, ctrl, false, true, meta), p + "Shift+R");
            assertEquals(Action.OPEN_HISTORY, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.H, ctrl, false, false, meta), p + "H");
            assertEquals(Action.OPEN_DOWNLOADS, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.J, ctrl, false, false, meta), p + "J");
            assertEquals(Action.OPEN_SETTINGS, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.COMMA, ctrl, false, false, meta), p + ",");
            assertEquals(Action.TOGGLE_SWITCHER, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.A, ctrl, false, true, meta), p + "Shift+A");
            assertEquals(Action.SELECT_TAB_0, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.D1, ctrl, false, false, meta), p + "1");
            assertEquals(Action.SELECT_TAB_7, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.D8, ctrl, false, false, meta), p + "8");
            assertEquals(Action.SELECT_LAST_TAB, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.D9, ctrl, false, false, meta), p + "9");
            assertEquals(Action.ZOOM_IN, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.EQUALS, ctrl, false, false, meta), p + "=");
            assertEquals(Action.ZOOM_OUT, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.MINUS, ctrl, false, false, meta), p + "-");
            assertEquals(Action.ZOOM_RESET, BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.D0, ctrl, false, false, meta), p + "0");
        }
    }

    @Test
    public void reservedTabCyclingAndMacBracketNavigation() {
        assertEquals(
                Action.NEXT_TAB,
                BoneShortcutMapper.mapPreDispatch(Surface.BROWSING, Key.TAB, true, false, false, false),
                "Ctrl+Tab next tab");
        assertEquals(
                Action.PREV_TAB,
                BoneShortcutMapper.mapPreDispatch(Surface.BROWSING, Key.TAB, true, false, true, false),
                "Ctrl+Shift+Tab prev tab");
        assertEquals(
                Action.NEXT_TAB,
                BoneShortcutMapper.mapPreDispatch(Surface.BROWSING, Key.PAGE_DOWN, true, false, false, false),
                "Ctrl+PageDown next tab");
        assertEquals(
                Action.PREV_TAB,
                BoneShortcutMapper.mapPreDispatch(Surface.BROWSING, Key.PAGE_UP, true, false, false, false),
                "Ctrl+PageUp prev tab");
        assertEquals(
                Action.GO_BACK,
                BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.DPAD_LEFT, false, true, false, false),
                "Alt+Left back");
        assertEquals(
                Action.GO_FORWARD,
                BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.DPAD_RIGHT, false, true, false, false),
                "Alt+Right forward");
        assertEquals(
                Action.GO_BACK,
                BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.LEFT_BRACKET, false, false, false, true),
                "Cmd+[ back");
        assertEquals(
                Action.GO_FORWARD,
                BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.RIGHT_BRACKET, false, false, false, true),
                "Cmd+] forward");
        assertEquals(
                Action.PREV_TAB,
                BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.LEFT_BRACKET, false, false, true, true),
                "Cmd+Shift+[ prev tab");
        assertEquals(
                Action.NEXT_TAB,
                BoneShortcutMapper.mapKeyDown(Surface.BROWSING, Key.RIGHT_BRACKET, false, false, true, true),
                "Cmd+Shift+] next tab");
        assertTrue(BoneShortcutMapper.allowsRepeat(Action.SEARCH_STEP_UP), "Search up repeats");
        assertFalse(BoneShortcutMapper.allowsRepeat(Action.NEXT_TAB), "Ctrl+Tab does not repeat");
        assertEquals(0, BoneShortcutMapper.selectTabIndex(Action.SELECT_TAB_0), "tab 0");
        assertEquals(7, BoneShortcutMapper.selectTabIndex(Action.SELECT_TAB_7), "tab 7");
        assertEquals(-1, BoneShortcutMapper.selectTabIndex(Action.SELECT_LAST_TAB), "last tab sentinel");
    }
}
