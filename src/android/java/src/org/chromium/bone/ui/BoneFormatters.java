// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.ui;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

import java.net.URI;
import java.util.Calendar;
import java.util.TimeZone;

/** Pure-Java host, rollover-safe date bucket, and remaining-time formatters. */
@NullMarked
public final class BoneFormatters {
    private BoneFormatters() {}

    public static String cleanHost(@Nullable String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return "";
        String host = null;
        if (trimmed.contains("://")) {
            try {
                host = URI.create(trimmed).getHost();
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (host == null || host.isEmpty()) {
            host = trimmed;
            int scheme = host.indexOf("://");
            if (scheme >= 0) host = host.substring(scheme + 3);
            for (char stop : new char[] {'/', '?', ':'}) {
                int idx = host.indexOf(stop);
                if (idx >= 0) host = host.substring(0, idx);
            }
        }
        return stripWww(host);
    }

    public static String stripWww(@Nullable String host) {
        if (host == null) return "";
        return host.regionMatches(true, 0, "www.", 0, 4) && host.length() > 4
                ? host.substring(4)
                : host;
    }

    public static String dateBucket(long timestampMs, long nowMs, boolean includeThisWeek) {
        return dateBucket(timestampMs, nowMs, includeThisWeek, TimeZone.getDefault());
    }

    public static String dateBucket(
            long timestampMs, long nowMs, boolean includeThisWeek, TimeZone tz) {
        Calendar target = Calendar.getInstance(tz);
        target.setTimeInMillis(timestampMs);
        Calendar today = Calendar.getInstance(tz);
        today.setTimeInMillis(nowMs);
        if (sameDay(target, today)) return "Today";
        Calendar yesterday = (Calendar) today.clone();
        yesterday.add(Calendar.DAY_OF_YEAR, -1);
        if (sameDay(target, yesterday)) return "Yesterday";
        if (includeThisWeek) {
            long ageMs = nowMs - timestampMs;
            if (ageMs >= 0L && ageMs < 7L * 24L * 3600_000L) return "This Week";
        }
        return "Earlier";
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    public static String formatRemaining(long ms) {
        if (ms <= 0L) return "";
        long sec = Math.max(1L, ms / 1000L);
        if (sec < 60L) return sec + "s left";
        long min = sec / 60L;
        if (min < 60L) {
            long rem = sec % 60L;
            return rem > 0L ? (min + "m " + rem + "s left") : (min + "m left");
        }
        long hrs = min / 60L;
        long rem = min % 60L;
        return rem > 0L ? (hrs + "h " + rem + "m left") : (hrs + "h left");
    }
}
