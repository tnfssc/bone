// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.recyclerview.widget.RecyclerView;

import org.chromium.bone.switcher.BonePinStore;
import org.chromium.bone.ui.BoneIconDrawable.Glyph;
import org.chromium.bone.ui.BoneSheetHost;
import org.chromium.bone.ui.BoneTheme;
import org.chromium.bone.ui.BoneUiKit;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.chrome.R;
import org.chromium.chrome.browser.preferences.Pref;
import org.chromium.chrome.browser.settings.ChromeBaseSettingsFragment;
import org.chromium.chrome.browser.settings.SettingsActivity;
import org.chromium.components.browser_ui.settings.ChromeSwitchPreference;
import org.chromium.components.browser_ui.settings.search.SettingsIndexData;
import org.chromium.components.prefs.PrefService;
import org.chromium.components.user_prefs.UserPrefs;

import java.util.Map;
import java.util.WeakHashMap;

/** Bone Settings curation, Obsidian/Alabaster canvas harmonization, and native spring pickers. */
@NullMarked
public final class BoneSettings {
    private BoneSettings() {}

    private static final String MAIN = "org.chromium.chrome.browser.settings.MainSettings";
    private static final String PRIVACY = "org.chromium.chrome.browser.privacy.settings.PrivacySettings";
    private static final String TABS = "org.chromium.chrome.browser.tasks.tab_management.TabsSettings";
    private static final String APPEARANCE = "org.chromium.chrome.browser.appearance.settings.AppearanceSettingsFragment";
    private static final String SEARCH_EMPTY = "org.chromium.chrome.browser.settings.search.EmptyFragment";
    private static final String SEARCH_SUGGESTIONS = "bone_search_suggestions";
    private static final String AUTO_CLOSE_TABS = "bone_auto_close_inactive_tabs";
    private static final String ACCENT_COLOR = "bone_accent_color";

    private static final WeakHashMap<RecyclerView, Boolean> sWatchedLists = new WeakHashMap<>();

    private static final Map<String, String[]> HIDDEN = Map.ofEntries(
            Map.entry(MAIN, new String[] {"account_and_google_services_section", "sign_in", "google_services", "address_bar", "safety_hub"}),
            Map.entry(PRIVACY, new String[] {"privacy_guide", "safe_browsing", "password_leak_detection", "javascript_optimizer", "sync_and_services_link"}),
            Map.entry("org.chromium.chrome.browser.about_settings.LegalInformationSettings",
                    new String[] {"google_terms_of_service", "chrome_additional_terms_of_service", "privacy_policy"}),
            Map.entry("org.chromium.chrome.browser.autofill.settings.AutofillAndPasswordsFragment",
                    new String[] {"autofill_and_passwords_gpm", "autofill_and_passwords_identity_docs", "autofill_and_passwords_travel", "autofill_and_passwords_shopping", "autofill_and_passwords_personal_context"}),
            Map.entry("org.chromium.chrome.browser.autofill.settings.AutofillPaymentMethodsFragment",
                    new String[] {"card_benefits", "payment_apps", "loyalty_cards", "wallet_reminder_notice"}),
            Map.entry("org.chromium.chrome.browser.autofill.settings.AutofillProfilesFragment",
                    new String[] {"autofill_email_verification_section", "autofill_email_verification_enabled", "autofill_email_verification_info", "autofill_email_verification_empty"}),
            Map.entry("org.chromium.chrome.browser.autofill.settings.options.AutofillOptionsFragment",
                    new String[] {"autofill_ai_category", "autofill_ai_switch", "autofill_ai_authentication_switch"}),
            Map.entry(TABS, new String[] {"auto_open_synced_tab_groups_switch", "archive_settings_entrypoint"}),
            Map.entry(APPEARANCE, new String[] {"toolbar_shortcut", "address_bar", "bottom_bar_switch", "glic_bottom_bar_button_switch"}),
            Map.entry("org.chromium.chrome.browser.language.settings.LanguageSettings",
                    new String[] {"translation_settings_section", "translate_switch", "translation_advanced_settings_section", "translate_settings_target_language", "translate_settings_always_languages", "translate_settings_never_languages"}));

    public static boolean hidesHelp() { return true; }

    public static FragmentManager.FragmentLifecycleCallbacks pruner() {
        return new FragmentManager.FragmentLifecycleCallbacks() {
            @Override public void onFragmentViewCreated(FragmentManager fm, Fragment f, View v, @Nullable Bundle b) { refresh(f); }
            @Override public void onFragmentStarted(FragmentManager fm, Fragment f) { refresh(f); }
            @Override public void onFragmentResumed(FragmentManager fm, Fragment f) { refresh(f); }
        };
    }

    private static void refresh(Fragment f) {
        prune(f);
        Activity a = f.getActivity();
        if (a == null || a.isFinishing() || a.isDestroyed()) return;
        boolean dark = BoneTheme.isNightMode(a);
        int canvas = BoneTheme.of(a, dark, false).canvasBg;
        if (a instanceof SettingsActivity sa && sa.getEdgeToEdgeManager() != null) {
            var helper = sa.getEdgeToEdgeManager().getEdgeToEdgeSystemBarColorHelper();
            helper.setStatusBarColor(canvas);
            helper.setNavigationBarColor(canvas);
            helper.setNavigationBarDividerColor(canvas);
        }
        Window w = a.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(canvas));
            w.setStatusBarColor(canvas);
            w.setNavigationBarColor(canvas);
            WindowInsetsController ic = w.getInsetsController();
            if (ic != null) {
                int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                ic.setSystemBarsAppearance(dark ? 0 : light, light);
            }
        }
        for (int id : new int[] {R.id.settings_activity, R.id.settings_content, R.id.app_bar_layout}) {
            View v = a.findViewById(id);
            if (v != null) v.setBackgroundColor(canvas);
        }
        if (a.findViewById(R.id.action_bar) instanceof Toolbar tb) tb.setBackgroundColor(canvas);
        if (f.getView() != null) f.getView().setBackgroundColor(canvas);
        if (!(f instanceof PreferenceFragmentCompat page)) return;
        page.setDivider(null);
        RecyclerView list = page.getListView();
        if (list == null) return;
        list.setBackgroundColor(canvas);
        list.setItemAnimator(null);
        if (sWatchedLists.put(list, Boolean.TRUE) == null) {
            list.addOnChildAttachStateChangeListener(new RecyclerView.OnChildAttachStateChangeListener() {
                @Override public void onChildViewAttachedToWindow(View c) {
                    if (HIDDEN.containsKey(f.getClass().getName())) list.post(() -> prune(f));
                }
                @Override public void onChildViewDetachedFromWindow(View c) {}
            });
        }
        if (HIDDEN.containsKey(f.getClass().getName())) list.post(() -> prune(f));
    }

    private static void prune(Fragment f) {
        String name = f.getClass().getName();
        if (SEARCH_EMPTY.equals(name)) {
            View link = f.getView() != null ? f.getView().findViewById(R.id.empty_state_text_description) : null;
            if (link != null) link.setVisibility(View.GONE);
            return;
        }
        if (!(f instanceof PreferenceFragmentCompat page)) return;
        boolean changed = false;
        String[] keys = HIDDEN.get(name);
        if (keys != null) {
            for (String k : keys) {
                Preference p = page.findPreference(k);
                if (p != null && p.isVisible()) { p.setVisible(false); changed = true; }
            }
        }
        if (PRIVACY.equals(name) && f instanceof ChromeBaseSettingsFragment s) changed |= addSearchSuggestions(s);
        if (TABS.equals(name)) {
            changed |= addActionPref(page, AUTO_CLOSE_TABS, "Auto-close inactive tabs",
                    BonePinStore.autoCloseSummary(BonePinStore.getAutoCloseDays(page.getPreferenceManager().getContext())),
                    (a, row) -> showAutoCloseSheet(a, row));
        }
        if (APPEARANCE.equals(name)) {
            changed |= addActionPref(page, ACCENT_COLOR, "Accent color",
                    BoneTheme.accent(page.getPreferenceManager().getContext()).label(),
                    (a, row) -> showAccentPickerSheet(a, row));
        }
        if (changed && f.getActivity() instanceof SettingsActivity sa) {
            sa.onPreferencesUpdated(page);
        }
    }

    private static boolean addSearchSuggestions(ChromeBaseSettingsFragment page) {
        if (page.findPreference(SEARCH_SUGGESTIONS) != null) return false;
        Preference anchor = page.findPreference("do_not_track");
        PreferenceGroup group = anchor != null && anchor.getParent() != null ? anchor.getParent() : page.getPreferenceScreen();
        if (group == null) return false;
        PrefService prefs = UserPrefs.get(page.getProfile());
        ChromeSwitchPreference sw = new ChromeSwitchPreference(page.getPreferenceManager().getContext());
        sw.setKey(SEARCH_SUGGESTIONS);
        sw.setTitle(R.string.improve_search_suggestions_title);
        sw.setSummary(R.string.improve_search_suggestions_summary);
        sw.setPersistent(false);
        sw.setChecked(prefs.getBoolean(Pref.SEARCH_SUGGEST_ENABLED));
        sw.setEnabled(!prefs.isManagedPreference(Pref.SEARCH_SUGGEST_ENABLED));
        if (anchor != null) sw.setOrder(anchor.getOrder());
        sw.setOnPreferenceChangeListener((p, v) -> { prefs.setBoolean(Pref.SEARCH_SUGGEST_ENABLED, (Boolean) v); return true; });
        group.addPreference(sw);
        return true;
    }

    private static boolean addActionPref(
            PreferenceFragmentCompat page, String key, String title, String summary,
            java.util.function.BiConsumer<Activity, Preference> onClick) {
        if (page.findPreference(key) != null || page.getPreferenceScreen() == null) return false;
        Context ctx = page.getPreferenceManager().getContext();
        Preference row = new Preference(ctx);
        row.setKey(key);
        row.setTitle(title);
        row.setSummary(summary);
        row.setPersistent(false);
        row.setOrder(0);
        row.setOnPreferenceClickListener(p -> {
            Activity a = page.getActivity();
            if (a != null && !a.isFinishing() && !a.isDestroyed()) onClick.accept(a, row);
            return true;
        });
        page.getPreferenceScreen().addPreference(row);
        return true;
    }

    private static void showAccentPickerSheet(Activity a, Preference row) {
        BoneTheme t = BoneTheme.resolve(a, false);
        BoneTheme.Preset cur = BoneTheme.accent(a);
        LinearLayout body = makePickerBody(a, t, "Accent color");
        BoneSheetHost[] hostRef = new BoneSheetHost[1];

        for (int r = 0; r < 2; r++) {
            LinearLayout grid = BoneUiKit.row(a, Gravity.CENTER_VERTICAL);
            for (int c = 0; c < 4 && r * 4 + c < BoneTheme.PRESETS.length; c++) {
                BoneTheme.Preset preset = BoneTheme.PRESETS[r * 4 + c];
                boolean sel = preset.id().equals(cur.id());
                LinearLayout cell = BoneUiKit.col(a);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setPadding(t.dp(4), t.dp(10), t.dp(4), t.dp(10));
                cell.setBackground(BoneUiKit.ripple(Color.TRANSPARENT, 0, 0, t.dp(16), t.ripple));
                cell.setClickable(true);
                cell.setOnClickListener(v -> {
                    BoneUiKit.hapticTick(v);
                    BoneTheme.setAccent(a, preset.id());
                    row.setSummary(preset.label());
                    if (hostRef[0] != null) hostRef[0].dismissAnimated(null);
                });

                FrameLayout sw = new FrameLayout(a);
                int fill = preset.isGlass() ? (t.dark ? 0xFF24242E : 0xFFE5E5EE) : preset.color();
                sw.setBackground(BoneUiKit.oval(fill, sel ? t.ink : (preset.isGlass() ? t.handle : t.surfaceBorder),
                        t.dp(sel ? 2.5f : 1.25f)));
                if (sel) {
                    int checkInk = preset.isGlass() ? t.ink : Color.WHITE;
                    sw.addView(BoneUiKit.iconView(a, t, Glyph.CHECK, 18f, 2.2f, checkInk),
                            new FrameLayout.LayoutParams(t.dp(20), t.dp(20), Gravity.CENTER));
                }
                LinearLayout.LayoutParams swLp = BoneUiKit.lp(t.dp(44), t.dp(44));
                swLp.bottomMargin = t.dp(7);
                cell.addView(sw, swLp);
                TextView lbl = BoneUiKit.singleLine(a, preset.isGlass() ? "Glass" : preset.label(), 12f,
                        sel ? t.ink : t.subInk, sel ? BoneTheme.TYPE_MEDIUM_BOLD : BoneTheme.TYPE_MEDIUM);
                lbl.setGravity(Gravity.CENTER);
                cell.addView(lbl);
                grid.addView(cell, BoneUiKit.lpWeight(0, -2, 1f));
            }
            LinearLayout.LayoutParams rLp = BoneUiKit.lp(-1, -2);
            if (r == 0) rLp.bottomMargin = t.dp(6);
            body.addView(grid, rLp);
        }
        hostRef[0] = BoneSheetHost.showSimpleSheet(a, t, body);
    }

    private static void showAutoCloseSheet(Activity a, Preference row) {
        BoneTheme t = BoneTheme.resolve(a, false);
        int cur = BonePinStore.getAutoCloseDays(a);
        LinearLayout body = makePickerBody(a, t, "Auto-close inactive tabs");
        BoneSheetHost[] hostRef = new BoneSheetHost[1];
        LinearLayout group = BoneUiKit.groupedCard(a, t);

        for (int i = 0; i < BonePinStore.AUTO_CLOSE_CHOICES.length; i++) {
            int days = BonePinStore.AUTO_CLOSE_CHOICES[i];
            boolean sel = days == cur;
            LinearLayout item = BoneUiKit.row(a, Gravity.CENTER_VERTICAL);
            item.setMinimumHeight(t.dp(52));
            item.setPaddingRelative(t.dp(16), t.dp(12), t.dp(16), t.dp(12));
            item.setBackground(BoneUiKit.rippleRow(t.ripple));
            item.setClickable(true);
            item.setFocusable(true);
            item.setOnClickListener(v -> {
                BoneUiKit.hapticTick(v);
                BonePinStore.setAutoCloseDays(a, days);
                row.setSummary(BonePinStore.autoCloseSummary(days));
                if (hostRef[0] != null) hostRef[0].dismissAnimated(null);
            });
            item.addView(BoneUiKit.text(a, BonePinStore.autoCloseShortLabel(days), 15f, t.ink,
                    sel ? BoneTheme.TYPE_MEDIUM_BOLD : BoneTheme.TYPE_MEDIUM), BoneUiKit.lpWeight(0, -2, 1f));
            if (sel) {
                LinearLayout.LayoutParams ckLp = BoneUiKit.lp(t.dp(20), t.dp(20));
                ckLp.setMarginStart(t.dp(12));
                item.addView(BoneUiKit.iconView(a, t, Glyph.CHECK, 20f, 2.1f, BoneTheme.accentHighlight(a, t.dark, false)), ckLp);
            }
            group.addView(item, BoneUiKit.lp(-1, -2));
            if (i < BonePinStore.AUTO_CLOSE_CHOICES.length - 1) group.addView(BoneUiKit.divider(a, t, t.dp(16)));
        }
        body.addView(group, BoneUiKit.lp(-1, -2));
        hostRef[0] = BoneSheetHost.showSimpleSheet(a, t, body);
    }

    private static LinearLayout makePickerBody(Activity a, BoneTheme t, String titleText) {
        LinearLayout body = BoneUiKit.col(a);
        TextView title = BoneUiKit.text(a, titleText, 16.5f, t.ink, BoneTheme.TYPE_MEDIUM_BOLD);
        LinearLayout.LayoutParams lp = BoneUiKit.lp(-1, -2);
        lp.bottomMargin = t.dp(14);
        body.addView(title, lp);
        return body;
    }

    public static void pruneIndex(SettingsIndexData index) {
        for (var e : HIDDEN.entrySet()) for (String k : e.getValue()) index.removeEntryForKey(e.getKey(), k);
        index.addEntryForKey(PRIVACY, SEARCH_SUGGESTIONS, R.string.improve_search_suggestions_title, R.string.improve_search_suggestions_summary);
        index.addEntryForKey(TABS, AUTO_CLOSE_TABS, "Auto-close inactive tabs", "Close stale unpinned tabs after 30, 60, or 90 days");
        index.addEntryForKey(APPEARANCE, ACCENT_COLOR, "Accent color", "Glass default or custom tint for Bone buttons and highlights");
    }
}
