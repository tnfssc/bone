// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.shell;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.text.TextUtils;

import org.chromium.bone.BoneBrowser;
import org.chromium.bone.switcher.BonePinStore;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.chrome.browser.app.ChromeActivity;
import org.chromium.chrome.browser.desktop_site.DesktopSiteUtils;
import org.chromium.chrome.browser.night_mode.WebContentsDarkModeController;
import org.chromium.chrome.browser.profiles.Profile;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.chrome.browser.tab.TabUtils;
import org.chromium.components.browser_ui.site_settings.WebsitePreferenceBridge;
import org.chromium.components.content_settings.ContentSetting;
import org.chromium.components.content_settings.ContentSettingsType;
import org.chromium.components.embedder_support.util.UrlUtilities;
import org.chromium.content_public.browser.WebContents;
import org.chromium.url.GURL;

import java.util.HashSet;
import java.util.Set;

/** Chromium site-settings & profile adapter for Control Center (Shield, Darken, Desktop, Pin, App). */
@NullMarked
public final class BoneSiteControls {
    public static final class AppHandler {
        public final String appName;
        public final Runnable launch;

        AppHandler(String appName, Runnable launch) {
            this.appName = appName;
            this.launch = launch;
        }
    }

    public static final class State {
        public final boolean hasWebPage, adShieldOn, darkenSitesOn, desktopSiteOn, pinned;

        State(boolean hasWebPage, boolean adShieldOn, boolean darken, boolean desktop, boolean pin) {
            this.hasWebPage = hasWebPage;
            this.adShieldOn = adShieldOn;
            this.darkenSitesOn = darken;
            this.desktopSiteOn = desktop;
            this.pinned = pin;
        }
    }

    private BoneSiteControls() {}

    public static @Nullable Profile resolveProfile(ChromeActivity activity, @Nullable Tab tab) {
        if (tab != null && !tab.isDestroyed()) return tab.getProfile();
        return activity.areTabModelsInitialized()
                ? activity.getTabModelSelector().getCurrentModel().getProfile()
                : null;
    }

    public static boolean isWebPage(@Nullable Tab tab) {
        return tab != null
                && !tab.isDestroyed()
                && !tab.isClosing()
                && !BoneBrowser.isEmptyState(tab)
                && !tab.isNativePage()
                && tab.getUrl().isValid()
                && !UrlUtilities.isNtpUrl(tab.getUrl());
    }

    public static boolean isAdShieldActive(@Nullable Tab tab) {
        if (!isWebPage(tab) || tab == null || tab.getProfile() == null) return true;
        return WebsitePreferenceBridge.getContentSetting(
                        tab.getProfile(), ContentSettingsType.ADS, tab.getUrl(), tab.getUrl())
                != ContentSetting.ALLOW;
    }

    public static State readState(ChromeActivity activity, @Nullable Tab tab) {
        Profile profile = resolveProfile(activity, tab);
        boolean hasWebPage = isWebPage(tab);
        Profile base = profile != null ? profile.getOriginalProfile() : null;
        return new State(
                hasWebPage,
                isAdShieldActive(tab),
                base != null && WebContentsDarkModeController.isGlobalUserSettingsEnabled(base),
                hasWebPage && tab != null && TabUtils.isUsingDesktopUserAgent(tab.getWebContents()),
                hasWebPage && tab != null && BonePinStore.isTabPinned(tab));
    }

    public static void toggleAdShield(ChromeActivity activity, @Nullable Tab tab) {
        Profile profile = resolveProfile(activity, tab);
        if (profile == null || tab == null || tab.isDestroyed()) return;
        GURL url = tab.getUrl();
        @ContentSetting
        int cur = WebsitePreferenceBridge.getContentSetting(profile, ContentSettingsType.ADS, url, url);
        WebsitePreferenceBridge.setContentSettingDefaultScope(
                profile,
                ContentSettingsType.ADS,
                url,
                url,
                cur != ContentSetting.ALLOW ? ContentSetting.ALLOW : ContentSetting.BLOCK);
        tab.reload();
    }

    public static void toggleDarkenSites(ChromeActivity activity, @Nullable Tab tab) {
        Profile profile = resolveProfile(activity, tab);
        if (profile == null) return;
        Profile base = profile.getOriginalProfile();
        WebContentsDarkModeController.setGlobalUserSettings(
                base, !WebContentsDarkModeController.isGlobalUserSettingsEnabled(base));
        WebContents wc = tab != null && !tab.isDestroyed() ? tab.getWebContents() : null;
        if (wc != null) wc.notifyRendererPreferenceUpdate();
    }

    public static void toggleDesktopSite(ChromeActivity activity, @Nullable Tab tab) {
        Profile profile = resolveProfile(activity, tab);
        if (profile == null || tab == null || tab.getWebContents() == null) return;
        boolean next = !tab.getWebContents().getNavigationController().getUseDesktopUserAgent();
        DesktopSiteUtils.setRequestDesktopSiteContentSettingsForUrl(profile, tab.getUrl(), next);
        TabUtils.switchUserAgent(tab, next);
    }

    public static void togglePinTab(@Nullable Tab tab) {
        BonePinStore.togglePin(tab);
    }

    public static @Nullable AppHandler resolveInstalledApp(ChromeActivity activity, GURL url) {
        String spec = url.getSpec();
        if (!spec.startsWith("http://") && !spec.startsWith("https://")) return null;
        PackageManager pm = activity.getPackageManager();
        Intent generic =
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.invalid/"))
                        .addCategory(Intent.CATEGORY_BROWSABLE);
        Set<String> browserPkgs = new HashSet<>();
        browserPkgs.add(activity.getPackageName());
        for (ResolveInfo ri : pm.queryIntentActivities(generic, PackageManager.MATCH_ALL)) {
            if (ri.activityInfo != null) browserPkgs.add(ri.activityInfo.packageName);
        }
        Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(spec)).addCategory(Intent.CATEGORY_BROWSABLE);
        for (ResolveInfo ri : pm.queryIntentActivities(view, PackageManager.MATCH_DEFAULT_ONLY)) {
            if (ri.activityInfo == null || browserPkgs.contains(ri.activityInfo.packageName)) continue;
            CharSequence label = ri.loadLabel(pm);
            Intent launch =
                    new Intent(Intent.ACTION_VIEW, Uri.parse(spec))
                            .addCategory(Intent.CATEGORY_BROWSABLE)
                            .setPackage(ri.activityInfo.packageName)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER);
            return new AppHandler(
                    !TextUtils.isEmpty(label) ? label.toString() : "App",
                    () -> {
                        try {
                            activity.startActivity(launch);
                        } catch (ActivityNotFoundException ignored) {
                        }
                    });
        }
        return null;
    }
}
