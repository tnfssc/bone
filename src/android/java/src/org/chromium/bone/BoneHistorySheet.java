// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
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

import org.chromium.bone.ui.BoneAccent;
import org.chromium.bone.ui.BoneBitmapContrast;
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

/** Native History manager page (mounted inside Control Center or standalone via {@link #tryShow}). */
@NullMarked
public final class BoneHistorySheet implements BoneSheetHost.Page {
    private static final long SEARCH_DEBOUNCE_MS = 180L;
    private static @Nullable BoneSheetHost sStandaloneHost;

    private final ChromeActivity mActivity;
    private final BoneTheme mTheme;
    private final Consumer<Runnable> mDismissAndRun;

    private final LinearLayout mRoot, mContent;
    private final TextView mSubtitle;
    private final EditText mSearchInput;
    private final View mSearchClear;
    private final ScrollView mScroll;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final BrowsingHistoryBridge mBridge;
    private final LargeIconBridge mIconBridge;
    private final List<HistoryItem> mItems = new ArrayList<>();
    private final Map<String, Bitmap> mFaviconCache = new HashMap<>();

    private String mQuery = "";
    private boolean mHasMore, mLoading = true, mLoadingMore, mDestroyed;
    private @Nullable BoneMenu mActiveMenu;
    private final Runnable mDebouncedQuery = this::runDebouncedQuery;

    private final HistoryProvider.BrowsingHistoryObserver mObserver =
            new HistoryProvider.BrowsingHistoryObserver() {
                @Override
                public void onQueryHistoryComplete(List<HistoryItem> items, boolean more) {
                    if (mDestroyed) return;
                    if (!mLoadingMore) mItems.clear();
                    mLoading = mLoadingMore = false;
                    mHasMore = more;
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

    public static boolean tryShow(@Nullable Activity activity, @Nullable Profile profile) {
        if (!(activity instanceof ChromeActivity ca) || ca.isFinishing() || ca.isDestroyed()) {
            return false;
        }
        Profile original = resolveOriginalProfile(ca, profile);
        if (original == null) return false;
        if (sStandaloneHost != null) sStandaloneHost.dismissImmediate();
        BoneTheme theme = BoneTheme.resolve(ca, isIncognito(ca, profile));
        sStandaloneHost =
                BoneSheetHost.showStandalonePage(
                        ca,
                        theme,
                        host ->
                                new BoneHistorySheet(
                                        ca,
                                        original,
                                        theme,
                                        false,
                                        () -> host.dismissAnimated(null),
                                        host::dismissAnimated));
        return true;
    }

    public static BoneSheetHost.@Nullable Page createPage(
            ChromeActivity activity,
            @Nullable Profile profile,
            Runnable onBack,
            Consumer<Runnable> dismissAndRun) {
        if (activity.isFinishing() || activity.isDestroyed()) return null;
        Profile original = resolveOriginalProfile(activity, profile);
        if (original == null) return null;
        return new BoneHistorySheet(
                activity,
                original,
                BoneTheme.resolve(activity, isIncognito(activity, profile)),
                true,
                onBack,
                dismissAndRun);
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
        mDismissAndRun = dismissAndRun;

        mRoot = BoneUiKit.col(activity);
        mRoot.setPadding(mTheme.dp(16), mTheme.dp(4), mTheme.dp(16), 0);

        mSubtitle = BoneUiKit.text(activity, "Loading…", 12.5f, mTheme.subInk, BoneTheme.TYPE_REGULAR);
        ((LinearLayout.LayoutParams) setTopMargin(mSubtitle, mTheme.dp(2))).width = -2;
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
                        "History",
                        mSubtitle,
                        showBackButton ? Glyph.BACK_CHEVRON : null,
                        "Back",
                        onBack,
                        closeBtn);
        header.setPadding(0, mTheme.dp(4), 0, mTheme.dp(10));
        mRoot.addView(header, BoneUiKit.lp(-1, -2));

        LinearLayout searchBox = BoneUiKit.row(activity, Gravity.CENTER_VERTICAL);
        searchBox.setPadding(mTheme.dp(12), 0, mTheme.dp(8), 0);
        searchBox.setBackground(
                BoneSurfaces.roundedRect(
                        mTheme.cardBg, mTheme.surfaceBorder, mTheme.hairlinePx(),
                        mTheme.dp(BoneTheme.CONTROL_RADIUS_DP)));

        LinearLayout.LayoutParams siLp = BoneUiKit.lp(mTheme.dp(18), mTheme.dp(18));
        siLp.setMarginEnd(mTheme.dp(10));
        searchBox.addView(
                BoneUiKit.iconView(activity, mTheme.dp, Glyph.FIND, 18f, 1.7f, mTheme.subInk), siLp);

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
        mSearchClear =
                BoneUiKit.iconCircleButton(
                        activity, mTheme, Glyph.CLOSE, mTheme.subInk, Color.TRANSPARENT,
                        32, 14, "Clear search", () -> mSearchInput.setText(""));
        mSearchClear.setVisibility(View.GONE);
        BoneUiKit.onTextChanged(
                mSearchInput,
                raw -> {
                    String next = raw.trim();
                    mSearchClear.setVisibility(next.isEmpty() ? View.GONE : View.VISIBLE);
                    if (!next.equals(mQuery)) {
                        mQuery = next;
                        mHandler.removeCallbacks(mDebouncedQuery);
                        mHandler.postDelayed(mDebouncedQuery, SEARCH_DEBOUNCE_MS);
                    }
                });
        searchBox.addView(mSearchInput, BoneUiKit.lpWeight(0, -2, 1f));
        searchBox.addView(mSearchClear, BoneUiKit.lp(mTheme.dp(32), mTheme.dp(32)));

        LinearLayout.LayoutParams sbLp = BoneUiKit.lp(-1, mTheme.dp(44));
        sbLp.bottomMargin = mTheme.dp(10);
        mRoot.addView(searchBox, sbLp);

        mScroll = new ScrollView(activity);
        mScroll.setVerticalScrollBarEnabled(false);
        mScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        mContent = BoneUiKit.col(activity);
        mContent.setPadding(0, mTheme.dp(2), 0, mTheme.dp(24));
        mScroll.addView(mContent, new FrameLayout.LayoutParams(-1, -2));
        mRoot.addView(mScroll, BoneUiKit.lpWeight(-1, 0, 1f));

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
        if (imm != null) imm.hideSoftInputFromWindow(mSearchInput.getWindowToken(), 0);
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
        mLoadingMore = mHasMore = false;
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
                            Glyph.HISTORY,
                            mQuery.isEmpty() ? "No history yet" : "No results for \"" + mQuery + "\"",
                            mQuery.isEmpty()
                                    ? "Pages you visit appear here."
                                    : "Try a different keyword or domain."),
                    BoneUiKit.lp(-1, -2));
            return;
        }

        String count = mItems.size() + (mHasMore ? "+" : "") + (mItems.size() == 1 ? " visit" : " visits");
        mSubtitle.setText(mQuery.isEmpty() ? count : count + " · \"" + mQuery + "\"");

        Map<String, List<HistoryItem>> grouped = new LinkedHashMap<>();
        long now = System.currentTimeMillis();
        for (HistoryItem item : mItems) {
            String bucket = BoneFormatters.dateBucket(item.getTimestamp(), now, true);
            grouped.computeIfAbsent(bucket, k -> new ArrayList<>()).add(item);
        }

        boolean first = true;
        for (var entry : grouped.entrySet()) {
            TextView hdr = BoneUiKit.sectionHeader(mActivity, mTheme, entry.getKey());
            if (first) hdr.setPadding(mTheme.dp(4), mTheme.dp(4), mTheme.dp(4), mTheme.dp(6));
            first = false;
            mContent.addView(hdr, BoneUiKit.lp(-1, -2));
            mContent.addView(buildGroupCard(entry.getValue()), BoneUiKit.lp(-1, -2));
        }

        if (mHasMore) {
            TextView more =
                    BoneUiKit.text(
                            mActivity,
                            mLoadingMore ? "Loading more…" : "Load older visits",
                            13.5f,
                            BoneAccent.highlight(mActivity, mTheme.dark, mTheme.incognito),
                            BoneTheme.TYPE_MEDIUM);
            more.setGravity(Gravity.CENTER);
            more.setPadding(mTheme.dp(16), mTheme.dp(12), mTheme.dp(16), mTheme.dp(12));
            more.setBackground(
                    BoneSurfaces.rippleRounded(
                            mTheme.cardBg, mTheme.ripple, mTheme.dp(BoneTheme.CONTROL_RADIUS_DP)));
            BoneUiKit.onClickHaptic(
                    more,
                    () -> {
                        if (mLoadingMore || !mHasMore) return;
                        mLoadingMore = true;
                        renderList();
                        mBridge.queryHistoryContinuation();
                    });
            LinearLayout.LayoutParams mLp = BoneUiKit.lp(-1, -2);
            mLp.topMargin = mTheme.dp(14);
            mContent.addView(more, mLp);
        }
    }

    private LinearLayout buildGroupCard(List<HistoryItem> items) {
        LinearLayout group = BoneUiKit.groupedCard(mActivity, mTheme);
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) group.addView(BoneUiKit.hairlineDivider(mActivity, mTheme, 64));
            group.addView(buildHistoryRow(items.get(i)));
        }
        return group;
    }

    private View buildHistoryRow(HistoryItem item) {
        LinearLayout row = BoneUiKit.row(mActivity, Gravity.CENTER_VERTICAL);
        row.setPadding(mTheme.dp(14), mTheme.dp(11), mTheme.dp(8), mTheme.dp(11));
        row.setBackground(BoneSurfaces.rippleRow(mTheme.ripple));
        BoneUiKit.onClickHaptic(row, () -> openUrl(item.getUrl().getSpec(), false, mTheme.incognito));
        row.setOnLongClickListener(
                v -> {
                    BoneHaptics.tick(v);
                    showItemMenu(v, item);
                    return true;
                });

        LinearLayout.LayoutParams ibLp = BoneUiKit.lp(mTheme.dp(36), mTheme.dp(36));
        ibLp.setMarginEnd(mTheme.dp(12));
        row.addView(buildSiteBadge(item), ibLp);

        LinearLayout meta = BoneUiKit.col(mActivity);
        String host = cleanHost(item.getUrl(), item.getDomain());
        String displayTitle = TextUtils.isEmpty(item.getTitle()) ? host : item.getTitle();
        meta.addView(BoneUiKit.singleLineText(mActivity, displayTitle, 14.5f, mTheme.ink, BoneTheme.TYPE_MEDIUM));

        String timeStr =
                item.getTimestamp() > 0
                        ? DateFormat.getTimeFormat(mActivity).format(item.getTimestamp())
                        : "";
        TextView subView =
                BoneUiKit.singleLineText(
                        mActivity,
                        timeStr.isEmpty() ? host : host + " · " + timeStr,
                        12f,
                        mTheme.subInk,
                        BoneTheme.TYPE_REGULAR);
        meta.addView(subView, setTopMargin(subView, mTheme.dp(2)));
        row.addView(meta, BoneUiKit.lpWeight(0, -2, 1f));
        row.addView(
                BoneUiKit.moreButton(mActivity, mTheme, "More options", () -> showItemMenu(row, item)),
                BoneUiKit.lp(mTheme.dp(36), mTheme.dp(36)));
        return row;
    }

    private FrameLayout buildSiteBadge(HistoryItem item) {
        FrameLayout box = new FrameLayout(mActivity);
        box.setBackground(BoneSurfaces.roundedRect(mTheme.surfaceBg, mTheme.dp(10)));
        String host = cleanHost(item.getUrl(), item.getDomain());
        TextView mono =
                BoneUiKit.text(
                        mActivity,
                        host.isEmpty() ? "•" : host.substring(0, 1).toUpperCase(Locale.ROOT),
                        14f,
                        mTheme.subInk,
                        BoneTheme.TYPE_MEDIUM_BOLD);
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
                    (icon, fc, def, type) -> {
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
        if (mActiveMenu != null) mActiveMenu.dismiss();
        String spec = item.getUrl().getSpec();
        String host = cleanHost(item.getUrl(), item.getDomain());
        mActiveMenu =
                new BoneMenu.Builder(mActivity)
                        .forceDark(mTheme.dark)
                        .header(TextUtils.isEmpty(item.getTitle()) ? host : item.getTitle(), null)
                        .add("Open in New Tab", Glyph.PLUS, () -> openUrl(spec, true, false))
                        .add("Open in Private Tab", Glyph.PRIVATE, () -> openUrl(spec, true, true))
                        .add(
                                "Copy Link",
                                Glyph.COPY,
                                () -> {
                                    BoneUiKit.copyToClipboard(mActivity, "URL", spec);
                                    showNotice("Link copied");
                                })
                        .addDestructive(
                                "Remove from History",
                                Glyph.CLOSE,
                                true,
                                () -> {
                                    mBridge.markItemForRemoval(item);
                                    mBridge.removeItems();
                                    mItems.remove(item);
                                    renderList();
                                    showNotice("Removed from history");
                                })
                        .show(anchor);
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
                        mActivity.getTabCreator(incognito).launchUrl(url, TabLaunchType.FROM_CHROME_UI);
                        if (incognito != mActivity.getTabModelSelector().isIncognitoSelected()) {
                            mActivity.getTabModelSelector().selectModel(incognito);
                        }
                    } else {
                        Tab tab = mActivity.getTabModelSelector().getCurrentTab();
                        if (tab != null && !tab.isDestroyed()) tab.loadUrl(new LoadUrlParams(url));
                        else mActivity.getTabCreator(incognito).launchUrl(url, TabLaunchType.FROM_CHROME_UI);
                    }
                });
    }

    private static LinearLayout.LayoutParams setTopMargin(View v, int topPx) {
        LinearLayout.LayoutParams lp = BoneUiKit.lp(-1, -2);
        lp.topMargin = topPx;
        v.setLayoutParams(lp);
        return lp;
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
            Profile mp = activity.getTabModelSelector().getCurrentModel().getProfile();
            if (mp != null) return mp.getOriginalProfile();
        }
        return ProfileManager.isInitialized() ? ProfileManager.getLastUsedRegularProfile() : null;
    }
}
