// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.chromium.bone.data.BoneSiteControls;
import org.chromium.bone.motion.DragSheetReducer;
import org.chromium.bone.ui.BoneIconDrawable;
import org.chromium.bone.ui.BonePageStack;
import org.chromium.bone.ui.BoneSheetHost;
import org.chromium.bone.ui.BoneSurfaces;
import org.chromium.bone.ui.BoneTheme;
import org.chromium.bone.ui.BoneUiKit;
import org.chromium.bone.ui.SheetPage;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.chrome.R;
import org.chromium.chrome.browser.app.ChromeActivity;
import org.chromium.chrome.browser.profiles.Profile;
import org.chromium.chrome.browser.settings.SettingsNavigationFactory;
import org.chromium.chrome.browser.share.ShareDelegate;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.ui.base.Clipboard;

import java.util.ArrayList;
import java.util.List;

/**
 * Bone's Control Center bottom sheet — composed cleanly on {@link BoneSheetHost} (dock-anchored
 * expandable mode), {@link BonePageStack} (zero-overlap full-width History/Downloads slides), and
 * {@link BoneSiteControls}.
 *
 * <p>Preserves 100% of v3.7's physical continuity: the live bottom bar lifts from its exact
 * resting screen Y on top of the Home page, slides cleanly off-left when entering History or
 * Downloads, and glides right back to its resting dock position on single-motion drag-down.
 */
@NullMarked
final class BoneControlCenter {
    interface Host {
        void onDockHandoff(boolean takenOver);

        void onPinsChanged();

        default void onTabs() {}

        default void onDomainTap() {}

        default void onNav() {}

        default void onPlus() {}

        default void onScanQr() {}

        default void onDismissed() {}
    }

    private final ChromeActivity mActivity;
    private final @Nullable Tab mTab;
    private final @Nullable BoneDockView mSourceDock;
    private final int mSourceDockScreenY;
    private final Host mHost;
    private final BoneTheme mTheme;

    private final BoneSheetHost mSheetHost;
    private final BonePageStack mPageStack;
    private final ScrollView mBodyScroll;
    private final LinearLayout mBody;
    private final BoneDockView mHomeDock;
    private final LinearLayout mHomeContent;
    private final LinearLayout mExtraWrap;

    private int mExtraHeightPx;
    private @Nullable TextView mCopyPillLabel;
    private final Runnable mRestoreCopyLabel = this::restoreCopyPillLabel;

    private @Nullable QuickToggle mAdToggle;
    private @Nullable QuickToggle mDarkToggle;
    private @Nullable QuickToggle mDesktopToggle;
    private @Nullable QuickToggle mPinToggle;

    static @Nullable BoneControlCenter show(
            ChromeActivity activity,
            @Nullable Tab tab,
            @Nullable BoneDockView sourceDock,
            Host host) {
        if (activity.isFinishing() || activity.isDestroyed()) return null;
        BoneControlCenter sheet = new BoneControlCenter(activity, tab, sourceDock, host);
        sheet.mSheetHost.show();
        return sheet;
    }

    @SuppressLint("SetTextI18n")
    private BoneControlCenter(
            ChromeActivity activity,
            @Nullable Tab tab,
            @Nullable BoneDockView sourceDock,
            Host host) {
        mActivity = activity;
        mTab = tab;
        mSourceDock = sourceDock;
        mHost = host;

        int sourceY = -1;
        if (sourceDock != null && sourceDock.getHeight() > 0 && sourceDock.isAttachedToWindow()) {
            int[] loc = new int[2];
            sourceDock.getLocationOnScreen(loc);
            sourceY = loc[1];
        }
        mSourceDockScreenY = sourceY;

        boolean incognito = tab != null && !tab.isDestroyed() && tab.isIncognitoBranded();
        mTheme = BoneTheme.resolve(activity, incognito);
        boolean hasWebPage = BoneSiteControls.isWebPage(tab);
        Profile profile = BoneSiteControls.resolveProfile(activity, tab);

        mBodyScroll = new ScrollView(activity);
        mBodyScroll.setVerticalScrollBarEnabled(false);
        mBodyScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        mBodyScroll.setClipChildren(false);
        mBodyScroll.setClipToPadding(false);

        mBody = new LinearLayout(activity);
        mBody.setOrientation(LinearLayout.VERTICAL);
        mBody.setClipChildren(false);
        mBody.setClipToPadding(false);
        mBody.setPadding(0, mTheme.dp(6), 0, mTheme.dp(18));
        mBodyScroll.addView(mBody, new FrameLayout.LayoutParams(-1, -2));

        // 1. Live bottom bar riding directly on top of Home (pixel-matched to resting dock).
        mHomeDock = new BoneDockView(activity, buildHomeDockListener(hasWebPage));
        if (mSourceDock != null) {
            mHomeDock.copyStateFrom(mSourceDock);
        }
        LinearLayout.LayoutParams dockLp =
                new LinearLayout.LayoutParams(-1, mTheme.dp(BoneBar.PILL_DP));
        dockLp.leftMargin = mTheme.dp(12);
        dockLp.rightMargin = mTheme.dp(12);
        dockLp.bottomMargin = mTheme.dp(14);
        mBody.addView(mHomeDock, dockLp);

        mHomeContent = new LinearLayout(activity);
        mHomeContent.setOrientation(LinearLayout.VERTICAL);
        mHomeContent.setPadding(mTheme.dp(16), 0, mTheme.dp(16), 0);
        mBody.addView(mHomeContent, new LinearLayout.LayoutParams(-1, -2));

        // 2. Uniform 1x4 Quick Toggles Row: Shield | Darken | Desktop | Pin.
        LinearLayout toggleRow = new LinearLayout(activity);
        toggleRow.setOrientation(LinearLayout.HORIZONTAL);
        mAdToggle =
                new QuickToggle(
                        activity,
                        BoneIconDrawable.Glyph.SHIELD,
                        "Shield",
                        hasWebPage,
                        /* emeraldWhenOn= */ true,
                        this::toggleAdShield);
        mDarkToggle =
                new QuickToggle(
                        activity,
                        BoneIconDrawable.Glyph.MOON,
                        "Darken",
                        profile != null,
                        /* emeraldWhenOn= */ false,
                        this::toggleDarkenSites);
        mDesktopToggle =
                new QuickToggle(
                        activity,
                        BoneIconDrawable.Glyph.DESKTOP,
                        "Desktop",
                        hasWebPage,
                        /* emeraldWhenOn= */ false,
                        this::toggleDesktopSite);
        mPinToggle =
                new QuickToggle(
                        activity,
                        BoneIconDrawable.Glyph.PIN,
                        "Pin",
                        hasWebPage && !mTheme.incognito,
                        /* emeraldWhenOn= */ false,
                        this::togglePinTab);

        QuickToggle[] toggles = {mAdToggle, mDarkToggle, mDesktopToggle, mPinToggle};
        for (int i = 0; i < toggles.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, mTheme.dp(74), 1f);
            if (i < toggles.length - 1) lp.setMarginEnd(mTheme.dp(8));
            toggleRow.addView(toggles[i], lp);
        }
        LinearLayout.LayoutParams toggleRowLp = new LinearLayout.LayoutParams(-1, -2);
        toggleRowLp.bottomMargin = mTheme.dp(10);
        mHomeContent.addView(toggleRow, toggleRowLp);

        // 3. Compact 2-up Copy Link | Share quick actions when viewing a web page.
        if (hasWebPage && tab != null) {
            LinearLayout quickActions = buildCopyShareRow(activity, tab);
            LinearLayout.LayoutParams qaLp = new LinearLayout.LayoutParams(-1, -2);
            qaLp.bottomMargin = mTheme.dp(12);
            mHomeContent.addView(quickActions, qaLp);
        }

        // 4. Primary grouped action list.
        List<RowSpec> rows = new ArrayList<>();
        if (hasWebPage) {
            rows.add(
                    new RowSpec(
                            BoneIconDrawable.Glyph.FIND,
                            "Find in Page",
                            false,
                            () ->
                                    dismissAnimated(
                                            () ->
                                                    mActivity.onOptionsItemSelected(
                                                            R.id.find_in_page_id, null))));
        }
        if (hasWebPage && tab != null) {
            BoneSiteControls.AppHandler app =
                    BoneSiteControls.resolveInstalledApp(activity, tab.getUrl());
            if (app != null) {
                rows.add(
                        new RowSpec(
                                BoneIconDrawable.Glyph.OPEN_APP,
                                "Open in " + app.appName,
                                true,
                                () -> dismissAnimated(app.launch)));
            }
        }
        rows.add(
                new RowSpec(
                        BoneIconDrawable.Glyph.HISTORY,
                        "History",
                        true,
                        this::openHistorySubPage));
        rows.add(
                new RowSpec(
                        BoneIconDrawable.Glyph.DOWNLOADS,
                        "Downloads",
                        true,
                        this::openDownloadsSubPage));
        rows.add(
                new RowSpec(
                        BoneIconDrawable.Glyph.SETTINGS,
                        "Settings",
                        true,
                        () ->
                                dismissAnimated(
                                        () ->
                                                SettingsNavigationFactory.createSettingsNavigation()
                                                        .startSettings(mActivity))));
        mHomeContent.addView(buildGroupedList(activity, rows), new LinearLayout.LayoutParams(-1, -2));

        // 5. Upward-expandable secondary drawer (revealed smoothly when dragging up).
        mExtraWrap = new LinearLayout(activity);
        mExtraWrap.setOrientation(LinearLayout.VERTICAL);
        mExtraWrap.setPadding(0, mTheme.dp(10), 0, 0);
        mExtraWrap.setAlpha(0f);

        List<RowSpec> extraRows = new ArrayList<>();
        extraRows.add(
                new RowSpec(
                        BoneIconDrawable.Glyph.PRIVATE,
                        "New Private Tab",
                        false,
                        () ->
                                dismissAnimated(
                                        () ->
                                                mActivity.onOptionsItemSelected(
                                                        R.id.new_incognito_tab_menu_id, null))));
        extraRows.add(
                new RowSpec(
                        BoneIconDrawable.Glyph.QR,
                        "Scan QR Code",
                        false,
                        () -> dismissAnimated(mHost::onScanQr)));
        if (hasWebPage && tab != null) {
            extraRows.add(
                    new RowSpec(
                            BoneIconDrawable.Glyph.RELOAD,
                            "Reload Page",
                            false,
                            () ->
                                    dismissAnimated(
                                            () -> {
                                                if (!tab.isDestroyed()) tab.reload();
                                            })));
        }
        mExtraWrap.addView(
                buildGroupedList(activity, extraRows), new LinearLayout.LayoutParams(-1, -2));
        mHomeContent.addView(mExtraWrap, new LinearLayout.LayoutParams(-1, -2));

        mPageStack =
                new BonePageStack(
                        activity,
                        mBodyScroll,
                        (hasSubPage, progress) -> onPageStackChanged());

        mSheetHost =
                new BoneSheetHost(
                        activity,
                        mTheme,
                        BoneSheetHost.Mode.DOCK_ANCHORED_EXPANDABLE,
                        /* showDragHandle= */ true,
                        /* customCardFill= */ null,
                        buildSheetDelegate());

        mSheetHost
                .sheetContainer()
                .addView(mPageStack, new LinearLayout.LayoutParams(-1, -2));

        View.OnLayoutChangeListener relayout =
                (v, l, t, r, b, ol, ot, or2, ob) -> {
                    int eh = mExtraWrap.getHeight();
                    boolean changed = eh > 0 && eh != mExtraHeightPx;
                    if (eh > 0) mExtraHeightPx = eh;
                    if (changed || (b - t != ob - ot)) {
                        mSheetHost.refreshPose();
                    }
                };
        mExtraWrap.addOnLayoutChangeListener(relayout);
        mBody.addOnLayoutChangeListener(relayout);

        syncToggles();
    }

    void dismiss() {
        mSheetHost.sheetContainer().removeCallbacks(mRestoreCopyLabel);
        mPageStack.destroy();
        mSheetHost.dismissImmediate();
    }

    private void dismissAnimated(@Nullable Runnable after) {
        mSheetHost.dismissAnimated(
                after == null
                        ? null
                        : () -> {
                            if (!mActivity.isActivityFinishingOrDestroyed()) after.run();
                        });
    }

    private BoneSheetHost.Delegate buildSheetDelegate() {
        return new BoneSheetHost.Delegate() {
            @Override
            public @Nullable ScrollView activeScrollView() {
                return mPageStack.activeScrollView(mBodyScroll);
            }

            @Override
            public int sourceDockScreenY() {
                return mSourceDockScreenY;
            }

            @Override
            public int dockTopInSheetPx() {
                return mPageStack.getTop() + mBodyScroll.getTop() + mBody.getPaddingTop();
            }

            @Override
            public boolean isDockAnchored() {
                return mPageStack.isAtHome();
            }

            @Override
            public float maxExpandPx() {
                int bodyH = mBody.getHeight();
                int viewH = mPageStack.getHeight();
                int scrollOverflow = Math.max(0, bodyH - viewH);
                return Math.max(0f, mExtraHeightPx - scrollOverflow);
            }

            @Override
            public void onPoseChanged(DragSheetReducer.Pose pose, float sheetY, float maxExpandPx) {
                mExtraWrap.setAlpha(pose.expandProgress);
                mExtraWrap.setClickable(pose.expandProgress > 0.25f);
                mHomeContent.setAlpha(pose.contentAlpha);
                mHomeDock.setAlpha(pose.dockAlpha);
                updateSubPageBottomPadding();
            }

            @Override
            public void onInsetsChanged(
                    int sidePadL, int sidePadR, int navBottomPx, int imeBottomPx, boolean fullW) {
                int dockSideL = fullW ? mTheme.dp(12) + (sidePadL - mTheme.dp(16)) : mTheme.dp(12);
                int dockSideR = fullW ? mTheme.dp(12) + (sidePadR - mTheme.dp(16)) : mTheme.dp(12);
                LinearLayout.LayoutParams hdlp =
                        (LinearLayout.LayoutParams) mHomeDock.getLayoutParams();
                if (hdlp.leftMargin != dockSideL || hdlp.rightMargin != dockSideR) {
                    hdlp.leftMargin = dockSideL;
                    hdlp.rightMargin = dockSideR;
                    mHomeDock.setLayoutParams(hdlp);
                }
                mHomeContent.setPadding(sidePadL, 0, sidePadR, 0);
                mBody.setPadding(0, mTheme.dp(6), 0, mTheme.dp(18) + navBottomPx);
                mPageStack.setPaddingMetrics(sidePadL, sidePadR, subPageBottomPaddingPx());
            }

            @Override
            public void onDockHandoff(boolean handedOff) {
                if (handedOff && mSourceDock != null) {
                    mHomeDock.copyStateFrom(mSourceDock);
                }
                mHost.onDockHandoff(handedOff);
            }

            @Override
            public boolean onBackPressed() {
                return mPageStack.pop();
            }

            @Override
            public void onBeforeDismiss() {
                SheetPage sub = mPageStack.activeSubPage();
                if (sub != null) sub.hideKeyboard();
            }

            @Override
            public void onDismissed() {
                mSheetHost.sheetContainer().removeCallbacks(mRestoreCopyLabel);
                mPageStack.destroy();
                mHost.onDismissed();
            }
        };
    }

    private void onPageStackChanged() {
        updateSubPageBottomPadding();
        mSheetHost.refreshPose();
    }

    private int subPageBottomPaddingPx() {
        float extraOffset = Math.max(0f, mSheetHost.sheetContainer().getTranslationY());
        int bottomBase =
                mSheetHost.imeBottomPx() > 0 ? mTheme.dp(16) : (mTheme.dp(24) + mSheetHost.navBottomPx());
        return bottomBase + Math.round(extraOffset);
    }

    private void updateSubPageBottomPadding() {
        SheetPage sub = mPageStack.activeSubPage();
        if (sub != null) {
            sub.setBottomPadding(subPageBottomPaddingPx());
        }
    }

    private void openHistorySubPage() {
        SheetPage page =
                BoneHistorySheet.createPage(
                        mActivity,
                        BoneSiteControls.resolveProfile(mActivity, mTab),
                        mPageStack::pop,
                        this::dismissAnimated);
        if (page != null) mPageStack.push(page);
    }

    private void openDownloadsSubPage() {
        SheetPage page =
                BoneDownloadsSheet.createPage(
                        mActivity,
                        BoneSiteControls.resolveProfile(mActivity, mTab),
                        mPageStack::pop,
                        this::dismissAnimated);
        mPageStack.push(page);
    }

    private BoneDockView.Listener buildHomeDockListener(boolean hasWebPage) {
        return new BoneDockView.Listener() {
            @Override
            public void onTabs() {
                if (mSheetHost.isDismissing() || mPageStack.hasSubPage()) return;
                dismissAnimated(mHost::onTabs);
            }

            @Override
            public boolean onTabsLongPress(View anchor) {
                return false;
            }

            @Override
            public void onDomainTap() {
                if (mSheetHost.isDismissing() || mPageStack.hasSubPage()) return;
                dismissAnimated(mHost::onDomainTap);
            }

            @Override
            public boolean onDomainLongPress(View anchor) {
                if (mSheetHost.isDismissing() || mPageStack.hasSubPage() || !hasWebPage || mTab == null) {
                    return false;
                }
                BoneHaptics.tick(anchor);
                Clipboard.getInstance().copyUrlToClipboard(mTab.getUrl());
                flashCopyPill();
                return true;
            }

            @Override
            public void onNav() {
                if (mSheetHost.isDismissing() || mPageStack.hasSubPage()) return;
                dismissAnimated(mHost::onNav);
            }

            @Override
            public boolean onNavLongPress(View anchor) {
                return false;
            }

            @Override
            public void onMenu(View anchor) {
                if (mSheetHost.isDismissing() || mPageStack.hasSubPage()) return;
                dismissAnimated(null);
            }

            @Override
            public boolean onMenuLongPress(View anchor) {
                return false;
            }

            @Override
            public void onPlus() {
                if (mSheetHost.isDismissing() || mPageStack.hasSubPage()) return;
                dismissAnimated(mHost::onPlus);
            }

            @Override
            public boolean onPlusLongPress(View anchor) {
                return false;
            }

            @Override
            public void onScan() {}
        };
    }

    private LinearLayout buildCopyShareRow(Context context, Tab tab) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout copyPill =
                BoneUiKit.actionPill(
                        context,
                        mTheme,
                        BoneIconDrawable.Glyph.COPY,
                        "Copy Link",
                        mTheme.surfaceBg,
                        mTheme.ink,
                        () -> {
                            Clipboard.getInstance().copyUrlToClipboard(tab.getUrl());
                            flashCopyPill();
                        });
        if (copyPill.getChildCount() >= 2 && copyPill.getChildAt(1) instanceof TextView tv) {
            mCopyPillLabel = tv;
        }
        LinearLayout.LayoutParams copyLp = new LinearLayout.LayoutParams(0, mTheme.dp(44), 1f);
        copyLp.setMarginEnd(mTheme.dp(8));
        row.addView(copyPill, copyLp);

        LinearLayout sharePill =
                BoneUiKit.actionPill(
                        context,
                        mTheme,
                        BoneIconDrawable.Glyph.SHARE,
                        "Share",
                        mTheme.surfaceBg,
                        mTheme.ink,
                        () ->
                                dismissAnimated(
                                        () -> {
                                            ShareDelegate share =
                                                    mActivity.getShareDelegateSupplier().get();
                                            if (share != null) {
                                                share.share(
                                                        tab,
                                                        /* shareDirectly= */ false,
                                                        ShareDelegate.ShareOrigin.OVERFLOW_MENU);
                                            }
                                        }));
        row.addView(sharePill, new LinearLayout.LayoutParams(0, mTheme.dp(44), 1f));
        return row;
    }

    private void flashCopyPill() {
        if (mCopyPillLabel == null) return;
        mSheetHost.sheetContainer().removeCallbacks(mRestoreCopyLabel);
        mCopyPillLabel.setText("Copied");
        mCopyPillLabel.setTextColor(BoneAccent.highlight(mActivity, mTheme.dark, mTheme.incognito));
        mSheetHost.sheetContainer().postDelayed(mRestoreCopyLabel, 1_500);
    }

    private void restoreCopyPillLabel() {
        if (mCopyPillLabel == null) return;
        mCopyPillLabel.setText("Copy Link");
        mCopyPillLabel.setTextColor(mTheme.ink);
    }

    private static final class RowSpec {
        final BoneIconDrawable.Glyph glyph;
        final String label;
        final boolean chevron;
        final Runnable action;

        RowSpec(BoneIconDrawable.Glyph glyph, String label, boolean chevron, Runnable action) {
            this.glyph = glyph;
            this.label = label;
            this.chevron = chevron;
            this.action = action;
        }
    }

    private LinearLayout buildGroupedList(Context context, List<RowSpec> rows) {
        LinearLayout group = BoneUiKit.groupedCard(context, mTheme);
        for (int i = 0; i < rows.size(); i++) {
            RowSpec spec = rows.get(i);
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(mTheme.dp(16), 0, mTheme.dp(14), 0);
            row.setBackground(BoneSurfaces.rippleRow(mTheme.ripple));
            row.setClickable(true);
            row.setOnClickListener(
                    v -> {
                        BoneHaptics.tick(v);
                        spec.action.run();
                    });

            ImageView iconView = new ImageView(context);
            iconView.setImageDrawable(
                    new BoneIconDrawable(mTheme.dp, spec.glyph, 20f, 1.8f).setColor(mTheme.ink));
            LinearLayout.LayoutParams icLp =
                    new LinearLayout.LayoutParams(mTheme.dp(20), mTheme.dp(20));
            icLp.setMarginEnd(mTheme.dp(14));
            row.addView(iconView, icLp);

            TextView labelView = new TextView(context);
            labelView.setText(spec.label);
            labelView.setTextColor(mTheme.ink);
            labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
            labelView.setTypeface(BoneTheme.TYPE_MEDIUM);
            labelView.setSingleLine(true);
            labelView.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(labelView, new LinearLayout.LayoutParams(0, -2, 1f));

            if (spec.chevron) {
                ImageView chev = new ImageView(context);
                chev.setImageDrawable(
                        new BoneIconDrawable(
                                        mTheme.dp, BoneIconDrawable.Glyph.CHEVRON_RIGHT, 16f, 1.8f)
                                .setColor(mTheme.subInk));
                row.addView(chev, new LinearLayout.LayoutParams(mTheme.dp(16), mTheme.dp(16)));
            }

            group.addView(row, new LinearLayout.LayoutParams(-1, mTheme.dp(50)));
            if (i < rows.size() - 1) {
                group.addView(BoneUiKit.hairlineDivider(context, mTheme, 50));
            }
        }
        return group;
    }

    private void syncToggles() {
        BoneSiteControls.State state = BoneSiteControls.readState(mActivity, mTab);
        if (mAdToggle != null) {
            mAdToggle.setLabel(state.adShieldOn ? "Shield" : "Paused");
            mAdToggle.setActive(state.adShieldOn);
        }
        if (mDarkToggle != null) mDarkToggle.setActive(state.darkenSitesOn);
        if (mDesktopToggle != null) mDesktopToggle.setActive(state.desktopSiteOn);
        if (mPinToggle != null) {
            mPinToggle.setLabel(state.pinned ? "Pinned" : "Pin");
            mPinToggle.setActive(state.pinned);
        }
        if (mSourceDock != null) {
            mHomeDock.copyStateFrom(mSourceDock);
        }
    }

    private void toggleAdShield() {
        BoneSiteControls.toggleAdShield(mActivity, mTab);
        BoneHaptics.tick(mSheetHost.sheetContainer());
        mHost.onPinsChanged();
        syncToggles();
    }

    private void toggleDarkenSites() {
        BoneSiteControls.toggleDarkenSites(mActivity, mTab);
        BoneHaptics.tick(mSheetHost.sheetContainer());
        syncToggles();
    }

    private void toggleDesktopSite() {
        BoneSiteControls.toggleDesktopSite(mActivity, mTab);
        BoneHaptics.tick(mSheetHost.sheetContainer());
        syncToggles();
    }

    private void togglePinTab() {
        BoneSiteControls.togglePinTab(mTab);
        BoneHaptics.tick(mSheetHost.sheetContainer());
        mHost.onPinsChanged();
        syncToggles();
    }

    /** Equal-width 1x4 quick-toggle tile using semantic {@link BoneAccent} & {@link BoneTheme}. */
    private final class QuickToggle extends LinearLayout {
        private final BoneIconDrawable mIcon;
        private final TextView mLabel;
        private final boolean mEnabled;
        private final boolean mEmeraldWhenOn;

        QuickToggle(
                Context context,
                BoneIconDrawable.Glyph glyph,
                String label,
                boolean enabled,
                boolean emeraldWhenOn,
                Runnable onClick) {
            super(context);
            mEnabled = enabled;
            mEmeraldWhenOn = emeraldWhenOn;
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            setPadding(mTheme.dp(6), mTheme.dp(10), mTheme.dp(6), mTheme.dp(9));
            setAlpha(enabled ? 1f : 0.36f);
            setClickable(enabled);
            if (enabled) {
                setOnClickListener(v -> onClick.run());
            }

            mIcon = new BoneIconDrawable(mTheme.dp, glyph, 22f, 1.8f);
            ImageView iv = new ImageView(context);
            iv.setImageDrawable(mIcon);
            LinearLayout.LayoutParams icLp =
                    new LinearLayout.LayoutParams(mTheme.dp(22), mTheme.dp(22));
            icLp.bottomMargin = mTheme.dp(7);
            addView(iv, icLp);

            mLabel = new TextView(context);
            mLabel.setText(label);
            mLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            mLabel.setTypeface(BoneTheme.TYPE_MEDIUM);
            mLabel.setSingleLine(true);
            mLabel.setEllipsize(TextUtils.TruncateAt.END);
            mLabel.setGravity(Gravity.CENTER);
            addView(mLabel, new LinearLayout.LayoutParams(-1, -2));

            setActive(false);
        }

        void setLabel(String text) {
            mLabel.setText(text);
        }

        void setActive(boolean active) {
            int fg;
            int bg;
            int stroke;
            if (active && mEnabled) {
                if (mEmeraldWhenOn) {
                    fg = mTheme.emerald;
                    bg = mTheme.emeraldFill;
                    stroke = mTheme.emeraldStroke;
                } else {
                    fg = BoneAccent.highlight(mActivity, mTheme.dark, mTheme.incognito);
                    bg = BoneAccent.activeTileFill(mActivity, mTheme.dark, mTheme.incognito);
                    stroke = BoneAccent.activeTileStroke(mActivity, mTheme.dark, mTheme.incognito);
                }
            } else {
                fg = mTheme.ink;
                bg = mTheme.surfaceBg;
                stroke = Color.TRANSPARENT;
            }
            mIcon.setColor(fg);
            mLabel.setTextColor(active && mEnabled ? fg : mTheme.subInk);
            setBackground(
                    BoneSurfaces.rippleRoundedBordered(
                            bg,
                            stroke,
                            mTheme.hairlinePx(),
                            mTheme.ripple,
                            mTheme.dp(BoneTheme.CONTROL_RADIUS_DP)));
        }
    }
}
