// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.update;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java release parsing, SemVer/nightly version comparison, SHA256SUMS parsing,
 * and HTTPS origin validation for Bone's in-app auto-updater.
 *
 * <p>Matches {@code scripts/version.py} semantics:
 * {@code X.Y.Z-dev < X.Y.Z-nightly1 < X.Y.Z-nightly2 < ... < X.Y.Z < X.Y.(Z+1)-nightly1}.
 */
@NullMarked
public final class BoneUpdateLogic {
    public static final String REPO = "tnfssc/bone";
    public static final String RELEASES_API_URL =
            "https://api.github.com/repos/" + REPO + "/releases?per_page=15";
    public static final String APK_ASSET_NAME = "bone-arm64-v8a.apk";
    public static final String SHA256_ASSET_NAME = "SHA256SUMS.txt";

    public static final int RANK_DEV = 0;
    public static final int RANK_STABLE = 999;

    public enum Channel {
        STABLE("stable", "Stable"),
        NIGHTLY("nightly", "Nightly");

        public final String prefValue;
        public final String label;

        Channel(String prefValue, String label) {
            this.prefValue = prefValue;
            this.label = label;
        }

        public static Channel fromPref(@Nullable String raw, @Nullable String installedVersion) {
            if ("nightly".equalsIgnoreCase(raw)) return NIGHTLY;
            if ("stable".equalsIgnoreCase(raw)) return STABLE;
            BoneVersion v = BoneVersion.parse(installedVersion);
            return v != null && v.isNightly() ? NIGHTLY : STABLE;
        }
    }

    public record BoneVersion(int major, int minor, int patch, int channelRank)
            implements Comparable<BoneVersion> {
        public boolean isStable() {
            return channelRank == RANK_STABLE;
        }

        public boolean isNightly() {
            return channelRank > RANK_DEV && channelRank < RANK_STABLE;
        }

        public boolean isDev() {
            return channelRank == RANK_DEV;
        }

        public String displayName() {
            String base = major + "." + minor + "." + patch;
            if (isStable()) return base;
            if (isDev()) return base + "-dev";
            return base + "-nightly" + channelRank;
        }

        @Override
        public int compareTo(BoneVersion o) {
            int c = Integer.compare(major, o.major);
            if (c != 0) return c;
            c = Integer.compare(minor, o.minor);
            if (c != 0) return c;
            c = Integer.compare(patch, o.patch);
            if (c != 0) return c;
            return Integer.compare(channelRank, o.channelRank);
        }

        /**
         * Parses {@code [v]X.Y.Z}, {@code [v]X.Y.Z-nightlyN}, {@code [v]X.Y.Z-nightly.N},
         * or {@code [v]X.Y.Z-dev}. Returns {@code null} for legacy 4-part Chromium versions
         * or unrecognized strings.
         */
        public static @Nullable BoneVersion parse(@Nullable String raw) {
            if (raw == null) return null;
            String s = raw.trim();
            if (s.isEmpty()) return null;
            if (s.charAt(0) == 'v' || s.charAt(0) == 'V') s = s.substring(1);
            int dash = s.indexOf('-');
            String core = dash >= 0 ? s.substring(0, dash) : s;
            String suffix = dash >= 0 ? s.substring(dash + 1) : "";

            String[] parts = core.split("\\.", -1);
            if (parts.length != 3) return null;
            int maj = parseNonNegInt(parts[0], 99);
            int min = parseNonNegInt(parts[1], 99);
            int pat = parseNonNegInt(parts[2], 99);
            if (maj < 0 || min < 0 || pat < 0) return null;

            if (dash < 0) return new BoneVersion(maj, min, pat, RANK_STABLE);
            if (suffix.equalsIgnoreCase("dev")) return new BoneVersion(maj, min, pat, RANK_DEV);
            String lower = suffix.toLowerCase(Locale.US);
            if (lower.startsWith("nightly")) {
                String numStr = lower.substring("nightly".length());
                if (numStr.startsWith(".")) numStr = numStr.substring(1);
                int n = parseNonNegInt(numStr, RANK_STABLE - 1);
                if (n >= 1) return new BoneVersion(maj, min, pat, n);
            }
            return null;
        }

        /** True for legacy Bone APKs (v0.3.1 and earlier) that shipped with Chromium's 4-part versionName. */
        public static boolean isLegacyChromiumVersion(@Nullable String raw) {
            if (raw == null) return false;
            String[] parts = raw.trim().split("\\.", -1);
            if (parts.length != 4) return false;
            for (String p : parts) {
                if (parseNonNegInt(p, 999_999) < 0) return false;
            }
            return parseNonNegInt(parts[0], 999) >= 100;
        }
    }

    public record Release(
            String tagName,
            BoneVersion version,
            String apkUrl,
            long apkSizeBytes,
            String sha256Url,
            String notes,
            String publishedAt,
            boolean prerelease) {}

    private BoneUpdateLogic() {}

    /** True if {@code candidate} is strictly newer than {@code installedVersionName}. */
    public static boolean isNewer(BoneVersion candidate, @Nullable String installedVersionName) {
        if (BoneVersion.isLegacyChromiumVersion(installedVersionName)) return true;
        BoneVersion cur = BoneVersion.parse(installedVersionName);
        if (cur == null) return false;
        return candidate.compareTo(cur) > 0;
    }

    /**
     * Selects the highest valid release matching {@code channel} that is strictly newer than
     * {@code installedVersionName}, or {@code null} when already up to date.
     *
     * <p>On {@link Channel#NIGHTLY}, both stable and nightly releases are considered so users
     * move seamlessly from {@code 0.3.5-nightly2} to {@code 0.3.5} stable and then to {@code 0.3.6-nightly1}.
     */
    public static @Nullable Release selectBestRelease(
            List<Release> releases, Channel channel, @Nullable String installedVersionName) {
        Release best = null;
        for (Release r : releases) {
            if (!isAllowedDownloadUrl(r.apkUrl()) || !isAllowedDownloadUrl(r.sha256Url())) continue;
            if (channel == Channel.STABLE && (r.prerelease() || !r.version().isStable())) continue;
            if (!isNewer(r.version(), installedVersionName)) continue;
            if (best == null || r.version().compareTo(best.version()) > 0) best = r;
        }
        return best;
    }

    /** Parses GitHub {@code /repos/<owner>/<repo>/releases} JSON into candidate {@link Release} entries. */
    public static List<Release> parseReleasesJson(String json) {
        return parseReleasesJson(json, APK_ASSET_NAME, SHA256_ASSET_NAME);
    }

    @SuppressWarnings("unchecked")
    public static List<Release> parseReleasesJson(String json, String apkAssetName, String sha256AssetName) {
        List<Release> out = new ArrayList<>();
        Object root;
        try {
            root = new JsonParser(json).parse();
        } catch (RuntimeException e) {
            return out;
        }
        if (!(root instanceof List<?> items)) return out;
        for (Object item : items) {
            if (!(item instanceof Map<?, ?> rawMap)) continue;
            Map<String, Object> m = (Map<String, Object>) rawMap;
            if (asBool(m.get("draft"))) continue;
            String tag = asString(m.get("tag_name"));
            BoneVersion ver = BoneVersion.parse(tag);
            if (ver == null || ver.isDev()) continue;
            boolean prerelease = asBool(m.get("prerelease")) || ver.isNightly();

            String apkUrl = "";
            long apkSize = 0L;
            String shaUrl = "";
            if (m.get("assets") instanceof List<?> assets) {
                for (Object aObj : assets) {
                    if (!(aObj instanceof Map<?, ?> aRaw)) continue;
                    Map<String, Object> a = (Map<String, Object>) aRaw;
                    String name = asString(a.get("name"));
                    String dl = asString(a.get("browser_download_url"));
                    if (apkAssetName.equals(name)) {
                        apkUrl = dl;
                        apkSize = asLong(a.get("size"));
                    } else if (sha256AssetName.equals(name)) {
                        shaUrl = dl;
                    }
                }
            }
            if (apkUrl.isEmpty() || shaUrl.isEmpty()) continue;
            if (!isAllowedDownloadUrl(apkUrl) || !isAllowedDownloadUrl(shaUrl)) continue;

            out.add(new Release(
                    tag,
                    ver,
                    apkUrl,
                    Math.max(0L, apkSize),
                    shaUrl,
                    asString(m.get("body")),
                    asString(m.get("published_at")),
                    prerelease));
        }
        return out;
    }

    /**
     * Extracts the lowercase 64-hex SHA-256 digest for {@code assetName} from standard
     * {@code sha256sum} text (supports both {@code "  file"} and {@code " *file"}).
     */
    public static @Nullable String parseSha256Sums(@Nullable String text, String assetName) {
        if (text == null || text.isEmpty() || assetName.isEmpty()) return null;
        for (String rawLine : text.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            int sp = 0;
            while (sp < line.length() && !Character.isWhitespace(line.charAt(sp))) sp++;
            if (sp != 64) continue;
            String hex = line.substring(0, 64);
            if (!isHex64(hex)) continue;
            String rest = line.substring(sp).trim();
            if (rest.startsWith("*")) rest = rest.substring(1).trim();
            int slash = rest.lastIndexOf('/');
            String base = slash >= 0 ? rest.substring(slash + 1) : rest;
            if (assetName.equals(rest) || assetName.equals(base)) {
                return hex.toLowerCase(Locale.US);
            }
        }
        return null;
    }

    /**
     * Strict HTTPS allowlist for GitHub Releases API, download links, and GitHub CDN redirect hosts.
     * Prevents HTTP downgrades and arbitrary off-domain redirects.
     */
    public static boolean isAllowedDownloadUrl(@Nullable String url) {
        if (url == null) return false;
        String u = url.trim();
        if (!u.regionMatches(true, 0, "https://", 0, 8)) return false;
        int hostStart = 8;
        int hostEnd = u.length();
        for (int i = hostStart; i < u.length(); i++) {
            char c = u.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                hostEnd = i;
                break;
            }
            if (c == '@' || c == ':') return false; // Disallow userinfo and custom ports.
        }
        String host = u.substring(hostStart, hostEnd).toLowerCase(Locale.US);
        return host.equals("api.github.com")
                || host.equals("github.com")
                || host.equals("objects.githubusercontent.com")
                || host.equals("release-assets.githubusercontent.com")
                || host.equals("github-releases.githubusercontent.com")
                || host.equals("codeload.github.com");
    }

    /** Formats GitHub release markdown into clean, readable plain-text notes for the in-card Updates sheet. */
    public static String summarizeNotes(@Nullable String markdown, int maxLines) {
        if (markdown == null || markdown.isEmpty() || maxLines <= 0) return "";
        List<String> lines = new ArrayList<>();
        for (String raw : markdown.split("\\r?\\n")) {
            String s = raw.trim();
            if (s.isEmpty() || s.startsWith("#") || s.startsWith("```") || s.startsWith("---")) continue;
            boolean bullet = false;
            if (s.startsWith("- ") || s.startsWith("* ")) {
                bullet = true;
                s = s.substring(2).trim();
            }
            s = stripMarkdownInline(s);
            if (s.isEmpty()) continue;
            // Skip boilerplate checksum and auto-generated compare URL lines.
            if (s.startsWith("SHA-256:") || s.startsWith("APK:") || s.startsWith("Full Changelog:")) continue;
            // Strip GitHub's auto-generated " by @author in https://github.com/..." suffix.
            int byIdx = s.indexOf(" by @");
            if (byIdx > 0 && s.indexOf("https://github.com/", byIdx) > byIdx) {
                s = s.substring(0, byIdx).trim();
            }
            if (s.isEmpty()) continue;
            lines.add(bullet ? "• " + s : s);
            if (lines.size() >= maxLines) break;
        }
        return String.join("\n", lines);
    }

    private static String stripMarkdownInline(String s) {
        // Convert markdown links [label](url) -> label.
        StringBuilder sb = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '[') {
                int closeBracket = s.indexOf(']', i + 1);
                if (closeBracket > i && closeBracket + 1 < s.length() && s.charAt(closeBracket + 1) == '(') {
                    int closeParen = s.indexOf(')', closeBracket + 2);
                    if (closeParen > closeBracket) {
                        sb.append(s, i + 1, closeBracket);
                        i = closeParen + 1;
                        continue;
                    }
                }
            }
            if (c != '`' && c != '*') sb.append(c);
            i++;
        }
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    private static boolean isHex64(String s) {
        if (s.length() != 64) return false;
        for (int i = 0; i < 64; i++) {
            char c = s.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hex) return false;
        }
        return true;
    }

    private static int parseNonNegInt(String s, int max) {
        if (s.isEmpty() || s.length() > 7) return -1;
        int val = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return -1;
            val = val * 10 + (c - '0');
            if (val > max) return -1;
        }
        return val;
    }

    private static String asString(@Nullable Object o) {
        return o instanceof String s ? s : "";
    }

    private static boolean asBool(@Nullable Object o) {
        return o instanceof Boolean b && b;
    }

    private static long asLong(@Nullable Object o) {
        return o instanceof Number n ? n.longValue() : 0L;
    }

    // -------------------------------------------------------------------------
    // Minimal RFC 8259 JSON parser (pure Java so GitHub API parsing is host-JVM tested)
    // -------------------------------------------------------------------------

    private static final class JsonParser {
        private final String mSrc;
        private int mPos;

        JsonParser(String src) {
            mSrc = src;
        }

        @Nullable Object parse() {
            skipWs();
            Object v = parseValue();
            skipWs();
            if (mPos != mSrc.length()) throw new IllegalArgumentException("Trailing JSON content");
            return v;
        }

        private @Nullable Object parseValue() {
            skipWs();
            if (mPos >= mSrc.length()) throw new IllegalArgumentException("Unexpected EOF");
            char c = mSrc.charAt(mPos);
            return switch (c) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't' -> parseLiteral("true", Boolean.TRUE);
                case 'f' -> parseLiteral("false", Boolean.FALSE);
                case 'n' -> parseLiteral("null", null);
                default -> parseNumber();
            };
        }

        private Map<String, Object> parseObject() {
            expect('{');
            Map<String, Object> map = new LinkedHashMap<>();
            skipWs();
            if (peek('}')) { mPos++; return map; }
            while (true) {
                skipWs();
                String key = parseString();
                skipWs();
                expect(':');
                Object val = parseValue();
                map.put(key, val);
                skipWs();
                if (peek(',')) { mPos++; continue; }
                expect('}');
                return map;
            }
        }

        private List<Object> parseArray() {
            expect('[');
            List<Object> list = new ArrayList<>();
            skipWs();
            if (peek(']')) { mPos++; return list; }
            while (true) {
                list.add(parseValue());
                skipWs();
                if (peek(',')) { mPos++; continue; }
                expect(']');
                return list;
            }
        }

        private String parseString() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (mPos < mSrc.length()) {
                char c = mSrc.charAt(mPos++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    if (mPos >= mSrc.length()) throw new IllegalArgumentException("Unterminated escape");
                    char esc = mSrc.charAt(mPos++);
                    switch (esc) {
                        case '"', '\\', '/' -> sb.append(esc);
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            if (mPos + 4 > mSrc.length()) throw new IllegalArgumentException("Bad \\u escape");
                            sb.append((char) Integer.parseInt(mSrc.substring(mPos, mPos + 4), 16));
                            mPos += 4;
                        }
                        default -> throw new IllegalArgumentException("Unknown escape: \\" + esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("Unterminated string");
        }

        private Number parseNumber() {
            int start = mPos;
            boolean frac = false;
            if (peek('-')) mPos++;
            while (mPos < mSrc.length()) {
                char c = mSrc.charAt(mPos);
                if (c >= '0' && c <= '9') { mPos++; }
                else if (c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') { frac = true; mPos++; }
                else break;
            }
            String num = mSrc.substring(start, mPos);
            return frac ? Double.parseDouble(num) : Long.parseLong(num);
        }

        private @Nullable Object parseLiteral(String lit, @Nullable Object val) {
            if (!mSrc.startsWith(lit, mPos)) throw new IllegalArgumentException("Expected " + lit);
            mPos += lit.length();
            return val;
        }

        private void skipWs() {
            while (mPos < mSrc.length()) {
                char c = mSrc.charAt(mPos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') mPos++;
                else break;
            }
        }

        private boolean peek(char c) {
            return mPos < mSrc.length() && mSrc.charAt(mPos) == c;
        }

        private void expect(char c) {
            if (!peek(c)) throw new IllegalArgumentException("Expected '" + c + "' at " + mPos);
            mPos++;
        }
    }
}
