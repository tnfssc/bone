// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.content.Context;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.chromium.bone.ui.BoneSurfaces;
import org.chromium.bone.ui.BoneTheme;
import org.chromium.build.annotations.NullMarked;

import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Floating frosted-glass snackbar pill anchored above Bone's floating dock or keyboard. */
@NullMarked
public final class BoneToast {
    private static final int GLASS_BG = 0xF218181F;
    private static final int GLASS_RIM = 0x22FFFFFF;
    private static final int ACTION_FILL = 0x1FFFFFFF;
    private static final WeakHashMap<ViewGroup, Boolean> sWired = new WeakHashMap<>();
    private static final WeakHashMap<ViewGroup, Boolean> sAttached = new WeakHashMap<>();
    private static final CopyOnWriteArrayList<Runnable> sVisibilityListeners =
            new CopyOnWriteArrayList<>();

    private BoneToast() {}

    public static boolean isAnyShowing() {
        for (ViewGroup v : sAttached.keySet()) {
            if (v != null && v.isAttachedToWindow() && v.getVisibility() == View.VISIBLE) {
                return true;
            }
        }
        return false;
    }

    public static void addVisibilityListener(Runnable listener) {
        sVisibilityListeners.addIfAbsent(listener);
    }

    public static void removeVisibilityListener(Runnable listener) {
        sVisibilityListeners.remove(listener);
    }

    private static void notifyVisibilityChanged() {
        for (Runnable listener : sVisibilityListeners) listener.run();
    }

    public static void style(
            ViewGroup container, ViewGroup card, TextView message, TextView action) {
        Context context = container.getContext();
        if (!BoneBar.isInstalledIn(context)) return;
        float dp = context.getResources().getDisplayMetrics().density;
        boolean hasAction = action.getVisibility() == View.VISIBLE;

        card.setBackground(
                BoneSurfaces.roundedRect(
                        GLASS_BG, GLASS_RIM, Math.max(1, Math.round(0.75f * dp)), Math.round(22f * dp)));
        card.setMinimumHeight(Math.round(44f * dp));
        card.setElevation(12f * dp);
        card.setTranslationZ(0f);
        container.setElevation(12f * dp);
        container.setTranslationZ(0f);
        card.setClipToOutline(true);
        card.setOutlineProvider(BoneSurfaces.cappedPillOutline(22f * dp));

        int padStart = Math.round(18f * dp);
        card.setPaddingRelative(
                padStart, Math.round(8f * dp), hasAction ? Math.round(8f * dp) : padStart, Math.round(8f * dp));

        message.setTextColor(0xFFF4F4F6);
        message.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        message.setTypeface(BoneTheme.TYPE_MEDIUM);
        message.setMaxLines(2);
        message.setEllipsize(TextUtils.TruncateAt.END);
        message.setPaddingRelative(0, 0, hasAction ? Math.round(10f * dp) : 0, 0);
        if (message.getLayoutParams() instanceof LinearLayout.LayoutParams msgLp) {
            msgLp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            msgLp.weight = 0f;
            resetChildMargins(msgLp);
            message.setLayoutParams(msgLp);
        }

        if (hasAction) {
            action.setBackground(BoneSurfaces.roundedRect(ACTION_FILL, Math.round(999f * dp)));
            action.setTextColor(0xFFFFFFFF);
            action.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            action.setTypeface(BoneTheme.TYPE_MEDIUM_BOLD);
            action.setAllCaps(false);
            int aH = Math.round(14f * dp), aV = Math.round(6f * dp);
            action.setPaddingRelative(aH, aV, aH, aV);
            action.setMinWidth(0);
            action.setMinimumWidth(0);
            int minH = Math.round(32f * dp);
            action.setMinHeight(minH);
            action.setMinimumHeight(minH);
            if (action.getLayoutParams() instanceof LinearLayout.LayoutParams actLp) {
                resetChildMargins(actLp);
                action.setLayoutParams(actLp);
            }
        }

        if (container != card) {
            container.setBackground(null);
            container.setPadding(0, 0, 0, 0);
        }

        applyMaxMessageWidth(card, context.getResources().getDisplayMetrics().widthPixels, dp);
        wireLiveReposition(container);
    }

    private static void resetChildMargins(LinearLayout.LayoutParams lp) {
        lp.gravity = Gravity.CENTER_VERTICAL;
        lp.setMargins(0, 0, 0, 0);
        lp.setMarginStart(0);
        lp.setMarginEnd(0);
    }

    private static void wireLiveReposition(ViewGroup container) {
        if (sWired.put(container, Boolean.TRUE) != null) return;
        Runnable reposition =
                () -> {
                    if (container.isAttachedToWindow()
                            && container.getParent() instanceof ViewGroup parent
                            && container.getLayoutParams() instanceof FrameLayout.LayoutParams lp) {
                        position(parent, container, lp);
                    }
                };
        container.addOnAttachStateChangeListener(
                new View.OnAttachStateChangeListener() {
                    @Override
                    public void onViewAttachedToWindow(View v) {
                        sAttached.put(container, Boolean.TRUE);
                        BoneBar.addToastClearanceListener(reposition);
                        notifyVisibilityChanged();
                        v.post(reposition);
                    }

                    @Override
                    public void onViewDetachedFromWindow(View v) {
                        sAttached.remove(container);
                        BoneBar.removeToastClearanceListener(reposition);
                        notifyVisibilityChanged();
                    }
                });
        if (container.isAttachedToWindow()) {
            sAttached.put(container, Boolean.TRUE);
            BoneBar.addToastClearanceListener(reposition);
            notifyVisibilityChanged();
        }
        container.setOnApplyWindowInsetsListener(
                (v, insets) -> {
                    v.post(reposition);
                    return v.onApplyWindowInsets(insets);
                });
    }

    public static boolean position(
            ViewGroup parent, ViewGroup container, FrameLayout.LayoutParams lp) {
        Context context = container.getContext();
        if (!BoneBar.isInstalledIn(context)) return false;
        float dp = context.getResources().getDisplayMetrics().density;

        int imeBottom = 0, navBottom = 0;
        WindowInsets insets = container.getRootWindowInsets();
        if (insets != null) {
            imeBottom = insets.getInsets(WindowInsets.Type.ime()).bottom;
            navBottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
        }

        int[] loc = new int[2];
        parent.getLocationInWindow(loc);
        int windowBottom = container.getRootView().getHeight();
        int alreadyLifted =
                windowBottom > 0 ? Math.max(0, windowBottom - (loc[1] + parent.getHeight())) : 0;

        int bottomMargin;
        if (imeBottom > navBottom) {
            int aboveIme =
                    BoneBar.isSearchVisible(context)
                            ? Math.round((BoneBar.PILL_DP + 14f) * dp)
                            : Math.round(12f * dp);
            bottomMargin = Math.max(0, imeBottom - alreadyLifted) + aboveIme;
        } else {
            int clearance = BoneBar.toastClearance(context);
            if (clearance <= 0) clearance = navBottom + BoneBar.gestureLiftFor(container);
            bottomMargin = Math.max(0, clearance - alreadyLifted) + Math.round(12f * dp);
        }

        parent.setClipChildren(false);
        parent.setClipToPadding(false);

        int windowH =
                windowBottom > 0
                        ? windowBottom
                        : context.getResources().getDisplayMetrics().heightPixels;
        if (windowH > 0) {
            bottomMargin =
                    Math.min(
                            bottomMargin,
                            Math.max(Math.round(12f * dp), windowH - alreadyLifted - Math.round(160f * dp)));
        }

        int sideMargin = Math.round(20f * dp);
        int targetGravity = Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM;
        int availW =
                parent.getWidth() > 0
                        ? parent.getWidth()
                        : context.getResources().getDisplayMetrics().widthPixels;
        applyMaxMessageWidth(container, availW, dp);

        if (lp.width != FrameLayout.LayoutParams.WRAP_CONTENT
                || lp.gravity != targetGravity
                || lp.bottomMargin != bottomMargin
                || lp.leftMargin != sideMargin
                || lp.rightMargin != sideMargin) {
            lp.width = FrameLayout.LayoutParams.WRAP_CONTENT;
            lp.gravity = targetGravity;
            lp.setMargins(sideMargin, lp.topMargin, sideMargin, bottomMargin);
            lp.setMarginStart(sideMargin);
            lp.setMarginEnd(sideMargin);
            container.setLayoutParams(lp);
        }
        return true;
    }

    private static void applyMaxMessageWidth(ViewGroup container, int availW, float dp) {
        if (availW <= 0) return;
        int maxPillW =
                Math.min(Math.round(420f * dp), Math.max(0, availW - 2 * Math.round(20f * dp)));
        int chromeW = container.getPaddingStart() + container.getPaddingEnd();
        TextView message = null;
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child.getVisibility() == View.GONE) continue;
            if (child instanceof TextView tv && !(child instanceof Button)) {
                message = tv;
                continue;
            }
            child.measure(
                    View.MeasureSpec.makeMeasureSpec(maxPillW, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            chromeW += child.getMeasuredWidth();
            if (child.getLayoutParams() instanceof ViewGroup.MarginLayoutParams mlp) {
                chromeW += mlp.getMarginStart() + mlp.getMarginEnd();
            }
        }
        if (message != null) {
            message.setMaxWidth(Math.max(Math.round(96f * dp), maxPillW - chromeW));
        }
    }
}
