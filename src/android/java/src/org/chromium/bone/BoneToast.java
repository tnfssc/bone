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
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.chromium.bone.ui.BoneTheme;
import org.chromium.bone.ui.BoneUiKit;
import org.chromium.build.annotations.NullMarked;

/** Floating frosted-glass snackbar pill anchored above Bone's floating dock or keyboard. */
@NullMarked
public final class BoneToast {
    private BoneToast() {}

    public static void style(ViewGroup container, ViewGroup card, TextView msg, TextView action) {
        Context ctx = container.getContext();
        if (!BoneBar.isInstalledIn(ctx)) return;
        float dp = ctx.getResources().getDisplayMetrics().density;
        boolean hasAct = action.getVisibility() == View.VISIBLE;

        card.setBackground(BoneUiKit.roundedRect(0xF218181F, 0x22FFFFFF, Math.max(1, Math.round(0.75f * dp)), 22f * dp));
        card.setMinimumHeight(Math.round(44f * dp));
        card.setElevation(12f * dp);
        card.setTranslationZ(0f);
        container.setElevation(12f * dp);
        container.setTranslationZ(0f);
        card.setClipToOutline(true);
        card.setOutlineProvider(BoneUiKit.PILL_OUTLINE);

        int padS = Math.round(18f * dp);
        card.setPaddingRelative(padS, Math.round(8f * dp), hasAct ? Math.round(8f * dp) : padS, Math.round(8f * dp));

        msg.setTextColor(0xFFF4F4F6);
        msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        msg.setTypeface(BoneTheme.TYPE_MEDIUM);
        msg.setMaxLines(2);
        msg.setMaxWidth(Math.round(280f * dp));
        msg.setEllipsize(TextUtils.TruncateAt.END);
        msg.setPaddingRelative(0, 0, hasAct ? Math.round(10f * dp) : 0, 0);
        if (msg.getLayoutParams() instanceof LinearLayout.LayoutParams lp) {
            lp.width = -2; lp.weight = 0f; lp.gravity = Gravity.CENTER_VERTICAL; lp.setMargins(0, 0, 0, 0);
            msg.setLayoutParams(lp);
        }

        if (hasAct) {
            action.setBackground(BoneUiKit.roundedRect(0x1FFFFFFF, 0, 0, 999f * dp));
            action.setTextColor(0xFFFFFFFF);
            action.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            action.setTypeface(BoneTheme.TYPE_MEDIUM_BOLD);
            action.setAllCaps(false);
            int ah = Math.round(14f * dp), av = Math.round(6f * dp), mh = Math.round(32f * dp);
            action.setPaddingRelative(ah, av, ah, av);
            action.setMinWidth(0); action.setMinimumWidth(0);
            action.setMinHeight(mh); action.setMinimumHeight(mh);
            if (action.getLayoutParams() instanceof LinearLayout.LayoutParams lp) {
                lp.gravity = Gravity.CENTER_VERTICAL; lp.setMargins(0, 0, 0, 0);
                action.setLayoutParams(lp);
            }
        }
        if (container != card) { container.setBackground(null); container.setPadding(0, 0, 0, 0); }
    }

    public static boolean position(ViewGroup parent, ViewGroup container, FrameLayout.LayoutParams lp) {
        Context ctx = container.getContext();
        if (!BoneBar.isInstalledIn(ctx)) return false;
        float dp = ctx.getResources().getDisplayMetrics().density;
        WindowInsets in = container.getRootWindowInsets();
        int ime = in != null ? in.getInsets(WindowInsets.Type.ime()).bottom : 0;
        int nav = in != null ? in.getInsets(WindowInsets.Type.navigationBars()).bottom : 0;

        int[] loc = new int[2];
        parent.getLocationInWindow(loc);
        int winH = container.getRootView().getHeight();
        int lifted = winH > 0 ? Math.max(0, winH - (loc[1] + parent.getHeight())) : 0;

        int clearance = ime > nav
                ? ime + Math.round((BoneBar.isSearchVisible(ctx) ? BoneBar.PILL_DP + 14f : 12f) * dp)
                : nav + BoneBar.gestureLiftFor(container) + Math.round((BoneBar.PILL_DP + 14f) * dp);
        int botM = Math.max(Math.round(12f * dp), clearance - lifted);
        if (winH > 0) botM = Math.min(botM, Math.max(Math.round(12f * dp), winH - lifted - Math.round(160f * dp)));

        parent.setClipChildren(false);
        parent.setClipToPadding(false);
        int side = Math.round(20f * dp);
        int grav = Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM;
        if (lp.width != -2 || lp.gravity != grav || lp.bottomMargin != botM || lp.leftMargin != side) {
            lp.width = -2;
            lp.gravity = grav;
            lp.setMargins(side, lp.topMargin, side, botM);
            lp.setMarginStart(side);
            lp.setMarginEnd(side);
            container.setLayoutParams(lp);
        }
        return true;
    }
}
