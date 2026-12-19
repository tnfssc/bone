// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.window.OnBackInvokedDispatcher;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

/**
 * Unified edge-to-edge translucent {@link Dialog} factory for all Bone overlays (bottom sheets,
 * Control Center, QR result sheet, contextual menus, and Settings pickers).
 *
 * <p>Guarantees consistent Android 15+ (API 35+) cutout handling, transparent system bars with no
 * forced nav contrast scrim, light/dark bar icon sync, and {@link OnBackInvokedDispatcher} wiring.
 */
@NullMarked
public final class BoneDialogWindow {
    private BoneDialogWindow() {}

    /**
     * Creates a configured full-window translucent {@link Dialog} with edge-to-edge insets and
     * Android 15 predictive-back / hardware-back dispatch delegated to {@code onBack}.
     */
    public static Dialog create(
            Context context,
            View contentView,
            boolean darkBars,
            int softInputMode,
            Runnable onBack,
            @Nullable Runnable onCancel,
            @Nullable Runnable onDismiss) {
        Dialog dialog =
                new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar) {
                    @Override
                    @SuppressWarnings("deprecation")
                    public void onBackPressed() {
                        onBack.run();
                    }
                };
        dialog.setContentView(contentView);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        dialog.getOnBackInvokedDispatcher()
                .registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, onBack::run);
        if (onCancel != null) {
            dialog.setOnCancelListener(d -> onCancel.run());
        }
        if (onDismiss != null) {
            dialog.setOnDismissListener(d -> onDismiss.run());
        }
        configureWindow(dialog.getWindow(), darkBars, softInputMode);
        return dialog;
    }

    /** Configures an existing {@link Window} for Bone's full-bleed edge-to-edge overlay mode. */
    @SuppressWarnings("deprecation")
    public static void configureWindow(@Nullable Window window, boolean darkBars, int softInputMode) {
        if (window == null) return;
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        window.setNavigationBarContrastEnforced(false);
        window.setDecorFitsSystemWindows(false);
        window.setSoftInputMode(softInputMode);
        WindowManager.LayoutParams wlp = window.getAttributes();
        wlp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        wlp.windowAnimations = 0;
        window.setAttributes(wlp);
        WindowInsetsController ctrl = window.getInsetsController();
        if (ctrl != null) {
            int lightFlags =
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
            ctrl.setSystemBarsAppearance(darkBars ? 0 : lightFlags, lightFlags);
        }
    }

    /** Safe dismiss guard that tolerates detached windows / finishing activities. */
    public static void dismissQuietly(@Nullable Dialog dialog) {
        if (dialog == null || !dialog.isShowing()) return;
        try {
            dialog.dismiss();
        } catch (IllegalArgumentException ignored) {
        }
    }
}
