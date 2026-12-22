// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.update;

import static org.chromium.bone.TestRunner.assertEquals;
import static org.chromium.bone.TestRunner.assertFalse;
import static org.chromium.bone.TestRunner.assertTrue;

import org.chromium.bone.TestRunner.Test;
import org.chromium.bone.update.BoneUpdateLogic.BoneVersion;
import org.chromium.bone.update.BoneUpdateLogic.Channel;
import org.chromium.bone.update.BoneUpdateLogic.Release;

import java.util.List;

/** Host-JVM unit tests for Bone's auto-updater version ordering, JSON parsing, and SHA-256 verification. */
public final class BoneUpdateLogicTest {
    @Test
    void versionOrderingMatchesVersionPy() {
        BoneVersion dev = BoneVersion.parse("0.3.4-dev");
        BoneVersion n1 = BoneVersion.parse("v0.3.4-nightly1");
        BoneVersion n2 = BoneVersion.parse("0.3.4-nightly.2");
        BoneVersion stable = BoneVersion.parse("v0.3.4");
        BoneVersion nextNightly = BoneVersion.parse("v0.3.5-nightly1");
        BoneVersion nextStable = BoneVersion.parse("0.3.5");

        assertTrue(dev != null && dev.isDev(), "dev parsed");
        assertTrue(n1 != null && n1.isNightly(), "nightly1 parsed");
        assertTrue(n2 != null && n2.isNightly(), "nightly.2 parsed");
        assertTrue(stable != null && stable.isStable(), "stable parsed");
        assertTrue(nextNightly != null && nextNightly.isNightly(), "nextNightly parsed");
        assertTrue(nextStable != null && nextStable.isStable(), "nextStable parsed");

        assertTrue(dev.compareTo(n1) < 0, "dev < nightly1");
        assertTrue(n1.compareTo(n2) < 0, "nightly1 < nightly2");
        assertTrue(n2.compareTo(stable) < 0, "nightly2 < stable");
        assertTrue(stable.compareTo(nextNightly) < 0, "stable < nextNightly");
        assertTrue(nextNightly.compareTo(nextStable) < 0, "nextNightly < nextStable");
        assertEquals("0.3.4", stable.displayName(), "stable display");
        assertEquals("0.3.4-nightly2", n2.displayName(), "nightly display");
    }

    @Test
    void legacyChromiumVersionUpgradesToBoneSemver() {
        assertTrue(BoneVersion.isLegacyChromiumVersion("160.0.8195.60"), "Chromium 160 recognized");
        assertEquals(null, BoneVersion.parse("160.0.8195.60"), "Chromium 4-part is not BoneVersion");
        assertTrue(BoneUpdateLogic.isNewer(BoneVersion.parse("0.3.4"), "160.0.8195.60"),
                "Legacy Chromium version upgrades to 0.3.4");
        assertFalse(BoneUpdateLogic.isNewer(BoneVersion.parse("0.3.4"), "0.3.4"),
                "Same version is not newer");
        assertFalse(BoneUpdateLogic.isNewer(BoneVersion.parse("0.3.4"), "0.3.5-nightly1"),
                "Older stable is not newer than newer nightly");
        assertTrue(BoneUpdateLogic.isNewer(BoneVersion.parse("0.3.5"), "0.3.5-nightly2"),
                "Stable replaces its own nightly");
    }

    @Test
    void githubReleasesJsonAndChannelSelection() {
        String json = """
                [
                  {
                    "tag_name": "v0.3.6-nightly1",
                    "draft": true,
                    "prerelease": true,
                    "published_at": "2026-12-23T02:00:00Z",
                    "body": "Draft should be ignored",
                    "assets": [
                      {"name": "bone-arm64-v8a.apk", "size": 135000000, "browser_download_url": "https://github.com/tnfssc/bone/releases/download/v0.3.6-nightly1/bone-arm64-v8a.apk"},
                      {"name": "SHA256SUMS.txt", "size": 85, "browser_download_url": "https://github.com/tnfssc/bone/releases/download/v0.3.6-nightly1/SHA256SUMS.txt"}
                    ]
                  },
                  {
                    "tag_name": "v0.3.5-nightly2",
                    "draft": false,
                    "prerelease": true,
                    "published_at": "2026-12-22T20:00:00Z",
                    "body": "## Nightly\\n- **Fast** updates\\n- Check [notes](https://example.com)\\n- SHA-256: abcdef",
                    "assets": [
                      {"name": "bone-arm64-v8a.apk", "size": 134900000, "browser_download_url": "https://github.com/tnfssc/bone/releases/download/v0.3.5-nightly2/bone-arm64-v8a.apk"},
                      {"name": "SHA256SUMS.txt", "size": 85, "browser_download_url": "https://github.com/tnfssc/bone/releases/download/v0.3.5-nightly2/SHA256SUMS.txt"}
                    ]
                  },
                  {
                    "tag_name": "v0.3.4",
                    "draft": false,
                    "prerelease": false,
                    "published_at": "2026-12-22T16:07:47Z",
                    "body": "- Formal shell state machine",
                    "assets": [
                      {"name": "bone-arm64-v8a.apk", "size": 134899097, "browser_download_url": "https://github.com/tnfssc/bone/releases/download/v0.3.4/bone-arm64-v8a.apk"},
                      {"name": "SHA256SUMS.txt", "size": 85, "browser_download_url": "https://github.com/tnfssc/bone/releases/download/v0.3.4/SHA256SUMS.txt"}
                    ]
                  },
                  {
                    "tag_name": "v0.3.9",
                    "draft": false,
                    "prerelease": false,
                    "published_at": "2026-12-24T00:00:00Z",
                    "body": "Bad host should be rejected",
                    "assets": [
                      {"name": "bone-arm64-v8a.apk", "size": 100, "browser_download_url": "https://evil.example/bone-arm64-v8a.apk"},
                      {"name": "SHA256SUMS.txt", "size": 85, "browser_download_url": "https://github.com/tnfssc/bone/releases/download/v0.3.9/SHA256SUMS.txt"}
                    ]
                  }
                ]
                """;

        List<Release> parsed = BoneUpdateLogic.parseReleasesJson(json);
        assertEquals(2, parsed.size(), "Draft and off-domain releases filtered out");

        // Stable user on 0.3.4 sees no update (ignores nightly2)
        assertEquals(null, BoneUpdateLogic.selectBestRelease(parsed, Channel.STABLE, "0.3.4"),
                "Stable channel ignores prerelease");

        // Stable user on 0.3.3 gets v0.3.4
        Release forOldStable = BoneUpdateLogic.selectBestRelease(parsed, Channel.STABLE, "0.3.3");
        assertTrue(forOldStable != null, "Old stable gets update");
        assertEquals("v0.3.4", forOldStable.tagName(), "Picks v0.3.4");
        assertEquals(134899097L, forOldStable.apkSizeBytes(), "APK size parsed");

        // Nightly user on 0.3.4 gets v0.3.5-nightly2
        Release forNightly = BoneUpdateLogic.selectBestRelease(parsed, Channel.NIGHTLY, "0.3.4");
        assertTrue(forNightly != null, "Nightly channel sees v0.3.5-nightly2");
        assertEquals("v0.3.5-nightly2", forNightly.tagName(), "Picks v0.3.5-nightly2");
        assertEquals("• Fast updates\n• Check notes",
                BoneUpdateLogic.summarizeNotes(forNightly.notes(), 4), "Notes cleaned");
        assertEquals("• Formal shell state machine",
                BoneUpdateLogic.summarizeNotes(
                        "## What's Changed\n* Formal shell state machine by @tnfssc in https://github.com/tnfssc/bone/pull/17\n**Full Changelog**: https://github.com/tnfssc/bone/compare/v0.3.3...v0.3.4",
                        4),
                "GitHub auto-notes stripped cleanly");
    }

    @Test
    void sha256SumsParsingAndUrlAllowlist() {
        String digest = "3a895fe9c0a4af66a56b58dbf6e8e3de2dbbe35c27bcdd2b86a7e95855111265";
        assertEquals(digest,
                BoneUpdateLogic.parseSha256Sums(digest + "  bone-arm64-v8a.apk\n", "bone-arm64-v8a.apk"),
                "Standard two-space sha256sum");
        assertEquals(digest,
                BoneUpdateLogic.parseSha256Sums(digest.toUpperCase() + " *dist/bone-arm64-v8a.apk\n", "bone-arm64-v8a.apk"),
                "Binary asterisk + path + uppercase normalized");
        assertEquals(null,
                BoneUpdateLogic.parseSha256Sums("short  bone-arm64-v8a.apk\n", "bone-arm64-v8a.apk"),
                "Short hash rejected");
        assertEquals(null,
                BoneUpdateLogic.parseSha256Sums(digest + "  other.apk\n", "bone-arm64-v8a.apk"),
                "Wrong filename rejected");

        assertTrue(BoneUpdateLogic.isAllowedDownloadUrl("https://github.com/tnfssc/bone/releases/download/v0.3.4/bone-arm64-v8a.apk"),
                "github.com allowed");
        assertTrue(BoneUpdateLogic.isAllowedDownloadUrl("https://objects.githubusercontent.com/github-production-release-asset-123/abc"),
                "objects.githubusercontent.com allowed");
        assertTrue(BoneUpdateLogic.isAllowedDownloadUrl("https://release-assets.githubusercontent.com/github-production-release-asset-123/abc"),
                "release-assets.githubusercontent.com allowed");
        assertFalse(BoneUpdateLogic.isAllowedDownloadUrl("http://github.com/tnfssc/bone/releases/download/v0.3.4/bone-arm64-v8a.apk"),
                "HTTP rejected");
        assertFalse(BoneUpdateLogic.isAllowedDownloadUrl("https://github.com@evil.com/bone.apk"),
                "Userinfo bypass rejected");
        assertFalse(BoneUpdateLogic.isAllowedDownloadUrl("https://github.com.evil.com/bone.apk"),
                "Suffix spoofing rejected");
        assertFalse(BoneUpdateLogic.isAllowedDownloadUrl("https://github.com:8443/bone.apk"),
                "Custom port rejected");
    }

    @Test
    void channelDefaultsFromInstalledVersion() {
        assertEquals(Channel.STABLE, Channel.fromPref(null, "0.3.4"), "Stable defaults to STABLE");
        assertEquals(Channel.NIGHTLY, Channel.fromPref(null, "0.3.5-nightly1"), "Nightly defaults to NIGHTLY");
        assertEquals(Channel.STABLE, Channel.fromPref("stable", "0.3.5-nightly1"), "Explicit pref wins");
    }
}
