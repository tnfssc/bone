// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.shell;

import android.view.KeyEvent;

import org.chromium.bone.shell.BoneShortcutMapper.Action;
import org.chromium.bone.shell.BoneShortcutMapper.Key;
import org.chromium.bone.shell.BoneShortcutMapper.Surface;
import org.chromium.build.annotations.NullMarked;
import org.chromium.chrome.R;
import org.chromium.chrome.browser.app.ChromeActivity;

/**
 * Android {@link KeyEvent} bridge for {@link BoneShortcutMapper}. Routes hardware keyboard
 * shortcuts to Bone's own overlays (Search, Find, Control Center, 3D Switcher) and delegates
 * engine/page commands cleanly back through Chromium's {@code onMenuOrKeyboardAction}.
 */
@NullMarked
public final class BoneKeyboardShortcuts {
    private BoneKeyboardShortcuts() {}

    /** Shell callback contract implemented by {@link org.chromium.bone.BoneBrowser}. */
    public interface Host {
        Surface activeSurface();
        boolean onShortcutEscape();
        void onShortcutFocusAddressBar();
        void onShortcutFocusSearch();
        boolean onShortcutFindInPage();
        void onShortcutFindStep(boolean forward);
        void onShortcutFindRefocus();
        void onShortcutSearchStep(int delta, boolean wrap);
        boolean onShortcutSearchAcceptInline();
        void onShortcutSearchActivate();
        void onShortcutSwitcherStep(int delta, boolean wrap);
        void onShortcutSwitcherOpenCentered();
        void onShortcutSwitcherCloseCentered();
        void onShortcutNewTab(boolean incognito);
        void onShortcutCloseTab();
        void onShortcutCycleTab(int delta);
        void onShortcutSelectTab(int index, boolean last);
        void onShortcutToggleSwitcher();
        void onShortcutToggleControlCenter();
        void onShortcutOpenSettings();
    }

    /**
     * Pre-dispatch hook called from {@code dispatchKeyEvent} and {@code preHandleKeyboardEvent}.
     * Handles active Bone overlay controls and reserved tab-cycling / hardware keys.
     */
    public static boolean dispatchKeyEvent(ChromeActivity activity, Host host, KeyEvent event) {
        if (activity.isActivityFinishingOrDestroyed()) return false;
        int code = event.getKeyCode();
        if (KeyEvent.isModifierKey(code) || KeyEvent.isGamepadButton(code)) return false;

        Key key = toKey(code);
        if (key == Key.OTHER) return false;

        Action action = BoneShortcutMapper.mapPreDispatch(
                host.activeSurface(),
                key,
                event.isCtrlPressed(),
                event.isAltPressed(),
                event.isShiftPressed(),
                event.isMetaPressed());
        if (action == Action.NONE) return false;

        if (action == Action.SEARCH_ACCEPT_INLINE_OR_PASS) {
            if (event.getAction() != KeyEvent.ACTION_DOWN || event.getRepeatCount() != 0) {
                return false;
            }
            return host.onShortcutSearchAcceptInline();
        }

        if (event.getAction() != KeyEvent.ACTION_DOWN) return true;
        if (event.getRepeatCount() != 0 && !BoneShortcutMapper.allowsRepeat(action)) return true;
        return execute(activity, host, action);
    }

    /**
     * Post-view / post-webpage hook called from {@code onKeyDown} before upstream
     * {@code KeyboardShortcuts.onKeyDown}.
     */
    public static boolean onKeyDown(ChromeActivity activity, Host host, KeyEvent event) {
        if (activity.isActivityFinishingOrDestroyed()) return false;
        int code = event.getKeyCode();
        if (event.getRepeatCount() != 0 || KeyEvent.isModifierKey(code) || KeyEvent.isGamepadButton(code)) {
            return false;
        }

        Key key = toKey(code);
        if (key == Key.OTHER) return false;

        Action action = BoneShortcutMapper.mapKeyDown(
                host.activeSurface(),
                key,
                event.isCtrlPressed(),
                event.isAltPressed(),
                event.isShiftPressed(),
                event.isMetaPressed());
        if (action == Action.NONE) return false;

        return execute(activity, host, action);
    }

    /** Intercepts {@code onMenuOrKeyboardAction} IDs whose UI is owned by Bone. */
    public static boolean onMenuOrKeyboardAction(Host host, int id, boolean fromMenu) {
        if (id == R.id.focus_url_bar) {
            host.onShortcutFocusAddressBar();
            return true;
        }
        if (id == R.id.focus_and_clear_url_bar) {
            host.onShortcutFocusSearch();
            return true;
        }
        if (id == R.id.find_in_page_id) {
            return host.onShortcutFindInPage();
        }
        if (id == R.id.show_menu) {
            host.onShortcutToggleControlCenter();
            return true;
        }
        if (id == R.id.new_tab_menu_id) {
            host.onShortcutNewTab(false);
            return true;
        }
        if (id == R.id.new_incognito_tab_menu_id) {
            host.onShortcutNewTab(true);
            return true;
        }
        if (id == R.id.close_tab) {
            host.onShortcutCloseTab();
            return true;
        }
        if (id == R.id.tab_search || id == R.id.tab_search_side_ui) {
            host.onShortcutToggleSwitcher();
            return true;
        }
        if (id == R.id.select_next_tab) {
            host.onShortcutCycleTab(+1);
            return true;
        }
        if (id == R.id.select_previous_tab) {
            host.onShortcutCycleTab(-1);
            return true;
        }
        if (id == R.id.select_last_tab) {
            host.onShortcutSelectTab(0, true);
            return true;
        }
        int tabIdx = tabIndexForMenuId(id);
        if (tabIdx >= 0) {
            host.onShortcutSelectTab(tabIdx, false);
            return true;
        }
        if (id == R.id.esc_key) {
            return host.onShortcutEscape();
        }
        if (id == R.id.preferences_id && !fromMenu) {
            host.onShortcutOpenSettings();
            return true;
        }
        return false;
    }

    private static boolean execute(ChromeActivity activity, Host host, Action action) {
        switch (action) {
            case DISMISS_OVERLAY -> {
                return host.onShortcutEscape();
            }
            case SEARCH_STEP_UP -> {
                host.onShortcutSearchStep(+1, false);
                return true;
            }
            case SEARCH_STEP_DOWN -> {
                host.onShortcutSearchStep(-1, false);
                return true;
            }
            case SEARCH_TAB_NEXT -> {
                if (!host.onShortcutSearchAcceptInline()) host.onShortcutSearchStep(+1, true);
                return true;
            }
            case SEARCH_TAB_PREV -> {
                host.onShortcutSearchStep(-1, true);
                return true;
            }
            case SEARCH_ACTIVATE -> {
                host.onShortcutSearchActivate();
                return true;
            }
            case FIND_NEXT -> {
                host.onShortcutFindStep(true);
                return true;
            }
            case FIND_PREV -> {
                host.onShortcutFindStep(false);
                return true;
            }
            case FIND_REFOCUS -> {
                host.onShortcutFindRefocus();
                return true;
            }
            case SWITCHER_STEP_LEFT -> {
                host.onShortcutSwitcherStep(-1, false);
                return true;
            }
            case SWITCHER_STEP_RIGHT -> {
                host.onShortcutSwitcherStep(+1, false);
                return true;
            }
            case SWITCHER_OPEN_CENTERED -> {
                host.onShortcutSwitcherOpenCentered();
                return true;
            }
            case SWITCHER_CLOSE_CENTERED -> {
                host.onShortcutSwitcherCloseCentered();
                return true;
            }
            case FOCUS_ADDRESS_BAR -> {
                host.onShortcutFocusAddressBar();
                return true;
            }
            case FOCUS_SEARCH -> {
                host.onShortcutFocusSearch();
                return true;
            }
            case OPEN_FIND -> {
                return host.onShortcutFindInPage();
            }
            case OPEN_NEW_TAB -> {
                boolean inc = activity.areTabModelsInitialized()
                        && activity.getTabModelSelector().isIncognitoSelected();
                host.onShortcutNewTab(inc);
                return true;
            }
            case OPEN_NEW_PRIVATE_TAB -> {
                host.onShortcutNewTab(true);
                return true;
            }
            case CLOSE_TAB -> {
                host.onShortcutCloseTab();
                return true;
            }
            case REOPEN_CLOSED_TAB -> {
                activity.onMenuOrKeyboardAction(R.id.open_recently_closed_tab, false);
                return true;
            }
            case NEXT_TAB -> {
                host.onShortcutCycleTab(+1);
                return true;
            }
            case PREV_TAB -> {
                host.onShortcutCycleTab(-1);
                return true;
            }
            case SELECT_TAB_0,
                    SELECT_TAB_1,
                    SELECT_TAB_2,
                    SELECT_TAB_3,
                    SELECT_TAB_4,
                    SELECT_TAB_5,
                    SELECT_TAB_6,
                    SELECT_TAB_7 -> {
                host.onShortcutSelectTab(BoneShortcutMapper.selectTabIndex(action), false);
                return true;
            }
            case SELECT_LAST_TAB -> {
                host.onShortcutSelectTab(0, true);
                return true;
            }
            case TOGGLE_SWITCHER -> {
                host.onShortcutToggleSwitcher();
                return true;
            }
            case TOGGLE_CONTROL_CENTER -> {
                host.onShortcutToggleControlCenter();
                return true;
            }
            case OPEN_SETTINGS -> {
                host.onShortcutOpenSettings();
                return true;
            }
            case RELOAD -> {
                activity.onMenuOrKeyboardAction(R.id.reload_menu_id, false);
                return true;
            }
            case RELOAD_BYPASS_CACHE -> {
                activity.onMenuOrKeyboardAction(R.id.reload_ignoring_cache, false);
                return true;
            }
            case GO_BACK -> {
                activity.onMenuOrKeyboardAction(R.id.back_menu_id, false);
                return true;
            }
            case GO_FORWARD -> {
                activity.onMenuOrKeyboardAction(R.id.forward_menu_id, false);
                return true;
            }
            case OPEN_HISTORY -> {
                activity.onMenuOrKeyboardAction(R.id.open_history_menu_id, false);
                return true;
            }
            case OPEN_DOWNLOADS -> {
                activity.onMenuOrKeyboardAction(R.id.downloads_menu_id, false);
                return true;
            }
            case ZOOM_IN -> {
                activity.onMenuOrKeyboardAction(R.id.zoom_in, false);
                return true;
            }
            case ZOOM_OUT -> {
                activity.onMenuOrKeyboardAction(R.id.zoom_out, false);
                return true;
            }
            case ZOOM_RESET -> {
                activity.onMenuOrKeyboardAction(R.id.zoom_reset, false);
                return true;
            }
            case PRINT -> {
                activity.onMenuOrKeyboardAction(R.id.print_id, false);
                return true;
            }
            case SAVE_PAGE -> {
                activity.onMenuOrKeyboardAction(R.id.offline_page_id, false);
                return true;
            }
            case VIEW_SOURCE -> {
                activity.onMenuOrKeyboardAction(R.id.view_source, false);
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    private static int tabIndexForMenuId(int id) {
        if (id == R.id.select_tab_0) return 0;
        if (id == R.id.select_tab_1) return 1;
        if (id == R.id.select_tab_2) return 2;
        if (id == R.id.select_tab_3) return 3;
        if (id == R.id.select_tab_4) return 4;
        if (id == R.id.select_tab_5) return 5;
        if (id == R.id.select_tab_6) return 6;
        if (id == R.id.select_tab_7) return 7;
        return -1;
    }

    private static Key toKey(int keyCode) {
        return switch (keyCode) {
            case KeyEvent.KEYCODE_ESCAPE -> Key.ESCAPE;
            case KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> Key.ENTER;
            case KeyEvent.KEYCODE_TAB -> Key.TAB;
            case KeyEvent.KEYCODE_SPACE -> Key.SPACE;
            case KeyEvent.KEYCODE_DEL -> Key.DEL;
            case KeyEvent.KEYCODE_FORWARD_DEL -> Key.FORWARD_DEL;
            case KeyEvent.KEYCODE_DPAD_UP -> Key.DPAD_UP;
            case KeyEvent.KEYCODE_DPAD_DOWN -> Key.DPAD_DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT -> Key.DPAD_LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT -> Key.DPAD_RIGHT;
            case KeyEvent.KEYCODE_PAGE_UP -> Key.PAGE_UP;
            case KeyEvent.KEYCODE_PAGE_DOWN -> Key.PAGE_DOWN;
            case KeyEvent.KEYCODE_LEFT_BRACKET -> Key.LEFT_BRACKET;
            case KeyEvent.KEYCODE_RIGHT_BRACKET -> Key.RIGHT_BRACKET;
            case KeyEvent.KEYCODE_COMMA -> Key.COMMA;
            case KeyEvent.KEYCODE_PLUS -> Key.PLUS;
            case KeyEvent.KEYCODE_EQUALS -> Key.EQUALS;
            case KeyEvent.KEYCODE_MINUS -> Key.MINUS;
            case KeyEvent.KEYCODE_NUMPAD_ADD -> Key.NUMPAD_ADD;
            case KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> Key.NUMPAD_SUBTRACT;
            case KeyEvent.KEYCODE_ZOOM_IN -> Key.ZOOM_IN;
            case KeyEvent.KEYCODE_ZOOM_OUT -> Key.ZOOM_OUT;
            case KeyEvent.KEYCODE_F3 -> Key.F3;
            case KeyEvent.KEYCODE_F4 -> Key.F4;
            case KeyEvent.KEYCODE_F5 -> Key.F5;
            case KeyEvent.KEYCODE_REFRESH -> Key.REFRESH;
            case KeyEvent.KEYCODE_FORWARD -> Key.FORWARD;
            case KeyEvent.KEYCODE_SEARCH -> Key.SEARCH;
            case KeyEvent.KEYCODE_MENU -> Key.MENU;
            case KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> Key.D0;
            case KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_NUMPAD_1 -> Key.D1;
            case KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_NUMPAD_2 -> Key.D2;
            case KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_NUMPAD_3 -> Key.D3;
            case KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_NUMPAD_4 -> Key.D4;
            case KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_NUMPAD_5 -> Key.D5;
            case KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_NUMPAD_6 -> Key.D6;
            case KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_NUMPAD_7 -> Key.D7;
            case KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_NUMPAD_8 -> Key.D8;
            case KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_NUMPAD_9 -> Key.D9;
            case KeyEvent.KEYCODE_A -> Key.A;
            case KeyEvent.KEYCODE_D -> Key.D;
            case KeyEvent.KEYCODE_E -> Key.E;
            case KeyEvent.KEYCODE_F -> Key.F;
            case KeyEvent.KEYCODE_G -> Key.G;
            case KeyEvent.KEYCODE_H -> Key.H;
            case KeyEvent.KEYCODE_J -> Key.J;
            case KeyEvent.KEYCODE_K -> Key.K;
            case KeyEvent.KEYCODE_L -> Key.L;
            case KeyEvent.KEYCODE_N -> Key.N;
            case KeyEvent.KEYCODE_P -> Key.P;
            case KeyEvent.KEYCODE_R -> Key.R;
            case KeyEvent.KEYCODE_S -> Key.S;
            case KeyEvent.KEYCODE_T -> Key.T;
            case KeyEvent.KEYCODE_U -> Key.U;
            case KeyEvent.KEYCODE_W -> Key.W;
            default -> Key.OTHER;
        };
    }
}
