// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.switcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import org.chromium.base.ContextUtils;
import org.chromium.bone.BoneBrowser;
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
import java.util.concurrent.CopyOnWriteArrayList;

/** Persistent Pinned Tabs store and Settings inactive-tab auto-close policy. */
@NullMarked
public final class BonePinStore {
    private static final String PREFS_NAME = "bone_pins_v1";
    private static final String KEY_PINS_JSON = "pins_json";
    private static final String KEY_AUTO_CLOSE_DAYS = "auto_close_days";

    public static final int[] AUTO_CLOSE_CHOICES = {0, 30, 60, 90};
    public static final int DEFAULT_AUTO_CLOSE_DAYS = 30;
    private static final long MS_PER_DAY = 86_400_000L;

    public static final class Pin {
        public final String url;
        public int liveTabId;

        Pin(String url, int liveTabId) {
            this.url = url;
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
                String url = o.optString("url", "");
                if (!url.isEmpty()) sPins.add(new Pin(url, o.optInt("liveTabId", Tab.INVALID_TAB_ID)));
            }
        } catch (JSONException ignored) {
        }
    }

    private static void persist() {
        JSONArray arr = new JSONArray();
        for (Pin p : sPins) {
            try {
                arr.put(new JSONObject().put("url", p.url).put("liveTabId", p.liveTabId));
            } catch (JSONException ignored) {
            }
        }
        prefs().edit().putString(KEY_PINS_JSON, arr.toString()).apply();
    }

    public static @Nullable Pin findByTabId(int tabId) {
        if (tabId == Tab.INVALID_TAB_ID) return null;
        ensureLoaded();
        for (Pin p : sPins) if (p.liveTabId == tabId) return p;
        return null;
    }

    private static @Nullable Pin findByUrl(String url) {
        if (TextUtils.isEmpty(url)) return null;
        ensureLoaded();
        String norm = normalizeUrl(url);
        for (Pin p : sPins) if (normalizeUrl(p.url).equals(norm)) return p;
        return null;
    }

    public static boolean isTabPinned(@Nullable Tab tab) {
        return tab != null && !tab.isIncognitoBranded() && findByTabId(tab.getId()) != null;
    }

    public static boolean isPinnedTabId(int tabId) {
        return findByTabId(tabId) != null;
    }

    public static boolean togglePin(@Nullable Tab tab) {
        if (tab == null || tab.isDestroyed() || tab.isIncognitoBranded()) return false;
        Pin existing = findByTabId(tab.getId());
        if (existing != null) {
            unpin(existing);
            return false;
        }
        return pinTab(tab) != null;
    }

    public static @Nullable Pin pinTab(Tab tab) {
        if (tab.isIncognitoBranded() || BoneBrowser.isEmptyState(tab)) return null;
        GURL gurl = tab.getUrl();
        if (gurl == null || !gurl.isValid() || gurl.isEmpty() || UrlUtilities.isNtpUrl(gurl)) {
            return null;
        }
        ensureLoaded();
        Pin existing = findByTabId(tab.getId());
        if (existing != null) return existing;
        String spec = gurl.getSpec();
        Pin byUrl = findByUrl(spec);
        if (byUrl != null) {
            byUrl.liveTabId = tab.getId();
            persist();
            notifyChanged();
            return byUrl;
        }
        Pin pin = new Pin(spec, tab.getId());
        sPins.add(0, pin);
        persist();
        notifyChanged();
        return pin;
    }

    public static boolean unpin(Pin pin) {
        ensureLoaded();
        if (!sPins.remove(pin)) return false;
        pin.liveTabId = Tab.INVALID_TAB_ID;
        persist();
        notifyChanged();
        return true;
    }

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

    public static int getAutoCloseDays(Context context) {
        int days =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .getInt(KEY_AUTO_CLOSE_DAYS, DEFAULT_AUTO_CLOSE_DAYS);
        return Math.max(0, days);
    }

    public static void setAutoCloseDays(Context context, int days) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_AUTO_CLOSE_DAYS, Math.max(0, days))
                .apply();
    }

    public static String autoCloseSummary(int days) {
        return days <= 0
                ? "Off · Tabs stay open until you close them"
                : "After " + days + " days of inactivity · Pinned tabs never close";
    }

    public static String autoCloseShortLabel(int days) {
        return days <= 0 ? "Off" : days + " days";
    }

    public static int pruneInactiveTabs(Context context, TabModelSelector selector) {
        int days = getAutoCloseDays(context);
        if (days <= 0 || !selector.isTabStateInitialized()) return 0;
        reconcileWithModels(selector);
        long cutoff = System.currentTimeMillis() - (days * MS_PER_DAY);
        TabModel regular = selector.getModel(false);
        int currentId = selector.getCurrentTabId();
        List<Tab> stale = new ArrayList<>();
        for (int i = 0; i < regular.getCount(); i++) {
            Tab tab = regular.getTabAt(i);
            if (tab == null || tab.isClosing() || tab.isDestroyed() || tab.getId() == currentId
                    || BoneBrowser.isEmptyState(tab) || isTabPinned(tab)) {
                continue;
            }
            long ts = tab.getTimestampMillis();
            if (ts > 0 && ts < cutoff) stale.add(tab);
        }
        if (stale.isEmpty()) return 0;
        regular.getTabRemover()
                .closeTabs(TabClosureParams.closeTabs(stale).allowUndo(false).build(), false);
        return stale.size();
    }

    private static String normalizeUrl(String url) {
        String s = url.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }
}
