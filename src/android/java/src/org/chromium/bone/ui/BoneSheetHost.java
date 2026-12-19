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
import org.chromium.bone.motion.DragSheetReducer;
import org.chromium.bone.motion.Spring1D;
import org.chromium.bone.motion.SpringDriver;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

import java.util.function.Function;

/**
 * Unified spring-driven modal bottom sheet container for Bone.
 *
 * <p>Supports {@link Mode#BOTTOM_DOCKED} (History, Downloads, Settings pickers), {@link
 * Mode#DOCK_ANCHORED_EXPANDABLE} (Control Center live-dock lift + expand), and {@link
 * Mode#FLOATING_CARD} (QR result card).
 */
@NullMarked
public final class BoneSheetHost {
    public enum Mode {
        BOTTOM_DOCKED,
        DOCK_ANCHORED_EXPANDABLE,
        FLOATING_CARD,
    }

    /** Self-contained page mountable standalone in {@link BoneSheetHost} or pushed in {@link BonePageStack}. */
    public interface Page {
        View view();

        @Nullable ScrollView scrollView();

        void setBottomPadding(int bottomPx);

        default void setHorizontalPadding(int leftPx, int rightPx) {}

        default void hideKeyboard() {}

        void destroy();
    }

    /** Lifecycle & layout hooks supplied by the sheet's owner. */
    public interface Delegate {
        default @Nullable ScrollView activeScrollView() {
            return null;
        }

        default int sourceDockScreenY() {
            return -1;
        }

        default int dockTopInSheetPx() {
            return 0;
        }

        default boolean isDockAnchored() {
            return false;
        }

        default float maxExpandPx() {
            return 0f;
        }

        default void onPoseChanged(DragSheetReducer.Pose pose, float sheetY, float maxExpandPx) {}

        default void onInsetsChanged(
                int sidePadL, int sidePadR, int navBottomPx, int imeBottomPx, boolean fullWidth) {}

        default void onDockHandoff(boolean handedOff) {}

        default boolean onBackPressed() {
            return false;
        }

        default void onBeforeDismiss() {}

        default void onDismissed() {}
    }

    /** Presents a {@link Page} inside a standard {@link Mode#BOTTOM_DOCKED} sheet host. */
    public static BoneSheetHost showStandalonePage(
            Context ctx, BoneTheme theme, Function<BoneSheetHost, Page> pageFactory) {
        final Page[] holder = new Page[1];
        BoneSheetHost host =
                new BoneSheetHost(
                        ctx,
                        theme,
                        Mode.BOTTOM_DOCKED,
                        true,
                        null,
                        new Delegate() {
                            @Override
                            public @Nullable ScrollView activeScrollView() {
                                return holder[0] != null ? holder[0].scrollView() : null;
                            }

                            @Override
                            public void onInsetsChanged(
                                    int sideL, int sideR, int navB, int imeB, boolean fullW) {
                                if (holder[0] == null) return;
                                holder[0].setHorizontalPadding(sideL, sideR);
                                holder[0].setBottomPadding((imeB > 0 ? 0 : navB) + theme.dp(20));
                            }

                            @Override
                            public void onBeforeDismiss() {
                                if (holder[0] != null) holder[0].hideKeyboard();
                            }

                            @Override
                            public void onDismissed() {
                                if (holder[0] != null) holder[0].destroy();
                            }
                        });
        holder[0] = pageFactory.apply(host);
        int maxH = Math.round(ctx.getResources().getDisplayMetrics().heightPixels * 0.84f);
        host.sheetContainer().addView(holder[0].view(), BoneUiKit.lp(-1, maxH));
        host.show();
        return host;
    }

    /** Presents a simple content view (e.g. Settings picker) in a bottom-docked spring sheet. */
    public static BoneSheetHost showSimpleSheet(
            Context ctx,
            BoneTheme theme,
            View content,
            @Nullable ScrollView scrollView,
            @Nullable Runnable onDismiss) {
        BoneSheetHost host =
                new BoneSheetHost(
                        ctx,
                        theme,
                        Mode.BOTTOM_DOCKED,
                        true,
                        null,
                        new Delegate() {
                            @Override
                            public @Nullable ScrollView activeScrollView() {
                                return scrollView;
                            }

                            @Override
                            public void onInsetsChanged(
                                    int sideL, int sideR, int navB, int imeB, boolean fullW) {
                                content.setPadding(
                                        sideL, theme.dp(4), sideR, Math.max(navB, imeB) + theme.dp(20));
                            }

                            @Override
                            public void onDismissed() {
                                if (onDismiss != null) onDismiss.run();
                            }
                        });
        host.sheetContainer().addView(content, BoneUiKit.lp(-1, -2));
        host.show();
        return host;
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
            mSheetBg =
                    BoneSurfaces.applyFloatingCard(
                            mSheet, theme, customCardFill != null ? customCardFill : theme.sheetBg);
            mSheet.setBackground(
                    BoneSurfaces.withSubtleTopSheen(
                            mSheetBg, BoneTheme.FLOATING_CARD_RADIUS_DP * theme.dp));
        } else {
            mSheetBg = BoneSurfaces.applyBottomSheet(mSheet, theme);
        }

        if (showDragHandle) {
            boolean expandable = mode == Mode.DOCK_ANCHORED_EXPANDABLE;
            mHandleHit =
                    BoneUiKit.dragHandle(
                            context,
                            theme,
                            expandable ? "Expand or collapse menu" : "Dismiss sheet",
                            expandable ? this::toggleExpanded : () -> dismissAnimated(null));
            LinearLayout.LayoutParams handleLp = BoneUiKit.lp(theme.dp(96), theme.dp(18));
            handleLp.gravity = Gravity.CENTER_HORIZONTAL;
            mSheet.addView(mHandleHit, handleLp);
        } else {
            mHandleHit = null;
        }

        FrameLayout.LayoutParams sheetLp =
                new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        if (mode == Mode.FLOATING_CARD) {
            int margin = theme.dp(12);
            sheetLp.setMargins(margin, 0, margin, margin);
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
                BoneUiKit.createDialog(
                        context,
                        mRoot,
                        theme.dark,
                        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING,
                        () -> {
                            if (!mDelegate.onBackPressed()) dismissAnimated(null);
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

    public boolean isDismissing() {
        return mDismissing;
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

    public void show() {
        // Seed insets synchronously from the host Activity window before first layout so bottom
        // nav padding is exact on frame 0 with zero jump.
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
                                mSheetY.set(closedY());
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

    public void dismissAnimated(@Nullable Runnable afterDismiss) {
        boolean dockAnchored = isEffectivelyDockAnchored();
        float initV =
                dockAnchored
                        ? (afterDismiss != null ? mTheme.dp(1200) : Math.max(mSheetY.velocity(), 0f))
                        : Math.max(mSheetY.velocity(), mTheme.dp(900));
        startDismiss(afterDismiss, initV);
    }

    public void dismissImmediate() {
        mSpringDriver.stop();
        mDismissing = true;
        mDismissPending = false;
        mAfterDismiss = null;
        releaseDockHandoff();
        BoneUiKit.dismissQuietly(mDialog);
    }

    private void startDismiss(@Nullable Runnable afterDismiss, float velocityPx) {
        if (mDismissing) return;
        mDelegate.onBeforeDismiss();
        mDismissing = true;
        mDismissPending = true;
        mAfterDismiss = afterDismiss;
        mSheetY.to(closedY(), velocityPx);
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
                dockTopInRoot =
                        mRoot.getHeight()
                                - (mNavBottomPx + BoneBar.gestureLiftFor(mRoot))
                                - mTheme.dp(BoneBar.PILL_DP);
            }
            return Math.max(
                    mTheme.dp(80),
                    dockTopInRoot - mSheet.getTop() - mDelegate.dockTopInSheetPx() - maxExpand);
        }
        return Math.max(mSheet.getHeight() - maxExpand, mTheme.dp(280)) + mTheme.dp(24);
    }

    private void applyWindowInsets(WindowInsets insets) {
        Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
        Insets cut = insets.getInsets(WindowInsets.Type.displayCutout());
        mNavBottomPx = Math.max(sys.bottom, cut.bottom);
        mImeBottomPx = insets.getInsets(WindowInsets.Type.ime()).bottom;
        int top = Math.max(sys.top, cut.top) + mTheme.dp(16);
        int sideL = Math.max(sys.left, cut.left);
        int sideR = Math.max(sys.right, cut.right);
        int screenW = mContext.getResources().getDisplayMetrics().widthPixels;

        int targetW;
        int sideMargin = 0;
        if (mMode == Mode.FLOATING_CARD) {
            int maxW = mTheme.dp(420);
            targetW = screenW - sideL - sideR - mTheme.dp(24) > maxW ? maxW : -1;
            sideMargin = targetW == maxW ? 0 : mTheme.dp(12);
        } else {
            targetW =
                    screenW > mTheme.dp(BoneTheme.TABLET_BREAKPOINT_DP)
                            ? mTheme.dp(BoneTheme.TABLET_SHEET_WIDTH_DP)
                            : -1;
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
            lp.setMargins(sideMargin, top, sideMargin, bottomMargin);
            mSheet.setLayoutParams(lp);
        }

        boolean fullW = targetW == -1;
        int padL = mTheme.dp(16) + (fullW ? sideL : 0);
        int padR = mTheme.dp(16) + (fullW ? sideR : 0);
        mDelegate.onInsetsChanged(padL, padR, mNavBottomPx, mImeBottomPx, fullW);
        if (mSheet.getVisibility() == View.VISIBLE) applyPose();
    }

    private void applyPose() {
        float maxExpand = mDelegate.maxExpandPx();
        float restH = Math.max(mSheet.getHeight() - maxExpand, mTheme.dp(280));
        boolean dockAnchored = isEffectivelyDockAnchored();
        DragSheetReducer.Pose pose =
                DragSheetReducer.computePose(
                        mSheetY.position(), maxExpand, closedY(), restH, dockAnchored, mDismissPending);

        mSheet.setTranslationY(pose.translationY);
        mScrim.setAlpha(pose.scrimAlpha);
        float cardAlpha = dockAnchored ? pose.cardAlpha : 1f;
        mSheetBg.setAlpha(Math.round(255f * cardAlpha));
        float elevDp = mMode == Mode.FLOATING_CARD ? 16f : BoneTheme.SHEET_ELEVATION_DP;
        mSheet.setElevation(elevDp * mTheme.dp * cardAlpha);
        if (mHandleHit != null) mHandleHit.setAlpha(dockAnchored ? pose.handleAlpha : 1f);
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
                BoneUiKit.dismissQuietly(mDialog);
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
        private float mDownX, mDownY, mStartSheetY;
        private boolean mDragging;
        private @Nullable VelocityTracker mVelocity;

        DragSheetLayout(Context context) {
            super(context);
            mSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        private boolean canScroll(int dir) {
            ScrollView sv = mDelegate.activeScrollView();
            return sv != null && sv.canScrollVertically(dir);
        }

        private void beginTouch(MotionEvent ev) {
            mDragging = false;
            mArmedDismissHaptic = false;
            mDownX = ev.getRawX();
            mDownY = ev.getRawY();
            mStartSheetY = mSheetY.position();
            recycleVelocity();
            mVelocity = VelocityTracker.obtain();
            addRawMovement(ev);
        }

        private void startDrag(MotionEvent ev) {
            mDragging = true;
            mSpringDriver.stop();
            mDownY = ev.getRawY();
            mStartSheetY = mSheetY.position();
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            if (mDismissing) return true;
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    beginTouch(ev);
                    break;
                case MotionEvent.ACTION_MOVE: {
                    float dx = ev.getRawX() - mDownX;
                    float dy = ev.getRawY() - mDownY;
                    addRawMovement(ev);
                    if (Math.abs(dy) > mSlop && Math.abs(dy) > Math.abs(dx) * 1.15f) {
                        float maxExpand = mDelegate.maxExpandPx();
                        if ((dy > 0f && !canScroll(-1))
                                || (dy < 0f && maxExpand > 0f && mSheetY.position() > -maxExpand)
                                || (dy < 0f && !canScroll(1))) {
                            startDrag(ev);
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
                    beginTouch(ev);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dy = ev.getRawY() - mDownY;
                    if (!mDragging && Math.abs(dy) > mSlop) {
                        startDrag(ev);
                        dy = 0f;
                    }
                    if (mDragging) {
                        addRawMovement(ev);
                        float nextY = mStartSheetY + dy;
                        mSheetY.set(nextY);
                        applyPose();
                        if (mMode == Mode.FLOATING_CARD) {
                            float threshold = Math.max(mSheet.getHeight() * 0.28f, mTheme.dp(88));
                            mArmedDismissHaptic =
                                    BoneHaptics.setArmed(this, nextY >= threshold, mArmedDismissHaptic);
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
                        switch (DragSheetReducer.resolveRelease(
                                mSheetY.position(), vy, maxExpand, dismissDist, mTheme.dp, true)) {
                            case DISMISS: {
                                float clampedV =
                                        isEffectivelyDockAnchored()
                                                ? Math.max(0f, Math.min(vy, mTheme.dp(1600)))
                                                : Math.max(vy, mTheme.dp(900));
                                startDismiss(null, clampedV);
                                break;
                            }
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

        private void addRawMovement(MotionEvent ev) {
            if (mVelocity == null) return;
            MotionEvent copy = MotionEvent.obtain(ev);
            copy.setLocation(ev.getRawX(), ev.getRawY());
            mVelocity.addMovement(copy);
            copy.recycle();
        }

        private void recycleVelocity() {
            if (mVelocity != null) {
                mVelocity.recycle();
                mVelocity = null;
            }
        }
    }
}
