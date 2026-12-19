// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.ui;

import android.view.HapticFeedbackConstants;
import android.view.View;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

/** Subtle gesture-commit haptics that respect Android's global touch-feedback setting. */
@NullMarked
public final class BoneHaptics {
    private BoneHaptics() {}

    public static void armed(@Nullable View view) {
        perform(view, HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE);
    }

    public static void disarmed(@Nullable View view) {
        perform(view, HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE);
    }

    /** Fires {@link #armed} or {@link #disarmed} only on state transition and returns {@code armed}. */
    public static boolean setArmed(@Nullable View view, boolean armed, boolean prev) {
        if (armed != prev) {
            if (armed) armed(view);
            else disarmed(view);
        }
        return armed;
    }

    public static void tick(@Nullable View view) {
        perform(view, HapticFeedbackConstants.CLOCK_TICK);
    }

    private static void perform(@Nullable View view, int constant) {
        if (view != null && view.isAttachedToWindow()) view.performHapticFeedback(constant);
    }
}
