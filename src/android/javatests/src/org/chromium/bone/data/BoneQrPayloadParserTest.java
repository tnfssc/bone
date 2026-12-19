// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.data;

import static org.chromium.bone.TestRunner.assertEquals;
import static org.chromium.bone.TestRunner.assertFalse;
import static org.chromium.bone.TestRunner.assertTrue;

import org.chromium.bone.TestRunner.Test;

public final class BoneQrPayloadParserTest {
    @Test
    public void blocksDangerousSchemes() {
        String[] blocked = {
            "javascript:alert(1)",
            "JAVASCRIPT:void(0)",
            "data:text/html,<script>",
            "file:///etc/passwd",
            "intent://scan/#Intent;end",
            "chrome://settings",
            "android-app://com.example",
        };
        for (String uri : blocked) {
            assertEquals(null, BoneQrPayloadParser.safeExternalScheme(uri), "must block " + uri);
        }
        assertEquals("mailto", BoneQrPayloadParser.safeExternalScheme("mailto:hi@bone.dev"), "mailto");
        assertEquals("upi", BoneQrPayloadParser.safeExternalScheme("upi://pay?pa=a@b"), "upi");
    }

    @Test
    public void parsesEscapedWifiPayloads() {
        BoneQrPayloadParser.WifiPayload wifi =
                BoneQrPayloadParser.parseWifi("WIFI:T:SAE;S:Cafe\\;Guest;P:pass\\:123;H:true;;");
        assertTrue(wifi != null, "wifi parsed");
        assertEquals("Cafe;Guest", wifi.ssid, "escaped semicolon in SSID");
        assertEquals("pass:123", wifi.password, "escaped colon in password");
        assertEquals("WPA3", wifi.securityLabel, "SAE maps to WPA3");
        assertTrue(wifi.hidden, "hidden flag");

        BoneQrPayloadParser.WifiPayload open = BoneQrPayloadParser.parseWifi("WIFI:T:nopass;S:Free;;");
        assertTrue(open != null, "open wifi parsed");
        assertEquals("Open", open.securityLabel, "nopass with empty password");
        assertFalse(open.hidden, "not hidden");
    }

    @Test
    public void parsesVCardAndMeCardContacts() {
        BoneQrPayloadParser.ContactPayload me =
                BoneQrPayloadParser.parseContact(
                        "MECARD:N:Lovelace,Ada;TEL:+15551234;EMAIL:ada@example.com;ORG:Babbage;;");
        assertTrue(me != null, "mecard parsed");
        assertEquals("Ada Lovelace", me.name, "MECARD name reversed");
        assertEquals("+15551234", me.phone, "phone");
        assertEquals("ada@example.com", me.email, "email");
        assertEquals("Babbage", me.org, "org");

        BoneQrPayloadParser.ContactPayload vc =
                BoneQrPayloadParser.parseContact(
                        "BEGIN:VCARD\nFN:Grace Hopper\nTEL;TYPE=CELL:+15559999\nEND:VCARD");
        assertTrue(vc != null, "vcard parsed");
        assertEquals("Grace Hopper", vc.name, "vCard FN");
        assertEquals("+15559999", vc.phone, "vCard TEL with param");
    }

    @Test
    public void queryParamDecodesOpaqueUris() {
        assertEquals(
                "Hello World+1",
                BoneQrPayloadParser.queryParam("mailto:a@b.com?subject=Hello%20World+1#top", "subject"),
                "mailto subject");
    }
}
