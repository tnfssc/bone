// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.ui;

import android.content.Context;
import android.graphics.Color;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Bone's customizable accent theme. Defaults to frosted {@link #ID_GLASS} while letting users pick
 * a custom tint in Settings -> Appearance -> Accent color.
 */
@NullMarked
public final class BoneAccent {
    private static final String PREFS = "bone_prefs_v1";
    private static final String KEY_ACCENT = "accent_id";

    public static final String ID_GLASS = "glass";
    public static final int PRIVATE_GLASS_FILL = 0xD8352552;
    public static final int PRIVATE_TINT = 0xFF8B5CF6;
    public static final int PRIVATE_HIGHLIGHT = 0xFFA78BFA;

    public static final class Preset {
        public final String id;
        public final String label;
        public final int color;
        final int darkHighlight;
        public final boolean isGlass;

        Preset(String id, String label, int color, int darkHighlight, boolean isGlass) {
            this.id = id;
            this.label = label;
            this.color = color;
            this.darkHighlight = darkHighlight;
            this.isGlass = isGlass;
        }
    }

    public static final Preset[] PRESETS = {
        new Preset(ID_GLASS, "Glass (Default)", 0xD8202028, 0xE6F4F4F8, true),
        new Preset("graphite", "Graphite", 0xFF3F3F46, 0xFFD4D4D8, false),
        new Preset("ocean", "Ocean", 0xFF2563EB, 0xFF60A5FA, false),
        new Preset("emerald", "Emerald", 0xFF10B981, 0xFF10B981, false),
        new Preset("violet", "Violet", 0xFF7C3AED, 0xFFA78BFA, false),
        new Preset("rose", "Rose", 0xFFE11D48, 0xFFFB7185, false),
        new Preset("amber", "Amber", 0xFFD97706, 0xFFFBBF24, false),
        new Preset("vermilion", "Vermilion", 0xFFE8612D, 0xFFFF7A45, false),
    };

    private static final CopyOnWriteArrayList<Runnable> sListeners = new CopyOnWriteArrayList<>();
    private static @Nullable Preset sCached;

    private BoneAccent() {}

    public static Preset current(Context context) {
        if (sCached != null) return sCached;
        String id =
                context.getApplicationContext()
                        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .getString(KEY_ACCENT, ID_GLASS);
        return sCached = findById(id);
    }

    public static void set(Context context, String id) {
        Preset next = sCached = findById(id);
        context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ACCENT, next.id)
                .apply();
        for (Runnable listener : sListeners) listener.run();
    }

    public static int buttonFill(Context ctx, boolean dark, boolean incognito) {
        Preset p = current(ctx);
        if (incognito) return p.isGlass ? PRIVATE_GLASS_FILL : PRIVATE_TINT;
        return p.isGlass ? (dark ? 0xEE1A1A20 : 0xF5F6F6FA) : p.color;
    }

    public static int buttonStroke(Context ctx, boolean dark, boolean incognito) {
        Preset p = current(ctx);
        if (incognito) return p.isGlass ? 0x44A78BFA : 0x28FFFFFF;
        return p.isGlass ? (dark ? 0x22FFFFFF : 0x1A000000) : 0x26FFFFFF;
    }

    public static int iconOnButton(Context ctx, boolean dark, boolean incognito) {
        return (!incognito && current(ctx).isGlass && !dark) ? 0xFF141418 : Color.WHITE;
    }

    public static int highlight(Context ctx, boolean dark, boolean incognito) {
        if (incognito) return PRIVATE_HIGHLIGHT;
        Preset p = current(ctx);
        if (p.isGlass) return dark ? 0xE6F4F4F8 : 0xCC18181F;
        return dark ? p.darkHighlight : p.color;
    }

    public static int armedBubbleFill(Context ctx, boolean incognito) {
        if (incognito) return PRIVATE_TINT;
        Preset p = current(ctx);
        return p.isGlass ? 0xF2F2F2F7 : p.color;
    }

    public static int armedBubbleInk(Context ctx, boolean incognito) {
        return (!incognito && current(ctx).isGlass) ? 0xFF141418 : Color.WHITE;
    }

    public static int armedBubbleStroke(Context ctx, boolean incognito) {
        return (!incognito && current(ctx).isGlass) ? 0x26000000 : 0x44FFFFFF;
    }

    public static int activeChipFill(Context ctx, boolean dark, boolean incognito) {
        if (incognito) return PRIVATE_TINT;
        if (current(ctx).isGlass) return dark ? 0xFFF4F4F7 : 0xFF18181F;
        return highlight(ctx, dark, false);
    }

    public static int activeChipInk(Context ctx, boolean dark, boolean incognito) {
        return (!incognito && current(ctx).isGlass && dark) ? 0xFF141418 : Color.WHITE;
    }

    public static int activeTileFill(Context ctx, boolean dark, boolean incognito) {
        if (!incognito && current(ctx).isGlass) return dark ? 0x22FFFFFF : 0x16000000;
        return withAlpha(highlight(ctx, dark, incognito), dark ? 0x2E : 0x22);
    }

    public static int activeTileStroke(Context ctx, boolean dark, boolean incognito) {
        if (!incognito && current(ctx).isGlass) return dark ? 0x48FFFFFF : 0x33000000;
        return withAlpha(highlight(ctx, dark, incognito), dark ? 0x66 : 0x55);
    }

    public static int switchTrackOn(Context ctx, boolean dark) {
        if (current(ctx).isGlass) return dark ? 0xFF52525E : 0xFF3A3A44;
        return highlight(ctx, dark, false);
    }

    public static int switchThumbOn(Context ctx, boolean dark) {
        return (current(ctx).isGlass && dark) ? 0xFFF5F5F8 : Color.WHITE;
    }

    public static void addListener(Runnable listener) {
        sListeners.addIfAbsent(listener);
    }

    public static void removeListener(Runnable listener) {
        sListeners.remove(listener);
    }

    private static int withAlpha(int color, int alpha) {
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    private static Preset findById(@Nullable String id) {
        if (id != null) {
            for (Preset p : PRESETS) if (p.id.equals(id)) return p;
        }
        return PRESETS[0];
    }
}
