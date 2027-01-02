// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;

import org.chromium.base.Callback;
import org.chromium.bone.qr.BoneQrScanner;
import org.chromium.bone.qr.BoneQrSheet;
import org.chromium.bone.shell.BoneChromeView;
import org.chromium.bone.shell.BoneControlCenter;
import org.chromium.bone.shell.BoneDockView;
import org.chromium.bone.shell.BoneFindBar;
import org.chromium.bone.shell.BoneKeyboardShortcuts;
import org.chromium.bone.shell.BoneSearchController;
import org.chromium.bone.shell.BoneShortcutMapper.Surface;
import org.chromium.bone.switcher.BonePinStore;
import org.chromium.bone.switcher.DeckGeometry;
import org.chromium.bone.ui.BoneFormatters;
import org.chromium.bone.ui.BoneIconDrawable.Glyph;
import org.chromium.bone.ui.BoneMenu;
import org.chromium.bone.ui.BoneTheme;
import org.chromium.bone.ui.BoneUiKit;
import org.chromium.bone.update.BoneDistribution;
import org.chromium.bone.update.BoneUpdateLogic;
import org.chromium.bone.update.BoneUpdater;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.chrome.R;
import org.chromium.chrome.browser.ActivityTabProvider;
import org.chromium.chrome.browser.app.ChromeActivity;
import org.chromium.chrome.browser.compositor.CompositorViewHolder;
import org.chromium.chrome.browser.compositor.layouts.LayoutManagerImpl;
import org.chromium.chrome.browser.incognito.IncognitoUtils;
import org.chromium.chrome.browser.layouts.LayoutStateProvider.LayoutStateObserver;
import org.chromium.chrome.browser.layouts.LayoutType;
import org.chromium.chrome.browser.lifecycle.DestroyObserver;
import org.chromium.chrome.browser.lifecycle.PauseResumeWithNativeObserver;
import org.chromium.chrome.browser.pdf.PdfPage;
import org.chromium.chrome.browser.profiles.Profile;
import org.chromium.chrome.browser.share.ShareDelegate;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.chrome.browser.tab.TabCreationState;
import org.chromium.chrome.browser.tab.TabLaunchType;
import org.chromium.chrome.browser.tabmodel.TabClosingSource;
import org.chromium.chrome.browser.tabmodel.TabClosureParams;
import org.chromium.chrome.browser.tabmodel.TabModel;
import org.chromium.chrome.browser.tabmodel.TabModelObserver;
import org.chromium.chrome.browser.tabmodel.TabModelSelector;
import org.chromium.chrome.browser.tabmodel.TabModelUtils;
import org.chromium.chrome.browser.toolbar.ControlContainer;
import org.chromium.chrome.browser.ui.RootUiCoordinator;
import org.chromium.chrome.browser.ui.messages.snackbar.Snackbar;
import org.chromium.chrome.browser.ui.messages.snackbar.SnackbarManager;
import org.chromium.chrome.browser.ui.native_page.NativePage;
import org.chromium.chrome.browser.ui.system.StatusBarColorController;
import org.chromium.components.browser_ui.widget.TouchEventObserver;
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

/** Activity shell coordinator wiring Bone's floating dock, search, Control Center, QR, & empty state. */
@NullMarked
public final class BoneBrowser implements BoneChromeView.Host, BoneKeyboardShortcuts.Host {
    public static final String EMPTY_STATE_URL = "chrome-native://newtab/";
    private static final WeakHashMap<Activity, BoneBrowser> sBrowsers = new WeakHashMap<>();

    private final ChromeActivity mActivity;
    private final LayoutManagerImpl mLayouts;
    private final View mToolbar;
    private final ActivityTabProvider mTabProvider;
    private final RootUiCoordinator mRoot;
    private final List<Runnable> mOnDestroy = new ArrayList<>();

    private @Nullable BoneChromeView mChromeView;
    private @Nullable BoneSearchController mSearch;
    private @Nullable BoneFindBar mFindBar;
    private @Nullable BoneQrSheet mQrSheet;
    private @Nullable BoneControlCenter mControlCenter;
    private @Nullable LayoutStateObserver mPendingFindObserver;
    private @Nullable GestureListenerManager mScrollManager;
    private boolean mSwitcherStatusDark;
    private int mPreviewTabId = Tab.INVALID_TAB_ID;

    private final Runnable mPinsListener = this::onPinsChanged;
    private final Runnable mAccentListener = this::onAccentChanged;
    private final Runnable mSettledCapture = this::runSettledCapture;
    private final Runnable mAutoUpdateCheck = this::runAutoUpdateCheck;
    private final BoneUpdater.Listener mUpdateListener = this::onUpdateSnapshot;
    private final SnackbarManager.SnackbarController mBarHiddenToastController =
            new SnackbarManager.SnackbarController() {};
    private final SnackbarManager.SnackbarController mUpdateToastController =
            new SnackbarManager.SnackbarController() {
                @Override public void onAction(@Nullable Object actionData) {
                    if (!mActivity.isActivityFinishingOrDestroyed()) openControlCenter(true);
                }
            };

    private void onPinsChanged() {
        mToolbar.post(() -> {
            if (mActivity.isActivityFinishingOrDestroyed()) return;
            updateChrome();
            updateTabCount();
        });
    }

    private void onAccentChanged() {
        mToolbar.post(() -> {
            if (!mActivity.isActivityFinishingOrDestroyed() && mChromeView != null) mChromeView.dock().refreshAccent();
        });
    }

    private void runAutoUpdateCheck() {
        if (BoneDistribution.SELF_UPDATE && !mActivity.isActivityFinishingOrDestroyed()) {
            BoneUpdater.get(mActivity).maybeAutoCheck();
        }
    }

    private void onUpdateSnapshot(BoneUpdater.Snapshot snap) {
        if (!BoneDistribution.SELF_UPDATE) return;
        if (mActivity.isActivityFinishingOrDestroyed()) return;
        BoneUpdateLogic.Release rel = snap.release();
        if (rel == null) return;
        if (snap.status() != BoneUpdater.Status.AVAILABLE
                && snap.status() != BoneUpdater.Status.READY_TO_INSTALL) {
            return;
        }
        if (mControlCenter != null) return;
        if (!BoneUpdater.get(mActivity).consumeToastForTag(rel.tagName())) return;
        SnackbarManager sm = mActivity.getSnackbarManager();
        sm.dismissSnackbars(mUpdateToastController);
        sm.showSnackbar(Snackbar.make(
                        "Bone " + rel.tagName() + " available",
                        mUpdateToastController,
                        Snackbar.TYPE_NOTIFICATION,
                        Snackbar.UMA_UNKNOWN)
                .setAction("Update", null)
                .setDuration(6000));
    }

    private void runSettledCapture() {
        if (mActivity.isActivityFinishingOrDestroyed() || (mSearch != null && mSearch.isOpen())
                || mLayouts.getActiveLayoutType() != LayoutType.BROWSING) return;
        Tab tab = currentTab();
        BoneThumbnails.capture(mActivity.getTabContentManager(), tab);
        if (mActivity.areTabModelsInitialized()) {
            BoneThumbnails.prewarmNeighbors(mActivity.getTabContentManager(), mActivity.getTabModelSelector(), tab);
        }
    }

    // Docked bottom bar never auto-hides on scroll (manual two-finger swipe down only).
    private final GestureStateListener mScrollListener = new GestureStateListener() {
        @Override public void onDestroyed() { mScrollManager = null; }
    };

    private boolean mTwoFingerTrack, mTwoFingerFired;
    private float mTfX0, mTfY0, mTfX1, mTfY1, mTfSpan0;
    private int mTfId0 = MotionEvent.INVALID_POINTER_ID, mTfId1 = MotionEvent.INVALID_POINTER_ID;

    private BoneBrowser(ChromeActivity ca, LayoutManagerImpl layouts, View toolbar, RootUiCoordinator root) {
        mActivity = ca;
        mLayouts = layouts;
        mToolbar = toolbar;
        mRoot = root;
        mTabProvider = ca.getActivityTabProvider();
    }

    public static void attach(
            ChromeActivity ca, LayoutManagerImpl layouts, View urlBar,
            @Nullable ControlContainer cc, @Nullable SwipeHandler swipe, RootUiCoordinator root) {
        if (cc == null || !BoneBar.isInstalledIn(ca)) return;
        View controls = cc.getView();
        View toolbar = controls.findViewById(R.id.toolbar);
        if (toolbar == null) return;
        BoneBrowser b = new BoneBrowser(ca, layouts, toolbar, root);
        sBrowsers.put(ca, b);
        b.init(controls, urlBar, swipe);
    }

    private void init(View controls, View urlBar, @Nullable SwipeHandler swipe) {
        mActivity.getLifecycleDispatcher().register(new PauseResumeWithNativeObserver() {
            @Override public void onResumeWithNative() {
                if (BoneDistribution.SELF_UPDATE) BoneUpdater.get(mActivity).onActivityResumed(mActivity);
            }
            @Override public void onPauseWithNative() {}
        });
        mActivity.getLifecycleDispatcher().register((DestroyObserver) () -> {
            mToolbar.removeCallbacks(mSettledCapture);
            mToolbar.removeCallbacks(mAutoUpdateCheck);
            if (BoneDistribution.SELF_UPDATE) BoneUpdater.get(mActivity).removeListener(mUpdateListener);
            detachScrollListener();
            if (mQrSheet != null) { mQrSheet.dismiss(); mQrSheet = null; }
            cancelPendingFind();
            dismissControlCenter();
            BonePinStore.removeListener(mPinsListener);
            BoneTheme.removeAccentListener(mAccentListener);
            BoneBar.setColorListener(mToolbar, null);
            BoneBar.unregisterToolbar(mToolbar);
            BoneSwitcherLayout.setProgressListener(mLayouts, null);
            if (mSearch != null) mSearch.destroy();
            if (mFindBar != null) mFindBar.destroy();
            if (mChromeView != null) mChromeView.destroy();
            for (Runnable r : mOnDestroy) r.run();
            mOnDestroy.clear();
            sBrowsers.remove(mActivity);
        });

        View hairline = controls.findViewById(R.id.toolbar_hairline);
        if (hairline != null) {
            hairline.setAlpha(0f);
            hairline.setVisibility(View.GONE);
        }
        View stockProg = mActivity.findViewById(R.id.toolbar_progress_bar);
        if (stockProg != null) {
            stockProg.setAlpha(0f);
            stockProg.setVisibility(View.GONE);
            if (stockProg.getParent() instanceof View pp) pp.setAlpha(0f);
        }

        mChromeView = BoneChromeView.attach(
                this, controls, mActivity.getBrowserControlsManager(), mActivity.getFullscreenManager(), mLayouts, swipe);
        if (mChromeView == null) return;

        mSearch = new BoneSearchController(mActivity, mLayouts, mToolbar, controls, urlBar, mChromeView);
        mSearch.attach();
        mFindBar = new BoneFindBar(mActivity, mChromeView);
        installTwoFingerBarGesture();

        BoneBar.setColorListener(mToolbar, this::syncDockTheme);
        syncDockTheme();
        BonePinStore.addListener(mPinsListener);
        BoneTheme.addAccentListener(mAccentListener);
        if (BoneDistribution.SELF_UPDATE) BoneUpdater.get(mActivity).addListener(mUpdateListener);
        BoneSwitcherLayout.setProgressListener(mLayouts, this::onSwitcherProgress);

        ActivityTabProvider.ActivityTabTabObserver tabObs = new ActivityTabProvider.ActivityTabTabObserver(mTabProvider, true) {
            @Override protected void onObservingDifferentTab(@Nullable Tab tab) {
                cancelPendingFind();
                dismissControlCenter();
                if (mFindBar != null) mFindBar.dismiss();
                if (mSearch != null && mSearch.isOpen() && tab != null && !isEmptyState(tab)) {
                    mSearch.dismissSearch();
                }
                attachScrollListener(tab);
                if (mChromeView != null) {
                    if (tab != null && mLayouts.getActiveLayoutType() != LayoutType.TOOLBAR_SWIPE) mChromeView.clearTabSwipe();
                    mChromeView.resetScrollCollapse();
                }
                if (mSearch != null && tab != null && !tab.isLoading()) mSearch.onNewTabPainted();
                syncLoadProgress(tab);
                refreshAll(true, true);
            }
            @Override public void didFirstVisuallyNonEmptyPaint(Tab tab) {
                if (mSearch != null) mSearch.onNewTabPainted();
            }
            @Override public void onContentChanged(Tab tab) {
                attachScrollListener(tab);
                if (mChromeView != null) mChromeView.resetScrollCollapse();
                syncLoadProgress(tab);
                syncDockTheme();
            }
            @Override public void onLoadStarted(Tab tab, boolean diffDoc) {
                if (diffDoc && mChromeView != null) {
                    mChromeView.resetScrollCollapse();
                    mChromeView.setLoadProgress(true, Math.max(0.08f, safeProg(tab)));
                }
                refreshAll(false, false);
            }
            @Override public void onLoadProgressChanged(Tab tab, float p) {
                if (mChromeView != null) mChromeView.setLoadProgress(tab.isLoading(), p);
                if (mSearch != null && p >= 0.35f) mSearch.onNewTabPainted();
            }
            @Override public void onLoadStopped(Tab tab, boolean diffDoc) {
                if (mChromeView != null) mChromeView.setLoadProgress(false, 1f);
                if (mSearch != null) mSearch.onNewTabPainted();
                refreshAll(false, true);
            }
            @Override public void onUrlUpdated(Tab tab) { refreshAll(false, false); }
            @Override public void onNavigationEntriesDeleted(Tab tab) { updateNav(); }
            @Override public void onSSLStateUpdated(Tab tab) { updateChrome(); }
            @Override public void onTitleUpdated(Tab tab) { if (tab.isNativePage()) updateChrome(); }
            @Override public void onDidFinishNavigationInPrimaryMainFrame(Tab tab, NavigationHandle nav) {
                if (nav.hasCommitted()) {
                    dropEmptyStateEntry(tab);
                    if (mChromeView != null) mChromeView.resetScrollCollapse();
                }
                attachScrollListener(tab);
                syncLoadProgress(tab);
                updateTabCount();
                refreshAll(true, true);
            }
        };
        mOnDestroy.add(tabObs::destroy);

        LayoutStateObserver layoutObs = new LayoutStateObserver() {
            @Override public void onStartedShowing(@LayoutType int type) {
                if (type != LayoutType.BROWSING) {
                    cancelPendingFind();
                    dismissControlCenter();
                    if (mFindBar != null) mFindBar.dismiss();
                    if (mSearch != null) {
                        if (mSearch.isOpen()) mSearch.dismissSearch();
                        else mSearch.cancelPendingSearch();
                    }
                }
                if (mChromeView != null && (type == LayoutType.BONE_SWITCHER || type == LayoutType.BROWSING)) {
                    mChromeView.shell().syncBaseLayout(type == LayoutType.BONE_SWITCHER);
                }
                if (type == LayoutType.TOOLBAR_SWIPE) {
                    BoneThumbnails.capture(mActivity.getTabContentManager(), currentTab());
                    if (mChromeView != null) mChromeView.resetScrollCollapse();
                }
                updateNav();
            }
            @Override public void onStartedHiding(@LayoutType int type) {
                if (type == LayoutType.BONE_SWITCHER) setSwitcherStatusBar(false);
            }
            @Override public void onFinishedShowing(@LayoutType int type) {
                if (mChromeView != null && (type == LayoutType.BONE_SWITCHER || type == LayoutType.BROWSING)) {
                    mChromeView.shell().syncBaseLayout(type == LayoutType.BONE_SWITCHER);
                }
                if (type == LayoutType.BROWSING) { onSwitcherProgress(0f, null, null); scheduleCapture(); }
                else if (type == LayoutType.BONE_SWITCHER) setSwitcherStatusBar(true);
                updateNav();
            }
        };
        mLayouts.addObserver(layoutObs);
        mOnDestroy.add(() -> mLayouts.removeObserver(layoutObs));

        TabModelSelector sel = mActivity.getTabModelSelector();
        for (TabModel m : sel.getModels()) {
            TabModelObserver obs = new TabModelObserver() {
                @Override public void didAddTab(Tab t, @TabLaunchType int type, @TabCreationState int st, boolean s) {
                    if (type == TabLaunchType.FROM_RESTORE) return;
                    Tab prev = m.getTabAt(m.index());
                    mToolbar.post(() -> TabModelUtils.runOnTabStateInitialized(sel, u -> settleAddedTab(m, t, type, prev)));
                }
                @Override public void onTabClosePending(List<Tab> tabs, boolean isAll, @TabClosingSource int src) {
                    mToolbar.post(BoneBrowser.this::updateTabCount);
                }
                @Override public void tabClosureUndone(Tab t) {
                    mToolbar.post(() -> { if (!mActivity.isActivityFinishingOrDestroyed()) { closeEmptyStates(m, t); updateTabCount(); } });
                }
                @Override public void tabRemoved(Tab t) {
                    BonePinStore.onTabRemoved(t.getId());
                    mToolbar.post(BoneBrowser.this::updateTabCount);
                }
            };
            m.addObserver(obs);
            mOnDestroy.add(() -> m.removeObserver(obs));
        }

        Callback<TabModel> modelSwitchObs = model -> {
            if (model != null && !model.isIncognito()) {
                mToolbar.post(() -> cleanupUnusedIncognitoEmptyState(sel));
            }
        };
        sel.getCurrentTabModelSupplier().addSyncObserver(modelSwitchObs);
        mOnDestroy.add(() -> sel.getCurrentTabModelSupplier().removeObserver(modelSwitchObs));

        updateTabCount();
        updateNav();
        TabModelUtils.runOnTabStateInitialized(sel, u -> mToolbar.post(() -> settleStartup(sel)));
    }

    // -------------------------------------------------------------------------
    // BoneChromeView.Host

    @Override public BoneDockView.TabPreview currentPreview() {
        BoneDockView.TabPreview p = previewFor(displayTab());
        return p != null ? p : new BoneDockView.TabPreview("", false, BoneChromeView.SECURITY_OK, true, false);
    }

    @Override public BoneDockView.@Nullable TabPreview adjacentTab(int delta) {
        if (!mActivity.areTabModelsInitialized()) return null;
        TabModel m = mActivity.getTabModelSelector().getCurrentModel();
        if (m == null) return null;
        int to = m.index() + delta;
        return m.index() == TabModel.INVALID_TAB_INDEX || to < 0 || to >= m.getCount() ? null : previewFor(m.getTabAt(to));
    }

    @Override public void onDomainTap() {
        boolean handoff = dismissControlCenterForHandoff();
        openSearch(false, null, handoff);
    }
    @Override public boolean onDomainLongPress(View anchor) {
        Tab t = currentTab();
        boolean hasWeb = t != null && !t.isDestroyed() && !isEmptyState(t) && t.getUrl().isValid() && !UrlUtilities.isNtpUrl(t.getUrl());
        String clip = Clipboard.getInstance().getCoercedText();
        boolean hasClip = clip != null && !clip.trim().isEmpty();
        if (!hasWeb && !hasClip) return false;
        BoneUiKit.hapticTick(anchor);
        BoneMenu menu = new BoneMenu(mActivity).incognito(t != null && t.isIncognitoBranded());
        if (hasWeb && t != null) {
            menu.header(BoneFormatters.stripWww(t.getUrl().getHost()));
            menu.add(Glyph.COPY, "Copy Link", () -> {
                if (t.isDestroyed()) return;
                Clipboard.getInstance().copyUrlToClipboard(t.getUrl());
                showSnackbarFrom(mActivity, "Link copied");
            });
            menu.add(Glyph.SHARE, "Share", () -> {
                if (t.isDestroyed()) return;
                ShareDelegate sd = mActivity.getShareDelegateSupplier().get();
                if (sd != null) sd.share(t, false, ShareDelegate.ShareOrigin.OVERFLOW_MENU);
            });
            boolean pinned = BonePinStore.isTabPinned(t);
            if (!t.isIncognitoBranded() && (!t.isNativePage() || pinned)) {
                menu.add(Glyph.PIN, pinned ? "Unpin Tab" : "Pin Tab", () -> {
                    if (t.isDestroyed()) return;
                    BonePinStore.togglePin(t);
                    updateChrome();
                });
            }
        }
        if (hasClip && clip != null) {
            String query = clip.trim();
            menu.add(Glyph.PASTE, "Paste & Go", () -> openSearch(false, query));
        }
        menu.show(anchor);
        return true;
    }
    @Override public void onNav() { dismissControlCenter(); navigate(); }
    @Override public void onTabs() { dismissControlCenter(); toggleSwitcher(); }
    @Override public void onPlus() {
        boolean handoff = dismissControlCenterForHandoff();
        openSearch(true, null, handoff);
    }
    @Override public boolean onPlusLongPress(View anchor) { BoneUiKit.hapticTick(anchor); dismissControlCenter(); openQrScanner(); return true; }
    @Override public void onMenu(View anchor) {
        if (mControlCenter != null) {
            mControlCenter.dismissAnimated(null);
        } else {
            openControlCenter();
        }
    }
    @Override public boolean onMenuLongPress(View anchor) {
        if (mChromeView == null) return false;
        BoneUiKit.hapticTick(anchor);
        dismissControlCenter();
        Tab t = currentTab();
        new BoneMenu(mActivity)
                .incognito(t != null && t.isIncognitoBranded())
                .add(Glyph.CHEVRON_DOWN, "Hide bottom bar", () -> setBottomBarHidden(true))
                .show(anchor);
        return true;
    }

    private void setBottomBarHidden(boolean hidden) {
        if (mChromeView == null || mChromeView.isManualHidden() == hidden) return;
        mChromeView.setManualHidden(hidden);
        if (mActivity.isActivityFinishingOrDestroyed()) return;
        SnackbarManager sm = mActivity.getSnackbarManager();
        if (hidden) {
            sm.dismissSnackbars(mBarHiddenToastController);
            sm.showSnackbar(Snackbar.make(
                            "Swipe up with two fingers to show bar",
                            mBarHiddenToastController,
                            Snackbar.TYPE_NOTIFICATION,
                            Snackbar.UMA_UNKNOWN)
                    .setDuration(3200));
        } else {
            sm.dismissSnackbars(mBarHiddenToastController);
        }
    }

    private void refreshAll(boolean theme, boolean capture) {
        updateNav();
        updateChrome();
        if (theme) syncDockTheme();
        if (capture) scheduleCapture();
    }

    private void updateChrome() { if (mChromeView != null) mChromeView.update(); }
    private void scheduleCapture() { mToolbar.removeCallbacks(mSettledCapture); mToolbar.postDelayed(mSettledCapture, 350L); }

    private void attachScrollListener(@Nullable Tab tab) {
        WebContents wc = tab != null ? tab.getWebContents() : null;
        GestureListenerManager next = wc != null ? GestureListenerManager.fromWebContents(wc) : null;
        if (next == mScrollManager) return;
        detachScrollListener();
        if (next != null) { next.addListener(mScrollListener); mScrollManager = next; }
    }

    private void detachScrollListener() {
        if (mScrollManager != null) { mScrollManager.removeListener(mScrollListener); mScrollManager = null; }
    }

    private void syncDockTheme() {
        if (mChromeView == null) return;
        Tab tab = displayTab();
        boolean inc = (tab != null && tab.isIncognitoBranded())
                || (tab == null && mActivity.areTabModelsInitialized()
                        && mActivity.getTabModelSelector().isIncognitoSelected());
        BoneBar.setIncognito(mToolbar, inc);
        int col = inc ? BoneDockView.PRIVATE_GLASS
                : (BoneTheme.isNightMode(mActivity) ? BoneDockView.DARK_GLASS : BoneDockView.LIGHT_GLASS);
        mChromeView.dock().setThemeColors(col, inc);
        mChromeView.refreshTrayTheme();
    }

    private BoneDockView.@Nullable TabPreview previewFor(@Nullable Tab tab) {
        if (tab == null || tab.isDestroyed() || tab.isClosing()) return null;
        String lbl = labelForTab(tab);
        boolean hasPage = !lbl.isEmpty() && BoneControlCenter.isWebPage(tab);
        int sec = BoneChromeView.SECURITY_OK;
        if (hasPage && tab.getWebContents() != null) {
            int lv = SecurityStateModel.getSecurityLevelForWebContents(tab.getWebContents());
            sec = lv == ConnectionSecurityLevel.DANGEROUS ? BoneChromeView.SECURITY_DANGEROUS
                    : (lv == ConnectionSecurityLevel.WARNING ? BoneChromeView.SECURITY_WARNING : BoneChromeView.SECURITY_OK);
        }
        return new BoneDockView.TabPreview(
                lbl, hasPage, sec, BoneControlCenter.isAdShieldActive(tab), BonePinStore.isTabPinned(tab));
    }

    private void onSwitcherProgress(
            float sw, DeckGeometry.@Nullable DomainSlideResult slide, DeckGeometry.@Nullable DockMotionResult dock) {
        int nextId = slide != null ? slide.baseTabId() : Tab.INVALID_TAB_ID;
        if (nextId != mPreviewTabId) {
            mPreviewTabId = nextId;
            syncDockTheme();
            updateChrome();
        }
        if (mChromeView != null) {
            if (slide != null) {
                BoneDockView.TabPreview inc = slide.incomingTabId() != Tab.INVALID_TAB_ID && mActivity.areTabModelsInitialized()
                        ? previewFor(mActivity.getTabModelSelector().getTabById(slide.incomingTabId())) : null;
                mChromeView.setSwitcherDomainSlide(slide.progress(), inc);
            } else {
                mChromeView.clearSwitcherDomainSlide();
            }
            if (dock != null) mChromeView.setSwitcherMotion(dock.sw(), dock.cardBottomDeltaY(), dock.cardScale(), dock.followX());
            else mChromeView.setSwitcherMotion(0f, 0f, 1f, 0f);
        }
        setSwitcherStatusBar(sw > 0.35f);
    }

    private @Nullable Tab displayTab() {
        if (mPreviewTabId != Tab.INVALID_TAB_ID && mActivity.areTabModelsInitialized()) {
            Tab p = mActivity.getTabModelSelector().getTabById(mPreviewTabId);
            if (p != null && !p.isDestroyed() && !p.isClosing()) return p;
        }
        return currentTab();
    }

    private void setSwitcherStatusBar(boolean dark) {
        if (dark == mSwitcherStatusDark) return;
        mSwitcherStatusDark = dark;
        StatusBarColorController sb = mRoot.getStatusBarColorController();
        if (dark) sb.onScrimColorChanged(BoneSwitcherLayout.BACKGROUND);
        else {
            ScrimManager sm = mRoot.getScrimManagerSupplier().get();
            Integer c = sm != null ? sm.getStatusBarColorSupplier().get() : null;
            sb.onScrimColorChanged(c != null ? c : Color.TRANSPARENT);
        }
        Window w = mActivity.getWindow();
        WindowInsetsController ic = w != null ? w.getInsetsController() : null;
        if (ic != null) {
            int lightNav = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            boolean wantLight = !dark && !BoneTheme.isNightMode(mActivity)
                    && !(mActivity.areTabModelsInitialized()
                            && mActivity.getTabModelSelector().isIncognitoSelected());
            ic.setSystemBarsAppearance(wantLight ? lightNav : 0, lightNav);
        }
    }

    static int countRealTabs(TabModel m) {
        int n = 0;
        for (int i = 0; i < m.getCount(); i++) {
            Tab t = m.getTabAt(i);
            if (t != null && !t.isClosing() && !isEmptyState(t)) n++;
        }
        return n;
    }

    private void updateTabCount() {
        if (mChromeView == null || mActivity.isActivityFinishingOrDestroyed() || !mActivity.areTabModelsInitialized()) return;
        int total = 0;
        for (TabModel m : mActivity.getTabModelSelector().getModels()) total += countRealTabs(m);
        mChromeView.dock().setTabCount(total);
    }

    private void syncLoadProgress(@Nullable Tab tab) {
        if (mChromeView == null) return;
        GURL u = pendingOrVisibleUrl(tab);
        if (tab != null && !tab.isDestroyed() && tab.isLoading() && u != null && !UrlUtilities.isNtpUrl(u)) {
            mChromeView.setLoadProgress(true, Math.max(0.08f, safeProg(tab)));
        } else {
            mChromeView.setLoadProgress(false, 0f);
        }
    }

    private static float safeProg(@Nullable Tab t) {
        return t == null || t.isDestroyed() || t.getWebContents() == null ? 0f : t.getProgress();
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

    private static String displayHost(@Nullable GURL u) {
        return u == null || !u.isValid() || u.isEmpty() || UrlUtilities.isNtpUrl(u) ? "" : BoneFormatters.stripWww(u.getHost());
    }

    private static String labelForTab(@Nullable Tab t) {
        if (t == null) return "";
        if (t.isLoading()) { String p = displayHost(pendingOrVisibleUrl(t)); if (!p.isEmpty()) return p; }
        if (isEmptyState(t)) return "";
        if (t.isNativePage() && !t.getTitle().isEmpty()) return t.getTitle();
        return displayHost(t.getUrl());
    }

    private void updateNav() {
        if (mChromeView == null) return;
        Tab t = currentTab();
        GURL u = pendingOrVisibleUrl(t);
        // Continuity principle: never visually dim/disable dock buttons on transient layout flips
        // (e.g. LayoutType.BONE_SWITCHER during bar swipe-up/down). State belongs to the tab only.
        if (t == null || t.isNativePage() || isEmptyState(t)) mChromeView.dock().setNavState(BoneBar.NAV_RELOAD, false);
        else if (t.isLoading() && u != null && !UrlUtilities.isNtpUrl(u)) mChromeView.dock().setNavState(BoneBar.NAV_STOP, true);
        else mChromeView.dock().setNavState(t.canGoForward() ? BoneBar.NAV_FORWARD : BoneBar.NAV_RELOAD, true);
    }

    private void navigate() {
        if (mLayouts.getActiveLayoutType() != LayoutType.BROWSING) return;
        Tab t = mTabProvider.get();
        if (t == null) return;
        if (t.isLoading()) t.stopLoading();
        else if (!isEmptyState(t)) { if (t.canGoForward()) t.goForward(); else t.reload(); }
        updateNav();
    }

    private void toggleSwitcher() {
        if (mLayouts.getActiveLayoutType() == LayoutType.BONE_SWITCHER) {
            BoneSwitcherLayout.closeToCenteredCard(mLayouts);
        } else {
            BoneThumbnails.capture(mActivity.getTabContentManager(), currentTab());
            mLayouts.showLayout(LayoutType.BONE_SWITCHER, true);
        }
    }

    private void cancelPendingFind() {
        if (mPendingFindObserver != null) {
            mLayouts.removeObserver(mPendingFindObserver);
            mPendingFindObserver = null;
        }
    }

    private void dismissControlCenter() {
        if (mControlCenter != null) { BoneControlCenter cc = mControlCenter; mControlCenter = null; cc.dismiss(); }
    }

    private boolean dismissControlCenterForHandoff() {
        if (mControlCenter == null) return false;
        BoneControlCenter cc = mControlCenter;
        mControlCenter = null;
        cc.dismissForHandoff();
        return true;
    }

    private void openControlCenter() {
        openControlCenter(BoneControlCenter.StartPage.HOME);
    }

    private void openControlCenter(boolean startAtUpdates) {
        openControlCenter(startAtUpdates ? BoneControlCenter.StartPage.UPDATES : BoneControlCenter.StartPage.HOME);
    }

    private void openControlCenter(BoneControlCenter.StartPage startPage) {
        if (mActivity.isActivityFinishingOrDestroyed() || mChromeView == null) return;
        cancelPendingFind();
        if (mFindBar != null) mFindBar.dismiss();
        dismissControlCenter();
        boolean showDockCap = mLayouts.getActiveLayoutType() == LayoutType.BROWSING;
        BoneControlCenter[] ref = new BoneControlCenter[1];
        ref[0] = BoneControlCenter.show(
                mActivity, currentTab(), mChromeView, showDockCap, startPage,
                new BoneControlCenter.Host() {
                    @Override public void onPinsChanged() { updateChrome(); updateTabCount(); }
                    @Override public void onFindInPage() { openFindInPage(); }
                    @Override public void onNewPrivate() {
                        if (mActivity.areTabModelsInitialized()) {
                            openSearchFrom(mActivity.getTabModelSelector(), true, true);
                        }
                    }
                    @Override public void onScanQr() { openQrScanner(); }
                    @Override public void onDismissed() {
                        if (mControlCenter == ref[0]) {
                            mControlCenter = null;
                        }
                    }
                });
        mControlCenter = ref[0];
    }

    private void openFindInPage() {
        if (mFindBar == null) return;
        cancelPendingFind();
        int active = mLayouts.getActiveLayoutType();
        if (active != LayoutType.BROWSING || mLayouts.isLayoutStartingToShow(LayoutType.BROWSING)) {
            if (active == LayoutType.BONE_SWITCHER) {
                BoneSwitcherLayout.exitImmediatelyForSearch(mLayouts);
            } else {
                mLayouts.showLayout(LayoutType.BROWSING, false);
            }
            LayoutStateObserver obs = new LayoutStateObserver() {
                @Override public void onFinishedShowing(@LayoutType int type) {
                    if (type != LayoutType.BROWSING) return;
                    cancelPendingFind();
                    mToolbar.post(() -> {
                        if (!mActivity.isActivityFinishingOrDestroyed() && mFindBar != null
                                && mLayouts.getActiveLayoutType() == LayoutType.BROWSING) {
                            mFindBar.open(currentTab());
                        }
                    });
                }
            };
            mPendingFindObserver = obs;
            mLayouts.addObserver(obs);
        } else {
            mFindBar.open(currentTab());
        }
    }

    private void openQrScanner() { BoneQrScanner.open(mActivity, mActivity.getWindowAndroid(), this::openScanned); }

    private void openScanned(String raw) {
        if (mActivity.isActivityFinishingOrDestroyed()) return;
        if (mQrSheet != null) { mQrSheet.dismiss(); mQrSheet = null; }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) { showSnackbarFrom(mActivity, "Empty QR code"); return; }
        Tab cur = currentTab();
        mQrSheet = BoneQrSheet.show(mActivity, trimmed, cur, cur != null && isEmptyState(cur), new BoneQrSheet.Host() {
            @Override public void openUrl(String url, boolean newTab) {
                if (mLayouts.getActiveLayoutType() == LayoutType.BONE_SWITCHER) mLayouts.showLayout(LayoutType.BROWSING, true);
                Tab t = currentTab();
                LoadUrlParams p = new LoadUrlParams(url, PageTransition.LINK);
                if (t == null) {
                    if (mActivity.areTabModelsInitialized()) {
                        mActivity.getTabModelSelector().openNewTab(p, TabLaunchType.FROM_CHROME_UI, null,
                                mActivity.getTabModelSelector().isIncognitoSelected());
                    }
                } else if (!newTab || isEmptyState(t)) {
                    t.loadUrl(p);
                } else {
                    BoneThumbnails.capture(mActivity.getTabContentManager(), t);
                    mActivity.getTabModelSelector().openNewTab(p, TabLaunchType.FROM_CHROME_UI, t, t.isIncognitoBranded());
                }
            }
            @Override public void openSearch(String q) { mToolbar.post(() -> BoneBrowser.this.openSearch(true, q)); }
            @Override public void copyUrl(GURL u) { Clipboard.getInstance().copyUrlToClipboard(u); showSnackbarFrom(mActivity, "Link copied"); }
            @Override public void copyText(String lbl, String v, boolean sens) {
                if (sens) Clipboard.getInstance().setPassword(v);
                else Clipboard.getInstance().setText(lbl, v, false);
                showSnackbarFrom(mActivity, "Copied");
            }
            @Override public void rescan() { mToolbar.post(BoneBrowser.this::openQrScanner); }
        });
    }

    private void openSearch(boolean newTab, @Nullable String text) { openSearch(newTab, text, false); }
    private void openSearch(boolean newTab, @Nullable String text, boolean continuousHandoff) {
        cancelPendingFind();
        if (mFindBar != null) mFindBar.dismiss();
        if (mSearch != null) mSearch.openSearch(newTab, text, continuousHandoff);
    }
    private @Nullable Tab currentTab() { return mActivity.areTabModelsInitialized() ? mActivity.getTabModelSelector().getCurrentTab() : null; }

    // -------------------------------------------------------------------------
    // BoneKeyboardShortcuts.Host

    private void dismissOverlaysForNavigation() {
        dismissControlCenter();
        cancelPendingFind();
        if (mFindBar != null) mFindBar.dismiss();
        if (mSearch != null && mSearch.isOpen()) mSearch.dismissSearch();
    }

    static int countRealTabsExcluding(TabModel m, int excludeTabId) {
        int n = 0;
        for (int i = 0; i < m.getCount(); i++) {
            Tab t = m.getTabAt(i);
            if (t != null && !t.isClosing() && t.getId() != excludeTabId && !isEmptyState(t)) n++;
        }
        return n;
    }

    @Override public Surface activeSurface() {
        if (mFindBar != null && mFindBar.isOpen()) return Surface.FIND;
        if (mSearch != null && mSearch.isOpen()) return Surface.SEARCH;
        if (mControlCenter != null) return Surface.CONTROL_CENTER;
        if (mLayouts.getActiveLayoutType() == LayoutType.BONE_SWITCHER) return Surface.SWITCHER;
        return Surface.BROWSING;
    }

    @Override public boolean onShortcutEscape() {
        if (mFindBar != null && mFindBar.isOpen()) {
            mFindBar.dismiss();
            return true;
        }
        if (mSearch != null && mSearch.isOpen()) {
            mSearch.dismissSearch();
            return true;
        }
        if (mControlCenter != null) {
            return mControlCenter.handleEscape();
        }
        if (mLayouts.getActiveLayoutType() == LayoutType.BONE_SWITCHER) {
            BoneSwitcherLayout.closeToCenteredCard(mLayouts);
            return true;
        }
        return false;
    }

    @Override public void onShortcutFocusAddressBar() {
        boolean handoff = dismissControlCenterForHandoff();
        cancelPendingFind();
        if (mFindBar != null) mFindBar.dismiss();
        if (mSearch == null) return;
        Tab tab = currentTab();
        String url = tab != null && BoneControlCenter.isWebPage(tab) ? tab.getUrl().getSpec() : null;
        mSearch.openForAddressBar(url, handoff);
    }

    @Override public void onShortcutFocusSearch() {
        boolean handoff = dismissControlCenterForHandoff();
        cancelPendingFind();
        if (mFindBar != null) mFindBar.dismiss();
        if (mSearch == null) return;
        boolean inc = mActivity.areTabModelsInitialized()
                && mActivity.getTabModelSelector().isIncognitoSelected();
        mSearch.openForSearch(false, inc, handoff);
    }

    @Override public boolean onShortcutFindInPage() {
        Tab tab = currentTab();
        if (tab != null && !tab.isDestroyed()) {
            NativePage np = tab.getNativePage();
            if (np != null && np.isPdf() && np instanceof PdfPage pdf) {
                return pdf.findInPage();
            }
        }
        dismissControlCenterForHandoff();
        if (mSearch != null && mSearch.isOpen()) mSearch.dismissSearch();
        openFindInPage();
        return true;
    }

    @Override public void onShortcutFindStep(boolean forward) {
        if (mFindBar != null && mFindBar.isOpen()) {
            if (forward) mFindBar.findNext();
            else mFindBar.findPrevious();
            return;
        }
        onShortcutFindInPage();
    }

    @Override public void onShortcutFindRefocus() {
        if (mFindBar != null && mFindBar.isOpen()) mFindBar.focusAndSelectAll();
        else onShortcutFindInPage();
    }

    @Override public void onShortcutSearchStep(int delta, boolean wrap) {
        if (mSearch != null) mSearch.stepSelection(delta, wrap);
    }

    @Override public boolean onShortcutSearchAcceptInline() {
        return mSearch != null && mSearch.acceptInlineCompletionIfAtEnd();
    }

    @Override public void onShortcutSearchActivate() {
        if (mSearch != null) mSearch.activateSelectionOrSubmit();
    }

    @Override public void onShortcutSwitcherStep(int delta, boolean wrap) {
        BoneSwitcherLayout.stepCardFromKeyboard(mLayouts, delta, wrap);
    }

    @Override public void onShortcutSwitcherOpenCentered() {
        BoneSwitcherLayout.openCenteredCardFromKeyboard(mLayouts);
    }

    @Override public void onShortcutSwitcherCloseCentered() {
        BoneSwitcherLayout.closeCenteredCardFromKeyboard(mLayouts);
    }

    @Override public void onShortcutNewTab(boolean incognito) {
        if (!mActivity.areTabModelsInitialized()) return;
        boolean handoff = dismissControlCenterForHandoff();
        cancelPendingFind();
        if (mFindBar != null) mFindBar.dismiss();
        TabModelSelector sel = mActivity.getTabModelSelector();
        if (incognito && !isIncognitoEnabled(sel)) return;
        if (sel.isTabStateInitialized()) {
            sel.getModel(false).commitAllTabClosures();
            sel.getModel(true).commitAllTabClosures();
            if (incognito) {
                if (sel.getModel(true).getCount() == 0) {
                    sel.selectModel(true);
                    sel.getTabCreatorManager().getTabCreator(true).launchUrl(EMPTY_STATE_URL, TabLaunchType.FROM_CHROME_UI);
                } else if (!sel.getCurrentModel().isIncognito()) {
                    sel.selectModel(true);
                }
            } else if (sel.getCurrentModel().isIncognito()) {
                sel.selectModel(false);
            }
        }
        if (mSearch != null) mSearch.openForSearch(true, incognito, handoff);
    }

    @Override public void onShortcutCloseTab() {
        if (mLayouts.getActiveLayoutType() == LayoutType.BONE_SWITCHER) {
            BoneSwitcherLayout.closeCenteredCardFromKeyboard(mLayouts);
            return;
        }
        dismissOverlaysForNavigation();
        if (!mActivity.areTabModelsInitialized()) return;
        TabModelSelector sel = mActivity.getTabModelSelector();
        Tab tab = sel.getCurrentTab();
        if (tab == null || tab.isClosing() || tab.isDestroyed()) return;
        if (isEmptyState(tab)) {
            openSearch(false, null);
            return;
        }
        if (BonePinStore.isTabPinned(tab)) {
            showSnackbarFrom(mActivity, "Pinned tab — unpin to close");
            return;
        }
        boolean inc = tab.isIncognitoBranded();
        TabModel model = sel.getModel(inc);
        Tab nextEmpty = null;
        if (countRealTabsExcluding(model, tab.getId()) == 0) {
            nextEmpty = openEmptyState(sel, inc);
        }
        TabClosureParams.Builder closeBuilder = TabClosureParams.closeTab(tab)
                .allowUndo(false)
                .tabClosingSource(TabClosingSource.KEYBOARD_SHORTCUT);
        if (nextEmpty != null && nextEmpty != tab && nextEmpty.isIncognitoBranded() == inc) {
            closeBuilder.recommendedNextTab(nextEmpty);
        }
        model.getTabRemover().closeTabs(closeBuilder.build(), /* allowDialog= */ false);
    }

    @Override public void onShortcutCycleTab(int delta) {
        if (mLayouts.getActiveLayoutType() == LayoutType.BONE_SWITCHER) {
            BoneSwitcherLayout.stepCardFromKeyboard(mLayouts, delta, true);
            return;
        }
        dismissOverlaysForNavigation();
        if (!mActivity.areTabModelsInitialized()) return;
        TabModel model = mActivity.getTabModelSelector().getCurrentModel();
        if (model == null) return;
        int count = model.getCount();
        if (count > 1) {
            int cur = model.index();
            int next = cur == TabModel.INVALID_TAB_INDEX ? 0 : (cur + delta + count) % count;
            TabModelUtils.setIndex(model, next);
        }
    }

    @Override public void onShortcutSelectTab(int index, boolean last) {
        if (mLayouts.getActiveLayoutType() == LayoutType.BONE_SWITCHER) {
            BoneSwitcherLayout.openCardAtFromKeyboard(mLayouts, index, last);
            return;
        }
        dismissOverlaysForNavigation();
        if (!mActivity.areTabModelsInitialized()) return;
        TabModel model = mActivity.getTabModelSelector().getCurrentModel();
        if (model == null) return;
        int count = model.getCount();
        if (count > 0) {
            int target = last ? count - 1 : index;
            if (target >= 0 && target < count) TabModelUtils.setIndex(model, target);
        }
    }

    @Override public void onShortcutToggleSwitcher() {
        dismissOverlaysForNavigation();
        toggleSwitcher();
    }

    @Override public void onShortcutToggleControlCenter() {
        if (mControlCenter != null) {
            mControlCenter.dismissAnimated(null);
        } else {
            cancelPendingFind();
            if (mFindBar != null) mFindBar.dismiss();
            if (mSearch != null && mSearch.isOpen()) mSearch.dismissSearch();
            openControlCenter();
        }
    }

    @Override public void onShortcutOpenSettings() {
        cancelPendingFind();
        if (mFindBar != null) mFindBar.dismiss();
        if (mSearch != null && mSearch.isOpen()) mSearch.dismissSearch();
        openControlCenter(BoneControlCenter.StartPage.SETTINGS);
    }

    private boolean prepareUpstreamMenuOrKeyboardAction(int id) {
        if (id == R.id.open_history_menu_id || id == R.id.downloads_menu_id) {
            dismissOverlaysForNavigation();
            return false;
        }
        if (id == R.id.open_recently_closed_tab) {
            dismissOverlaysForNavigation();
            if (mLayouts.getActiveLayoutType() == LayoutType.BONE_SWITCHER) {
                mLayouts.showLayout(LayoutType.BROWSING, false);
            }
            return false;
        }
        if (id == R.id.reload_menu_id
                || id == R.id.reload_ignoring_cache
                || id == R.id.back_menu_id
                || id == R.id.forward_menu_id
                || id == R.id.zoom_in
                || id == R.id.zoom_out
                || id == R.id.zoom_reset
                || id == R.id.print_id
                || id == R.id.offline_page_id
                || id == R.id.view_source) {
            if (mLayouts.getActiveLayoutType() == LayoutType.BONE_SWITCHER) return true;
            dismissOverlaysForNavigation();
            return false;
        }
        return false;
    }

    // -------------------------------------------------------------------------
    // Static entrypoints

    public static boolean dispatchKeyEvent(ChromeActivity ca, KeyEvent event) {
        BoneBrowser b = sBrowsers.get(ca);
        return b != null && BoneKeyboardShortcuts.dispatchKeyEvent(ca, b, event);
    }

    public static boolean onKeyDown(ChromeActivity ca, KeyEvent event) {
        BoneBrowser b = sBrowsers.get(ca);
        return b != null && BoneKeyboardShortcuts.onKeyDown(ca, b, event);
    }

    public static boolean onMenuOrKeyboardAction(ChromeActivity ca, int id, boolean fromMenu) {
        BoneBrowser b = sBrowsers.get(ca);
        if (b == null) return false;
        if (BoneKeyboardShortcuts.onMenuOrKeyboardAction(b, id, fromMenu)) return true;
        return b.prepareUpstreamMenuOrKeyboardAction(id);
    }

    private static @Nullable BoneBrowser findBrowser(TabModelSelector sel) {
        for (BoneBrowser b : sBrowsers.values()) {
            if (b.mActivity.areTabModelsInitialized() && b.mActivity.getTabModelSelector() == sel) return b;
        }
        return null;
    }

    static boolean isIncognitoEnabled(TabModelSelector sel) {
        Profile p = sel.getModel(false).getProfile();
        return p != null && IncognitoUtils.isIncognitoModeEnabled(p);
    }

    public static void openControlCenterFrom(@Nullable TabModelSelector sel) {
        if (sel == null) return;
        BoneBrowser b = findBrowser(sel);
        if (b != null) b.openControlCenter();
    }

    private void installTwoFingerBarGesture() {
        CompositorViewHolder cvh = mActivity.getCompositorViewHolderSupplier().get();
        if (cvh == null) return;
        TouchEventObserver obs = new TouchEventObserver() {
            @Override public boolean mayInterceptTouchSequenceInWebContents() { return true; }
            @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
                observeTwoFingerBarToggle(ev);
                return mTwoFingerFired;
            }
            @Override public boolean onTouchEvent(MotionEvent ev) {
                if (!mTwoFingerFired) return false;
                int act = ev.getActionMasked();
                if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    mTwoFingerFired = false;
                    mTwoFingerTrack = false;
                }
                return true;
            }
        };
        cvh.addTouchEventObserver(obs);
        mOnDestroy.add(() -> cvh.removeTouchEventObserver(obs));
    }

    private void observeTwoFingerBarToggle(MotionEvent ev) {
        if (mChromeView == null || mControlCenter != null
                || (mSearch != null && mSearch.isOpen())
                || (mFindBar != null && mFindBar.isOpen())
                || mLayouts.getActiveLayoutType() != LayoutType.BROWSING) {
            mTwoFingerTrack = mTwoFingerFired = false;
            return;
        }
        int act = ev.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) {
            mTwoFingerTrack = mTwoFingerFired = false;
        } else if (act == MotionEvent.ACTION_POINTER_DOWN && ev.getPointerCount() == 2) {
            mTfId0 = ev.getPointerId(0);
            mTfId1 = ev.getPointerId(1);
            mTfX0 = ev.getX(0); mTfY0 = ev.getY(0);
            mTfX1 = ev.getX(1); mTfY1 = ev.getY(1);
            mTfSpan0 = (float) Math.hypot(mTfX1 - mTfX0, mTfY1 - mTfY0);
            mTwoFingerTrack = true;
            mTwoFingerFired = false;
        } else if (act == MotionEvent.ACTION_MOVE && mTwoFingerTrack && !mTwoFingerFired && ev.getPointerCount() >= 2) {
            int i0 = ev.findPointerIndex(mTfId0), i1 = ev.findPointerIndex(mTfId1);
            if (i0 < 0 || i1 < 0) { mTwoFingerTrack = false; return; }
            float x0 = ev.getX(i0), y0 = ev.getY(i0);
            float x1 = ev.getX(i1), y1 = ev.getY(i1);
            float dy0 = y0 - mTfY0, dy1 = y1 - mTfY1;
            float avgDx = Math.abs(((x0 - mTfX0) + (x1 - mTfX1)) * 0.5f);
            float span = (float) Math.hypot(x1 - x0, y1 - y0);
            float dSpan = Math.abs(span - mTfSpan0);
            float thresh = 42f * mActivity.getResources().getDisplayMetrics().density;
            // Require both fingers moving parallel vertically with minimal pinch/spread delta.
            if (dy0 > thresh && dy1 > thresh && dSpan < Math.min(dy0, dy1) * 0.45f && Math.min(dy0, dy1) > avgDx * 1.3f) {
                mTwoFingerFired = true;
                if (!mChromeView.isManualHidden()) {
                    BoneUiKit.hapticTick(mChromeView);
                    setBottomBarHidden(true);
                }
            } else if (dy0 < -thresh && dy1 < -thresh && dSpan < Math.min(-dy0, -dy1) * 0.45f && Math.min(-dy0, -dy1) > avgDx * 1.3f) {
                mTwoFingerFired = true;
                if (mChromeView.isManualHidden()) {
                    BoneUiKit.hapticTick(mChromeView);
                    setBottomBarHidden(false);
                }
            }
        } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL
                || (act == MotionEvent.ACTION_POINTER_UP && ev.getPointerCount() <= 2)) {
            mTwoFingerTrack = false;
        }
    }

    public static void openSearchFromContext(Context ctx) {
        Activity a = org.chromium.base.ContextUtils.activityFromContext(ctx);
        BoneBrowser b = a != null ? sBrowsers.get(a) : null;
        if (b != null) b.openSearch(false, null);
    }

    public static void openSearchFrom(TabModelSelector sel, boolean inc) {
        openSearchFrom(sel, inc, false);
    }

    public static void openSearchFrom(TabModelSelector sel, boolean inc, boolean continuousHandoff) {
        if (sel.isTabStateInitialized()) {
            sel.getModel(false).commitAllTabClosures();
            sel.getModel(true).commitAllTabClosures();
            if (inc) {
                if (!isIncognitoEnabled(sel)) return;
                if (sel.getModel(true).getCount() == 0) {
                    sel.selectModel(true);
                    sel.getTabCreatorManager().getTabCreator(true).launchUrl(EMPTY_STATE_URL, TabLaunchType.FROM_CHROME_UI);
                } else if (!sel.getCurrentModel().isIncognito()) sel.selectModel(true);
            } else if (sel.getCurrentModel().isIncognito()) {
                sel.selectModel(false);
            }
        }
        BoneBrowser b = findBrowser(sel);
        if (b != null) b.openSearch(true, null, continuousHandoff);
    }

    public static void showSnackbarFrom(ChromeActivity ca, String msg) {
        if (!ca.isActivityFinishingOrDestroyed()) {
            ca.getSnackbarManager().showSnackbar(
                    Snackbar.make(msg, null, Snackbar.TYPE_ACTION, Snackbar.UMA_UNKNOWN).setDuration(2000));
        }
    }

    public static void showSnackbarFrom(TabModelSelector sel, String msg) {
        BoneBrowser b = findBrowser(sel);
        if (b != null) showSnackbarFrom(b.mActivity, msg);
    }

    public static boolean searchInsteadOfNtp(Activity a, boolean inc) {
        BoneBrowser b = sBrowsers.get(a);
        if (b == null || !b.mActivity.areTabModelsInitialized()) return false;
        TabModelSelector sel = b.mActivity.getTabModelSelector();
        if (!sel.isTabStateInitialized()) return false;
        TabModel m = sel.getModel(inc);
        if (m.getCount() == 0) {
            if (inc) {
                TabModelObserver obs = new TabModelObserver() {
                    @Override public void didAddTab(Tab t, @TabLaunchType int ty, @TabCreationState int s, boolean sel2) {
                        m.removeObserver(this);
                        b.mToolbar.post(() -> {
                            if (!b.mActivity.isActivityFinishingOrDestroyed() && b.currentTab() == t && isEmptyState(t)) {
                                b.openSearch(true, null);
                            }
                        });
                    }
                };
                m.addObserver(obs);
                b.mOnDestroy.add(() -> m.removeObserver(obs));
            }
            return false;
        }
        if (sel.getCurrentModel().isIncognito() != inc) sel.selectModel(inc);
        if (sel.getCurrentTab() == null) return false;
        b.openSearch(true, null);
        return true;
    }

    public static @Nullable Tab openEmptyState(TabModelSelector sel) {
        return openEmptyState(sel, false);
    }

    public static @Nullable Tab openEmptyState(TabModelSelector sel, boolean incognito) {
        boolean targetInc = incognito && isIncognitoEnabled(sel);
        if (sel.isIncognitoSelected() != targetInc) sel.selectModel(targetInc);
        TabModel model = sel.getModel(targetInc);
        for (int i = 0; i < model.getCount(); i++) {
            Tab t = model.getTabAt(i);
            if (t != null && !t.isClosing() && !t.isDestroyed() && isEmptyState(t)) {
                TabModelUtils.setIndex(model, i);
                return t;
            }
        }
        return sel.getTabCreatorManager().getTabCreator(targetInc)
                .launchUrl(EMPTY_STATE_URL, TabLaunchType.FROM_CHROME_UI);
    }

    public static boolean isEmptyState(Tab t) {
        return !t.isFrozen() && UrlUtilities.isNtpUrl(t.getUrl()) && !t.canGoBack() && !t.canGoForward();
    }

    private static void dropEmptyStateEntry(Tab tab) {
        WebContents c = tab.getWebContents();
        if (c == null) return;
        NavigationController nc = c.getNavigationController();
        if (nc.getLastCommittedEntryIndex() < 1) return;
        NavigationEntry first = nc.getEntryAtIndex(0);
        if (first != null && UrlUtilities.isNtpUrl(first.getUrl())) nc.removeEntryAtIndex(0);
    }

    private void settleAddedTab(TabModel m, Tab tab, @TabLaunchType int type, @Nullable Tab prev) {
        if (mActivity.isActivityFinishingOrDestroyed() || tab.isClosing() || tab.isDestroyed()) return;
        if (!isEmptyState(tab)) { closeEmptyStates(m, tab); updateTabCount(); return; }
        boolean others = false;
        for (int i = 0; i < m.getCount(); i++) {
            Tab o = m.getTabAt(i);
            if (o != null && o != tab && !o.isClosing()) { others = true; break; }
        }
        if (others) {
            Tab next = prev != null && prev != tab && !prev.isClosing() ? prev : null;
            m.getTabRemover().closeTabs(TabClosureParams.closeTab(tab).allowUndo(false).recommendedNextTab(next).build(), false);
            openSearch(true, null);
        } else if ((type == TabLaunchType.FROM_LAUNCHER_SHORTCUT || type == TabLaunchType.FROM_CHROME_UI)
                && currentTab() == tab && mLayouts.getActiveLayoutType() != LayoutType.BONE_SWITCHER
                && (mSearch == null || !mSearch.isOpen())) {
            openSearch(true, null);
        }
        updateTabCount();
        mToolbar.removeCallbacks(mAutoUpdateCheck);
        mToolbar.postDelayed(mAutoUpdateCheck, 6000L);
    }

    private void settleStartup(TabModelSelector sel) {
        if (mActivity.isActivityFinishingOrDestroyed()) return;
        BonePinStore.reconcileWithModels(sel);
        BonePinStore.pruneInactiveTabs(mActivity, sel);
        TabModel m = sel.getModel(false);
        Tab cur = currentTab();
        boolean showingEmpty = cur != null && !cur.isIncognito() && isEmptyState(cur);
        Tab real = null;
        for (int i = 0; i < m.getCount() && real == null; i++) {
            Tab t = m.getTabAt(i);
            if (t != null && !t.isClosing() && !isEmptyState(t)) real = t;
        }
        if (real == null) {
            if (showingEmpty && (mSearch == null || !mSearch.isOpen())) openSearch(true, null);
        } else {
            closeEmptyStates(m, real);
            if (showingEmpty) openSearch(true, null);
        }
        cleanupUnusedIncognitoEmptyState(sel);
        updateTabCount();
        mToolbar.removeCallbacks(mAutoUpdateCheck);
        mToolbar.postDelayed(mAutoUpdateCheck, 6000L);
    }

    private void cleanupUnusedIncognitoEmptyState(TabModelSelector sel) {
        if (mActivity.isActivityFinishingOrDestroyed() || !sel.isTabStateInitialized()) return;
        if (sel.isIncognitoSelected()) return;
        TabModel inc = sel.getModel(true);
        if (inc.getCount() > 0 && countRealTabs(inc) == 0) {
            closeEmptyStates(inc, null);
        }
    }

    private static void closeEmptyStates(TabModel m, @Nullable Tab keep) {
        List<Tab> empty = new ArrayList<>();
        for (int i = 0; i < m.getCount(); i++) {
            Tab t = m.getTabAt(i);
            if (t != null && t != keep && isEmptyState(t)) empty.add(t);
        }
        if (!empty.isEmpty()) m.getTabRemover().closeTabs(TabClosureParams.closeTabs(empty).allowUndo(false).build(), false);
    }
}
