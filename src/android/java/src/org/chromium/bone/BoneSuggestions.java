// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.view.Gravity;
import android.widget.FrameLayout;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.chrome.browser.omnibox.suggestions.SuggestionCommonProperties;
import org.chromium.chrome.browser.omnibox.suggestions.SuggestionCommonProperties.GroupSeparatorType;
import org.chromium.chrome.browser.omnibox.suggestions.SuggestionCommonProperties.PositionalMode;
import org.chromium.ui.modelutil.ListObservable;
import org.chromium.ui.modelutil.ListObservable.ListObserver;
import org.chromium.ui.modelutil.MVCListAdapter.ModelList;
import org.chromium.ui.modelutil.PropertyModel;

import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

/**
 * Reverses omnibox suggestions upward from the bottom bar so the best match sits right above the
 * thumb, flipping group rounding, dividers, headers, and group gaps idempotently.
 */
@NullMarked
public final class BoneSuggestions {
    private BoneSuggestions() {}

    private static final class Original {
        final int mode, separator;
        final boolean divider;
        final @Nullable String header;

        Original(PropertyModel m) {
            mode = getInt(m, SuggestionCommonProperties.BG_POSITIONAL_MODE, PositionalMode.SINGLE);
            divider =
                    m.containsKey(SuggestionCommonProperties.SHOW_DIVIDER)
                            && m.get(SuggestionCommonProperties.SHOW_DIVIDER);
            header =
                    m.containsKey(SuggestionCommonProperties.HEADER_TITLE)
                            ? m.get(SuggestionCommonProperties.HEADER_TITLE)
                            : null;
            separator =
                    getInt(m, SuggestionCommonProperties.GROUP_SEPARATOR_TYPE, GroupSeparatorType.NONE);
        }
    }

    private static final WeakHashMap<PropertyModel, Original> sOriginals = new WeakHashMap<>();
    private static boolean sKeyboardHiddenByScroll;

    public static boolean isKeyboardHiddenByScroll() {
        return sKeyboardHiddenByScroll;
    }

    public static void setKeyboardHiddenByScroll(boolean hidden) {
        sKeyboardHiddenByScroll = hidden;
    }

    public static void clearKeyboardHiddenByScroll() {
        sKeyboardHiddenByScroll = false;
    }

    public static boolean scrolledToStart(boolean reversed, int resultingDeltaY, int requestedDeltaY) {
        return reversed ? resultingDeltaY < requestedDeltaY : resultingDeltaY > requestedDeltaY;
    }

    public static void attach(RecyclerView list, ModelList items, BooleanSupplier bottomAnchored) {
        Runnable update = () -> update(list, items, bottomAnchored.getAsBoolean());
        items.addObserver(
                new ListObserver<Void>() {
                    @Override
                    public void onItemRangeInserted(ListObservable s, int i, int c) {
                        update.run();
                    }

                    @Override
                    public void onItemRangeRemoved(ListObservable s, int i, int c) {
                        update.run();
                    }

                    @Override
                    public void onItemRangeChanged(
                            ListObservable<Void> s, int i, int c, @Nullable Void p) {
                        update.run();
                    }
                });
        update.run();
    }

    private static void update(RecyclerView list, ModelList items, boolean reversed) {
        if (list.getLayoutManager() instanceof LinearLayoutManager mgr
                && mgr.getReverseLayout() != reversed) {
            mgr.setReverseLayout(reversed);
        }
        if (list.getLayoutParams() instanceof FrameLayout.LayoutParams params) {
            int gravity = reversed ? Gravity.BOTTOM : FrameLayout.LayoutParams.UNSPECIFIED_GRAVITY;
            if (params.gravity != gravity) {
                params.gravity = gravity;
                list.setLayoutParams(params);
            }
        }

        int size = items.size();
        Original[] originals = new Original[size];
        for (int i = 0; i < size; i++) {
            PropertyModel m = items.get(i).model;
            originals[i] = sOriginals.computeIfAbsent(m, Original::new);
        }

        int previousEnd = -1;
        for (int start = 0; start < size; ) {
            int end = start + groupSize(items.get(start).model, size - start) - 1;
            for (int i = start; i <= end; i++) {
                PropertyModel m = items.get(i).model;
                Original o = originals[i];
                if (!reversed) {
                    setInt(m, SuggestionCommonProperties.BG_POSITIONAL_MODE, o.mode);
                    set(m, SuggestionCommonProperties.SHOW_DIVIDER, o.divider);
                    setHeader(m, o.header);
                    setInt(m, SuggestionCommonProperties.GROUP_SEPARATOR_TYPE, o.separator);
                    continue;
                }
                int mode =
                        o.mode == PositionalMode.TOP
                                ? PositionalMode.BOTTOM
                                : (o.mode == PositionalMode.BOTTOM ? PositionalMode.TOP : o.mode);
                setInt(m, SuggestionCommonProperties.BG_POSITIONAL_MODE, mode);
                set(m, SuggestionCommonProperties.SHOW_DIVIDER, i > start && originals[i - 1].divider);
                setHeader(m, i == end ? originals[start].header : null);
                setInt(m, SuggestionCommonProperties.GROUP_SEPARATOR_TYPE, GroupSeparatorType.NONE);
            }
            if (reversed && previousEnd >= 0) {
                int sep = originals[start].separator;
                if (sep == GroupSeparatorType.NONE && originals[start].header != null) {
                    sep = GroupSeparatorType.GAP;
                }
                setInt(
                        items.get(previousEnd).model,
                        SuggestionCommonProperties.GROUP_SEPARATOR_TYPE,
                        sep);
            }
            previousEnd = end;
            start = end + 1;
        }
    }

    private static int groupSize(PropertyModel first, int remaining) {
        if (getInt(first, SuggestionCommonProperties.INDEX_IN_GROUP, -1) != 0) return 1;
        int total = getInt(first, SuggestionCommonProperties.TOTAL_IN_GROUP, 1);
        return Math.max(1, Math.min(total, remaining));
    }

    private static int getInt(
            PropertyModel m, PropertyModel.ReadableIntPropertyKey k, int fallback) {
        return m.containsKey(k) ? m.get(k) : fallback;
    }

    private static int getInt(
            PropertyModel m, PropertyModel.WritableIntDefPropertyKey<?> k, int fallback) {
        return m.containsKey(k) ? m.get(k) : fallback;
    }

    private static void setInt(
            PropertyModel m, PropertyModel.WritableIntDefPropertyKey<?> k, int v) {
        if (m.containsKey(k) && m.get(k) != v) m.set(k, v);
    }

    private static void set(PropertyModel m, PropertyModel.WritableBooleanPropertyKey k, boolean v) {
        if (m.containsKey(k) && m.get(k) != v) m.set(k, v);
    }

    private static void setHeader(PropertyModel m, @Nullable String header) {
        if (!m.containsKey(SuggestionCommonProperties.HEADER_TITLE)) return;
        String cur = m.get(SuggestionCommonProperties.HEADER_TITLE);
        if (cur == null ? header == null : cur.equals(header)) return;
        m.set(SuggestionCommonProperties.HEADER_TITLE, header);
    }
}
