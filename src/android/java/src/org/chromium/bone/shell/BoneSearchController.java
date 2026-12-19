// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.shell;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsAnimationCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.RecyclerView;

import org.chromium.bone.BoneBar;
import org.chromium.bone.BoneBrowser;
import org.chromium.bone.BoneImeSync;
import org.chromium.bone.BoneOmnibox;
import org.chromium.bone.BoneSuggestions;
import org.chromium.bone.BoneSwitcherLayout;
import org.chromium.bone.BoneThumbnails;
import org.chromium.bone.ui.BoneBitmapContrast;
import org.chromium.bone.ui.BoneSurfaces;
import org.chromium.bone.ui.BoneTheme;
import org.chromium.bone.ui.BoneUiKit;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.chrome.R;
import org.chromium.chrome.browser.app.ChromeActivity;
import org.chromium.chrome.browser.compositor.layouts.LayoutManagerImpl;
import org.chromium.chrome.browser.layouts.LayoutStateProvider.LayoutStateObserver;
import org.chromium.chrome.browser.layouts.LayoutType;
import org.chromium.chrome.browser.omnibox.OmniboxStub;
import org.chromium.chrome.browser.omnibox.UrlFocusChangeListener;
import org.chromium.chrome.browser.omnibox.suggestions.OmniboxSuggestionsContainer;
import org.chromium.chrome.browser.omnibox.suggestions.base.BaseSuggestionView;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.chrome.browser.tab_ui.TabContentManager;
import org.chromium.chrome.browser.toolbar.ToolbarManager;
import org.chromium.chrome.browser.toolbar.top.ToolbarPhone;
import org.chromium.components.omnibox.AutocompleteInput;
import org.chromium.components.omnibox.OmniboxFocusReason;
import org.chromium.ui.KeyboardVisibilityDelegate;
import org.chromium.ui.insets.InsetObserver;

import java.util.List;

/** Search lifecycle state machine, Android 15 120Hz IME lockstep, blur backdrop, and suggestion styling. */
@NullMarked
public final class BoneSearchController {
    private static final long FALLBACK_OPEN_MS = 350, ANIM_WATCHDOG_MS = 550;
    private static final long DISMISS_AFTER_HIDE_MS = 140, ROTATION_GRACE_MS = 650;
    private static final long SUGGESTIONS_LOOKUP_RETRY_MS = 120;
    private static final int STATE_CLOSED = 0, STATE_OPENING = 1, STATE_OPEN = 2;
    private static final int TAG_SUGGESTION_THEME = 0x5B04E001, TAG_ICON_STATE = 0x5B04E002;

    private final ChromeActivity mActivity;
    private final LayoutManagerImpl mLayouts;
    private final View mToolbar, mControls, mUrlBar;
    private final BoneChromeView mChromeView;
    private final @Nullable InsetObserver mInsetObserver;
    private final float mDp;

    private int mState = STATE_CLOSED, mStartImeBottom, mSearchBlurGeneration, mLastChromeWidth, mLastChromeHeight;
    private boolean mOmniboxFocused, mSawKeyboard, mAnimatingIme, mAnimatingShow;
    private boolean mSearchBackdropActive, mSearchBlurRequested, mToolbarOutlineInstalled, mOpenedAsNewTab;
    private long mLastSuggestionsScanMs, mSuppressDismissUntilMs, mOpenRequestedAtMs;

    private @Nullable WindowInsetsAnimationCompat mActiveAnim;
    private @Nullable View mSuggestions, mWiredSuggestions, mSearchScrimView;
    private @Nullable RecyclerView mStyledSuggestionsList;
    private @Nullable FrameLayout mSearchBackdrop;
    private @Nullable ImageView mSearchBlurView;
    private @Nullable LayoutStateObserver mPendingSearch;
    private @Nullable UrlFocusChangeListener mFocusListener;
    private @Nullable OmniboxStub mOmnibox;
    private KeyboardVisibilityDelegate.@Nullable KeyboardVisibilityListener mKeyboardListener;
    private View.@Nullable OnLayoutChangeListener mPendingResetTx;

    private final Runnable mFallbackOpen = this::finishOpenWithoutAnimation;
    private final Runnable mDismissAfterHide = this::dismissIfKeyboardStillHidden;
    private final Runnable mClearStrayFocus = this::clearStrayFocusIfUnexpanded;
    private final Runnable mForceResetSuggestionsTx = this::clearPendingSuggestionsTx;
    private final Runnable mFadeOutBackdrop = this::fadeOutSearchBackdrop;

    private final View.OnLayoutChangeListener mChromeSizeListener =
            (v, l, t, r, b, ol, ot, or, ob) -> onChromeBoundsChanged(r - l, b - t);
    private final ViewTreeObserver.OnGlobalFocusChangeListener mGlobalFocusListener =
            this::onGlobalFocusChanged;
    private final ViewTreeObserver.OnPreDrawListener mToolbarPreDraw = this::onToolbarPreDraw;

    private void onGlobalFocusChanged(@Nullable View o, @Nullable View n) {
        if (!mOmniboxFocused && mUrlBar.hasFocus()) {
            mToolbar.removeCallbacks(mClearStrayFocus);
            mToolbar.post(mClearStrayFocus);
        }
    }

    private void clearStrayFocusIfUnexpanded() {
        if (!mOmniboxFocused && mUrlBar.hasFocus()) dismissSearch();
    }

    private boolean onToolbarPreDraw() {
        if (mState != STATE_CLOSED && mToolbar instanceof ToolbarPhone tp) {
            if (tp.getBackgroundDrawable().getColor() != Color.TRANSPARENT) {
                tp.getBackgroundDrawable().setColor(Color.TRANSPARENT);
            }
            enforceSearchPillInsets();
            styleVisibleSuggestionCards();
        }
        return true;
    }

    private final InsetObserver.WindowInsetsAnimationListener mImeAnimListener =
            new InsetObserver.WindowInsetsAnimationListener() {
                @Override
                public void onPrepare(WindowInsetsAnimationCompat anim) {
                    if ((anim.getTypeMask() & WindowInsetsCompat.Type.ime()) == 0 || mState == STATE_CLOSED) {
                        return;
                    }
                    mStartImeBottom = imeBottom();
                    mActiveAnim = anim;
                    mAnimatingIme = true;
                    mToolbar.removeCallbacks(mFallbackOpen);
                    mToolbar.removeCallbacks(mDismissAfterHide);
                    if (mState == STATE_OPENING) mToolbar.postDelayed(mFallbackOpen, ANIM_WATCHDOG_MS);
                }

                @Override
                public void onStart(
                        WindowInsetsAnimationCompat anim, WindowInsetsAnimationCompat.BoundsCompat bounds) {
                    if ((anim.getTypeMask() & WindowInsetsCompat.Type.ime()) == 0 || mState == STATE_CLOSED) {
                        return;
                    }
                    mActiveAnim = anim;
                    mAnimatingIme = true;
                    mToolbar.removeCallbacks(mFallbackOpen);
                    mToolbar.removeCallbacks(mDismissAfterHide);
                    if (bounds.getUpperBound().bottom == 0) {
                        finishOpenWithoutAnimation();
                        return;
                    }
                    mAnimatingShow = mStartImeBottom <= navBarBottom() || mState == STATE_OPENING || isInOpenGrace();
                    if (mAnimatingShow) {
                        mSawKeyboard = true;
                        BoneSuggestions.clearKeyboardHiddenByScroll();
                        cancelPendingSuggestionsTxListener();
                        showBarOpaque();
                        if (mSearchBackdrop != null && mSearchBackdropActive) mSearchBackdrop.setAlpha(1f);
                        View sug = suggestionsView();
                        if (sug != null) {
                            clearSuggestionsBackground(sug);
                            sug.setAlpha(1f);
                        }
                        styleSearchPill();
                        mToolbar.postDelayed(mFallbackOpen, ANIM_WATCHDOG_MS);
                    }
                }

                @Override
                public void onProgress(
                        WindowInsetsCompat insets, List<WindowInsetsAnimationCompat> running) {
                    if (!mAnimatingIme || mState == STATE_CLOSED) return;
                    int ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
                    int nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom;
                    float frac = mActiveAnim != null ? mActiveAnim.getInterpolatedFraction() : 1f;
                    BoneImeSync.setOverrideHeight(mControls, Math.max(nav, ime));

                    View sug = suggestionsView();
                    if (mAnimatingShow) {
                        if (sug != null) {
                            clearSuggestionsBackground(sug);
                            sug.setTranslationY(-Math.max(0, ime - nav));
                            sug.setAlpha(1f);
                        }
                        if (mSearchBackdrop != null && mSearchBackdropActive) mSearchBackdrop.setAlpha(1f);
                        mToolbar.setAlpha(1f);
                        mChromeView.setSearchProgressImmediate(1f);
                    } else {
                        boolean dismissing = canAutoDismiss();
                        if (sug != null) {
                            sug.setTranslationY(0f);
                            sug.setAlpha(dismissing ? Math.max(0f, 1f - frac * 1.4f) : 1f);
                        }
                        if (dismissing) {
                            mToolbar.setAlpha(Math.max(0f, 1f - frac * 1.2f));
                            mChromeView.setSearchProgressImmediate(Math.max(0f, 1f - frac));
                            if (mSearchBackdrop != null && mSearchBackdropActive) {
                                mSearchBackdrop.setAlpha(Math.max(0f, 1f - frac * 1.4f));
                            }
                        }
                    }
                }

                @Override
                public void onEnd(WindowInsetsAnimationCompat anim) {
                    if ((anim.getTypeMask() & WindowInsetsCompat.Type.ime()) == 0
                            || !mAnimatingIme
                            || (mActiveAnim != null && anim != mActiveAnim)) {
                        return;
                    }
                    boolean wasShow = mAnimatingShow;
                    mActiveAnim = null;
                    mAnimatingIme = false;
                    BoneImeSync.clearOverride(mControls);
                    if (mState == STATE_CLOSED) {
                        resetSuggestionsImmediate();
                        return;
                    }
                    if (wasShow) {
                        mState = STATE_OPEN;
                        mSawKeyboard = true;
                        mToolbar.setAlpha(1f);
                        mChromeView.setSearchProgressImmediate(1f);
                        View sug = suggestionsView();
                        if (sug != null) {
                            clearSuggestionsBackground(sug);
                            sug.setAlpha(1f);
                            resetSuggestionsAfterRelayout(sug);
                        }
                        styleSearchPill();
                    } else {
                        resetSuggestionsImmediate();
                        if (mSawKeyboard && mChromeView.hasWindowFocus() && canAutoDismiss()) {
                            mToolbar.removeCallbacks(mDismissAfterHide);
                            dismissSearch();
                        } else {
                            if (!mSearchBackdropActive) showSearchBackdrop();
                            mToolbar.setAlpha(1f);
                            View sug = suggestionsView();
                            if (sug != null) sug.setAlpha(1f);
                            mChromeView.setSearchProgressImmediate(1f);
                        }
                    }
                }
            };

    public BoneSearchController(
            ChromeActivity activity,
            LayoutManagerImpl layouts,
            View toolbar,
            View controls,
            View urlBar,
            BoneChromeView chromeView) {
        mActivity = activity;
        mLayouts = layouts;
        mToolbar = toolbar;
        mControls = controls;
        mUrlBar = urlBar;
        mChromeView = chromeView;
        mDp = activity.getResources().getDisplayMetrics().density;
        mInsetObserver =
                activity.getWindowAndroid() != null ? activity.getWindowAndroid().getInsetObserver() : null;
    }

    public void attach() {
        ToolbarManager tm = mActivity.getToolbarManager();
        mOmnibox = tm != null ? tm.getOmniboxStub() : null;
        if (mOmnibox != null) {
            mOmniboxFocused = mOmnibox.isUrlBarFocused();
            mFocusListener = this::onOmniboxFocusChanged;
            mOmnibox.addUrlFocusChangeListener(mFocusListener);
        }
        if (mInsetObserver != null) mInsetObserver.addWindowInsetsAnimationListener(mImeAnimListener);
        mKeyboardListener =
                new KeyboardVisibilityDelegate.KeyboardVisibilityListener() {
                    @Override
                    public void keyboardObscuringChanged(boolean isObscuring) {
                        onKeyboardVisibilityChanged(isObscuring);
                    }
                };
        KeyboardVisibilityDelegate.getInstance().addKeyboardVisibilityListener(mKeyboardListener);
        mUrlBar.getViewTreeObserver().addOnGlobalFocusChangeListener(mGlobalFocusListener);
        mToolbar.getViewTreeObserver().addOnPreDrawListener(mToolbarPreDraw);
        mChromeView.addOnLayoutChangeListener(mChromeSizeListener);
        if (mOmniboxFocused) onOmniboxFocusChanged(true);
        else BoneBar.setSearchVisible(mToolbar, false);
    }

    public void destroy() {
        cancelPendingSearch();
        mToolbar.removeCallbacks(mFallbackOpen);
        mToolbar.removeCallbacks(mDismissAfterHide);
        mToolbar.removeCallbacks(mClearStrayFocus);
        mToolbar.removeCallbacks(mFadeOutBackdrop);
        hideSearchBackdropImmediate();
        if (mSearchBackdrop != null && mSearchBackdrop.getParent() instanceof ViewGroup p) {
            p.removeView(mSearchBackdrop);
            mSearchBackdrop = null;
            mSearchBlurView = null;
            mSearchScrimView = null;
        }
        clearPendingSuggestionsTx();
        BoneImeSync.clearOverride(mControls);
        if (mOmnibox != null && mFocusListener != null) {
            mOmnibox.removeUrlFocusChangeListener(mFocusListener);
            mFocusListener = null;
        }
        if (mInsetObserver != null) mInsetObserver.removeWindowInsetsAnimationListener(mImeAnimListener);
        if (mKeyboardListener != null) {
            KeyboardVisibilityDelegate.getInstance().removeKeyboardVisibilityListener(mKeyboardListener);
            mKeyboardListener = null;
        }
        var vto = mUrlBar.getViewTreeObserver();
        if (vto.isAlive()) vto.removeOnGlobalFocusChangeListener(mGlobalFocusListener);
        var tbVto = mToolbar.getViewTreeObserver();
        if (tbVto.isAlive()) tbVto.removeOnPreDrawListener(mToolbarPreDraw);
        mChromeView.removeOnLayoutChangeListener(mChromeSizeListener);
        BoneImeSync.unbind(mControls);
    }

    public boolean isOpen() {
        return mState != STATE_CLOSED;
    }

    public void cancelPendingSearch() {
        clearPendingObserver();
        if (mState == STATE_CLOSED) hideSearchBackdropImmediate();
    }

    private void clearPendingObserver() {
        if (mPendingSearch == null) return;
        mLayouts.removeObserver(mPendingSearch);
        mPendingSearch = null;
    }

    public void openSearch(boolean newTab, @Nullable String text) {
        if (mActivity.getToolbarManager() == null) return;
        mOpenedAsNewTab = newTab;
        mOpenRequestedAtMs = SystemClock.uptimeMillis();
        mToolbar.removeCallbacks(mDismissAfterHide);
        showSearchBackdrop();
        if (mLayouts.getActiveLayoutType() != LayoutType.BROWSING
                || mLayouts.isLayoutStartingToShow(LayoutType.BROWSING)) {
            if (mLayouts.getActiveLayoutType() == LayoutType.BONE_SWITCHER) {
                BoneSwitcherLayout.exitImmediatelyForSearch(mLayouts);
            }
            clearPendingObserver();
            mPendingSearch =
                    new LayoutStateObserver() {
                        @Override
                        public void onFinishedShowing(@LayoutType int layoutType) {
                            if (layoutType != LayoutType.BROWSING) return;
                            clearPendingObserver();
                            beginSearchNow(newTab, text);
                        }
                    };
            mLayouts.addObserver(mPendingSearch);
            return;
        }
        clearPendingObserver();
        beginSearchNow(newTab, text);
    }

    private void beginSearchNow(boolean newTab, @Nullable String text) {
        ToolbarManager tm = mActivity.getToolbarManager();
        if (tm == null || !mActivity.areTabModelsInitialized()) {
            hideSearchBackdropImmediate();
            return;
        }
        mOpenRequestedAtMs = SystemClock.uptimeMillis();
        var selector = mActivity.getTabModelSelector();
        Tab tab = selector.getCurrentTab();
        if (tab == null) {
            if (selector.getCurrentModel().isIncognito() && selector.getModel(false).getCount() > 0) {
                selector.selectModel(false);
                tab = selector.getCurrentTab();
            }
            if (tab == null) {
                BoneBrowser.openEmptyState(selector);
                tab = selector.getCurrentTab();
                if (tab == null) {
                    hideSearchBackdropImmediate();
                    return;
                }
            }
        }

        boolean inNewTab = newTab && !BoneBrowser.isEmptyState(tab);
        if (inNewTab) {
            Tab captured = tab;
            mToolbar.post(() -> BoneThumbnails.capture(mActivity.getTabContentManager(), captured));
        }

        BoneOmnibox.setNewTabSearch(inNewTab);
        AutocompleteInput input = new AutocompleteInput(OmniboxFocusReason.OMNIBOX_TAP);
        if (text != null) input.setUserText(text);
        else if (inNewTab) input.setUserText("");

        mState = STATE_OPENING;
        BoneBar.setSearchVisible(mToolbar, true);
        mChromeView.setSearchActive(true);
        showBarOpaque();
        styleSearchPill();

        if (!keyboardShowing()) {
            BoneImeSync.setOverrideHeight(mControls, navBarBottom());
            mToolbar.removeCallbacks(mFallbackOpen);
            mToolbar.postDelayed(mFallbackOpen, FALLBACK_OPEN_MS);
        }
        tm.beginFuseboxInput(input);
        mUrlBar.requestFocus();
        KeyboardVisibilityDelegate.getInstance().showKeyboard(mUrlBar);
    }

    public void dismissSearch() {
        cancelPendingSearch();
        ToolbarManager tm = mActivity.getToolbarManager();
        if (tm != null) tm.endFuseboxInput();
        if (mUrlBar.hasFocus()) mUrlBar.clearFocus();
        if (!mOmniboxFocused || mState == STATE_CLOSED) {
            mState = STATE_CLOSED;
            hideSearchBackdropImmediate();
            BoneBar.setSearchVisible(mToolbar, false);
            mChromeView.setSearchActive(false);
        }
    }

    private void onOmniboxFocusChanged(boolean hasFocus) {
        mOmniboxFocused = hasFocus;
        mToolbar.removeCallbacks(mDismissAfterHide);
        BoneSuggestions.clearKeyboardHiddenByScroll();
        if (hasFocus) {
            mSawKeyboard = keyboardShowing();
            mState = mSawKeyboard ? STATE_OPEN : STATE_OPENING;
            showSearchBackdrop();
            BoneBar.setSearchVisible(mToolbar, true);
            mChromeView.setSearchActive(true);
            showBarOpaque();
            styleSearchPill();
            View sug = suggestionsView();
            if (sug != null) clearSuggestionsBackground(sug);
            if (mState == STATE_OPEN) {
                BoneImeSync.clearOverride(mControls);
                resetSuggestionsImmediate();
            } else {
                if (!mAnimatingIme) resetSuggestionsImmediate();
                mToolbar.removeCallbacks(mFallbackOpen);
                mToolbar.postDelayed(mFallbackOpen, FALLBACK_OPEN_MS);
            }
            BoneImeSync.refresh(mControls);
            mToolbar.post(() -> BoneImeSync.refresh(mControls));
            mToolbar.post(this::styleSearchPill);
        } else {
            boolean submittedNewTab =
                    mSearchBackdropActive && mOpenedAsNewTab && !BoneOmnibox.isNewTabSearch();
            mOpenedAsNewTab = mSawKeyboard = mAnimatingIme = false;
            mState = STATE_CLOSED;
            mActiveAnim = null;
            mToolbar.removeCallbacks(mFallbackOpen);
            BoneOmnibox.setNewTabSearch(false);
            BoneImeSync.clearOverride(mControls);
            resetSuggestionsImmediate();
            BoneBar.setSearchVisible(mToolbar, false);
            mChromeView.setSearchActive(false);
            if (submittedNewTab) {
                mToolbar.removeCallbacks(mFadeOutBackdrop);
                mToolbar.postDelayed(mFadeOutBackdrop, 140);
            } else {
                hideSearchBackdropImmediate();
            }
        }
    }

    private void onKeyboardVisibilityChanged(boolean isShowing) {
        if (mState == STATE_CLOSED) return;
        if (isShowing) {
            mSawKeyboard = true;
            BoneSuggestions.clearKeyboardHiddenByScroll();
            mToolbar.removeCallbacks(mDismissAfterHide);
            showBarOpaque();
            if (!mAnimatingIme) {
                finishOpenWithoutAnimation();
            } else {
                mToolbar.removeCallbacks(mFallbackOpen);
                mToolbar.postDelayed(mFallbackOpen, 220);
            }
        } else if (!mAnimatingIme && mSawKeyboard && mChromeView.hasWindowFocus() && canAutoDismiss()) {
            mToolbar.removeCallbacks(mDismissAfterHide);
            mToolbar.postDelayed(mDismissAfterHide, DISMISS_AFTER_HIDE_MS);
        }
    }

    private void showBarOpaque() {
        mControls.setVisibility(View.VISIBLE);
        mControls.setAlpha(1f);
        mToolbar.setVisibility(View.VISIBLE);
        mToolbar.setAlpha(1f);
    }

    private boolean canAutoDismiss() {
        return !BoneSuggestions.isKeyboardHiddenByScroll()
                && SystemClock.uptimeMillis() >= mSuppressDismissUntilMs
                && !isInOpenGrace();
    }

    private boolean isInOpenGrace() {
        return SystemClock.uptimeMillis() - mOpenRequestedAtMs < 320;
    }

    private void onChromeBoundsChanged(int w, int h) {
        if (w <= 0 || h <= 0) return;
        if (mLastChromeWidth > 0 && mLastChromeHeight > 0 && w != mLastChromeWidth) {
            mSuppressDismissUntilMs = SystemClock.uptimeMillis() + ROTATION_GRACE_MS;
            mToolbar.removeCallbacks(mDismissAfterHide);
        }
        mLastChromeWidth = w;
        mLastChromeHeight = h;
        if (mState != STATE_CLOSED) BoneImeSync.refresh(mControls);
    }

    private void finishOpenWithoutAnimation() {
        if (mState == STATE_CLOSED) return;
        mToolbar.removeCallbacks(mFallbackOpen);
        mAnimatingIme = false;
        mActiveAnim = null;
        mState = STATE_OPEN;
        BoneImeSync.clearOverride(mControls);
        showBarOpaque();
        BoneImeSync.refresh(mControls);
        mToolbar.post(() -> BoneImeSync.refresh(mControls));
        mChromeView.setSearchProgressImmediate(1f);
        resetSuggestionsImmediate();
        styleSearchPill();
    }

    private void dismissIfKeyboardStillHidden() {
        if (mState != STATE_CLOSED && mSawKeyboard && !mAnimatingIme && !keyboardShowing()
                && mChromeView.hasWindowFocus() && canAutoDismiss()) {
            dismissSearch();
        }
    }

    private void resetSuggestionsImmediate() {
        clearPendingSuggestionsTx();
        View sug = suggestionsView();
        if (sug != null) {
            sug.setTranslationY(0f);
            sug.setAlpha(1f);
        }
    }

    private void resetSuggestionsAfterRelayout(View sug) {
        cancelPendingSuggestionsTxListener();
        if (Math.abs(sug.getTranslationY()) < 0.5f) return;
        mSuggestions = sug;
        mPendingResetTx =
                (v, l, t, r, b, ol, ot, or, ob) -> {
                    if ((b - t) != (ob - ot)) clearPendingSuggestionsTx();
                };
        sug.addOnLayoutChangeListener(mPendingResetTx);
        mToolbar.postDelayed(mForceResetSuggestionsTx, 60);
    }

    private void cancelPendingSuggestionsTxListener() {
        mToolbar.removeCallbacks(mForceResetSuggestionsTx);
        if (mSuggestions != null && mPendingResetTx != null) {
            mSuggestions.removeOnLayoutChangeListener(mPendingResetTx);
        }
        mPendingResetTx = null;
    }

    private void clearPendingSuggestionsTx() {
        cancelPendingSuggestionsTxListener();
        if (mSuggestions != null) mSuggestions.setTranslationY(0f);
    }

    private @Nullable View suggestionsView() {
        if (mSuggestions != null && mSuggestions.isAttachedToWindow()) return mSuggestions;
        if (mControls.getParent() instanceof ViewGroup parent) {
            for (int i = 0; i < parent.getChildCount(); i++) {
                View c = parent.getChildAt(i);
                if (c instanceof OmniboxSuggestionsContainer) return mSuggestions = c;
            }
        }
        long now = SystemClock.uptimeMillis();
        if (now - mLastSuggestionsScanMs < SUGGESTIONS_LOOKUP_RETRY_MS) return mSuggestions;
        mLastSuggestionsScanMs = now;
        return mSuggestions = findSuggestions(mToolbar.getRootView());
    }

    private static @Nullable View findSuggestions(View view) {
        if (view instanceof OmniboxSuggestionsContainer) return view;
        if (!(view instanceof ViewGroup g)) return null;
        for (int i = 0; i < g.getChildCount(); i++) {
            View found = findSuggestions(g.getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }

    private void showSearchBackdrop() {
        mToolbar.removeCallbacks(mFadeOutBackdrop);
        if (!(mControls.getParent() instanceof ViewGroup parent)) return;
        if (mSearchBackdrop == null) {
            FrameLayout backdrop = new FrameLayout(mActivity);
            backdrop.setClickable(true);
            backdrop.setFocusable(false);
            backdrop.setOnClickListener(v -> dismissSearch());
            backdrop.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

            ImageView blurView = new ImageView(mActivity);
            blurView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            blurView.setAlpha(0f);
            blurView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                float r = 24f * mDp;
                blurView.setRenderEffect(RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP));
            }
            backdrop.addView(blurView, new FrameLayout.LayoutParams(-1, -1));

            View scrim = new View(mActivity);
            scrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            backdrop.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
            mSearchBackdrop = backdrop;
            mSearchBlurView = blurView;
            mSearchScrimView = scrim;
        }
        ensureBackdropZOrder(parent);
        mSearchBackdrop.animate().cancel();
        if (mSearchScrimView != null) {
            mSearchScrimView.setBackgroundColor(
                    isIncognitoSelected() ? 0xC8120B20 : (BoneTheme.isNightMode(mActivity) ? 0xBA08080D : 0x8F0A0A10));
        }
        mSearchBackdrop.setAlpha(1f);
        mSearchBackdrop.setVisibility(View.VISIBLE);
        mSearchBackdropActive = true;
        captureSearchBlurIfNeeded();
    }

    private void ensureBackdropZOrder(ViewGroup parent) {
        if (mSearchBackdrop == null) return;
        View anchor = suggestionsView();
        if (anchor == null || anchor.getParent() != parent) {
            View stub = parent.findViewById(R.id.omnibox_suggestions_container_stub);
            anchor = (stub != null && stub.getParent() == parent) ? stub : mControls;
        }
        int targetIdx = parent.indexOfChild(anchor);
        if (mSearchBackdrop.getParent() != parent) {
            if (mSearchBackdrop.getParent() instanceof ViewGroup old) old.removeView(mSearchBackdrop);
            parent.addView(
                    mSearchBackdrop,
                    Math.min(Math.max(1, targetIdx), parent.getChildCount()),
                    new ViewGroup.LayoutParams(-1, -1));
        } else {
            int curIdx = parent.indexOfChild(mSearchBackdrop);
            int expected = curIdx < targetIdx ? targetIdx - 1 : targetIdx;
            if (targetIdx > 0 && curIdx != expected) {
                parent.removeView(mSearchBackdrop);
                int idx = Math.max(1, parent.indexOfChild(anchor));
                parent.addView(mSearchBackdrop, Math.min(idx, parent.getChildCount()), new ViewGroup.LayoutParams(-1, -1));
            }
        }
    }

    private void captureSearchBlurIfNeeded() {
        if (mSearchBlurRequested || mSearchBlurView == null) return;
        mSearchBlurRequested = true;
        int gen = ++mSearchBlurGeneration;
        if (!mActivity.areTabModelsInitialized()) return;
        Tab tab = mActivity.getTabModelSelector().getCurrentTab();
        TabContentManager tcm = mActivity.getTabContentManager();
        if (tab == null || tab.isDestroyed() || BoneBrowser.isEmptyState(tab) || tcm == null) return;
        tcm.cacheTabThumbnailWithCallback(
                tab,
                true,
                bitmap -> {
                    if (bitmap == null || !mSearchBackdropActive || gen != mSearchBlurGeneration || mSearchBlurView == null) {
                        return;
                    }
                    mSearchBlurView.setImageBitmap(bitmap);
                    mSearchBlurView.animate().cancel();
                    mSearchBlurView.setAlpha(0f);
                    mSearchBlurView.animate().alpha(1f).setDuration(110).start();
                });
    }

    private void clearSearchBlurBitmap() {
        mSearchBlurRequested = false;
        mSearchBlurGeneration++;
        if (mSearchBlurView != null) {
            mSearchBlurView.animate().cancel();
            mSearchBlurView.setAlpha(0f);
            mSearchBlurView.setImageDrawable(null);
        }
    }

    private void fadeOutSearchBackdrop() {
        if (mSearchBackdrop == null || !mSearchBackdropActive) return;
        mSearchBackdropActive = false;
        View backdrop = mSearchBackdrop;
        backdrop.animate()
                .alpha(0f)
                .setDuration(140)
                .withEndAction(
                        () -> {
                            if (!mSearchBackdropActive) {
                                backdrop.setVisibility(View.GONE);
                                backdrop.setAlpha(1f);
                                clearSearchBlurBitmap();
                            }
                        })
                .start();
    }

    private void hideSearchBackdropImmediate() {
        mToolbar.removeCallbacks(mFadeOutBackdrop);
        mSearchBackdropActive = false;
        if (mSearchBackdrop != null) {
            mSearchBackdrop.animate().cancel();
            mSearchBackdrop.setVisibility(View.GONE);
            mSearchBackdrop.setAlpha(1f);
        }
        clearSearchBlurBitmap();
    }

    private boolean isIncognitoSelected() {
        return mActivity.areTabModelsInitialized()
                && mActivity.getTabModelSelector().isIncognitoSelected();
    }

    private void styleSearchPill() {
        boolean incognito = isIncognitoSelected();
        boolean dark = incognito || BoneTheme.isNightMode(mActivity);
        int fill = incognito ? 0xFF231A35 : (dark ? 0xFF1C1C25 : 0xFFF5F5F8);

        mControls.setBackgroundColor(Color.TRANSPARENT);
        View tc = mControls.findViewById(R.id.toolbar_container);
        if (tc != null) tc.setBackgroundColor(Color.TRANSPARENT);
        View hairline = mControls.findViewById(R.id.toolbar_hairline);
        if (hairline != null) hairline.setAlpha(0f);
        if (mToolbar instanceof ToolbarPhone tp) tp.getBackgroundDrawable().setColor(Color.TRANSPARENT);

        int side = Math.round(12f * mDp), vert = Math.round(4f * mDp);
        mToolbar.setBackground(
                new InsetDrawable(BoneSurfaces.roundedRect(fill, Math.round(100f * mDp)), side, vert, side, vert));
        mToolbar.setForeground(null);
        mToolbar.setElevation(8f * mDp);

        if (!mToolbarOutlineInstalled) {
            mToolbarOutlineInstalled = true;
            mToolbar.setClipToOutline(true);
            mToolbar.setOutlineProvider(
                    new ViewOutlineProvider() {
                        @Override
                        public void getOutline(View v, Outline o) {
                            int w = v.getWidth(), h = v.getHeight();
                            if (w > side * 2 && h > vert * 2) {
                                o.setRoundRect(side, vert, w - side, h - vert, (h - 2f * vert) * 0.5f);
                            }
                        }
                    });
        }

        View locBg = mToolbar.findViewById(R.id.location_bar_background_view);
        if (locBg != null) {
            locBg.setAlpha(0f);
            locBg.setVisibility(View.GONE);
        }
        View locBar = mToolbar.findViewById(R.id.location_bar);
        if (locBar != null) locBar.setBackgroundColor(Color.TRANSPARENT);
        enforceSearchPillInsets();

        View sug = suggestionsView();
        if (sug != null) clearSuggestionsBackground(sug);
    }

    private void enforceSearchPillInsets() {
        View locBar = mToolbar.findViewById(R.id.location_bar);
        if (locBar == null) return;
        int toolbarW = mToolbar.getWidth();
        int wantStart = Math.max(0, Math.round(24f * mDp) - locBar.getLeft());
        int wantEnd =
                Math.max(0, Math.round(16f * mDp) - (toolbarW > 0 ? Math.max(0, toolbarW - locBar.getRight()) : 0));
        if (locBar.getPaddingStart() != wantStart || locBar.getPaddingEnd() != wantEnd) {
            locBar.setPaddingRelative(wantStart, locBar.getPaddingTop(), wantEnd, locBar.getPaddingBottom());
        }
        View iconWrap = locBar.findViewById(R.id.location_bar_status_icon_view);
        if (iconWrap != null && iconWrap.getLayoutParams() instanceof ViewGroup.MarginLayoutParams mlp) {
            int wantIconEnd = Math.round(12f * mDp);
            if (mlp.getMarginStart() != 0 || mlp.getMarginEnd() != wantIconEnd) {
                mlp.setMarginStart(0);
                mlp.setMarginEnd(wantIconEnd);
                iconWrap.setLayoutParams(mlp);
            }
        }
        View icon = locBar.findViewById(R.id.location_bar_status_icon);
        if (icon instanceof ImageView iv) {
            fixMonochromeIconContrast(iv, isIncognitoSelected() || BoneTheme.isNightMode(mActivity));
        }
    }

    private void clearSuggestionsBackground(View suggestions) {
        suggestions.setBackgroundColor(Color.TRANSPARENT);
        if (mState != STATE_CLOSED) showSearchBackdrop();
        RecyclerView rv = null;
        if (suggestions instanceof ViewGroup g) {
            for (int i = 0; i < g.getChildCount(); i++) {
                if (g.getChildAt(i) instanceof RecyclerView r) {
                    r.setBackgroundColor(Color.TRANSPARENT);
                    rv = r;
                }
            }
        }
        if (rv != null && mStyledSuggestionsList != rv) {
            mStyledSuggestionsList = rv;
            rv.addOnChildAttachStateChangeListener(
                    new RecyclerView.OnChildAttachStateChangeListener() {
                        @Override
                        public void onChildViewAttachedToWindow(View v) {
                            styleSuggestionCard(v);
                            v.post(() -> styleSuggestionCard(v));
                        }

                        @Override public void onChildViewDetachedFromWindow(View v) {}
                    });
        }
        styleVisibleSuggestionCards();
        if (mWiredSuggestions != suggestions) {
            mWiredSuggestions = suggestions;
            float slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
            suggestions.setOnTouchListener(makeBlankTapDismissListener(slop, null));
            if (rv != null) rv.setOnTouchListener(makeBlankTapDismissListener(slop, rv));
        }
    }

    private View.OnTouchListener makeBlankTapDismissListener(float slop, @Nullable RecyclerView list) {
        return new View.OnTouchListener() {
            private float mDownX, mDownY;
            private boolean mTracking;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN -> {
                        mDownX = e.getX();
                        mDownY = e.getY();
                        mTracking = list == null || isAboveSuggestionItems(list, mDownY);
                    }
                    case MotionEvent.ACTION_MOVE -> {
                        if (mTracking && Math.hypot(e.getX() - mDownX, e.getY() - mDownY) > slop) {
                            mTracking = false;
                        }
                    }
                    case MotionEvent.ACTION_UP -> {
                        boolean valid = mTracking && (list == null || isAboveSuggestionItems(list, e.getY()));
                        mTracking = false;
                        if (valid) {
                            dismissSearch();
                            return true;
                        }
                    }
                    case MotionEvent.ACTION_CANCEL -> mTracking = false;
                }
                return false;
            }
        };
    }

    private void styleVisibleSuggestionCards() {
        RecyclerView rv = mStyledSuggestionsList;
        if (rv == null || !rv.isAttachedToWindow()) return;
        for (int i = 0; i < rv.getChildCount(); i++) styleSuggestionCard(rv.getChildAt(i));
    }

    private void styleSuggestionCard(View child) {
        boolean isSuggestion = child instanceof BaseSuggestionView;
        if (!isSuggestion && !(child instanceof RecyclerView)) return;
        boolean incognito = isIncognitoSelected(), night = BoneTheme.isNightMode(mActivity);
        int themeKey = incognito ? 2 : (night ? 1 : 0);

        int side = Math.round(12f * mDp), vert = Math.round(3f * mDp);
        BoneUiKit.setMarginsIfChanged(child, side, vert, side, vert);

        if (isSuggestion) {
            int wantEnd = Math.round(8f * mDp);
            if (child.getPaddingStart() != 0 || child.getPaddingEnd() != wantEnd) {
                child.setPaddingRelative(0, child.getPaddingTop(), wantEnd, child.getPaddingBottom());
            }
            if (child instanceof BaseSuggestionView<?> bsv) {
                if (bsv.decorationIcon.getBackground() != null) bsv.decorationIcon.setBackground(null);
                fixMonochromeIconContrast(bsv.decorationIcon, night || incognito);
            }
        } else {
            styleCarouselTiles((RecyclerView) child, night || incognito);
        }

        if (!(child.getTag(TAG_SUGGESTION_THEME) instanceof Integer t && t == themeKey
                && child.getBackground() instanceof RippleDrawable)) {
            int fill = incognito ? 0xFF231A35 : (night ? 0xFF1C1C25 : 0xFFFFFFFF);
            int stroke = incognito ? 0x26C4A7FF : (night ? 0x1AFFFFFF : 0x14000000);
            int ripple = (night || incognito) ? 0x24FFFFFF : 0x14000000;
            child.setClipToOutline(false);
            child.setBackground(
                    BoneSurfaces.rippleRoundedBordered(
                            fill, stroke, Math.max(1, Math.round(mDp)), ripple, Math.round(16f * mDp)));
            child.setTag(TAG_SUGGESTION_THEME, themeKey);
        }
    }

    private void styleCarouselTiles(RecyclerView carousel, boolean dark) {
        int tileFill = dark ? 0x16FFFFFF : 0x0C000000, themeKey = dark ? 1 : 0;
        for (int i = 0; i < carousel.getChildCount(); i++) {
            View tile = carousel.getChildAt(i);
            if (tile.getBackground() != null) tile.setBackground(null);
            View iconBg = tile.findViewById(R.id.tile_view_icon_background);
            if (iconBg != null && !(iconBg.getTag(TAG_SUGGESTION_THEME) instanceof Integer t && t == themeKey)) {
                iconBg.setBackground(BoneSurfaces.roundedRect(tileFill, Math.round(14f * mDp)));
                iconBg.setTag(TAG_SUGGESTION_THEME, themeKey);
            }
            if (tile.findViewById(R.id.tile_view_icon) instanceof ImageView iv) {
                fixMonochromeIconContrast(iv, dark);
            }
        }
    }

    private static void fixMonochromeIconContrast(ImageView iv, boolean dark) {
        Drawable d = iv.getDrawable();
        Bitmap bmp = BoneBitmapContrast.unwrapBitmap(d);
        int key = (bmp != null ? System.identityHashCode(bmp) : System.identityHashCode(d)) * 31 + (dark ? 1 : 0);
        if (iv.getTag(TAG_ICON_STATE) instanceof Integer p && p == key) return;
        iv.setTag(TAG_ICON_STATE, key);
        if (bmp == null || bmp.isRecycled() || bmp.getWidth() < 4 || bmp.getHeight() < 4) {
            iv.clearColorFilter();
            return;
        }
        int tint = BoneBitmapContrast.monochromeTintColor(bmp, dark);
        if (tint != 0) iv.setColorFilter(new PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN));
        else iv.clearColorFilter();
    }

    private static boolean isAboveSuggestionItems(RecyclerView list, float y) {
        int minTop = Integer.MAX_VALUE;
        for (int i = 0; i < list.getChildCount(); i++) {
            View c = list.getChildAt(i);
            if (c.getVisibility() == View.VISIBLE) minTop = Math.min(minTop, c.getTop());
        }
        return minTop == Integer.MAX_VALUE || y < minTop;
    }

    private int imeBottom() {
        WindowInsetsCompat i = ViewCompat.getRootWindowInsets(mChromeView);
        return i == null ? 0 : i.getInsets(WindowInsetsCompat.Type.ime()).bottom;
    }

    private boolean keyboardShowing() {
        WindowInsetsCompat i = ViewCompat.getRootWindowInsets(mChromeView);
        return i != null && i.isVisible(WindowInsetsCompat.Type.ime());
    }

    private int navBarBottom() {
        WindowInsetsCompat i = ViewCompat.getRootWindowInsets(mChromeView);
        return i == null ? 0 : i.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom;
    }
}
