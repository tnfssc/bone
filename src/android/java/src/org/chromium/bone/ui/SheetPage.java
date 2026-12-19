// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.ui;

import android.view.View;
import android.widget.ScrollView;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

/**
 * Contract for a self-contained page mounted either standalone inside {@link BoneSheetHost} or
 * pushed in-place onto {@link BonePageStack} (e.g., History and Downloads inside Control Center).
 *
 * <p>Pages own zero {@link android.app.Dialog} or drag-physics code; {@link BoneSheetHost} and
 * {@link BonePageStack} handle insets, back dispatch, spring motion, and full-width sliding.
 */
@NullMarked
public interface SheetPage {
    /** Root content view of this page. */
    View view();

    /** Primary scrollable child so drag-to-dismiss yields while content can scroll upward. */
    @Nullable ScrollView scrollView();

    /** Updates bottom inset padding (navigation bar + IME overlap). */
    void setBottomPadding(int bottomPx);

    /** Updates horizontal safe-area padding (cutout + standard side margin). */
    default void setHorizontalPadding(int leftPx, int rightPx) {}

    /** Hides any active soft keyboard owned by this page (e.g., History search field). */
    default void hideKeyboard() {}

    /** Releases observers, bridges, and cached resources when the page is popped or dismissed. */
    void destroy();
}
