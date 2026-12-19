// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ScrollView;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

/**
 * Zero-overlap full-width side-by-side navigation viewport inside a bottom sheet. Locks pushed
 * {@link BoneSheetHost.Page}s to Home's exact measured height so sheet size never jumps.
 */
@NullMarked
public final class BonePageStack extends FrameLayout {
    public interface Listener {
        void onStackChanged(boolean hasSubPage, float progress);
    }

    private static final PathInterpolator SLIDE_EASE = new PathInterpolator(0.22f, 1f, 0.36f, 1f);

    private final View mHomeView;
    private final Listener mListener;
    private BoneSheetHost.@Nullable Page mActiveSubPage;
    private @Nullable ValueAnimator mSlideAnim;
    private boolean mClosingSubPage;
    private float mProgress;
    private int mSidePadL, mSidePadR, mBottomPadPx;

    public BonePageStack(Context context, View homeView, Listener listener) {
        super(context);
        mHomeView = homeView;
        mListener = listener;
        setClipChildren(true);
        setClipToPadding(true);
        addView(homeView, new FrameLayout.LayoutParams(-1, -2));
    }

    public boolean hasSubPage() {
        return mActiveSubPage != null;
    }

    public boolean isAtHome() {
        return mActiveSubPage == null && mProgress < 0.01f;
    }

    public float progress() {
        return mProgress;
    }

    public @Nullable ScrollView activeScrollView(@Nullable ScrollView homeScroll) {
        return (mActiveSubPage != null && !mClosingSubPage)
                ? mActiveSubPage.scrollView()
                : homeScroll;
    }

    public void setPaddingMetrics(int sidePadL, int sidePadR, int bottomPadPx) {
        mSidePadL = sidePadL;
        mSidePadR = sidePadR;
        mBottomPadPx = bottomPadPx;
        if (mActiveSubPage != null) {
            mActiveSubPage.setHorizontalPadding(sidePadL, sidePadR);
            mActiveSubPage.setBottomPadding(bottomPadPx);
        }
    }

    public void setActiveBottomPadding(int bottomPadPx) {
        mBottomPadPx = bottomPadPx;
        if (mActiveSubPage != null) mActiveSubPage.setBottomPadding(bottomPadPx);
    }

    public void hideActiveKeyboard() {
        if (mActiveSubPage != null) mActiveSubPage.hideKeyboard();
    }

    public void push(BoneSheetHost.Page page) {
        clearSubPage();
        mClosingSubPage = false;
        mActiveSubPage = page;
        View subView = page.view();
        page.setHorizontalPadding(mSidePadL, mSidePadR);
        page.setBottomPadding(mBottomPadPx);
        subView.setAlpha(1f);
        mHomeView.setVisibility(View.VISIBLE);
        mHomeView.setAlpha(1f);
        addView(subView, new FrameLayout.LayoutParams(-1, -1));

        mProgress = 0f;
        applySlide(0f);
        subView.post(
                () -> {
                    if (mActiveSubPage != page || mClosingSubPage) return;
                    applySlide(0f);
                    animateSlide(
                            0f,
                            1f,
                            240L,
                            cancelled -> {
                                if (!cancelled && mActiveSubPage == page && !mClosingSubPage) {
                                    applySlide(1f);
                                    mHomeView.setVisibility(View.INVISIBLE);
                                }
                            });
                });
    }

    public boolean pop() {
        BoneSheetHost.Page outgoing = mActiveSubPage;
        if (outgoing == null || mClosingSubPage) return false;
        mClosingSubPage = true;
        outgoing.hideKeyboard();
        cancelAnim();

        mHomeView.setVisibility(View.VISIBLE);
        if (mHomeView instanceof ScrollView sv) sv.scrollTo(0, 0);
        float startP = mProgress;
        animateSlide(
                startP,
                0f,
                Math.max(120L, Math.round(220f * startP)),
                cancelled -> {
                    if (mActiveSubPage == outgoing) {
                        removeView(outgoing.view());
                        outgoing.destroy();
                        mActiveSubPage = null;
                    }
                    mClosingSubPage = false;
                    mProgress = 0f;
                    mHomeView.setTranslationX(0f);
                    mHomeView.setAlpha(1f);
                    mHomeView.setVisibility(View.VISIBLE);
                    mListener.onStackChanged(false, 0f);
                });
        return true;
    }

    public void destroy() {
        clearSubPage();
        mClosingSubPage = false;
        mProgress = 0f;
    }

    private void clearSubPage() {
        cancelAnim();
        if (mActiveSubPage != null) {
            removeView(mActiveSubPage.view());
            mActiveSubPage.destroy();
            mActiveSubPage = null;
        }
    }

    private void cancelAnim() {
        if (mSlideAnim != null) {
            mSlideAnim.cancel();
            mSlideAnim = null;
        }
    }

    private void animateSlide(
            float from, float to, long durationMs, java.util.function.Consumer<Boolean> onEnd) {
        ValueAnimator anim = ValueAnimator.ofFloat(from, to);
        anim.setDuration(durationMs);
        anim.setInterpolator(SLIDE_EASE);
        anim.addUpdateListener(a -> applySlide((float) a.getAnimatedValue()));
        anim.addListener(
                new AnimatorListenerAdapter() {
                    private boolean mCancelled;

                    @Override
                    public void onAnimationCancel(Animator a) {
                        mCancelled = true;
                    }

                    @Override
                    public void onAnimationEnd(Animator a) {
                        if (mSlideAnim == a) mSlideAnim = null;
                        onEnd.accept(mCancelled);
                    }
                });
        mSlideAnim = anim;
        anim.start();
    }

    private void applySlide(float progress) {
        mProgress = Math.max(0f, Math.min(1f, progress));
        float w = getWidth() > 0 ? getWidth() : getResources().getDisplayMetrics().widthPixels;
        mHomeView.setTranslationX(-mProgress * w);
        mHomeView.setAlpha(1f);
        if (mActiveSubPage != null) {
            View subView = mActiveSubPage.view();
            subView.setTranslationX((1f - mProgress) * w);
            subView.setAlpha(1f);
        }
        mListener.onStackChanged(mActiveSubPage != null, mProgress);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (getChildCount() == 0) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            return;
        }
        View home = getChildAt(0);
        measureChildWithMargins(home, widthMeasureSpec, 0, heightMeasureSpec, 0);
        int width =
                MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY
                        ? MeasureSpec.getSize(widthMeasureSpec)
                        : home.getMeasuredWidth();
        int height = home.getMeasuredHeight();
        int hMode = MeasureSpec.getMode(heightMeasureSpec);
        if (hMode == MeasureSpec.AT_MOST) height = Math.min(height, MeasureSpec.getSize(heightMeasureSpec));
        else if (hMode == MeasureSpec.EXACTLY) height = MeasureSpec.getSize(heightMeasureSpec);
        int exactW = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY);
        int exactH = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY);
        for (int i = 1; i < getChildCount(); i++) getChildAt(i).measure(exactW, exactH);
        setMeasuredDimension(width, height);
    }
}
