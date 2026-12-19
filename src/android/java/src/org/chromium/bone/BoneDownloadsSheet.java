// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.text.format.Formatter;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.chromium.bone.ui.BoneFormatters;
import org.chromium.bone.ui.BoneIconDrawable;
import org.chromium.bone.ui.BoneSheetHost;
import org.chromium.bone.ui.BoneSurfaces;
import org.chromium.bone.ui.BoneTheme;
import org.chromium.bone.ui.BoneUiKit;
import org.chromium.bone.ui.SheetPage;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.chrome.browser.app.ChromeActivity;
import org.chromium.chrome.browser.download.items.OfflineContentAggregatorFactory;
import org.chromium.chrome.browser.profiles.OtrProfileId;
import org.chromium.chrome.browser.profiles.Profile;
import org.chromium.chrome.browser.profiles.ProfileManager;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.chrome.browser.tab.TabLaunchType;
import org.chromium.components.offline_items_collection.ContentId;
import org.chromium.components.offline_items_collection.LaunchLocation;
import org.chromium.components.offline_items_collection.OfflineContentProvider;
import org.chromium.components.offline_items_collection.OfflineItem;
import org.chromium.components.offline_items_collection.OfflineItemFilter;
import org.chromium.components.offline_items_collection.OfflineItemState;
import org.chromium.components.offline_items_collection.OpenParams;
import org.chromium.components.offline_items_collection.UpdateDelta;
import org.chromium.content_public.browser.LoadUrlParams;
import org.chromium.url.GURL;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Bone's native Downloads manager — built as a pure {@link SheetPage} backed by Chromium's {@link
 * OfflineContentProvider} for live resumable download controls (Pause, Resume, Retry, Cancel, Open,
 * Share, Delete). Mounted in-place inside {@link BoneControlCenter}'s {@link
 * org.chromium.bone.ui.BonePageStack} or standalone inside {@link BoneSheetHost} via {@link
 * #tryShow} (upgrading standalone Downloads to full-body spring drag-to-dismiss & predictive Back).
 */
@NullMarked
public final class BoneDownloadsSheet implements SheetPage {
    private static final int FILTER_ALL = 0;
    private static final int FILTER_ACTIVE = 1;
    private static final int FILTER_COMPLETED = 2;
    private static final long RENDER_COALESCE_MS = 160L;

    private static @Nullable BoneSheetHost sStandaloneHost;

    private final ChromeActivity mActivity;
    private final BoneTheme mTheme;
    private final Runnable mOnBack;

    private final LinearLayout mRoot;
    private final TextView mSubtitle;
    private final LinearLayout mFilterRow;
    private final ScrollView mScroll;
    private final LinearLayout mContent;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Map<String, OfflineItem> mItems = new LinkedHashMap<>();
    private @Nullable OfflineContentProvider mProvider;
    private int mFilter = FILTER_ALL;
    private boolean mDestroyed;
    private boolean mRenderPending;
    private long mLastRenderMs;
    private @Nullable BoneMenu mActiveMenu;

    private final Runnable mRenderRunnable =
            () -> {
                mRenderPending = false;
                mLastRenderMs = SystemClock.uptimeMillis();
                renderList();
            };

    private final OfflineContentProvider.Observer mObserver =
            new OfflineContentProvider.Observer() {
                @Override
                public void onItemsAdded(List<OfflineItem> items) {
                    boolean changed = false;
                    for (OfflineItem item : items) {
                        if (acceptItem(item)) {
                            mItems.put(keyFor(item), item);
                            changed = true;
                        }
                    }
                    if (changed) scheduleRender(true);
                }

                @Override
                public void onItemRemoved(ContentId id) {
                    if (mItems.remove(keyFor(id)) != null) scheduleRender(true);
                }

                @Override
                public void onItemUpdated(OfflineItem item, UpdateDelta updateDelta) {
                    String key = keyFor(item);
                    if (acceptItem(item)) {
                        OfflineItem prev = mItems.put(key, item);
                        scheduleRender(prev == null || prev.state != item.state);
                    } else if (mItems.remove(key) != null) {
                        scheduleRender(true);
                    }
                }
            };

    /** Upstream hook called from {@code DownloadUtils.showDownloadManager}. */
    public static boolean tryShow(
            @Nullable Activity activity, @Nullable OtrProfileId otrProfileId) {
        if (!(activity instanceof ChromeActivity chromeActivity)
                || chromeActivity.isActivityFinishingOrDestroyed()) {
            return false;
        }
        Profile profile = null;
        try {
            Profile regular = ProfileManager.getLastUsedRegularProfile();
            if (OtrProfileId.isOffTheRecord(otrProfileId) && otrProfileId != null) {
                profile = regular.getOffTheRecordProfile(otrProfileId, false);
            } else {
                profile = regular;
            }
        } catch (Throwable ignored) {
        }
        show(chromeActivity, profile);
        return true;
    }

    static void show(ChromeActivity activity, @Nullable Profile profile) {
        if (activity.isActivityFinishingOrDestroyed()) return;
        if (sStandaloneHost != null) {
            sStandaloneHost.dismissImmediate();
            sStandaloneHost = null;
        }
        boolean incognito = profile != null && profile.isOffTheRecord();
        BoneTheme theme = BoneTheme.resolve(activity, incognito);
        BoneSheetHost[] holder = new BoneSheetHost[1];
        BoneDownloadsSheet[] pageHolder = new BoneDownloadsSheet[1];

        BoneSheetHost host =
                new BoneSheetHost(
                        activity,
                        theme,
                        BoneSheetHost.Mode.BOTTOM_DOCKED,
                        /* showDragHandle= */ true,
                        /* customCardFill= */ null,
                        new BoneSheetHost.Delegate() {
                            @Override
                            public @Nullable ScrollView activeScrollView() {
                                return pageHolder[0] != null ? pageHolder[0].scrollView() : null;
                            }

                            @Override
                            public void onInsetsChanged(
                                    int sideL,
                                    int sideR,
                                    int navBottomPx,
                                    int imeBottomPx,
                                    boolean fullW) {
                                if (pageHolder[0] != null) {
                                    pageHolder[0].setHorizontalPadding(sideL, sideR);
                                    pageHolder[0].setBottomPadding(
                                            theme.dp(24) + (imeBottomPx > 0 ? 0 : navBottomPx));
                                }
                            }

                            @Override
                            public void onDismissed() {
                                if (pageHolder[0] != null) pageHolder[0].destroy();
                                if (sStandaloneHost == holder[0]) sStandaloneHost = null;
                            }
                        });
        holder[0] = host;
        BoneDownloadsSheet page =
                new BoneDownloadsSheet(
                        activity,
                        theme,
                        /* showBackButton= */ false,
                        () -> host.dismissAnimated(null));
        pageHolder[0] = page;
        int maxH = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.84f);
        host.sheetContainer().addView(page.view(), new LinearLayout.LayoutParams(-1, maxH));
        sStandaloneHost = host;
        host.show();
    }

    static SheetPage createPage(
            ChromeActivity activity,
            @Nullable Profile profile,
            Runnable onBack,
            Consumer<Runnable> unusedDismissAndRun) {
        boolean incognito = profile != null && profile.isOffTheRecord();
        BoneTheme theme = BoneTheme.resolve(activity, incognito);
        return new BoneDownloadsSheet(activity, theme, /* showBackButton= */ true, onBack);
    }

    private BoneDownloadsSheet(
            ChromeActivity activity, BoneTheme theme, boolean showBackButton, Runnable onBack) {
        mActivity = activity;
        mTheme = theme;
        mOnBack = onBack;

        mRoot = new LinearLayout(activity);
        mRoot.setOrientation(LinearLayout.VERTICAL);
        mRoot.setPadding(mTheme.dp(16), mTheme.dp(4), mTheme.dp(16), 0);

        // Header row.
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, mTheme.dp(4), 0, mTheme.dp(10));

        if (showBackButton) {
            View backBtn =
                    BoneUiKit.iconCircleButton(
                            activity,
                            mTheme,
                            BoneIconDrawable.Glyph.BACK_CHEVRON,
                            mTheme.ink,
                            mTheme.surfaceBg,
                            36,
                            18,
                            "Back",
                            mOnBack);
            LinearLayout.LayoutParams bLp =
                    new LinearLayout.LayoutParams(mTheme.dp(36), mTheme.dp(36));
            bLp.setMarginEnd(mTheme.dp(12));
            header.addView(backBtn, bLp);
        }

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(activity);
        title.setText("Downloads");
        title.setTextColor(mTheme.ink);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        title.setTypeface(BoneTheme.TYPE_MEDIUM_BOLD);
        titleCol.addView(title);

        mSubtitle = new TextView(activity);
        mSubtitle.setText("Interrupted downloads resume automatically");
        mSubtitle.setTextColor(mTheme.subInk);
        mSubtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        mSubtitle.setTypeface(BoneTheme.TYPE_REGULAR);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-2, -2);
        subLp.topMargin = mTheme.dp(2);
        titleCol.addView(mSubtitle, subLp);
        header.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1f));

        if (!showBackButton) {
            View closeBtn =
                    BoneUiKit.iconCircleButton(
                            activity,
                            mTheme,
                            BoneIconDrawable.Glyph.CLOSE,
                            mTheme.ink,
                            mTheme.surfaceBg,
                            36,
                            16,
                            "Close",
                            mOnBack);
            header.addView(closeBtn, new LinearLayout.LayoutParams(mTheme.dp(36), mTheme.dp(36)));
        }
        mRoot.addView(header, new LinearLayout.LayoutParams(-1, -2));

        // Filter chips: All | Active | Completed.
        mFilterRow = new LinearLayout(activity);
        mFilterRow.setOrientation(LinearLayout.HORIZONTAL);
        mFilterRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams frLp = new LinearLayout.LayoutParams(-1, -2);
        frLp.bottomMargin = mTheme.dp(10);
        mRoot.addView(mFilterRow, frLp);

        // Scrollable list.
        mScroll = new ScrollView(activity);
        mScroll.setVerticalScrollBarEnabled(false);
        mScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        mContent = new LinearLayout(activity);
        mContent.setOrientation(LinearLayout.VERTICAL);
        mContent.setPadding(0, mTheme.dp(4), 0, mTheme.dp(24));
        mScroll.addView(mContent, new FrameLayout.LayoutParams(-1, -2));
        mRoot.addView(mScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        rebuildFilterChips(0);
        connectProvider();
    }

    @Override
    public View view() {
        return mRoot;
    }

    @Override
    public ScrollView scrollView() {
        return mScroll;
    }

    @Override
    public void setHorizontalPadding(int leftPx, int rightPx) {
        mRoot.setPadding(leftPx, mTheme.dp(4), rightPx, 0);
    }

    @Override
    public void setBottomPadding(int bottomPx) {
        mContent.setPadding(0, mTheme.dp(4), 0, bottomPx);
    }

    @Override
    public void destroy() {
        mDestroyed = true;
        mHandler.removeCallbacks(mRenderRunnable);
        if (mActiveMenu != null) {
            mActiveMenu.dismiss();
            mActiveMenu = null;
        }
        if (mProvider != null) {
            try {
                mProvider.removeObserver(mObserver);
            } catch (Throwable ignored) {
            }
            mProvider = null;
        }
    }

    private void connectProvider() {
        try {
            mProvider = OfflineContentAggregatorFactory.get();
            mProvider.addObserver(mObserver);
            mProvider.getAllItems(
                    items -> {
                        if (mDestroyed) return;
                        mItems.clear();
                        if (items != null) {
                            for (OfflineItem item : items) {
                                if (acceptItem(item)) mItems.put(keyFor(item), item);
                            }
                        }
                        renderList();
                    });
        } catch (Throwable ignored) {
            renderList();
        }
    }

    private boolean acceptItem(@Nullable OfflineItem item) {
        if (item == null || item.id == null) return false;
        if (item.isTransient || item.isSuggested || item.externallyRemoved) return false;
        if (item.isOffTheRecord && !mTheme.incognito) return false;
        String ns = item.id.namespace != null ? item.id.namespace : "";
        return ns.startsWith("LEGACY_DOWNLOAD")
                || ns.contains("DOWNLOAD")
                || !TextUtils.isEmpty(item.filePath);
    }

    private void scheduleRender(boolean immediate) {
        if (mDestroyed) return;
        long elapsed = SystemClock.uptimeMillis() - mLastRenderMs;
        if (immediate || elapsed >= RENDER_COALESCE_MS) {
            mHandler.removeCallbacks(mRenderRunnable);
            mRenderPending = false;
            mLastRenderMs = SystemClock.uptimeMillis();
            renderList();
        } else if (!mRenderPending) {
            mRenderPending = true;
            mHandler.postDelayed(mRenderRunnable, RENDER_COALESCE_MS - elapsed);
        }
    }

    private void rebuildFilterChips(int activeCount) {
        mFilterRow.removeAllViews();
        addFilterChip("All", FILTER_ALL);
        addFilterChip(activeCount > 0 ? ("Active · " + activeCount) : "Active", FILTER_ACTIVE);
        addFilterChip("Completed", FILTER_COMPLETED);
    }

    private void addFilterChip(String label, int filter) {
        boolean selected = mFilter == filter;
        TextView chip = new TextView(mActivity);
        chip.setText(label);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        chip.setTypeface(selected ? BoneTheme.TYPE_MEDIUM_BOLD : BoneTheme.TYPE_REGULAR);
        int bg =
                selected
                        ? BoneAccent.activeChipFill(mActivity, mTheme.dark, mTheme.incognito)
                        : mTheme.surfaceBg;
        int fg =
                selected
                        ? BoneAccent.activeChipInk(mActivity, mTheme.dark, mTheme.incognito)
                        : mTheme.ink;
        chip.setTextColor(fg);
        chip.setPadding(mTheme.dp(14), mTheme.dp(7), mTheme.dp(14), mTheme.dp(7));
        chip.setBackground(BoneSurfaces.rippleRounded(bg, mTheme.ripple, mTheme.dp(100)));
        chip.setOnClickListener(
                v -> {
                    if (mFilter == filter) return;
                    mFilter = filter;
                    BoneHaptics.tick(v);
                    renderList();
                });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginEnd(mTheme.dp(8));
        mFilterRow.addView(chip, lp);
    }

    private void renderList() {
        if (mDestroyed) return;
        List<OfflineItem> active = new ArrayList<>();
        List<OfflineItem> completed = new ArrayList<>();
        long totalCompletedBytes = 0L;

        for (OfflineItem item : mItems.values()) {
            if (item.state == OfflineItemState.COMPLETE) {
                completed.add(item);
                if (item.totalSizeBytes > 0) totalCompletedBytes += item.totalSizeBytes;
            } else {
                active.add(item);
            }
        }
        Collections.sort(active, (a, b) -> Long.compare(b.creationTimeMs, a.creationTimeMs));
        Collections.sort(
                completed,
                (a, b) ->
                        Long.compare(
                                b.completionTimeMs > 0 ? b.completionTimeMs : b.creationTimeMs,
                                a.completionTimeMs > 0 ? a.completionTimeMs : a.creationTimeMs));

        rebuildFilterChips(active.size());
        updateSubtitle(active.size(), completed.size(), totalCompletedBytes);

        mContent.removeAllViews();
        boolean showActive = (mFilter == FILTER_ALL || mFilter == FILTER_ACTIVE) && !active.isEmpty();
        boolean showCompleted =
                (mFilter == FILTER_ALL || mFilter == FILTER_COMPLETED) && !completed.isEmpty();

        if (!showActive && !showCompleted) {
            String title =
                    mFilter == FILTER_ACTIVE
                            ? "No active downloads"
                            : (mFilter == FILTER_COMPLETED
                                    ? "No completed downloads"
                                    : "No downloads yet");
            mContent.addView(
                    BoneUiKit.emptyState(
                            mActivity,
                            mTheme,
                            BoneIconDrawable.Glyph.DOWNLOAD_TRAY,
                            title,
                            "Files you download appear here. Paused or interrupted downloads resume right where they left off."),
                    new LinearLayout.LayoutParams(-1, -2));
            return;
        }

        if (showActive) {
            mContent.addView(
                    BoneUiKit.sectionHeader(
                            mActivity,
                            mTheme,
                            active.size() == 1 ? "Active Download" : "Active Downloads"));
            for (OfflineItem item : active) {
                LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(-1, -2);
                cardLp.bottomMargin = mTheme.dp(10);
                mContent.addView(buildActiveCard(item), cardLp);
            }
        }

        if (showCompleted) {
            long now = System.currentTimeMillis();
            Map<String, List<OfflineItem>> groups = new LinkedHashMap<>();
            for (OfflineItem item : completed) {
                long ts = item.completionTimeMs > 0 ? item.completionTimeMs : item.creationTimeMs;
                String bucket =
                        ts > 0
                                ? BoneFormatters.dateBucket(ts, now, /* includeThisWeek= */ false)
                                : "Earlier";
                groups.computeIfAbsent(bucket, k -> new ArrayList<>()).add(item);
            }
            for (Map.Entry<String, List<OfflineItem>> entry : groups.entrySet()) {
                mContent.addView(BoneUiKit.sectionHeader(mActivity, mTheme, entry.getKey()));
                LinearLayout card = buildCompletedGroupCard(entry.getValue());
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.bottomMargin = mTheme.dp(12);
                mContent.addView(card, lp);
            }
        }
    }

    private void updateSubtitle(int activeCount, int completedCount, long totalBytes) {
        if (activeCount == 0 && completedCount == 0) {
            mSubtitle.setText("Interrupted downloads resume automatically");
            return;
        }
        StringBuilder sb = new StringBuilder();
        if (activeCount > 0) sb.append(activeCount).append(" active");
        if (completedCount > 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(completedCount).append(completedCount == 1 ? " file" : " files");
            if (totalBytes > 0) {
                sb.append(" (")
                        .append(Formatter.formatShortFileSize(mActivity, totalBytes))
                        .append(")");
            }
        }
        mSubtitle.setText(sb.toString());
    }

    private View buildActiveCard(OfflineItem item) {
        LinearLayout card = BoneUiKit.groupedCard(mActivity, mTheme);
        card.setPadding(mTheme.dp(16), mTheme.dp(14), mTheme.dp(16), mTheme.dp(14));

        LinearLayout top = new LinearLayout(mActivity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(makeFileBadge(item, true), new LinearLayout.LayoutParams(mTheme.dp(42), mTheme.dp(42)));

        LinearLayout info = new LinearLayout(mActivity);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(0, -2, 1f);
        infoLp.setMarginStart(mTheme.dp(12));

        TextView name = new TextView(mActivity);
        name.setText(displayName(item));
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        name.setTypeface(BoneTheme.TYPE_MEDIUM_BOLD);
        name.setTextColor(mTheme.ink);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        info.addView(name);

        TextView status = new TextView(mActivity);
        status.setText(activeStatusLine(item));
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        status.setTextColor(statusColor(item));
        status.setSingleLine(true);
        status.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(-1, -2);
        stLp.topMargin = mTheme.dp(3);
        info.addView(status, stLp);
        top.addView(info, infoLp);
        card.addView(top, new LinearLayout.LayoutParams(-1, -2));

        if (item.state != OfflineItemState.CANCELLED) {
            DownloadProgressBar bar = new DownloadProgressBar(mActivity);
            float frac = progressFraction(item);
            boolean activeFlow = item.state == OfflineItemState.IN_PROGRESS;
            int barAccent =
                    (item.state == OfflineItemState.FAILED
                                    || item.state == OfflineItemState.INTERRUPTED)
                            ? mTheme.destructive
                            : BoneAccent.highlight(mActivity, mTheme.dark, mTheme.incognito);
            bar.configure(frac, activeFlow && frac < 0f, mTheme.hairline, barAccent);
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, mTheme.dp(6));
            barLp.topMargin = mTheme.dp(12);
            card.addView(bar, barLp);
        }

        LinearLayout actions = new LinearLayout(mActivity);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(-1, -2);
        actLp.topMargin = mTheme.dp(12);

        if (item.state == OfflineItemState.IN_PROGRESS) {
            actions.addView(
                    makePillButton("Pause", false, false, () -> pauseItem(item)),
                    new LinearLayout.LayoutParams(0, mTheme.dp(38), 1f));
            actions.addView(new View(mActivity), new LinearLayout.LayoutParams(mTheme.dp(8), 1));
            actions.addView(
                    makePillButton("Cancel", false, true, () -> cancelItem(item)),
                    new LinearLayout.LayoutParams(-2, mTheme.dp(38)));
        } else if (item.state == OfflineItemState.PAUSED
                || item.state == OfflineItemState.PENDING
                || (item.state == OfflineItemState.INTERRUPTED && item.isResumable)) {
            actions.addView(
                    makePillButton("Resume", true, false, () -> resumeOrRetry(item)),
                    new LinearLayout.LayoutParams(0, mTheme.dp(38), 1f));
            actions.addView(new View(mActivity), new LinearLayout.LayoutParams(mTheme.dp(8), 1));
            actions.addView(
                    makePillButton("Cancel", false, true, () -> cancelItem(item)),
                    new LinearLayout.LayoutParams(-2, mTheme.dp(38)));
        } else {
            actions.addView(
                    makePillButton("Retry Download", true, false, () -> resumeOrRetry(item)),
                    new LinearLayout.LayoutParams(0, mTheme.dp(38), 1f));
            actions.addView(new View(mActivity), new LinearLayout.LayoutParams(mTheme.dp(8), 1));
            actions.addView(
                    makePillButton("Remove", false, true, () -> removeItem(item)),
                    new LinearLayout.LayoutParams(-2, mTheme.dp(38)));
        }
        card.addView(actions, actLp);
        return card;
    }

    private TextView makePillButton(
            String label, boolean primary, boolean destructive, Runnable action) {
        TextView btn = new TextView(mActivity);
        btn.setText(label);
        btn.setGravity(Gravity.CENTER);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        btn.setTypeface(BoneTheme.TYPE_MEDIUM);
        btn.setPadding(mTheme.dp(16), 0, mTheme.dp(16), 0);
        int bg;
        int fg;
        if (primary) {
            bg = BoneAccent.activeChipFill(mActivity, mTheme.dark, mTheme.incognito);
            fg = BoneAccent.activeChipInk(mActivity, mTheme.dark, mTheme.incognito);
        } else {
            bg = mTheme.surfaceBg;
            fg = destructive ? mTheme.destructive : mTheme.ink;
        }
        btn.setTextColor(fg);
        btn.setBackground(BoneSurfaces.rippleRounded(bg, mTheme.ripple, mTheme.dp(12)));
        btn.setOnClickListener(
                v -> {
                    BoneHaptics.tick(v);
                    action.run();
                });
        return btn;
    }

    private LinearLayout buildCompletedGroupCard(List<OfflineItem> items) {
        LinearLayout card = BoneUiKit.groupedCard(mActivity, mTheme);
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) card.addView(BoneUiKit.hairlineDivider(mActivity, mTheme, 66));
            card.addView(buildCompletedRow(items.get(i)), new LinearLayout.LayoutParams(-1, -2));
        }
        return card;
    }

    private View buildCompletedRow(OfflineItem item) {
        LinearLayout row = new LinearLayout(mActivity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(mTheme.dp(14), mTheme.dp(12), mTheme.dp(8), mTheme.dp(12));
        row.setBackground(BoneSurfaces.rippleRow(mTheme.ripple));
        row.setOnClickListener(
                v -> {
                    BoneHaptics.tick(v);
                    openItem(item);
                });
        row.setOnLongClickListener(
                v -> {
                    BoneHaptics.tick(v);
                    showItemMenu(v, item);
                    return true;
                });

        row.addView(makeFileBadge(item, false), new LinearLayout.LayoutParams(mTheme.dp(40), mTheme.dp(40)));

        LinearLayout info = new LinearLayout(mActivity);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(0, -2, 1f);
        infoLp.setMarginStart(mTheme.dp(12));
        infoLp.setMarginEnd(mTheme.dp(4));

        TextView name = new TextView(mActivity);
        name.setText(displayName(item));
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        name.setTypeface(BoneTheme.TYPE_MEDIUM);
        name.setTextColor(mTheme.ink);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        info.addView(name);

        TextView meta = new TextView(mActivity);
        meta.setText(completedMetaLine(item));
        meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        meta.setTextColor(mTheme.subInk);
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(-1, -2);
        mLp.topMargin = mTheme.dp(2);
        info.addView(meta, mLp);
        row.addView(info, infoLp);

        View moreBtn =
                BoneUiKit.iconCircleButton(
                        mActivity,
                        mTheme,
                        BoneIconDrawable.Glyph.DOTS_VERTICAL,
                        mTheme.subInk,
                        Color.TRANSPARENT,
                        36,
                        18,
                        "More options",
                        () -> showItemMenu(row, item));
        row.addView(moreBtn, new LinearLayout.LayoutParams(mTheme.dp(36), mTheme.dp(36)));
        return row;
    }

    private TextView makeFileBadge(OfflineItem item, boolean active) {
        TextView badge = new TextView(mActivity);
        badge.setText(fileTag(item));
        badge.setGravity(Gravity.CENTER);
        badge.setSingleLine(true);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        badge.setTypeface(BoneTheme.TYPE_MEDIUM_BOLD);
        int bg =
                active
                        ? BoneAccent.activeTileFill(mActivity, mTheme.dark, mTheme.incognito)
                        : mTheme.surfaceBg;
        int fg =
                active
                        ? BoneAccent.highlight(mActivity, mTheme.dark, mTheme.incognito)
                        : mTheme.subInk;
        badge.setTextColor(fg);
        badge.setBackground(BoneSurfaces.roundedRect(bg, mTheme.dp(12)));
        return badge;
    }

    private void pauseItem(OfflineItem item) {
        if (mProvider != null && item.id != null) mProvider.pauseDownload(item.id);
    }

    private void cancelItem(OfflineItem item) {
        if (mProvider != null && item.id != null) mProvider.cancelDownload(item.id);
    }

    private void removeItem(OfflineItem item) {
        if (mProvider != null && item.id != null) mProvider.removeItem(item.id);
    }

    private void resumeOrRetry(OfflineItem item) {
        if (mProvider != null && item.id != null && item.isResumable) {
            mProvider.resumeDownload(item.id);
            showNotice("Resuming " + displayName(item));
            return;
        }
        String url = downloadUrl(item);
        if (!TextUtils.isEmpty(url)) {
            redownloadUrl(url, displayName(item));
            if (item.state == OfflineItemState.FAILED || item.state == OfflineItemState.CANCELLED) {
                removeItem(item);
            }
        } else {
            showNotice("Cannot resume — source URL unavailable");
        }
    }

    private void openItem(OfflineItem item) {
        if (mProvider == null || item.id == null) return;
        OpenParams params = new OpenParams(LaunchLocation.DOWNLOAD_HOME);
        params.openInIncognito = mTheme.incognito;
        mProvider.openItem(params, item.id);
    }

    private void showItemMenu(View anchor, OfflineItem item) {
        if (mActiveMenu != null) {
            mActiveMenu.dismiss();
            mActiveMenu = null;
        }
        String url = downloadUrl(item);
        BoneMenu.Builder menu = new BoneMenu.Builder(mActivity).forceDark(mTheme.dark);
        menu.header(displayName(item), null);
        menu.add("Open", BoneMenu.ICON_DOWNLOADS, () -> openItem(item));
        menu.add("Share", BoneMenu.ICON_SHARE, () -> shareItem(item));
        if (!TextUtils.isEmpty(url)) {
            menu.add(
                    "Copy download link",
                    BoneMenu.ICON_COPY,
                    () -> {
                        ClipboardManager cm =
                                (ClipboardManager) mActivity.getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(ClipData.newPlainText("Download URL", url));
                            showNotice("Download link copied");
                        }
                    });
            menu.add("Download again", BoneMenu.ICON_RELOAD, () -> redownloadUrl(url, displayName(item)));
        }
        menu.addDestructive("Delete", BoneMenu.ICON_CLOSE, true, () -> removeItem(item));
        mActiveMenu = menu.show(anchor);
    }

    private void shareItem(OfflineItem item) {
        if (mProvider == null || item.id == null) return;
        mProvider.getShareInfoForItem(
                item.id,
                (id, shareInfo) -> {
                    Uri uri = shareInfo != null ? shareInfo.uri : null;
                    if (uri == null) {
                        String url = downloadUrl(item);
                        if (!TextUtils.isEmpty(url)) {
                            Intent textIntent = new Intent(Intent.ACTION_SEND);
                            textIntent.setType("text/plain");
                            textIntent.putExtra(Intent.EXTRA_TEXT, url);
                            mActivity.startActivity(Intent.createChooser(textIntent, "Share"));
                        }
                        return;
                    }
                    Intent intent = new Intent(Intent.ACTION_SEND);
                    intent.setType(!TextUtils.isEmpty(item.mimeType) ? item.mimeType : "*/*");
                    intent.putExtra(Intent.EXTRA_STREAM, uri);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    mActivity.startActivity(Intent.createChooser(intent, displayName(item)));
                });
    }

    private void redownloadUrl(String url, String label) {
        if (!mActivity.areTabModelsInitialized()) return;
        Tab tab = mActivity.getTabModelSelector().getCurrentTab();
        if (tab != null && !tab.isDestroyed()) {
            tab.loadUrl(new LoadUrlParams(url));
        } else {
            mActivity
                    .getTabCreator(mTheme.incognito)
                    .createNewTab(new LoadUrlParams(url), TabLaunchType.FROM_CHROME_UI, null);
        }
        showNotice("Restarting " + label);
    }

    private void showNotice(String message) {
        if (mActivity.areTabModelsInitialized()) {
            BoneBrowser.showSnackbarFrom(mActivity.getTabModelSelector(), message, null, null);
        }
    }

    private String activeStatusLine(OfflineItem item) {
        String bytes = bytesLabel(item);
        return switch (item.state) {
            case OfflineItemState.IN_PROGRESS -> {
                int pct = progressPercent(item);
                StringBuilder sb = new StringBuilder(bytes);
                if (pct >= 0) sb.append(" · ").append(pct).append("%");
                if (item.timeRemainingMs > 0 && item.timeRemainingMs < 86_400_000L) {
                    sb.append(" · ").append(BoneFormatters.formatRemaining(item.timeRemainingMs));
                }
                yield sb.toString();
            }
            case OfflineItemState.PAUSED -> bytes.isEmpty() ? "Paused" : (bytes + " · Paused");
            case OfflineItemState.PENDING ->
                    bytes.isEmpty()
                            ? "Waiting for network to auto-resume"
                            : (bytes + " · Waiting for network");
            case OfflineItemState.INTERRUPTED ->
                    bytes.isEmpty() ? "Interrupted · Tap Resume" : (bytes + " · Interrupted");
            case OfflineItemState.FAILED ->
                    bytes.isEmpty() ? "Download failed · Tap Retry" : (bytes + " · Failed");
            case OfflineItemState.CANCELLED -> "Cancelled";
            default -> bytes;
        };
    }

    private int statusColor(OfflineItem item) {
        return switch (item.state) {
            case OfflineItemState.IN_PROGRESS ->
                    BoneAccent.highlight(mActivity, mTheme.dark, mTheme.incognito);
            case OfflineItemState.FAILED, OfflineItemState.INTERRUPTED -> mTheme.destructive;
            default -> mTheme.subInk;
        };
    }

    private String completedMetaLine(OfflineItem item) {
        StringBuilder sb = new StringBuilder();
        if (item.totalSizeBytes > 0) {
            sb.append(Formatter.formatShortFileSize(mActivity, item.totalSizeBytes));
        }
        String host = hostOf(item);
        if (!host.isEmpty()) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(host);
        }
        long ts = item.completionTimeMs > 0 ? item.completionTimeMs : item.creationTimeMs;
        if (ts > 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(DateFormat.getTimeFormat(mActivity).format(ts));
        }
        return sb.toString();
    }

    private String bytesLabel(OfflineItem item) {
        long rec = Math.max(0L, item.receivedBytes);
        long tot = item.totalSizeBytes;
        if (tot > 0) {
            return Formatter.formatShortFileSize(mActivity, rec)
                    + " / "
                    + Formatter.formatShortFileSize(mActivity, tot);
        }
        return rec > 0 ? Formatter.formatShortFileSize(mActivity, rec) : "";
    }

    private static float progressFraction(OfflineItem item) {
        if (item.progress != null && !item.progress.isIndeterminate() && item.progress.max != null) {
            long max = item.progress.max;
            if (max > 0) return Math.max(0f, Math.min(1f, item.progress.value / (float) max));
        }
        if (item.totalSizeBytes > 0 && item.receivedBytes >= 0) {
            return Math.max(0f, Math.min(1f, item.receivedBytes / (float) item.totalSizeBytes));
        }
        return -1f;
    }

    private static int progressPercent(OfflineItem item) {
        float frac = progressFraction(item);
        return frac < 0f ? -1 : Math.round(frac * 100f);
    }

    private static String displayName(OfflineItem item) {
        if (!TextUtils.isEmpty(item.title)) return item.title;
        if (!TextUtils.isEmpty(item.filePath)) {
            int slash = item.filePath.lastIndexOf('/');
            if (slash >= 0 && slash + 1 < item.filePath.length()) {
                return item.filePath.substring(slash + 1);
            }
        }
        String host = hostOf(item);
        return host.isEmpty() ? "Download" : host;
    }

    private static String downloadUrl(OfflineItem item) {
        if (item.originalUrl != null && item.originalUrl.isValid()) return item.originalUrl.getSpec();
        if (item.url != null && item.url.isValid()) return item.url.getSpec();
        return "";
    }

    private static String hostOf(OfflineItem item) {
        GURL u = item.originalUrl != null && item.originalUrl.isValid() ? item.originalUrl : item.url;
        return u != null && u.isValid() ? BoneFormatters.stripWww(u.getHost()) : "";
    }

    private static String fileTag(OfflineItem item) {
        String name = displayName(item);
        int dot = name.lastIndexOf('.');
        if (dot > 0 && dot + 1 < name.length() && name.length() - dot <= 5) {
            return name.substring(dot + 1).toUpperCase(Locale.ROOT);
        }
        return switch (item.filter) {
            case OfflineItemFilter.VIDEO -> "VID";
            case OfflineItemFilter.AUDIO -> "AUD";
            case OfflineItemFilter.IMAGE -> "IMG";
            case OfflineItemFilter.DOCUMENT -> "DOC";
            case OfflineItemFilter.PAGE -> "WEB";
            default -> "FILE";
        };
    }

    private static String keyFor(OfflineItem item) {
        return keyFor(item.id);
    }

    private static String keyFor(@Nullable ContentId id) {
        if (id == null) return "";
        return (id.namespace != null ? id.namespace : "") + ":" + (id.id != null ? id.id : "");
    }

    /** Clean rounded progress bar supporting determinate and smooth indeterminate motion. */
    private static final class DownloadProgressBar extends View {
        private final Paint mTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mRect = new RectF();
        private float mFraction = -1f;
        private boolean mIndeterminate;
        private float mPhase;
        private @Nullable ValueAnimator mPulse;

        DownloadProgressBar(Context context) {
            super(context);
        }

        void configure(float fraction, boolean indeterminate, int trackColor, int fillColor) {
            mFraction = fraction;
            mIndeterminate = indeterminate;
            mTrackPaint.setColor(trackColor);
            mFillPaint.setColor(fillColor);
            if (indeterminate) {
                if (mPulse == null) {
                    mPulse = ValueAnimator.ofFloat(0f, 1f);
                    mPulse.setDuration(1200);
                    mPulse.setRepeatCount(ValueAnimator.INFINITE);
                    mPulse.addUpdateListener(
                            a -> {
                                mPhase = (float) a.getAnimatedValue();
                                invalidate();
                            });
                    mPulse.start();
                }
            } else if (mPulse != null) {
                mPulse.cancel();
                mPulse = null;
            }
            invalidate();
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            if (mPulse != null) {
                mPulse.cancel();
                mPulse = null;
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float r = h * 0.5f;
            mRect.set(0f, 0f, w, h);
            canvas.drawRoundRect(mRect, r, r, mTrackPaint);
            if (mIndeterminate) {
                float segW = w * 0.34f;
                float start = -segW + (w + segW) * mPhase;
                mRect.set(Math.max(0f, start), 0f, Math.min(w, start + segW), h);
                if (mRect.width() > 1f) canvas.drawRoundRect(mRect, r, r, mFillPaint);
            } else if (mFraction > 0f) {
                float fillW = Math.max(h, w * mFraction);
                mRect.set(0f, 0f, Math.min(w, fillW), h);
                canvas.drawRoundRect(mRect, r, r, mFillPaint);
            }
        }
    }
}
