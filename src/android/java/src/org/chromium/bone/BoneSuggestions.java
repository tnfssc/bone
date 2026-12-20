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

import java.util.Objects;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

/** Reverses omnibox suggestions upward from the bottom bar so the best match sits above the thumb. */
@NullMarked
public final class BoneSuggestions {
    private record Orig(int mode, int sep, boolean div, @Nullable String header) {}

    private static final WeakHashMap<PropertyModel, Orig> sOrig = new WeakHashMap<>();
    private static boolean sKeyboardHiddenByScroll;

    private BoneSuggestions() {}

    public static boolean isKeyboardHiddenByScroll() { return sKeyboardHiddenByScroll; }
    public static void setKeyboardHiddenByScroll(boolean hidden) { sKeyboardHiddenByScroll = hidden; }
    public static void clearKeyboardHiddenByScroll() { sKeyboardHiddenByScroll = false; }
    public static boolean scrolledToStart(boolean rev, int resDy, int reqDy) {
        return rev ? (resDy < reqDy || (resDy == 0 && reqDy < 0)) : resDy > reqDy;
    }

    public static void attach(RecyclerView list, ModelList items, BooleanSupplier bottomAnchored) {
        Runnable run = () -> update(list, items, bottomAnchored.getAsBoolean());
        items.addObserver(new ListObserver<Void>() {
            @Override public void onItemRangeInserted(ListObservable s, int i, int c) { run.run(); }
            @Override public void onItemRangeRemoved(ListObservable s, int i, int c) { run.run(); }
            @Override public void onItemRangeChanged(ListObservable<Void> s, int i, int c, @Nullable Void p) { run.run(); }
        });
        run.run();
    }

    private static void update(RecyclerView list, ModelList items, boolean rev) {
        if (list.getLayoutManager() instanceof LinearLayoutManager m && m.getReverseLayout() != rev) m.setReverseLayout(rev);
        if (list.getLayoutParams() instanceof FrameLayout.LayoutParams lp) {
            int g = rev ? Gravity.BOTTOM : FrameLayout.LayoutParams.UNSPECIFIED_GRAVITY;
            if (lp.gravity != g) { lp.gravity = g; list.setLayoutParams(lp); }
        }
        int size = items.size();
        Orig[] orig = new Orig[size];
        for (int i = 0; i < size; i++) {
            PropertyModel m = items.get(i).model;
            orig[i] = sOrig.computeIfAbsent(m, k -> new Orig(
                    k.containsKey(SuggestionCommonProperties.BG_POSITIONAL_MODE)
                            ? k.get(SuggestionCommonProperties.BG_POSITIONAL_MODE) : PositionalMode.SINGLE,
                    k.containsKey(SuggestionCommonProperties.GROUP_SEPARATOR_TYPE)
                            ? k.get(SuggestionCommonProperties.GROUP_SEPARATOR_TYPE) : GroupSeparatorType.NONE,
                    k.containsKey(SuggestionCommonProperties.SHOW_DIVIDER) && k.get(SuggestionCommonProperties.SHOW_DIVIDER),
                    k.containsKey(SuggestionCommonProperties.HEADER_TITLE) ? k.get(SuggestionCommonProperties.HEADER_TITLE) : null));
        }

        int prevEnd = -1;
        for (int s = 0; s < size; ) {
            PropertyModel first = items.get(s).model;
            int gs = (first.containsKey(SuggestionCommonProperties.INDEX_IN_GROUP)
                            && first.get(SuggestionCommonProperties.INDEX_IN_GROUP) == 0
                            && first.containsKey(SuggestionCommonProperties.TOTAL_IN_GROUP))
                    ? Math.max(1, Math.min(first.get(SuggestionCommonProperties.TOTAL_IN_GROUP), size - s)) : 1;
            int e = s + gs - 1;
            for (int i = s; i <= e; i++) {
                PropertyModel m = items.get(i).model;
                Orig o = orig[i];
                int mode = !rev ? o.mode : (o.mode == PositionalMode.TOP ? PositionalMode.BOTTOM
                        : (o.mode == PositionalMode.BOTTOM ? PositionalMode.TOP : o.mode));
                if (m.containsKey(SuggestionCommonProperties.BG_POSITIONAL_MODE)
                        && m.get(SuggestionCommonProperties.BG_POSITIONAL_MODE) != mode) {
                    m.set(SuggestionCommonProperties.BG_POSITIONAL_MODE, mode);
                }
                boolean div = rev ? (i > s && orig[i - 1].div) : o.div;
                if (m.containsKey(SuggestionCommonProperties.SHOW_DIVIDER)
                        && m.get(SuggestionCommonProperties.SHOW_DIVIDER) != div) {
                    m.set(SuggestionCommonProperties.SHOW_DIVIDER, div);
                }
                String hdr = rev ? (i == e ? orig[s].header : null) : o.header;
                if (m.containsKey(SuggestionCommonProperties.HEADER_TITLE)
                        && !Objects.equals(m.get(SuggestionCommonProperties.HEADER_TITLE), hdr)) {
                    m.set(SuggestionCommonProperties.HEADER_TITLE, hdr);
                }
                int sep = rev ? GroupSeparatorType.NONE : o.sep;
                if (m.containsKey(SuggestionCommonProperties.GROUP_SEPARATOR_TYPE)
                        && m.get(SuggestionCommonProperties.GROUP_SEPARATOR_TYPE) != sep) {
                    m.set(SuggestionCommonProperties.GROUP_SEPARATOR_TYPE, sep);
                }
            }
            if (rev && prevEnd >= 0) {
                int sep = orig[s].header != null ? GroupSeparatorType.GAP : GroupSeparatorType.NONE;
                PropertyModel pm = items.get(prevEnd).model;
                if (pm.containsKey(SuggestionCommonProperties.GROUP_SEPARATOR_TYPE)
                        && pm.get(SuggestionCommonProperties.GROUP_SEPARATOR_TYPE) != sep) {
                    pm.set(SuggestionCommonProperties.GROUP_SEPARATOR_TYPE, sep);
                }
            }
            prevEnd = e;
            s = e + 1;
        }
    }
}
