// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.qr;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.net.wifi.WifiNetworkSuggestion;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.chromium.base.Log;
import org.chromium.bone.qr.BoneQrPayloadParser.ContactPayload;
import org.chromium.bone.qr.BoneQrPayloadParser.WifiPayload;
import org.chromium.bone.ui.BoneFormatters;
import org.chromium.bone.ui.BoneIconDrawable.Glyph;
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

/** Frosted floating-card sheet for QR scan results, composed on {@link BoneSheetHost.Mode#FLOATING_CARD}. */
@NullMarked
public final class BoneQrSheet {
    private static final String TAG = "BoneQrSheet";
    private static final int CARD_FILL = 0xF0151519;
    private static final int BADGE_NEUTRAL_BG = 0x18FFFFFF, BADGE_NEUTRAL_TEXT = 0xFFD4D4DC;
    private static final int BADGE_SAME_BG = 0x2634D399, BADGE_SAME_TEXT = 0xFF6EE7B7;
    private static final int BADGE_WARN_BG = 0x28FBBF24, BADGE_WARN_TEXT = 0xFFFBBF24;

    public interface Host {
        void openInNewTab(String url);
        void openInCurrentTab(String url);
        void switchToTab(Tab tab);
        void openSearch(String query);
        void copyUrl(GURL url);
        void copyText(String label, String text, boolean sensitive);
        void rescan();
    }

    private static final class Spec {
        final String badge, primaryLabel, secLeftLabel;
        final Runnable onPrimary, onSecLeft, onRescan;
        int badgeBg = BADGE_NEUTRAL_BG, badgeInk = BADGE_NEUTRAL_TEXT;
        @Nullable String headline, detail, maskedSecret, secRightLabel;
        @Nullable Runnable onSecRight;
        boolean headlineElideStart, detailScrollable;

        Spec(String badge, String pri, Runnable onPri, String secL, Runnable onSecL, Runnable rescan) {
            this.badge = badge;
            this.primaryLabel = pri;
            this.onPrimary = onPri;
            this.secLeftLabel = secL;
            this.onSecLeft = onSecL;
            this.onRescan = rescan;
        }

        Spec badgeStyle(int bg, int ink) { badgeBg = bg; badgeInk = ink; return this; }
        Spec headline(@Nullable String h, boolean elideStart) { headline = h; headlineElideStart = elideStart; return this; }
        Spec detail(@Nullable String d, boolean scrollable) { detail = d; detailScrollable = scrollable; return this; }
        Spec secret(@Nullable String s) { maskedSecret = s; return this; }
        Spec secRight(String label, Runnable act) { secRightLabel = label; onSecRight = act; return this; }
    }

    private final Activity mActivity;
    private final BoneTheme mTheme;
    private final BoneSheetHost mSheetHost;

    public static @Nullable BoneQrSheet show(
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
                new BoneQrSheet(
                        activity,
                        specForPayload(activity, trimmed, currentTab, currentModel, isCurrentEmptyState, host));
        sheet.mSheetHost.show();
        return sheet;
    }

    public void dismiss() {
        mSheetHost.dismissImmediate();
    }

    @SuppressLint("SetTextI18n")
    private BoneQrSheet(Activity activity, Spec spec) {
        mActivity = activity;
        mTheme = BoneTheme.of(activity, true, false);

        ScrollView[] scrollRef = new ScrollView[1];
        mSheetHost =
                new BoneSheetHost(
                        activity,
                        mTheme,
                        BoneSheetHost.Mode.FLOATING_CARD,
                        true,
                        CARD_FILL,
                        new BoneSheetHost.Delegate() {
                            @Override
                            public @Nullable ScrollView activeScrollView() {
                                return scrollRef[0];
                            }
                        });

        LinearLayout body = BoneUiKit.col(activity);
        body.setPadding(mTheme.dp(20), mTheme.dp(4), mTheme.dp(20), mTheme.dp(20));

        LinearLayout topRow = BoneUiKit.row(activity, Gravity.CENTER_VERTICAL);
        TextView badge =
                BoneUiKit.singleLineText(activity, spec.badge, 12f, spec.badgeInk, BoneTheme.TYPE_MEDIUM_BOLD);
        badge.setPadding(mTheme.dp(10), mTheme.dp(5), mTheme.dp(10), mTheme.dp(5));
        badge.setBackground(BoneSurfaces.roundedRect(spec.badgeBg, mTheme.dp(999)));
        LinearLayout.LayoutParams bLp = BoneUiKit.lp(-2, -2);
        bLp.setMarginEnd(mTheme.dp(8));
        topRow.addView(badge, bLp);
        topRow.addView(new View(activity), BoneUiKit.lpWeight(0, 1, 1f));

        LinearLayout.LayoutParams rsLp = BoneUiKit.lp(mTheme.dp(36), mTheme.dp(36));
        rsLp.setMarginEnd(mTheme.dp(8));
        topRow.addView(
                BoneUiKit.iconCircleButton(
                        activity, mTheme, Glyph.QR_SCAN_CORNERS, 0xFFD4D4DC, 0x14FFFFFF,
                        36, 18, "Scan again", () -> dismissAndRun(spec.onRescan)),
                rsLp);
        topRow.addView(
                BoneUiKit.iconCircleButton(
                        activity, mTheme, Glyph.CLOSE, 0xFFD4D4DC, 0x14FFFFFF,
                        36, 16, "Close", () -> mSheetHost.dismissAnimated(null)),
                BoneUiKit.lp(mTheme.dp(36), mTheme.dp(36)));
        body.addView(topRow, BoneUiKit.lp(-1, -2));

        if (!TextUtils.isEmpty(spec.headline)) {
            TextView hl = BoneUiKit.text(activity, spec.headline, 20f, 0xFFF6F6F8, BoneTheme.TYPE_MEDIUM_BOLD);
            hl.setMaxLines(2);
            hl.setEllipsize(spec.headlineElideStart ? TextUtils.TruncateAt.START : TextUtils.TruncateAt.END);
            addWithTopMargin(body, hl, -2, 14);
        }

        if (!TextUtils.isEmpty(spec.detail)) {
            TextView dt =
                    BoneUiKit.text(
                            activity, spec.detail, spec.detailScrollable ? 14.5f : 13.5f, 0xFFA6A6B0,
                            BoneTheme.TYPE_REGULAR);
            dt.setLineSpacing(mTheme.dp(2), 1f);
            if (!spec.detailScrollable) {
                dt.setMaxLines(3);
                dt.setEllipsize(TextUtils.TruncateAt.END);
                addWithTopMargin(body, dt, -2, 6);
            } else {
                ScrollView sv = new MaxHeightScrollView(activity, mTheme.dp(160));
                sv.setVerticalScrollBarEnabled(false);
                sv.addView(dt, new ScrollView.LayoutParams(-1, -2));
                scrollRef[0] = sv;
                addWithTopMargin(body, sv, -2, 12);
            }
        }

        if (!TextUtils.isEmpty(spec.maskedSecret)) {
            boolean[] revealed = {false};
            TextView sec =
                    BoneUiKit.text(
                            activity, "Password: ••••••••  (Tap to reveal)", 13.5f, 0xFFD4D4DC,
                            BoneTheme.TYPE_MONO);
            sec.setPadding(mTheme.dp(12), mTheme.dp(10), mTheme.dp(12), mTheme.dp(10));
            sec.setBackground(BoneSurfaces.rippleRounded(0x14FFFFFF, mTheme.ripple, mTheme.dp(12)));
            BoneUiKit.onClickHaptic(
                    sec,
                    () -> {
                        revealed[0] = !revealed[0];
                        sec.setText(
                                revealed[0]
                                        ? "Password: " + spec.maskedSecret
                                        : "Password: ••••••••  (Tap to reveal)");
                    });
            addWithTopMargin(body, sec, -2, 10);
        }

        addWithTopMargin(body, makeActionButton(spec.primaryLabel, true, () -> dismissAndRun(spec.onPrimary)), mTheme.dp(48), 18);

        LinearLayout secRow = BoneUiKit.row(activity, Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams slLp = BoneUiKit.lpWeight(0, mTheme.dp(44), 1f);
        boolean hasRight = spec.secRightLabel != null && spec.onSecRight != null;
        if (hasRight) slLp.setMarginEnd(mTheme.dp(8));
        secRow.addView(makeActionButton(spec.secLeftLabel, false, () -> dismissAndRun(spec.onSecLeft)), slLp);
        if (hasRight) {
            secRow.addView(
                    makeActionButton(spec.secRightLabel, false, () -> dismissAndRun(spec.onSecRight)),
                    BoneUiKit.lpWeight(0, mTheme.dp(44), 1f));
        }
        addWithTopMargin(body, secRow, -2, 10);
        mSheetHost.sheetContainer().addView(body, BoneUiKit.lp(-1, -2));
    }

    private void addWithTopMargin(LinearLayout parent, View child, int heightPx, int topMarginDp) {
        LinearLayout.LayoutParams lp = BoneUiKit.lp(-1, heightPx);
        lp.topMargin = mTheme.dp(topMarginDp);
        parent.addView(child, lp);
    }

    private TextView makeActionButton(String label, boolean primary, Runnable action) {
        TextView btn =
                BoneUiKit.singleLineText(
                        mActivity,
                        label,
                        primary ? 15f : 14f,
                        primary ? 0xFF141418 : 0xFFF2F2F5,
                        primary ? BoneTheme.TYPE_MEDIUM_BOLD : BoneTheme.TYPE_MEDIUM);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(mTheme.dp(14), 0, mTheme.dp(14), 0);
        btn.setBackground(
                primary
                        ? BoneSurfaces.rippleRounded(0xFFF4F4F6, 0x26000000, mTheme.dp(16))
                        : BoneSurfaces.rippleRoundedBordered(
                                0x18FFFFFF, 0x1FFFFFFF, mTheme.hairlinePx(), 0x28FFFFFF, mTheme.dp(16)));
        BoneUiKit.onClickHaptic(btn, action);
        return btn;
    }

    private void dismissAndRun(Runnable action) {
        mSheetHost.dismissAnimated(
                () -> {
                    if (!mActivity.isFinishing() && !mActivity.isDestroyed()) action.run();
                });
    }

    // ---------------------------------------------------------------------------------------
    // Payload classification.

    private static Spec specForPayload(
            Activity activity,
            String trimmed,
            @Nullable Tab currentTab,
            @Nullable TabModel currentModel,
            boolean isCurrentEmptyState,
            Host host) {
        GURL webUrl = parseWebUrl(trimmed);
        if (webUrl != null) return webUrlSpec(webUrl, currentTab, currentModel, isCurrentEmptyState, host);
        WifiPayload wifi = BoneQrPayloadParser.parseWifi(trimmed);
        if (wifi != null) return wifiSpec(activity, wifi, host);
        ContactPayload contact = BoneQrPayloadParser.parseContact(trimmed);
        if (contact != null) return contactSpec(activity, contact, trimmed, host);
        Spec external = externalUriSpec(activity, trimmed, host);
        if (external != null) return external;
        return new Spec(
                        "Text",
                        "Search",
                        () -> host.openSearch(trimmed),
                        "Copy text",
                        () -> host.copyText("QR text", trimmed, false),
                        host::rescan)
                .detail(trimmed, true);
    }

    private static Spec webUrlSpec(
            GURL scanned,
            @Nullable Tab currentTab,
            @Nullable TabModel currentModel,
            boolean isEmpty,
            Host host) {
        String spec = scanned.getSpec();
        String hostLabel = BoneFormatters.stripWww(scanned.getHost());
        if (hostLabel.isEmpty()) hostLabel = spec;
        boolean insecure = "http".equalsIgnoreCase(scanned.getScheme());
        String detail = buildUrlDetail(scanned, insecure);
        boolean hasLive =
                currentTab != null
                        && !isEmpty
                        && !currentTab.isNativePage()
                        && UrlUtilities.isHttpOrHttps(currentTab.getUrl());

        if (hasLive && samePage(currentTab.getUrl(), scanned)) {
            return new Spec(
                            insecure ? "Already on this page · HTTP" : "Already on this page",
                            "Reload page", () -> host.openInCurrentTab(spec),
                            "Open in new tab", () -> host.openInNewTab(spec), host::rescan)
                    .badgeStyle(insecure ? BADGE_WARN_BG : BADGE_SAME_BG, insecure ? BADGE_WARN_TEXT : BADGE_SAME_TEXT)
                    .headline(hostLabel, true).detail(detail, false)
                    .secRight("Copy link", () -> host.copyUrl(scanned));
        }

        Tab existing = findMatchingTab(currentModel, currentTab, scanned);
        if (existing != null) {
            return new Spec(
                            insecure ? "Open in another tab · HTTP" : "Open in another tab",
                            "Switch to tab", () -> host.switchToTab(existing),
                            "Open in new tab", () -> host.openInNewTab(spec), host::rescan)
                    .badgeStyle(insecure ? BADGE_WARN_BG : BADGE_SAME_BG, insecure ? BADGE_WARN_TEXT : BADGE_SAME_TEXT)
                    .headline(hostLabel, true).detail(detail, false)
                    .secRight("Copy link", () -> host.copyUrl(scanned));
        }

        if (currentTab == null || isEmpty) {
            return new Spec(
                            insecure ? "Not secure · HTTP" : "Link",
                            "Open", () -> host.openInNewTab(spec),
                            "Copy link", () -> host.copyUrl(scanned), host::rescan)
                    .badgeStyle(insecure ? BADGE_WARN_BG : BADGE_NEUTRAL_BG, insecure ? BADGE_WARN_TEXT : BADGE_NEUTRAL_TEXT)
                    .headline(hostLabel, true).detail(detail, false);
        }

        boolean sameSite =
                hasLive
                        && BoneQrPayloadParser.sameHost(
                                currentTab.getUrl().getHost(), currentTab.getUrl().getPort(),
                                scanned.getHost(), scanned.getPort());
        return new Spec(
                        insecure
                                ? (sameSite ? "Same site · HTTP" : "Not secure · HTTP")
                                : (sameSite ? "Same site" : "Link"),
                        "Open in new tab", () -> host.openInNewTab(spec),
                        "Open here", () -> host.openInCurrentTab(spec), host::rescan)
                .badgeStyle(
                        insecure ? BADGE_WARN_BG : (sameSite ? BADGE_SAME_BG : BADGE_NEUTRAL_BG),
                        insecure ? BADGE_WARN_TEXT : (sameSite ? BADGE_SAME_TEXT : BADGE_NEUTRAL_TEXT))
                .headline(hostLabel, true)
                .detail(sameSite && detail == null ? "/" : detail, false)
                .secRight("Copy link", () -> host.copyUrl(scanned));
    }

    private static Spec wifiSpec(Activity activity, WifiPayload wifi, Host host) {
        StringBuilder badge = new StringBuilder("Wi-Fi");
        if (!wifi.securityLabel.isEmpty()) badge.append(" · ").append(wifi.securityLabel);
        if (wifi.hidden) badge.append(" · Hidden");
        boolean hasPw = !wifi.password.isEmpty();
        return new Spec(
                        badge.toString(),
                        "Add network",
                        () -> launchWifiAdd(activity, wifi, host),
                        hasPw ? "Copy password" : "Copy name",
                        () -> host.copyText(
                                hasPw ? "Wi-Fi password" : "Wi-Fi network",
                                hasPw ? wifi.password : wifi.ssid,
                                hasPw),
                        host::rescan)
                .headline(wifi.ssid, false)
                .detail(hasPw ? null : "Open network · No password", false)
                .secret(hasPw ? wifi.password : null);
    }

    private static void launchWifiAdd(Activity activity, WifiPayload wifi, Host host) {
        try {
            if (!"WEP".equals(wifi.type)) {
                WifiNetworkSuggestion.Builder b = new WifiNetworkSuggestion.Builder().setSsid(wifi.ssid);
                if (wifi.hidden) b.setIsHiddenSsid(true);
                if (!wifi.password.isEmpty()) {
                    if ("SAE".equals(wifi.type) || "WPA3".equals(wifi.type)) b.setWpa3Passphrase(wifi.password);
                    else b.setWpa2Passphrase(wifi.password);
                }
                ArrayList<WifiNetworkSuggestion> list = new ArrayList<>(1);
                list.add(b.build());
                activity.startActivity(
                        new Intent(Settings.ACTION_WIFI_ADD_NETWORKS)
                                .putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, list));
                return;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "ACTION_WIFI_ADD_NETWORKS unavailable", e);
        }
        if (!wifi.password.isEmpty()) host.copyText("Wi-Fi password", wifi.password, true);
        startActivitySafely(activity, new Intent(Settings.ACTION_WIFI_SETTINGS));
    }

    private static Spec contactSpec(Activity activity, ContactPayload c, String raw, Host host) {
        String headline =
                !c.name.isEmpty()
                        ? c.name
                        : (!c.org.isEmpty() ? c.org : (!c.phone.isEmpty() ? c.phone : c.email));
        StringBuilder details = new StringBuilder();
        for (String field : new String[] {c.org, c.phone, c.email}) {
            if (!field.isEmpty() && !field.equals(headline)) {
                if (details.length() > 0) details.append('\n');
                details.append(field);
            }
        }
        String copyBody = details.length() > 0 ? headline + "\n" + details : raw;
        return new Spec(
                        "Contact",
                        "Add contact",
                        () -> {
                            Intent i =
                                    new Intent(ContactsContract.Intents.Insert.ACTION)
                                            .setType(ContactsContract.RawContacts.CONTENT_TYPE);
                            if (!c.name.isEmpty()) i.putExtra(ContactsContract.Intents.Insert.NAME, c.name);
                            if (!c.phone.isEmpty()) i.putExtra(ContactsContract.Intents.Insert.PHONE, c.phone);
                            if (!c.email.isEmpty()) i.putExtra(ContactsContract.Intents.Insert.EMAIL, c.email);
                            if (!c.org.isEmpty()) i.putExtra(ContactsContract.Intents.Insert.COMPANY, c.org);
                            startActivitySafely(activity, i);
                        },
                        "Copy",
                        () -> host.copyText("Contact", copyBody, false),
                        host::rescan)
                .headline(headline, false)
                .detail(details.length() > 0 ? details.toString() : null, false);
    }

    private static @Nullable Spec externalUriSpec(Activity activity, String trimmed, Host host) {
        String scheme = BoneQrPayloadParser.safeExternalScheme(trimmed);
        if (scheme == null) return null;
        int colon = trimmed.indexOf(':');
        switch (scheme) {
            case "mailto": {
                Uri uri = Uri.parse(trimmed);
                String ssp = uri.getSchemeSpecificPart();
                int q = ssp != null ? ssp.indexOf('?') : -1;
                String addr = ssp == null ? "" : (q >= 0 ? ssp.substring(0, q) : ssp).trim();
                if (addr.isEmpty()) return null;
                String subj = BoneQrPayloadParser.queryParam(trimmed, "subject");
                Intent intent = new Intent(Intent.ACTION_SENDTO, uri);
                return new Spec("Email", "Compose email", () -> startActivitySafely(activity, intent),
                                "Copy email", () -> host.copyText("Email", addr, false), host::rescan)
                        .headline(addr, false)
                        .detail(subj != null && !subj.isEmpty() ? "Subject: " + subj : null, false);
            }
            case "tel": {
                String num = Uri.decode(trimmed.substring(colon + 1)).trim();
                if (num.isEmpty()) return null;
                Intent intent = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(num)));
                return new Spec("Phone", "Dial number", () -> startActivitySafely(activity, intent),
                                "Copy number", () -> host.copyText("Phone number", num, false), host::rescan)
                        .headline(num, false);
            }
            case "sms":
            case "smsto": {
                String rest = trimmed.substring(colon + 1);
                String recipient, body = "";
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
                String copyTarget = body.isEmpty() ? recipient : body;
                Intent intent = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + recipient));
                if (!body.isEmpty()) intent.putExtra("sms_body", body);
                return new Spec("Message", "Send message", () -> startActivitySafely(activity, intent),
                                "Copy", () -> host.copyText("Message", copyTarget, false), host::rescan)
                        .headline(recipient, false)
                        .detail(body.isEmpty() ? null : body, false);
            }
            case "geo": {
                String coords = Uri.decode(trimmed.substring(colon + 1)).trim();
                if (coords.isEmpty()) return null;
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(trimmed));
                return new Spec("Location", "Open in Maps", () -> startActivitySafely(activity, intent),
                                "Copy", () -> host.copyText("Location", coords, false), host::rescan)
                        .headline(coords, false);
            }
            default: {
                Intent intent =
                        new Intent(Intent.ACTION_VIEW, Uri.parse(trimmed))
                                .addCategory(Intent.CATEGORY_BROWSABLE)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                PackageManager pm = activity.getPackageManager();
                ResolveInfo r = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
                if (r == null || r.activityInfo == null
                        || activity.getPackageName().equals(r.activityInfo.packageName)) {
                    return null;
                }
                CharSequence rawLabel = r.loadLabel(pm);
                String appName = rawLabel != null ? rawLabel.toString().trim() : "";
                return new Spec(
                                "App link",
                                appName.isEmpty() ? "Open app" : "Open in " + appName,
                                () -> startActivitySafely(activity, intent),
                                "Copy",
                                () -> host.copyText("Link", trimmed, false),
                                host::rescan)
                        .headline(appName.isEmpty() ? scheme + "://" : appName, false)
                        .detail(trimmed, false);
            }
        }
    }

    private static @Nullable GURL parseWebUrl(String trimmed) {
        if (BoneQrPayloadParser.containsWhitespace(trimmed)) return null;
        GURL direct = new GURL(trimmed);
        if (direct.isValid() && UrlUtilities.isHttpOrHttps(direct) && !direct.getHost().isEmpty()) {
            return direct;
        }
        if (trimmed.toLowerCase(Locale.ROOT).startsWith("www.") && trimmed.indexOf('.', 4) > 4) {
            GURL upgraded = new GURL("https://" + trimmed);
            if (upgraded.isValid() && UrlUtilities.isHttpOrHttps(upgraded) && !upgraded.getHost().isEmpty()) {
                return upgraded;
            }
        }
        return null;
    }

    private static @Nullable String buildUrlDetail(GURL url, boolean insecure) {
        String path = url.getPath(), query = url.getQuery(), ref = url.getRef();
        StringBuilder sb = new StringBuilder();
        if (insecure) {
            sb.append("http://").append(url.getHost());
            if (!url.getPort().isEmpty()) sb.append(':').append(url.getPort());
        } else if (!url.getPort().isEmpty()) {
            sb.append(':').append(url.getPort());
        }
        if (path.length() > 1) sb.append(path);
        else if (!query.isEmpty() || !ref.isEmpty()) sb.append('/');
        if (!query.isEmpty()) sb.append('?').append(query);
        if (!ref.isEmpty()) sb.append('#').append(ref);
        return sb.length() > 0 ? sb.toString() : null;
    }

    private static boolean samePage(GURL a, GURL b) {
        return a.equals(b)
                || (BoneQrPayloadParser.sameHost(a.getHost(), a.getPort(), b.getHost(), b.getPort())
                        && BoneQrPayloadParser.normalizePath(a.getPath())
                                .equals(BoneQrPayloadParser.normalizePath(b.getPath()))
                        && a.getQuery().equals(b.getQuery())
                        && a.getRef().equals(b.getRef()));
    }

    private static @Nullable Tab findMatchingTab(
            @Nullable TabModel model, @Nullable Tab currentTab, GURL target) {
        if (model == null) return null;
        for (int i = 0; i < model.getCount(); i++) {
            Tab tab = model.getTabAt(i);
            if (tab != null && tab != currentTab && !tab.isClosing() && !tab.isNativePage()
                    && UrlUtilities.isHttpOrHttps(tab.getUrl()) && samePage(tab.getUrl(), target)) {
                return tab;
            }
        }
        return null;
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
        protected void onMeasure(int wSpec, int hSpec) {
            super.onMeasure(wSpec, MeasureSpec.makeMeasureSpec(mMaxHeightPx, MeasureSpec.AT_MOST));
        }
    }
}
