// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.net.Uri;
import android.net.wifi.WifiNetworkSuggestion;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.chromium.base.Log;
import org.chromium.bone.data.BoneQrPayloadParser;
import org.chromium.bone.data.BoneQrPayloadParser.ContactPayload;
import org.chromium.bone.data.BoneQrPayloadParser.WifiPayload;
import org.chromium.bone.ui.BoneFormatters;
import org.chromium.bone.ui.BoneIconDrawable;
import org.chromium.bone.ui.BoneSheetHost;
import org.chromium.bone.ui.BoneSurfaces;
import org.chromium.bone.ui.BoneTheme;
import org.chromium.bone.ui.BoneUiKit;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.chrome.browser.tabmodel.TabModel;
import org.chromium.components.embedder_support.util.UrlUtilities;
import org.chromium.url.GURL;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Bone's frosted floating-card sheet for QR scan results, composed on {@link
 * BoneSheetHost.Mode#FLOATING_CARD} and {@link BoneQrPayloadParser}.
 */
@NullMarked
final class BoneQrSheet {
    private static final String TAG = "BoneQrSheet";

    private static final int CARD_FILL = 0xF0151519;
    private static final int BADGE_NEUTRAL_BG = 0x18FFFFFF;
    private static final int BADGE_NEUTRAL_TEXT = 0xFFD4D4DC;
    private static final int BADGE_SAME_BG = 0x2634D399;
    private static final int BADGE_SAME_TEXT = 0xFF6EE7B7;
    private static final int BADGE_WARN_BG = 0x28FBBF24;
    private static final int BADGE_WARN_TEXT = 0xFFFBBF24;

    interface Host {
        void openInNewTab(String url);

        void openInCurrentTab(String url);

        void switchToTab(Tab tab);

        void openSearch(String query);

        void copyUrl(GURL url);

        void copyText(String label, String text, boolean sensitive);

        void rescan();
    }

    private final Activity mActivity;
    private final BoneTheme mTheme;
    private final BoneSheetHost mSheetHost;
    private final @Nullable ScrollView mDetailScroll;

    static @Nullable BoneQrSheet show(
            Activity activity,
            String rawText,
            @Nullable Tab currentTab,
            @Nullable TabModel currentModel,
            boolean isCurrentEmptyState,
            Host host) {
        if (activity.isFinishing() || activity.isDestroyed()) return null;
        String trimmed = rawText.trim();
        if (trimmed.isEmpty()) return null;
        BoneQrSheet sheet =
                buildForPayload(
                        activity, trimmed, currentTab, currentModel, isCurrentEmptyState, host);
        sheet.mSheetHost.show();
        return sheet;
    }

    void dismiss() {
        mSheetHost.dismissImmediate();
    }

    @SuppressLint("SetTextI18n")
    private BoneQrSheet(
            Activity activity,
            String badgeText,
            int badgeBg,
            int badgeTextColor,
            @Nullable String headline,
            boolean headlineElideStart,
            @Nullable String detail,
            boolean detailScrollable,
            @Nullable String maskedSecret,
            String primaryLabel,
            Runnable onPrimary,
            String secondaryLeftLabel,
            Runnable onSecondaryLeft,
            @Nullable String secondaryRightLabel,
            @Nullable Runnable onSecondaryRight,
            Runnable onRescan) {
        mActivity = activity;
        mTheme = BoneTheme.of(activity, /* dark= */ true, /* incognito= */ false);

        ScrollView[] scrollRef = new ScrollView[1];
        mSheetHost =
                new BoneSheetHost(
                        activity,
                        mTheme,
                        BoneSheetHost.Mode.FLOATING_CARD,
                        /* showDragHandle= */ true,
                        CARD_FILL,
                        new BoneSheetHost.Delegate() {
                            @Override
                            public @Nullable ScrollView activeScrollView() {
                                return scrollRef[0];
                            }
                        });

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(mTheme.dp(20), mTheme.dp(4), mTheme.dp(20), mTheme.dp(20));

        // Top row: badge pill + Rescan & Close circular icon buttons.
        LinearLayout topRow = new LinearLayout(activity);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView badge = new TextView(activity);
        badge.setText(badgeText);
        badge.setTextColor(badgeTextColor);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        badge.setTypeface(BoneTheme.TYPE_MEDIUM_BOLD);
        badge.setSingleLine(true);
        badge.setEllipsize(TextUtils.TruncateAt.END);
        badge.setPadding(mTheme.dp(10), mTheme.dp(5), mTheme.dp(10), mTheme.dp(5));
        badge.setBackground(BoneSurfaces.roundedRect(badgeBg, mTheme.dp(999)));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(-2, -2);
        badgeLp.setMarginEnd(mTheme.dp(8));
        topRow.addView(badge, badgeLp);
        topRow.addView(new View(activity), new LinearLayout.LayoutParams(0, 1, 1f));

        View rescanBtn =
                BoneUiKit.iconCircleButton(
                        activity,
                        mTheme,
                        BoneIconDrawable.Glyph.QR_SCAN_CORNERS,
                        0xFFD4D4DC,
                        0x14FFFFFF,
                        36,
                        18,
                        "Scan again",
                        () -> dismissAndRun(onRescan));
        LinearLayout.LayoutParams rsLp = new LinearLayout.LayoutParams(mTheme.dp(36), mTheme.dp(36));
        rsLp.setMarginEnd(mTheme.dp(8));
        topRow.addView(rescanBtn, rsLp);

        View closeBtn =
                BoneUiKit.iconCircleButton(
                        activity,
                        mTheme,
                        BoneIconDrawable.Glyph.CLOSE,
                        0xFFD4D4DC,
                        0x14FFFFFF,
                        36,
                        16,
                        "Close",
                        () -> mSheetHost.dismissAnimated(null));
        topRow.addView(closeBtn, new LinearLayout.LayoutParams(mTheme.dp(36), mTheme.dp(36)));
        body.addView(topRow, new LinearLayout.LayoutParams(-1, -2));

        // Headline.
        if (!TextUtils.isEmpty(headline)) {
            TextView hl = new TextView(activity);
            hl.setText(headline);
            hl.setTextColor(0xFFF6F6F8);
            hl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
            hl.setTypeface(BoneTheme.TYPE_MEDIUM_BOLD);
            hl.setMaxLines(2);
            hl.setEllipsize(
                    headlineElideStart ? TextUtils.TruncateAt.START : TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams hlLp = new LinearLayout.LayoutParams(-1, -2);
            hlLp.topMargin = mTheme.dp(14);
            body.addView(hl, hlLp);
        }

        // Optional detail block (scrollable for long plain-text payloads).
        if (!TextUtils.isEmpty(detail)) {
            TextView dt = new TextView(activity);
            dt.setText(detail);
            dt.setTextColor(0xFFA6A6B0);
            dt.setTextSize(TypedValue.COMPLEX_UNIT_SP, detailScrollable ? 14.5f : 13.5f);
            dt.setTypeface(BoneTheme.TYPE_REGULAR);
            dt.setLineSpacing(mTheme.dp(2), 1f);
            if (!detailScrollable) {
                dt.setMaxLines(3);
                dt.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams dtLp = new LinearLayout.LayoutParams(-1, -2);
                dtLp.topMargin = mTheme.dp(6);
                body.addView(dt, dtLp);
            } else {
                ScrollView sv = new MaxHeightScrollView(activity, mTheme.dp(160));
                sv.setVerticalScrollBarEnabled(false);
                sv.addView(dt, new ScrollView.LayoutParams(-1, -2));
                scrollRef[0] = sv;
                LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(-1, -2);
                svLp.topMargin = mTheme.dp(12);
                body.addView(sv, svLp);
            }
        }
        mDetailScroll = scrollRef[0];

        // Optional tap-to-reveal masked Wi-Fi password.
        if (!TextUtils.isEmpty(maskedSecret)) {
            boolean[] revealed = {false};
            TextView sec = new TextView(activity);
            sec.setText("Password: ••••••••  (Tap to reveal)");
            sec.setTextColor(0xFFD4D4DC);
            sec.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            sec.setTypeface(BoneTheme.TYPE_MONO);
            sec.setPadding(mTheme.dp(12), mTheme.dp(10), mTheme.dp(12), mTheme.dp(10));
            sec.setBackground(
                    BoneSurfaces.rippleRounded(0x14FFFFFF, mTheme.ripple, mTheme.dp(12)));
            sec.setOnClickListener(
                    v -> {
                        BoneHaptics.tick(v);
                        revealed[0] = !revealed[0];
                        sec.setText(
                                revealed[0]
                                        ? ("Password: " + maskedSecret)
                                        : "Password: ••••••••  (Tap to reveal)");
                    });
            LinearLayout.LayoutParams secLp = new LinearLayout.LayoutParams(-1, -2);
            secLp.topMargin = mTheme.dp(10);
            body.addView(sec, secLp);
        }

        // Primary CTA pill.
        TextView primary = makeActionButton(primaryLabel, true, () -> dismissAndRun(onPrimary));
        LinearLayout.LayoutParams priLp = new LinearLayout.LayoutParams(-1, mTheme.dp(48));
        priLp.topMargin = mTheme.dp(18);
        body.addView(primary, priLp);

        // Secondary 1-up or 2-up action row.
        LinearLayout secRow = new LinearLayout(activity);
        secRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView secLeft =
                makeActionButton(secondaryLeftLabel, false, () -> dismissAndRun(onSecondaryLeft));
        LinearLayout.LayoutParams slLp = new LinearLayout.LayoutParams(0, mTheme.dp(44), 1f);
        if (secondaryRightLabel != null && onSecondaryRight != null) {
            slLp.setMarginEnd(mTheme.dp(8));
        }
        secRow.addView(secLeft, slLp);
        if (secondaryRightLabel != null && onSecondaryRight != null) {
            TextView secRight =
                    makeActionButton(
                            secondaryRightLabel, false, () -> dismissAndRun(onSecondaryRight));
            secRow.addView(secRight, new LinearLayout.LayoutParams(0, mTheme.dp(44), 1f));
        }
        LinearLayout.LayoutParams secRowLp = new LinearLayout.LayoutParams(-1, -2);
        secRowLp.topMargin = mTheme.dp(10);
        body.addView(secRow, secRowLp);

        mSheetHost.sheetContainer().addView(body, new LinearLayout.LayoutParams(-1, -2));
    }

    private TextView makeActionButton(String label, boolean primary, Runnable action) {
        TextView btn = new TextView(mActivity);
        btn.setText(label);
        btn.setGravity(Gravity.CENTER);
        btn.setSingleLine(true);
        btn.setEllipsize(TextUtils.TruncateAt.END);
        btn.setPadding(mTheme.dp(14), 0, mTheme.dp(14), 0);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, primary ? 15f : 14f);
        btn.setTypeface(primary ? BoneTheme.TYPE_MEDIUM_BOLD : BoneTheme.TYPE_MEDIUM);
        btn.setTextColor(primary ? 0xFF141418 : 0xFFF2F2F5);
        btn.setBackground(
                primary
                        ? BoneSurfaces.rippleRounded(0xFFF4F4F6, 0x26000000, mTheme.dp(16))
                        : BoneSurfaces.rippleRoundedBordered(
                                0x18FFFFFF,
                                0x1FFFFFFF,
                                mTheme.hairlinePx(),
                                0x28FFFFFF,
                                mTheme.dp(16)));
        btn.setOnClickListener(
                v -> {
                    BoneHaptics.tick(v);
                    action.run();
                });
        return btn;
    }

    private void dismissAndRun(Runnable action) {
        mSheetHost.dismissAnimated(
                () -> {
                    if (!mActivity.isFinishing() && !mActivity.isDestroyed()) action.run();
                });
    }

    // ---------------------------------------------------------------------------------------
    // Payload classification and sheet factory.

    private static BoneQrSheet buildForPayload(
            Activity activity,
            String trimmed,
            @Nullable Tab currentTab,
            @Nullable TabModel currentModel,
            boolean isCurrentEmptyState,
            Host host) {
        GURL webUrl = parseWebUrl(trimmed);
        if (webUrl != null) {
            return buildWebUrlSheet(
                    activity, webUrl, currentTab, currentModel, isCurrentEmptyState, host);
        }
        WifiPayload wifi = BoneQrPayloadParser.parseWifi(trimmed);
        if (wifi != null) return buildWifiSheet(activity, wifi, host);

        ContactPayload contact = BoneQrPayloadParser.parseContact(trimmed);
        if (contact != null) return buildContactSheet(activity, contact, trimmed, host);

        BoneQrSheet external = tryBuildExternalUriSheet(activity, trimmed, host);
        if (external != null) return external;

        return new BoneQrSheet(
                activity,
                "Text",
                BADGE_NEUTRAL_BG,
                BADGE_NEUTRAL_TEXT,
                null,
                false,
                trimmed,
                true,
                null,
                "Search",
                () -> host.openSearch(trimmed),
                "Copy text",
                () -> host.copyText("QR text", trimmed, false),
                null,
                null,
                host::rescan);
    }

    private static BoneQrSheet buildWebUrlSheet(
            Activity activity,
            GURL scannedUrl,
            @Nullable Tab currentTab,
            @Nullable TabModel currentModel,
            boolean isCurrentEmptyState,
            Host host) {
        String spec = scannedUrl.getSpec();
        String displayHost = BoneFormatters.stripWww(scannedUrl.getHost());
        if (displayHost.isEmpty()) displayHost = spec;
        boolean insecure = "http".equalsIgnoreCase(scannedUrl.getScheme());
        String detail = buildUrlDetail(scannedUrl, insecure);

        boolean hasLiveCurrent =
                currentTab != null
                        && !isCurrentEmptyState
                        && !currentTab.isNativePage()
                        && UrlUtilities.isHttpOrHttps(currentTab.getUrl());

        if (hasLiveCurrent && samePage(currentTab.getUrl(), scannedUrl)) {
            return new BoneQrSheet(
                    activity,
                    insecure ? "Already on this page · HTTP" : "Already on this page",
                    insecure ? BADGE_WARN_BG : BADGE_SAME_BG,
                    insecure ? BADGE_WARN_TEXT : BADGE_SAME_TEXT,
                    displayHost,
                    true,
                    detail,
                    false,
                    null,
                    "Reload page",
                    () -> host.openInCurrentTab(spec),
                    "Open in new tab",
                    () -> host.openInNewTab(spec),
                    "Copy link",
                    () -> host.copyUrl(scannedUrl),
                    host::rescan);
        }

        Tab existingTab = findMatchingTab(currentModel, currentTab, scannedUrl);
        if (existingTab != null) {
            return new BoneQrSheet(
                    activity,
                    insecure ? "Open in another tab · HTTP" : "Open in another tab",
                    insecure ? BADGE_WARN_BG : BADGE_SAME_BG,
                    insecure ? BADGE_WARN_TEXT : BADGE_SAME_TEXT,
                    displayHost,
                    true,
                    detail,
                    false,
                    null,
                    "Switch to tab",
                    () -> host.switchToTab(existingTab),
                    "Open in new tab",
                    () -> host.openInNewTab(spec),
                    "Copy link",
                    () -> host.copyUrl(scannedUrl),
                    host::rescan);
        }

        if (currentTab == null || isCurrentEmptyState) {
            return new BoneQrSheet(
                    activity,
                    insecure ? "Not secure · HTTP" : "Link",
                    insecure ? BADGE_WARN_BG : BADGE_NEUTRAL_BG,
                    insecure ? BADGE_WARN_TEXT : BADGE_NEUTRAL_TEXT,
                    displayHost,
                    true,
                    detail,
                    false,
                    null,
                    "Open",
                    () -> host.openInNewTab(spec),
                    "Copy link",
                    () -> host.copyUrl(scannedUrl),
                    null,
                    null,
                    host::rescan);
        }

        boolean sameSite =
                hasLiveCurrent
                        && BoneQrPayloadParser.sameHost(
                                currentTab.getUrl().getHost(),
                                currentTab.getUrl().getPort(),
                                scannedUrl.getHost(),
                                scannedUrl.getPort());
        if (sameSite && detail == null) detail = "/";
        String badge =
                insecure
                        ? (sameSite ? "Same site · HTTP" : "Not secure · HTTP")
                        : (sameSite ? "Same site" : "Link");
        int badgeBg = insecure ? BADGE_WARN_BG : (sameSite ? BADGE_SAME_BG : BADGE_NEUTRAL_BG);
        int badgeText =
                insecure ? BADGE_WARN_TEXT : (sameSite ? BADGE_SAME_TEXT : BADGE_NEUTRAL_TEXT);

        return new BoneQrSheet(
                activity,
                badge,
                badgeBg,
                badgeText,
                displayHost,
                true,
                detail,
                false,
                null,
                "Open in new tab",
                () -> host.openInNewTab(spec),
                "Open here",
                () -> host.openInCurrentTab(spec),
                "Copy link",
                () -> host.copyUrl(scannedUrl),
                host::rescan);
    }

    private static BoneQrSheet buildWifiSheet(Activity activity, WifiPayload wifi, Host host) {
        StringBuilder badge = new StringBuilder("Wi-Fi");
        if (!wifi.securityLabel.isEmpty()) badge.append(" · ").append(wifi.securityLabel);
        if (wifi.hidden) badge.append(" · Hidden");
        boolean hasPassword = !wifi.password.isEmpty();
        return new BoneQrSheet(
                activity,
                badge.toString(),
                BADGE_NEUTRAL_BG,
                BADGE_NEUTRAL_TEXT,
                wifi.ssid,
                false,
                hasPassword ? null : "Open network · No password",
                false,
                hasPassword ? wifi.password : null,
                "Add network",
                () -> launchWifiAdd(activity, wifi, host),
                hasPassword ? "Copy password" : "Copy name",
                () ->
                        host.copyText(
                                hasPassword ? "Wi-Fi password" : "Wi-Fi network",
                                hasPassword ? wifi.password : wifi.ssid,
                                hasPassword),
                null,
                null,
                host::rescan);
    }

    private static void launchWifiAdd(Activity activity, WifiPayload wifi, Host host) {
        try {
            if (!"WEP".equals(wifi.type)) {
                WifiNetworkSuggestion.Builder builder =
                        new WifiNetworkSuggestion.Builder().setSsid(wifi.ssid);
                if (wifi.hidden) builder.setIsHiddenSsid(true);
                if (!wifi.password.isEmpty()) {
                    if ("SAE".equals(wifi.type) || "WPA3".equals(wifi.type)) {
                        builder.setWpa3Passphrase(wifi.password);
                    } else {
                        builder.setWpa2Passphrase(wifi.password);
                    }
                }
                ArrayList<WifiNetworkSuggestion> list = new ArrayList<>(1);
                list.add(builder.build());
                Intent intent = new Intent(Settings.ACTION_WIFI_ADD_NETWORKS);
                intent.putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, list);
                activity.startActivity(intent);
                return;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "ACTION_WIFI_ADD_NETWORKS unavailable or invalid config", e);
        }
        if (!wifi.password.isEmpty()) host.copyText("Wi-Fi password", wifi.password, true);
        startActivitySafely(activity, new Intent(Settings.ACTION_WIFI_SETTINGS));
    }

    private static BoneQrSheet buildContactSheet(
            Activity activity, ContactPayload contact, String raw, Host host) {
        String headline = !contact.name.isEmpty() ? contact.name : contact.org;
        if (headline.isEmpty()) headline = !contact.phone.isEmpty() ? contact.phone : contact.email;
        StringBuilder details = new StringBuilder();
        if (!contact.org.isEmpty() && !contact.org.equals(headline)) appendLine(details, contact.org);
        if (!contact.phone.isEmpty() && !contact.phone.equals(headline)) {
            appendLine(details, contact.phone);
        }
        if (!contact.email.isEmpty() && !contact.email.equals(headline)) {
            appendLine(details, contact.email);
        }
        String copyBody = details.length() > 0 ? headline + "\n" + details : raw;
        return new BoneQrSheet(
                activity,
                "Contact",
                BADGE_NEUTRAL_BG,
                BADGE_NEUTRAL_TEXT,
                headline,
                false,
                details.length() > 0 ? details.toString() : null,
                false,
                null,
                "Add contact",
                () -> launchAddContact(activity, contact),
                "Copy",
                () -> host.copyText("Contact", copyBody, false),
                null,
                null,
                host::rescan);
    }

    private static void launchAddContact(Activity activity, ContactPayload contact) {
        Intent intent = new Intent(ContactsContract.Intents.Insert.ACTION);
        intent.setType(ContactsContract.RawContacts.CONTENT_TYPE);
        if (!contact.name.isEmpty()) intent.putExtra(ContactsContract.Intents.Insert.NAME, contact.name);
        if (!contact.phone.isEmpty()) {
            intent.putExtra(ContactsContract.Intents.Insert.PHONE, contact.phone);
        }
        if (!contact.email.isEmpty()) {
            intent.putExtra(ContactsContract.Intents.Insert.EMAIL, contact.email);
        }
        if (!contact.org.isEmpty()) {
            intent.putExtra(ContactsContract.Intents.Insert.COMPANY, contact.org);
        }
        startActivitySafely(activity, intent);
    }

    private static @Nullable BoneQrSheet tryBuildExternalUriSheet(
            Activity activity, String trimmed, Host host) {
        String scheme = BoneQrPayloadParser.safeExternalScheme(trimmed);
        if (scheme == null) return null;
        int colon = trimmed.indexOf(':');

        if ("mailto".equals(scheme)) {
            Uri uri = Uri.parse(trimmed);
            String ssp = uri.getSchemeSpecificPart();
            int q = ssp != null ? ssp.indexOf('?') : -1;
            String addr = ssp == null ? "" : (q >= 0 ? ssp.substring(0, q) : ssp).trim();
            if (addr.isEmpty()) return null;
            String subject = BoneQrPayloadParser.queryParam(trimmed, "subject");
            Intent intent = new Intent(Intent.ACTION_SENDTO, uri);
            return new BoneQrSheet(
                    activity,
                    "Email",
                    BADGE_NEUTRAL_BG,
                    BADGE_NEUTRAL_TEXT,
                    addr,
                    false,
                    subject != null && !subject.isEmpty() ? "Subject: " + subject : null,
                    false,
                    null,
                    "Compose email",
                    () -> startActivitySafely(activity, intent),
                    "Copy email",
                    () -> host.copyText("Email", addr, false),
                    null,
                    null,
                    host::rescan);
        }

        if ("tel".equals(scheme)) {
            String number = Uri.decode(trimmed.substring(colon + 1)).trim();
            if (number.isEmpty()) return null;
            Intent intent = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)));
            return new BoneQrSheet(
                    activity,
                    "Phone",
                    BADGE_NEUTRAL_BG,
                    BADGE_NEUTRAL_TEXT,
                    number,
                    false,
                    null,
                    false,
                    null,
                    "Dial number",
                    () -> startActivitySafely(activity, intent),
                    "Copy number",
                    () -> host.copyText("Phone number", number, false),
                    null,
                    null,
                    host::rescan);
        }

        if ("sms".equals(scheme) || "smsto".equals(scheme)) {
            String rest = trimmed.substring(colon + 1);
            String recipient;
            String body = "";
            if ("smsto".equals(scheme)) {
                int sep = rest.indexOf(':');
                recipient = (sep >= 0 ? rest.substring(0, sep) : rest).trim();
                body = sep >= 0 ? rest.substring(sep + 1).trim() : "";
            } else {
                int q = rest.indexOf('?');
                recipient = (q >= 0 ? rest.substring(0, q) : rest).trim();
                String param = BoneQrPayloadParser.queryParam(trimmed, "body");
                if (param != null) body = param;
            }
            if (recipient.isEmpty()) return null;
            String smsBody = body;
            String copyTarget = smsBody.isEmpty() ? recipient : smsBody;
            Intent intent = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + recipient));
            if (!smsBody.isEmpty()) intent.putExtra("sms_body", smsBody);
            return new BoneQrSheet(
                    activity,
                    "Message",
                    BADGE_NEUTRAL_BG,
                    BADGE_NEUTRAL_TEXT,
                    recipient,
                    false,
                    smsBody.isEmpty() ? null : smsBody,
                    false,
                    null,
                    "Send message",
                    () -> startActivitySafely(activity, intent),
                    "Copy",
                    () -> host.copyText("Message", copyTarget, false),
                    null,
                    null,
                    host::rescan);
        }

        if ("geo".equals(scheme)) {
            String coords = Uri.decode(trimmed.substring(colon + 1)).trim();
            if (coords.isEmpty()) return null;
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(trimmed));
            return new BoneQrSheet(
                    activity,
                    "Location",
                    BADGE_NEUTRAL_BG,
                    BADGE_NEUTRAL_TEXT,
                    coords,
                    false,
                    null,
                    false,
                    null,
                    "Open in Maps",
                    () -> startActivitySafely(activity, intent),
                    "Copy",
                    () -> host.copyText("Location", coords, false),
                    null,
                    null,
                    host::rescan);
        }

        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(trimmed));
        intent.addCategory(Intent.CATEGORY_BROWSABLE);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PackageManager pm = activity.getPackageManager();
        ResolveInfo resolved = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
        if (resolved == null
                || resolved.activityInfo == null
                || activity.getPackageName().equals(resolved.activityInfo.packageName)) {
            return null;
        }
        CharSequence rawLabel = resolved.loadLabel(pm);
        String appName = rawLabel != null ? rawLabel.toString().trim() : "";
        return new BoneQrSheet(
                activity,
                "App link",
                BADGE_NEUTRAL_BG,
                BADGE_NEUTRAL_TEXT,
                appName.isEmpty() ? scheme + "://" : appName,
                false,
                trimmed,
                false,
                null,
                appName.isEmpty() ? "Open app" : "Open in " + appName,
                () -> startActivitySafely(activity, intent),
                "Copy",
                () -> host.copyText("Link", trimmed, false),
                null,
                null,
                host::rescan);
    }

    private static @Nullable GURL parseWebUrl(String trimmed) {
        if (BoneQrPayloadParser.containsWhitespace(trimmed)) return null;
        GURL direct = new GURL(trimmed);
        if (direct.isValid() && UrlUtilities.isHttpOrHttps(direct) && !direct.getHost().isEmpty()) {
            return direct;
        }
        if (trimmed.toLowerCase(Locale.ROOT).startsWith("www.") && trimmed.indexOf('.', 4) > 4) {
            GURL upgraded = new GURL("https://" + trimmed);
            if (upgraded.isValid()
                    && UrlUtilities.isHttpOrHttps(upgraded)
                    && !upgraded.getHost().isEmpty()) {
                return upgraded;
            }
        }
        return null;
    }

    private static @Nullable String buildUrlDetail(GURL url, boolean insecure) {
        String path = url.getPath();
        String query = url.getQuery();
        String ref = url.getRef();
        StringBuilder sb = new StringBuilder();
        if (insecure) {
            sb.append("http://").append(url.getHost());
            if (!url.getPort().isEmpty()) sb.append(':').append(url.getPort());
        } else if (!url.getPort().isEmpty()) {
            sb.append(':').append(url.getPort());
        }
        if (path.length() > 1) {
            sb.append(path);
        } else if (!query.isEmpty() || !ref.isEmpty()) {
            sb.append('/');
        }
        if (!query.isEmpty()) sb.append('?').append(query);
        if (!ref.isEmpty()) sb.append('#').append(ref);
        return sb.length() > 0 ? sb.toString() : null;
    }

    private static boolean samePage(GURL a, GURL b) {
        if (a.equals(b)) return true;
        if (!BoneQrPayloadParser.sameHost(a.getHost(), a.getPort(), b.getHost(), b.getPort())) {
            return false;
        }
        return BoneQrPayloadParser.normalizePath(a.getPath())
                        .equals(BoneQrPayloadParser.normalizePath(b.getPath()))
                && a.getQuery().equals(b.getQuery())
                && a.getRef().equals(b.getRef());
    }

    private static @Nullable Tab findMatchingTab(
            @Nullable TabModel model, @Nullable Tab currentTab, GURL target) {
        if (model == null) return null;
        for (int i = 0; i < model.getCount(); i++) {
            Tab tab = model.getTabAt(i);
            if (tab == null || tab == currentTab || tab.isClosing() || tab.isNativePage()) continue;
            GURL tabUrl = tab.getUrl();
            if (UrlUtilities.isHttpOrHttps(tabUrl) && samePage(tabUrl, target)) return tab;
        }
        return null;
    }

    private static void appendLine(StringBuilder sb, String line) {
        if (sb.length() > 0) sb.append('\n');
        sb.append(line);
    }

    private static void startActivitySafely(Activity activity, Intent intent) {
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w(TAG, "No activity to handle QR intent", e);
        }
    }

    private static final class MaxHeightScrollView extends ScrollView {
        private final int mMaxHeightPx;

        MaxHeightScrollView(Context context, int maxHeightPx) {
            super(context);
            mMaxHeightPx = maxHeightPx;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int capped = MeasureSpec.makeMeasureSpec(mMaxHeightPx, MeasureSpec.AT_MOST);
            super.onMeasure(widthMeasureSpec, capped);
        }
    }
}
