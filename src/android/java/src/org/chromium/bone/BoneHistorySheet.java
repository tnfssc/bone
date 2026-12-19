// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.chromium.bone.ui.BoneBitmapContrast;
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
import org.chromium.chrome.browser.history.BrowsingHistoryBridge;
import org.chromium.chrome.browser.history.HistoryItem;
import org.chromium.chrome.browser.history.HistoryProvider;
import org.chromium.chrome.browser.profiles.Profile;
import org.chromium.chrome.browser.profiles.ProfileManager;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.chrome.browser.tab.TabLaunchType;
import org.chromium.components.favicon.LargeIconBridge;
import org.chromium.content_public.browser.LoadUrlParams;
import org.chromium.url.GURL;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Bone's native History manager — built as a pure {@link SheetPage} backed by {@link
 * BrowsingHistoryBridge} and {@link LargeIconBridge}. Mounted in-place inside {@link
 * BoneControlCenter}'s {@link org.chromium.bone.ui.BonePageStack} or standalone inside {@link
 * BoneSheetHost} via {@link #tryShow}.
 */
@NullMarked
public final class BoneHistorySheet implements SheetPage {
    private static final long SEARCH_DEBOUNCE_MS = 180L;

    private static @Nullable BoneSheetHost sStandaloneHost;

    private final ChromeActivity mActivity;
    private final BoneTheme mTheme;
    private final Runnable mOnBack;
    private final Consumer<Runnable> mDismissAndRun;

    private final LinearLayout mRoot;
    private final TextView mSubtitle;
    private final EditText mSearchInput;
    private final View mSearchClear;
    private final ScrollView mScroll;
    private final LinearLayout mContent;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final BrowsingHistoryBridge mBridge;
    private final LargeIconBridge mIconBridge;
    private final List<HistoryItem> mItems = new ArrayList<>();
    private final Map<String, Bitmap> mFaviconCache = new HashMap<>();

    private String mQuery = "";
    private boolean mHasMore;
    private boolean mLoading = true;
    private boolean mLoadingMore;
    private boolean mDestroyed;
    private @Nullable BoneMenu mActiveMenu;

    private final Runnable mDebouncedQuery = this::runDebouncedQuery;

    private final HistoryProvider.BrowsingHistoryObserver mObserver =
            new HistoryProvider.BrowsingHistoryObserver() {
                @Override
                public void onQueryHistoryComplete(
                        List<HistoryItem> items, boolean hasMorePotentialMatches) {
                    if (mDestroyed) return;
                    if (!mLoadingMore) mItems.clear();
                    mLoading = false;
                    mLoadingMore = false;
                    mHasMore = hasMorePotentialMatches;
                    if (items != null) mItems.addAll(items);
                    renderList();
                }

                @Override
                public void onHistoryDeleted() {
                    if (mDestroyed) return;
                    mItems.clear();
                    mLoading = true;
                    mLoadingMore = false;
                    mBridge.queryHistory(mQuery);
                }

                @Override
                public void hasOtherFormsOfBrowsingData(boolean hasOtherForms) {}

                @Override
                public void onQueryAppsComplete(List<String> items) {}
            };

    /** Upstream hook called from {@code HistoryManagerUtils.showHistoryManager}. */
    public static boolean tryShow(@Nullable Activity activity, @Nullable Profile profile) {
        if (!(activity instanceof ChromeActivity chromeActivity)) return false;
        if (chromeActivity.isFinishing() || chromeActivity.isDestroyed()) return false;
        show(chromeActivity, profile);
        return true;
    }

    static void show(ChromeActivity activity, @Nullable Profile profile) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        Profile original = resolveOriginalProfile(activity, profile);
        if (original == null) return;
        if (sStandaloneHost != null) {
            sStandaloneHost.dismissImmediate();
            sStandaloneHost = null;
        }
        boolean incognito = isIncognito(activity, profile);
        BoneTheme theme = BoneTheme.resolve(activity, incognito);
        BoneSheetHost[] holder = new BoneSheetHost[1];
        BoneHistorySheet[] pageHolder = new BoneHistorySheet[1];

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
                            public void onBeforeDismiss() {
                                if (pageHolder[0] != null) pageHolder[0].hideKeyboard();
                            }

                            @Override
                            public void onDismissed() {
                                if (pageHolder[0] != null) pageHolder[0].destroy();
                                if (sStandaloneHost == holder[0]) sStandaloneHost = null;
                            }
                        });
        holder[0] = host;
        BoneHistorySheet page =
                new BoneHistorySheet(
                        activity,
                        original,
                        theme,
                        /* showBackButton= */ false,
                        () -> host.dismissAnimated(null),
                        host::dismissAnimated);
        pageHolder[0] = page;
        int maxH = Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.84f);
        host.sheetContainer().addView(page.view(), new LinearLayout.LayoutParams(-1, maxH));
        sStandaloneHost = host;
        host.show();
    }

    static @Nullable SheetPage createPage(
            ChromeActivity activity,
            @Nullable Profile profile,
            Runnable onBack,
            Consumer<Runnable> dismissAndRun) {
        if (activity.isFinishing() || activity.isDestroyed()) return null;
        Profile original = resolveOriginalProfile(activity, profile);
        if (original == null) return null;
        BoneTheme theme = BoneTheme.resolve(activity, isIncognito(activity, profile));
        return new BoneHistorySheet(
                activity, original, theme, /* showBackButton= */ true, onBack, dismissAndRun);
    }

    private BoneHistorySheet(
            ChromeActivity activity,
            Profile originalProfile,
            BoneTheme theme,
            boolean showBackButton,
            Runnable onBack,
            Consumer<Runnable> dismissAndRun) {
        mActivity = activity;
        mTheme = theme;
        mOnBack = onBack;
        mDismissAndRun = dismissAndRun;

        mRoot = new LinearLayout(activity);
        mRoot.setOrientation(LinearLayout.VERTICAL);
        mRoot.setPadding(mTheme.dp(16), mTheme.dp(4), mTheme.dp(16), 0);

        // Header row: leading Back (when embedded) or trailing Close (when standalone).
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
        title.setText("History");
        title.setTextColor(mTheme.ink);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        title.setTypeface(BoneTheme.TYPE_MEDIUM_BOLD);
        titleCol.addView(title);

        mSubtitle = new TextView(activity);
        mSubtitle.setText("Loading…");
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

        // Search input pill.
        LinearLayout searchBox = new LinearLayout(activity);
        searchBox.setOrientation(LinearLayout.HORIZONTAL);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setPadding(mTheme.dp(12), 0, mTheme.dp(8), 0);
        searchBox.setBackground(
                BoneSurfaces.roundedRect(
                        mTheme.cardBg,
                        mTheme.surfaceBorder,
                        mTheme.hairlinePx(),
                        mTheme.dp(BoneTheme.CONTROL_RADIUS_DP)));

        ImageView searchIcon = new ImageView(activity);
        searchIcon.setImageDrawable(
                new BoneIconDrawable(mTheme.dp, BoneIconDrawable.Glyph.FIND, 18f, 1.7f)
                        .setColor(mTheme.subInk));
        LinearLayout.LayoutParams siLp =
                new LinearLayout.LayoutParams(mTheme.dp(18), mTheme.dp(18));
        siLp.setMarginEnd(mTheme.dp(10));
        searchBox.addView(searchIcon, siLp);

        mSearchInput = new EditText(activity);
        mSearchInput.setHint("Search history");
        mSearchInput.setHintTextColor(mTheme.subInk);
        mSearchInput.setTextColor(mTheme.ink);
        mSearchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        mSearchInput.setTypeface(BoneTheme.TYPE_REGULAR);
        mSearchInput.setSingleLine(true);
        mSearchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        mSearchInput.setBackground(null);
        mSearchInput.setPadding(0, mTheme.dp(10), 0, mTheme.dp(10));
        mSearchInput.addTextChangedListener(
                new TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

                    @Override
                    public void onTextChanged(CharSequence s, int a, int b, int c) {}

                    @Override
                    public void afterTextChanged(Editable s) {
                        String next = s != null ? s.toString().trim() : "";
                        mSearchClear.setVisibility(next.isEmpty() ? View.GONE : View.VISIBLE);
                        if (!next.equals(mQuery)) {
                            mQuery = next;
                            mHandler.removeCallbacks(mDebouncedQuery);
                            mHandler.postDelayed(mDebouncedQuery, SEARCH_DEBOUNCE_MS);
                        }
                    }
                });
        searchBox.addView(mSearchInput, new LinearLayout.LayoutParams(0, -2, 1f));

        mSearchClear =
                BoneUiKit.iconCircleButton(
                        activity,
                        mTheme,
                        BoneIconDrawable.Glyph.CLOSE,
                        mTheme.subInk,
                        Color.TRANSPARENT,
                        32,
                        14,
                        "Clear search",
                        () -> mSearchInput.setText(""));
        mSearchClear.setVisibility(View.GONE);
        searchBox.addView(mSearchClear, new LinearLayout.LayoutParams(mTheme.dp(32), mTheme.dp(32)));

        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(-1, mTheme.dp(44));
        sbLp.bottomMargin = mTheme.dp(10);
        mRoot.addView(searchBox, sbLp);

        // Scrollable history list.
        mScroll = new ScrollView(activity);
        mScroll.setVerticalScrollBarEnabled(false);
        mScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        mContent = new LinearLayout(activity);
        mContent.setOrientation(LinearLayout.VERTICAL);
        mContent.setPadding(0, mTheme.dp(2), 0, mTheme.dp(24));
        mScroll.addView(mContent, new FrameLayout.LayoutParams(-1, -2));
        mRoot.addView(mScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        mBridge = new BrowsingHistoryBridge(originalProfile);
        mBridge.setObserver(mObserver);
        mIconBridge = new LargeIconBridge(originalProfile);
        renderList();
        mBridge.queryHistory("");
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
        mContent.setPadding(0, mTheme.dp(2), 0, bottomPx);
    }

    @Override
    public void hideKeyboard() {
        InputMethodManager imm =
                (InputMethodManager) mActivity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(mSearchInput.getWindowToken(), 0);
        }
        mSearchInput.clearFocus();
    }

    @Override
    public void destroy() {
        mDestroyed = true;
        hideKeyboard();
        mHandler.removeCallbacks(mDebouncedQuery);
        if (mActiveMenu != null) {
            mActiveMenu.dismiss();
            mActiveMenu = null;
        }
        try {
            mBridge.destroy();
        } catch (Throwable ignored) {
        }
        try {
            mIconBridge.destroy();
        } catch (Throwable ignored) {
        }
        mFaviconCache.clear();
    }

    private void runDebouncedQuery() {
        if (mDestroyed) return;
        mItems.clear();
        mLoading = true;
        mLoadingMore = false;
        mHasMore = false;
        renderList();
        mBridge.queryHistory(mQuery);
    }

    private void renderList() {
        if (mDestroyed) return;
        mContent.removeAllViews();
        if (mLoading && mItems.isEmpty()) {
            mSubtitle.setText("Loading…");
            return;
        }
        if (mItems.isEmpty()) {
            mSubtitle.setText(mQuery.isEmpty() ? "No visits yet" : "No matches");
            mContent.addView(
                    BoneUiKit.emptyState(
                            mActivity,
                            mTheme,
                            BoneIconDrawable.Glyph.HISTORY,
                            mQuery.isEmpty() ? "No history yet" : "No results for \"" + mQuery + "\"",
                            mQuery.isEmpty()
                                    ? "Pages you visit appear here."
                                    : "Try a different keyword or domain."),
                    new LinearLayout.LayoutParams(-1, -2));
            return;
        }

        String countText =
                mItems.size() + (mHasMore ? "+" : "") + (mItems.size() == 1 ? " visit" : " visits");
        mSubtitle.setText(mQuery.isEmpty() ? countText : countText + " · \"" + mQuery + "\"");

        Map<String, List<HistoryItem>> grouped = new LinkedHashMap<>();
        long now = System.currentTimeMillis();
        for (HistoryItem item : mItems) {
            String bucket =
                    BoneFormatters.dateBucket(item.getTimestamp(), now, /* includeThisWeek= */ true);
            grouped.computeIfAbsent(bucket, k -> new ArrayList<>()).add(item);
        }

        boolean first = true;
        for (Map.Entry<String, List<HistoryItem>> entry : grouped.entrySet()) {
            TextView hdr = BoneUiKit.sectionHeader(mActivity, mTheme, entry.getKey());
            if (first) hdr.setPadding(mTheme.dp(4), mTheme.dp(4), mTheme.dp(4), mTheme.dp(6));
            first = false;
            mContent.addView(hdr, new LinearLayout.LayoutParams(-1, -2));
            mContent.addView(buildGroupCard(entry.getValue()), new LinearLayout.LayoutParams(-1, -2));
        }

        if (mHasMore) {
            TextView more = new TextView(mActivity);
            more.setText(mLoadingMore ? "Loading more…" : "Load older visits");
            more.setTextColor(BoneAccent.highlight(mActivity, mTheme.dark, mTheme.incognito));
            more.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            more.setTypeface(BoneTheme.TYPE_MEDIUM);
            more.setGravity(Gravity.CENTER);
            more.setPadding(mTheme.dp(16), mTheme.dp(12), mTheme.dp(16), mTheme.dp(12));
            more.setBackground(
                    BoneSurfaces.rippleRounded(
                            mTheme.cardBg, mTheme.ripple, mTheme.dp(BoneTheme.CONTROL_RADIUS_DP)));
            more.setOnClickListener(
                    v -> {
                        if (mLoadingMore || !mHasMore) return;
                        BoneHaptics.tick(v);
                        mLoadingMore = true;
                        renderList();
                        mBridge.queryHistoryContinuation();
                    });
            LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(-1, -2);
            mLp.topMargin = mTheme.dp(14);
            mContent.addView(more, mLp);
        }
    }

    private LinearLayout buildGroupCard(List<HistoryItem> items) {
        LinearLayout group = BoneUiKit.groupedCard(mActivity, mTheme);
        for (int i = 0; i < items.size(); i++) {
            group.addView(buildHistoryRow(items.get(i)));
            if (i < items.size() - 1) {
                group.addView(BoneUiKit.hairlineDivider(mActivity, mTheme, 64));
            }
        }
        return group;
    }

    private View buildHistoryRow(HistoryItem item) {
        LinearLayout row = new LinearLayout(mActivity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(mTheme.dp(14), mTheme.dp(11), mTheme.dp(8), mTheme.dp(11));
        row.setBackground(BoneSurfaces.rippleRow(mTheme.ripple));
        row.setClickable(true);
        row.setOnClickListener(
                v -> {
                    BoneHaptics.tick(v);
                    openUrl(item.getUrl().getSpec(), false, mTheme.incognito);
                });
        row.setOnLongClickListener(
                v -> {
                    BoneHaptics.tick(v);
                    showItemMenu(v, item);
                    return true;
                });

        FrameLayout badge = buildSiteBadge(item);
        LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(mTheme.dp(36), mTheme.dp(36));
        ibLp.setMarginEnd(mTheme.dp(12));
        row.addView(badge, ibLp);

        LinearLayout meta = new LinearLayout(mActivity);
        meta.setOrientation(LinearLayout.VERTICAL);

        String host = cleanHost(item.getUrl(), item.getDomain());
        String displayTitle = TextUtils.isEmpty(item.getTitle()) ? host : item.getTitle();

        TextView titleView = new TextView(mActivity);
        titleView.setText(displayTitle);
        titleView.setTextColor(mTheme.ink);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        titleView.setTypeface(BoneTheme.TYPE_MEDIUM);
        titleView.setMaxLines(1);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        meta.addView(titleView);

        String timeStr =
                item.getTimestamp() > 0
                        ? DateFormat.getTimeFormat(mActivity).format(item.getTimestamp())
                        : "";
        TextView subView = new TextView(mActivity);
        subView.setText(timeStr.isEmpty() ? host : host + " · " + timeStr);
        subView.setTextColor(mTheme.subInk);
        subView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        subView.setMaxLines(1);
        subView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(-1, -2);
        svLp.topMargin = mTheme.dp(2);
        meta.addView(subView, svLp);
        row.addView(meta, new LinearLayout.LayoutParams(0, -2, 1f));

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

    private FrameLayout buildSiteBadge(HistoryItem item) {
        FrameLayout box = new FrameLayout(mActivity);
        box.setBackground(BoneSurfaces.roundedRect(mTheme.surfaceBg, mTheme.dp(10)));

        String host = cleanHost(item.getUrl(), item.getDomain());
        String letter = host.isEmpty() ? "•" : host.substring(0, 1).toUpperCase(Locale.ROOT);
        TextView mono = new TextView(mActivity);
        mono.setText(letter);
        mono.setTextColor(mTheme.subInk);
        mono.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        mono.setTypeface(BoneTheme.TYPE_MEDIUM_BOLD);
        mono.setGravity(Gravity.CENTER);
        box.addView(mono, new FrameLayout.LayoutParams(-1, -1));

        ImageView fav = new ImageView(mActivity);
        fav.setScaleType(ImageView.ScaleType.FIT_CENTER);
        fav.setVisibility(View.GONE);
        box.addView(fav, new FrameLayout.LayoutParams(mTheme.dp(20), mTheme.dp(20), Gravity.CENTER));

        String spec = item.getUrl().getSpec();
        Bitmap cached = mFaviconCache.get(spec);
        if (cached != null && !cached.isRecycled()) {
            applyFavicon(fav, mono, cached);
        } else {
            mIconBridge.getLargeIconForUrl(
                    item.getUrl(),
                    mTheme.dp(24),
                    (icon, fallbackColor, isFallbackColorDefault, iconType) -> {
                        if (mDestroyed || icon == null || icon.isRecycled()) return;
                        mFaviconCache.put(spec, icon);
                        applyFavicon(fav, mono, icon);
                    });
        }
        return box;
    }

    private void applyFavicon(ImageView fav, TextView mono, Bitmap bmp) {
        BoneBitmapContrast.applyFavicon(fav, bmp, mTheme.dark);
        fav.setVisibility(View.VISIBLE);
        mono.setVisibility(View.GONE);
    }

    private void showItemMenu(View anchor, HistoryItem item) {
        if (mActiveMenu != null) {
            mActiveMenu.dismiss();
            mActiveMenu = null;
        }
        String spec = item.getUrl().getSpec();
        String host = cleanHost(item.getUrl(), item.getDomain());
        String displayTitle = TextUtils.isEmpty(item.getTitle()) ? host : item.getTitle();
        BoneMenu.Builder menu = new BoneMenu.Builder(mActivity).forceDark(mTheme.dark);
        menu.header(displayTitle, null);
        menu.add("Open in New Tab", BoneMenu.ICON_PLUS, () -> openUrl(spec, true, false));
        menu.add("Open in Private Tab", BoneMenu.ICON_PRIVATE, () -> openUrl(spec, true, true));
        menu.add(
                "Copy Link",
                BoneMenu.ICON_COPY,
                () -> {
                    ClipboardManager cm =
                            (ClipboardManager) mActivity.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("URL", spec));
                    }
                    showNotice("Link copied");
                });
        menu.addDestructive(
                "Remove from History",
                BoneMenu.ICON_CLOSE,
                true,
                () -> {
                    mBridge.markItemForRemoval(item);
                    mBridge.removeItems();
                    mItems.remove(item);
                    renderList();
                    showNotice("Removed from history");
                });
        mActiveMenu = menu.show(anchor);
    }

    private void showNotice(String message) {
        if (mActivity.areTabModelsInitialized()) {
            BoneBrowser.showSnackbarFrom(mActivity.getTabModelSelector(), message, null, null);
        }
    }

    private void openUrl(String url, boolean newTab, boolean incognito) {
        if (TextUtils.isEmpty(url)) return;
        mDismissAndRun.accept(
                () -> {
                    if (!mActivity.areTabModelsInitialized()) return;
                    if (newTab) {
                        mActivity
                                .getTabCreator(incognito)
                                .launchUrl(url, TabLaunchType.FROM_CHROME_UI);
                        if (incognito != mActivity.getTabModelSelector().isIncognitoSelected()) {
                            mActivity.getTabModelSelector().selectModel(incognito);
                        }
                    } else {
                        Tab tab = mActivity.getTabModelSelector().getCurrentTab();
                        if (tab != null && !tab.isDestroyed()) {
                            tab.loadUrl(new LoadUrlParams(url));
                        } else {
                            mActivity
                                    .getTabCreator(incognito)
                                    .launchUrl(url, TabLaunchType.FROM_CHROME_UI);
                        }
                    }
                });
    }

    private static String cleanHost(GURL url, @Nullable String domain) {
        if (url != null && url.isValid() && !TextUtils.isEmpty(url.getHost())) {
            return BoneFormatters.stripWww(url.getHost());
        }
        return BoneFormatters.cleanHost(domain);
    }

    private static boolean isIncognito(ChromeActivity activity, @Nullable Profile profile) {
        return (profile != null && profile.isOffTheRecord())
                || (activity.areTabModelsInitialized()
                        && activity.getTabModelSelector().isIncognitoSelected());
    }

    private static @Nullable Profile resolveOriginalProfile(
            ChromeActivity activity, @Nullable Profile profile) {
        if (profile != null) return profile.getOriginalProfile();
        if (activity.areTabModelsInitialized()) {
            Tab tab = activity.getTabModelSelector().getCurrentTab();
            if (tab != null && !tab.isDestroyed() && tab.getProfile() != null) {
                return tab.getProfile().getOriginalProfile();
            }
            Profile modelProfile = activity.getTabModelSelector().getCurrentModel().getProfile();
            if (modelProfile != null) return modelProfile.getOriginalProfile();
        }
        return ProfileManager.isInitialized() ? ProfileManager.getLastUsedRegularProfile() : null;
    }
}
