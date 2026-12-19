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
 * Zero-overlap full-width side-by-side navigation viewport inside a bottom sheet.
 *
 * <p>Measures child 0 (Home) naturally and locks any pushed {@link SheetPage} (History, Downloads)
 * to Home's exact measured height so sheet size never jumps on push, pop, or IME resize. Both
 * outgoing and incoming views stay at {@code alpha = 1f} while translating {@code 0 -> -w} and
 * {@code +w -> 0}.
 */
@NullMarked
public final class BonePageStack extends FrameLayout {
    public interface Listener {
        void onStackChanged(boolean hasSubPage, float progress);
    }

    private static final PathInterpolator SLIDE_EASE = new PathInterpolator(0.22f, 1f, 0.36f, 1f);

    private final View mHomeView;
    private final Listener mListener;
    private @Nullable SheetPage mActiveSubPage;
    private @Nullable ValueAnimator mSlideAnim;
    private boolean mClosingSubPage;
    private float mProgress;
    private int mSidePadL;
    private int mSidePadR;
    private int mBottomPadPx;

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

    public boolean isClosingSubPage() {
        return mClosingSubPage;
    }

    public boolean isAtHome() {
        return mActiveSubPage == null && mProgress < 0.01f;
    }

    public float progress() {
        return mProgress;
    }

    public @Nullable SheetPage activeSubPage() {
        return mActiveSubPage;
    }

    public @Nullable ScrollView activeScrollView(@Nullable ScrollView homeScroll) {
        if (mActiveSubPage != null && !mClosingSubPage) {
            return mActiveSubPage.scrollView();
        }
        return homeScroll;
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

    public void push(SheetPage page) {
        if (mActiveSubPage != null) {
            cancelAnim();
            removeView(mActiveSubPage.view());
            mActiveSubPage.destroy();
            mActiveSubPage = null;
        }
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
                    ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
                    anim.setDuration(240L);
                    anim.setInterpolator(SLIDE_EASE);
                    anim.addUpdateListener(a -> applySlide((float) a.getAnimatedValue()));
                    anim.addListener(
                            new AnimatorListenerAdapter() {
                                private boolean mCancelled;

                                @Override
                                public void onAnimationCancel(Animator animation) {
                                    mCancelled = true;
                                }

                                @Override
                                public void onAnimationEnd(Animator animation) {
                                    if (mSlideAnim == animation) mSlideAnim = null;
                                    if (!mCancelled && mActiveSubPage == page && !mClosingSubPage) {
                                        applySlide(1f);
                                        mHomeView.setVisibility(View.INVISIBLE);
                                    }
                                }
                            });
                    mSlideAnim = anim;
                    anim.start();
                });
    }

    public boolean pop() {
        SheetPage outgoing = mActiveSubPage;
        if (outgoing == null || mClosingSubPage) return false;
        mClosingSubPage = true;
        outgoing.hideKeyboard();
        cancelAnim();

        mHomeView.setVisibility(View.VISIBLE);
        if (mHomeView instanceof ScrollView sv) {
            sv.scrollTo(0, 0);
        }
        float startP = mProgress;
        ValueAnimator anim = ValueAnimator.ofFloat(startP, 0f);
        anim.setDuration(Math.max(120L, Math.round(220f * startP)));
        anim.setInterpolator(SLIDE_EASE);
        anim.addUpdateListener(a -> applySlide((float) a.getAnimatedValue()));
        anim.addListener(
                new AnimatorListenerAdapter() {
                    private boolean mCancelled;

                    @Override
                    public void onAnimationCancel(Animator animation) {
                        mCancelled = true;
                    }

                    @Override
                    public void onAnimationEnd(Animator animation) {
                        if (mSlideAnim == animation) mSlideAnim = null;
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
                    }
                });
        mSlideAnim = anim;
        anim.start();
        return true;
    }

    public void destroy() {
        cancelAnim();
        if (mActiveSubPage != null) {
            removeView(mActiveSubPage.view());
            mActiveSubPage.destroy();
            mActiveSubPage = null;
        }
        mClosingSubPage = false;
        mProgress = 0f;
    }

    private void cancelAnim() {
        if (mSlideAnim != null) {
            mSlideAnim.cancel();
            mSlideAnim = null;
        }
    }

    private void applySlide(float progress) {
        mProgress = Math.max(0f, Math.min(1f, progress));
        float w = getWidth();
        if (w <= 0f) w = getResources().getDisplayMetrics().widthPixels;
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
        int count = getChildCount();
        if (count == 0) {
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
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.AT_MOST) {
            height = Math.min(height, MeasureSpec.getSize(heightMeasureSpec));
        } else if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) {
            height = MeasureSpec.getSize(heightMeasureSpec);
        }
        int exactW = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY);
        int exactH = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY);
        for (int i = 1; i < count; i++) {
            getChildAt(i).measure(exactW, exactH);
        }
        setMeasuredDimension(width, height);
    }
}
