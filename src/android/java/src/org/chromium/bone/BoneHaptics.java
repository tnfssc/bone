// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.view.HapticFeedbackConstants;
import android.view.View;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

/**
 * The few haptic ticks Bone's gestures give at their commit moments (a card crossing the close
 * line, the "+ Search" hint arming, the row settling on another card). Subtle constants only,
 * and through View.performHapticFeedback without FLAG_IGNORE_GLOBAL_SETTING, so the system's
 * touch-feedback setting turns them off.
 */
@NullMarked
public final class BoneHaptics {
    private BoneHaptics() {}

    /** A gesture crossed its commit line: releasing now does the thing. */
    public static void armed(@Nullable View view) {
        perform(view, HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE);
    }

    /** It came back over the line: releasing now cancels. */
    public static void disarmed(@Nullable View view) {
        perform(view, HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE);
    }

    /** Something settled into place (a card snapping to the centre). */
    public static void tick(@Nullable View view) {
        perform(view, HapticFeedbackConstants.CLOCK_TICK);
    }

    private static void perform(@Nullable View view, int constant) {
        if (view == null || !view.isAttachedToWindow()) return;
        view.performHapticFeedback(constant);
    }
}
