// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.shell;

import org.chromium.build.annotations.NullMarked;

/**
 * Pure-Java keyboard shortcut classifier for Bone's shell overlays and browsing actions.
 *
 * <p>Kept free of Android framework imports so host-JVM unit tests can exhaustively verify every
 * key combination, modifier normalization (Ctrl and Mac Meta/Cmd), overlay precedence rule, and
 * text-editing pass-through invariant.
 */
@NullMarked
public final class BoneShortcutMapper {
    private BoneShortcutMapper() {}

    /** Normalized subset of hardware key codes relevant to browser & shell shortcuts. */
    public enum Key {
        ESCAPE,
        ENTER,
        TAB,
        SPACE,
        DEL,
        FORWARD_DEL,
        DPAD_UP,
        DPAD_DOWN,
        DPAD_LEFT,
        DPAD_RIGHT,
        PAGE_UP,
        PAGE_DOWN,
        LEFT_BRACKET,
        RIGHT_BRACKET,
        COMMA,
        PLUS,
        EQUALS,
        MINUS,
        NUMPAD_ADD,
        NUMPAD_SUBTRACT,
        ZOOM_IN,
        ZOOM_OUT,
        F3,
        F4,
        F5,
        REFRESH,
        FORWARD,
        SEARCH,
        MENU,
        D0,
        D1,
        D2,
        D3,
        D4,
        D5,
        D6,
        D7,
        D8,
        D9,
        A,
        D,
        E,
        F,
        G,
        H,
        J,
        K,
        L,
        N,
        P,
        R,
        S,
        T,
        U,
        W,
        OTHER,
    }

    /** Active Bone surface, ordered by topmost modal precedence. */
    public enum Surface {
        BROWSING,
        SWITCHER,
        CONTROL_CENTER,
        SEARCH,
        FIND,
    }

    /** Semantic keyboard action produced by {@link #mapPreDispatch} or {@link #mapKeyDown}. */
    public enum Action {
        NONE,
        DISMISS_OVERLAY,
        SEARCH_STEP_UP,
        SEARCH_STEP_DOWN,
        SEARCH_TAB_NEXT,
        SEARCH_TAB_PREV,
        SEARCH_ACCEPT_INLINE_OR_PASS,
        SEARCH_ACTIVATE,
        FIND_NEXT,
        FIND_PREV,
        FIND_REFOCUS,
        SWITCHER_STEP_LEFT,
        SWITCHER_STEP_RIGHT,
        SWITCHER_OPEN_CENTERED,
        SWITCHER_CLOSE_CENTERED,
        FOCUS_ADDRESS_BAR,
        FOCUS_SEARCH,
        OPEN_FIND,
        OPEN_NEW_TAB,
        OPEN_NEW_PRIVATE_TAB,
        CLOSE_TAB,
        REOPEN_CLOSED_TAB,
        NEXT_TAB,
        PREV_TAB,
        SELECT_TAB_0,
        SELECT_TAB_1,
        SELECT_TAB_2,
        SELECT_TAB_3,
        SELECT_TAB_4,
        SELECT_TAB_5,
        SELECT_TAB_6,
        SELECT_TAB_7,
        SELECT_LAST_TAB,
        TOGGLE_SWITCHER,
        TOGGLE_CONTROL_CENTER,
        OPEN_SETTINGS,
        RELOAD,
        RELOAD_BYPASS_CACHE,
        GO_BACK,
        GO_FORWARD,
        OPEN_HISTORY,
        OPEN_DOWNLOADS,
        ZOOM_IN,
        ZOOM_OUT,
        ZOOM_RESET,
        PRINT,
        SAVE_PAGE,
        VIEW_SOURCE,
    }

    /**
     * Classifies keys handled before focused Views / web pages ({@code dispatchKeyEvent} and
     * {@code preHandleKeyboardEvent}): active Bone overlay controls plus reserved tab-cycling and
     * hardware Search/Menu keys. Never intercepts standard text-editing combos (Ctrl+A/C/V/X/Z).
     */
    public static Action mapPreDispatch(
            Surface surface, Key key, boolean ctrl, boolean alt, boolean shift, boolean meta) {
        if (key == Key.OTHER) return Action.NONE;

        boolean noMod = !ctrl && !alt && !shift && !meta;
        boolean noCtrlAltMeta = !ctrl && !alt && !meta;
        boolean primary = (ctrl || meta) && !alt;

        // Escape dismisses any open Bone overlay or the 3D tab switcher; in BROWSING it passes
        // through so webpages, fullscreen exit, and stop-loading handle it normally.
        if (key == Key.ESCAPE && noMod && surface != Surface.BROWSING) {
            return Action.DISMISS_OVERLAY;
        }

        // Active overlay keyboard controls.
        if (surface == Surface.FIND) {
            if (key == Key.ENTER && noCtrlAltMeta) return shift ? Action.FIND_PREV : Action.FIND_NEXT;
            if (key == Key.F3 && noCtrlAltMeta) return shift ? Action.FIND_PREV : Action.FIND_NEXT;
            if (key == Key.G && primary) return shift ? Action.FIND_PREV : Action.FIND_NEXT;
            if (key == Key.F && primary && !shift) return Action.FIND_REFOCUS;
        } else if (surface == Surface.SEARCH) {
            if (key == Key.DPAD_UP && noMod) return Action.SEARCH_STEP_UP;
            if (key == Key.DPAD_DOWN && noMod) return Action.SEARCH_STEP_DOWN;
            if (key == Key.TAB && noCtrlAltMeta) {
                return shift ? Action.SEARCH_TAB_PREV : Action.SEARCH_TAB_NEXT;
            }
            if (key == Key.DPAD_RIGHT && noMod) return Action.SEARCH_ACCEPT_INLINE_OR_PASS;
            if (key == Key.ENTER && noMod) return Action.SEARCH_ACTIVATE;
        } else if (surface == Surface.SWITCHER) {
            if (key == Key.DPAD_LEFT && noMod) return Action.SWITCHER_STEP_LEFT;
            if (key == Key.DPAD_RIGHT && noMod) return Action.SWITCHER_STEP_RIGHT;
            if ((key == Key.ENTER || key == Key.SPACE) && noMod) {
                return Action.SWITCHER_OPEN_CENTERED;
            }
            if ((key == Key.DEL || key == Key.FORWARD_DEL) && noMod) {
                return Action.SWITCHER_CLOSE_CENTERED;
            }
        }

        // Reserved tab-cycling shortcuts (matching Chromium's dispatchKeyEvent).
        if (ctrl && !alt && !meta) {
            if (key == Key.TAB) return shift ? Action.PREV_TAB : Action.NEXT_TAB;
            if (key == Key.PAGE_DOWN && !shift) return Action.NEXT_TAB;
            if (key == Key.PAGE_UP && !shift) return Action.PREV_TAB;
        }

        // Dedicated hardware keys.
        if (noMod) {
            if (key == Key.SEARCH) return Action.FOCUS_ADDRESS_BAR;
            if (key == Key.MENU) return Action.TOGGLE_CONTROL_CENTER;
        }

        return Action.NONE;
    }

    /** Whether holding the key down should repeatedly fire the pre-dispatch action. */
    public static boolean allowsRepeat(Action action) {
        return switch (action) {
            case SEARCH_STEP_UP,
                    SEARCH_STEP_DOWN,
                    FIND_NEXT,
                    FIND_PREV,
                    SWITCHER_STEP_LEFT,
                    SWITCHER_STEP_RIGHT -> true;
            default -> false;
        };
    }

    /**
     * Classifies browser shortcuts handled after focused Views and web pages decline the key
     * ({@code onKeyDown}). Supports both Ctrl and Mac Meta/Cmd primary modifiers.
     */
    public static Action mapKeyDown(
            Surface surface, Key key, boolean ctrl, boolean alt, boolean shift, boolean meta) {
        if (key == Key.OTHER) return Action.NONE;

        boolean primary = (ctrl || meta) && !alt;
        boolean ctrlOnly = ctrl && !alt && !meta;
        boolean altOnly = alt && !ctrl && !meta;
        boolean metaOnly = meta && !ctrl && !alt;
        boolean noCtrlAltMeta = !ctrl && !alt && !meta;

        if (primary && !shift) {
            return switch (key) {
                case L -> Action.FOCUS_ADDRESS_BAR;
                case K, E -> Action.FOCUS_SEARCH;
                case T -> Action.OPEN_NEW_TAB;
                case W -> Action.CLOSE_TAB;
                case F -> Action.OPEN_FIND;
                case G -> Action.FIND_NEXT;
                case R -> Action.RELOAD;
                case H -> Action.OPEN_HISTORY;
                case J -> Action.OPEN_DOWNLOADS;
                case COMMA -> Action.OPEN_SETTINGS;
                case D1 -> Action.SELECT_TAB_0;
                case D2 -> Action.SELECT_TAB_1;
                case D3 -> Action.SELECT_TAB_2;
                case D4 -> Action.SELECT_TAB_3;
                case D5 -> Action.SELECT_TAB_4;
                case D6 -> Action.SELECT_TAB_5;
                case D7 -> Action.SELECT_TAB_6;
                case D8 -> Action.SELECT_TAB_7;
                case D9 -> Action.SELECT_LAST_TAB;
                case PLUS, EQUALS, NUMPAD_ADD -> Action.ZOOM_IN;
                case MINUS, NUMPAD_SUBTRACT -> Action.ZOOM_OUT;
                case D0 -> Action.ZOOM_RESET;
                case P -> Action.PRINT;
                case S -> Action.SAVE_PAGE;
                case U -> Action.VIEW_SOURCE;
                case F4 -> ctrlOnly ? Action.CLOSE_TAB : Action.NONE;
                case F5, REFRESH -> ctrlOnly ? Action.RELOAD_BYPASS_CACHE : Action.NONE;
                case LEFT_BRACKET -> metaOnly ? Action.GO_BACK : Action.NONE;
                case RIGHT_BRACKET -> metaOnly ? Action.GO_FORWARD : Action.NONE;
                default -> Action.NONE;
            };
        }

        if (primary && shift) {
            return switch (key) {
                case T -> Action.REOPEN_CLOSED_TAB;
                case N -> Action.OPEN_NEW_PRIVATE_TAB;
                case R -> Action.RELOAD_BYPASS_CACHE;
                case G -> Action.FIND_PREV;
                case A -> Action.TOGGLE_SWITCHER;
                case PLUS, EQUALS -> Action.ZOOM_IN;
                case MINUS -> Action.ZOOM_OUT;
                case LEFT_BRACKET -> metaOnly ? Action.PREV_TAB : Action.NONE;
                case RIGHT_BRACKET -> metaOnly ? Action.NEXT_TAB : Action.NONE;
                default -> Action.NONE;
            };
        }

        if (altOnly && !shift) {
            return switch (key) {
                case D -> Action.FOCUS_ADDRESS_BAR;
                case E, F -> Action.TOGGLE_CONTROL_CENTER;
                case DPAD_LEFT -> Action.GO_BACK;
                case DPAD_RIGHT -> Action.GO_FORWARD;
                case D1 -> Action.SELECT_TAB_0;
                case D2 -> Action.SELECT_TAB_1;
                case D3 -> Action.SELECT_TAB_2;
                case D4 -> Action.SELECT_TAB_3;
                case D5 -> Action.SELECT_TAB_4;
                case D6 -> Action.SELECT_TAB_5;
                case D7 -> Action.SELECT_TAB_6;
                case D8 -> Action.SELECT_TAB_7;
                case D9 -> Action.SELECT_LAST_TAB;
                default -> Action.NONE;
            };
        }

        if (altOnly && shift && key == Key.A) {
            return Action.TOGGLE_SWITCHER;
        }

        if (noCtrlAltMeta) {
            return switch (key) {
                case F3 -> shift ? Action.FIND_PREV : Action.FIND_NEXT;
                case F5, REFRESH -> shift ? Action.RELOAD_BYPASS_CACHE : Action.RELOAD;
                case FORWARD -> shift ? Action.NONE : Action.GO_FORWARD;
                case ZOOM_IN -> shift ? Action.NONE : Action.ZOOM_IN;
                case ZOOM_OUT -> shift ? Action.NONE : Action.ZOOM_OUT;
                default -> Action.NONE;
            };
        }

        return Action.NONE;
    }

    /** Returns the 0-based tab index for {@code SELECT_TAB_0..7}, or {@code -1} otherwise. */
    public static int selectTabIndex(Action action) {
        return switch (action) {
            case SELECT_TAB_0 -> 0;
            case SELECT_TAB_1 -> 1;
            case SELECT_TAB_2 -> 2;
            case SELECT_TAB_3 -> 3;
            case SELECT_TAB_4 -> 4;
            case SELECT_TAB_5 -> 5;
            case SELECT_TAB_6 -> 6;
            case SELECT_TAB_7 -> 7;
            default -> -1;
        };
    }
}
