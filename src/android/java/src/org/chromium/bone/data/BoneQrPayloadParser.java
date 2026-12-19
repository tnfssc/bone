// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.data;

import org.chromium.bone.ui.BoneFormatters;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Set;

/**
 * Pure-Java parser and security classifier for QR code payloads (Wi-Fi {@code WIFI:...}, Contacts
 * {@code BEGIN:VCARD} / {@code MECARD:}, external URI scheme allow/disallow checks, query parameter
 * extraction, and URL comparison helpers). Unit-tested directly on the host JVM.
 */
@NullMarked
public final class BoneQrPayloadParser {
    /** Schemes that must NEVER be executed via intents or browser navigation from a QR code. */
    public static final Set<String> DISALLOWED_SCHEMES =
            Set.of(
                    "javascript",
                    "data",
                    "file",
                    "content",
                    "chrome",
                    "chrome-native",
                    "chrome-untrusted",
                    "about",
                    "blob",
                    "view-source",
                    "filesystem",
                    "intent",
                    "android-app");

    public static final class WifiPayload {
        public final String ssid;
        public final String password;
        public final String type;
        public final String securityLabel;
        public final boolean hidden;

        public WifiPayload(
                String ssid, String password, String type, String securityLabel, boolean hidden) {
            this.ssid = ssid;
            this.password = password;
            this.type = type;
            this.securityLabel = securityLabel;
            this.hidden = hidden;
        }
    }

    public static final class ContactPayload {
        public final String name;
        public final String phone;
        public final String email;
        public final String org;

        public ContactPayload(String name, String phone, String email, String org) {
            this.name = name;
            this.phone = phone;
            this.email = email;
            this.org = org;
        }
    }

    private BoneQrPayloadParser() {}

    public static boolean containsWhitespace(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) return true;
        }
        return false;
    }

    public static boolean isValidScheme(String scheme) {
        if (scheme.isEmpty() || !Character.isLetter(scheme.charAt(0))) return false;
        for (int i = 1; i < scheme.length(); i++) {
            char c = scheme.charAt(i);
            if (!Character.isLetterOrDigit(c) && c != '+' && c != '-' && c != '.') return false;
        }
        return true;
    }

    /** Returns the lowercase external URI scheme if safe and syntactically valid, else null. */
    public static @Nullable String safeExternalScheme(String trimmed) {
        if (containsWhitespace(trimmed)) return null;
        int colon = trimmed.indexOf(':');
        if (colon <= 0) return null;
        String scheme = trimmed.substring(0, colon).toLowerCase(Locale.ROOT);
        if (!isValidScheme(scheme) || DISALLOWED_SCHEMES.contains(scheme)) return null;
        return scheme;
    }

    /** Extracts a URL-decoded query parameter from opaque URIs ({@code mailto:}, {@code sms:}). */
    public static @Nullable String queryParam(String raw, String key) {
        int q = raw.indexOf('?');
        if (q < 0 || q + 1 >= raw.length()) return null;
        String query = raw.substring(q + 1);
        int hash = query.indexOf('#');
        if (hash >= 0) query = query.substring(0, hash);
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            if (pair.substring(0, eq).equalsIgnoreCase(key)) {
                return decodePercent(pair.substring(eq + 1));
            }
        }
        return null;
    }

    public static String decodePercent(String encoded) {
        try {
            // URLDecoder turns '+' into space; preserve literal '+' by pre-escaping it.
            return URLDecoder.decode(encoded.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return encoded;
        }
    }

    public static String normalizePath(String path) {
        if (path.isEmpty()) return "/";
        if (path.length() > 1 && path.endsWith("/")) return path.substring(0, path.length() - 1);
        return path;
    }

    public static boolean sameHost(String hostA, String portA, String hostB, String portB) {
        return BoneFormatters.stripWww(hostA).equalsIgnoreCase(BoneFormatters.stripWww(hostB))
                && portA.equals(portB);
    }

    public static @Nullable WifiPayload parseWifi(String text) {
        if (text.length() < 6 || !text.regionMatches(true, 0, "WIFI:", 0, 5)) return null;
        String ssid = "";
        String password = "";
        String type = "";
        boolean hidden = false;
        for (String token : splitEscaped(text.substring(5), ';')) {
            if (token.length() < 2 || token.charAt(1) != ':') continue;
            char key = Character.toUpperCase(token.charAt(0));
            String val = unescapeBackslash(token.substring(2));
            switch (key) {
                case 'S' -> ssid = val;
                case 'P' -> password = val;
                case 'T' -> type = val.toUpperCase(Locale.ROOT);
                case 'H' -> hidden = "true".equalsIgnoreCase(val);
                default -> {}
            }
        }
        if (ssid.isEmpty()) return null;
        String label;
        if (type.isEmpty() || "NOPASS".equals(type)) {
            label = password.isEmpty() ? "Open" : "WPA/WPA2";
        } else if ("SAE".equals(type) || "WPA3".equals(type)) {
            label = "WPA3";
        } else if ("WEP".equals(type)) {
            label = "WEP";
        } else {
            label = "WPA/WPA2";
        }
        return new WifiPayload(ssid, password, type, label, hidden);
    }

    public static @Nullable ContactPayload parseContact(String text) {
        if (text.regionMatches(true, 0, "MECARD:", 0, 7)) {
            String name = "";
            String phone = "";
            String email = "";
            String org = "";
            for (String token : splitEscaped(text.substring(7), ';')) {
                int idx = token.indexOf(':');
                if (idx <= 0) continue;
                String key = token.substring(0, idx).toUpperCase(Locale.ROOT);
                String val = unescapeBackslash(token.substring(idx + 1)).trim();
                switch (key) {
                    case "N" -> {
                        int comma = val.indexOf(',');
                        name =
                                comma >= 0
                                        ? (val.substring(comma + 1).trim()
                                                        + " "
                                                        + val.substring(0, comma).trim())
                                                .trim()
                                        : val;
                    }
                    case "TEL" -> {
                        if (phone.isEmpty()) phone = val;
                    }
                    case "EMAIL" -> {
                        if (email.isEmpty()) email = val;
                    }
                    case "ORG" -> {
                        if (org.isEmpty()) org = val;
                    }
                    default -> {}
                }
            }
            if (name.isEmpty() && phone.isEmpty() && email.isEmpty()) return null;
            return new ContactPayload(name, phone, email, org);
        }

        if (text.regionMatches(true, 0, "BEGIN:VCARD", 0, 11)) {
            String fn = "";
            String n = "";
            String phone = "";
            String email = "";
            String org = "";
            for (String rawLine : text.split("\\r?\\n")) {
                int idx = rawLine.indexOf(':');
                if (idx <= 0) continue;
                String prop = rawLine.substring(0, idx).toUpperCase(Locale.ROOT);
                int semi = prop.indexOf(';');
                if (semi >= 0) prop = prop.substring(0, semi);
                String val = rawLine.substring(idx + 1).trim();
                switch (prop) {
                    case "FN" -> {
                        if (fn.isEmpty()) fn = val;
                    }
                    case "N" -> {
                        if (n.isEmpty()) {
                            String[] parts = val.split(";");
                            String last = parts.length > 0 ? parts[0].trim() : "";
                            String first = parts.length > 1 ? parts[1].trim() : "";
                            n = (first + " " + last).trim();
                        }
                    }
                    case "TEL" -> {
                        if (phone.isEmpty()) phone = val;
                    }
                    case "EMAIL" -> {
                        if (email.isEmpty()) email = val;
                    }
                    case "ORG" -> {
                        if (org.isEmpty()) org = val.replace(';', ' ').trim();
                    }
                    default -> {}
                }
            }
            String name = !fn.isEmpty() ? fn : n;
            if (name.isEmpty() && phone.isEmpty() && email.isEmpty()) return null;
            return new ContactPayload(name, phone, email, org);
        }
        return null;
    }

    private static ArrayList<String> splitEscaped(String s, char sep) {
        ArrayList<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean escaped = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (escaped) {
                cur.append('\\').append(c);
                escaped = false;
            } else if (c == '\\') {
                escaped = true;
            } else if (c == sep) {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        if (escaped) cur.append('\\');
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    private static String unescapeBackslash(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                out.append(s.charAt(++i));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}
