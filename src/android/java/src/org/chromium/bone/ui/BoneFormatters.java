// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.ui;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

import java.net.URI;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Pure-Java URL, host, date, and file-size formatters unifying the 7 duplicated host strippers and
 * fixing the year-boundary bug in History's date bucketing.
 */
@NullMarked
public final class BoneFormatters {
    private BoneFormatters() {}

    /**
     * Extracts a clean display host from a URL or bare host string, stripping a leading {@code
     * www.}. Falls back to the trimmed input if URI parsing yields no host.
     */
    public static String cleanHost(@Nullable String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return "";
        String host = null;
        if (trimmed.contains("://")) {
            try {
                host = URI.create(trimmed).getHost();
            } catch (IllegalArgumentException ignored) {
                host = null;
            }
        }
        if (host == null || host.isEmpty()) {
            host = trimmed;
            int scheme = host.indexOf("://");
            if (scheme >= 0) host = host.substring(scheme + 3);
            int slash = host.indexOf('/');
            if (slash >= 0) host = host.substring(0, slash);
            int query = host.indexOf('?');
            if (query >= 0) host = host.substring(0, query);
            int colon = host.indexOf(':');
            if (colon >= 0) host = host.substring(0, colon);
        }
        if (host.regionMatches(/* ignoreCase= */ true, 0, "www.", 0, 4) && host.length() > 4) {
            host = host.substring(4);
        }
        return host;
    }

    /** Strips a leading {@code www.} from an already-parsed host string. */
    public static String stripWww(@Nullable String host) {
        if (host == null) return "";
        if (host.regionMatches(/* ignoreCase= */ true, 0, "www.", 0, 4) && host.length() > 4) {
            return host.substring(4);
        }
        return host;
    }

    /**
     * Rollover-safe date bucket label for History & Downloads sections. Properly handles year
     * boundaries (e.g., Dec 31 seen on Jan 1 returns {@code "Yesterday"}, not {@code "Earlier"}).
     */
    public static String dateBucket(long timestampMs, long nowMs, boolean includeThisWeek) {
        return dateBucket(timestampMs, nowMs, includeThisWeek, TimeZone.getDefault());
    }

    /** Timezone-explicit overload for deterministic unit tests. */
    public static String dateBucket(
            long timestampMs, long nowMs, boolean includeThisWeek, TimeZone tz) {
        Calendar target = Calendar.getInstance(tz);
        target.setTimeInMillis(timestampMs);
        Calendar today = Calendar.getInstance(tz);
        today.setTimeInMillis(nowMs);

        if (sameCalendarDay(target, today)) {
            return "Today";
        }
        Calendar yesterday = (Calendar) today.clone();
        yesterday.add(Calendar.DAY_OF_YEAR, -1);
        if (sameCalendarDay(target, yesterday)) {
            return "Yesterday";
        }
        if (includeThisWeek) {
            long ageMs = nowMs - timestampMs;
            if (ageMs >= 0L && ageMs < 7L * 24L * 3600_000L) {
                return "This Week";
            }
        }
        return "Earlier";
    }

    private static boolean sameCalendarDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    /** Human-readable byte size (e.g., {@code "14.2 MB"}). */
    public static String formatBytes(long bytes) {
        if (bytes < 0L) return "";
        if (bytes < 1024L) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb);
        double gb = mb / 1024.0;
        return String.format(Locale.US, "%.2f GB", gb);
    }

    /** Human-readable remaining time for active downloads (e.g., {@code "2m 15s left"}). */
    public static String formatRemaining(long ms) {
        if (ms <= 0L) return "";
        long sec = Math.max(1L, ms / 1000L);
        if (sec < 60L) return sec + "s left";
        long min = sec / 60L;
        long remSec = sec % 60L;
        if (min < 60L) {
            return remSec > 0L ? (min + "m " + remSec + "s left") : (min + "m left");
        }
        long hrs = min / 60L;
        long remMin = min % 60L;
        return remMin > 0L ? (hrs + "h " + remMin + "m left") : (hrs + "h left");
    }
}
