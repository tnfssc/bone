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
 * Omnibox suggestions stacked upward from the bar when the bar is at the bottom, as in
 * design/prototype/gestures.html: the best match sits directly above the bar, where the thumb is,
 * and the list grows toward the top of the screen.
 *
 * <p>The list is upstream's RecyclerView with its LinearLayoutManager in reverse layout, so item 0
 * (the best match) is laid out at the bottom and scrolling reveals later items above. Upstream's
 * decorations and backgrounds read per-item model properties and draw in screen coordinates
 * ("rounded top corners", "header above this item", "gap above this item", "divider at the bottom
 * of this item"), so instead of touching those four files this class rewrites the properties of
 * each group for the reversed order:
 *
 * <ul>
 *   <li>corner rounding: the group's first item gets the bottom corners, its last the top ones;
 *   <li>dividers: at the bottom of every item but the group's first (the lowest);
 *   <li>header: on the group's last item, so it is drawn above the group;
 *   <li>the gap between two groups: above the lower group's top item, and also where upstream let
 *       the next group's header stand in for it (that header now sits above its own group).
 * </ul>
 *
 * <p>Each item's upstream values are remembered the first time it is seen, so the rewrite is
 * idempotent and can be undone if the bar moves to the top while the list is showing. Upstream
 * builds new models for every list update, so this runs once per update, over a handful of items.
 *
 * <p>Compiled into //chrome/browser/ui/android/omnibox:java (one line in its BUILD.gn): it reads
 * omnibox's suggestion properties, and a separate //bone target depending on omnibox could not
 * be called from omnibox's AutocompleteCoordinator, which installs it.
 */
@NullMarked
public final class BoneSuggestions {
    private BoneSuggestions() {}

    /** Upstream's values for one item, before any rewrite. */
    private static final class Original {
        final int mode;
        final boolean divider;
        final @Nullable String header;
        final int separator;

        Original(PropertyModel model) {
            mode =
                    getInt(
                            model,
                            SuggestionCommonProperties.BG_POSITIONAL_MODE,
                            PositionalMode.SINGLE);
            divider =
                    model.containsKey(SuggestionCommonProperties.SHOW_DIVIDER)
                            && model.get(SuggestionCommonProperties.SHOW_DIVIDER);
            header =
                    model.containsKey(SuggestionCommonProperties.HEADER_TITLE)
                            ? model.get(SuggestionCommonProperties.HEADER_TITLE)
                            : null;
            separator =
                    getInt(
                            model,
                            SuggestionCommonProperties.GROUP_SEPARATOR_TYPE,
                            GroupSeparatorType.NONE);
        }
    }

    private static final WeakHashMap<PropertyModel, Original> sOriginals = new WeakHashMap<>();

    /**
     * Whether the user deliberately hid the soft keyboard by scrolling into the suggestions list
     * (so BoneBubble keeps the suggestions open instead of treating the hidden keyboard as a
     * search dismissal).
     */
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

    /**
     * Whether a scroll of the suggestions list reached the best match's end, for upstream's
     * keyboard-on-scroll rule (OmniboxSuggestionsDropdown: scrolling into the list hides the
     * keyboard, overscrolling back at the start brings it up). Upstream's check assumes the
     * best match at the top; reversed, item 0 sits at the bottom, by the keyboard, and the list
     * is clamped there on a positive delta (finger moving up) instead of a negative one. So the
     * keyboard comes back when the thumb pushes up past the best match, not at the far end.
     */
    public static boolean scrolledToStart(boolean reversed, int resultingDeltaY, int requestedDeltaY) {
        return reversed ? resultingDeltaY < requestedDeltaY : resultingDeltaY > requestedDeltaY;
    }

    /**
     * Keeps {@code list} in bottom-up order while {@code bottomAnchored} says the bar is at the
     * bottom. Called once, when upstream's AutocompleteCoordinator has the dropdown view.
     */
    public static void attach(RecyclerView list, ModelList items, BooleanSupplier bottomAnchored) {
        Runnable update = () -> update(list, items, bottomAnchored.getAsBoolean());
        items.addObserver(
                new ListObserver<Void>() {
                    @Override
                    public void onItemRangeInserted(ListObservable source, int index, int count) {
                        update.run();
                    }

                    @Override
                    public void onItemRangeRemoved(ListObservable source, int index, int count) {
                        update.run();
                    }

                    @Override
                    public void onItemRangeChanged(
                            ListObservable<Void> source,
                            int index,
                            int count,
                            @Nullable Void payload) {
                        update.run();
                    }
                });
        update.run();
    }

    private static void update(RecyclerView list, ModelList items, boolean reversed) {
        if (list.getLayoutManager() instanceof LinearLayoutManager manager
                && manager.getReverseLayout() != reversed) {
            manager.setReverseLayout(reversed);
        }
        // The list wraps its content inside a container as tall as the space above the bar, so
        // reversing the order is not enough: a short list also has to sit at the container's
        // bottom, against the bar.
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
            PropertyModel model = items.get(i).model;
            Original original = sOriginals.get(model);
            if (original == null) {
                original = new Original(model);
                sOriginals.put(model, original);
            }
            originals[i] = original;
        }

        // The item that ends the group below the current one (its top item when reversed).
        int previousEnd = -1;
        for (int start = 0; start < size; ) {
            int end = start + groupSize(items.get(start).model, size - start) - 1;
            for (int i = start; i <= end; i++) {
                PropertyModel model = items.get(i).model;
                Original original = originals[i];
                if (!reversed) {
                    restore(model, original);
                    continue;
                }
                setInt(model, SuggestionCommonProperties.BG_POSITIONAL_MODE, flip(original.mode));
                boolean divider = i > start && originals[i - 1].divider;
                set(model, SuggestionCommonProperties.SHOW_DIVIDER, divider);
                setHeader(model, i == end ? originals[start].header : null);
                setInt(model, SuggestionCommonProperties.GROUP_SEPARATOR_TYPE, GroupSeparatorType.NONE);
            }
            if (reversed && previousEnd >= 0) {
                int separator = originals[start].separator;
                if (separator == GroupSeparatorType.NONE && originals[start].header != null) {
                    separator = GroupSeparatorType.GAP;
                }
                setInt(
                        items.get(previousEnd).model,
                        SuggestionCommonProperties.GROUP_SEPARATOR_TYPE,
                        separator);
            }
            previousEnd = end;
            start = end + 1;
        }
    }

    /** Number of list items in the group starting with {@code first} (1 if not a vertical group). */
    private static int groupSize(PropertyModel first, int remaining) {
        if (getInt(first, SuggestionCommonProperties.INDEX_IN_GROUP, -1) != 0) return 1;
        int total = getInt(first, SuggestionCommonProperties.TOTAL_IN_GROUP, 1);
        return Math.max(1, Math.min(total, remaining));
    }

    private static int flip(int mode) {
        if (mode == PositionalMode.TOP) return PositionalMode.BOTTOM;
        if (mode == PositionalMode.BOTTOM) return PositionalMode.TOP;
        return mode;
    }

    private static void restore(PropertyModel model, Original original) {
        setInt(model, SuggestionCommonProperties.BG_POSITIONAL_MODE, original.mode);
        set(model, SuggestionCommonProperties.SHOW_DIVIDER, original.divider);
        setHeader(model, original.header);
        setInt(model, SuggestionCommonProperties.GROUP_SEPARATOR_TYPE, original.separator);
    }

    private static int getInt(
            PropertyModel model, PropertyModel.ReadableIntPropertyKey key, int fallback) {
        return model.containsKey(key) ? model.get(key) : fallback;
    }

    private static int getInt(
            PropertyModel model, PropertyModel.WritableIntDefPropertyKey<?> key, int fallback) {
        return model.containsKey(key) ? model.get(key) : fallback;
    }

    private static void setInt(
            PropertyModel model, PropertyModel.WritableIntDefPropertyKey<?> key, int value) {
        if (model.containsKey(key) && model.get(key) != value) model.set(key, value);
    }

    private static void set(
            PropertyModel model, PropertyModel.WritableBooleanPropertyKey key, boolean value) {
        if (model.containsKey(key) && model.get(key) != value) model.set(key, value);
    }

    private static void setHeader(PropertyModel model, @Nullable String header) {
        if (!model.containsKey(SuggestionCommonProperties.HEADER_TITLE)) return;
        String current = model.get(SuggestionCommonProperties.HEADER_TITLE);
        if (current == null ? header == null : current.equals(header)) return;
        model.set(SuggestionCommonProperties.HEADER_TITLE, header);
    }
}
