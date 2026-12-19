// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.app.Activity;
import android.content.Context;
import android.graphics.Insets;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;

import org.chromium.base.ContextUtils;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Minimal host contract between Chromium's toolbar module and Bone's floating bottom chrome, plus
 * canonical edge-to-edge dock inset helpers.
 */
@NullMarked
public final class BoneBar {
    private BoneBar() {}

    public static final float PILL_DP = 54;
    public static final float ROW_TOP_DP = 4;
    public static final float GESTURE_MARGIN_DP = 16;

    public static final int NAV_RELOAD = 0;
    public static final int NAV_STOP = 1;
    public static final int NAV_FORWARD = 2;

    /** Resolved bottom/side safe insets shared by floating dock, switcher, and toasts. */
    public static final class DockInsets {
        public final int navBottom, gestureLift, sideLeft, sideRight;

        DockInsets(int navBottom, int gestureLift, int sideLeft, int sideRight) {
            this.navBottom = navBottom;
            this.gestureLift = gestureLift;
            this.sideLeft = sideLeft;
            this.sideRight = sideRight;
        }

        public int totalBottom() {
            return navBottom + gestureLift;
        }
    }

    private static final class Host {
        @Nullable Runnable onColorChanged;
        int pillColor;
        int toastClearancePx;
        boolean searchVisible;
    }

    private static final WeakHashMap<View, Host> sHosts = new WeakHashMap<>();
    private static final CopyOnWriteArrayList<Runnable> sToastClearanceListeners =
            new CopyOnWriteArrayList<>();

    private static @Nullable Host hostFor(Context context) {
        if (sHosts.isEmpty()) return null;
        Activity activity = ContextUtils.activityFromContext(context);
        if (activity == null) return null;
        for (var entry : sHosts.entrySet()) {
            View toolbar = entry.getKey();
            if (toolbar != null
                    && ContextUtils.activityFromContext(toolbar.getContext()) == activity) {
                return entry.getValue();
            }
        }
        return null;
    }

    public static boolean isInstalledIn(Context context) {
        return hostFor(context) != null;
    }

    public static boolean floatingBottomBar(Context context) {
        return isInstalledIn(context);
    }

    public static boolean suppressesCompositorToolbar(Context context) {
        return isInstalledIn(context);
    }

    public static boolean keepsBarAtBottom() {
        return true;
    }

    public static boolean showsAccountButton() {
        return false;
    }

    public static boolean showsTabGroupStrip() {
        return false;
    }

    // ---------------------------------------------------------------------------------------
    // Hooks from ToolbarPhone / ToolbarControlContainer.

    public static void registerToolbar(ViewGroup toolbar) {
        if (sHosts.containsKey(toolbar)) return;
        sHosts.put(toolbar, new Host());
        toolbar.setVisibility(View.INVISIBLE);
    }

    public static void unregisterToolbar(View toolbar) {
        Host host = sHosts.remove(toolbar);
        if (host != null) host.onColorChanged = null;
    }

    public static int toolbarVisibility(View toolbar, int requested) {
        Host host = sHosts.get(toolbar);
        if (host == null) return requested;
        if (host.searchVisible) return View.VISIBLE;
        return requested == View.VISIBLE ? View.INVISIBLE : requested;
    }

    public static int controlsVisibility(View controls, int requested) {
        return (requested != View.VISIBLE && isSearchVisible(controls.getContext()))
                ? View.VISIBLE
                : requested;
    }

    public static boolean passesThroughControlsTouch(
            ViewGroup controls, @Nullable ViewGroup toolbarContainer) {
        Host host = hostFor(controls.getContext());
        if (host == null || host.searchVisible) return false;
        if (toolbarContainer != null && hasVisibleChild(toolbarContainer, null)) return false;
        return !hasVisibleChild(controls, toolbarContainer);
    }

    private static boolean hasVisibleChild(ViewGroup group, @Nullable View ignore) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child != null && child != ignore && child.getVisibility() == View.VISIBLE) {
                return true;
            }
        }
        return false;
    }

    public static boolean isSearchVisible(Context context) {
        Host host = hostFor(context);
        return host != null && host.searchVisible;
    }

    public static void onLocationBarColor(ViewGroup toolbar, int color) {
        Host host = sHosts.get(toolbar);
        if (host == null || host.pillColor == color) return;
        host.pillColor = color;
        if (host.onColorChanged != null) host.onColorChanged.run();
    }

    // ---------------------------------------------------------------------------------------
    // Called from BoneChromeView / BoneSearchController / BoneBrowser.

    public static void setSearchVisible(View toolbar, boolean visible) {
        Host host = sHosts.get(toolbar);
        if (host == null) return;
        boolean searchChanged = host.searchVisible != visible;
        host.searchVisible = visible;
        if (visible) {
            var parent = toolbar.getParent();
            for (int depth = 0; depth < 2 && parent instanceof View ancestor; depth++) {
                if (ancestor.getVisibility() != View.VISIBLE) ancestor.setVisibility(View.VISIBLE);
                if (ancestor.getAlpha() < 1f) ancestor.setAlpha(1f);
                parent = ancestor.getParent();
            }
        }
        toolbar.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
        if (visible) toolbar.setAlpha(1f);
        if (!visible && host.onColorChanged != null) host.onColorChanged.run();
        if (searchChanged) notifyToastClearanceListeners();
    }

    public static void setColorListener(View toolbar, @Nullable Runnable listener) {
        Host host = sHosts.get(toolbar);
        if (host != null) host.onColorChanged = listener;
    }

    public static int pillColor(View toolbar) {
        Host host = sHosts.get(toolbar);
        return host == null ? 0 : host.pillColor;
    }

    public static void setToastClearance(View toolbar, int clearancePx) {
        Host host = sHosts.get(toolbar);
        if (host == null) return;
        int next = Math.max(0, clearancePx);
        if (host.toastClearancePx != next) {
            host.toastClearancePx = next;
            notifyToastClearanceListeners();
        }
    }

    public static void addToastClearanceListener(Runnable listener) {
        sToastClearanceListeners.addIfAbsent(listener);
    }

    public static void removeToastClearanceListener(Runnable listener) {
        sToastClearanceListeners.remove(listener);
    }

    private static void notifyToastClearanceListeners() {
        for (Runnable listener : sToastClearanceListeners) listener.run();
    }

    public static int toastClearance(Context context) {
        Host host = hostFor(context);
        return host == null ? 0 : host.toastClearancePx;
    }

    /** Computes nav-bar bottom overlap inside {@code view}'s window coordinates, plus gesture lift and cutout sides. */
    public static DockInsets dockInsets(View view) {
        WindowInsets insets = view.getRootWindowInsets();
        if (insets == null) return new DockInsets(0, 0, 0, 0);
        int navBottom = navBarOverlapPx(view, insets);
        Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
        Insets cut = insets.getInsets(WindowInsets.Type.displayCutout());
        return new DockInsets(
                navBottom,
                gestureLiftFor(view, insets),
                Math.max(bars.left, cut.left),
                Math.max(bars.right, cut.right));
    }

    public static int navBarOverlapPx(View view, WindowInsets insets) {
        int nav = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
        if (nav <= 0) return 0;
        int rootH = view.getRootView().getHeight();
        if (rootH <= 0 || view.getHeight() <= 0) return nav;
        int[] loc = new int[2];
        view.getLocationInWindow(loc);
        int alreadyAboveBottom = Math.max(0, rootH - (loc[1] + view.getHeight()));
        return Math.max(0, nav - alreadyAboveBottom);
    }

    /** Gesture-nav lift (px) below the floating dock so swipes never collide with Android's home strip. */
    public static int gestureLiftFor(View view) {
        WindowInsets insets = view.getRootWindowInsets();
        return insets == null ? 0 : gestureLiftFor(view, insets);
    }

    private static int gestureLiftFor(View view, WindowInsets insets) {
        int gestures = insets.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom;
        int nav = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
        Insets sys = insets.getInsets(WindowInsets.Type.systemGestures());
        if (!(gestures > nav || sys.left > 0 || sys.right > 0)) return 0;
        float density = view.getResources().getDisplayMetrics().density;
        return Math.max(0, gestures - nav) + Math.round(GESTURE_MARGIN_DP * density);
    }
}
