// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.data;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.text.TextUtils;

import org.chromium.bone.BoneBrowser;
import org.chromium.bone.BonePinStore;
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
import java.util.List;
import java.util.Set;

/**
 * Chromium site-settings & profile adapter for Control Center (Ad Shield, Darken Sites, Desktop
 * mode, Pin tab, and non-browser Open-in-App resolution). Keeps Chromium service calls out of the
 * Control Center presentation layer.
 */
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
        public final boolean hasWebPage;
        public final boolean adShieldOn;
        public final boolean darkenSitesOn;
        public final boolean desktopSiteOn;
        public final boolean pinned;

        State(
                boolean hasWebPage,
                boolean adShieldOn,
                boolean darkenSitesOn,
                boolean desktopSiteOn,
                boolean pinned) {
            this.hasWebPage = hasWebPage;
            this.adShieldOn = adShieldOn;
            this.darkenSitesOn = darkenSitesOn;
            this.desktopSiteOn = desktopSiteOn;
            this.pinned = pinned;
        }
    }

    private BoneSiteControls() {}

    public static @Nullable Profile resolveProfile(ChromeActivity activity, @Nullable Tab tab) {
        if (tab != null && !tab.isDestroyed()) return tab.getProfile();
        if (activity.areTabModelsInitialized()) {
            return activity.getTabModelSelector().getCurrentModel().getProfile();
        }
        return null;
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
        if (!isWebPage(tab) || tab == null) return true;
        Profile profile = tab.getProfile();
        if (profile == null) return true;
        @ContentSetting
        int setting =
                WebsitePreferenceBridge.getContentSetting(
                        profile, ContentSettingsType.ADS, tab.getUrl(), tab.getUrl());
        return setting != ContentSetting.ALLOW;
    }

    public static State readState(ChromeActivity activity, @Nullable Tab tab) {
        Profile profile = resolveProfile(activity, tab);
        boolean hasWebPage = isWebPage(tab);
        boolean adActive = isAdShieldActive(tab);
        Profile baseProfile = profile != null ? profile.getOriginalProfile() : null;
        boolean darkOn =
                baseProfile != null
                        && WebContentsDarkModeController.isGlobalUserSettingsEnabled(baseProfile);
        boolean desktopOn =
                hasWebPage && tab != null && TabUtils.isUsingDesktopUserAgent(tab.getWebContents());
        boolean pinned = hasWebPage && tab != null && BonePinStore.isTabPinned(tab);
        return new State(hasWebPage, adActive, darkOn, desktopOn, pinned);
    }

    public static void toggleAdShield(ChromeActivity activity, @Nullable Tab tab) {
        Profile profile = resolveProfile(activity, tab);
        if (profile == null || tab == null || tab.isDestroyed()) return;
        GURL url = tab.getUrl();
        @ContentSetting
        int cur = WebsitePreferenceBridge.getContentSetting(profile, ContentSettingsType.ADS, url, url);
        @ContentSetting
        int next = cur != ContentSetting.ALLOW ? ContentSetting.ALLOW : ContentSetting.BLOCK;
        WebsitePreferenceBridge.setContentSettingDefaultScope(
                profile, ContentSettingsType.ADS, url, url, next);
        tab.reload();
    }

    public static void toggleDarkenSites(ChromeActivity activity, @Nullable Tab tab) {
        Profile profile = resolveProfile(activity, tab);
        if (profile == null) return;
        Profile baseProfile = profile.getOriginalProfile();
        boolean cur = WebContentsDarkModeController.isGlobalUserSettingsEnabled(baseProfile);
        WebContentsDarkModeController.setGlobalUserSettings(baseProfile, !cur);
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
        if (tab == null || tab.isDestroyed() || tab.isIncognitoBranded()) return;
        BonePinStore.Pin existing = BonePinStore.findByTabId(tab.getId());
        if (existing != null) {
            BonePinStore.unpin(existing);
        } else {
            BonePinStore.pinTab(tab);
        }
    }

    /** Returns an installed non-browser Android app capable of handling {@code url}, if any. */
    public static @Nullable AppHandler resolveInstalledApp(ChromeActivity activity, GURL url) {
        String spec = url.getSpec();
        if (!spec.startsWith("http://") && !spec.startsWith("https://")) return null;
        PackageManager pm = activity.getPackageManager();
        Intent genericHttp = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.invalid/"));
        genericHttp.addCategory(Intent.CATEGORY_BROWSABLE);
        List<ResolveInfo> browsers =
                pm.queryIntentActivities(genericHttp, PackageManager.MATCH_ALL);
        Set<String> browserPkgs = new HashSet<>();
        browserPkgs.add(activity.getPackageName());
        for (ResolveInfo ri : browsers) {
            if (ri.activityInfo != null) browserPkgs.add(ri.activityInfo.packageName);
        }

        Intent viewIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(spec));
        viewIntent.addCategory(Intent.CATEGORY_BROWSABLE);
        List<ResolveInfo> handlers =
                pm.queryIntentActivities(viewIntent, PackageManager.MATCH_DEFAULT_ONLY);
        for (ResolveInfo ri : handlers) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (browserPkgs.contains(pkg)) continue;
            CharSequence label = ri.loadLabel(pm);
            String appName = !TextUtils.isEmpty(label) ? label.toString() : "App";
            Intent launchIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(spec));
            launchIntent.addCategory(Intent.CATEGORY_BROWSABLE);
            launchIntent.setPackage(pkg);
            launchIntent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER);
            return new AppHandler(
                    appName,
                    () -> {
                        try {
                            activity.startActivity(launchIntent);
                        } catch (ActivityNotFoundException ignored) {
                        }
                    });
        }
        return null;
    }
}
