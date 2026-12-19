// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.chromium.bone.BoneBar;
import org.chromium.bone.BoneHaptics;
import org.chromium.bone.motion.DragSheetReducer;
import org.chromium.bone.motion.Spring1D;
import org.chromium.bone.motion.SpringDriver;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

/**
 * Unified spring-driven modal bottom sheet container for Bone.
 *
 * <p>Replaces 5 divergent sheet/dialog implementations ({@code BoneControlCenter}, {@code
 * BoneHistorySheet}, {@code BoneDownloadsSheet}, {@code BoneQrSheet}, {@code BoneSettings}) with
 * one {@link Spring1D} + {@link SpringDriver} + {@link DragSheetReducer} + {@link BoneDialogWindow}
 * architecture supporting three explicit presentation modes:
 *
 * <ul>
 *   <li>{@link Mode#BOTTOM_DOCKED}: standard full-body drag-to-dismiss bottom sheet (History,
 *       Downloads, Settings pickers).
 *   <li>{@link Mode#DOCK_ANCHORED_EXPANDABLE}: Control Center's pixel-matched live bottom-bar lift,
 *       upward drawer expansion, and single-motion continuous dismiss.
 *   <li>{@link Mode#FLOATING_CARD}: rounded floating card with armed-haptic drag dismiss (QR result
 *       sheet).
 * </ul>
 */
@NullMarked
public final class BoneSheetHost {
    public enum Mode {
        BOTTOM_DOCKED,
        DOCK_ANCHORED_EXPANDABLE,
        FLOATING_CARD,
    }

    /** Lifecycle & layout hooks supplied by the sheet's owner. */
    public interface Delegate {
        default @Nullable ScrollView activeScrollView() {
            return null;
        }

        /** Optional screen-Y of the resting browsing dock for {@link Mode#DOCK_ANCHORED_EXPANDABLE}. */
        default int sourceDockScreenY() {
            return -1;
        }

        /** Offset from the top of the sheet card to the top of the mirrored dock view. */
        default int dockTopInSheetPx() {
            return 0;
        }

        /** True when the sheet should anchor/morph into the browsing dock (Control Center Home). */
        default boolean isDockAnchored() {
            return false;
        }

        /** Maximum upward expansion pixels above rest ({@code 0} for 1-stage sheets). */
        default float maxExpandPx() {
            return 0f;
        }

        /** Called on every pose update so owners can animate extra drawers or sub-page padding. */
        default void onPoseChanged(DragSheetReducer.Pose pose, float sheetY, float maxExpandPx) {}

        /** Called on inset/layout changes with resolved horizontal safe padding & nav/IME insets. */
        default void onInsetsChanged(
                int sidePadL, int sidePadR, int navBottomPx, int imeBottomPx, boolean fullWidth) {}

        /** Called atomically on first pre-draw ({@code true}) and on release ({@code false}). */
        default void onDockHandoff(boolean handedOff) {}

        /** Called on Back press; return {@code true} if consumed (e.g., popped a sub-page). */
        default boolean onBackPressed() {
            return false;
        }

        /** Called right before dismiss animation begins (e.g., to hide soft keyboard). */
        default void onBeforeDismiss() {}

        /** Called when the dialog is fully dismissed. */
        default void onDismissed() {}
    }

    private final Context mContext;
    private final BoneTheme mTheme;
    private final Mode mMode;
    private final Delegate mDelegate;

    private final FrameLayout mRoot;
    private final View mScrim;
    private final DragSheetLayout mSheet;
    private final GradientDrawable mSheetBg;
    private final @Nullable FrameLayout mHandleHit;
    private final Dialog mDialog;

    private final Spring1D mSheetY = new Spring1D(0f, 0.5f);
    private final SpringDriver mSpringDriver;
    private final int[] mLoc = new int[2];

    private int mNavBottomPx;
    private int mImeBottomPx;
    private int mSidePadL;
    private int mSidePadR;
    private boolean mExpanded;
    private boolean mDismissing;
    private boolean mDismissPending;
    private boolean mDockHandedOff;
    private boolean mArmedDismissHaptic;
    private @Nullable Runnable mAfterDismiss;

    public BoneSheetHost(
            Context context,
            BoneTheme theme,
            Mode mode,
            boolean showDragHandle,
            @Nullable Integer customCardFill,
            Delegate delegate) {
        mContext = context;
        mTheme = theme;
        mMode = mode;
        mDelegate = delegate;

        mSidePadL = theme.dp(16);
        mSidePadR = theme.dp(16);

        mRoot = new FrameLayout(context);
        mRoot.setClipChildren(false);
        mRoot.setClipToPadding(false);

        mScrim = new View(context);
        mScrim.setBackgroundColor(theme.scrim);
        mScrim.setAlpha(0f);
        mScrim.setOnClickListener(v -> dismissAnimated(null));
        mRoot.addView(mScrim, new FrameLayout.LayoutParams(-1, -1));

        mSheet = new DragSheetLayout(context);
        mSheet.setOrientation(LinearLayout.VERTICAL);
        mSheet.setClickable(true);
        if (mode == Mode.FLOATING_CARD) {
            int fill = customCardFill != null ? customCardFill : theme.sheetBg;
            mSheetBg = BoneSurfaces.applyFloatingCard(mSheet, theme, fill);
            mSheet.setBackground(
                    BoneSurfaces.withSubtleTopSheen(
                            mSheetBg, BoneTheme.FLOATING_CARD_RADIUS_DP * theme.dp));
        } else {
            mSheetBg = BoneSurfaces.applyBottomSheet(mSheet, theme);
        }

        if (showDragHandle) {
            Runnable handleTap =
                    mode == Mode.DOCK_ANCHORED_EXPANDABLE
                            ? this::toggleExpanded
                            : () -> dismissAnimated(null);
            mHandleHit =
                    BoneUiKit.dragHandle(
                            context,
                            theme,
                            mode == Mode.DOCK_ANCHORED_EXPANDABLE
                                    ? "Expand or collapse menu"
                                    : "Dismiss sheet",
                            handleTap);
            LinearLayout.LayoutParams handleLp =
                    new LinearLayout.LayoutParams(theme.dp(96), theme.dp(18));
            handleLp.gravity = Gravity.CENTER_HORIZONTAL;
            mSheet.addView(mHandleHit, handleLp);
        } else {
            mHandleHit = null;
        }

        FrameLayout.LayoutParams sheetLp =
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        if (mode == Mode.FLOATING_CARD) {
            int margin = theme.dp(12);
            sheetLp.leftMargin = margin;
            sheetLp.rightMargin = margin;
            sheetLp.bottomMargin = margin;
        }
        mSheet.setVisibility(View.INVISIBLE);
        mRoot.addView(mSheet, sheetLp);

        mSpringDriver = new SpringDriver(mSheet, this::stepSpring);

        mSheet.addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, or2, ob) -> {
                    if (b - t != ob - ot && !mDismissing && mSheet.getVisibility() == View.VISIBLE) {
                        applyPose();
                    }
                });

        mRoot.setOnApplyWindowInsetsListener(
                (v, insets) -> {
                    applyWindowInsets(insets);
                    return insets;
                });

        mDialog =
                BoneDialogWindow.create(
                        context,
                        mRoot,
                        theme.dark,
                        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING,
                        () -> {
                            if (!mDelegate.onBackPressed()) {
                                dismissAnimated(null);
                            }
                        },
                        () -> mDismissing = true,
                        () -> {
                            mSpringDriver.stop();
                            releaseDockHandoff();
                            mDelegate.onDismissed();
                        });
    }

    public LinearLayout sheetContainer() {
        return mSheet;
    }

    public GradientDrawable sheetBackground() {
        return mSheetBg;
    }

    public @Nullable View handleView() {
        return mHandleHit;
    }

    public int navBottomPx() {
        return mNavBottomPx;
    }

    public int imeBottomPx() {
        return mImeBottomPx;
    }

    public int sidePadLeft() {
        return mSidePadL;
    }

    public int sidePadRight() {
        return mSidePadR;
    }

    public boolean isDismissing() {
        return mDismissing;
    }

    public boolean isExpanded() {
        return mExpanded;
    }

    public void setExpanded(boolean expanded) {
        float maxExpand = mDelegate.maxExpandPx();
        if (mDismissing || maxExpand <= 0f) return;
        mExpanded = expanded;
        mSheetY.to(mExpanded ? -maxExpand : 0f);
        mSpringDriver.start();
    }

    public void toggleExpanded() {
        setExpanded(!mExpanded);
    }

    public void refreshPose() {
        if (mSheet.getVisibility() == View.VISIBLE) applyPose();
    }

    /** Presents the sheet with a spring lift from {@link #closedY()}. */
    public void show() {
        // Seed system-bar insets synchronously from the host Activity window before the first
        // measure/layout pass so bottom padding (nav bar) is exact on frame 0 with zero jump.
        if (mContext instanceof Activity activity && activity.getWindow() != null) {
            WindowInsets hostInsets = activity.getWindow().getDecorView().getRootWindowInsets();
            if (hostInsets != null) applyWindowInsets(hostInsets);
        }
        mDialog.show();
        mRoot.requestApplyInsets();
        mSheet.getViewTreeObserver()
                .addOnPreDrawListener(
                        new ViewTreeObserver.OnPreDrawListener() {
                            @Override
                            public boolean onPreDraw() {
                                if (mSheet.getHeight() <= 0) return true;
                                mSheet.getViewTreeObserver().removeOnPreDrawListener(this);
                                if (mDismissing) return true;
                                float startY = closedY();
                                mSheetY.set(startY);
                                mSheetY.to(0f);
                                if (mMode == Mode.DOCK_ANCHORED_EXPANDABLE) {
                                    mDockHandedOff = true;
                                    mDelegate.onDockHandoff(true);
                                }
                                applyPose();
                                mSheet.setVisibility(View.VISIBLE);
                                mSpringDriver.start();
                                return true;
                            }
                        });
    }

    /** Animates the sheet smoothly closed, then optionally runs {@code afterDismiss}. */
    public void dismissAnimated(@Nullable Runnable afterDismiss) {
        if (mDismissing) return;
        mDelegate.onBeforeDismiss();
        mDismissing = true;
        mDismissPending = true;
        mAfterDismiss = afterDismiss;
        float endY = closedY();
        boolean dockAnchored = isEffectivelyDockAnchored();
        float initV =
                dockAnchored
                        ? (afterDismiss != null ? mTheme.dp(1200) : Math.max(mSheetY.velocity(), 0f))
                        : Math.max(mSheetY.velocity(), mTheme.dp(900));
        mSheetY.to(endY, initV);
        mSpringDriver.start();
    }

    /** Immediately dismisses without animation (e.g., on Activity teardown). */
    public void dismissImmediate() {
        mSpringDriver.stop();
        mDismissing = true;
        mDismissPending = false;
        mAfterDismiss = null;
        releaseDockHandoff();
        BoneDialogWindow.dismissQuietly(mDialog);
    }

    private void dismissWithVelocity(float vyPx) {
        if (mDismissing) return;
        mDelegate.onBeforeDismiss();
        mDismissing = true;
        mDismissPending = true;
        mAfterDismiss = null;
        float endY = closedY();
        boolean dockAnchored = isEffectivelyDockAnchored();
        float clampedV =
                dockAnchored
                        ? Math.max(0f, Math.min(vyPx, mTheme.dp(1600)))
                        : Math.max(vyPx, mTheme.dp(900));
        mSheetY.to(endY, clampedV);
        mSpringDriver.start();
    }

    private boolean isEffectivelyDockAnchored() {
        return mMode == Mode.DOCK_ANCHORED_EXPANDABLE && mDelegate.isDockAnchored();
    }

    private float closedY() {
        float maxExpand = mDelegate.maxExpandPx();
        if (isEffectivelyDockAnchored()) {
            int sourceY = mDelegate.sourceDockScreenY();
            float dockTopInRoot;
            if (sourceY >= 0 && mRoot.getHeight() > 0) {
                mRoot.getLocationOnScreen(mLoc);
                dockTopInRoot = sourceY - mLoc[1];
            } else {
                int lift = BoneBar.gestureLiftFor(mRoot);
                dockTopInRoot =
                        mRoot.getHeight() - (mNavBottomPx + lift) - mTheme.dp(BoneBar.PILL_DP);
            }
            float dockTopInSheet = mDelegate.dockTopInSheetPx();
            return Math.max(
                    mTheme.dp(80), dockTopInRoot - mSheet.getTop() - dockTopInSheet - maxExpand);
        }
        return Math.max(mSheet.getHeight() - maxExpand, mTheme.dp(280)) + mTheme.dp(24);
    }

    private void applyWindowInsets(WindowInsets insets) {
        Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
        Insets cut = insets.getInsets(WindowInsets.Type.displayCutout());
        Insets ime = insets.getInsets(WindowInsets.Type.ime());
        mNavBottomPx = Math.max(sys.bottom, cut.bottom);
        mImeBottomPx = ime.bottom;
        int top = Math.max(sys.top, cut.top) + mTheme.dp(16);
        int sideL = Math.max(sys.left, cut.left);
        int sideR = Math.max(sys.right, cut.right);
        int screenW = mContext.getResources().getDisplayMetrics().widthPixels;

        int targetW;
        int sideMargin = 0;
        if (mMode == Mode.FLOATING_CARD) {
            int maxW = mTheme.dp(420);
            int avail = screenW - sideL - sideR - mTheme.dp(24);
            targetW = avail > maxW ? maxW : ViewGroup.LayoutParams.MATCH_PARENT;
            sideMargin = targetW == maxW ? 0 : mTheme.dp(12);
        } else {
            targetW =
                    screenW > mTheme.dp(BoneTheme.TABLET_BREAKPOINT_DP)
                            ? mTheme.dp(BoneTheme.TABLET_SHEET_WIDTH_DP)
                            : ViewGroup.LayoutParams.MATCH_PARENT;
        }

        int bottomMargin =
                mMode == Mode.FLOATING_CARD
                        ? Math.max(mNavBottomPx, mImeBottomPx) + mTheme.dp(12)
                        : mImeBottomPx;

        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) mSheet.getLayoutParams();
        if (lp.width != targetW
                || lp.topMargin != top
                || lp.bottomMargin != bottomMargin
                || lp.leftMargin != sideMargin) {
            lp.width = targetW;
            lp.topMargin = top;
            lp.bottomMargin = bottomMargin;
            lp.leftMargin = sideMargin;
            lp.rightMargin = sideMargin;
            mSheet.setLayoutParams(lp);
        }

        boolean fullW = targetW == ViewGroup.LayoutParams.MATCH_PARENT;
        mSidePadL = fullW ? mTheme.dp(16) + sideL : mTheme.dp(16);
        mSidePadR = fullW ? mTheme.dp(16) + sideR : mTheme.dp(16);
        mDelegate.onInsetsChanged(mSidePadL, mSidePadR, mNavBottomPx, mImeBottomPx, fullW);
        if (mSheet.getVisibility() == View.VISIBLE) applyPose();
    }

    private void applyPose() {
        float maxExpand = mDelegate.maxExpandPx();
        float restH = Math.max(mSheet.getHeight() - maxExpand, mTheme.dp(280));
        boolean dockAnchored = isEffectivelyDockAnchored();
        DragSheetReducer.Pose pose =
                DragSheetReducer.computePose(
                        mSheetY.position(),
                        maxExpand,
                        closedY(),
                        restH,
                        dockAnchored,
                        mDismissPending);

        mSheet.setTranslationY(pose.translationY);
        mScrim.setAlpha(pose.scrimAlpha);
        if (dockAnchored) {
            mSheetBg.setAlpha(Math.round(255f * pose.cardAlpha));
            mSheet.setElevation(BoneTheme.SHEET_ELEVATION_DP * mTheme.dp * pose.cardAlpha);
            if (mHandleHit != null) mHandleHit.setAlpha(pose.handleAlpha);
        } else {
            mSheetBg.setAlpha(255);
            mSheet.setElevation(
                    (mMode == Mode.FLOATING_CARD ? 16f : BoneTheme.SHEET_ELEVATION_DP) * mTheme.dp);
            if (mHandleHit != null) mHandleHit.setAlpha(1f);
        }
        mDelegate.onPoseChanged(pose, mSheetY.position(), maxExpand);
    }

    private boolean stepSpring(float dtSec) {
        mSheetY.advance(dtSec);
        applyPose();
        if (mDismissPending) {
            float endY = closedY();
            boolean dockAnchored = isEffectivelyDockAnchored();
            if (DragSheetReducer.isDismissComplete(
                    mSheetY.position(), endY, mSheetY.atRest(), dockAnchored, mTheme.dp)) {
                mDismissPending = false;
                Runnable after = mAfterDismiss;
                mAfterDismiss = null;
                if (dockAnchored) {
                    mSheetY.set(endY);
                    applyPose();
                }
                releaseDockHandoff();
                BoneDialogWindow.dismissQuietly(mDialog);
                if (after != null) after.run();
                return false;
            }
        }
        return !mSheetY.atRest();
    }

    private void releaseDockHandoff() {
        if (mDockHandedOff) {
            mDockHandedOff = false;
            mDelegate.onDockHandoff(false);
        }
    }

    /** Full-body vertical drag interceptor synchronized with nested {@link ScrollView} bounds. */
    private final class DragSheetLayout extends LinearLayout {
        private final int mSlop;
        private float mDownX;
        private float mDownY;
        private float mStartSheetY;
        private boolean mDragging;
        private @Nullable VelocityTracker mVelocity;

        DragSheetLayout(Context context) {
            super(context);
            mSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        private boolean canScrollUp() {
            ScrollView sv = mDelegate.activeScrollView();
            return sv != null && sv.canScrollVertically(-1);
        }

        private boolean canScrollDown() {
            ScrollView sv = mDelegate.activeScrollView();
            return sv != null && sv.canScrollVertically(1);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (mDismissing) return true;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    mDragging = false;
                    mArmedDismissHaptic = false;
                    mDownX = ev.getRawX();
                    mDownY = ev.getRawY();
                    mStartSheetY = mSheetY.position();
                    if (mVelocity != null) mVelocity.recycle();
                    mVelocity = VelocityTracker.obtain();
                    mVelocity.addMovement(obtainRaw(ev));
                    break;

                case MotionEvent.ACTION_MOVE: {
                    float dx = ev.getRawX() - mDownX;
                    float dy = ev.getRawY() - mDownY;
                    if (mVelocity != null) mVelocity.addMovement(obtainRaw(ev));
                    if (Math.abs(dy) > mSlop && Math.abs(dy) > Math.abs(dx) * 1.15f) {
                        float maxExpand = mDelegate.maxExpandPx();
                        boolean pullingDownAtTop = dy > 0f && !canScrollUp();
                        boolean pullingUpExpand =
                                dy < 0f && maxExpand > 0f && mSheetY.position() > -maxExpand;
                        boolean pullingUpRubber = dy < 0f && !canScrollDown();
                        if (pullingDownAtTop || pullingUpExpand || pullingUpRubber) {
                            mDragging = true;
                            mSpringDriver.stop();
                            mDownY = ev.getRawY();
                            mStartSheetY = mSheetY.position();
                            return true;
                        }
                    }
                    break;
                }

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    recycleVelocity();
                    break;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (mDismissing) return true;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    mDownY = ev.getRawY();
                    mStartSheetY = mSheetY.position();
                    mArmedDismissHaptic = false;
                    if (mVelocity != null) mVelocity.recycle();
                    mVelocity = VelocityTracker.obtain();
                    mVelocity.addMovement(obtainRaw(ev));
                    return true;

                case MotionEvent.ACTION_MOVE: {
                    float dy = ev.getRawY() - mDownY;
                    if (!mDragging && Math.abs(dy) > mSlop) {
                        mDragging = true;
                        mSpringDriver.stop();
                        mDownY = ev.getRawY();
                        mStartSheetY = mSheetY.position();
                        dy = 0f;
                    }
                    if (mDragging) {
                        if (mVelocity != null) mVelocity.addMovement(obtainRaw(ev));
                        float nextY = mStartSheetY + dy;
                        mSheetY.set(nextY);
                        applyPose();
                        if (mMode == Mode.FLOATING_CARD) {
                            float threshold = Math.max(mSheet.getHeight() * 0.28f, mTheme.dp(88));
                            boolean armed = nextY >= threshold;
                            if (armed != mArmedDismissHaptic) {
                                mArmedDismissHaptic = armed;
                                if (armed) {
                                    BoneHaptics.armed(this);
                                } else {
                                    BoneHaptics.disarmed(this);
                                }
                            }
                        }
                    }
                    return true;
                }

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    float vy = 0f;
                    if (mVelocity != null) {
                        mVelocity.computeCurrentVelocity(1000);
                        vy = mVelocity.getYVelocity();
                        recycleVelocity();
                    }
                    if (mDragging) {
                        mDragging = false;
                        float maxExpand = mDelegate.maxExpandPx();
                        float dismissDist =
                                mMode == Mode.FLOATING_CARD
                                        ? Math.max(mSheet.getHeight() * 0.28f, mTheme.dp(88))
                                        : Math.max(
                                                mTheme.dp(110),
                                                (mSheet.getHeight() - maxExpand) * 0.24f);
                        DragSheetReducer.ReleaseAction action =
                                DragSheetReducer.resolveRelease(
                                        mSheetY.position(),
                                        vy,
                                        maxExpand,
                                        dismissDist,
                                        mTheme.dp,
                                        /* singleMotionDismissFromExpanded= */ true);
                        switch (action) {
                            case DISMISS:
                                dismissWithVelocity(vy);
                                break;
                            case EXPAND:
                                mExpanded = true;
                                mSheetY.to(-maxExpand, vy);
                                mSpringDriver.start();
                                break;
                            case REST:
                                mExpanded = false;
                                mSheetY.to(0f, vy);
                                mSpringDriver.start();
                                break;
                        }
                    }
                    return true;
                }
            }
            return super.onTouchEvent(ev);
        }

        private MotionEvent obtainRaw(MotionEvent ev) {
            MotionEvent copy = MotionEvent.obtain(ev);
            copy.setLocation(ev.getRawX(), ev.getRawY());
            return copy;
        }

        private void recycleVelocity() {
            if (mVelocity != null) {
                mVelocity.recycle();
                mVelocity = null;
            }
        }
    }
}
