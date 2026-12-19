// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.shell;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.chromium.bone.BoneBar;
import org.chromium.bone.BoneDownloadsSheet;
import org.chromium.bone.BoneHistorySheet;
import org.chromium.bone.motion.DragSheetReducer;
import org.chromium.bone.ui.BoneAccent;
import org.chromium.bone.ui.BoneHaptics;
import org.chromium.bone.ui.BoneIconDrawable;
import org.chromium.bone.ui.BoneIconDrawable.Glyph;
import org.chromium.bone.ui.BonePageStack;
import org.chromium.bone.ui.BoneSheetHost;
import org.chromium.bone.ui.BoneSurfaces;
import org.chromium.bone.ui.BoneTheme;
import org.chromium.bone.ui.BoneUiKit;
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
 * Bone's Control Center bottom sheet: live dock-anchored lift, upward drawer expansion, and
 * zero-overlap in-place History / Downloads page stack.
 */
@NullMarked
public final class BoneControlCenter {
    public interface Host {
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
    private final LinearLayout mBody, mHomeContent, mExtraWrap;
    private final BoneDockView mHomeDock;
    private final QuickToggle mAdToggle, mDarkToggle, mDesktopToggle, mPinToggle;

    private int mExtraHeightPx, mNavBottomPx, mImeBottomPx;
    private @Nullable TextView mCopyPillLabel;
    private final Runnable mRestoreCopyLabel = this::restoreCopyPillLabel;

    private void restoreCopyPillLabel() {
        if (mCopyPillLabel == null) return;
        mCopyPillLabel.setText("Copy Link");
        mCopyPillLabel.setTextColor(mTheme.ink);
    }

    public static @Nullable BoneControlCenter show(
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

        mBody = BoneUiKit.col(activity);
        mBody.setClipChildren(false);
        mBody.setClipToPadding(false);
        mBody.setPadding(0, mTheme.dp(6), 0, mTheme.dp(18));
        mBodyScroll.addView(mBody, new FrameLayout.LayoutParams(-1, -2));

        // 1. Pixel-matched live bottom bar riding on top of Home.
        mHomeDock = new BoneDockView(activity, buildHomeDockListener(hasWebPage));
        if (mSourceDock != null) mHomeDock.copyStateFrom(mSourceDock);
        LinearLayout.LayoutParams dockLp = BoneUiKit.lp(-1, mTheme.dp(BoneBar.PILL_DP));
        dockLp.setMargins(mTheme.dp(12), 0, mTheme.dp(12), mTheme.dp(14));
        mBody.addView(mHomeDock, dockLp);

        mHomeContent = BoneUiKit.col(activity);
        mHomeContent.setPadding(mTheme.dp(16), 0, mTheme.dp(16), 0);
        mBody.addView(mHomeContent, BoneUiKit.lp(-1, -2));

        // 2. Uniform 1x4 Quick Toggles Row: Shield | Darken | Desktop | Pin.
        mAdToggle =
                new QuickToggle(activity, Glyph.SHIELD, "Shield", hasWebPage, true, () -> {
                    BoneSiteControls.toggleAdShield(mActivity, mTab);
                    afterToggle(true);
                });
        mDarkToggle =
                new QuickToggle(activity, Glyph.MOON, "Darken", profile != null, false, () -> {
                    BoneSiteControls.toggleDarkenSites(mActivity, mTab);
                    afterToggle(false);
                });
        mDesktopToggle =
                new QuickToggle(activity, Glyph.DESKTOP, "Desktop", hasWebPage, false, () -> {
                    BoneSiteControls.toggleDesktopSite(mActivity, mTab);
                    afterToggle(false);
                });
        mPinToggle =
                new QuickToggle(activity, Glyph.PIN, "Pin", hasWebPage && !mTheme.incognito, false, () -> {
                    BoneSiteControls.togglePinTab(mTab);
                    afterToggle(true);
                });

        LinearLayout toggleRow = BoneUiKit.row(activity, Gravity.CENTER_VERTICAL);
        QuickToggle[] toggles = {mAdToggle, mDarkToggle, mDesktopToggle, mPinToggle};
        for (int i = 0; i < toggles.length; i++) {
            LinearLayout.LayoutParams lp = BoneUiKit.lpWeight(0, mTheme.dp(74), 1f);
            if (i < toggles.length - 1) lp.setMarginEnd(mTheme.dp(8));
            toggleRow.addView(toggles[i], lp);
        }
        LinearLayout.LayoutParams trLp = BoneUiKit.lp(-1, -2);
        trLp.bottomMargin = mTheme.dp(10);
        mHomeContent.addView(toggleRow, trLp);

        // 3. Compact 2-up Copy Link | Share quick actions.
        if (hasWebPage && tab != null) {
            LinearLayout qaLpRow = buildCopyShareRow(activity, tab);
            LinearLayout.LayoutParams qaLp = BoneUiKit.lp(-1, -2);
            qaLp.bottomMargin = mTheme.dp(12);
            mHomeContent.addView(qaLpRow, qaLp);
        }

        // 4. Primary grouped action list.
        List<RowSpec> rows = new ArrayList<>();
        if (hasWebPage) {
            rows.add(
                    new RowSpec(
                            Glyph.FIND,
                            "Find in Page",
                            false,
                            () -> dismissAnimated(() -> mActivity.onOptionsItemSelected(R.id.find_in_page_id, null))));
        }
        if (hasWebPage && tab != null) {
            BoneSiteControls.AppHandler app = BoneSiteControls.resolveInstalledApp(activity, tab.getUrl());
            if (app != null) {
                rows.add(new RowSpec(Glyph.OPEN_APP, "Open in " + app.appName, true, () -> dismissAnimated(app.launch)));
            }
        }
        rows.add(new RowSpec(Glyph.HISTORY, "History", true, this::openHistorySubPage));
        rows.add(new RowSpec(Glyph.DOWNLOADS, "Downloads", true, this::openDownloadsSubPage));
        rows.add(
                new RowSpec(
                        Glyph.SETTINGS,
                        "Settings",
                        true,
                        () ->
                                dismissAnimated(
                                        () ->
                                                SettingsNavigationFactory.createSettingsNavigation()
                                                        .startSettings(mActivity))));
        mHomeContent.addView(buildGroupedList(activity, rows), BoneUiKit.lp(-1, -2));

        // 5. Upward-expandable secondary drawer.
        mExtraWrap = BoneUiKit.col(activity);
        mExtraWrap.setPadding(0, mTheme.dp(10), 0, 0);
        mExtraWrap.setAlpha(0f);

        List<RowSpec> extraRows = new ArrayList<>();
        extraRows.add(
                new RowSpec(
                        Glyph.PRIVATE,
                        "New Private Tab",
                        false,
                        () ->
                                dismissAnimated(
                                        () ->
                                                mActivity.onOptionsItemSelected(
                                                        R.id.new_incognito_tab_menu_id, null))));
        extraRows.add(new RowSpec(Glyph.QR, "Scan QR Code", false, () -> dismissAnimated(mHost::onScanQr)));
        if (hasWebPage && tab != null) {
            extraRows.add(
                    new RowSpec(
                            Glyph.RELOAD,
                            "Reload Page",
                            false,
                            () ->
                                    dismissAnimated(
                                            () -> {
                                                if (!tab.isDestroyed()) tab.reload();
                                            })));
        }
        mExtraWrap.addView(buildGroupedList(activity, extraRows), BoneUiKit.lp(-1, -2));
        mHomeContent.addView(mExtraWrap, BoneUiKit.lp(-1, -2));

        mPageStack =
                new BonePageStack(
                        activity,
                        mBodyScroll,
                        (hasSub, progress) -> onPageStackChanged());
        mSheetHost =
                new BoneSheetHost(
                        activity,
                        mTheme,
                        BoneSheetHost.Mode.DOCK_ANCHORED_EXPANDABLE,
                        true,
                        null,
                        buildSheetDelegate());
        mSheetHost.sheetContainer().addView(mPageStack, BoneUiKit.lp(-1, -2));

        View.OnLayoutChangeListener relayout =
                (v, l, t, r, b, ol, ot, or2, ob) -> {
                    int eh = mExtraWrap.getHeight();
                    boolean changed = eh > 0 && eh != mExtraHeightPx;
                    if (eh > 0) mExtraHeightPx = eh;
                    if (changed || (b - t != ob - ot)) mSheetHost.refreshPose();
                };
        mExtraWrap.addOnLayoutChangeListener(relayout);
        mBody.addOnLayoutChangeListener(relayout);

        syncToggles();
    }

    public void dismiss() {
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
            @Override public @Nullable ScrollView activeScrollView() { return mPageStack.activeScrollView(mBodyScroll); }
            @Override public int sourceDockScreenY() { return mSourceDockScreenY; }
            @Override public int dockTopInSheetPx() { return mPageStack.getTop() + mBodyScroll.getTop() + mBody.getPaddingTop(); }
            @Override public boolean isDockAnchored() { return mPageStack.isAtHome(); }

            @Override
            public float maxExpandPx() {
                return Math.max(0f, mExtraHeightPx - Math.max(0, mBody.getHeight() - mPageStack.getHeight()));
            }

            @Override
            public void onPoseChanged(DragSheetReducer.Pose pose, float sheetY, float maxExpandPx) {
                mExtraWrap.setAlpha(pose.expandProgress);
                mExtraWrap.setClickable(pose.expandProgress > 0.25f);
                mHomeContent.setAlpha(pose.contentAlpha);
                mHomeDock.setAlpha(pose.dockAlpha);
                mPageStack.setActiveBottomPadding(subPageBottomPaddingPx());
            }

            @Override
            public void onInsetsChanged(int sideL, int sideR, int navB, int imeB, boolean fullW) {
                mNavBottomPx = navB;
                mImeBottomPx = imeB;
                int dockL = fullW ? mTheme.dp(12) + (sideL - mTheme.dp(16)) : mTheme.dp(12);
                int dockR = fullW ? mTheme.dp(12) + (sideR - mTheme.dp(16)) : mTheme.dp(12);
                BoneUiKit.setMarginsIfChanged(mHomeDock, dockL, 0, dockR, mTheme.dp(14));
                mHomeContent.setPadding(sideL, 0, sideR, 0);
                mBody.setPadding(0, mTheme.dp(6), 0, mTheme.dp(18) + navB);
                mPageStack.setPaddingMetrics(sideL, sideR, subPageBottomPaddingPx());
            }

            @Override
            public void onDockHandoff(boolean handedOff) {
                if (handedOff && mSourceDock != null) mHomeDock.copyStateFrom(mSourceDock);
                mHost.onDockHandoff(handedOff);
            }

            @Override public boolean onBackPressed() { return mPageStack.pop(); }
            @Override public void onBeforeDismiss() { mPageStack.hideActiveKeyboard(); }

            @Override
            public void onDismissed() {
                mSheetHost.sheetContainer().removeCallbacks(mRestoreCopyLabel);
                mPageStack.destroy();
                mHost.onDismissed();
            }
        };
    }

    private void onPageStackChanged() {
        mPageStack.setActiveBottomPadding(subPageBottomPaddingPx());
        mSheetHost.refreshPose();
    }

    private int subPageBottomPaddingPx() {
        float extraOffset = Math.max(0f, mSheetHost.sheetContainer().getTranslationY());
        int base = mImeBottomPx > 0 ? mTheme.dp(16) : (mTheme.dp(24) + mNavBottomPx);
        return base + Math.round(extraOffset);
    }

    private void openHistorySubPage() {
        BoneSheetHost.Page page =
                BoneHistorySheet.createPage(
                        mActivity,
                        BoneSiteControls.resolveProfile(mActivity, mTab),
                        mPageStack::pop,
                        this::dismissAnimated);
        if (page != null) mPageStack.push(page);
    }

    private void openDownloadsSubPage() {
        mPageStack.push(
                BoneDownloadsSheet.createPage(
                        mActivity, BoneSiteControls.resolveProfile(mActivity, mTab), mPageStack::pop));
    }

    private void runIfHome(@Nullable Runnable after) {
        if (!mSheetHost.isDismissing() && !mPageStack.hasSubPage()) dismissAnimated(after);
    }

    private BoneDockView.Listener buildHomeDockListener(boolean hasWebPage) {
        return new BoneDockView.Listener() {
            @Override public void onTabs() { runIfHome(mHost::onTabs); }
            @Override public void onDomainTap() { runIfHome(mHost::onDomainTap); }
            @Override public void onNav() { runIfHome(mHost::onNav); }
            @Override public void onMenu(View anchor) { runIfHome(null); }
            @Override public void onPlus() { runIfHome(mHost::onPlus); }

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
        };
    }

    private LinearLayout buildCopyShareRow(Context context, Tab tab) {
        LinearLayout row = BoneUiKit.row(context, Gravity.CENTER_VERTICAL);
        LinearLayout copyPill =
                BoneUiKit.actionPill(
                        context,
                        mTheme,
                        Glyph.COPY,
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
        LinearLayout.LayoutParams copyLp = BoneUiKit.lpWeight(0, mTheme.dp(44), 1f);
        copyLp.setMarginEnd(mTheme.dp(8));
        row.addView(copyPill, copyLp);
        row.addView(
                BoneUiKit.actionPill(
                        context,
                        mTheme,
                        Glyph.SHARE,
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
                                                        false,
                                                        ShareDelegate.ShareOrigin.OVERFLOW_MENU);
                                            }
                                        })),
                BoneUiKit.lpWeight(0, mTheme.dp(44), 1f));
        return row;
    }

    private void flashCopyPill() {
        if (mCopyPillLabel == null) return;
        mSheetHost.sheetContainer().removeCallbacks(mRestoreCopyLabel);
        mCopyPillLabel.setText("Copied");
        mCopyPillLabel.setTextColor(BoneAccent.highlight(mActivity, mTheme.dark, mTheme.incognito));
        mSheetHost.sheetContainer().postDelayed(mRestoreCopyLabel, 1_500);
    }

    private record RowSpec(Glyph glyph, String label, boolean chevron, Runnable action) {}

    private LinearLayout buildGroupedList(Context context, List<RowSpec> rows) {
        LinearLayout group = BoneUiKit.groupedCard(context, mTheme);
        for (int i = 0; i < rows.size(); i++) {
            RowSpec spec = rows.get(i);
            LinearLayout row = BoneUiKit.row(context, Gravity.CENTER_VERTICAL);
            row.setPadding(mTheme.dp(16), 0, mTheme.dp(14), 0);
            row.setBackground(BoneSurfaces.rippleRow(mTheme.ripple));
            BoneUiKit.onClickHaptic(row, spec.action);

            LinearLayout.LayoutParams icLp = BoneUiKit.lp(mTheme.dp(20), mTheme.dp(20));
            icLp.setMarginEnd(mTheme.dp(14));
            row.addView(BoneUiKit.iconView(context, mTheme.dp, spec.glyph, 20f, 1.8f, mTheme.ink), icLp);
            row.addView(
                    BoneUiKit.singleLineText(context, spec.label, 15f, mTheme.ink, BoneTheme.TYPE_MEDIUM),
                    BoneUiKit.lpWeight(0, -2, 1f));
            if (spec.chevron) {
                row.addView(
                        BoneUiKit.iconView(context, mTheme.dp, Glyph.CHEVRON_RIGHT, 16f, 1.8f, mTheme.subInk),
                        BoneUiKit.lp(mTheme.dp(16), mTheme.dp(16)));
            }
            group.addView(row, BoneUiKit.lp(-1, mTheme.dp(50)));
            if (i < rows.size() - 1) group.addView(BoneUiKit.hairlineDivider(context, mTheme, 50));
        }
        return group;
    }

    private void afterToggle(boolean notifyPins) {
        BoneHaptics.tick(mSheetHost.sheetContainer());
        if (notifyPins) mHost.onPinsChanged();
        syncToggles();
    }

    private void syncToggles() {
        BoneSiteControls.State s = BoneSiteControls.readState(mActivity, mTab);
        mAdToggle.setLabel(s.adShieldOn ? "Shield" : "Paused");
        mAdToggle.setActive(s.adShieldOn);
        mDarkToggle.setActive(s.darkenSitesOn);
        mDesktopToggle.setActive(s.desktopSiteOn);
        mPinToggle.setLabel(s.pinned ? "Pinned" : "Pin");
        mPinToggle.setActive(s.pinned);
        if (mSourceDock != null) mHomeDock.copyStateFrom(mSourceDock);
    }

    private final class QuickToggle extends LinearLayout {
        private final BoneIconDrawable mIcon;
        private final TextView mLabel;
        private final boolean mEnabled, mEmeraldWhenOn;

        QuickToggle(
                Context ctx, Glyph glyph, String label, boolean enabled, boolean emerald, Runnable onClick) {
            super(ctx);
            mEnabled = enabled;
            mEmeraldWhenOn = emerald;
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            setPadding(mTheme.dp(6), mTheme.dp(10), mTheme.dp(6), mTheme.dp(9));
            setAlpha(enabled ? 1f : 0.36f);
            setClickable(enabled);
            if (enabled) setOnClickListener(v -> onClick.run());

            mIcon = new BoneIconDrawable(mTheme.dp, glyph, 22f, 1.8f);
            ImageView iv = new ImageView(ctx);
            iv.setImageDrawable(mIcon);
            LinearLayout.LayoutParams icLp = BoneUiKit.lp(mTheme.dp(22), mTheme.dp(22));
            icLp.bottomMargin = mTheme.dp(7);
            addView(iv, icLp);

            mLabel = BoneUiKit.singleLineText(ctx, label, 11.5f, mTheme.subInk, BoneTheme.TYPE_MEDIUM);
            mLabel.setGravity(Gravity.CENTER);
            addView(mLabel, BoneUiKit.lp(-1, -2));
            setActive(false);
        }

        void setLabel(String text) {
            mLabel.setText(text);
        }

        void setActive(boolean active) {
            boolean on = active && mEnabled;
            int fg =
                    on
                            ? (mEmeraldWhenOn
                                    ? mTheme.emerald
                                    : BoneAccent.highlight(mActivity, mTheme.dark, mTheme.incognito))
                            : mTheme.ink;
            int bg =
                    on
                            ? (mEmeraldWhenOn
                                    ? mTheme.emeraldFill
                                    : BoneAccent.activeTileFill(mActivity, mTheme.dark, mTheme.incognito))
                            : mTheme.surfaceBg;
            int stroke =
                    on
                            ? (mEmeraldWhenOn
                                    ? mTheme.emeraldStroke
                                    : BoneAccent.activeTileStroke(mActivity, mTheme.dark, mTheme.incognito))
                            : Color.TRANSPARENT;
            mIcon.setColor(fg);
            mLabel.setTextColor(on ? fg : mTheme.subInk);
            setBackground(
                    BoneSurfaces.rippleRoundedBordered(
                            bg, stroke, mTheme.hairlinePx(), mTheme.ripple, mTheme.dp(BoneTheme.CONTROL_RADIUS_DP)));
        }
    }
}
