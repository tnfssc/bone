// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.chromium.base.CommandLine;
import org.chromium.base.ContextUtils;
import org.chromium.base.ThreadUtils;
import org.chromium.base.supplier.NonNullObservableSupplier;
import org.chromium.base.supplier.ObservableSuppliers;
import org.chromium.base.supplier.SettableNonNullObservableSupplier;
import org.chromium.bone.motion.MathCurves;
import org.chromium.bone.motion.Spring1D;
import org.chromium.bone.motion.VelocityEstimator;
import org.chromium.bone.switcher.BonePinStore;
import org.chromium.bone.switcher.DeckGeometry;
import org.chromium.bone.switcher.DeckGeometry.CardPose;
import org.chromium.bone.switcher.DeckGeometry.FrameMetrics;
import org.chromium.bone.ui.BoneAccent;
import org.chromium.bone.ui.BoneFormatters;
import org.chromium.bone.ui.BoneHaptics;
import org.chromium.bone.ui.BoneIconDrawable;
import org.chromium.bone.ui.BoneIconDrawable.Glyph;
import org.chromium.bone.ui.BoneMenu;
import org.chromium.bone.ui.BoneSurfaces;
import org.chromium.bone.ui.BoneTheme;
import org.chromium.bone.ui.BoneUiKit;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.chrome.R;
import org.chromium.chrome.browser.browser_controls.BrowserControlsStateProvider;
import org.chromium.chrome.browser.browser_controls.BrowserControlsStateProvider.ControlsPosition;
import org.chromium.chrome.browser.compositor.layouts.Layout;
import org.chromium.chrome.browser.compositor.layouts.LayoutManagerHost;
import org.chromium.chrome.browser.compositor.layouts.LayoutManagerImpl;
import org.chromium.chrome.browser.compositor.layouts.LayoutRenderHost;
import org.chromium.chrome.browser.compositor.layouts.components.LayoutTab;
import org.chromium.chrome.browser.flags.ChromeSwitches;
import org.chromium.chrome.browser.layouts.EventFilter;
import org.chromium.chrome.browser.layouts.LayoutType;
import org.chromium.chrome.browser.layouts.scene_layer.SceneLayer;
import org.chromium.chrome.browser.profiles.Profile;
import org.chromium.chrome.browser.recent_tabs.RecentlyClosedBridge;
import org.chromium.chrome.browser.recent_tabs.RecentlyClosedEntry;
import org.chromium.chrome.browser.recent_tabs.RecentlyClosedTab;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.chrome.browser.tab.TabLaunchType;
import org.chromium.chrome.browser.tab.TabSelectionType;
import org.chromium.chrome.browser.tab_ui.TabContentManager;
import org.chromium.chrome.browser.tabmodel.TabClosingSource;
import org.chromium.chrome.browser.tabmodel.TabClosureParams;
import org.chromium.chrome.browser.tabmodel.TabModel;
import org.chromium.chrome.browser.tabmodel.TabModelSelector;
import org.chromium.chrome.browser.tabmodel.TabModelSelectorTabModelObserver;
import org.chromium.chrome.browser.tabmodel.TabModelUtils;
import org.chromium.components.browser_ui.widget.gesture.BackPressHandler.BackPressResult;
import org.chromium.components.browser_ui.widget.gesture.SwipeGestureListener.ScrollDirection;
import org.chromium.components.browser_ui.widget.gesture.SwipeGestureListener.SwipeHandler;
import org.chromium.components.embedder_support.util.UrlUtilities;
import org.chromium.content_public.browser.LoadUrlParams;
import org.chromium.ui.base.Clipboard;
import org.chromium.ui.base.DeviceFormFactor;
import org.chromium.ui.base.PageTransition;
import org.chromium.ui.mojom.WindowOpenDisposition;
import org.chromium.ui.resources.ResourceManager;
import org.chromium.url.GURL;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/**
 * Bone's horizontal overlapping-stack tab switcher with 3-bucket switcher bar ({@code Tabs |
 * Private | Closed} + detached {@code +} with swipe-up Scan QR), backed by {@link DeckGeometry}
 * and {@link BoneSwitcherSceneLayer}.
 */
@NullMarked
public class BoneSwitcherLayout extends Layout {
    static final int BACKGROUND = 0xFF0B0B0D;
    private static final float PROTO_WIDTH = 380f, SWITCH_TRAVEL = 300f, DECK_DRAG_PITCH = 245f;
    private static final int BUCKET_NORMAL = 0, BUCKET_PRIVATE = 1, BUCKET_CLOSED = 2;
    private static final int MODE_NONE = 0, MODE_TABS = 1, MODE_SW = 2, MODE_CLOSE = 3, MODE_BUCKET = 4;
    private static final float CLOSE_LIFT = 145f, LONG_CLOSE_DEADZONE = 40f, LONG_CLOSE_TOP_FRAC = 0.30f;

    private static final WeakHashMap<LayoutManagerImpl, Consumer<Float>> sProgressListeners =
            new WeakHashMap<>();
    private static final WeakHashMap<LayoutManagerImpl, WeakReference<BoneSwitcherLayout>>
            sByManager = new WeakHashMap<>();

    private final LayoutManagerHost mHost;
    private final LayoutManagerImpl mManager;
    private final CardFilter mFilter;
    private final SettableNonNullObservableSupplier<Boolean> mBackPress =
            ObservableSuppliers.createNonNull(false);
    private final NonNullObservableSupplier<Boolean> mUpstreamBackPress;
    private final SettableNonNullObservableSupplier<Boolean> mMergedBackPress =
            ObservableSuppliers.createNonNull(false);

    private @Nullable BoneSwitcherSceneLayer mSceneLayer;
    private @Nullable TabModelSelectorTabModelObserver mModelObserver;
    private @Nullable RecentlyClosedBridge mRecentlyClosedBridge;
    private final List<RecentlyClosedTab> mClosedTabs = new ArrayList<>();

    private final Spring1D mSw = new Spring1D(0f, 0.001f);
    private final Spring1D mPos = new Spring1D(0f, 0.001f);
    private final Spring1D mBucketPos = new Spring1D(0f, 0.002f);
    private final Spring1D mBarFollowX = new Spring1D(0f, 0.5f);
    private final Spring1D mQrPop = new Spring1D(0f, 0.001f);

    private int mBucket = BUCKET_NORMAL, mCardBucket = BUCKET_NORMAL, mPeerBucket = -1;
    private final List<Card> mCards = new ArrayList<>(), mPeerCards = new ArrayList<>();
    private float mPeerPos, mSavedNormalPos = -1f, mSavedPrivatePos = -1f;
    private boolean mBucketScrubbing, mNeedsSync, mClosingTab, mEmptyStateAsked, mInShow;
    private int mThumbnailSlots = 2, mLiveTabId = Tab.INVALID_TAB_ID, mOpenTabId = Tab.INVALID_TAB_ID;
    private @Nullable List<Integer> mSentVisibleIds;
    private int mSentPrimaryId = Tab.INVALID_TAB_ID;

    // Bar swipe state (from page into switcher).
    private int mBarMode = MODE_NONE;
    private boolean mPillDragging, mEntryPending, mBarFromPage, mBarCloseLocked;
    private boolean mBarLongCloseArmed, mDirectCloseReturnToPage;
    private @Nullable Card mBarLongCloseCard;
    private float mBarP0, mBarS0, mBarLastTx, mBarFlingVx = Float.NaN, mBarFlingVy = Float.NaN;
    private final VelocityEstimator.Windowed mBarVelX = new VelocityEstimator.Windowed(90L);
    private final VelocityEstimator.Windowed mBarVelY = new VelocityEstimator.Windowed(90L);
    private long mBarLastSampleMs, mLastUpdateNs;

    // Overlay views over the compositor.
    private @Nullable ViewGroup mContainer;
    private @Nullable FrameLayout mOverlay, mFocusDeck;
    private float mOverlayWidth, mViewportTop, mLastPaintedBucketPos = Float.NaN;
    private final int[] mLocation = new int[2];
    private @Nullable TextView mHeader, mEmptyNormalHint, mEmptyPrivateHint;
    private @Nullable TextView mSegNormal, mSegPrivate, mSegClosed;
    private @Nullable FocusSlot mFocusSlotA, mFocusSlotB;
    private @Nullable ScrollView mClosedScroll;
    private @Nullable LinearLayout mClosedList, mBottomStack;
    private @Nullable SegmentPillView mSegPill;
    private @Nullable ImageButton mPlusBtn;
    private @Nullable GradientDrawable mPlusBg;
    private @Nullable BoneIconDrawable mPlusIcon;
    private BoneUiKit.@Nullable QrBubble mQrBubble;
    private @Nullable BoneMenu mContextMenu;
    private boolean mQrArmed, mClosedDirty = true, mLastPaintedScrubbing;
    private int mLastSegNormal = -1, mLastSegPrivate = -1, mLastSegClosed = -1;

    private final Runnable mPinsListener = () -> ThreadUtils.postOnUiThread(this::scheduleSync);
    private final Runnable mAccentListener =
            () ->
                    ThreadUtils.postOnUiThread(
                            () -> {
                                mLastPaintedBucketPos = Float.NaN;
                                mClosedDirty = true;
                                updateSegmentLabelsAndThumb();
                                requestUpdate();
                            });
    private final Runnable mToastListener = () -> ThreadUtils.postOnUiThread(this::requestUpdate);

    private static final class FocusSlot extends LinearLayout {
        final TextView title, domain;

        FocusSlot(Context ctx, float u) {
            super(ctx);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL);
            title = BoneUiKit.singleLineText(ctx, null, 14.5f, 0xFFF5F5F8, BoneTheme.TYPE_MEDIUM_BOLD);
            title.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14.5f * u);
            title.setGravity(Gravity.CENTER_HORIZONTAL);
            domain = BoneUiKit.singleLineText(ctx, null, 11.5f, 0x99F5F5F8, BoneTheme.TYPE_REGULAR);
            domain.setTextSize(TypedValue.COMPLEX_UNIT_PX, 11.5f * u);
            domain.setGravity(Gravity.CENTER_HORIZONTAL);
            addView(title);
            addView(domain);
        }
    }

    private static final class Card {
        final int tabId;
        final boolean incognito;
        final Spring1D lift = new Spring1D(0f, 0.3f), shift = new Spring1D(0f, 0.3f);
        boolean closing;
        @Nullable LayoutTab layoutTab;

        Card(int tabId, boolean incognito) {
            this.tabId = tabId;
            this.incognito = incognito;
        }
    }

    static void setProgressListener(LayoutManagerImpl manager, @Nullable Consumer<Float> listener) {
        if (listener == null) sProgressListeners.remove(manager);
        else sProgressListeners.put(manager, listener);
    }

    private static @Nullable BoneSwitcherLayout activeLayout(LayoutManagerImpl manager) {
        WeakReference<BoneSwitcherLayout> ref = sByManager.get(manager);
        BoneSwitcherLayout l = ref != null ? ref.get() : null;
        return l != null && l.isActive() ? l : null;
    }

    static DeckGeometry.@Nullable DomainSlideResult domainSlide(LayoutManagerImpl manager) {
        BoneSwitcherLayout l = activeLayout(manager);
        if (l == null || l.mBucket == BUCKET_CLOSED || l.mCards.isEmpty()) return null;
        return DeckGeometry.computeDomainSlide(
                tabIdsOf(l.mCards), l.mPos.position(), l.mOpenTabId, l.mBarMode == MODE_NONE);
    }

    static DeckGeometry.@Nullable DockMotionResult dockMotion(LayoutManagerImpl manager) {
        BoneSwitcherLayout l = activeLayout(manager);
        if (l == null) return null;
        float frontLift = 0f;
        boolean frontClosing = false;
        if (!l.mCards.isEmpty() && l.mBucket != BUCKET_CLOSED) {
            Card front = l.mCards.get(l.frontIndex());
            frontLift = front.lift.position();
            frontClosing = front.closing;
        }
        return DeckGeometry.computeDockMotion(l.frame(), frontLift, frontClosing, l.mBarFollowX.position());
    }

    static int previewTabId(LayoutManagerImpl manager) {
        DeckGeometry.DomainSlideResult slide = domainSlide(manager);
        return slide != null ? slide.baseTabId : Tab.INVALID_TAB_ID;
    }

    static void closeToCenteredCard(LayoutManagerImpl manager) {
        BoneSwitcherLayout l = activeLayout(manager);
        if (l == null) {
            manager.showLayout(LayoutType.BROWSING, true);
            return;
        }
        if (!l.isStartingToHide()) l.backToCurrentTab();
    }

    public static void exitImmediatelyForSearch(LayoutManagerImpl manager) {
        BoneSwitcherLayout l = activeLayout(manager);
        if (l != null) {
            l.mOpenTabId = Tab.INVALID_TAB_ID;
            l.mSw.set(0f);
        }
        manager.showLayout(LayoutType.BROWSING, false);
    }

    private static int[] tabIdsOf(List<Card> deck) {
        int[] ids = new int[deck.size()];
        for (int i = 0; i < ids.length; i++) ids[i] = deck.get(i).tabId;
        return ids;
    }

    private void notifyProgress(float sw) {
        Consumer<Float> listener = sProgressListeners.get(mManager);
        if (listener != null) listener.accept(MathCurves.clamp(sw, 0f, 1f));
    }

    public static @Nullable BoneSwitcherLayout create(
            LayoutManagerHost host,
            LayoutManagerImpl manager,
            NonNullObservableSupplier<Boolean> upstreamBackPress) {
        Context ctx = host.getContext();
        return DeviceFormFactor.isNonMultiDisplayContextOnTablet(ctx)
                ? null
                : new BoneSwitcherLayout(ctx, host, manager, host.getLayoutRenderHost(), upstreamBackPress);
    }

    private BoneSwitcherLayout(
            Context ctx,
            LayoutManagerHost host,
            LayoutManagerImpl manager,
            LayoutRenderHost renderHost,
            NonNullObservableSupplier<Boolean> upstreamBackPress) {
        super(ctx, manager, renderHost);
        mHost = host;
        mManager = manager;
        sByManager.put(manager, new WeakReference<>(this));
        mFilter = new CardFilter(ctx);
        mUpstreamBackPress = upstreamBackPress;
        mUpstreamBackPress.addSyncObserver(v -> updateMergedBackPress());
        mBackPress.addSyncObserver(v -> updateMergedBackPress());
    }

    public void init(TabModelSelector selector, TabContentManager content) {
        setTabModelSelector(selector);
        setTabContentManager(content);
        if (mSceneLayer == null) mSceneLayer = new BoneSwitcherSceneLayer(content);
        String slots = CommandLine.getInstance().getSwitchValue(ChromeSwitches.THUMBNAILS);
        mThumbnailSlots =
                slots != null
                        ? Integer.parseInt(slots)
                        : getContext().getResources().getInteger(R.integer.default_thumbnail_cache_size);
    }

    // ---------------------------------------------------------------------------------------
    // Hooks from LayoutManagerChrome.

    public boolean interceptShowLayout(@LayoutType int layoutType, boolean animate) {
        if (layoutType != LayoutType.HUB) return false;
        if (isActive()) {
            if (!mClosingTab && !isStartingToHide()) backToCurrentTab();
            return true;
        }
        if (!hasRealTabs()) {
            openSearchWithoutSwitcher();
            return true;
        }
        mManager.showLayout(LayoutType.BONE_SWITCHER, animate);
        return true;
    }

    public NonNullObservableSupplier<Boolean> getHandleBackPressChangedSupplier() {
        return mMergedBackPress;
    }

    public @BackPressResult int handleBackPress(IntSupplier upstream) {
        if (Boolean.TRUE.equals(mUpstreamBackPress.get()) || !mBackPress.get()) {
            return upstream.getAsInt();
        }
        backToCurrentTab();
        return BackPressResult.SUCCESS;
    }

    private void updateMergedBackPress() {
        mMergedBackPress.set(Boolean.TRUE.equals(mUpstreamBackPress.get()) || mBackPress.get());
    }

    public static SwipeHandler wrapSwipeHandler(
            @Nullable BoneSwitcherLayout sw, SwipeHandler upstream) {
        if (sw == null) return upstream;
        return new SwipeHandler() {
            private boolean mOwned;

            private boolean owns(@ScrollDirection int dir, MotionEvent e) {
                if (sw.isActive()) return !sw.isStartingToHide();
                return dir == ScrollDirection.UP
                        && sw.barAtBottom()
                        && sw.hasRealTabs()
                        && upstream.isSwipeEnabled(dir, e);
            }

            @Override
            public boolean isSwipeEnabled(@ScrollDirection int dir, MotionEvent e) {
                if (sw.isActive()) return !sw.isStartingToHide();
                if (dir == ScrollDirection.UP && sw.barAtBottom() && !sw.hasRealTabs()) return false;
                return upstream.isSwipeEnabled(dir, e);
            }

            @Override
            public void onSwipeStarted(@ScrollDirection int dir, MotionEvent e) {
                mOwned = owns(dir, e);
                if (mOwned) sw.barStart(dir, e);
                else upstream.onSwipeStarted(dir, e);
            }

            @Override
            public void onSwipeUpdated(MotionEvent e, float tx, float ty, float dx, float dy) {
                if (mOwned) sw.barMove(e, tx, ty);
                else upstream.onSwipeUpdated(e, tx, ty, dx, dy);
            }

            @Override
            public void onFling(@ScrollDirection int dir, MotionEvent e, float tx, float ty, float vx, float vy) {
                if (mOwned) sw.barFling(vx, vy);
                else upstream.onFling(dir, e, tx, ty, vx, vy);
            }

            @Override
            public void onSwipeFinished() {
                if (mOwned) {
                    mOwned = false;
                    sw.barEnd();
                } else {
                    upstream.onSwipeFinished();
                }
            }
        };
    }

    private boolean barAtBottom() {
        return mHost.getBrowserControlsManager().getControlsPosition() == ControlsPosition.BOTTOM;
    }

    private List<Tab> realTabsIn(boolean incognito) {
        List<Tab> out = new ArrayList<>();
        TabModelSelector sel = mTabModelSelector;
        if (sel == null) return out;
        TabModel model = sel.getModel(incognito);
        for (int i = 0; i < model.getCount(); i++) {
            Tab tab = model.getTabAt(i);
            if (tab != null && !tab.isClosing() && !BoneBrowser.isEmptyState(tab)) out.add(tab);
        }
        return out;
    }

    private boolean hasRealTabs() {
        return !realTabsIn(false).isEmpty() || !realTabsIn(true).isEmpty();
    }

    private void openSearchWithoutSwitcher() {
        TabModelSelector sel = mTabModelSelector;
        if (sel == null || !sel.isTabStateInitialized()) return;
        TabModel regular = sel.getModel(false);
        for (int i = 0; i < regular.getCount(); i++) {
            Tab tab = regular.getTabAt(i);
            if (tab != null && !tab.isClosing() && BoneBrowser.isEmptyState(tab)) {
                TabModelUtils.selectTabById(sel, tab.getId(), TabSelectionType.FROM_USER);
                BoneBrowser.openSearchFrom(sel);
                return;
            }
        }
        BoneBrowser.openEmptyState(sel);
    }

    // ---------------------------------------------------------------------------------------
    // Layout lifecycle.

    @Override
    public void show(long time, boolean animate) {
        super.show(time, animate);
        boolean entry = mEntryPending;
        mEntryPending = mNeedsSync = mEmptyStateAsked = mQrArmed = mBucketScrubbing = false;
        mOpenTabId = Tab.INVALID_TAB_ID;
        mSentVisibleIds = null;
        mLastUpdateNs = 0;
        mClosedDirty = true;
        mQrPop.set(0f);
        mBarFollowX.set(0f);
        mBarLastTx = 0f;

        TabModelSelector sel = mTabModelSelector;
        if (sel != null) {
            BonePinStore.reconcileWithModels(sel);
            mBucket = sel.isIncognitoSelected() ? BUCKET_PRIVATE : BUCKET_NORMAL;
        } else {
            mBucket = BUCKET_NORMAL;
        }
        mCardBucket = mBucket;
        mBucketPos.set(mBucket);
        mPeerCards.clear();
        mPeerBucket = -1;
        mSavedNormalPos = mSavedPrivatePos = -1f;
        mLastPaintedBucketPos = Float.NaN;

        mInShow = true;
        try {
            syncCards();
        } finally {
            mInShow = false;
        }

        if (mCards.isEmpty() && !hasRealTabs()) {
            mSw.set(0);
            ThreadUtils.postOnUiThread(
                    () -> {
                        if (isActive() && !isStartingToHide() && mCards.isEmpty() && !hasRealTabs()) {
                            openEmptyStateOnce();
                        }
                    });
            return;
        }

        mLiveTabId = sel != null ? sel.getCurrentTabId() : Tab.INVALID_TAB_ID;
        int cur = indexOfTab(mLiveTabId);
        mPos.set(cur >= 0 ? cur : Math.max(0, mCards.size() - 1));
        if (entry) mBarP0 = mPos.position();
        for (Card c : mCards) {
            c.lift.set(0);
            c.shift.set(0);
            c.closing = false;
            c.layoutTab = null;
        }

        if (!entry) {
            if (animate) {
                mSw.set(0);
                mSw.to(1);
            } else {
                mSw.set(1);
            }
        }

        Tab tab = sel != null ? sel.getCurrentTab() : null;
        if (tab != null && tab.isNativePage() && mTabContentManager != null) {
            mTabContentManager.cacheTabThumbnail(tab, false);
        }

        attachRecentlyClosedBridge();
        BonePinStore.addListener(mPinsListener);
        BoneAccent.addListener(mAccentListener);
        BoneToast.addVisibilityListener(mToastListener);

        if (sel != null && mModelObserver == null) {
            mModelObserver =
                    new TabModelSelectorTabModelObserver(sel) {
                        @Override public void didAddTab(Tab t, int type, int st, boolean s) { scheduleSync(); }
                        @Override public void didMoveTab(Tab t, int n, int c) { scheduleSync(); }
                        @Override public void tabClosureUndone(Tab t) { mClosedDirty = true; scheduleSync(); }
                        @Override public void onTabClosePending(List<Tab> t, boolean a, int s) { mClosedDirty = true; scheduleSync(); }
                        @Override public void onFinishingTabClosure(Tab t, @TabClosingSource int s) { mClosedDirty = true; scheduleSync(); }
                        @Override public void tabRemoved(Tab t) { mClosedDirty = true; scheduleSync(); }
                    };
        }
        mBackPress.set(true);
        requestUpdate();
    }

    private void attachRecentlyClosedBridge() {
        if (mRecentlyClosedBridge != null) return;
        TabModelSelector sel = mTabModelSelector;
        if (sel == null || !sel.isTabStateInitialized()) return;
        Profile profile = sel.getModel(false).getProfile();
        if (profile == null) return;
        mRecentlyClosedBridge = new RecentlyClosedBridge(profile, sel);
        mRecentlyClosedBridge.setEntriesUpdatedRunnable(
                () -> {
                    mClosedDirty = true;
                    refreshClosedTabs();
                    requestUpdate();
                });
        refreshClosedTabs();
    }

    private void refreshClosedTabs() {
        mClosedTabs.clear();
        if (mRecentlyClosedBridge == null) return;
        List<RecentlyClosedEntry> entries = mRecentlyClosedBridge.getRecentlyClosedEntries(25);
        if (entries != null) {
            for (RecentlyClosedEntry e : entries) {
                if (e instanceof RecentlyClosedTab rt && rt.getUrl().isValid()) mClosedTabs.add(rt);
            }
        }
        mClosedDirty = false;
        rebuildClosedListUi();
    }

    @Override
    public void startHiding() {
        super.startHiding();
        mBackPress.set(false);
        mFilter.reset();
        mBarMode = MODE_NONE;
        mBarFromPage = mBucketScrubbing = false;
        if (mCards.isEmpty() || mBucket == BUCKET_CLOSED
                || (mSw.atRest() && mSw.position() <= 0.005f && mPos.atRest() && mBarFollowX.atRest())) {
            mSw.set(0);
            notifyProgress(0f);
            doneHiding();
            return;
        }
        mSw.to(0);
        requestUpdate();
    }

    @Override
    public void doneHiding() {
        teardownActive();
        super.doneHiding();
    }

    @Override
    protected void setIsActive(boolean active) {
        super.setIsActive(active);
        if (!active) teardownActive();
    }

    private void teardownActive() {
        notifyProgress(0f);
        closeFlyingCards();
        cleanUp();
    }

    private void closeFlyingCards() {
        closeFlyingIn(mCards);
        closeFlyingIn(mPeerCards);
    }

    private void closeFlyingIn(List<Card> deck) {
        for (Card c : new ArrayList<>(deck)) {
            if (c.closing) {
                deck.remove(c);
                closeTab(c, isOnlyOpenTab(c.tabId));
            }
        }
    }

    private boolean isOnlyOpenTab(int tabId) {
        TabModelSelector sel = mTabModelSelector;
        if (sel == null) return false;
        for (TabModel m : sel.getModels()) {
            for (int i = 0; i < m.getCount(); i++) {
                Tab t = m.getTabAt(i);
                if (t != null && !t.isClosing() && t.getId() != tabId) return false;
            }
        }
        return true;
    }

    private void openEmptyStateOnce() {
        TabModelSelector sel = mTabModelSelector;
        if (mEmptyStateAsked || sel == null || !sel.isTabStateInitialized()) return;
        mEmptyStateAsked = true;
        TabModel regular = sel.getModel(false);
        for (int i = 0; i < regular.getCount(); i++) {
            Tab t = regular.getTabAt(i);
            if (t != null && !t.isClosing() && BoneBrowser.isEmptyState(t)) {
                TabModelUtils.selectTabById(sel, t.getId(), TabSelectionType.FROM_USER);
                mManager.showLayout(LayoutType.BROWSING, false);
                BoneBrowser.openSearchFrom(sel);
                return;
            }
        }
        BoneBrowser.openEmptyState(sel);
        mManager.showLayout(LayoutType.BROWSING, false);
    }

    private void cleanUp() {
        mOpenTabId = Tab.INVALID_TAB_ID;
        mEntryPending = mBarFromPage = mBarLongCloseArmed = mDirectCloseReturnToPage = false;
        mBucketScrubbing = mQrArmed = false;
        mBarLongCloseCard = null;
        mBackPress.set(false);
        mBarMode = MODE_NONE;
        mBarFollowX.set(0f);
        mBarLastTx = 0f;
        mPeerCards.clear();
        mPeerBucket = -1;
        mQrPop.set(0f);
        dismissContextMenu();
        mFilter.reset();
        BonePinStore.removeListener(mPinsListener);
        BoneAccent.removeListener(mAccentListener);
        BoneToast.removeVisibilityListener(mToastListener);
        if (mRecentlyClosedBridge != null) {
            mRecentlyClosedBridge.destroy();
            mRecentlyClosedBridge = null;
        }
        mClosedTabs.clear();
        if (mModelObserver != null) {
            mModelObserver.destroy();
            mModelObserver = null;
        }
        hideViews();
        mLayoutTabs = null;
    }

    @Override public void attachViews(ViewGroup container) { mContainer = container; }
    @Override public void detachViews() { hideViews(); }
    @Override public @ViewportMode int getViewportMode() { return ViewportMode.ALWAYS_FULLSCREEN; }
    @Override public boolean forceShowBrowserControlsAndroidView() { return true; }
    @Override protected @Nullable EventFilter getEventFilter() { return mFilter; }
    @Override protected @Nullable SceneLayer getSceneLayer() { return mSceneLayer; }
    @Override public int getLayoutType() { return LayoutType.BONE_SWITCHER; }

    private void hideViews() {
        mContainer = null;
        if (mOverlay != null && mOverlay.getParent() instanceof ViewGroup p) p.removeView(mOverlay);
    }

    private void ensureOverlay() {
        ViewGroup container = mContainer;
        if (container == null || widthPx() <= 0) return;
        if (mOverlay != null && mOverlayWidth != widthPx()) {
            if (mOverlay.getParent() instanceof ViewGroup p) p.removeView(mOverlay);
            mOverlay = null;
        }
        if (mOverlay == null) {
            mOverlay = createOverlay(container.getContext());
            mOverlayWidth = widthPx();
            mClosedDirty = true;
        }
        if (mOverlay.getParent() != container) {
            if (mOverlay.getParent() instanceof ViewGroup p) p.removeView(mOverlay);
            container.addView(mOverlay);
        }
    }

    @Override
    public boolean onBackPressed() {
        if (!isActive() || isStartingToHide()) return false;
        backToCurrentTab();
        return true;
    }

    @Override
    public boolean isRunningAnimations() {
        if (mBarMode != MODE_NONE || mPillDragging || mFilter.mMode != MODE_NONE || mBucketScrubbing) {
            return true;
        }
        if (!mSw.atRest() || !mPos.atRest() || !mBucketPos.atRest()
                || !mBarFollowX.atRest() || !mQrPop.atRest()) {
            return true;
        }
        for (Card c : mCards) if (!c.lift.atRest() || !c.shift.atRest()) return true;
        return false;
    }

    @Override
    public void destroy() {
        sByManager.remove(mManager);
        cleanUp();
        if (mSceneLayer != null) {
            mSceneLayer.destroy();
            mSceneLayer = null;
        }
        super.destroy();
    }

    // ---------------------------------------------------------------------------------------
    // Bucket & Card Model.

    private void scheduleSync() {
        mNeedsSync = true;
        requestUpdate();
    }

    private void selectBucket(int bucket) {
        mBucketPos.to(bucket);
        switchBucketLive(bucket);
        requestUpdate();
    }

    private void switchBucketLive(int bucket) {
        if (bucket == mBucket) return;
        int prevBucket = mBucket;
        closeFlyingCards();
        mDirectCloseReturnToPage = false;
        if (mCardBucket == BUCKET_NORMAL) mSavedNormalPos = mPos.position();
        else if (mCardBucket == BUCKET_PRIVATE) mSavedPrivatePos = mPos.position();
        mBucket = bucket;
        mOpenTabId = Tab.INVALID_TAB_ID;
        BoneHaptics.tick(hapticView());

        if (bucket == BUCKET_NORMAL || bucket == BUCKET_PRIVATE) {
            if (bucket != mCardBucket) {
                mPeerCards.clear();
                mPeerCards.addAll(mCards);
                mPeerBucket = mCardBucket;
                mPeerPos = mPos.position();
                mCardBucket = bucket;
                syncCards();
                if (!mCards.isEmpty()) {
                    float saved = bucket == BUCKET_NORMAL ? mSavedNormalPos : mSavedPrivatePos;
                    mPos.set(
                            saved >= 0f
                                    ? Math.max(0, Math.min(mCards.size() - 1, Math.round(saved)))
                                    : Math.max(0, mCards.size() - 1));
                } else {
                    mPos.set(0);
                }
            } else if (prevBucket == BUCKET_CLOSED && bucket == BUCKET_NORMAL) {
                refreshPeerCards(BUCKET_PRIVATE);
            }
        } else {
            if (mCardBucket == BUCKET_NORMAL) refreshPeerCards(BUCKET_PRIVATE);
            if (mTabModelSelector != null && mTabModelSelector.isTabStateInitialized()) {
                mTabModelSelector.getModel(false).commitAllTabClosures();
            }
            refreshClosedTabs();
        }
        updateSegmentLabelsAndThumb();
        requestUpdate();
    }

    private void refreshPeerCards(int peerBucket) {
        mPeerCards.clear();
        mPeerBucket = peerBucket;
        if (mTabModelSelector == null || (peerBucket != BUCKET_NORMAL && peerBucket != BUCKET_PRIVATE)) {
            mPeerBucket = -1;
            return;
        }
        boolean incognito = peerBucket == BUCKET_PRIVATE;
        for (Tab t : realTabsIn(incognito)) mPeerCards.add(new Card(t.getId(), incognito));
        float saved = incognito ? mSavedPrivatePos : mSavedNormalPos;
        mPeerPos =
                mPeerCards.isEmpty()
                        ? 0f
                        : (saved >= 0f ? MathCurves.clamp(saved, 0f, mPeerCards.size() - 1) : mPeerCards.size() - 1);
    }

    private void syncCards() {
        if (mTabModelSelector == null) return;
        int anchorIndex = Math.round(mPos.position());
        int anchorId =
                anchorIndex >= 0 && anchorIndex < mCards.size()
                        ? mCards.get(anchorIndex).tabId
                        : Tab.INVALID_TAB_ID;
        Map<Integer, Card> old = new HashMap<>();
        for (Card c : mCards) old.put(c.tabId, c);
        mCards.clear();

        if (mCardBucket == BUCKET_NORMAL || mCardBucket == BUCKET_PRIVATE) {
            boolean incognito = mCardBucket == BUCKET_PRIVATE;
            for (Tab t : realTabsIn(incognito)) {
                Card existing = old.get(t.getId());
                mCards.add(existing != null ? existing : new Card(t.getId(), incognito));
            }
        }

        if (mBucket == BUCKET_NORMAL && mCardBucket == BUCKET_NORMAL && mCards.isEmpty()
                && !hasRealTabs() && isActive() && !mClosingTab && !mInShow) {
            openEmptyStateOnce();
        }

        int newAnchor = indexOfTab(anchorId);
        if (newAnchor >= 0 && newAnchor != anchorIndex) mPos.shift(newAnchor - anchorIndex);
        if (!mCards.isEmpty()) {
            float hi = mCards.size() - 1;
            int open = indexOfTab(mOpenTabId);
            if (open >= 0) {
                if (mPos.target() != open) mPos.to(open);
            } else if (mPos.target() > hi || mPos.target() < 0) {
                mPos.to(Math.max(0, Math.min(hi, Math.round(mPos.target()))));
            }
        }
    }

    private int frontIndex() {
        return mCards.isEmpty() ? -1 : Math.max(0, Math.min(mCards.size() - 1, Math.round(mPos.position())));
    }

    private int indexOfTab(int tabId) {
        for (int i = 0; i < mCards.size(); i++) if (mCards.get(i).tabId == tabId) return i;
        return -1;
    }

    private @Nullable Tab tabAt(int index) {
        return (mTabModelSelector == null || index < 0 || index >= mCards.size())
                ? null
                : mTabModelSelector.getTabById(mCards.get(index).tabId);
    }

    // ---------------------------------------------------------------------------------------
    // Actions.

    private void openCard(int index, float sv) {
        if (mCards.isEmpty() || mBucket == BUCKET_CLOSED) {
            backToCurrentTab();
            return;
        }
        index = openableNear(Math.max(0, Math.min(mCards.size() - 1, index)));
        if ((index == 0 && mPos.velocity() < 0f) || (index == mCards.size() - 1 && mPos.velocity() > 0f)) {
            mPos.to(index, 0f);
        } else {
            mPos.to(index);
        }
        if (mSw.position() <= 0.005f && sv <= 0f) mSw.set(0f);
        else mSw.to(0, sv);
        mOpenTabId = mCards.get(index).tabId;
        requestUpdate();
    }

    private int openableNear(int index) {
        for (int d = 0; d < mCards.size(); d++) {
            for (int j : new int[] {index - d, index + d}) {
                if (j >= 0 && j < mCards.size() && !mCards.get(j).closing) return j;
            }
        }
        return index;
    }

    private void backToCurrentTab() {
        Tab cur = mTabModelSelector != null ? mTabModelSelector.getCurrentTab() : null;
        if (cur != null && !cur.isClosing() && !BoneBrowser.isEmptyState(cur)) {
            int idx = indexOfTab(cur.getId());
            if (idx >= 0 && mBucket != BUCKET_CLOSED) {
                openCard(idx, 0);
                return;
            }
            mSw.set(0f);
            mManager.showLayout(LayoutType.BROWSING, false);
            return;
        }
        if (!mCards.isEmpty() && mBucket != BUCKET_CLOSED) openCard(Math.round(mPos.target()), 0);
        else openEmptyStateOnce();
    }

    private void finishToPage() {
        for (Card c : new ArrayList<>(mCards)) if (c.closing) removeCard(c);
        if (mCards.isEmpty()) {
            Tab cur = mTabModelSelector != null ? mTabModelSelector.getCurrentTab() : null;
            if (cur != null && !cur.isClosing() && !BoneBrowser.isEmptyState(cur)) {
                mManager.showLayout(LayoutType.BROWSING, false);
            } else {
                openEmptyStateOnce();
            }
            return;
        }
        int open = indexOfTab(mOpenTabId);
        Tab tab = tabAt(open >= 0 ? open : Math.round(mPos.position()));
        if (tab != null && mTabModelSelector != null && tab.getId() != mTabModelSelector.getCurrentTabId()) {
            TabModelUtils.selectTabById(mTabModelSelector, tab.getId(), TabSelectionType.FROM_USER);
        }
        mManager.showLayout(LayoutType.BROWSING, false);
    }

    private void removeCard(Card card) {
        int i = mCards.indexOf(card);
        if (i < 0) return;
        int c = Math.round(mPos.position());
        mCards.remove(i);
        boolean keepOpen = mBucket != BUCKET_NORMAL || !isOnlyOpenTab(card.tabId);
        if (mCards.isEmpty() && !keepOpen) {
            closeTab(card, true);
            return;
        }
        if (!mCards.isEmpty()) {
            if (i < c) {
                mPos.set(mPos.position() - 1);
                for (int j = 0; j < i; j++) {
                    mCards.get(j).shift.set(-1);
                    mCards.get(j).shift.to(0);
                }
            } else {
                for (int j = i; j < mCards.size(); j++) {
                    mCards.get(j).shift.set(1);
                    mCards.get(j).shift.to(0);
                }
            }
            int open = indexOfTab(mOpenTabId);
            mPos.to(open >= 0 ? open : Math.max(0, Math.min(mCards.size() - 1, Math.round(mPos.position()))));
        } else {
            mPos.set(0);
        }
        boolean returnToPage = mDirectCloseReturnToPage;
        mDirectCloseReturnToPage = false;
        closeTab(card, isOnlyOpenTab(card.tabId) && !keepOpen);
        mClosedDirty = true;
        if (returnToPage && isActive() && !isStartingToHide() && !mCards.isEmpty()) {
            openCard(Math.round(mPos.target()), 0);
        }
    }

    private boolean isCardPinned(Card card) {
        return !card.incognito && BonePinStore.isPinnedTabId(card.tabId);
    }

    private void closeTab(Card card, boolean emptyState) {
        TabModelSelector sel = mTabModelSelector;
        Tab tab = sel != null ? sel.getTabById(card.tabId) : null;
        if (sel == null || tab == null || isCardPinned(card)) return;
        boolean allowUndo = true;
        if (emptyState) {
            allowUndo = !BoneBrowser.isEmptyState(tab);
            mEmptyStateAsked = true;
            BoneBrowser.openEmptyState(sel);
        }
        mClosingTab = true;
        try {
            sel.getModel(card.incognito)
                    .getTabRemover()
                    .closeTabs(TabClosureParams.closeTab(tab).allowUndo(allowUndo).build(), false);
        } finally {
            mClosingTab = false;
        }
        if (emptyState && isActive() && !isStartingToHide()) {
            mManager.showLayout(LayoutType.BROWSING, false);
        }
    }

    // ---------------------------------------------------------------------------------------
    // Geometry.

    private float widthPx() { return getWidth() * mDpToPx; }

    private float unit() {
        float shortSide = Math.min(getWidth(), getHeight()) * mDpToPx;
        return Math.max(1f, shortSide > 0 ? shortSide : widthPx()) / PROTO_WIDTH;
    }

    private float dragPitch() { return DECK_DRAG_PITCH * unit(); }

    private float bottomChromeHeightPx() {
        int bottom =
                mOverlay != null
                        ? BoneBar.dockInsets(mOverlay).totalBottom()
                        : Math.round(16 * mDpToPx);
        return BoneBar.PILL_DP * mDpToPx + bottom + 14f * mDpToPx;
    }

    private FrameMetrics frame() {
        BrowserControlsStateProvider ctrl = mHost.getBrowserControlsManager();
        float bar = ctrl.getControlsPosition() == ControlsPosition.BOTTOM ? ctrl.getBottomControlsHeight() : 0f;
        return DeckGeometry.computeFrame(
                widthPx(), getHeight() * mDpToPx, ctrl.getContentOffset(), bar, bottomChromeHeightPx(), mSw.position());
    }

    private int cardAt(float x, float y) {
        int n = mCards.size();
        if (n == 0) return -1;
        FrameMetrics f = frame();
        float[] shifts = new float[n], lifts = new float[n];
        for (int i = 0; i < n; i++) {
            shifts[i] = mCards.get(i).shift.position();
            lifts[i] = mCards.get(i).lift.position();
        }
        return DeckGeometry.hitTestCard(
                f, n, shifts, lifts, mPos.position(),
                (mCardBucket - mBucketPos.position()) * f.width + mBarFollowX.position(), x, y, frontIndex());
    }

    // ---------------------------------------------------------------------------------------
    // Bar input (through wrapped swipe handler).

    private void barStart(@ScrollDirection int dir, MotionEvent e) {
        mBarVelX.reset();
        mBarVelY.reset();
        mBarLastSampleMs = 0L;
        mBarFlingVx = mBarFlingVy = Float.NaN;
        addBarSample(e);
        mBarCloseLocked = mBarLongCloseArmed = false;
        mBarLongCloseCard = null;
        if (!isActive()) {
            if (!hasRealTabs()) return;
            mBarMode = MODE_SW;
            mBarFromPage = mEntryPending = true;
            mDirectCloseReturnToPage = false;
            mSw.set(0);
            mBarS0 = mBarLastTx = 0f;
            mBarFollowX.set(0f);
            mManager.showLayout(LayoutType.BONE_SWITCHER, false);
            mBarP0 = mPos.position();
            return;
        }
        mBarFromPage = false;
        if ((dir == ScrollDirection.LEFT || dir == ScrollDirection.RIGHT) && mBucket != BUCKET_CLOSED) {
            mBarMode = MODE_TABS;
            mOpenTabId = Tab.INVALID_TAB_ID;
            mBarP0 = mPos.position();
            mPos.set(mBarP0);
        } else {
            if (!mPos.atRest()) mPos.to(Math.round(mPos.position()));
            mBarMode = MODE_SW;
            mBarS0 = mSw.position();
            mSw.set(mBarS0);
        }
        requestUpdate();
    }

    private void barMove(MotionEvent e, float tx, float ty) {
        addBarSample(e);
        if (mBarMode == MODE_TABS) {
            dragTabs(mBarP0, tx);
        } else if (mBarMode == MODE_SW) {
            float travel = -ty / unit();
            mSw.set(MathCurves.clamp(mBarS0 + travel / SWITCH_TRAVEL, -0.06f, 1.04f));
            if (mBarFromPage) updateBarFromPage(e, tx, travel);
        }
        requestUpdate();
    }

    private void updateBarFromPage(MotionEvent e, float tx, float travel) {
        mBarLastTx = tx;
        float excess = travel - (SWITCH_TRAVEL + LONG_CLOSE_DEADZONE);
        Card live = null;
        boolean canClose = false;
        int liveIdx = indexOfTab(mLiveTabId);
        if (!mCards.isEmpty() && liveIdx >= 0) {
            live = (mBarLongCloseCard != null && mCards.contains(mBarLongCloseCard))
                    ? mBarLongCloseCard
                    : (mBarLongCloseCard = mCards.get(liveIdx));
            canClose = !isCardPinned(live);
        }

        if (!mBarCloseLocked && canClose && excess > 0f && Math.abs(tx) < 56f * mDpToPx
                && Math.abs(mPos.position() - mBarP0) < 0.35f) {
            mBarCloseLocked = true;
            mPos.to(Math.round(mBarP0));
        } else if (mBarCloseLocked && excess <= -0.10f) {
            mBarCloseLocked = false;
            resetLongClose(live);
        }

        if (mBarCloseLocked && canClose && live != null) {
            mPos.to(Math.round(mBarP0));
            mBarFollowX.set(MathCurves.clamp(tx * 0.08f, -24f * mDpToPx, 24f * mDpToPx));
            float lift = Math.min(0f, -excess * 0.9f);
            live.lift.set(lift);
            float screenH = getHeight() * mDpToPx;
            boolean armed = -lift >= CLOSE_LIFT && screenH > 0f && e.getRawY() <= screenH * LONG_CLOSE_TOP_FRAC;
            mBarLongCloseArmed = BoneHaptics.setArmed(hapticView(), armed, mBarLongCloseArmed);
        } else {
            float deadzone = (mSw.position() < 0.35f ? 6f : 16f) * mDpToPx;
            float effTx = Math.abs(tx) <= deadzone ? 0f : (tx > 0f ? tx - deadzone : tx + deadzone);
            if (!mCards.isEmpty()) dragTabs(mBarP0, effTx);
            float followScale = 0.18f * (1f - 0.55f * MathCurves.clamp(mSw.position(), 0f, 1f));
            mBarFollowX.set(MathCurves.clamp(effTx * followScale, -84f * mDpToPx, 84f * mDpToPx));
            resetLongClose(live);
        }
    }

    private void resetLongClose(@Nullable Card live) {
        if (live != null && (live.lift.position() != 0f || live.lift.target() != 0f)) live.lift.to(0f);
        mBarLongCloseArmed = BoneHaptics.setArmed(hapticView(), false, mBarLongCloseArmed);
    }

    private void barFling(float vx, float vy) {
        mBarFlingVx = vx;
        mBarFlingVy = vy;
    }

    private void barEnd() {
        boolean fresh = mBarLastSampleMs != 0L && SystemClock.uptimeMillis() - mBarLastSampleMs <= 80L;
        float vx = !Float.isNaN(mBarFlingVx) ? mBarFlingVx : (fresh ? mBarVelX.velocity() : 0f);
        float vy = !Float.isNaN(mBarFlingVy) ? mBarFlingVy : (fresh ? mBarVelY.velocity() : 0f);
        int mode = mBarMode;
        boolean wasFromPage = mBarFromPage, wasCloseLocked = mBarCloseLocked, armed = mBarLongCloseArmed;
        float lastTx = mBarLastTx;
        Card longCard = mBarLongCloseCard;
        mBarMode = MODE_NONE;
        mBarFromPage = mBarCloseLocked = mBarLongCloseArmed = false;
        mBarLastTx = 0f;
        mBarLongCloseCard = null;
        mBarFollowX.to(0f, MathCurves.clamp(vx * 0.18f, -1200f, 1200f));

        if (mode == MODE_TABS) {
            releaseTabs(vx, mBarP0);
        } else if (mode == MODE_SW) {
            if (armed && longCard != null && !isCardPinned(longCard) && mCards.contains(longCard)) {
                mSw.to(1f);
                mDirectCloseReturnToPage = true;
                longCard.closing = true;
                longCard.lift.to(
                        -((getHeight() * mDpToPx) / unit()) * 0.95f,
                        MathCurves.clamp(vy / unit(), -2200f, -600f));
            } else {
                if (longCard != null && !longCard.closing) longCard.lift.to(0f);
                if (wasFromPage && !wasCloseLocked && !mCards.isEmpty()) {
                    int n = mCards.size();
                    int startIdx = Math.max(0, Math.min(n - 1, Math.round(mBarP0)));
                    float pv = MathCurves.clamp(-vx / dragPitch(), -8f, 8f);
                    int target = Math.max(0, Math.min(n - 1, Math.round(mPos.position() + pv * 0.22f)));
                    boolean switched =
                            target != startIdx
                                    && (Math.abs(lastTx) > 48f * mDpToPx || Math.abs(vx) > 380f * mDpToPx);
                    if (switched && mSw.position() < 0.88f && vy > -780f * mDpToPx) {
                        BoneHaptics.tick(hapticView());
                        openCard(target, MathCurves.clamp(-vy / unit() / SWITCH_TRAVEL, -8f, 8f));
                        requestUpdate();
                        return;
                    }
                    mPos.to(target, pv);
                }
                releaseSw(vy);
            }
        }
        requestUpdate();
    }

    private void addBarSample(MotionEvent e) {
        mBarLastSampleMs = e.getEventTime();
        mBarVelX.addSample(e.getRawX(), mBarLastSampleMs);
        mBarVelY.addSample(e.getRawY(), mBarLastSampleMs);
    }

    // ---------------------------------------------------------------------------------------
    // Shared gesture maths.

    private void dragTabs(float p0, float dxPx) {
        if (mCards.isEmpty()) return;
        float hi = mCards.size() - 1, p = p0 - dxPx / dragPitch();
        if (p < 0) p *= 0.3f;
        else if (p > hi) p = hi + (p - hi) * 0.3f;
        mPos.set(p);
    }

    private void releaseTabs(float vxPx, float from) {
        int n = mCards.size();
        if (n == 0) return;
        float pv = MathCurves.clamp(-vxPx / dragPitch(), -8f, 8f);
        int target = Math.max(0, Math.min(n - 1, Math.round(mPos.position() + pv * 0.22f)));
        mPos.to(target, pv);
        if (target != Math.round(from)) BoneHaptics.tick(hapticView());
    }

    private void scrubBucket(float raw) {
        if (raw < 0f) raw *= 0.25f;
        else if (raw > 2f) raw = 2f + (raw - 2f) * 0.25f;
        mBucketPos.set(raw);
        int nearest = Math.max(BUCKET_NORMAL, Math.min(BUCKET_CLOSED, Math.round(raw)));
        if (nearest != mBucket) switchBucketLive(nearest);
        else updateSegmentLabelsAndThumb();
    }

    private void releaseBucket(float vBuckets, float leadSec, boolean cancelled) {
        mBucketScrubbing = false;
        int target =
                cancelled
                        ? mBucket
                        : Math.max(
                                BUCKET_NORMAL,
                                Math.min(
                                        BUCKET_CLOSED,
                                        Math.round(
                                                mBucketPos.position()
                                                        + MathCurves.clamp(vBuckets * leadSec, -1.1f, 1.1f))));
        switchBucketLive(target);
        mBucketPos.to(target, cancelled ? 0f : vBuckets);
        updateSegmentLabelsAndThumb();
    }

    private @Nullable View hapticView() {
        return mHost instanceof View v ? v : null;
    }

    private void releaseSw(float vyPx) {
        float sv = MathCurves.clamp(-vyPx / unit() / SWITCH_TRAVEL, -8f, 8f);
        if (mSw.position() + sv * 0.18f > 0.5f) {
            mOpenTabId = Tab.INVALID_TAB_ID;
            mSw.to(1, sv);
        } else if (!mCards.isEmpty() && mBucket != BUCKET_CLOSED) {
            openCard(Math.max(0, Math.min(mCards.size() - 1, Math.round(mPos.target()))), sv);
        } else {
            backToCurrentTab();
        }
    }

    // ---------------------------------------------------------------------------------------
    // Frame update & Compositor rendering.

    @Override
    protected void updateLayout(long time, long dt) {
        super.updateLayout(time, dt);
        if (mNeedsSync) {
            mNeedsSync = false;
            syncCards();
        }
        long now = System.nanoTime();
        float step = Spring1D.clampDt(mLastUpdateNs == 0 ? 1f / 60 : (now - mLastUpdateNs) / 1e9f);
        mLastUpdateNs = now;
        for (int i = 0; i < Spring1D.DEFAULT_SUBSTEPS; i++) {
            float h = step / Spring1D.DEFAULT_SUBSTEPS;
            mSw.stepRaw(h);
            mPos.stepRaw(h);
            mBucketPos.stepRaw(h);
            mBarFollowX.stepRaw(h);
            mQrPop.stepRaw(h);
            for (Card c : mCards) {
                c.lift.stepRaw(h);
                c.shift.stepRaw(h);
            }
        }
        if (mBucketPos.atRest() && !mBucketScrubbing && !mPeerCards.isEmpty()) {
            mPeerCards.clear();
            mPeerBucket = -1;
        }
        float viewUnits = (getHeight() * mDpToPx) / unit();
        for (Card c : new ArrayList<>(mCards)) {
            if (c.closing && c.lift.position() < -viewUnits * 0.72f) removeCard(c);
        }
        if (!isActive()) return;

        boolean fingerDown = mBarMode != MODE_NONE || mPillDragging || mFilter.mMode != MODE_NONE;
        boolean swSettled = mSw.atRest() || (mSw.position() <= 0.005f && mSw.velocity() <= 0f);
        boolean posSettled =
                mPos.atRest()
                        || (Math.abs(mPos.position() - mPos.target()) <= 0.008f
                                && Math.abs(mPos.velocity()) <= 0.15f);
        boolean followSettled =
                mBarFollowX.atRest()
                        || (Math.abs(mBarFollowX.position()) <= 1.5f
                                && Math.abs(mBarFollowX.velocity()) <= 20f);
        if (!fingerDown && mSw.target() <= 0 && swSettled) {
            mSw.set(0f);
            if (posSettled && followSettled) {
                mPos.set(mPos.target());
                mBarFollowX.set(0f);
                mQrPop.set(0f);
                if (!isStartingToHide()) {
                    finishToPage();
                    if (!isActive()) return;
                }
            }
        }
        updateViews();
        notifyProgress(mSw.position());
        if (isRunningAnimations() || isStartingToHide()) requestUpdate();
    }

    @Override
    protected void updateSceneLayer(
            RectF viewport,
            RectF contentViewport,
            TabContentManager tcm,
            ResourceManager rm,
            BrowserControlsStateProvider bc) {
        super.updateSceneLayer(viewport, contentViewport, tcm, rm, bc);
        BoneSwitcherSceneLayer scene = mSceneLayer;
        if (scene == null) return;
        if (mOverlay != null && mOverlayWidth != widthPx()) requestUpdate();

        FrameMetrics f = frame();
        float bp = mBucketPos.position();
        boolean drawActive = !mCards.isEmpty() && Math.abs(mCardBucket - bp) < 1.08f;
        boolean drawPeer =
                mPeerBucket >= 0 && mPeerBucket != mCardBucket && !mPeerCards.isEmpty()
                        && Math.abs(mPeerBucket - bp) < 1.08f;
        if (!drawActive && !drawPeer) {
            scene.beginFrame(BACKGROUND);
            scene.endFrame();
            mLayoutTabs = new LayoutTab[0];
            return;
        }

        List<CardPose> activePoses =
                collectPoses(f, drawActive ? mCards : null, mPos.position(), (mCardBucket - bp) * f.width + mBarFollowX.position());
        List<CardPose> peerPoses =
                collectPoses(f, drawPeer ? mPeerCards : null, mPeerPos, (mPeerBucket - bp) * f.width);

        List<Integer> wanted =
                DeckGeometry.planThumbnails(
                        drawActive ? tabIdsOf(mCards) : new int[0], activePoses,
                        drawPeer ? tabIdsOf(mPeerCards) : new int[0], peerPoses,
                        mPos.position(), mThumbnailSlots);

        int primary = findLiveTabId(mCards);
        if (primary == Tab.INVALID_TAB_ID) primary = findLiveTabId(mPeerCards);
        if (primary != mSentPrimaryId || !wanted.equals(mSentVisibleIds)) {
            mSentVisibleIds = new ArrayList<>(wanted);
            mSentPrimaryId = primary;
            updateCacheVisibleIdsAndPrimary(new ArrayList<>(wanted), primary);
        }

        scene.beginFrame(BACKGROUND);
        List<LayoutTab> layoutTabs = new ArrayList<>();
        boolean peerFirst = Math.abs(mPeerBucket - bp) >= Math.abs(mCardBucket - bp);
        if (peerFirst) {
            emitDeckCards(scene, f, mPeerCards, peerPoses, wanted, layoutTabs);
            emitDeckCards(scene, f, mCards, activePoses, wanted, layoutTabs);
        } else {
            emitDeckCards(scene, f, mCards, activePoses, wanted, layoutTabs);
            emitDeckCards(scene, f, mPeerCards, peerPoses, wanted, layoutTabs);
        }
        scene.endFrame();
        mLayoutTabs = layoutTabs.toArray(new LayoutTab[0]);
    }

    private List<CardPose> collectPoses(
            FrameMetrics f, @Nullable List<Card> deck, float deckPos, float offsetX) {
        List<CardPose> poses = new ArrayList<>();
        if (deck == null) return poses;
        for (int i = 0; i < deck.size(); i++) {
            Card c = deck.get(i);
            CardPose p = DeckGeometry.computeCardPose(f, i, c.shift.position(), c.lift.position(), deckPos, offsetX);
            if (p != null) {
                if (c.layoutTab == null) c.layoutTab = createLayoutTab(c.tabId);
                poses.add(p);
            }
        }
        return poses;
    }

    private int findLiveTabId(List<Card> deck) {
        for (Card c : deck) if (drawsLive(c)) return c.tabId;
        return Tab.INVALID_TAB_ID;
    }

    private void emitDeckCards(
            BoneSwitcherSceneLayer scene, FrameMetrics f, List<Card> deck,
            List<CardPose> poses, List<Integer> wanted, List<LayoutTab> outTabs) {
        for (CardPose p : poses) {
            Card card = deck.get(p.index);
            LayoutTab lt = card.layoutTab != null ? card.layoutTab : (card.layoutTab = createLayoutTab(card.tabId));
            outTabs.add(lt);
            int color = lt.get(LayoutTab.BACKGROUND_COLOR);
            if (Color.alpha(color) == 0) color = Color.WHITE;
            scene.putCard(
                    card.tabId, drawsLive(card), wanted.contains(card.tabId), color,
                    p.x, p.y, f.width, f.pageHeight, p.scaleX, p.scaleY, f.radius, p.alpha, p.dimAlpha);
        }
    }

    private boolean drawsLive(Card card) {
        return card.tabId == mLiveTabId && card.layoutTab != null
                && card.layoutTab.get(LayoutTab.CAN_USE_LIVE_TEXTURE);
    }

    // ---------------------------------------------------------------------------------------
    // Overlay UI.

    @SuppressLint("ClickableViewAccessibility")
    private FrameLayout createOverlay(Context ctx) {
        float dp = mDpToPx, u = unit();
        FrameLayout overlay = new FrameLayout(ctx);
        overlay.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        overlay.setClickable(false);
        overlay.setClipChildren(false);
        overlay.setClipToPadding(false);

        mHeader = BoneUiKit.text(ctx, null, 13.5f, 0xDDF5F5F8, BoneTheme.TYPE_MEDIUM_BOLD);
        mHeader.setTextSize(TypedValue.COMPLEX_UNIT_PX, 13.5f * u);
        mHeader.setGravity(Gravity.CENTER);
        mHeader.setLetterSpacing(0.03f);
        overlay.addView(mHeader, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.TOP));

        mFocusDeck = new FrameLayout(ctx);
        mFocusDeck.setClipChildren(true);
        mFocusDeck.setClipToPadding(true);
        int lblW = Math.round(widthPx() * 0.74f);
        mFocusSlotA = new FocusSlot(ctx, u);
        mFocusSlotB = new FocusSlot(ctx, u);
        mFocusSlotB.setVisibility(View.GONE);
        mFocusDeck.addView(mFocusSlotA, new FrameLayout.LayoutParams(lblW, -2, Gravity.CENTER_HORIZONTAL));
        mFocusDeck.addView(mFocusSlotB, new FrameLayout.LayoutParams(lblW, -2, Gravity.CENTER_HORIZONTAL));
        overlay.addView(mFocusDeck, new FrameLayout.LayoutParams(-1, -2));

        mEmptyNormalHint = addEmptyHint(overlay, ctx, "No open tabs\nTap + to search", dp);
        mEmptyPrivateHint = addEmptyHint(overlay, ctx, "No private tabs\nTap + to start a private search", dp);

        mClosedScroll = new ScrollView(ctx);
        mClosedScroll.setVerticalScrollBarEnabled(false);
        mClosedScroll.setVisibility(View.GONE);
        mClosedList = BoneUiKit.col(ctx);
        mClosedList.setPadding(Math.round(14 * dp), Math.round(12 * dp), Math.round(14 * dp), Math.round(12 * dp));
        mClosedScroll.addView(mClosedList, new FrameLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams closedLp = new FrameLayout.LayoutParams(-1, -1, Gravity.BOTTOM);
        closedLp.topMargin = Math.round(78 * dp);
        closedLp.bottomMargin = Math.round(92 * dp);
        overlay.addView(mClosedScroll, closedLp);

        mBottomStack = BoneUiKit.col(ctx);
        mBottomStack.setClipChildren(false);
        mBottomStack.setClipToPadding(false);

        LinearLayout barRow = BoneUiKit.row(ctx, Gravity.CENTER_VERTICAL);
        barRow.setClipChildren(false);

        int pillH = Math.round(BoneBar.PILL_DP * dp), pad = Math.round(4 * dp);
        mSegPill = new SegmentPillView(ctx, dp);
        mSegPill.setClickable(true);
        mSegPill.setOrientation(LinearLayout.HORIZONTAL);
        mSegPill.setGravity(Gravity.CENTER_VERTICAL);
        mSegPill.setPadding(pad, pad, pad, pad);
        BoneSurfaces.applyRoundedCard(
                mSegPill, 0xEE18181F, 0x1EFFFFFF, Math.max(1, Math.round(0.75f * dp)), pillH * 0.5f, 8f * dp);
        mSegPill.setClipToOutline(false);

        mSegNormal = makeSegmentTab(ctx, "Tabs", BUCKET_NORMAL);
        mSegPrivate = makeSegmentTab(ctx, "Private", BUCKET_PRIVATE);
        mSegClosed = makeSegmentTab(ctx, "Closed", BUCKET_CLOSED);
        for (TextView seg : new TextView[] {mSegNormal, mSegPrivate, mSegClosed}) {
            mSegPill.addView(seg, BoneUiKit.lpWeight(0, -1, 1f));
        }

        LinearLayout.LayoutParams segLp = BoneUiKit.lpWeight(0, pillH, 1f);
        segLp.setMarginEnd(Math.round(8 * dp));
        barRow.addView(mSegPill, segLp);

        mPlusBg = BoneSurfaces.oval(0, 0, 0);
        mPlusIcon = new BoneIconDrawable(dp, Glyph.PLUS, 22f, 2.3f).setColor(Color.WHITE);
        mPlusBtn = new ImageButton(ctx);
        mPlusBtn.setBackground(
                new RippleDrawable(
                        ColorStateList.valueOf(0x38FFFFFF), mPlusBg, BoneSurfaces.oval(Color.WHITE, 0, 0)));
        mPlusBtn.setImageDrawable(mPlusIcon);
        mPlusBtn.setScaleType(ImageView.ScaleType.CENTER);
        mPlusBtn.setElevation(8f * dp);
        mPlusBtn.setContentDescription("New tab or swipe up to scan QR");
        mPlusBtn.setOutlineProvider(BoneSurfaces.OVAL_OUTLINE);
        attachSwitcherPlusGestures(mPlusBtn, dp);
        barRow.addView(mPlusBtn, BoneUiKit.lp(pillH, pillH));
        mBottomStack.addView(barRow, BoneUiKit.lp(-1, -2));

        int side = Math.round(12 * dp);
        FrameLayout.LayoutParams stackLp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        stackLp.setMargins(side, 0, side, Math.round(16 * dp));
        overlay.addView(mBottomStack, stackLp);

        mQrBubble = new BoneUiKit.QrBubble(ctx, dp);
        FrameLayout.LayoutParams qrLp =
                new FrameLayout.LayoutParams(-2, Math.round(46 * dp), Gravity.BOTTOM | Gravity.END);
        qrLp.setMarginEnd(side);
        qrLp.bottomMargin = Math.round(86 * dp);
        overlay.addView(mQrBubble.view, qrLp);

        mLastSegNormal = mLastSegPrivate = mLastSegClosed = -1;
        mLastPaintedBucketPos = Float.NaN;
        updateSegmentLabelsAndThumb();
        return overlay;
    }

    private static TextView addEmptyHint(FrameLayout overlay, Context ctx, String text, float dp) {
        TextView tv = BoneUiKit.text(ctx, text, 14f, 0x88F5F5F8, BoneTheme.TYPE_REGULAR);
        tv.setGravity(Gravity.CENTER);
        tv.setLineSpacing(Math.round(4 * dp), 1f);
        tv.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Math.round(280 * dp), -2, Gravity.CENTER);
        lp.bottomMargin = Math.round(64 * dp);
        overlay.addView(tv, lp);
        return tv;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void attachSwitcherPlusGestures(ImageButton plus, float dp) {
        final int slop = ViewConfiguration.get(plus.getContext()).getScaledTouchSlop();
        final float armPx = 44f * dp;
        final boolean[] longPressed = new boolean[1];
        plus.setOnClickListener(
                v -> {
                    if (mTabModelSelector != null) {
                        BoneBrowser.openSearchFrom(mTabModelSelector, mBucket == BUCKET_PRIVATE);
                    }
                });
        plus.setOnLongClickListener(
                v -> {
                    longPressed[0] = true;
                    BoneHaptics.armed(hapticView());
                    showPlusLongPressMenu();
                    return true;
                });
        plus.setOnTouchListener(
                new View.OnTouchListener() {
                    private float mDownX, mDownY;
                    private boolean mQrDragging;

                    @Override
                    public boolean onTouch(View v, MotionEvent e) {
                        int action = e.getActionMasked();
                        if (action == MotionEvent.ACTION_DOWN) {
                            longPressed[0] = mQrDragging = mQrArmed = false;
                            mDownX = e.getRawX();
                            mDownY = e.getRawY();
                            return false;
                        }
                        if (longPressed[0]) {
                            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                                longPressed[0] = false;
                            }
                            return false;
                        }
                        if (action == MotionEvent.ACTION_MOVE) {
                            float dx = e.getRawX() - mDownX, dy = e.getRawY() - mDownY;
                            if (!mQrDragging && -dy > slop && -dy >= Math.abs(dx) * 0.85f) {
                                mQrDragging = true;
                                v.setPressed(false);
                                v.cancelLongPress();
                                mQrPop.set(0.2f);
                                BoneHaptics.tick(hapticView());
                            }
                            if (mQrDragging) {
                                float up = Math.max(0f, -dy);
                                mQrPop.set(Math.min(1.08f, up / armPx));
                                mQrArmed = BoneHaptics.setArmed(hapticView(), up >= armPx, mQrArmed);
                                requestUpdate();
                                return true;
                            }
                            return false;
                        }
                        if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && mQrDragging) {
                            boolean launch = action == MotionEvent.ACTION_UP && mQrArmed;
                            mQrDragging = mQrArmed = false;
                            mQrPop.to(0f);
                            requestUpdate();
                            if (launch && mTabModelSelector != null) {
                                BoneHaptics.tick(hapticView());
                                BoneBrowser.openScanFrom(mTabModelSelector);
                            }
                            return true;
                        }
                        return false;
                    }
                });
    }

    private TextView makeSegmentTab(Context ctx, String text, int bucket) {
        TextView tv = BoneUiKit.singleLineText(ctx, text, 12.5f, 0xAAF5F5F8, BoneTheme.TYPE_MEDIUM_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setClickable(true);
        tv.setOnClickListener(v -> selectBucket(bucket));
        tv.setOnLongClickListener(
                v -> {
                    BoneHaptics.armed(hapticView());
                    showBucketLongPressMenu(bucket);
                    return true;
                });
        return tv;
    }

    private void updateSegmentLabelsAndThumb() {
        int nNorm = realTabsIn(false).size(), nPriv = realTabsIn(true).size(), nClosed = mClosedTabs.size();
        if (nNorm != mLastSegNormal && mSegNormal != null) {
            mLastSegNormal = nNorm;
            mSegNormal.setText(nNorm > 0 ? "Tabs " + nNorm : "Tabs");
        }
        if (nPriv != mLastSegPrivate && mSegPrivate != null) {
            mLastSegPrivate = nPriv;
            mSegPrivate.setText(nPriv > 0 ? "Private " + nPriv : "Private");
        }
        if (nClosed != mLastSegClosed && mSegClosed != null) {
            mLastSegClosed = nClosed;
            mSegClosed.setText(nClosed > 0 ? "Closed " + nClosed : "Closed");
        }

        float bp = mBucketPos.position();
        if (!Float.isNaN(mLastPaintedBucketPos) && Math.abs(bp - mLastPaintedBucketPos) < 0.0005f
                && mBucketScrubbing == mLastPaintedScrubbing) {
            return;
        }
        mLastPaintedBucketPos = bp;
        mLastPaintedScrubbing = mBucketScrubbing;

        float nMix = MathCurves.clamp(1f - Math.abs(bp - BUCKET_NORMAL), 0f, 1f);
        float pMix = MathCurves.clamp(1f - Math.abs(bp - BUCKET_PRIVATE), 0f, 1f);
        float cMix = MathCurves.clamp(1f - Math.abs(bp - BUCKET_CLOSED), 0f, 1f);
        if (mSegNormal != null) mSegNormal.setTextColor(MathCurves.argbLerp(0xAAF5F5F8, 0xFF141418, nMix));
        if (mSegPrivate != null) mSegPrivate.setTextColor(MathCurves.argbLerp(0xAAF5F5F8, Color.WHITE, pMix));
        if (mSegClosed != null) mSegClosed.setTextColor(MathCurves.argbLerp(0xAAF5F5F8, 0xFF141418, cMix));
        if (mPlusBg != null) {
            Context ctx = getContext();
            mPlusBg.setColor(
                    MathCurves.argbLerp(
                            BoneAccent.buttonFill(ctx, true, false), BoneAccent.buttonFill(ctx, true, true), pMix));
            mPlusBg.setStroke(
                    Math.max(1, Math.round(0.75f * mDpToPx)),
                    MathCurves.argbLerp(
                            BoneAccent.buttonStroke(ctx, true, false), BoneAccent.buttonStroke(ctx, true, true), pMix));
            if (mPlusIcon != null) {
                mPlusIcon.setColor(
                        MathCurves.argbLerp(
                                BoneAccent.iconOnButton(ctx, true, false), BoneAccent.iconOnButton(ctx, true, true), pMix));
            }
            if (mPlusBtn != null) mPlusBtn.invalidate();
        }
        if (mSegPill != null) mSegPill.invalidate();
    }

    // ---------------------------------------------------------------------------------------
    // Context Menus & Recently Closed List.

    private void dismissContextMenu() {
        if (mContextMenu != null) {
            mContextMenu.dismiss();
            mContextMenu = null;
        }
    }

    private @Nullable Context menuContext() {
        Context ctx = mOverlay != null ? mOverlay.getContext() : getContext();
        Activity a = ContextUtils.activityFromContext(ctx);
        return (a != null && !a.isFinishing() && !a.isDestroyed()) ? ctx : null;
    }

    private void showMenu(BoneMenu.Builder menu, @Nullable View anchor) {
        if (menu.isEmpty()) return;
        dismissContextMenu();
        mContextMenu = menu.show(anchor);
    }

    private void showCardLongPressMenu(int cardIndex) {
        TabModelSelector sel = mTabModelSelector;
        Context ctx = menuContext();
        if (sel == null || ctx == null || cardIndex < 0 || cardIndex >= mCards.size()) return;
        Card card = mCards.get(cardIndex);
        Tab tab = sel.getTabById(card.tabId);
        if (tab == null || tab.isDestroyed()) return;
        boolean pinned = isCardPinned(card);
        String title = !TextUtils.isEmpty(tab.getTitle()) ? tab.getTitle() : tab.getUrl().getHost();

        BoneMenu.Builder menu = new BoneMenu.Builder(ctx).forceDark(true).header(title, null);
        if (!card.incognito && !BoneBrowser.isEmptyState(tab) && !tab.isNativePage()) {
            menu.add(
                    pinned ? "Unpin Tab" : "Pin Tab",
                    Glyph.PIN,
                    () -> {
                        if (tab.isDestroyed()) return;
                        boolean nowPinned = BonePinStore.togglePin(tab);
                        BoneBrowser.showSnackbarFrom(
                                sel,
                                nowPinned ? "Pinned · Protected from swipe-close" : "Unpinned tab",
                                null,
                                null);
                        scheduleSync();
                    });
        }
        if (tab.getUrl().isValid() && !UrlUtilities.isNtpUrl(tab.getUrl())) {
            menu.add(
                            "Copy Link",
                            Glyph.COPY,
                            () -> {
                                if (tab.isDestroyed()) return;
                                Clipboard.getInstance().copyUrlToClipboard(tab.getUrl());
                                BoneBrowser.showSnackbarFrom(sel, "Link copied", null, null);
                            })
                    .add("Share", Glyph.SHARE, () -> { if (!tab.isDestroyed()) BoneBrowser.shareTabFrom(sel, tab); })
                    .add(
                            "Duplicate Tab",
                            Glyph.DUPLICATE,
                            () -> {
                                if (tab.isDestroyed()) return;
                                sel.openNewTab(
                                        new LoadUrlParams(tab.getUrl().getSpec(), PageTransition.TYPED),
                                        TabLaunchType.FROM_CHROME_UI, tab, card.incognito);
                                scheduleSync();
                            });
        }
        if (!pinned) {
            menu.addDestructive(
                    "Close Tab",
                    Glyph.CLOSE,
                    true,
                    () -> {
                        card.closing = true;
                        card.lift.to(-((getHeight() * mDpToPx) / unit()), -1200f);
                        requestUpdate();
                    });
        }
        List<Tab> otherClosable = new ArrayList<>();
        for (Card other : mCards) {
            if (other == card || isCardPinned(other)) continue;
            Tab t = sel.getTabById(other.tabId);
            if (t != null && !t.isClosing()) otherClosable.add(t);
        }
        if (!otherClosable.isEmpty()) {
            menu.addDestructive(
                    "Close Other Tabs",
                    Glyph.CLOSE,
                    true,
                    () -> {
                        sel.getModel(card.incognito)
                                .getTabRemover()
                                .closeTabs(
                                        TabClosureParams.closeTabs(otherClosable).allowUndo(!card.incognito).build(),
                                        false);
                        scheduleSync();
                    });
        }
        showMenu(menu, null);
    }

    private void showBucketLongPressMenu(int bucket) {
        TabModelSelector sel = mTabModelSelector;
        Context ctx = menuContext();
        if (sel == null || ctx == null) return;
        View anchor = bucket == BUCKET_NORMAL ? mSegNormal : (bucket == BUCKET_PRIVATE ? mSegPrivate : mSegClosed);
        BoneMenu.Builder menu = new BoneMenu.Builder(ctx).forceDark(true);
        if (bucket == BUCKET_NORMAL) {
            menu.header("Tabs", null)
                    .add("New Tab", Glyph.PLUS, () -> BoneBrowser.openSearchFrom(sel, false));
            List<Tab> unpinned = new ArrayList<>();
            if (sel.isTabStateInitialized()) {
                for (Tab t : realTabsIn(false)) if (!BonePinStore.isTabPinned(t)) unpinned.add(t);
            }
            if (!unpinned.isEmpty()) {
                menu.addDestructive(
                        "Close Unpinned Tabs",
                        Glyph.CLOSE,
                        true,
                        () -> {
                            sel.getModel(false)
                                    .getTabRemover()
                                    .closeTabs(TabClosureParams.closeTabs(unpinned).allowUndo(true).build(), false);
                            scheduleSync();
                        });
            }
        } else if (bucket == BUCKET_PRIVATE) {
            menu.header("Private", null);
            if (sel.isTabStateInitialized() && BoneBrowser.isIncognitoEnabled(sel)) {
                menu.add("New Private Tab", Glyph.PRIVATE, () -> BoneBrowser.openSearchFrom(sel, true));
            }
            if (!realTabsIn(true).isEmpty()) {
                menu.addDestructive(
                        "Close All Private",
                        Glyph.CLOSE,
                        true,
                        () -> {
                            sel.getModel(true)
                                    .getTabRemover()
                                    .closeTabs(TabClosureParams.closeAllTabs().allowUndo(false).build(), false);
                            scheduleSync();
                        });
            }
        } else {
            menu.header("Recently Closed", null);
            if (!mClosedTabs.isEmpty() && mRecentlyClosedBridge != null) {
                RecentlyClosedTab first = mClosedTabs.get(0);
                menu.add("Restore Last Closed", Glyph.RESTORE, () -> restoreClosedEntry(first))
                        .addDestructive(
                                "Clear History",
                                Glyph.CLOSE,
                                true,
                                () -> {
                                    if (mRecentlyClosedBridge != null) {
                                        mRecentlyClosedBridge.clearRecentlyClosedEntries();
                                        mClosedDirty = true;
                                        refreshClosedTabs();
                                        updateSegmentLabelsAndThumb();
                                    }
                                });
            }
        }
        showMenu(menu, anchor);
    }

    private void showPlusLongPressMenu() {
        TabModelSelector sel = mTabModelSelector;
        Context ctx = menuContext();
        if (sel == null || ctx == null) return;
        showMenu(
                BoneBrowser.populatePlusMenu(
                        new BoneMenu.Builder(ctx).forceDark(true), sel, () -> BoneBrowser.openScanFrom(sel)),
                mPlusBtn);
    }

    private void restoreClosedEntry(RecentlyClosedTab entry) {
        TabModelSelector sel = mTabModelSelector;
        if (sel == null || mRecentlyClosedBridge == null) return;
        sel.selectModel(false);
        BoneHaptics.tick(hapticView());
        mRecentlyClosedBridge.openRecentlyClosedTab(
                sel.getModel(false), entry, WindowOpenDisposition.NEW_FOREGROUND_TAB);
        mSw.set(0f);
        mManager.showLayout(LayoutType.BROWSING, false);
    }

    private void showClosedRowLongPressMenu(RecentlyClosedTab entry) {
        TabModelSelector sel = mTabModelSelector;
        Context ctx = menuContext();
        if (sel == null || ctx == null) return;
        String title = !TextUtils.isEmpty(entry.getTitle()) ? entry.getTitle() : entry.getUrl().getHost();
        BoneMenu.Builder menu =
                new BoneMenu.Builder(ctx)
                        .forceDark(true)
                        .header(title, null)
                        .add("Restore Tab", Glyph.RESTORE, () -> restoreClosedEntry(entry));
        if (sel.isTabStateInitialized() && BoneBrowser.isIncognitoEnabled(sel)) {
            menu.add(
                    "Open in Private",
                    Glyph.PRIVATE,
                    () -> {
                        sel.openNewTab(
                                new LoadUrlParams(entry.getUrl().getSpec(), PageTransition.LINK),
                                TabLaunchType.FROM_CHROME_UI, null, true);
                        mSw.set(0f);
                        mManager.showLayout(LayoutType.BROWSING, false);
                    });
        }
        menu.add(
                "Copy Link",
                Glyph.COPY,
                () -> {
                    Clipboard.getInstance().copyUrlToClipboard(entry.getUrl());
                    BoneBrowser.showSnackbarFrom(sel, "Link copied", null, null);
                });
        showMenu(menu, null);
    }

    private void rebuildClosedListUi() {
        LinearLayout list = mClosedList;
        if (list == null) return;
        list.removeAllViews();
        Context ctx = list.getContext();
        float dp = mDpToPx;
        if (mClosedTabs.isEmpty()) {
            TextView none = BoneUiKit.text(ctx, "No recently closed tabs", 14f, 0x88F5F5F8, BoneTheme.TYPE_REGULAR);
            none.setGravity(Gravity.CENTER);
            none.setPadding(0, Math.round(90 * dp), 0, 0);
            list.addView(none, BoneUiKit.lp(-1, -2));
            return;
        }
        for (RecentlyClosedTab entry : mClosedTabs) list.addView(buildClosedRow(ctx, entry, dp));
    }

    private View buildClosedRow(Context ctx, RecentlyClosedTab entry, float dp) {
        LinearLayout row = BoneUiKit.row(ctx, Gravity.CENTER_VERTICAL);
        row.setPadding(Math.round(14 * dp), Math.round(12 * dp), Math.round(14 * dp), Math.round(12 * dp));
        row.setBackground(
                BoneSurfaces.rippleRoundedBordered(
                        0x16FFFFFF, 0x1EFFFFFF, Math.max(1, Math.round(0.75f * dp)), 0x28FFFFFF, Math.round(18f * dp)));
        row.setClickable(true);
        row.setOnClickListener(v -> restoreClosedEntry(entry));
        row.setOnLongClickListener(
                v -> {
                    BoneHaptics.armed(hapticView());
                    showClosedRowLongPressMenu(entry);
                    return true;
                });

        String host = BoneFormatters.stripWww(entry.getUrl().getHost());
        String title = !TextUtils.isEmpty(entry.getTitle()) ? entry.getTitle() : host;

        TextView badge =
                BoneUiKit.text(
                        ctx, host.isEmpty() ? "•" : host.substring(0, 1).toUpperCase(Locale.US),
                        14f, Color.WHITE, BoneTheme.TYPE_MEDIUM_BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(BoneSurfaces.roundedRect(0xFF3F3F48, Math.round(10f * dp)));
        LinearLayout.LayoutParams bLp = BoneUiKit.lp(Math.round(34 * dp), Math.round(34 * dp));
        bLp.setMarginEnd(Math.round(11 * dp));
        row.addView(badge, bLp);

        LinearLayout info = BoneUiKit.col(ctx);
        info.addView(BoneUiKit.singleLineText(ctx, title, 13.8f, 0xFFF5F5F8, BoneTheme.TYPE_MEDIUM_BOLD));
        info.addView(
                BoneUiKit.singleLineText(
                        ctx, host + " · " + relativeAge(entry.getTimestamp()), 11.5f, 0x8CF5F5F8, BoneTheme.TYPE_REGULAR));
        row.addView(info, BoneUiKit.lpWeight(0, -2, 1f));
        row.addView(
                BoneUiKit.text(ctx, "Restore", 12f, BoneAccent.highlight(ctx, true, false), BoneTheme.TYPE_MEDIUM_BOLD),
                BoneUiKit.lp(-2, -2));

        LinearLayout.LayoutParams rLp = BoneUiKit.lp(-1, -2);
        rLp.bottomMargin = Math.round(8 * dp);
        row.setLayoutParams(rLp);
        return row;
    }

    private static String relativeAge(long tsMs) {
        if (tsMs <= 0) return "Recently";
        long mins = Math.max(0L, System.currentTimeMillis() - tsMs) / 60_000L;
        if (mins < 1) return "Just now";
        if (mins < 60) return mins + "m ago";
        long hrs = mins / 60;
        return hrs < 24 ? hrs + "h ago" : (hrs / 24) + "d ago";
    }

    // ---------------------------------------------------------------------------------------
    // Overlay positioning.

    private void updateViews() {
        ensureOverlay();
        FrameLayout overlay = mOverlay;
        if (overlay == null || overlay.getParent() == null) return;
        FrameMetrics f = frame();

        mViewportTop = 0;
        if (mHost instanceof View comp && mContainer != null) {
            comp.getLocationInWindow(mLocation);
            int top = mLocation[1];
            mContainer.getLocationInWindow(mLocation);
            mViewportTop = top - mLocation[1];
        }

        float dp = mDpToPx;
        float uiAlpha = MathCurves.clamp((f.s - 0.44f) / 0.34f, 0f, 1f);
        BoneBar.DockInsets di = BoneBar.dockInsets(overlay);
        int side = Math.round(12 * dp), bottom = di.totalBottom();
        int sideL = side + di.sideLeft, sideR = side + di.sideRight;

        if (mBottomStack != null) {
            BoneUiKit.setMarginsIfChanged(mBottomStack, sideL, 0, sideR, bottom);
            float barT = MathCurves.clamp((f.s - 0.28f) / 0.57f, 0f, 1f);
            float barEase = 1f - (1f - barT) * (1f - barT);
            float barAlpha = MathCurves.clamp(barT * 1.35f, 0f, 1f);
            float barRise = bottom + Math.round((BoneBar.PILL_DP + 12f) * dp);
            mBottomStack.setAlpha(barAlpha);
            mBottomStack.setTranslationY((1f - barEase) * barRise);
            mBottomStack.setVisibility(barAlpha > 0.01f ? View.VISIBLE : View.INVISIBLE);

            int aboveBar = bottom + Math.round((BoneBar.PILL_DP + 14f) * dp);
            if (mQrBubble != null) BoneUiKit.setMarginsIfChanged(mQrBubble.view, 0, 0, sideR, aboveBar);
            if (mClosedScroll != null) {
                BoneUiKit.setMarginsIfChanged(
                        mClosedScroll, di.sideLeft, Math.round(mViewportTop + f.pageTop + 52f * f.unit), di.sideRight, aboveBar);
            }
        }

        if (mQrBubble != null) mQrBubble.render(mQrPop.position(), mQrArmed, mBucket == BUCKET_PRIVATE);

        float bp = mBucketPos.position();
        if (mClosedScroll != null) {
            if (bp > 0.95f) {
                if (mClosedDirty) refreshClosedTabs();
                mClosedScroll.setVisibility(View.VISIBLE);
                mClosedScroll.setTranslationX((BUCKET_CLOSED - bp) * f.width);
                mClosedScroll.setAlpha(uiAlpha);
            } else {
                mClosedScroll.setVisibility(View.GONE);
                mClosedScroll.setTranslationX(0f);
            }
        }

        updateSegmentLabelsAndThumb();

        if (mHeader != null) {
            String h =
                    mBucket == BUCKET_CLOSED
                            ? "Recently Closed"
                            : formatBucketHeader(mBucket == BUCKET_PRIVATE);
            if (!h.contentEquals(mHeader.getText())) mHeader.setText(h);
            mHeader.setAlpha(uiAlpha);
            mHeader.setTranslationY(mViewportTop + f.pageTop + 18f * f.unit);
        }

        updateEmptyHint(mEmptyNormalHint, realTabsIn(false).isEmpty() && bp < 1.05f, BUCKET_NORMAL, bp, f.width, uiAlpha);
        updateEmptyHint(mEmptyPrivateHint, realTabsIn(true).isEmpty() && bp > -0.05f && bp < 2.05f, BUCKET_PRIVATE, bp, f.width, uiAlpha);

        if (mFocusDeck != null && mFocusSlotA != null && mFocusSlotB != null) {
            float bucketDelta = Math.abs(mCardBucket - bp);
            if (mCards.isEmpty() || bucketDelta >= 0.95f || uiAlpha <= 0.02f || BoneToast.isAnyShowing()) {
                mFocusDeck.setVisibility(View.GONE);
            } else {
                int n = mCards.size();
                float pos = mPos.position();
                int idx0 = Math.max(0, Math.min(n - 1, (int) Math.floor(pos)));
                int idx1 = Math.min(n - 1, idx0 + 1);
                float frac = pos - idx0;
                float bucketFade = MathCurves.clamp(1f - bucketDelta * 0.9f, 0f, 1f);
                float bucketOffsetX = (mCardBucket - bp) * f.width + mBarFollowX.position();
                float pitch = f.width * 0.72f;
                float baseCardBottom =
                        MathCurves.lerp(f.pageTop, f.bandCenterY - f.pageHeight * f.baseScale * 0.5f, f.s1)
                                + f.pageHeight * f.baseScale;
                mFocusDeck.setTranslationY(mViewportTop + baseCardBottom + 13f * f.unit);
                mFocusDeck.setVisibility(View.VISIBLE);

                placeFocusSlot(mFocusSlotA, mCards.get(idx0), -frac * pitch + bucketOffsetX,
                        uiAlpha * bucketFade * MathCurves.clamp(1f - Math.abs(frac) * 1.15f, 0f, 1f), f.unit);
                if (idx1 != idx0 && frac > 0.001f) {
                    placeFocusSlot(mFocusSlotB, mCards.get(idx1), (1f - frac) * pitch + bucketOffsetX,
                            uiAlpha * bucketFade * MathCurves.clamp(frac * 1.15f, 0f, 1f), f.unit);
                } else {
                    mFocusSlotB.setVisibility(View.GONE);
                }
            }
        }
    }

    private String formatBucketHeader(boolean priv) {
        int n = realTabsIn(priv).size();
        if (n == 0) return priv ? "Private" : "Tabs";
        return n == 1 ? (priv ? "1 private tab" : "1 tab") : n + (priv ? " private tabs" : " tabs");
    }

    private static void updateEmptyHint(
            @Nullable TextView tv, boolean show, int bucket, float bp, float w, float alpha) {
        if (tv == null) return;
        if (show) {
            tv.setVisibility(View.VISIBLE);
            tv.setTranslationX((bucket - bp) * w);
            tv.setAlpha(alpha);
        } else {
            tv.setVisibility(View.GONE);
        }
    }

    private void placeFocusSlot(FocusSlot slot, Card card, float tx, float baseAlpha, float u) {
        Tab tab = mTabModelSelector != null ? mTabModelSelector.getTabById(card.tabId) : null;
        String title = "", domain = "";
        if (tab != null) {
            GURL url = tab.getUrl();
            title = tab.getTitle();
            if (!UrlUtilities.isNtpUrl(url)) domain = BoneFormatters.stripWww(url.getHost());
            if (TextUtils.isEmpty(title)) title = domain;
        }
        if (card.incognito) domain = domain.isEmpty() ? "Private" : "Private · " + domain;
        else if (BonePinStore.isPinnedTabId(card.tabId)) domain = domain.isEmpty() ? "Pinned" : "Pinned · " + domain;
        if (!title.contentEquals(slot.title.getText())) slot.title.setText(title);
        if (!domain.contentEquals(slot.domain.getText())) slot.domain.setText(domain);
        slot.domain.setVisibility(domain.isEmpty() ? View.GONE : View.VISIBLE);

        float lift = card.lift.position();
        float alpha = baseAlpha * (lift < 0 ? MathCurves.clamp(1f + lift / 220f, 0f, 1f) : 1f);
        slot.setTranslationX(tx);
        slot.setTranslationY(lift * u * 0.22f);
        slot.setAlpha(alpha);
        slot.setVisibility(alpha > 0.01f ? View.VISIBLE : View.INVISIBLE);
    }

    // ---------------------------------------------------------------------------------------
    // Card input (touches on compositor while switcher shows).

    private final class CardFilter extends EventFilter {
        int mMode = MODE_NONE;
        private boolean mDown, mDecided, mCaught, mCaughtSw, mPastClose, mPinnedBlockNotified, mLongPressFired;
        private float mX0, mY0, mP0, mS0, mL0, mB0;
        private @Nullable Card mCard;
        private int mPointerId = MotionEvent.INVALID_POINTER_ID;
        private @Nullable VelocityTracker mTracker;
        private final float mSlop;
        private final Runnable mLongPressRunnable =
                () -> {
                    if (!mDown || mDecided || !isActive() || mBucket == BUCKET_CLOSED) return;
                    int hit = cardAt(mX0, mY0);
                    if (hit >= 0 && hit < mCards.size()) {
                        mLongPressFired = mDecided = true;
                        BoneHaptics.armed(hapticView());
                        showCardLongPressMenu(hit);
                    }
                };

        CardFilter(Context ctx) {
            super(ctx, false);
            mSlop = ViewConfiguration.get(ctx).getScaledTouchSlop();
        }

        private void cancelLongPress() {
            ThreadUtils.getUiThreadHandler().removeCallbacks(mLongPressRunnable);
        }

        void reset() {
            cancelLongPress();
            if (mMode == MODE_BUCKET) {
                mBucketScrubbing = false;
                mBucketPos.to(mBucket);
            }
            mMode = MODE_NONE;
            mDown = mCaught = mCaughtSw = mPastClose = mPinnedBlockNotified = mLongPressFired = false;
            mCard = null;
            mPointerId = MotionEvent.INVALID_POINTER_ID;
            if (mTracker != null) {
                mTracker.recycle();
                mTracker = null;
            }
        }

        @Override protected boolean onInterceptTouchEventInternal(MotionEvent e, boolean kb) { return true; }
        @Override protected boolean onInterceptHoverEventInternal(MotionEvent e) { return true; }
        @Override protected boolean onHoverEventInternal(MotionEvent e) { return true; }

        @Override
        protected boolean onTouchEventInternal(MotionEvent e) {
            if (!isActive() || (mBucket == BUCKET_CLOSED && mMode != MODE_BUCKET)) {
                reset();
                return true;
            }
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                down(e);
                return true;
            }
            if (!mDown) return true;
            int idx = e.findPointerIndex(mPointerId);
            if (idx < 0) return true;
            if (mTracker != null) mTracker.addMovement(e);
            boolean ownUp =
                    action == MotionEvent.ACTION_UP
                            || (action == MotionEvent.ACTION_POINTER_UP && e.getActionIndex() == idx);
            if (action == MotionEvent.ACTION_MOVE) move(e.getX(idx), e.getY(idx));
            else if (ownUp || action == MotionEvent.ACTION_CANCEL) up(e.getX(idx), e.getY(idx), action == MotionEvent.ACTION_CANCEL);
            requestUpdate();
            return true;
        }

        private void down(MotionEvent e) {
            reset();
            mDown = true;
            mDecided = false;
            mPointerId = e.getPointerId(0);
            mX0 = e.getX();
            mY0 = e.getY();
            mTracker = VelocityTracker.obtain();
            mTracker.addMovement(e);
            if (!mPos.atRest()) {
                mCaught = true;
                mPos.set(mPos.position());
            }
            if (!mSw.atRest() && mSw.target() < 0.5f) {
                mCaughtSw = true;
                mSw.set(mSw.position());
            }
            if (!mCards.isEmpty()) {
                ThreadUtils.getUiThreadHandler()
                        .postDelayed(mLongPressRunnable, ViewConfiguration.getLongPressTimeout());
            }
            requestUpdate();
        }

        private void decide(float dx, float dy) {
            mDecided = true;
            boolean horiz = Math.abs(dx) >= Math.abs(dy) * 0.9f;
            if (horiz && !mCards.isEmpty()) {
                mMode = MODE_TABS;
                mOpenTabId = Tab.INVALID_TAB_ID;
                mP0 = mPos.position();
                mPos.set(mP0);
                if (mCaughtSw || mSw.position() < 0.99f) mSw.to(1f);
            } else if (horiz) {
                mMode = MODE_BUCKET;
                mBucketScrubbing = true;
                mB0 = mBucketPos.position();
                mBucketPos.set(mB0);
                if (mCaughtSw || mSw.position() < 0.99f) mSw.to(1f);
            } else if (dy < 0 && !mCards.isEmpty()) {
                if (mCaughtSw || mSw.position() < 0.99f) mSw.to(1f);
                int front = openableNear(frontIndex());
                if (front >= 0 && front < mCards.size() && !mCards.get(front).closing) {
                    mPos.to(front);
                    mMode = MODE_CLOSE;
                    mCard = mCards.get(front);
                    mL0 = mCard.lift.position();
                } else {
                    beginSwMode();
                }
            } else {
                int front = frontIndex();
                if (front >= 0) mPos.to(front);
                beginSwMode();
            }
        }

        private void beginSwMode() {
            mMode = MODE_SW;
            mS0 = mSw.position();
            mSw.set(mS0);
        }

        private void move(float x, float y) {
            if (mLongPressFired) return;
            if (!mDecided) {
                float dx = x - mX0, dy = y - mY0;
                if (Math.hypot(dx, dy) < mSlop * 0.7f) return;
                cancelLongPress();
                decide(dx, dy);
            }
            float u = unit();
            switch (mMode) {
                case MODE_TABS -> dragTabs(mP0, x - mX0);
                case MODE_BUCKET -> scrubBucket(mB0 - (x - mX0) / Math.max(1f, widthPx()));
                case MODE_SW -> mSw.set(MathCurves.clamp(mS0 - (y - mY0) / u / SWITCH_TRAVEL, -0.04f, 1.06f));
                case MODE_CLOSE -> {
                    if (mCard == null) break;
                    float l = mL0 + (y - mY0) / u;
                    if (isCardPinned(mCard)) {
                        mCard.lift.set(MathCurves.clamp(l * 0.22f, -38f, 18f));
                        if (l < -CLOSE_LIFT && !mPinnedBlockNotified) {
                            mPinnedBlockNotified = true;
                            BoneHaptics.disarmed(hapticView());
                            if (mTabModelSelector != null) {
                                BoneBrowser.showSnackbarFrom(
                                        mTabModelSelector, "Pinned tab · Long-press to unpin", null, null);
                            }
                        }
                    } else {
                        if (l > 0) l *= 0.25f;
                        mCard.lift.set(l);
                        mPastClose = BoneHaptics.setArmed(hapticView(), l < -CLOSE_LIFT, mPastClose);
                    }
                }
            }
        }

        private void up(float x, float y, boolean cancelled) {
            float vx = 0, vy = 0;
            if (mTracker != null) {
                mTracker.computeCurrentVelocity(1000);
                vx = mTracker.getXVelocity(mPointerId);
                vy = mTracker.getYVelocity(mPointerId);
            }
            int mode = mMode;
            Card card = mCard;
            boolean caught = mCaught, caughtSw = mCaughtSw, lp = mLongPressFired;
            reset();
            if (lp) {
                settleCaughtSprings(caught, caughtSw);
                return;
            }
            if (!mDecided) {
                if (caught || caughtSw || cancelled) {
                    settleCaughtSprings(caught, caughtSw);
                } else if (!mCards.isEmpty()) {
                    int front = frontIndex(), hit = cardAt(x, y);
                    if (hit == front) openCard(front, 0);
                    else if (hit >= 0) {
                        mPos.to(hit);
                        BoneHaptics.tick(hapticView());
                    }
                }
                return;
            }
            float u = unit();
            switch (mode) {
                case MODE_TABS -> releaseTabs(vx, mP0);
                case MODE_BUCKET -> releaseBucket(MathCurves.clamp(-vx / Math.max(1f, widthPx()), -10f, 10f), 0.18f, cancelled);
                case MODE_SW -> releaseSw(vy);
                case MODE_CLOSE -> {
                    if (card == null) break;
                    float vyU = vy / u;
                    if (!cancelled && !isCardPinned(card) && (card.lift.position() < -CLOSE_LIFT || vyU < -700)) {
                        card.closing = true;
                        card.lift.to(-((getHeight() * mDpToPx) / u), Math.min(vyU, -900));
                    } else {
                        card.lift.to(0, vyU);
                    }
                }
            }
        }

        private void settleCaughtSprings(boolean caught, boolean caughtSw) {
            float pos = mPos.position();
            if (!mCards.isEmpty() && (caught || Math.abs(pos - Math.round(pos)) > 0.001f)) {
                mPos.to(Math.max(0, Math.min(mCards.size() - 1, Math.round(pos))));
            }
            if (caughtSw || (mSw.target() > 0.01f && mSw.target() < 0.99f)) {
                mSw.to(mSw.position() > 0.5f ? 1f : 0f);
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Sliding-thumb segmented pill with 1:1 horizontal scrubbing across Tabs | Private | Closed.

    @SuppressLint("ClickableViewAccessibility")
    private final class SegmentPillView extends LinearLayout {
        private final float mBarSlop, mDp;
        private final Paint mThumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mThumbRect = new RectF();
        private float mDownX, mDownY, mStartBucketPos, mStartSw;
        private int mDragMode = MODE_NONE;
        private @Nullable VelocityTracker mTracker;

        SegmentPillView(Context ctx, float dp) {
            super(ctx);
            mDp = dp;
            mBarSlop = ViewConfiguration.get(ctx).getScaledTouchSlop() * 0.65f;
            mThumbPaint.setStyle(Paint.Style.FILL);
            setWillNotDraw(false);
        }

        private float segmentWidth() {
            return Math.max(1f, (getWidth() - getPaddingLeft() - getPaddingRight()) / 3f);
        }

        private void resetDrag() {
            if (mDragMode == MODE_BUCKET) mBucketPos.to(mBucket);
            mPillDragging = mBucketScrubbing = false;
            mDragMode = MODE_NONE;
            if (mTracker != null) {
                mTracker.recycle();
                mTracker = null;
            }
        }

        private boolean tryStartDrag(MotionEvent e, float dx, float dy) {
            if (mDragMode != MODE_NONE || Math.hypot(dx, dy) <= mBarSlop) return false;
            if (Math.abs(dx) >= Math.abs(dy) * 0.85f) {
                mDragMode = MODE_BUCKET;
                mPillDragging = mBucketScrubbing = true;
                mStartBucketPos = mBucketPos.position();
                mBucketPos.set(mStartBucketPos);
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                if (mTracker == null) mTracker = VelocityTracker.obtain();
                mTracker.addMovement(e);
                scrubBucket(mStartBucketPos + dx / segmentWidth());
                invalidate();
                requestUpdate();
                return true;
            }
            if (dy > 0) {
                mDragMode = MODE_SW;
                mPillDragging = true;
                int f = frontIndex();
                if (f >= 0) mPos.to(f);
                mStartSw = mSw.position();
                mSw.set(mStartSw);
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                if (mTracker == null) mTracker = VelocityTracker.obtain();
                mTracker.addMovement(e);
                requestUpdate();
                return true;
            }
            return false;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float padL = getPaddingLeft(), padT = getPaddingTop(), padB = getPaddingBottom();
            float segW = segmentWidth(), h = getHeight() - padT - padB;
            if (segW <= 1f || h <= 1f) return;
            float bp = MathCurves.clamp(mBucketPos.position(), -0.06f, 2.06f);
            float inset = mBucketScrubbing ? 1.5f * mDp : 0f;
            float top = padT + inset, bottom = getHeight() - padB - inset;
            float privMix = MathCurves.clamp(1f - Math.abs(mBucketPos.position() - BUCKET_PRIVATE), 0f, 1f);
            mThumbPaint.setColor(MathCurves.argbLerp(0xFFF4F4F7, 0xFF8B5CF6, privMix));
            mThumbRect.set(padL + bp * segW + inset, top, padL + (bp + 1f) * segW - inset, bottom);
            canvas.drawRoundRect(mThumbRect, (bottom - top) * 0.5f, (bottom - top) * 0.5f, mThumbPaint);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                resetDrag();
                mDownX = e.getRawX();
                mDownY = e.getRawY();
                return false;
            }
            if (a == MotionEvent.ACTION_MOVE) return tryStartDrag(e, e.getRawX() - mDownX, e.getRawY() - mDownY);
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) resetDrag();
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                resetDrag();
                mDownX = e.getRawX();
                mDownY = e.getRawY();
                return true;
            }
            if (mTracker != null) mTracker.addMovement(e);
            if (a == MotionEvent.ACTION_MOVE) {
                float dx = e.getRawX() - mDownX, dy = e.getRawY() - mDownY;
                if (tryStartDrag(e, dx, dy)) return true;
                if (mDragMode == MODE_BUCKET) {
                    scrubBucket(mStartBucketPos + dx / segmentWidth());
                    invalidate();
                    requestUpdate();
                } else if (mDragMode == MODE_SW) {
                    mSw.set(MathCurves.clamp(mStartSw - dy / unit() / SWITCH_TRAVEL, -0.04f, 1.04f));
                    requestUpdate();
                }
                return true;
            }
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                float vx = 0f, vy = 0f;
                if (mTracker != null) {
                    mTracker.computeCurrentVelocity(1000);
                    vx = mTracker.getXVelocity();
                    vy = mTracker.getYVelocity();
                }
                int mode = mDragMode;
                resetDrag();
                if (mode == MODE_BUCKET) {
                    releaseBucket(MathCurves.clamp(vx / segmentWidth(), -12f, 12f), 0.14f, a == MotionEvent.ACTION_CANCEL);
                    invalidate();
                    requestUpdate();
                    return true;
                }
                if (mode == MODE_SW) {
                    releaseSw(a == MotionEvent.ACTION_CANCEL ? 0f : vy);
                    requestUpdate();
                    return true;
                }
                if (a == MotionEvent.ACTION_UP) {
                    selectBucket(
                            Math.max(
                                    BUCKET_NORMAL,
                                    Math.min(BUCKET_CLOSED, (int) ((e.getX() - getPaddingLeft()) / segmentWidth()))));
                    return true;
                }
            }
            return super.onTouchEvent(e);
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            resetDrag();
        }
    }
}
