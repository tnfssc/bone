// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.shell;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;

import org.chromium.bone.BoneBar;
import org.chromium.bone.motion.Spring1D;
import org.chromium.bone.motion.SpringDriver;
import org.chromium.bone.motion.VelocityEstimator;
import org.chromium.bone.ui.BoneHaptics;
import org.chromium.bone.ui.BoneUiKit;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.chrome.browser.browser_controls.BrowserControlsStateProvider;
import org.chromium.chrome.browser.browser_controls.BrowserControlsStateProvider.ControlsPosition;
import org.chromium.chrome.browser.compositor.CompositorViewHolder;
import org.chromium.chrome.browser.fullscreen.FullscreenManager;
import org.chromium.chrome.browser.fullscreen.FullscreenOptions;
import org.chromium.chrome.browser.layouts.LayoutStateProvider;
import org.chromium.chrome.browser.layouts.LayoutType;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.components.browser_ui.widget.TouchEventObserver;
import org.chromium.components.browser_ui.widget.gesture.SwipeGestureListener;
import org.chromium.components.browser_ui.widget.gesture.SwipeGestureListener.ScrollDirection;
import org.chromium.components.browser_ui.widget.gesture.SwipeGestureListener.SwipeHandler;
import org.chromium.ui.KeyboardVisibilityDelegate;
import org.chromium.ui.base.LocalizationUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Unified floating bottom chrome overlay: owns {@link BoneDockView}, the swipe-up-on-{@code +}
 * Scan QR bubble, and touch arbitration for tab swipes, switcher entry, downward hide, and
 * 2-finger reveal.
 */
@NullMarked
public final class BoneChromeView extends FrameLayout {
    public static final int SECURITY_OK = 0;
    public static final int SECURITY_WARNING = 1;
    public static final int SECURITY_DANGEROUS = 2;

    private static final float HIDE_DRAG_DP = 72f, REVEAL_DRAG_DP = 64f;
    private static final float HIDE_COMMIT = 0.35f, REVEAL_COMMIT = 0.30f;
    private static final float FLING_DP_S = 500f, QR_ARM_DP = 44f;

    private static final int TOUCH_NONE = 0, TOUCH_DOCK_SWIPE = 1, TOUCH_DOCK_PASSIVE = 2;
    private static final int TOUCH_HIDE_DRAG = 3, TOUCH_PLUS_QR = 4;

    public interface Host extends BoneDockView.Listener {
        BoneDockView.TabPreview currentPreview();
        BoneDockView.@Nullable TabPreview adjacentTab(int indexDelta);
        void onScan();
    }

    private final Host mHost;
    private final View mToolbar;
    private final BrowserControlsStateProvider mBrowserControls;
    private final FullscreenManager mFullscreen;
    private final LayoutStateProvider mLayouts;
    private final float mDp;
    private final int mTouchSlop;
    private final BoneDockView mDock;
    private final BoneUiKit.QrBubble mQrBubble;
    private final @Nullable SwipeGestureListener mDockGestures;
    private final @Nullable MultiFingerRevealWatch mRevealWatch;
    private final List<Runnable> mCleanups = new ArrayList<>();

    private final Spring1D mCollapse = new Spring1D(0f);
    private final Spring1D mSearchHide = new Spring1D(0f);
    private final Spring1D mQrPop = new Spring1D(0f);
    private final SpringDriver mSpringDriver;
    private final VelocityEstimator.Ema mDragVelocity = new VelocityEstimator.Ema();
    private final ShellStateReducer.ToolbarSwipeShadow mSwipeShadow =
            new ShellStateReducer.ToolbarSwipeShadow();
    private final int[] mLoc = new int[2];

    private boolean mSearchActive, mControlCenterOpen, mManuallyHidden, mLoading;
    private float mSwitcherProgress, mSwitcherCardBottomDeltaY, mSwitcherFollowX;
    private float mSwitcherCardScale = 1f, mScrollCollapse, mHideDragProgress = -1f;
    private float mLoadTarget, mLoadProgress, mLoadAlpha;
    private int mLastBottomMargin = -1, mLastLeftMargin = -1, mLastRightMargin = -1;

    private int mTouchMode = TOUCH_NONE;
    private @Nullable MotionEvent mDownCopy;
    private boolean mTrackingDockDown, mTrackingPlusDown, mHideArmedHaptic, mQrArmed;
    private float mDragDownX, mDragDownY;
    private long mDragLastTime;
    private BoneDockView.@Nullable TabPreview mTabSwipeIncoming;

    private BoneChromeView(
            Context ctx,
            Host host,
            View toolbar,
            BrowserControlsStateProvider browserControls,
            FullscreenManager fullscreen,
            LayoutStateProvider layouts,
            @Nullable CompositorViewHolder page,
            @Nullable SwipeHandler swipeHandler) {
        super(ctx);
        mHost = host;
        mToolbar = toolbar;
        mBrowserControls = browserControls;
        mFullscreen = fullscreen;
        mLayouts = layouts;
        mDp = ctx.getResources().getDisplayMetrics().density;
        mTouchSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        setClipChildren(false);
        setClipToPadding(false);

        int side = Math.round(12 * mDp);
        mDock = new BoneDockView(ctx, host);
        FrameLayout.LayoutParams dockLp =
                new FrameLayout.LayoutParams(-1, Math.round(BoneBar.PILL_DP * mDp), Gravity.BOTTOM);
        dockLp.setMargins(side, 0, side, 0);
        addView(mDock, dockLp);

        mQrBubble = new BoneUiKit.QrBubble(ctx, mDp);
        FrameLayout.LayoutParams qrLp =
                new FrameLayout.LayoutParams(-2, Math.round(46 * mDp), Gravity.BOTTOM | Gravity.END);
        qrLp.setMarginEnd(side);
        qrLp.bottomMargin = Math.round(78 * mDp);
        addView(mQrBubble.view, qrLp);

        mSpringDriver = new SpringDriver(this, this::onAnimationFrame);
        mDockGestures =
                swipeHandler == null
                        ? null
                        : new SwipeGestureListener(ctx, wrapDockSwipeHandler(swipeHandler)) {
                            @Override public boolean onDown(MotionEvent e) { return true; }
                        };
        mRevealWatch = page != null ? new MultiFingerRevealWatch(ctx, page) : null;
    }

    public static @Nullable BoneChromeView attach(
            Host host,
            View toolbar,
            View controls,
            BrowserControlsStateProvider browserControls,
            FullscreenManager fullscreen,
            LayoutStateProvider layouts,
            @Nullable CompositorViewHolder page,
            @Nullable SwipeHandler swipeHandler) {
        if (!(controls.getParent() instanceof ViewGroup parent)) return null;
        BoneChromeView view =
                new BoneChromeView(
                        toolbar.getContext(), host, toolbar, browserControls, fullscreen, layouts, page, swipeHandler);
        parent.addView(view, parent.indexOfChild(controls) + 1, new ViewGroup.LayoutParams(-1, -1));
        view.observe();
        return view;
    }

    private void observe() {
        BrowserControlsStateProvider.Observer controlsObs =
                new BrowserControlsStateProvider.Observer() {
                    @Override
                    public void onControlsOffsetChanged(
                            int t, int tm, boolean tmc, int b, int bm, boolean bmc, boolean rf, boolean vf) {
                        update();
                    }

                    @Override public void onBottomControlsHeightChanged(int h, int mh) { update(); }
                    @Override public void onControlsPositionChanged(@ControlsPosition int p) { update(); }
                };
        mBrowserControls.addObserver(controlsObs);
        mCleanups.add(() -> mBrowserControls.removeObserver(controlsObs));

        LayoutStateProvider.LayoutStateObserver layoutObs =
                new LayoutStateProvider.LayoutStateObserver() {
                    @Override
                    public void onStartedShowing(@LayoutType int type) {
                        if (type == LayoutType.BONE_SWITCHER
                                || (type == LayoutType.BROWSING && mSwipeShadow.animating)) {
                            clearTabSwipe();
                        }
                        update();
                    }

                    @Override
                    public void onFinishedShowing(@LayoutType int type) {
                        if (type == LayoutType.BROWSING && mSwipeShadow.animating) clearTabSwipe();
                        update();
                    }
                };
        mLayouts.addObserver(layoutObs);
        mCleanups.add(() -> mLayouts.removeObserver(layoutObs));

        FullscreenManager.Observer fsObs =
                new FullscreenManager.Observer() {
                    @Override public void onEnterFullscreen(Tab tab, FullscreenOptions opt) { update(); }
                    @Override public void onExitFullscreen(Tab tab) { update(); }
                };
        mFullscreen.addObserver(fsObs);
        mCleanups.add(() -> mFullscreen.removeObserver(fsObs));

        KeyboardVisibilityDelegate.KeyboardVisibilityListener kbObs =
                new KeyboardVisibilityDelegate.KeyboardVisibilityListener() {
                    @Override
                    public void keyboardObscuringChanged(boolean obscuring) {
                        update();
                    }
                };
        KeyboardVisibilityDelegate.getInstance().addKeyboardVisibilityListener(kbObs);
        mCleanups.add(() -> KeyboardVisibilityDelegate.getInstance().removeKeyboardVisibilityListener(kbObs));

        addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, or, ob) -> {
                    updateDockMargins();
                    update();
                });
        update();
    }

    public BoneDockView dock() { return mDock; }
    public void refreshAccent() { mDock.refreshAccent(); applyDockState(); }
    public void setNavState(int state, boolean enabled) { mDock.setNavState(state, enabled); }
    public void setTabCount(int count) { mDock.setTabCount(count); }
    public void setThemeColors(int pillColor, boolean incognito) { mDock.setThemeColors(pillColor, incognito); }
    public void onDockLongPressTriggered() { cancelTracking(); }
    public Rect pillRectOnScreen() { return mDock.glassPillRectOnScreen(); }

    public void clearTabSwipe() {
        if (!mSwipeShadow.active && !mSwipeShadow.animating && mTabSwipeIncoming == null) return;
        mSwipeShadow.clear();
        mTabSwipeIncoming = null;
        mDock.setSwipePreview(0f, null);
    }

    private SwipeHandler wrapDockSwipeHandler(SwipeHandler upstream) {
        return new SwipeHandler() {
            @Override
            public boolean isSwipeEnabled(@ScrollDirection int dir, MotionEvent ev) {
                return upstream.isSwipeEnabled(dir, ev);
            }

            @Override
            public void onSwipeStarted(@ScrollDirection int dir, MotionEvent e) {
                if (dir == ScrollDirection.UP || mSwipeShadow.animating) clearTabSwipe();
                int active = mLayouts.getActiveLayoutType();
                boolean startTabSwipe =
                        (dir == ScrollDirection.LEFT || dir == ScrollDirection.RIGHT)
                                && (active == LayoutType.BROWSING || active == LayoutType.TOOLBAR_SWIPE)
                                && mSwitcherProgress <= 0.01f;
                upstream.onSwipeStarted(dir, e);
                if (startTabSwipe) {
                    boolean fromLeft = dir == ScrollDirection.RIGHT;
                    int delta = (LocalizationUtils.isLayoutRtl() ^ fromLeft) ? -1 : 1;
                    mSwipeShadow.start(fromLeft);
                    mTabSwipeIncoming = mHost.adjacentTab(delta);
                    mDock.setSwipePreview(0f, mTabSwipeIncoming);
                }
            }

            @Override
            public void onSwipeUpdated(MotionEvent e, float tx, float ty, float dx, float dy) {
                upstream.onSwipeUpdated(e, tx, ty, dx, dy);
                if (mSwipeShadow.active && !mSwipeShadow.animating) {
                    mDock.setSwipePreview(mSwipeShadow.updateOffset(tx, getWidth()), mTabSwipeIncoming);
                }
            }

            @Override
            public void onFling(@ScrollDirection int dir, MotionEvent e, float tx, float ty, float vx, float vy) {
                upstream.onFling(dir, e, tx, ty, vx, vy);
                if (mSwipeShadow.active && !mSwipeShadow.animating) {
                    mDock.setSwipePreview(mSwipeShadow.applyFlingKick(tx, vx, getWidth()), mTabSwipeIncoming);
                }
            }

            @Override
            public void onSwipeFinished() {
                upstream.onSwipeFinished();
                if (mSwipeShadow.active && !mSwipeShadow.animating) {
                    mSwipeShadow.finish(
                            getWidth(), mDp, mTabSwipeIncoming != null, SystemClock.uptimeMillis());
                    mSpringDriver.start();
                }
            }
        };
    }

    public void setLoadProgress(boolean loading, float progress) {
        float c = Math.max(0f, Math.min(1f, progress));
        if (loading) {
            if (!mLoading) {
                mLoading = true;
                mLoadProgress = Math.max(0.08f, c);
                mLoadTarget = Math.max(0.10f, c);
            } else {
                mLoadTarget = Math.max(mLoadTarget, Math.max(0.10f, c));
            }
            mSpringDriver.start();
        } else if (mLoading) {
            mLoading = false;
            mLoadTarget = c >= 0.9f ? 1f : mLoadTarget;
            mSpringDriver.start();
        } else if (c == 0f) {
            mLoadTarget = mLoadProgress = mLoadAlpha = 0f;
            mDock.setLoadProgress(0f, 0f);
        }
    }

    public void setScrollCollapsed(boolean collapsed) {
        float target = collapsed ? 1f : 0f;
        if (mSearchActive || mSwitcherProgress > 0.01f
                || mLayouts.getActiveLayoutType() == LayoutType.BONE_SWITCHER
                || mScrollCollapse == target) {
            return;
        }
        mScrollCollapse = target;
        update();
    }

    public void resetScrollCollapse() {
        if (mScrollCollapse != 0f) {
            mScrollCollapse = 0f;
            update();
        }
    }

    public void clearManualHide() {
        if (mManuallyHidden || mHideDragProgress >= 0f || mScrollCollapse != 0f) {
            mManuallyHidden = false;
            mHideDragProgress = -1f;
            mScrollCollapse = 0f;
            update();
        }
    }

    public void setManuallyHidden(boolean hidden) {
        mHideDragProgress = -1f;
        mManuallyHidden = hidden;
        if (!hidden) mScrollCollapse = 0f;
        update();
    }

    public void setSwitcherMotion(float sw, float cardBottomDeltaY, float cardScale, float followX) {
        float clamped = Math.max(0f, Math.min(1f, sw));
        if (Math.abs(clamped - mSwitcherProgress) < 0.002f
                && Math.abs(cardBottomDeltaY - mSwitcherCardBottomDeltaY) < 0.5f
                && Math.abs(cardScale - mSwitcherCardScale) < 0.001f
                && Math.abs(followX - mSwitcherFollowX) < 0.5f) {
            return;
        }
        boolean crossed = (mSwitcherProgress <= 0.01f) != (clamped <= 0.01f) || clamped == 0f;
        mSwitcherProgress = clamped;
        mSwitcherCardBottomDeltaY = cardBottomDeltaY;
        mSwitcherCardScale = cardScale;
        mSwitcherFollowX = followX;
        if (crossed) update();
        else applyDockState();
    }

    public void setSwitcherDomainSlide(float progress, BoneDockView.@Nullable TabPreview incoming) {
        if (!mSwipeShadow.active && !mSwipeShadow.animating) mDock.setSwipePreview(progress, incoming);
    }

    public void clearSwitcherDomainSlide() {
        if (!mSwipeShadow.active && !mSwipeShadow.animating) mDock.setSwipePreview(0f, null);
    }

    public void setControlCenterOpen(boolean open) {
        if (mControlCenterOpen == open) return;
        mControlCenterOpen = open;
        if (open) cancelTracking();
        applyDockState();
    }

    public void setSearchActive(boolean active) {
        if (mSearchActive == active) return;
        mSearchActive = active;
        if (active) {
            mManuallyHidden = false;
            mHideDragProgress = -1f;
            mSearchHide.set(1f);
            cancelActiveGestures();
            if (mRevealWatch != null) mRevealWatch.cancelAndDetach();
        } else {
            mSearchHide.to(0f);
        }
        update();
    }

    public void setSearchProgressImmediate(float progress) {
        mSearchHide.set(Math.max(0f, Math.min(1f, progress)));
        applyDockState();
    }

    public void update() {
        updateDockMargins();
        if (!mSearchActive) mDock.setDomainState(mHost.currentPreview());
        mCollapse.to(collapsedFraction());
        applyDockState();
        syncRevealWatch();
        mSpringDriver.start();
    }

    private boolean shouldWatchMultiFingerReveal() {
        return mManuallyHidden
                && !mSearchActive
                && !mFullscreen.getPersistentFullscreenMode()
                && mSwitcherProgress <= 0.01f
                && mLayouts.getActiveLayoutType() == LayoutType.BROWSING;
    }

    private void syncRevealWatch() {
        if (mRevealWatch == null) return;
        if (shouldWatchMultiFingerReveal() || mRevealWatch.mClaimed) mRevealWatch.attach();
        else mRevealWatch.detach();
    }

    private void updateDockMargins() {
        BoneBar.DockInsets di = BoneBar.dockInsets(this);
        int side = Math.round(12 * mDp);
        int bottom = di.totalBottom(), left = side + di.sideLeft, right = side + di.sideRight;
        if (bottom == mLastBottomMargin && left == mLastLeftMargin && right == mLastRightMargin) return;
        mLastBottomMargin = bottom;
        mLastLeftMargin = left;
        mLastRightMargin = right;
        applyFrameMargins(mDock, left, right, bottom);
        if (mQrBubble.view.getLayoutParams() instanceof FrameLayout.LayoutParams qlp) {
            qlp.bottomMargin = bottom + Math.round((BoneBar.PILL_DP + 14f) * mDp);
            qlp.setMarginEnd(LocalizationUtils.isLayoutRtl() ? left : right);
            if (isInLayout()) post(() -> mQrBubble.view.setLayoutParams(qlp));
            else mQrBubble.view.setLayoutParams(qlp);
        }
    }

    private void applyFrameMargins(View v, int left, int right, int bottom) {
        if (!(v.getLayoutParams() instanceof FrameLayout.LayoutParams lp)) return;
        lp.leftMargin = left;
        lp.rightMargin = right;
        lp.bottomMargin = bottom;
        if (isInLayout()) post(() -> v.setLayoutParams(lp));
        else v.setLayoutParams(lp);
    }

    private float collapsedFraction() {
        if (mSwitcherProgress > 0.01f || mLayouts.getActiveLayoutType() == LayoutType.BONE_SWITCHER) {
            return 0f;
        }
        if (mHideDragProgress >= 0f) return mHideDragProgress;
        if (mManuallyHidden) return 1f;
        int range = mBrowserControls.getBottomControlsHeight() - mBrowserControls.getBottomControlsMinHeight();
        float controlsFrac =
                range > 0 ? Math.max(0f, Math.min(1f, mBrowserControls.getBottomControlOffset() / (float) range)) : 0f;
        return Math.max(mScrollCollapse, controlsFrac);
    }

    private boolean shouldShowDock() {
        return !mControlCenterOpen
                && mBrowserControls.getControlsPosition() == ControlsPosition.BOTTOM
                && !mFullscreen.getPersistentFullscreenMode()
                && !(!mSearchActive && KeyboardVisibilityDelegate.getInstance().isKeyboardObscuring(this));
    }

    private void applyDockState() {
        boolean show = shouldShowDock();
        BoneBar.DockInsets di = BoneBar.dockInsets(this);
        int dockBottomMargin = mLastBottomMargin >= 0 ? mLastBottomMargin : di.totalBottom();
        float dockTravel = Math.round(BoneBar.PILL_DP * mDp) + Math.max(0, mLastBottomMargin) + 16 * mDp;
        ShellStateReducer.DockPose pose =
                ShellStateReducer.computeDockPose(
                        show, mSearchHide.position(), mCollapse.position(), mSwitcherProgress,
                        mSwitcherCardBottomDeltaY, mSwitcherCardScale, mSwitcherFollowX,
                        dockBottomMargin, dockTravel, mDp);

        mDock.setAlpha(pose.alpha);
        mDock.setVisibility(pose.visible ? View.VISIBLE : View.INVISIBLE);
        if (mSwitcherProgress > 0.001f && mDock.getWidth() > 0 && mDock.getHeight() > 0) {
            mDock.setPivotX(mDock.getWidth() * 0.5f);
            mDock.setPivotY(mDock.getHeight());
        }
        mDock.setScaleX(pose.scale);
        mDock.setScaleY(pose.scale);
        mDock.setTranslationX(pose.translationX);
        mDock.setTranslationY(pose.translationY);

        mQrBubble.render(mQrPop.position(), mQrArmed, mDock.isIncognito());

        int windowBottom = getRootView().getHeight();
        getLocationInWindow(mLoc);
        int parentLift = windowBottom > 0 ? Math.max(0, windowBottom - (mLoc[1] + getHeight())) : 0;
        int barClearance = parentLift + dockBottomMargin + Math.round(BoneBar.PILL_DP * mDp);
        if (mDock.getHeight() > 0 && mSwitcherProgress <= 0.002f && Math.abs(mDock.getTranslationY()) < 1f) {
            mDock.getLocationInWindow(mLoc);
            if (mLoc[1] > 0 && windowBottom > mLoc[1]) {
                barClearance = Math.max(barClearance, windowBottom - mLoc[1]);
            }
        }
        boolean inSwitcher =
                mSwitcherProgress > ShellStateReducer.TOAST_SWITCHER_THRESHOLD_SW
                        || mLayouts.getActiveLayoutType() == LayoutType.BONE_SWITCHER;
        int clearance =
                inSwitcher
                        ? barClearance
                        : (!show || mSearchHide.position() > 0.5f)
                                ? parentLift + di.navBottom
                                : (mCollapse.position() > 0.5f
                                        ? parentLift + di.totalBottom()
                                        : barClearance);
        BoneBar.setToastClearance(mToolbar, clearance);
    }

    private boolean onAnimationFrame(float dt) {
        mCollapse.advance(dt);
        mSearchHide.advance(dt);
        mQrPop.advance(dt);

        boolean progressAnimating = false;
        if (mLoading) {
            mLoadAlpha = Math.min(1f, mLoadAlpha + dt * 7f);
            mLoadProgress += (mLoadTarget - mLoadProgress) * Math.min(1f, dt * 8f);
            progressAnimating = true;
        } else if (mLoadAlpha > 0.005f) {
            mLoadProgress += (mLoadTarget - mLoadProgress) * Math.min(1f, dt * 14f);
            mLoadAlpha = Math.max(0f, mLoadAlpha - dt * 4.2f);
            if (mLoadAlpha <= 0.005f) mLoadAlpha = mLoadProgress = mLoadTarget = 0f;
            else progressAnimating = true;
        }
        if (mSwipeShadow.animating) {
            float p = mSwipeShadow.stepAnimation(SystemClock.uptimeMillis());
            if (!mSwipeShadow.animating) {
                mTabSwipeIncoming = null;
                mDock.setSwipePreview(0f, null);
            } else {
                mDock.setSwipePreview(p, mTabSwipeIncoming);
            }
        }
        mDock.setLoadProgress(mLoadProgress, mLoadAlpha);
        applyDockState();
        return progressAnimating
                || mSwipeShadow.animating
                || !mCollapse.atRest()
                || !mSearchHide.atRest()
                || !mQrPop.atRest();
    }

    // ---------------------------------------------------------------------------------------
    // Unified touch / gesture routing.

    private boolean dockTouchesBlocked() {
        return mSearchActive
                || mSearchHide.position() > 0.2f
                || mSwitcherProgress > ShellStateReducer.DOCK_TOUCH_PASSTHROUGH_SW;
    }

    private boolean isInDockZone(float y) {
        return mDock.getVisibility() == View.VISIBLE
                && mDock.getAlpha() >= 0.4f
                && y >= mDock.getTop() + Math.max(0f, mDock.getTranslationY()) - BoneBar.ROW_TOP_DP * mDp;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                && mTouchMode == TOUCH_NONE
                && dockTouchesBlocked()) {
            return false;
        }
        return super.dispatchTouchEvent(event);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        if (dockTouchesBlocked()) return false;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            cancelTracking();
            float x = event.getX(), y = event.getY();
            if (mDock.isPointOnPlusInParent(x, y)) {
                mTrackingPlusDown = true;
                mDownCopy = MotionEvent.obtain(event);
                beginDragMetrics(x, y, event.getEventTime());
            } else if (isInDockZone(y)) {
                mTrackingDockDown = true;
                mDownCopy = MotionEvent.obtain(event);
                beginDragMetrics(x, y, event.getEventTime());
            }
            return false;
        }
        if (action == MotionEvent.ACTION_MOVE && (mTrackingPlusDown || mTrackingDockDown) && mDownCopy != null) {
            updateDragVelocity(event.getY(), event.getEventTime());
            float dx = event.getX() - mDownCopy.getX(), dy = event.getY() - mDownCopy.getY();
            float slop = mTouchSlop * 0.65f;
            if (dx * dx + dy * dy > slop * slop) {
                boolean wasPlus = mTrackingPlusDown;
                mTrackingPlusDown = mTrackingDockDown = false;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                claimDragGesture(event, dx, dy, wasPlus);
                return true;
            }
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) cancelTracking();
        return false;
    }

    private void claimDragGesture(MotionEvent event, float dx, float dy, boolean allowPlusQr) {
        if (allowPlusQr && dy < 0f && -dy >= Math.abs(dx) * 0.9f) {
            clearTabSwipe();
            mTouchMode = TOUCH_PLUS_QR;
            mQrArmed = false;
            mQrPop.set(0.18f);
            BoneHaptics.tick(this);
            updateQrDrag(event.getX(), event.getY());
            return;
        }
        if (canManualHideNow() && dy > 0f && dy >= Math.abs(dx) * 1.15f) {
            clearTabSwipe();
            mTouchMode = TOUCH_HIDE_DRAG;
            mHideArmedHaptic = false;
            updateHideDrag(event.getY());
            return;
        }
        mTouchMode = TOUCH_DOCK_SWIPE;
        if (mDownCopy != null && mDockGestures != null) {
            mDockGestures.onTouchEvent(mDownCopy);
            mDockGestures.onTouchEvent(event);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (mSearchActive || mSearchHide.position() > 0.2f
                || (mSwitcherProgress > ShellStateReducer.DOCK_TOUCH_PASSTHROUGH_SW
                        && mTouchMode == TOUCH_NONE)) {
            return false;
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (mTrackingPlusDown) {
                mTouchMode = TOUCH_DOCK_PASSIVE;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
            if (isInDockZone(event.getY())) {
                mTouchMode = TOUCH_DOCK_PASSIVE;
                if (mDownCopy != null) mDownCopy.recycle();
                mDownCopy = MotionEvent.obtain(event);
                beginDragMetrics(event.getX(), event.getY(), event.getEventTime());
                if (mDockGestures != null) mDockGestures.onTouchEvent(event);
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
            return false;
        }
        if (mTouchMode == TOUCH_DOCK_PASSIVE && mTrackingPlusDown) {
            if (action == MotionEvent.ACTION_MOVE) {
                updateDragVelocity(event.getY(), event.getEventTime());
                float dx = event.getX() - mDragDownX, dy = event.getY() - mDragDownY;
                if (dx * dx + dy * dy > mTouchSlop * mTouchSlop) {
                    mTrackingPlusDown = false;
                    claimDragGesture(event, dx, dy, true);
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                cancelTracking();
            }
            return true;
        }
        if (mTouchMode == TOUCH_PLUS_QR) {
            if (action == MotionEvent.ACTION_MOVE) {
                updateDragVelocity(event.getY(), event.getEventTime());
                updateQrDrag(event.getX(), event.getY());
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                boolean flick =
                        event.getEventTime() - mDragLastTime <= 80
                                && mDragVelocity.velocity() < -360f * mDp
                                && isInQrHorizontalZone(event.getX());
                boolean launch = action == MotionEvent.ACTION_UP && (mQrArmed || (mQrPop.position() > 0.65f && flick));
                mQrArmed = false;
                mQrPop.to(0f);
                mSpringDriver.start();
                cancelTracking();
                if (launch) {
                    BoneHaptics.tick(this);
                    mHost.onScan();
                }
            }
            return true;
        }
        if (mTouchMode == TOUCH_HIDE_DRAG) {
            if (action == MotionEvent.ACTION_MOVE) {
                updateDragVelocity(event.getY(), event.getEventTime());
                updateHideDrag(event.getY());
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                finishHideDrag(action == MotionEvent.ACTION_UP, event.getEventTime());
                cancelTracking();
            }
            return true;
        }
        if (mTouchMode == TOUCH_DOCK_SWIPE || mTouchMode == TOUCH_DOCK_PASSIVE) {
            if (mTouchMode == TOUCH_DOCK_PASSIVE && action == MotionEvent.ACTION_MOVE) {
                updateDragVelocity(event.getY(), event.getEventTime());
                float dx = event.getX() - mDragDownX, dy = event.getY() - mDragDownY;
                if (canManualHideNow() && dx * dx + dy * dy > mTouchSlop * mTouchSlop
                        && dy > 0 && dy >= Math.abs(dx) * 1.15f) {
                    cancelDockGestureListener();
                    mTouchMode = TOUCH_HIDE_DRAG;
                    mHideArmedHaptic = false;
                    updateHideDrag(event.getY());
                    return true;
                }
            }
            if (mDockGestures != null) mDockGestures.onTouchEvent(event);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) cancelTracking();
            return true;
        }
        return false;
    }

    private boolean isInQrHorizontalZone(float x) {
        return LocalizationUtils.isLayoutRtl() ? x <= 190f * mDp : x >= getWidth() - 190f * mDp;
    }

    private void updateQrDrag(float x, float y) {
        float upPx = mDragDownY - y;
        mQrPop.set(Math.max(0f, Math.min(1.15f, 0.18f + upPx / (58f * mDp))));
        mQrArmed = BoneHaptics.setArmed(this, upPx >= QR_ARM_DP * mDp && isInQrHorizontalZone(x), mQrArmed);
        applyDockState();
    }

    private boolean canManualHideNow() {
        return !mSearchActive
                && mSwitcherProgress <= 0.01f
                && mLayouts.getActiveLayoutType() == LayoutType.BROWSING;
    }

    private void beginDragMetrics(float x, float y, long t) {
        mDragDownX = x;
        mDragDownY = y;
        mDragLastTime = t;
        mDragVelocity.reset(y, t);
        mHideArmedHaptic = false;
    }

    private void updateDragVelocity(float y, long t) {
        mDragVelocity.addSample(y, t);
        mDragLastTime = t;
    }

    private void updateHideDrag(float y) {
        float p = Math.max(0f, Math.min(1f, (y - mDragDownY) / (HIDE_DRAG_DP * mDp)));
        mHideDragProgress = p;
        mHideArmedHaptic = BoneHaptics.setArmed(this, p >= HIDE_COMMIT, mHideArmedHaptic);
        mCollapse.set(p);
        applyDockState();
    }

    private void finishHideDrag(boolean allowCommit, long t) {
        boolean flick = t - mDragLastTime <= 80 && mDragVelocity.velocity() >= FLING_DP_S * mDp;
        boolean commit = allowCommit && (Math.max(0f, mHideDragProgress) >= HIDE_COMMIT || flick);
        if (commit && !mHideArmedHaptic) BoneHaptics.tick(this);
        mHideArmedHaptic = false;
        mHideDragProgress = -1f;
        if (commit) setManuallyHidden(true);
        else update();
    }

    private void cancelDockGestureListener() {
        if (mDockGestures == null) return;
        long now = SystemClock.uptimeMillis();
        MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0);
        mDockGestures.onTouchEvent(cancel);
        cancel.recycle();
    }

    private void cancelActiveGestures() {
        int mode = mTouchMode;
        cancelTracking();
        clearTabSwipe();
        mQrArmed = false;
        mQrPop.set(0f);
        if (mHideDragProgress >= 0f) {
            mHideDragProgress = -1f;
            update();
        }
        if (mode == TOUCH_DOCK_SWIPE || mode == TOUCH_DOCK_PASSIVE) cancelDockGestureListener();
    }

    private void cancelTracking() {
        mTouchMode = TOUCH_NONE;
        mTrackingDockDown = mTrackingPlusDown = mHideArmedHaptic = false;
        if (mDownCopy != null) {
            mDownCopy.recycle();
            mDownCopy = null;
        }
    }

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        update();
        return super.onApplyWindowInsets(insets);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        mSpringDriver.stop();
        cancelActiveGestures();
        for (Runnable r : mCleanups) r.run();
        mCleanups.clear();
        if (mRevealWatch != null) mRevealWatch.cancelAndDetach();
    }

    /** Multi-finger upward swipe reveal while bar is manually hidden (InputVizard compatible). */
    private final class MultiFingerRevealWatch implements TouchEventObserver {
        private final CompositorViewHolder mPage;
        private final int mSlop;
        private boolean mAttached, mTracking, mClaimed, mResolved, mSendingCancel, mArmedHaptic;
        private int mTrackedCount;
        private float mStartAvgX, mStartAvgY, mStartSpread, mStartY0, mStartY1, mLastDrag;
        private final VelocityEstimator.Ema mVelocityY = new VelocityEstimator.Ema();
        private long mLastTime;

        MultiFingerRevealWatch(Context ctx, CompositorViewHolder page) {
            mPage = page;
            mSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        }

        void attach() {
            if (mAttached) return;
            mAttached = true;
            mPage.addTouchEventObserver(this);
        }

        void detach() {
            if (!mAttached) return;
            mAttached = false;
            reset();
            mPage.removeTouchEventObserver(this);
        }

        void cancelAndDetach() {
            if (mClaimed && !mResolved) {
                mResolved = true;
                mHideDragProgress = -1f;
                update();
            }
            detach();
        }

        private void reset() {
            mTracking = mClaimed = mResolved = mArmedHaptic = false;
            mTrackedCount = 0;
            mVelocityY.reset(0f, 0L);
            mLastDrag = 0f;
        }

        private void anchor(MotionEvent e) {
            mTracking = true;
            mTrackedCount = e.getPointerCount();
            mStartAvgX = avg(e, true);
            mStartAvgY = avg(e, false);
            mStartSpread = (float) Math.hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0));
            mStartY0 = e.getY(0);
            mStartY1 = e.getY(1);
            mLastTime = e.getEventTime();
            mVelocityY.reset(mStartAvgY, mLastTime);
            mLastDrag = 0f;
        }

        @Override public boolean mayInterceptTouchSequenceInWebContents() { return true; }
        @Override public boolean onInterceptTouchEvent(MotionEvent e) { return mClaimed; }
        @Override public boolean onTouchEvent(MotionEvent e) { return mClaimed; }

        @Override
        public boolean dispatchTouchEvent(MotionEvent e) {
            if (mSendingCancel) return false;
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                reset();
                return false;
            }
            if (action == MotionEvent.ACTION_POINTER_DOWN) {
                if (mClaimed) return true;
                if (e.getPointerCount() >= 2 && shouldWatchMultiFingerReveal()) anchor(e);
                return false;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                if (mClaimed) {
                    if (!mResolved && e.getPointerCount() >= 2) updateRevealMove(e);
                    return true;
                }
                if (mTracking && e.getPointerCount() >= 2) {
                    if (e.getPointerCount() != mTrackedCount) {
                        anchor(e);
                        return false;
                    }
                    float curX = avg(e, true), curY = avg(e, false);
                    if (e.getEventTime() > mLastTime) mLastTime = e.getEventTime();
                    mVelocityY.addSample(curY, e.getEventTime());
                    float dx = curX - mStartAvgX, dy = curY - mStartAvgY;
                    if (Math.abs(dx) > mSlop * 2f || dy > mSlop * 2f) {
                        mTracking = false;
                        return false;
                    }
                    if (e.getPointerCount() == 2) {
                        float ds =
                                Math.abs((float) Math.hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0)) - mStartSpread);
                        if (ds > mSlop * 1.4f && ds > Math.abs(dy) * 0.45f) {
                            mTracking = false;
                            return false;
                        }
                        if (-dy > mSlop && -dy >= Math.abs(dx) * 0.9f
                                && (e.getY(0) - mStartY0) < -mSlop * 0.45f
                                && (e.getY(1) - mStartY1) < -mSlop * 0.45f
                                && ds <= Math.abs(dy) * 0.45f) {
                            claim(e);
                            return true;
                        }
                    } else if (-dy > mSlop && -dy >= Math.abs(dx) * 0.9f) {
                        claim(e);
                        return true;
                    }
                }
                return false;
            }
            if (action == MotionEvent.ACTION_POINTER_UP) {
                if (mClaimed) {
                    if (!mResolved && e.getPointerCount() - 1 < 2) resolveReveal(true);
                    return true;
                }
                if (mTracking && e.getPointerCount() - 1 < 2) mTracking = false;
                return false;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (mClaimed) {
                    if (!mResolved) resolveReveal(action == MotionEvent.ACTION_UP);
                    reset();
                    syncRevealWatch();
                    return true;
                }
                reset();
                return false;
            }
            return mClaimed;
        }

        private void claim(MotionEvent e) {
            mClaimed = true;
            mResolved = mArmedHaptic = false;
            MotionEvent cancel = MotionEvent.obtain(e);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            mSendingCancel = true;
            try {
                mPage.dispatchTouchEvent(cancel);
            } finally {
                mSendingCancel = false;
                cancel.recycle();
            }
            updateRevealMove(e);
        }

        private void updateRevealMove(MotionEvent e) {
            float curY = avg(e, false);
            if (e.getEventTime() > mLastTime) mLastTime = e.getEventTime();
            mVelocityY.addSample(curY, e.getEventTime());
            mLastDrag = Math.max(0f, Math.min(1f, (mStartAvgY - curY) / (REVEAL_DRAG_DP * mDp)));
            mArmedHaptic = BoneHaptics.setArmed(BoneChromeView.this, mLastDrag >= REVEAL_COMMIT, mArmedHaptic);
            mHideDragProgress = 1f - mLastDrag;
            mCollapse.set(mHideDragProgress);
            applyDockState();
        }

        private void resolveReveal(boolean allowCommit) {
            mResolved = true;
            boolean flick =
                    SystemClock.uptimeMillis() - mLastTime <= 100
                            && mVelocityY.velocity() <= -FLING_DP_S * mDp;
            boolean commit = allowCommit && (mLastDrag >= REVEAL_COMMIT || flick);
            if (commit && !mArmedHaptic) BoneHaptics.tick(BoneChromeView.this);
            mArmedHaptic = false;
            mHideDragProgress = -1f;
            if (commit) setManuallyHidden(false);
            else update();
        }

        private float avg(MotionEvent e, boolean x) {
            int n = e.getPointerCount();
            float sum = 0f;
            for (int i = 0; i < n; i++) sum += x ? e.getX(i) : e.getY(i);
            return sum / n;
        }
    }
}
