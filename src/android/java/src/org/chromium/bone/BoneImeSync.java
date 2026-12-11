// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.view.View;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

import java.util.WeakHashMap;

/**
 * Bridges Android 15's 120Hz {@code WindowInsetsAnimation} IME progress (driven by
 * {@code BoneSearchController}) into Chromium's {@code ToolbarPositionController.updateViewOffset}.
 *
 * <p>Computes the exact remaining vertical lift needed above the keyboard relative to
 * {@code controls}' actual parent bottom vs. the window bottom. Whether the OEM/Android window is
 * in overlay mode, resize mode, or mid-animation, the bottom search bar stays glued pixel-for-pixel
 * to the top edge of the keyboard and can never hide behind it or double-offset.
 *
 * <p>Compiled into {@code //bone/android:ui_java} (plain Android View only) so the toolbar module
 * can call it without a dependency cycle.
 */
@NullMarked
public final class BoneImeSync {
    private static final class State {
        @Nullable Runnable updater;
        /** >= 0 while overriding upstream's IME height; -1 when idle (use root insets). */
        int overrideHeight = -1;
    }

    private static final WeakHashMap<View, State> sStates = new WeakHashMap<>();

    private BoneImeSync() {}

    /** Registered once in ToolbarPositionController's constructor. */
    public static void bindOffsetUpdater(View controls, Runnable updater) {
        State state = sStates.get(controls);
        if (state == null) {
            state = new State();
            sStates.put(controls, state);
        }
        state.updater = updater;
    }

    /**
     * Computes the exact upward lift (in px) needed to place {@code controls}' bottom edge flush
     * with the top edge of the soft keyboard, using {@code controls}' actual untranslated bottom
     * in window coordinates so overlay mode, resize mode, and bottom margins all align cleanly.
     */
    public static int keyboardLift(View controls, int rootImeBottom) {
        State state = sStates.get(controls);
        int ime = (state != null && state.overrideHeight >= 0) ? state.overrideHeight : rootImeBottom;
        if (ime <= 0) return 0;
        View root = controls.getRootView();
        View parent = controls.getParent() instanceof View p ? p : controls;
        int[] loc = new int[2];
        parent.getLocationInWindow(loc);
        // controls.getBottom() is untranslated layout-space inside parent, so parentY + bottom is
        // the exact window-Y of controls' resting bottom edge before translationY is applied.
        int untranslatedBottom =
                controls.getHeight() > 0
                        ? loc[1] + controls.getBottom()
                        : loc[1] + parent.getHeight();
        int windowBottom = root != null ? root.getHeight() : 0;
        int alreadyLifted = windowBottom > 0 ? Math.max(0, windowBottom - untranslatedBottom) : 0;
        return Math.max(0, ime - alreadyLifted);
    }

    /** Sets the live per-frame IME bottom inset (in px) and immediately updates toolbar offset. */
    public static void setOverrideHeight(View controls, int heightPx) {
        State state = sStates.get(controls);
        if (state == null) {
            state = new State();
            sStates.put(controls, state);
        }
        int clamped = Math.max(0, heightPx);
        if (state.overrideHeight == clamped) return;
        state.overrideHeight = clamped;
        if (state.updater != null) state.updater.run();
    }

    /** Ends the override and snaps to upstream's live root-insets IME height. */
    public static void clearOverride(View controls) {
        State state = sStates.get(controls);
        if (state == null) return;
        state.overrideHeight = -1;
        if (state.updater != null) state.updater.run();
    }

    /** Triggers an immediate offset recomputation (e.g. when IME appears without animation). */
    public static void refresh(View controls) {
        State state = sStates.get(controls);
        if (state != null && state.updater != null) state.updater.run();
    }

    /** Releases the bound ToolbarPositionController callback so Activity can be GC'd cleanly. */
    public static void unbind(View controls) {
        sStates.remove(controls);
    }
}
