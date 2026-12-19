// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.app.Activity;
import android.graphics.Color;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.TextView;

import org.chromium.base.Callback;
import org.chromium.bone.qr.BoneQrScanner;
import org.chromium.bone.qr.BoneQrSheet;
import org.chromium.bone.shell.BoneChromeView;
import org.chromium.bone.shell.BoneControlCenter;
import org.chromium.bone.shell.BoneDockView;
import org.chromium.bone.shell.BoneSearchController;
import org.chromium.bone.shell.BoneSiteControls;
import org.chromium.bone.shell.ShellStateReducer;
import org.chromium.bone.switcher.BonePinStore;
import org.chromium.bone.switcher.DeckGeometry;
import org.chromium.bone.ui.BoneAccent;
import org.chromium.bone.ui.BoneFormatters;
import org.chromium.bone.ui.BoneHaptics;
import org.chromium.bone.ui.BoneIconDrawable.Glyph;
import org.chromium.bone.ui.BoneMenu;
import org.chromium.bone.ui.BoneTheme;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.chrome.R;
import org.chromium.chrome.browser.ActivityTabProvider;
import org.chromium.chrome.browser.app.ChromeActivity;
import org.chromium.chrome.browser.compositor.layouts.LayoutManagerImpl;
import org.chromium.chrome.browser.incognito.IncognitoUtils;
import org.chromium.chrome.browser.layouts.LayoutStateProvider.LayoutStateObserver;
import org.chromium.chrome.browser.layouts.LayoutType;
import org.chromium.chrome.browser.lifecycle.DestroyObserver;
import org.chromium.chrome.browser.profiles.Profile;
import org.chromium.chrome.browser.settings.SettingsNavigationFactory;
import org.chromium.chrome.browser.share.ShareDelegate;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.chrome.browser.tab.TabCreationState;
import org.chromium.chrome.browser.tab.TabLaunchType;
import org.chromium.chrome.browser.tab.TabSelectionType;
import org.chromium.chrome.browser.tabmodel.TabClosureParams;
import org.chromium.chrome.browser.tabmodel.TabModel;
import org.chromium.chrome.browser.tabmodel.TabModelObserver;
import org.chromium.chrome.browser.tabmodel.TabModelSelector;
import org.chromium.chrome.browser.tabmodel.TabModelUtils;
import org.chromium.chrome.browser.toolbar.ControlContainer;
import org.chromium.chrome.browser.ui.RootUiCoordinator;
import org.chromium.chrome.browser.ui.messages.snackbar.Snackbar;
import org.chromium.chrome.browser.ui.messages.snackbar.SnackbarManager.SnackbarController;
import org.chromium.chrome.browser.ui.system.StatusBarColorController;
import org.chromium.components.browser_ui.widget.gesture.SwipeGestureListener.SwipeHandler;
import org.chromium.components.browser_ui.widget.scrim.ScrimManager;
import org.chromium.components.embedder_support.util.UrlUtilities;
import org.chromium.components.security_state.ConnectionSecurityLevel;
import org.chromium.components.security_state.SecurityStateModel;
import org.chromium.content_public.browser.GestureListenerManager;
import org.chromium.content_public.browser.GestureStateListener;
import org.chromium.content_public.browser.LoadUrlParams;
import org.chromium.content_public.browser.NavigationController;
import org.chromium.content_public.browser.NavigationEntry;
import org.chromium.content_public.browser.NavigationHandle;
import org.chromium.content_public.browser.WebContents;
import org.chromium.ui.base.Clipboard;
import org.chromium.ui.base.PageTransition;
import org.chromium.url.GURL;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/**
 * Activity shell coordinator wiring Bone's floating chrome ({@link BoneChromeView}), 120Hz search
 * ({@link BoneSearchController}), Control Center, QR flow, and empty-state lifecycle to one
 * {@link ChromeActivity}.
 */
@NullMarked
public final class BoneBrowser implements BoneChromeView.Host {
    private static final String EMPTY_STATE_URL = "chrome-native://newtab/";
    private static final long SETTLED_CAPTURE_DELAY_MS = 350;
    private static final WeakHashMap<Activity, BoneBrowser> sBrowsers = new WeakHashMap<>();

    private final ChromeActivity mActivity;
    private final LayoutManagerImpl mLayouts;
    private final View mToolbar;
    private final ActivityTabProvider mTabProvider;
    private final RootUiCoordinator mRoot;
    private final List<Runnable> mOnDestroy = new ArrayList<>();

    private @Nullable TextView mUrlText;
    private @Nullable BoneChromeView mChromeView;
    private @Nullable BoneSearchController mSearch;
    private @Nullable BoneQrSheet mQrSheet;
    private @Nullable BoneControlCenter mControlCenter;
    private @Nullable BoneMenu mActiveMenu;
    private @Nullable GestureListenerManager mScrollManager;
    private boolean mSwitcherStatusDark;
    private int mLastPreviewTabId = Tab.INVALID_TAB_ID, mLastSlideIncomingId = Tab.INVALID_TAB_ID;
    private BoneDockView.@Nullable TabPreview mLastSlidePreview;

    private final Runnable mPinsListener = this::onPinsChanged;
    private final Runnable mAccentListener = this::onAccentChanged;
    private final Runnable mSettledCapture = this::runSettledCapture;

    private void onPinsChanged() {
        mToolbar.post(
                () -> {
                    if (mActivity.isActivityFinishingOrDestroyed()) return;
                    updateChrome();
                    updateTabCount();
                });
    }

    private void onAccentChanged() {
        mToolbar.post(
                () -> {
                    if (!mActivity.isActivityFinishingOrDestroyed() && mChromeView != null) {
                        mChromeView.refreshAccent();
                    }
                });
    }

    private void runSettledCapture() {
        if (mActivity.isActivityFinishingOrDestroyed()
                || (mSearch != null && mSearch.isOpen())
                || mLayouts.getActiveLayoutType() != LayoutType.BROWSING) {
            return;
        }
        Tab tab = currentTab();
        BoneThumbnails.capture(mActivity.getTabContentManager(), tab);
        if (mActivity.areTabModelsInitialized()) {
            BoneThumbnails.prewarmNeighbors(
                    mActivity.getTabContentManager(), mActivity.getTabModelSelector(), tab);
        }
    }

    private final GestureStateListener mScrollListener =
            new GestureStateListener() {
                @Override
                public void onScrollStarted(int y, int extentY, boolean up) {
                    if (mChromeView == null) return;
                    if (!up && y > 0) mChromeView.setScrollCollapsed(true);
                    else if (up) mChromeView.setScrollCollapsed(false);
                }

                @Override
                public void onVerticalScrollDirectionChanged(boolean up, float ratio) {
                    if (mChromeView != null) mChromeView.setScrollCollapsed(!up && ratio > 0.01f);
                }

                @Override
                public void onScrollEnded(int y, int extentY) {
                    if (mChromeView != null && y <= 24) mChromeView.setScrollCollapsed(false);
                }

                @Override
                public void onFlingEndGesture(int y, int extentY) {
                    if (mChromeView != null && y <= 24) mChromeView.setScrollCollapsed(false);
                }

                @Override
                public void onDestroyed() {
                    mScrollManager = null;
                }
            };

    private BoneBrowser(
            ChromeActivity activity, LayoutManagerImpl layouts, View toolbar, RootUiCoordinator root) {
        mActivity = activity;
        mLayouts = layouts;
        mToolbar = toolbar;
        mRoot = root;
        mTabProvider = activity.getActivityTabProvider();
    }

    public static void attach(
            ChromeActivity activity,
            LayoutManagerImpl layoutManager,
            View urlBar,
            @Nullable ControlContainer controlContainer,
            @Nullable SwipeHandler swipeHandler,
            RootUiCoordinator root) {
        if (controlContainer == null || !BoneBar.isInstalledIn(activity)) return;
        View controls = controlContainer.getView();
        View toolbar = controls.findViewById(R.id.toolbar);
        if (toolbar == null) return;
        BoneBrowser browser = new BoneBrowser(activity, layoutManager, toolbar, root);
        sBrowsers.put(activity, browser);
        browser.init(controls, urlBar, swipeHandler);
    }

    private void init(View controls, View urlBar, @Nullable SwipeHandler swipeHandler) {
        mUrlText = urlBar instanceof TextView tv ? tv : null;
        mActivity
                .getLifecycleDispatcher()
                .register(
                        (DestroyObserver)
                                () -> {
                                    mToolbar.removeCallbacks(mSettledCapture);
                                    detachScrollListener();
                                    if (mQrSheet != null) {
                                        mQrSheet.dismiss();
                                        mQrSheet = null;
                                    }
                                    dismissControlCenter();
                                    BonePinStore.removeListener(mPinsListener);
                                    BoneAccent.removeListener(mAccentListener);
                                    dismissActiveMenu();
                                    BoneBar.setColorListener(mToolbar, null);
                                    BoneBar.unregisterToolbar(mToolbar);
                                    BoneSwitcherLayout.setProgressListener(mLayouts, null);
                                    if (mSearch != null) mSearch.destroy();
                                    for (Runnable undo : mOnDestroy) undo.run();
                                    mOnDestroy.clear();
                                    sBrowsers.remove(mActivity);
                                });

        View hairline = controls.findViewById(R.id.toolbar_hairline);
        if (hairline != null) hairline.setVisibility(View.GONE);
        View stockProgress = mActivity.findViewById(R.id.toolbar_progress_bar);
        if (stockProgress != null) {
            stockProgress.setAlpha(0f);
            stockProgress.setScaleY(0f);
            stockProgress.setVisibility(View.GONE);
            if (stockProgress.getParent() instanceof View pp) {
                pp.setAlpha(0f);
                pp.setScaleY(0f);
            }
        }

        mChromeView =
                BoneChromeView.attach(
                        this,
                        mToolbar,
                        controls,
                        mActivity.getBrowserControlsManager(),
                        mActivity.getFullscreenManager(),
                        mLayouts,
                        mActivity.getCompositorViewHolderSupplier().get(),
                        swipeHandler);
        if (mChromeView == null) return;

        mSearch = new BoneSearchController(mActivity, mLayouts, mToolbar, controls, urlBar, mChromeView);
        mSearch.attach();

        BoneBar.setColorListener(mToolbar, this::syncDockTheme);
        syncDockTheme();
        BonePinStore.addListener(mPinsListener);
        BoneAccent.addListener(mAccentListener);
        BoneSwitcherLayout.setProgressListener(mLayouts, this::onSwitcherProgress);

        if (mUrlText != null) {
            TextView tv = mUrlText;
            TextWatcher watcher =
                    new TextWatcher() {
                        @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
                        @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
                        @Override public void afterTextChanged(Editable s) { updateChrome(); }
                    };
            tv.addTextChangedListener(watcher);
            mOnDestroy.add(() -> tv.removeTextChangedListener(watcher));
        }

        ActivityTabProvider.ActivityTabTabObserver tabObserver =
                new ActivityTabProvider.ActivityTabTabObserver(mTabProvider, true) {
                    @Override
                    protected void onObservingDifferentTab(@Nullable Tab tab) {
                        dismissControlCenter();
                        attachScrollListener(tab);
                        if (mChromeView != null) {
                            if (tab != null && mLayouts.getActiveLayoutType() != LayoutType.TOOLBAR_SWIPE) {
                                mChromeView.clearTabSwipe();
                            }
                            mChromeView.clearManualHide();
                            mChromeView.resetScrollCollapse();
                        }
                        syncLoadProgress(tab);
                        refreshNavAndChrome(true, true);
                    }

                    @Override
                    public void onContentChanged(Tab tab) {
                        attachScrollListener(tab);
                        if (mChromeView != null) mChromeView.resetScrollCollapse();
                        syncLoadProgress(tab);
                        syncDockTheme();
                    }

                    @Override
                    public void onPageLoadStarted(Tab tab, GURL url) {
                        onLoadBegan(tab);
                    }

                    @Override
                    public void onLoadStarted(Tab tab, boolean toDifferentDocument) {
                        if (toDifferentDocument) onLoadBegan(tab);
                        else refreshNavAndChrome(false, false);
                    }

                    @Override
                    public void onLoadProgressChanged(Tab tab, float progress) {
                        if (mChromeView != null) mChromeView.setLoadProgress(tab.isLoading(), progress);
                    }

                    @Override
                    public void onLoadStopped(Tab tab, boolean toDifferentDocument) {
                        if (mChromeView != null) mChromeView.setLoadProgress(false, 1f);
                        refreshNavAndChrome(false, true);
                    }

                    @Override public void onUrlUpdated(Tab tab) { refreshNavAndChrome(false, false); }
                    @Override public void onNavigationEntriesDeleted(Tab tab) { updateNav(); }
                    @Override public void onSSLStateUpdated(Tab tab) { updateChrome(); }
                    @Override public void onTitleUpdated(Tab tab) { if (tab.isNativePage()) updateChrome(); }

                    @Override
                    public void onDidFinishNavigationInPrimaryMainFrame(Tab tab, NavigationHandle nav) {
                        if (nav.hasCommitted()) {
                            dropEmptyStateEntry(tab);
                            if (mChromeView != null) mChromeView.resetScrollCollapse();
                        }
                        attachScrollListener(tab);
                        syncLoadProgress(tab);
                        updateTabCount();
                        refreshNavAndChrome(true, true);
                    }
                };
        mOnDestroy.add(tabObserver::destroy);

        LayoutStateObserver layoutObserver =
                new LayoutStateObserver() {
                    @Override
                    public void onStartedShowing(@LayoutType int type) {
                        if (type != LayoutType.BROWSING) {
                            dismissControlCenter();
                            if (mSearch != null) mSearch.cancelPendingSearch();
                        }
                        if (type == LayoutType.TOOLBAR_SWIPE) {
                            BoneThumbnails.capture(mActivity.getTabContentManager(), currentTab());
                            if (mChromeView != null) mChromeView.resetScrollCollapse();
                        }
                        updateNav();
                    }

                    @Override
                    public void onStartedHiding(@LayoutType int type) {
                        if (type == LayoutType.BONE_SWITCHER) setSwitcherStatusBar(false);
                    }

                    @Override
                    public void onFinishedShowing(@LayoutType int type) {
                        if (type == LayoutType.BROWSING) {
                            onSwitcherProgress(0f);
                            scheduleSettledCapture();
                        } else if (type == LayoutType.BONE_SWITCHER) {
                            setSwitcherStatusBar(true);
                        }
                        updateNav();
                    }
                };
        mLayouts.addObserver(layoutObserver);
        mOnDestroy.add(() -> mLayouts.removeObserver(layoutObserver));

        TabModelSelector selector = mActivity.getTabModelSelector();
        Callback<Integer> countChanged = ignored -> mToolbar.post(this::updateTabCount);
        for (TabModel model : selector.getModels()) {
            model.getTabCountSupplier().addSyncObserverAndPostIfNonNull(countChanged);
            mOnDestroy.add(() -> model.getTabCountSupplier().removeObserver(countChanged));
            TabModelObserver modelObserver =
                    new TabModelObserver() {
                        @Override
                        public void didAddTab(
                                Tab tab, @TabLaunchType int type, @TabCreationState int state, boolean sel) {
                            if (type == TabLaunchType.FROM_RESTORE) return;
                            Tab previous = model.getTabAt(model.index());
                            mToolbar.post(
                                    () ->
                                            TabModelUtils.runOnTabStateInitialized(
                                                    selector,
                                                    u -> settleAddedTab(model, tab, type, previous)));
                        }

                        @Override
                        public void tabClosureUndone(Tab tab) {
                            mToolbar.post(
                                    () -> {
                                        if (mActivity.isActivityFinishingOrDestroyed()) return;
                                        closeEmptyStates(model, tab);
                                        updateTabCount();
                                    });
                        }

                        @Override
                        public void tabRemoved(Tab tab) {
                            BonePinStore.onTabRemoved(tab.getId());
                            mToolbar.post(BoneBrowser.this::updateTabCount);
                        }
                    };
            model.addObserver(modelObserver);
            mOnDestroy.add(() -> model.removeObserver(modelObserver));
        }

        updateTabCount();
        updateNav();
        TabModelUtils.runOnTabStateInitialized(
                selector, unused -> mToolbar.post(() -> settleStartup(selector)));
    }

    // ---------------------------------------------------------------------------------------
    // BoneChromeView.Host implementation.

    @Override
    public BoneDockView.TabPreview currentPreview() {
        Tab tab = displayTab();
        if (tab == null) return new BoneDockView.TabPreview("", false, BoneChromeView.SECURITY_OK, true, false);
        String lbl = labelForTab(tab);
        if (lbl.isEmpty()
                && !isEmptyState(tab)
                && tab == mTabProvider.get()
                && mLayouts.getActiveLayoutType() == LayoutType.BROWSING
                && mUrlText != null) {
            lbl = mUrlText.getText().toString();
        }
        return new BoneDockView.TabPreview(
                lbl,
                true,
                lbl.isEmpty() ? BoneChromeView.SECURITY_OK : pillSecurity(tab),
                BoneSiteControls.isAdShieldActive(tab),
                BonePinStore.isTabPinned(tab));
    }

    @Override
    public BoneDockView.@Nullable TabPreview adjacentTab(int indexDelta) {
        if (!mActivity.areTabModelsInitialized()) return null;
        TabModel model = mActivity.getTabModelSelector().getCurrentModel();
        if (model == null) return null;
        int from = model.index();
        int to = from + indexDelta;
        if (from == TabModel.INVALID_TAB_INDEX || to < 0 || to >= model.getCount()) return null;
        return tabPreviewFor(model.getTabAt(to));
    }

    @Override public void onDomainTap() { openSearch(false, null); }
    @Override public boolean onDomainLongPress(View anchor) { if (mChromeView != null) showAddressMenu(mChromeView); return true; }
    @Override public void onNav() { navigate(); }
    @Override public boolean onNavLongPress(View anchor) { return showNavMenu(anchor); }
    @Override public void onTabs() { toggleSwitcher(); }
    @Override public boolean onTabsLongPress(View anchor) { return showTabsMenu(anchor); }
    @Override public void onPlus() { openSearch(true, null); }
    @Override public boolean onPlusLongPress(View anchor) { return showPlusMenu(anchor); }
    @Override public void onScan() { openQrScanner(); }
    @Override public void onMenu(View anchor) { openControlCenter(); }
    @Override public boolean onMenuLongPress(View anchor) { return showQuickMenu(anchor); }

    private void onLoadBegan(Tab tab) {
        if (mChromeView != null) {
            mChromeView.resetScrollCollapse();
            mChromeView.setLoadProgress(true, Math.max(0.08f, safeLoadProgress(tab)));
        }
        refreshNavAndChrome(false, false);
    }

    private void refreshNavAndChrome(boolean theme, boolean capture) {
        updateNav();
        updateChrome();
        if (theme) syncDockTheme();
        if (capture) scheduleSettledCapture();
    }

    private void updateChrome() {
        if (mChromeView != null) mChromeView.update();
    }

    private void attachScrollListener(@Nullable Tab tab) {
        WebContents contents = tab != null ? tab.getWebContents() : null;
        GestureListenerManager next =
                contents != null ? GestureListenerManager.fromWebContents(contents) : null;
        if (next == mScrollManager) return;
        detachScrollListener();
        if (next != null) {
            next.addListener(mScrollListener);
            mScrollManager = next;
        }
    }

    private void detachScrollListener() {
        if (mScrollManager != null) {
            mScrollManager.removeListener(mScrollListener);
            mScrollManager = null;
        }
    }

    private void syncDockTheme() {
        if (mChromeView == null) return;
        Tab tab = displayTab();
        if (tab != null && tab.isIncognitoBranded()) {
            mChromeView.setThemeColors(BoneDockView.PRIVATE_GLASS, true);
            return;
        }
        int upstream =
                tab == mTabProvider.get() && mLayouts.getActiveLayoutType() == LayoutType.BROWSING
                        ? BoneBar.pillColor(mToolbar)
                        : Color.TRANSPARENT;
        int color =
                Color.alpha(upstream) >= 220 && (tab == null || !isEmptyState(tab))
                        ? upstream
                        : (BoneTheme.isNightMode(mActivity)
                                ? BoneDockView.DARK_GLASS
                                : BoneDockView.LIGHT_GLASS);
        mChromeView.setThemeColors(color, false);
    }

    private BoneDockView.@Nullable TabPreview tabPreviewFor(@Nullable Tab tab) {
        if (tab == null || tab.isDestroyed() || tab.isClosing()) return null;
        String lbl = labelForTab(tab);
        return new BoneDockView.TabPreview(
                lbl,
                true,
                lbl.isEmpty() ? BoneChromeView.SECURITY_OK : pillSecurity(tab),
                BoneSiteControls.isAdShieldActive(tab),
                BonePinStore.isTabPinned(tab));
    }

    private void onSwitcherProgress(float sw) {
        DeckGeometry.DomainSlideResult slide = BoneSwitcherLayout.domainSlide(mLayouts);
        int previewId = slide != null ? slide.baseTabId : Tab.INVALID_TAB_ID;
        if (previewId != mLastPreviewTabId) {
            mLastPreviewTabId = previewId;
            syncDockTheme();
            updateChrome();
        }
        if (mChromeView != null) {
            if (slide != null) {
                BoneDockView.TabPreview incoming = null;
                if (slide.incomingTabId != Tab.INVALID_TAB_ID && mActivity.areTabModelsInitialized()) {
                    if (slide.incomingTabId != mLastSlideIncomingId || mLastSlidePreview == null) {
                        mLastSlideIncomingId = slide.incomingTabId;
                        mLastSlidePreview =
                                tabPreviewFor(mActivity.getTabModelSelector().getTabById(slide.incomingTabId));
                    }
                    incoming = mLastSlidePreview;
                } else {
                    mLastSlideIncomingId = Tab.INVALID_TAB_ID;
                    mLastSlidePreview = null;
                }
                mChromeView.setSwitcherDomainSlide(slide.progress, incoming);
            } else {
                mLastSlideIncomingId = Tab.INVALID_TAB_ID;
                mLastSlidePreview = null;
                mChromeView.clearSwitcherDomainSlide();
            }
            DeckGeometry.DockMotionResult m =
                    sw > 0.001f ? BoneSwitcherLayout.dockMotion(mLayouts) : null;
            if (m != null) mChromeView.setSwitcherMotion(m.sw, m.cardBottomDeltaY, m.cardScale, m.followX);
            else mChromeView.setSwitcherMotion(0f, 0f, 1f, 0f);
        }
        setSwitcherStatusBar(sw > ShellStateReducer.DARK_STATUS_BAR_SW);
    }

    private @Nullable Tab displayTab() {
        int previewId = BoneSwitcherLayout.previewTabId(mLayouts);
        if (previewId != Tab.INVALID_TAB_ID && mActivity.areTabModelsInitialized()) {
            Tab p = mActivity.getTabModelSelector().getTabById(previewId);
            if (p != null && !p.isDestroyed() && !p.isClosing()) return p;
        }
        return currentTab();
    }

    private void setSwitcherStatusBar(boolean dark) {
        if (dark == mSwitcherStatusDark) return;
        mSwitcherStatusDark = dark;
        StatusBarColorController sb = mRoot.getStatusBarColorController();
        if (dark) {
            sb.onScrimColorChanged(BoneSwitcherLayout.BACKGROUND);
        } else {
            ScrimManager scrims = mRoot.getScrimManagerSupplier().get();
            Integer scrim = scrims != null ? scrims.getStatusBarColorSupplier().get() : null;
            sb.onScrimColorChanged(scrim != null ? scrim : Color.TRANSPARENT);
        }
    }

    private void scheduleSettledCapture() {
        mToolbar.removeCallbacks(mSettledCapture);
        mToolbar.postDelayed(mSettledCapture, SETTLED_CAPTURE_DELAY_MS);
    }

    private int countRealTabs() {
        if (!mActivity.areTabModelsInitialized()) return 0;
        int total = 0;
        for (TabModel model : mActivity.getTabModelSelector().getModels()) {
            for (int i = 0; i < model.getCount(); i++) {
                Tab tab = model.getTabAt(i);
                if (tab != null && !tab.isClosing() && !isEmptyState(tab)) total++;
            }
        }
        return total;
    }

    private void updateTabCount() {
        if (mChromeView == null || mActivity.isActivityFinishingOrDestroyed()) return;
        mChromeView.setTabCount(countRealTabs());
    }

    private void syncLoadProgress(@Nullable Tab tab) {
        if (mChromeView == null) return;
        GURL pending = pendingOrVisibleUrl(tab);
        if (tab != null && !tab.isDestroyed() && tab.isLoading() && pending != null
                && !UrlUtilities.isNtpUrl(pending)) {
            mChromeView.setLoadProgress(true, Math.max(0.08f, safeLoadProgress(tab)));
        } else {
            mChromeView.setLoadProgress(false, 0f);
        }
    }

    private static float safeLoadProgress(@Nullable Tab tab) {
        return (tab == null || tab.isDestroyed() || tab.getWebContents() == null) ? 0f : tab.getProgress();
    }

    private static @Nullable GURL pendingOrVisibleUrl(@Nullable Tab tab) {
        if (tab == null) return null;
        WebContents c = tab.getWebContents();
        if (c != null) {
            NavigationEntry p = c.getNavigationController().getPendingEntry();
            if (p != null && p.getUrl().isValid() && !p.getUrl().isEmpty()) return p.getUrl();
            GURL v = c.getVisibleUrl();
            if (v != null && v.isValid() && !v.isEmpty()) return v;
        }
        return tab.getUrl();
    }

    private static String displayHost(@Nullable GURL url) {
        return (url == null || !url.isValid() || url.isEmpty() || UrlUtilities.isNtpUrl(url))
                ? ""
                : BoneFormatters.stripWww(url.getHost());
    }

    private void updateNav() {
        if (mChromeView == null) return;
        Tab tab = currentTab();
        int layout = mLayouts.getActiveLayoutType();
        boolean onPage = layout == LayoutType.BROWSING || layout == LayoutType.TOOLBAR_SWIPE;
        GURL pending = pendingOrVisibleUrl(tab);
        if (tab == null || !onPage || tab.isNativePage() || isEmptyState(tab)) {
            mChromeView.setNavState(BoneBar.NAV_RELOAD, false);
        } else if (tab.isLoading() && pending != null && !UrlUtilities.isNtpUrl(pending)) {
            mChromeView.setNavState(BoneBar.NAV_STOP, true);
        } else {
            mChromeView.setNavState(tab.canGoForward() ? BoneBar.NAV_FORWARD : BoneBar.NAV_RELOAD, true);
        }
    }

    private void navigate() {
        Tab tab = mTabProvider.get();
        if (tab == null) return;
        if (tab.isLoading()) tab.stopLoading();
        else if (isEmptyState(tab)) return;
        else if (tab.canGoForward()) tab.goForward();
        else tab.reload();
        updateNav();
    }

    private void toggleSwitcher() {
        if (mLayouts.getActiveLayoutType() == LayoutType.BONE_SWITCHER) {
            BoneSwitcherLayout.closeToCenteredCard(mLayouts);
        } else if (countRealTabs() == 0) {
            openSearch(true, null);
        } else {
            BoneThumbnails.capture(mActivity.getTabContentManager(), currentTab());
            mLayouts.showLayout(LayoutType.BONE_SWITCHER, true);
        }
    }

    private static String labelForTab(@Nullable Tab tab) {
        if (tab == null) return "";
        if (tab.isLoading()) {
            String pending = displayHost(pendingOrVisibleUrl(tab));
            if (!pending.isEmpty()) return pending;
        }
        if (isEmptyState(tab)) return "";
        if (tab.isNativePage() && !tab.getTitle().isEmpty()) return tab.getTitle();
        return displayHost(tab.getUrl());
    }

    private void openQrScanner() {
        BoneQrScanner.show(mActivity, mActivity.getWindowAndroid(), this::openScanned);
    }

    private void dismissActiveMenu() {
        if (mActiveMenu != null) {
            mActiveMenu.dismiss();
            mActiveMenu = null;
        }
    }

    private void dismissControlCenter() {
        if (mControlCenter != null) {
            BoneControlCenter cc = mControlCenter;
            mControlCenter = null;
            cc.dismiss();
        }
        if (mChromeView != null) mChromeView.setControlCenterOpen(false);
    }

    private void openControlCenter() {
        if (mActivity.isActivityFinishingOrDestroyed()) return;
        dismissActiveMenu();
        dismissControlCenter();
        mControlCenter =
                BoneControlCenter.show(
                        mActivity,
                        currentTab(),
                        mChromeView != null ? mChromeView.dock() : null,
                        new BoneControlCenter.Host() {
                            @Override public void onDockHandoff(boolean t) { if (mChromeView != null) mChromeView.setControlCenterOpen(t); }
                            @Override public void onPinsChanged() { updateChrome(); updateTabCount(); }
                            @Override public void onTabs() { toggleSwitcher(); }
                            @Override public void onDomainTap() { openSearch(false, null); }
                            @Override public void onNav() { navigate(); }
                            @Override public void onPlus() { openSearch(true, null); }
                            @Override public void onScanQr() { openQrScanner(); }
                            @Override public void onDismissed() { mControlCenter = null; if (mChromeView != null) mChromeView.setControlCenterOpen(false); }
                        });
        if (mControlCenter == null && mChromeView != null) mChromeView.setControlCenterOpen(false);
    }

    private void openSearch(boolean newTab, @Nullable String text) {
        if (mSearch != null) mSearch.openSearch(newTab, text);
    }

    private @Nullable Tab currentTab() {
        return mActivity.areTabModelsInitialized() ? mActivity.getTabModelSelector().getCurrentTab() : null;
    }

    // ---------------------------------------------------------------------------------------
    // Static entry points from upstream hooks & BoneSwitcherLayout.

    private static @Nullable BoneBrowser findBrowser(TabModelSelector selector) {
        for (BoneBrowser b : sBrowsers.values()) {
            if (b.mActivity.areTabModelsInitialized() && b.mActivity.getTabModelSelector() == selector) {
                return b;
            }
        }
        return null;
    }

    static boolean isIncognitoEnabled(TabModelSelector selector) {
        Profile regular = selector.getModel(false).getProfile();
        return regular != null && IncognitoUtils.isIncognitoModeEnabled(regular);
    }

    static BoneMenu.Builder populatePlusMenu(
            BoneMenu.Builder menu, TabModelSelector selector, Runnable onScan) {
        menu.add("New Tab", Glyph.PLUS, () -> openSearchFrom(selector, false));
        if (isIncognitoEnabled(selector)) {
            menu.add("New Private Tab", Glyph.PRIVATE, () -> openSearchFrom(selector, true));
        }
        return menu.add("Scan QR Code", Glyph.QR, onScan);
    }

    public static void openSearchFrom(TabModelSelector selector) {
        BoneBrowser browser = findBrowser(selector);
        if (browser != null) browser.openSearch(true, null);
    }

    public static void openSearchFrom(TabModelSelector selector, boolean incognito) {
        if (selector.isTabStateInitialized()) {
            if (incognito) {
                if (!isIncognitoEnabled(selector)) return;
                if (selector.getModel(true).getCount() == 0) {
                    selector.selectModel(true);
                    selector.getTabCreatorManager()
                            .getTabCreator(true)
                            .launchUrl(EMPTY_STATE_URL, TabLaunchType.FROM_CHROME_UI);
                    openSearchFrom(selector);
                    return;
                }
                if (!selector.getCurrentModel().isIncognito()) selector.selectModel(true);
            } else if (selector.getCurrentModel().isIncognito()) {
                selector.selectModel(false);
            }
        }
        openSearchFrom(selector);
    }

    public static void openScanFrom(TabModelSelector selector) {
        BoneBrowser browser = findBrowser(selector);
        if (browser != null) browser.openQrScanner();
    }

    public static void shareTabFrom(TabModelSelector selector, Tab tab) {
        BoneBrowser browser = findBrowser(selector);
        if (browser == null || browser.mActivity.isActivityFinishingOrDestroyed()) return;
        ShareDelegate share = browser.mActivity.getShareDelegateSupplier().get();
        if (share != null && !tab.isDestroyed()) {
            share.share(tab, false, ShareDelegate.ShareOrigin.TOP_TOOLBAR);
        }
    }

    public static void showSnackbarFrom(
            TabModelSelector selector, String message, @Nullable String actionText, @Nullable Runnable onAction) {
        BoneBrowser browser = findBrowser(selector);
        if (browser == null || browser.mActivity.isActivityFinishingOrDestroyed()) return;
        Snackbar sb =
                Snackbar.make(
                                message,
                                new SnackbarController() {
                                    @Override
                                    public void onAction(@Nullable Object data) {
                                        if (onAction != null) onAction.run();
                                    }
                                },
                                Snackbar.TYPE_ACTION,
                                Snackbar.UMA_UNKNOWN)
                        .setDuration(actionText != null ? 3_500 : 2_000);
        if (actionText != null) sb.setAction(actionText, null);
        browser.mActivity.getSnackbarManager().showSnackbar(sb);
    }

    public static boolean searchInsteadOfNtp(Activity activity, boolean incognito) {
        BoneBrowser browser = sBrowsers.get(activity);
        if (browser == null || !browser.mActivity.areTabModelsInitialized()) return false;
        TabModelSelector selector = browser.mActivity.getTabModelSelector();
        if (!selector.isTabStateInitialized()) return false;
        TabModel model = selector.getModel(incognito);
        if (model.getCount() == 0) {
            if (incognito) browser.searchOnNextTab(model);
            return false;
        }
        if (selector.getCurrentModel().isIncognito() != incognito) selector.selectModel(incognito);
        if (selector.getCurrentTab() == null) return false;
        browser.openSearch(true, null);
        return true;
    }

    private void searchOnNextTab(TabModel model) {
        TabModelObserver observer =
                new TabModelObserver() {
                    @Override
                    public void didAddTab(
                            Tab tab, @TabLaunchType int type, @TabCreationState int state, boolean sel) {
                        model.removeObserver(this);
                        mToolbar.post(
                                () -> {
                                    if (!mActivity.isActivityFinishingOrDestroyed()
                                            && currentTab() == tab
                                            && isEmptyState(tab)) {
                                        openSearch(true, null);
                                    }
                                });
                    }
                };
        model.addObserver(observer);
        mOnDestroy.add(() -> model.removeObserver(observer));
    }

    // ---------------------------------------------------------------------------------------
    // QR results & long-press menus.

    private void openScanned(String text) {
        if (mActivity.isActivityFinishingOrDestroyed()) return;
        if (mQrSheet != null) {
            mQrSheet.dismiss();
            mQrSheet = null;
        }
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            showSnackbarFrom(mActivity.getTabModelSelector(), "Empty QR code", null, null);
            return;
        }
        Tab current = currentTab();
        TabModel model =
                mActivity.areTabModelsInitialized() ? mActivity.getTabModelSelector().getCurrentModel() : null;
        mQrSheet =
                BoneQrSheet.show(
                        mActivity,
                        trimmed,
                        current,
                        model,
                        current != null && isEmptyState(current),
                        new BoneQrSheet.Host() {
                            @Override public void openInNewTab(String url) { openScannedLink(url); }
                            @Override public void openInCurrentTab(String url) { openScannedInCurrentTab(url); }
                            @Override public void switchToTab(Tab tab) { switchToScannedTab(tab); }
                            @Override public void openSearch(String q) { mToolbar.post(() -> BoneBrowser.this.openSearch(true, q)); }
                            @Override public void copyUrl(GURL url) { Clipboard.getInstance().copyUrlToClipboard(url); }
                            @Override public void rescan() { mToolbar.post(BoneBrowser.this::openQrScanner); }

                            @Override
                            public void copyText(String label, String value, boolean sensitive) {
                                if (sensitive) Clipboard.getInstance().setPassword(value);
                                else Clipboard.getInstance().setText(label, value, false);
                            }
                        });
    }

    private void leaveSwitcherIfShowing() {
        if (mLayouts.getActiveLayoutType() == LayoutType.BONE_SWITCHER) {
            mLayouts.showLayout(LayoutType.BROWSING, true);
        }
    }

    private void openScannedLink(String link) {
        Tab tab = currentTab();
        LoadUrlParams params = new LoadUrlParams(link, PageTransition.LINK);
        leaveSwitcherIfShowing();
        if (tab == null) {
            if (!mActivity.areTabModelsInitialized()) return;
            mActivity.getTabModelSelector()
                    .openNewTab(params, TabLaunchType.FROM_CHROME_UI, null, mActivity.getTabModelSelector().isIncognitoSelected());
        } else if (isEmptyState(tab)) {
            tab.loadUrl(params);
        } else {
            BoneThumbnails.capture(mActivity.getTabContentManager(), tab);
            mActivity.getTabModelSelector()
                    .openNewTab(params, TabLaunchType.FROM_CHROME_UI, tab, tab.isIncognitoBranded());
        }
    }

    private void openScannedInCurrentTab(String link) {
        Tab tab = currentTab();
        if (tab == null) {
            openScannedLink(link);
            return;
        }
        leaveSwitcherIfShowing();
        if (!isEmptyState(tab) && link.equals(tab.getUrl().getSpec())) tab.reload();
        else tab.loadUrl(new LoadUrlParams(link, PageTransition.LINK));
    }

    private void switchToScannedTab(Tab tab) {
        if (!mActivity.areTabModelsInitialized() || tab.isClosing() || tab.isDestroyed()) return;
        TabModelUtils.selectTabById(mActivity.getTabModelSelector(), tab.getId(), TabSelectionType.FROM_USER);
        leaveSwitcherIfShowing();
    }

    private static int pillSecurity(@Nullable Tab tab) {
        if (tab == null || tab.isNativePage() || tab.getWebContents() == null) return BoneChromeView.SECURITY_OK;
        int level = SecurityStateModel.getSecurityLevelForWebContents(tab.getWebContents());
        return level == ConnectionSecurityLevel.DANGEROUS
                ? BoneChromeView.SECURITY_DANGEROUS
                : (level == ConnectionSecurityLevel.WARNING
                        ? BoneChromeView.SECURITY_WARNING
                        : BoneChromeView.SECURITY_OK);
    }

    private void showAddressMenu(BoneChromeView view) {
        if (mActivity.isActivityFinishingOrDestroyed()) return;
        view.onDockLongPressTriggered();
        Tab tab = currentTab();
        if (tab == null || tab.isDestroyed() || isEmptyState(tab)) return;
        GURL url = tab.getUrl();
        BoneMenu.Builder menu =
                new BoneMenu.Builder(mActivity)
                        .forceDark(tab.isIncognitoBranded())
                        .header(displayHost(url), () -> mToolbar.post(() -> openSearch(false, null)))
                        .add("Copy Link", Glyph.COPY, () -> copyLinkWithSnackbar(url))
                        .add("Share", Glyph.SHARE, () -> shareTabFrom(mActivity.getTabModelSelector(), tab));
        if (!tab.isIncognitoBranded() && !tab.isNativePage()) {
            boolean pinned = BonePinStore.isTabPinned(tab);
            menu.add(
                    pinned ? "Unpin Tab" : "Pin Tab",
                    Glyph.PIN,
                    () -> {
                        BonePinStore.togglePin(tab);
                        updateChrome();
                    });
        }
        if (Clipboard.getInstance().canPaste()) {
            menu.add(
                    "Paste & Go",
                    Glyph.PASTE,
                    () -> {
                        String clip = Clipboard.getInstance().getCoercedText();
                        if (clip != null && !clip.trim().isEmpty()) {
                            String q = clip.trim();
                            mToolbar.post(() -> openSearch(false, q));
                        }
                    });
        }
        BoneHaptics.armed(view);
        dismissActiveMenu();
        mActiveMenu = menu.showAboveRect(view.pillRectOnScreen());
    }

    private boolean showNavMenu(View anchor) {
        if (mActivity.isActivityFinishingOrDestroyed()) return false;
        if (mChromeView != null) mChromeView.onDockLongPressTriggered();
        Tab tab = currentTab();
        if (tab == null || tab.isDestroyed() || isEmptyState(tab)) return false;
        BoneMenu.Builder menu = new BoneMenu.Builder(mActivity).forceDark(tab.isIncognitoBranded());
        WebContents wc = tab.getWebContents();
        if (wc != null && !wc.isDestroyed()) {
            var history = wc.getNavigationController().getNavigationHistory();
            if (history != null) {
                int cur = history.getCurrentEntryIndex(), count = history.getEntryCount();
                List<Integer> indices = new ArrayList<>();
                for (int i = Math.min(count - 1, cur + 2); i > cur; i--) indices.add(i);
                for (int i = cur - 1; i >= Math.max(0, cur - 4); i--) indices.add(i);
                for (int idx : indices) {
                    NavigationEntry e = history.getEntryAtIndex(idx);
                    if (e == null) continue;
                    String title = e.getTitle();
                    if (title == null || title.isEmpty()) title = displayHost(e.getUrl());
                    if (title.isEmpty()) continue;
                    menu.add(
                            title,
                            idx < cur ? Glyph.BACK_ARROW : Glyph.FORWARD,
                            () -> {
                                WebContents live = tab.isDestroyed() ? null : tab.getWebContents();
                                if (live == null || live.isDestroyed()) return;
                                NavigationController nc = live.getNavigationController();
                                var fresh = nc.getNavigationHistory();
                                if (fresh != null && idx >= 0 && idx < fresh.getEntryCount()) {
                                    nc.goToNavigationIndex(idx);
                                }
                            });
                }
            }
        }
        menu.add("Hard Reload", Glyph.RELOAD, () -> { if (!tab.isDestroyed()) tab.reloadIgnoringCache(); });
        if (tab.getUrl().isValid()) {
            GURL copyUrl = tab.getUrl();
            menu.add("Copy Link", Glyph.COPY, () -> copyLinkWithSnackbar(copyUrl));
        }
        return showBoneMenu(anchor, menu);
    }

    private void copyLinkWithSnackbar(GURL url) {
        Clipboard.getInstance().copyUrlToClipboard(url);
        showSnackbarFrom(mActivity.getTabModelSelector(), "Link copied", null, null);
    }

    private boolean showQuickMenu(View anchor) {
        if (mActivity.isActivityFinishingOrDestroyed()) return false;
        if (mChromeView != null) mChromeView.onDockLongPressTriggered();
        Tab tab = currentTab();
        Tab live = tab != null && !tab.isDestroyed() ? tab : null;
        Profile profile = BoneSiteControls.resolveProfile(mActivity, live);
        BoneMenu.Builder menu =
                new BoneMenu.Builder(mActivity).forceDark(live != null && live.isIncognitoBranded());
        if (live != null && !isEmptyState(live) && !live.isNativePage()) {
            menu.add("Find in Page", Glyph.FIND, () -> mActivity.onOptionsItemSelected(R.id.find_in_page_id, null));
        }
        menu.add("History", Glyph.HISTORY, () -> BoneHistorySheet.tryShow(mActivity, profile))
                .add(
                        "Downloads",
                        Glyph.DOWNLOADS,
                        () ->
                                BoneDownloadsSheet.tryShow(
                                        mActivity,
                                        profile != null && profile.isOffTheRecord()
                                                ? profile.getOtrProfileId()
                                                : null))
                .add(
                        "Settings",
                        Glyph.SETTINGS,
                        () -> SettingsNavigationFactory.createSettingsNavigation().startSettings(mActivity));
        return showBoneMenu(anchor, menu);
    }

    private boolean showPlusMenu(View anchor) {
        if (mActivity.isActivityFinishingOrDestroyed() || !mActivity.areTabModelsInitialized()) {
            return false;
        }
        if (mChromeView != null) mChromeView.onDockLongPressTriggered();
        TabModelSelector sel = mActivity.getTabModelSelector();
        return showBoneMenu(
                anchor,
                populatePlusMenu(
                        new BoneMenu.Builder(mActivity).forceDark(sel.isIncognitoSelected()),
                        sel,
                        this::openQrScanner));
    }

    private boolean showTabsMenu(View anchor) {
        if (mActivity.isActivityFinishingOrDestroyed() || !mActivity.areTabModelsInitialized()) {
            return false;
        }
        if (mChromeView != null) mChromeView.onDockLongPressTriggered();
        TabModelSelector sel = mActivity.getTabModelSelector();
        Tab cur = sel.getCurrentTab();
        boolean canClose =
                cur != null && !cur.isDestroyed() && !isEmptyState(cur) && !BonePinStore.isTabPinned(cur);
        BoneMenu.Builder menu =
                new BoneMenu.Builder(mActivity)
                        .forceDark(sel.isIncognitoSelected())
                        .addDestructive(
                                "Close Tab",
                                Glyph.CLOSE,
                                canClose,
                                () -> mActivity.onOptionsItemSelected(R.id.close_tab, null))
                        .add(
                                "New Private Tab",
                                Glyph.PRIVATE,
                                isIncognitoEnabled(sel),
                                () -> openSearchFrom(sel, true));
        return showBoneMenu(anchor, menu);
    }

    private boolean showBoneMenu(View anchor, BoneMenu.Builder menu) {
        if (mActivity.isActivityFinishingOrDestroyed() || menu.isEmpty()) return false;
        BoneHaptics.armed(anchor);
        dismissActiveMenu();
        mActiveMenu = menu.show(anchor);
        return mActiveMenu != null;
    }

    // ---------------------------------------------------------------------------------------
    // Empty state lifecycle.

    public static void openEmptyState(TabModelSelector selector) {
        selector.getTabCreatorManager()
                .getTabCreator(false)
                .launchUrl(EMPTY_STATE_URL, TabLaunchType.FROM_CHROME_UI);
    }

    public static boolean isEmptyState(Tab tab) {
        return !tab.isFrozen()
                && UrlUtilities.isNtpUrl(tab.getUrl())
                && !tab.canGoBack()
                && !tab.canGoForward();
    }

    private static void dropEmptyStateEntry(Tab tab) {
        WebContents c = tab.getWebContents();
        if (c == null) return;
        NavigationController nc = c.getNavigationController();
        if (nc.getLastCommittedEntryIndex() < 1) return;
        NavigationEntry first = nc.getEntryAtIndex(0);
        if (first != null && UrlUtilities.isNtpUrl(first.getUrl())) nc.removeEntryAtIndex(0);
    }

    private void settleAddedTab(
            TabModel model, Tab tab, @TabLaunchType int type, @Nullable Tab previous) {
        if (mActivity.isActivityFinishingOrDestroyed() || tab.isClosing() || tab.isDestroyed()) return;
        if (!isEmptyState(tab)) {
            closeEmptyStates(model, tab);
            updateTabCount();
            return;
        }
        boolean others = false;
        for (int i = 0; i < model.getCount(); i++) {
            Tab other = model.getTabAt(i);
            if (other != null && other != tab && !other.isClosing()) others = true;
        }
        if (others) {
            Tab next = previous != null && previous != tab && !previous.isClosing() ? previous : null;
            model.getTabRemover()
                    .closeTabs(
                            TabClosureParams.closeTab(tab).allowUndo(false).recommendedNextTab(next).build(),
                            false);
            openSearch(true, null);
        } else if ((type == TabLaunchType.FROM_LAUNCHER_SHORTCUT || type == TabLaunchType.FROM_CHROME_UI)
                && currentTab() == tab
                && mLayouts.getActiveLayoutType() != LayoutType.BONE_SWITCHER) {
            openSearch(true, null);
        }
        updateTabCount();
    }

    private void settleStartup(TabModelSelector selector) {
        if (mActivity.isActivityFinishingOrDestroyed()) return;
        BonePinStore.reconcileWithModels(selector);
        BonePinStore.pruneInactiveTabs(mActivity, selector);
        TabModel model = selector.getModel(false);
        Tab current = currentTab();
        boolean showingEmpty = current != null && !current.isIncognito() && isEmptyState(current);
        Tab real = null;
        for (int i = 0; i < model.getCount() && real == null; i++) {
            Tab t = model.getTabAt(i);
            if (t != null && !t.isClosing() && !isEmptyState(t)) real = t;
        }
        if (real == null) {
            if (showingEmpty && (mSearch == null || !mSearch.isOpen())) openSearch(true, null);
            updateTabCount();
            return;
        }
        closeEmptyStates(model, real);
        if (showingEmpty) openSearch(true, null);
        updateTabCount();
    }

    private static void closeEmptyStates(TabModel model, Tab restored) {
        List<Tab> empty = new ArrayList<>();
        for (int i = 0; i < model.getCount(); i++) {
            Tab tab = model.getTabAt(i);
            if (tab != null && tab != restored && isEmptyState(tab)) empty.add(tab);
        }
        if (!empty.isEmpty()) {
            model.getTabRemover()
                    .closeTabs(TabClosureParams.closeTabs(empty).allowUndo(false).build(), false);
        }
    }
}
