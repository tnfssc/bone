// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.shell;

import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;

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
import org.chromium.chrome.browser.toolbar.ToolbarManager;
import org.chromium.chrome.browser.toolbar.top.ToolbarPhone;
import org.chromium.components.omnibox.AutocompleteInput;
import org.chromium.components.omnibox.OmniboxFocusReason;
import org.chromium.ui.KeyboardVisibilityDelegate;
import org.chromium.ui.insets.InsetObserver;

import java.util.List;

/** Search overlay lifecycle, 120Hz IME lockstep, dark scrim, and rounded omnibox pill styling. */
@NullMarked
public final class BoneSearchController {
    private final ChromeActivity mActivity;
    private final LayoutManagerImpl mLayouts;
    private final View mToolbar, mControls, mUrlBar;
    private final BoneChromeView mChromeView;
    private final @Nullable InsetObserver mInsetObserver;
    private final float mDp;

    private static final int TAG_SUG_THEME = 0x5B0E0001;
    private static final int TAG_SUG_BG = 0x5B0E0002;

    private boolean mOpen, mSawKeyboard, mOutlineInstalled, mHoldingNewTabVeil, mImeHiding;
    private int mImeAnimUpper;
    private long mOpenAtMs;
    private @Nullable View mScrim, mWiredSuggestions;
    private @Nullable RecyclerView mStyledList;
    private @Nullable ViewGroup mWatchedParent;
    private @Nullable LayoutStateObserver mPendingSearch;
    private @Nullable UrlFocusChangeListener mFocusListener;
    private @Nullable OmniboxStub mOmnibox;
    private KeyboardVisibilityDelegate.@Nullable KeyboardVisibilityListener mKbListener;

    private final Runnable mDismissIfKbHidden = this::dismissIfKbHidden;
    private final Runnable mReleaseVeil = this::fadeOutNewTabVeil;
    private final ViewTreeObserver.OnPreDrawListener mSuggestionsPreDraw = () -> {
        if (mOpen && mStyledList != null && mStyledList.isAttachedToWindow()) {
            for (int i = 0; i < mStyledList.getChildCount(); i++) {
                styleSuggestionCard(mStyledList.getChildAt(i));
            }
        }
        return true;
    };

    private void dismissIfKbHidden() {
        if (mOpen && mSawKeyboard && !kbShowing() && mChromeView.hasWindowFocus()
                && !BoneSuggestions.isKeyboardHiddenByScroll()
                && SystemClock.uptimeMillis() - mOpenAtMs > 320L) {
            dismissSearch();
        }
    }

    private final InsetObserver.WindowInsetsAnimationListener mImeAnim =
            new InsetObserver.WindowInsetsAnimationListener() {
                @Override public void onPrepare(WindowInsetsAnimationCompat anim) {
                    if ((anim.getTypeMask() & WindowInsetsCompat.Type.ime()) != 0) mImeHiding = kbShowing();
                }
                @Override public void onStart(WindowInsetsAnimationCompat anim, WindowInsetsAnimationCompat.BoundsCompat b) {
                    if ((anim.getTypeMask() & WindowInsetsCompat.Type.ime()) == 0) return;
                    mImeAnimUpper = b.getUpperBound().bottom;
                }
                @Override public void onProgress(WindowInsetsCompat in, List<WindowInsetsAnimationCompat> running) {
                    if (!mOpen) return;
                    int ime = in.getInsets(WindowInsetsCompat.Type.ime()).bottom;
                    int dockBot = BoneBar.dockInsets(mControls).totalBottom();
                    int lift = Math.max(dockBot, ime);
                    BoneImeSync.setOverrideHeight(mControls, lift);
                    View sug = findSuggestions();
                    if (sug != null && mImeAnimUpper > dockBot) {
                        sug.setTranslationY(mImeHiding ? Math.max(0, mImeAnimUpper - lift) : 0f);
                    }
                }
                @Override public void onEnd(WindowInsetsAnimationCompat anim) {
                    if ((anim.getTypeMask() & WindowInsetsCompat.Type.ime()) == 0) return;
                    View sug = findSuggestions();
                    if (sug != null) sug.setTranslationY(0f);
                    if (mOpen && !kbShowing() && BoneSuggestions.isKeyboardHiddenByScroll()) {
                        BoneImeSync.setOverrideHeight(mControls, BoneBar.dockInsets(mControls).totalBottom());
                    } else {
                        BoneImeSync.clearOverride(mControls);
                    }
                    if (mOpen && mSawKeyboard && !kbShowing() && !BoneSuggestions.isKeyboardHiddenByScroll()) {
                        mToolbar.postDelayed(mDismissIfKbHidden, 120L);
                    }
                }
            };

    public BoneSearchController(
            ChromeActivity ca, LayoutManagerImpl layouts, View toolbar, View controls,
            View urlBar, BoneChromeView chromeView) {
        mActivity = ca;
        mLayouts = layouts;
        mToolbar = toolbar;
        mControls = controls;
        mUrlBar = urlBar;
        mChromeView = chromeView;
        mDp = ca.getResources().getDisplayMetrics().density;
        mInsetObserver = ca.getWindowAndroid() != null ? ca.getWindowAndroid().getInsetObserver() : null;
    }

    public void attach() {
        ToolbarManager tm = mActivity.getToolbarManager();
        mOmnibox = tm != null ? tm.getOmniboxStub() : null;
        if (mOmnibox != null) {
            mFocusListener = this::onOmniboxFocusChanged;
            mOmnibox.addUrlFocusChangeListener(mFocusListener);
        }
        if (mInsetObserver != null) mInsetObserver.addWindowInsetsAnimationListener(mImeAnim);
        mKbListener = new KeyboardVisibilityDelegate.KeyboardVisibilityListener() {
            @Override public void keyboardObscuringChanged(boolean showing) {
                if (!mOpen) return;
                if (showing) {
                    mSawKeyboard = true;
                    BoneSuggestions.clearKeyboardHiddenByScroll();
                    BoneImeSync.clearOverride(mControls);
                    mToolbar.removeCallbacks(mDismissIfKbHidden);
                    BoneImeSync.refresh(mControls);
                } else if (mSawKeyboard) {
                    if (BoneSuggestions.isKeyboardHiddenByScroll()) {
                        BoneImeSync.setOverrideHeight(mControls, BoneBar.dockInsets(mControls).totalBottom());
                    }
                    mToolbar.removeCallbacks(mDismissIfKbHidden);
                    mToolbar.postDelayed(mDismissIfKbHidden, 150L);
                }
            }
        };
        KeyboardVisibilityDelegate.getInstance().addKeyboardVisibilityListener(mKbListener);
        if (mControls.getParent() instanceof ViewGroup parent) {
            mWatchedParent = parent;
            parent.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
                @Override public void onChildViewAdded(View p, View c) {
                    if (mOpen) mToolbar.post(BoneSearchController.this::styleSearchPill);
                }
                @Override public void onChildViewRemoved(View p, View c) {}
            });
        }
        mToolbar.getViewTreeObserver().addOnPreDrawListener(mSuggestionsPreDraw);
        if (mOmnibox != null && mOmnibox.isUrlBarFocused()) onOmniboxFocusChanged(true);
        else BoneBar.setSearchVisible(mToolbar, false);
    }

    public void destroy() {
        cancelPendingSearch();
        mToolbar.removeCallbacks(mDismissIfKbHidden);
        mToolbar.removeCallbacks(mReleaseVeil);
        mToolbar.getViewTreeObserver().removeOnPreDrawListener(mSuggestionsPreDraw);
        if (mWatchedParent != null) { mWatchedParent.setOnHierarchyChangeListener(null); mWatchedParent = null; }
        if (mScrim != null && mScrim.getParent() instanceof ViewGroup p) { p.removeView(mScrim); mScrim = null; }
        BoneImeSync.clearOverride(mControls);
        if (mOmnibox != null && mFocusListener != null) mOmnibox.removeUrlFocusChangeListener(mFocusListener);
        if (mInsetObserver != null) mInsetObserver.removeWindowInsetsAnimationListener(mImeAnim);
        if (mKbListener != null) KeyboardVisibilityDelegate.getInstance().removeKeyboardVisibilityListener(mKbListener);
        BoneImeSync.unbind(mControls);
    }

    public boolean isOpen() { return mOpen; }

    public void cancelPendingSearch() {
        if (mPendingSearch != null) { mLayouts.removeObserver(mPendingSearch); mPendingSearch = null; }
        if (!mOpen) hideScrim();
    }

    public void openSearch(boolean newTab, @Nullable String text) {
        if (mActivity.getToolbarManager() == null) return;
        mOpenAtMs = SystemClock.uptimeMillis();
        mToolbar.removeCallbacks(mDismissIfKbHidden);
        if (mLayouts.getActiveLayoutType() != LayoutType.BROWSING || mLayouts.isLayoutStartingToShow(LayoutType.BROWSING)) {
            if (mLayouts.getActiveLayoutType() == LayoutType.BONE_SWITCHER) {
                BoneSwitcherLayout.exitImmediatelyForSearch(mLayouts);
            }
            cancelPendingSearch();
            showScrim();
            mPendingSearch = new LayoutStateObserver() {
                @Override public void onFinishedShowing(@LayoutType int type) {
                    if (type != LayoutType.BROWSING) return;
                    if (mPendingSearch != null) { mLayouts.removeObserver(mPendingSearch); mPendingSearch = null; }
                    beginSearchNow(newTab, text);
                }
            };
            mLayouts.addObserver(mPendingSearch);
            return;
        }
        cancelPendingSearch();
        showScrim();
        beginSearchNow(newTab, text);
    }

    private void beginSearchNow(boolean newTab, @Nullable String text) {
        ToolbarManager tm = mActivity.getToolbarManager();
        if (tm == null || !mActivity.areTabModelsInitialized()) { hideScrim(); return; }
        var sel = mActivity.getTabModelSelector();
        sel.getModel(false).commitAllTabClosures();
        Tab tab = sel.getCurrentTab();
        if (tab == null) {
            if (sel.getCurrentModel().isIncognito() && sel.getModel(false).getCount() > 0) {
                sel.selectModel(false);
                tab = sel.getCurrentTab();
            }
            if (tab == null) {
                BoneBrowser.openEmptyState(sel);
                tab = sel.getCurrentTab();
                if (tab == null) { hideScrim(); return; }
            }
        }
        boolean inNewTab = newTab && !BoneBrowser.isEmptyState(tab);
        if (inNewTab) {
            Tab cap = tab;
            mToolbar.post(() -> BoneThumbnails.capture(mActivity.getTabContentManager(), cap));
        }
        BoneOmnibox.setNewTabSearch(inNewTab);
        AutocompleteInput input = new AutocompleteInput(OmniboxFocusReason.OMNIBOX_TAP);
        if (text != null) input.setUserText(text);
        else if (inNewTab) input.setUserText("");

        mOpen = true;
        BoneBar.setSearchVisible(mToolbar, true);
        mChromeView.setSearchActive(true);
        styleSearchPill();
        tm.beginFuseboxInput(input);
        mUrlBar.requestFocus();
        KeyboardVisibilityDelegate.getInstance().showKeyboard(mUrlBar);
    }

    public void dismissSearch() {
        cancelPendingSearch();
        ToolbarManager tm = mActivity.getToolbarManager();
        if (tm != null) tm.endFuseboxInput();
        if (mUrlBar.hasFocus()) mUrlBar.clearFocus();
        if (mOpen) {
            mOpen = mSawKeyboard = false;
            BoneOmnibox.setNewTabSearch(false);
            BoneImeSync.clearOverride(mControls);
            BoneBar.setSearchVisible(mToolbar, false);
            mChromeView.setSearchActive(false);
            hideScrim();
        }
    }

    private void onOmniboxFocusChanged(boolean hasFocus) {
        mToolbar.removeCallbacks(mDismissIfKbHidden);
        BoneSuggestions.clearKeyboardHiddenByScroll();
        if (hasFocus) {
            mOpen = true;
            mHoldingNewTabVeil = false;
            mToolbar.removeCallbacks(mReleaseVeil);
            mSawKeyboard = kbShowing();
            showScrim();
            BoneBar.setSearchVisible(mToolbar, true);
            mChromeView.setSearchActive(true);
            mControls.setVisibility(View.VISIBLE);
            mControls.setAlpha(1f);
            mToolbar.setVisibility(View.VISIBLE);
            mToolbar.setAlpha(1f);
            styleSearchPill();
            BoneImeSync.refresh(mControls);
            mToolbar.post(() -> { BoneImeSync.refresh(mControls); styleSearchPill(); });
        } else {
            boolean holdVeil = BoneOmnibox.consumeRecentNewTabLoad();
            mOpen = mSawKeyboard = false;
            BoneOmnibox.setNewTabSearch(false);
            BoneImeSync.clearOverride(mControls);
            View sug = findSuggestions();
            if (sug != null) sug.setTranslationY(0f);
            BoneBar.setSearchVisible(mToolbar, false);
            mChromeView.setSearchActive(false);
            if (holdVeil && mScrim != null) {
                mHoldingNewTabVeil = true;
                mScrim.animate().cancel();
                mScrim.setClickable(false);
                mScrim.setBackgroundColor(isIncognito() ? 0xFF120B20
                        : (BoneTheme.isNightMode(mActivity) ? 0xFF0E0E12 : 0xFFF5F5F8));
                mScrim.setVisibility(View.VISIBLE);
                mScrim.setAlpha(1f);
                mToolbar.removeCallbacks(mReleaseVeil);
                mToolbar.postDelayed(mReleaseVeil, 360L);
            } else {
                hideScrim();
            }
        }
    }

    public void onNewTabPainted() {
        if (!mHoldingNewTabVeil) return;
        mToolbar.removeCallbacks(mReleaseVeil);
        mToolbar.post(mReleaseVeil);
    }

    private void fadeOutNewTabVeil() {
        if (!mHoldingNewTabVeil) return;
        mHoldingNewTabVeil = false;
        View scrim = mScrim;
        if (scrim == null) return;
        scrim.animate().cancel();
        scrim.animate().alpha(0f).setDuration(110L).withEndAction(() -> {
            if (!mOpen && !mHoldingNewTabVeil) {
                scrim.setVisibility(View.GONE);
                scrim.setAlpha(0f);
            }
        }).start();
    }

    private boolean kbShowing() {
        android.view.WindowInsets in = mChromeView.getRootWindowInsets();
        return in != null && in.isVisible(android.view.WindowInsets.Type.ime());
    }

    private boolean isIncognito() {
        return mActivity.areTabModelsInitialized() && mActivity.getTabModelSelector().isIncognitoSelected();
    }

    private void showScrim() {
        if (!(mControls.getParent() instanceof ViewGroup parent)) return;
        if (mScrim == null) {
            mScrim = new View(mActivity);
            mScrim.setClickable(true);
            mScrim.setOnClickListener(v -> dismissSearch());
            parent.addView(mScrim, scrimTargetIndex(parent), new FrameLayout.LayoutParams(-1, -1));
        } else {
            ensureScrimBehind(parent);
        }
        mScrim.animate().cancel();
        mScrim.setClickable(true);
        mScrim.setBackgroundColor(isIncognito() ? 0xDC120B20 : 0xCC0A0A10);
        mScrim.setVisibility(View.VISIBLE);
        mScrim.setAlpha(1f);
    }

    private int scrimTargetIndex(ViewGroup parent) {
        int idx = Math.max(0, parent.indexOfChild(mControls));
        View sug = findSuggestions();
        while (sug != null && sug.getParent() != parent && sug.getParent() instanceof View pv) sug = pv;
        if (sug != null) {
            int si = parent.indexOfChild(sug);
            if (si >= 0) idx = Math.min(idx, si);
        }
        return idx;
    }

    private void ensureScrimBehind(ViewGroup parent) {
        if (mScrim == null || mScrim.getParent() != parent) return;
        int cur = parent.indexOfChild(mScrim), want = scrimTargetIndex(parent);
        if (cur > want) {
            parent.removeView(mScrim);
            parent.addView(mScrim, want, new FrameLayout.LayoutParams(-1, -1));
        }
    }

    private void hideScrim() {
        mHoldingNewTabVeil = false;
        mToolbar.removeCallbacks(mReleaseVeil);
        if (mScrim != null) { mScrim.animate().cancel(); mScrim.setVisibility(View.GONE); mScrim.setAlpha(0f); }
    }

    private void styleSearchPill() {
        boolean inc = isIncognito();
        boolean dark = inc || BoneTheme.isNightMode(mActivity);
        int fill = inc ? 0xFF231A35 : (dark ? 0xFF1C1C25 : 0xFFF5F5F8);
        mControls.setBackgroundColor(Color.TRANSPARENT);
        View tc = mControls.findViewById(R.id.toolbar_container);
        if (tc != null) tc.setBackgroundColor(Color.TRANSPARENT);
        View hairline = mControls.findViewById(R.id.toolbar_hairline);
        if (hairline != null) hairline.setAlpha(0f);
        if (mToolbar instanceof ToolbarPhone tp) tp.getBackgroundDrawable().setColor(Color.TRANSPARENT);

        int side = Math.round(12f * mDp), vert = Math.round(4f * mDp);
        mToolbar.setBackground(new InsetDrawable(BoneUiKit.roundedRect(fill, 0, 0, 100f * mDp), side, vert, side, vert));
        mToolbar.setForeground(null);
        mToolbar.setElevation(8f * mDp);
        if (!mOutlineInstalled) {
            mOutlineInstalled = true;
            mToolbar.setClipToOutline(true);
            mToolbar.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View v, Outline o) {
                    if (v.getWidth() > side * 2 && v.getHeight() > vert * 2) {
                        o.setRoundRect(side, vert, v.getWidth() - side, v.getHeight() - vert, (v.getHeight() - 2f * vert) * 0.5f);
                    }
                }
            });
        }
        View locBg = mToolbar.findViewById(R.id.location_bar_background_view);
        if (locBg != null) { locBg.setAlpha(0f); locBg.setVisibility(View.GONE); }
        View locBar = mToolbar.findViewById(R.id.location_bar);
        if (locBar != null) {
            locBar.setBackgroundColor(Color.TRANSPARENT);
            int tw = mToolbar.getWidth();
            int ws = Math.max(0, Math.round(24f * mDp) - locBar.getLeft());
            int we = Math.max(0, Math.round(16f * mDp) - (tw > 0 ? Math.max(0, tw - locBar.getRight()) : 0));
            if (locBar.getPaddingStart() != ws || locBar.getPaddingEnd() != we) {
                locBar.setPaddingRelative(ws, locBar.getPaddingTop(), we, locBar.getPaddingBottom());
            }
            if (locBar.findViewById(R.id.location_bar_status_icon) instanceof ImageView iv) {
                BoneUiKit.fixMonochromeIconContrast(iv, dark);
            }
        }

        View sug = findSuggestions();
        if (sug != null) {
            if (mControls.getParent() instanceof ViewGroup parent) ensureScrimBehind(parent);
            wireSuggestions(sug);
        }
    }

    private @Nullable View findSuggestions() {
        if (!(mControls.getParent() instanceof ViewGroup parent)) return null;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View c = parent.getChildAt(i);
            if (c instanceof OmniboxSuggestionsContainer) return c;
            if (c instanceof ViewGroup g) {
                for (int j = 0; j < g.getChildCount(); j++) {
                    if (g.getChildAt(j) instanceof OmniboxSuggestionsContainer osc) return osc;
                }
            }
        }
        return null;
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void wireSuggestions(View sug) {
        sug.setBackgroundColor(Color.TRANSPARENT);
        RecyclerView rv = null;
        if (sug instanceof ViewGroup g) {
            for (int i = 0; i < g.getChildCount(); i++) {
                if (g.getChildAt(i) instanceof RecyclerView r) {
                    r.setBackgroundColor(Color.TRANSPARENT);
                    rv = r;
                }
            }
        }
        if (rv != null && mStyledList != rv) {
            mStyledList = rv;
            rv.setClipToPadding(false);
            rv.setVerticalFadingEdgeEnabled(true);
            rv.setFadingEdgeLength(Math.round(24f * mDp));
            rv.addOnChildAttachStateChangeListener(new RecyclerView.OnChildAttachStateChangeListener() {
                @Override public void onChildViewAttachedToWindow(View v) {
                    styleSuggestionCard(v);
                    v.post(() -> styleSuggestionCard(v));
                }
                @Override public void onChildViewDetachedFromWindow(View v) {}
            });
        }
        if (rv != null) {
            int wantBot = Math.round(6f * mDp);
            if (rv.getPaddingBottom() < wantBot) {
                rv.setPaddingRelative(rv.getPaddingStart(), rv.getPaddingTop(), rv.getPaddingEnd(), wantBot);
            }
        }
        View del = mToolbar.findViewById(R.id.delete_button);
        if (del != null && del.getTag(TAG_SUG_THEME) == null) {
            del.setTag(TAG_SUG_THEME, Boolean.TRUE);
            del.setOnTouchListener((v, e) -> {
                if (e.getActionMasked() == MotionEvent.ACTION_UP && mOpen && !kbShowing()) {
                    BoneSuggestions.clearKeyboardHiddenByScroll();
                    BoneImeSync.clearOverride(mControls);
                    mUrlBar.requestFocus();
                    KeyboardVisibilityDelegate.getInstance().showKeyboard(mUrlBar);
                }
                return false;
            });
        }
        if (mStyledList != null && mStyledList.isAttachedToWindow()) {
            for (int i = 0; i < mStyledList.getChildCount(); i++) styleSuggestionCard(mStyledList.getChildAt(i));
        }
        if (mWiredSuggestions == sug) return;
        mWiredSuggestions = sug;
        float slop = ViewConfiguration.get(mActivity).getScaledTouchSlop();
        sug.setOnTouchListener(makeBlankTapDismiss(slop, null));
        if (rv != null) rv.setOnTouchListener(makeBlankTapDismiss(slop, rv));
    }

    private void styleSuggestionCard(View child) {
        boolean isSug = child instanceof BaseSuggestionView;
        if (!isSug && !(child instanceof RecyclerView)) return;
        boolean inc = isIncognito(), night = BoneTheme.isNightMode(mActivity);
        int key = inc ? 2 : (night ? 1 : 0);
        if (child.getLayoutParams() instanceof ViewGroup.MarginLayoutParams lp) {
            int s = Math.round(12f * mDp), v = Math.round(3f * mDp);
            if (lp.leftMargin != s || lp.topMargin != v || lp.rightMargin != s || lp.bottomMargin != v) {
                lp.setMargins(s, v, s, v);
                child.setLayoutParams(lp);
            }
        }
        if (isSug) {
            int endP = Math.round(8f * mDp);
            if (child.getPaddingStart() != 0 || child.getPaddingEnd() != endP) {
                child.setPaddingRelative(0, child.getPaddingTop(), endP, child.getPaddingBottom());
            }
            if (child instanceof BaseSuggestionView<?> bsv) {
                if (bsv.decorationIcon.getBackground() != null) bsv.decorationIcon.setBackground(null);
                BoneUiKit.fixMonochromeIconContrast(bsv.decorationIcon, night || inc);
            }
        }
        if (!(child.getTag(TAG_SUG_THEME) instanceof Integer t && t == key && child.getBackground() == child.getTag(TAG_SUG_BG))) {
            int fill = inc ? 0xFF231A35 : (night ? 0xFF1C1C25 : 0xFFFFFFFF);
            int stroke = inc ? 0x26C4A7FF : (night ? 0x1AFFFFFF : 0x14000000);
            int ripple = (night || inc) ? 0x24FFFFFF : 0x14000000;
            child.setClipToOutline(false);
            Drawable bg = BoneUiKit.ripple(fill, stroke, Math.max(1, Math.round(mDp)), 16f * mDp, ripple);
            child.setBackground(bg);
            child.setTag(TAG_SUG_THEME, key);
            child.setTag(TAG_SUG_BG, bg);
        }
    }

    private View.OnTouchListener makeBlankTapDismiss(float slop, @Nullable RecyclerView list) {
        return new View.OnTouchListener() {
            float dx, dy; boolean arm;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (!mOpen) return false;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN -> {
                        dx = e.getX(); dy = e.getY();
                        arm = list == null || isAboveSuggestionItems(list, dy);
                    }
                    case MotionEvent.ACTION_MOVE -> { if (arm && Math.hypot(e.getX() - dx, e.getY() - dy) > slop) arm = false; }
                    case MotionEvent.ACTION_UP -> {
                        boolean ok = arm && (list == null || isAboveSuggestionItems(list, e.getY()));
                        arm = false;
                        if (ok) { dismissSearch(); return true; }
                    }
                    case MotionEvent.ACTION_CANCEL -> arm = false;
                }
                return false;
            }
        };
    }

    private static boolean isAboveSuggestionItems(RecyclerView list, float y) {
        int minTop = Integer.MAX_VALUE;
        for (int i = 0; i < list.getChildCount(); i++) {
            View c = list.getChildAt(i);
            if (c.getVisibility() == View.VISIBLE) minTop = Math.min(minTop, c.getTop());
        }
        return minTop == Integer.MAX_VALUE || y < minTop;
    }
}
