// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import org.chromium.base.ContextUtils;
import org.chromium.bone.ui.BoneFormatters;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.chrome.browser.tabmodel.TabClosureParams;
import org.chromium.chrome.browser.tabmodel.TabModel;
import org.chromium.chrome.browser.tabmodel.TabModelSelector;
import org.chromium.components.embedder_support.util.UrlUtilities;
import org.chromium.url.GURL;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Persistent store for Bone's Pinned Tabs (protected from swipe-to-close and auto-close) and the
 * Settings inactive-tab auto-close policy.
 */
@NullMarked
public final class BonePinStore {
    private static final String PREFS_NAME = "bone_pins_v1";
    private static final String KEY_PINS_JSON = "pins_json";
    private static final String KEY_AUTO_CLOSE_DAYS = "auto_close_days";

    /** Valid auto-close choices (days). 0 means disabled. Default is 30 days. */
    public static final int[] AUTO_CLOSE_CHOICES = {0, 30, 60, 90};
    public static final int DEFAULT_AUTO_CLOSE_DAYS = 30;
    private static final long MS_PER_DAY = 86_400_000L;

    public static final class Pin {
        public final String id;
        public final String url;
        public String title;
        public final String domain;
        public final int accentColor;
        public int liveTabId;

        Pin(String id, String url, String title, String domain, int accentColor, int liveTabId) {
            this.id = id;
            this.url = url;
            this.title = title;
            this.domain = domain;
            this.accentColor = accentColor;
            this.liveTabId = liveTabId;
        }
    }

    private static final List<Pin> sPins = new ArrayList<>();
    private static final CopyOnWriteArrayList<Runnable> sListeners = new CopyOnWriteArrayList<>();
    private static boolean sLoaded;

    private BonePinStore() {}

    public static void addListener(Runnable listener) {
        sListeners.addIfAbsent(listener);
    }

    public static void removeListener(Runnable listener) {
        sListeners.remove(listener);
    }

    private static void notifyChanged() {
        for (Runnable r : sListeners) r.run();
    }

    private static SharedPreferences prefs() {
        return ContextUtils.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static void ensureLoaded() {
        if (sLoaded) return;
        sLoaded = true;
        sPins.clear();
        String raw = prefs().getString(KEY_PINS_JSON, null);
        if (TextUtils.isEmpty(raw)) return;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("id", "");
                String url = o.optString("url", "");
                if (id.isEmpty() || url.isEmpty()) continue;
                String domain = o.optString("domain", hostOf(url));
                String title = o.optString("title", domain);
                int color = o.optInt("color", 0xFFD95829);
                int liveTabId = o.optInt("liveTabId", Tab.INVALID_TAB_ID);
                sPins.add(new Pin(id, url, title, domain, color, liveTabId));
            }
        } catch (JSONException ignored) {
            // Corrupted pref falls back cleanly to empty list.
        }
    }

    private static void persist() {
        JSONArray arr = new JSONArray();
        for (Pin p : sPins) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", p.id);
                o.put("url", p.url);
                o.put("title", p.title);
                o.put("domain", p.domain);
                o.put("color", p.accentColor);
                o.put("liveTabId", p.liveTabId);
                arr.put(o);
            } catch (JSONException ignored) {
            }
        }
        prefs().edit().putString(KEY_PINS_JSON, arr.toString()).apply();
    }

    public static @Nullable Pin findByTabId(int tabId) {
        if (tabId == Tab.INVALID_TAB_ID) return null;
        ensureLoaded();
        for (Pin p : sPins) {
            if (p.liveTabId == tabId) return p;
        }
        return null;
    }

    public static @Nullable Pin findByUrl(String url) {
        if (TextUtils.isEmpty(url)) return null;
        ensureLoaded();
        String norm = normalizeUrl(url);
        for (Pin p : sPins) {
            if (normalizeUrl(p.url).equals(norm)) return p;
        }
        return null;
    }

    public static boolean isTabPinned(@Nullable Tab tab) {
        if (tab == null || tab.isIncognitoBranded()) return false;
        return findByTabId(tab.getId()) != null;
    }

    public static boolean isPinnedTabId(int tabId) {
        return findByTabId(tabId) != null;
    }

    /** Pins a regular web tab (or binds an existing pin with the same URL to this tab). */
    public static @Nullable Pin pinTab(Tab tab) {
        if (tab.isIncognitoBranded() || BoneBrowser.isEmptyState(tab)) return null;
        GURL gurl = tab.getUrl();
        if (gurl == null || !gurl.isValid() || gurl.isEmpty() || UrlUtilities.isNtpUrl(gurl)) {
            return null;
        }
        ensureLoaded();
        Pin existingByTab = findByTabId(tab.getId());
        if (existingByTab != null) return existingByTab;

        String spec = gurl.getSpec();
        Pin existingByUrl = findByUrl(spec);
        if (existingByUrl != null) {
            existingByUrl.liveTabId = tab.getId();
            if (!TextUtils.isEmpty(tab.getTitle())) existingByUrl.title = tab.getTitle();
            persist();
            notifyChanged();
            return existingByUrl;
        }

        String domain = hostOf(spec);
        String title = !TextUtils.isEmpty(tab.getTitle()) ? tab.getTitle() : domain;
        Pin pin =
                new Pin(
                        UUID.randomUUID().toString(),
                        spec,
                        title,
                        domain,
                        0xFFD95829,
                        tab.getId());
        sPins.add(0, pin);
        persist();
        notifyChanged();
        return pin;
    }

    /** Removes a pin permanently. Any currently open live tab remains open as a normal tab. */
    public static boolean unpin(Pin pin) {
        ensureLoaded();
        boolean removed = sPins.remove(pin);
        if (removed) {
            pin.liveTabId = Tab.INVALID_TAB_ID;
            persist();
            notifyChanged();
        }
        return removed;
    }

    /** Reconciles stored {@code liveTabId} pointers against Chromium's live {@link TabModel}. */
    public static void reconcileWithModels(TabModelSelector selector) {
        ensureLoaded();
        if (!selector.isTabStateInitialized()) return;
        boolean changed = false;
        for (Pin p : sPins) {
            if (p.liveTabId == Tab.INVALID_TAB_ID) continue;
            Tab t = selector.getTabById(p.liveTabId);
            if (t == null || t.isClosing() || t.isDestroyed() || BoneBrowser.isEmptyState(t)) {
                p.liveTabId = Tab.INVALID_TAB_ID;
                changed = true;
            }
        }
        if (changed) {
            persist();
            notifyChanged();
        }
    }

    /** Clears {@code liveTabId} when Chromium finishes removing a tab. */
    public static void onTabRemoved(int tabId) {
        ensureLoaded();
        boolean changed = false;
        for (Pin p : sPins) {
            if (p.liveTabId == tabId) {
                p.liveTabId = Tab.INVALID_TAB_ID;
                changed = true;
            }
        }
        if (changed) {
            persist();
            notifyChanged();
        }
    }

    // ---------------------------------------------------------------------------------------
    // Settings-only inactive-tab auto-close (never touches pinned tabs).

    public static int getAutoCloseDays(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int days = sp.getInt(KEY_AUTO_CLOSE_DAYS, DEFAULT_AUTO_CLOSE_DAYS);
        return days < 0 ? 0 : days;
    }

    public static void setAutoCloseDays(Context context, int days) {
        int clean = Math.max(0, days);
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_AUTO_CLOSE_DAYS, clean)
                .apply();
    }

    public static String autoCloseSummary(int days) {
        if (days <= 0) return "Off · Tabs stay open until you close them";
        return "After " + days + " days of inactivity · Pinned tabs never close";
    }

    public static String autoCloseShortLabel(int days) {
        return days <= 0 ? "Off" : days + " days";
    }

    /**
     * Quietly closes regular unpinned tabs whose last-shown timestamp is older than the configured
     * auto-close threshold. Never closes the active tab, empty-state tabs, incognito tabs, or any
     * pinned tab.
     */
    public static int pruneInactiveTabs(Context context, TabModelSelector selector) {
        int days = getAutoCloseDays(context);
        if (days <= 0 || !selector.isTabStateInitialized()) return 0;
        reconcileWithModels(selector);
        long cutoff = System.currentTimeMillis() - (days * MS_PER_DAY);
        TabModel regular = selector.getModel(/* incognito= */ false);
        int currentId = selector.getCurrentTabId();
        List<Tab> stale = new ArrayList<>();
        for (int i = 0; i < regular.getCount(); i++) {
            Tab tab = regular.getTabAt(i);
            if (tab == null || tab.isClosing() || tab.isDestroyed()) continue;
            if (tab.getId() == currentId) continue;
            if (BoneBrowser.isEmptyState(tab)) continue;
            if (isTabPinned(tab)) continue;
            long ts = tab.getTimestampMillis();
            if (ts > 0 && ts < cutoff) {
                stale.add(tab);
            }
        }
        if (stale.isEmpty()) return 0;
        regular.getTabRemover()
                .closeTabs(
                        TabClosureParams.closeTabs(stale).allowUndo(false).build(),
                        /* allowDialog= */ false);
        return stale.size();
    }

    // ---------------------------------------------------------------------------------------
    // Helpers.

    private static String hostOf(String url) {
        GURL gurl = new GURL(url);
        if (gurl.isValid()) {
            String host = BoneFormatters.stripWww(gurl.getHost());
            if (!host.isEmpty()) return host;
        }
        return url;
    }

    private static String normalizeUrl(String url) {
        String s = url.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }
}
