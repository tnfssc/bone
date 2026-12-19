// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.chromium.bone.ui.BoneAccent;
import org.chromium.bone.ui.BoneFormatters;
import org.chromium.bone.ui.BoneHaptics;
import org.chromium.bone.ui.BoneIconDrawable.Glyph;
import org.chromium.bone.ui.BoneMenu;
import org.chromium.bone.ui.BoneSheetHost;
import org.chromium.bone.ui.BoneSurfaces;
import org.chromium.bone.ui.BoneTheme;
import org.chromium.bone.ui.BoneUiKit;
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

/** Native Downloads manager page (mounted inside Control Center or standalone via {@link #tryShow}). */
@NullMarked
public final class BoneDownloadsSheet implements BoneSheetHost.Page {
    private static final int FILTER_ALL = 0, FILTER_ACTIVE = 1, FILTER_COMPLETED = 2;
    private static final long RENDER_COALESCE_MS = 160L;
    private static @Nullable BoneSheetHost sStandaloneHost;

    private final ChromeActivity mActivity;
    private final BoneTheme mTheme;
    private final LinearLayout mRoot, mFilterRow, mContent;
    private final TextView mSubtitle;
    private final ScrollView mScroll;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Map<String, OfflineItem> mItems = new LinkedHashMap<>();
    private @Nullable OfflineContentProvider mProvider;
    private int mFilter = FILTER_ALL;
    private boolean mDestroyed, mRenderPending;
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
                            mItems.put(keyFor(item.id), item);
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
                public void onItemUpdated(OfflineItem item, UpdateDelta delta) {
                    String key = keyFor(item.id);
                    if (acceptItem(item)) {
                        OfflineItem prev = mItems.put(key, item);
                        scheduleRender(prev == null || prev.state != item.state);
                    } else if (mItems.remove(key) != null) {
                        scheduleRender(true);
                    }
                }
            };

    public static boolean tryShow(
            @Nullable Activity activity, @Nullable OtrProfileId otrProfileId) {
        if (!(activity instanceof ChromeActivity ca) || ca.isActivityFinishingOrDestroyed()) {
            return false;
        }
        Profile profile = null;
        try {
            Profile regular = ProfileManager.getLastUsedRegularProfile();
            profile =
                    (OtrProfileId.isOffTheRecord(otrProfileId) && otrProfileId != null)
                            ? regular.getOffTheRecordProfile(otrProfileId, false)
                            : regular;
        } catch (Throwable ignored) {
        }
        if (sStandaloneHost != null) sStandaloneHost.dismissImmediate();
        BoneTheme theme = BoneTheme.resolve(ca, profile != null && profile.isOffTheRecord());
        sStandaloneHost =
                BoneSheetHost.showStandalonePage(
                        ca,
                        theme,
                        host ->
                                new BoneDownloadsSheet(
                                        ca, theme, false, () -> host.dismissAnimated(null)));
        return true;
    }

    public static BoneSheetHost.Page createPage(
            ChromeActivity activity, @Nullable Profile profile, Runnable onBack) {
        BoneTheme theme = BoneTheme.resolve(activity, profile != null && profile.isOffTheRecord());
        return new BoneDownloadsSheet(activity, theme, true, onBack);
    }

    private BoneDownloadsSheet(
            ChromeActivity activity, BoneTheme theme, boolean showBackButton, Runnable onBack) {
        mActivity = activity;
        mTheme = theme;

        mRoot = BoneUiKit.col(activity);
        mRoot.setPadding(mTheme.dp(16), mTheme.dp(4), mTheme.dp(16), 0);

        mSubtitle =
                BoneUiKit.text(
                        activity,
                        "Interrupted downloads resume automatically",
                        12.5f,
                        mTheme.subInk,
                        BoneTheme.TYPE_REGULAR);
        LinearLayout.LayoutParams subLp = BoneUiKit.lp(-2, -2);
        subLp.topMargin = mTheme.dp(2);
        mSubtitle.setLayoutParams(subLp);

        View closeBtn =
                showBackButton
                        ? null
                        : BoneUiKit.iconCircleButton(
                                activity, mTheme, Glyph.CLOSE, mTheme.ink, mTheme.surfaceBg,
                                36, 16, "Close", onBack);
        LinearLayout header =
                BoneUiKit.sheetHeader(
                        activity,
                        mTheme,
                        "Downloads",
                        mSubtitle,
                        showBackButton ? Glyph.BACK_CHEVRON : null,
                        "Back",
                        onBack,
                        closeBtn);
        header.setPadding(0, mTheme.dp(4), 0, mTheme.dp(10));
        mRoot.addView(header, BoneUiKit.lp(-1, -2));

        mFilterRow = BoneUiKit.row(activity, Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams frLp = BoneUiKit.lp(-1, -2);
        frLp.bottomMargin = mTheme.dp(10);
        mRoot.addView(mFilterRow, frLp);

        mScroll = new ScrollView(activity);
        mScroll.setVerticalScrollBarEnabled(false);
        mScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        mContent = BoneUiKit.col(activity);
        mContent.setPadding(0, mTheme.dp(4), 0, mTheme.dp(24));
        mScroll.addView(mContent, new FrameLayout.LayoutParams(-1, -2));
        mRoot.addView(mScroll, BoneUiKit.lpWeight(-1, 0, 1f));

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
                                if (acceptItem(item)) mItems.put(keyFor(item.id), item);
                            }
                        }
                        renderList();
                    });
        } catch (Throwable ignored) {
            renderList();
        }
    }

    private boolean acceptItem(@Nullable OfflineItem item) {
        if (item == null || item.id == null || item.isTransient || item.isSuggested
                || item.externallyRemoved || (item.isOffTheRecord && !mTheme.incognito)) {
            return false;
        }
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
        addFilterChip(activeCount > 0 ? "Active · " + activeCount : "Active", FILTER_ACTIVE);
        addFilterChip("Completed", FILTER_COMPLETED);
    }

    private void addFilterChip(String label, int filter) {
        boolean sel = mFilter == filter;
        int bg =
                sel
                        ? BoneAccent.activeChipFill(mActivity, mTheme.dark, mTheme.incognito)
                        : mTheme.surfaceBg;
        int fg =
                sel
                        ? BoneAccent.activeChipInk(mActivity, mTheme.dark, mTheme.incognito)
                        : mTheme.ink;
        TextView chip =
                BoneUiKit.text(
                        mActivity,
                        label,
                        13f,
                        fg,
                        sel ? BoneTheme.TYPE_MEDIUM_BOLD : BoneTheme.TYPE_REGULAR);
        chip.setPadding(mTheme.dp(14), mTheme.dp(7), mTheme.dp(14), mTheme.dp(7));
        chip.setBackground(BoneSurfaces.rippleRounded(bg, mTheme.ripple, mTheme.dp(100)));
        BoneUiKit.onClickHaptic(
                chip,
                () -> {
                    if (mFilter == filter) return;
                    mFilter = filter;
                    renderList();
                });
        LinearLayout.LayoutParams lp = BoneUiKit.lp(-2, -2);
        lp.setMarginEnd(mTheme.dp(8));
        mFilterRow.addView(chip, lp);
    }

    private void renderList() {
        if (mDestroyed) return;
        List<OfflineItem> active = new ArrayList<>(), completed = new ArrayList<>();
        long totalBytes = 0L;
        for (OfflineItem item : mItems.values()) {
            if (item.state == OfflineItemState.COMPLETE) {
                completed.add(item);
                if (item.totalSizeBytes > 0) totalBytes += item.totalSizeBytes;
            } else {
                active.add(item);
            }
        }
        Collections.sort(active, (a, b) -> Long.compare(b.creationTimeMs, a.creationTimeMs));
        Collections.sort(completed, (a, b) -> Long.compare(itemTime(b), itemTime(a)));

        rebuildFilterChips(active.size());
        updateSubtitle(active.size(), completed.size(), totalBytes);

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
                            Glyph.DOWNLOADS,
                            title,
                            "Files you download appear here. Paused or interrupted downloads resume right where they left off."),
                    BoneUiKit.lp(-1, -2));
            return;
        }

        if (showActive) {
            mContent.addView(
                    BoneUiKit.sectionHeader(
                            mActivity,
                            mTheme,
                            active.size() == 1 ? "Active Download" : "Active Downloads"));
            for (OfflineItem item : active) {
                LinearLayout.LayoutParams lp = BoneUiKit.lp(-1, -2);
                lp.bottomMargin = mTheme.dp(10);
                mContent.addView(buildActiveCard(item), lp);
            }
        }

        if (showCompleted) {
            long now = System.currentTimeMillis();
            Map<String, List<OfflineItem>> groups = new LinkedHashMap<>();
            for (OfflineItem item : completed) {
                long ts = itemTime(item);
                String bucket = ts > 0 ? BoneFormatters.dateBucket(ts, now, false) : "Earlier";
                groups.computeIfAbsent(bucket, k -> new ArrayList<>()).add(item);
            }
            for (var entry : groups.entrySet()) {
                mContent.addView(BoneUiKit.sectionHeader(mActivity, mTheme, entry.getKey()));
                LinearLayout card = BoneUiKit.groupedCard(mActivity, mTheme);
                List<OfflineItem> list = entry.getValue();
                for (int i = 0; i < list.size(); i++) {
                    if (i > 0) card.addView(BoneUiKit.hairlineDivider(mActivity, mTheme, 66));
                    card.addView(buildCompletedRow(list.get(i)), BoneUiKit.lp(-1, -2));
                }
                LinearLayout.LayoutParams lp = BoneUiKit.lp(-1, -2);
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
                sb.append(" (").append(Formatter.formatShortFileSize(mActivity, totalBytes)).append(")");
            }
        }
        mSubtitle.setText(sb.toString());
    }

    private View buildActiveCard(OfflineItem item) {
        LinearLayout card = BoneUiKit.groupedCard(mActivity, mTheme);
        card.setPadding(mTheme.dp(16), mTheme.dp(14), mTheme.dp(16), mTheme.dp(14));

        LinearLayout top = BoneUiKit.row(mActivity, Gravity.CENTER_VERTICAL);
        top.addView(makeFileBadge(item, true), BoneUiKit.lp(mTheme.dp(42), mTheme.dp(42)));

        LinearLayout info = BoneUiKit.col(mActivity);
        LinearLayout.LayoutParams infoLp = BoneUiKit.lpWeight(0, -2, 1f);
        infoLp.setMarginStart(mTheme.dp(12));

        TextView name =
                BoneUiKit.text(mActivity, displayName(item), 15f, mTheme.ink, BoneTheme.TYPE_MEDIUM_BOLD);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        info.addView(name);

        TextView status =
                BoneUiKit.singleLineText(
                        mActivity, activeStatusLine(item), 12.5f, statusColor(item), BoneTheme.TYPE_REGULAR);
        LinearLayout.LayoutParams stLp = BoneUiKit.lp(-1, -2);
        stLp.topMargin = mTheme.dp(3);
        info.addView(status, stLp);
        top.addView(info, infoLp);
        card.addView(top, BoneUiKit.lp(-1, -2));

        if (item.state != OfflineItemState.CANCELLED) {
            DownloadProgressBar bar = new DownloadProgressBar(mActivity);
            float frac = progressFraction(item);
            int accent =
                    (item.state == OfflineItemState.FAILED || item.state == OfflineItemState.INTERRUPTED)
                            ? mTheme.destructive
                            : BoneAccent.highlight(mActivity, mTheme.dark, mTheme.incognito);
            bar.configure(frac, item.state == OfflineItemState.IN_PROGRESS && frac < 0f, mTheme.hairline, accent);
            LinearLayout.LayoutParams barLp = BoneUiKit.lp(-1, mTheme.dp(6));
            barLp.topMargin = mTheme.dp(12);
            card.addView(bar, barLp);
        }

        LinearLayout actions = BoneUiKit.row(mActivity, Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams actLp = BoneUiKit.lp(-1, -2);
        actLp.topMargin = mTheme.dp(12);
        if (item.state == OfflineItemState.IN_PROGRESS) {
            addActionPair(actions, "Pause", false, () -> {
                if (mProvider != null && item.id != null) mProvider.pauseDownload(item.id);
            }, "Cancel", () -> {
                if (mProvider != null && item.id != null) mProvider.cancelDownload(item.id);
            });
        } else if (item.state == OfflineItemState.PAUSED
                || item.state == OfflineItemState.PENDING
                || (item.state == OfflineItemState.INTERRUPTED && item.isResumable)) {
            addActionPair(actions, "Resume", true, () -> resumeOrRetry(item), "Cancel", () -> {
                if (mProvider != null && item.id != null) mProvider.cancelDownload(item.id);
            });
        } else {
            addActionPair(actions, "Retry Download", true, () -> resumeOrRetry(item), "Remove", () -> removeItem(item));
        }
        card.addView(actions, actLp);
        return card;
    }

    private void addActionPair(
            LinearLayout row, String primaryLbl, boolean accent, Runnable primaryAct,
            String secondaryLbl, Runnable secondaryAct) {
        row.addView(makePillButton(primaryLbl, accent, false, primaryAct), BoneUiKit.lpWeight(0, mTheme.dp(38), 1f));
        row.addView(new View(mActivity), BoneUiKit.lp(mTheme.dp(8), 1));
        row.addView(makePillButton(secondaryLbl, false, true, secondaryAct), BoneUiKit.lp(-2, mTheme.dp(38)));
    }

    private TextView makePillButton(
            String label, boolean primary, boolean destructive, Runnable action) {
        int bg =
                primary
                        ? BoneAccent.activeChipFill(mActivity, mTheme.dark, mTheme.incognito)
                        : mTheme.surfaceBg;
        int fg =
                primary
                        ? BoneAccent.activeChipInk(mActivity, mTheme.dark, mTheme.incognito)
                        : (destructive ? mTheme.destructive : mTheme.ink);
        TextView btn = BoneUiKit.text(mActivity, label, 13.5f, fg, BoneTheme.TYPE_MEDIUM);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(mTheme.dp(16), 0, mTheme.dp(16), 0);
        btn.setBackground(BoneSurfaces.rippleRounded(bg, mTheme.ripple, mTheme.dp(12)));
        BoneUiKit.onClickHaptic(btn, action);
        return btn;
    }

    private View buildCompletedRow(OfflineItem item) {
        LinearLayout row = BoneUiKit.row(mActivity, Gravity.CENTER_VERTICAL);
        row.setPadding(mTheme.dp(14), mTheme.dp(12), mTheme.dp(8), mTheme.dp(12));
        row.setBackground(BoneSurfaces.rippleRow(mTheme.ripple));
        BoneUiKit.onClickHaptic(row, () -> openItem(item));
        row.setOnLongClickListener(
                v -> {
                    BoneHaptics.tick(v);
                    showItemMenu(v, item);
                    return true;
                });

        row.addView(makeFileBadge(item, false), BoneUiKit.lp(mTheme.dp(40), mTheme.dp(40)));

        LinearLayout info = BoneUiKit.col(mActivity);
        LinearLayout.LayoutParams infoLp = BoneUiKit.lpWeight(0, -2, 1f);
        infoLp.setMarginStart(mTheme.dp(12));
        infoLp.setMarginEnd(mTheme.dp(4));

        TextView name =
                BoneUiKit.text(mActivity, displayName(item), 14.5f, mTheme.ink, BoneTheme.TYPE_MEDIUM);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        info.addView(name);

        TextView meta =
                BoneUiKit.singleLineText(
                        mActivity, completedMetaLine(item), 12f, mTheme.subInk, BoneTheme.TYPE_REGULAR);
        LinearLayout.LayoutParams mLp = BoneUiKit.lp(-1, -2);
        mLp.topMargin = mTheme.dp(2);
        info.addView(meta, mLp);
        row.addView(info, infoLp);
        row.addView(
                BoneUiKit.moreButton(mActivity, mTheme, "More options", () -> showItemMenu(row, item)),
                BoneUiKit.lp(mTheme.dp(36), mTheme.dp(36)));
        return row;
    }

    private TextView makeFileBadge(OfflineItem item, boolean active) {
        int bg =
                active
                        ? BoneAccent.activeTileFill(mActivity, mTheme.dark, mTheme.incognito)
                        : mTheme.surfaceBg;
        int fg =
                active
                        ? BoneAccent.highlight(mActivity, mTheme.dark, mTheme.incognito)
                        : mTheme.subInk;
        TextView badge = BoneUiKit.singleLineText(mActivity, fileTag(item), 10.5f, fg, BoneTheme.TYPE_MEDIUM_BOLD);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(BoneSurfaces.roundedRect(bg, mTheme.dp(12)));
        return badge;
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
        if (mActiveMenu != null) mActiveMenu.dismiss();
        String url = downloadUrl(item);
        BoneMenu.Builder menu =
                new BoneMenu.Builder(mActivity)
                        .forceDark(mTheme.dark)
                        .header(displayName(item), null)
                        .add("Open", Glyph.DOWNLOADS, () -> openItem(item))
                        .add("Share", Glyph.SHARE, () -> shareItem(item));
        if (!TextUtils.isEmpty(url)) {
            menu.add(
                            "Copy download link",
                            Glyph.COPY,
                            () -> {
                                BoneUiKit.copyToClipboard(mActivity, "Download URL", url);
                                showNotice("Download link copied");
                            })
                    .add("Download again", Glyph.RELOAD, () -> redownloadUrl(url, displayName(item)));
        }
        mActiveMenu = menu.addDestructive("Delete", Glyph.CLOSE, true, () -> removeItem(item)).show(anchor);
    }

    private void shareItem(OfflineItem item) {
        if (mProvider == null || item.id == null) return;
        mProvider.getShareInfoForItem(
                item.id,
                (id, info) -> {
                    Uri uri = info != null ? info.uri : null;
                    if (uri == null) {
                        String url = downloadUrl(item);
                        if (!TextUtils.isEmpty(url)) {
                            Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(Intent.EXTRA_TEXT, url);
                            mActivity.startActivity(Intent.createChooser(i, "Share"));
                        }
                        return;
                    }
                    Intent i =
                            new Intent(Intent.ACTION_SEND)
                                    .setType(!TextUtils.isEmpty(item.mimeType) ? item.mimeType : "*/*")
                                    .putExtra(Intent.EXTRA_STREAM, uri)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    mActivity.startActivity(Intent.createChooser(i, displayName(item)));
                });
    }

    private void redownloadUrl(String url, String label) {
        if (!mActivity.areTabModelsInitialized()) return;
        Tab tab = mActivity.getTabModelSelector().getCurrentTab();
        if (tab != null && !tab.isDestroyed()) tab.loadUrl(new LoadUrlParams(url));
        else mActivity.getTabCreator(mTheme.incognito)
                .createNewTab(new LoadUrlParams(url), TabLaunchType.FROM_CHROME_UI, null);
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
                float frac = progressFraction(item);
                StringBuilder sb = new StringBuilder(bytes);
                if (frac >= 0f) sb.append(" · ").append(Math.round(frac * 100f)).append("%");
                if (item.timeRemainingMs > 0 && item.timeRemainingMs < 86_400_000L) {
                    sb.append(" · ").append(BoneFormatters.formatRemaining(item.timeRemainingMs));
                }
                yield sb.toString();
            }
            case OfflineItemState.PAUSED -> bytes.isEmpty() ? "Paused" : bytes + " · Paused";
            case OfflineItemState.PENDING ->
                    bytes.isEmpty() ? "Waiting for network to auto-resume" : bytes + " · Waiting for network";
            case OfflineItemState.INTERRUPTED ->
                    bytes.isEmpty() ? "Interrupted · Tap Resume" : bytes + " · Interrupted";
            case OfflineItemState.FAILED ->
                    bytes.isEmpty() ? "Download failed · Tap Retry" : bytes + " · Failed";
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
        if (item.totalSizeBytes > 0) sb.append(Formatter.formatShortFileSize(mActivity, item.totalSizeBytes));
        String host = hostOf(item);
        if (!host.isEmpty()) sb.append(sb.length() > 0 ? " · " : "").append(host);
        long ts = itemTime(item);
        if (ts > 0) sb.append(sb.length() > 0 ? " · " : "").append(DateFormat.getTimeFormat(mActivity).format(ts));
        return sb.toString();
    }

    private String bytesLabel(OfflineItem item) {
        long rec = Math.max(0L, item.receivedBytes);
        if (item.totalSizeBytes > 0) {
            return Formatter.formatShortFileSize(mActivity, rec)
                    + " / "
                    + Formatter.formatShortFileSize(mActivity, item.totalSizeBytes);
        }
        return rec > 0 ? Formatter.formatShortFileSize(mActivity, rec) : "";
    }

    private static float progressFraction(OfflineItem item) {
        if (item.progress != null && !item.progress.isIndeterminate() && item.progress.max != null
                && item.progress.max > 0) {
            return Math.max(0f, Math.min(1f, item.progress.value / (float) item.progress.max));
        }
        if (item.totalSizeBytes > 0 && item.receivedBytes >= 0) {
            return Math.max(0f, Math.min(1f, item.receivedBytes / (float) item.totalSizeBytes));
        }
        return -1f;
    }

    private static long itemTime(OfflineItem item) {
        return item.completionTimeMs > 0 ? item.completionTimeMs : item.creationTimeMs;
    }

    private static String displayName(OfflineItem item) {
        if (!TextUtils.isEmpty(item.title)) return item.title;
        if (!TextUtils.isEmpty(item.filePath)) {
            int slash = item.filePath.lastIndexOf('/');
            if (slash >= 0 && slash + 1 < item.filePath.length()) return item.filePath.substring(slash + 1);
        }
        String host = hostOf(item);
        return host.isEmpty() ? "Download" : host;
    }

    private static String downloadUrl(OfflineItem item) {
        if (item.originalUrl != null && item.originalUrl.isValid()) return item.originalUrl.getSpec();
        return (item.url != null && item.url.isValid()) ? item.url.getSpec() : "";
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

    private static String keyFor(@Nullable ContentId id) {
        return id == null
                ? ""
                : (id.namespace != null ? id.namespace : "") + ":" + (id.id != null ? id.id : "");
    }

    private static final class DownloadProgressBar extends View {
        private final Paint mTrack = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mRect = new RectF();
        private float mFraction = -1f, mPhase;
        private boolean mIndeterminate;
        private @Nullable ValueAnimator mPulse;

        DownloadProgressBar(Context context) {
            super(context);
        }

        void configure(float fraction, boolean indeterminate, int trackColor, int fillColor) {
            mFraction = fraction;
            mIndeterminate = indeterminate;
            mTrack.setColor(trackColor);
            mFill.setColor(fillColor);
            if (indeterminate && mPulse == null) {
                mPulse = ValueAnimator.ofFloat(0f, 1f);
                mPulse.setDuration(1200);
                mPulse.setRepeatCount(ValueAnimator.INFINITE);
                mPulse.addUpdateListener(
                        a -> {
                            mPhase = (float) a.getAnimatedValue();
                            invalidate();
                        });
                mPulse.start();
            } else if (!indeterminate && mPulse != null) {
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
            float w = getWidth(), h = getHeight(), r = h * 0.5f;
            mRect.set(0f, 0f, w, h);
            canvas.drawRoundRect(mRect, r, r, mTrack);
            if (mIndeterminate) {
                float segW = w * 0.34f, start = -segW + (w + segW) * mPhase;
                mRect.set(Math.max(0f, start), 0f, Math.min(w, start + segW), h);
                if (mRect.width() > 1f) canvas.drawRoundRect(mRect, r, r, mFill);
            } else if (mFraction > 0f) {
                mRect.set(0f, 0f, Math.min(w, Math.max(h, w * mFraction)), h);
                canvas.drawRoundRect(mRect, r, r, mFill);
            }
        }
    }
}
