---
name: Widevine comes with the Android build
description: Widevine needs no Bone work on Android (enable_widevine defaults on, CDM is the OS MediaDrm); protected DASH streams decrypt and render on the emulator (2026-12-10), slowly; L1 on a phone not checked
---

Read in source (159.0.8154.58): `third_party/widevine/cdm/widevine.gni` sets `enable_widevine = ... || is_android`,
so the key system is compiled into unbranded Android builds. Android has no bundled CDM (`bundle_widevine_cdm` is
desktop-only); decryption goes through the device's MediaDrm, so the security level (L1/L3) is the phone's, and no
Widevine licence agreement or VMP signing is involved as it would be on desktop.

Checked 2026-12-10 on the emulator with the dev-x64 build, over DevTools on an https page:
`navigator.requestMediaKeySystemAccess('com.widevine.alpha', ...)` resolves for avc1 + mp4a at robustness
`SW_SECURE_CRYPTO` and `createMediaKeys()` succeeds. `SW_SECURE_DECODE` and `HW_SECURE_*` are refused, as expected
on an emulator (L3 only). Depends on `proprietary_codecs`/`ffmpeg_branding = "Chrome"` being set, see
`finding-no-proprietary-codecs.md`.

Protected playback, checked 2026-12-10 on a second emulator (`bone_bg`, same image) with the dev-x64 build of
2026-12-10, Shaka Player 4 from jsDelivr on a `localhost` page, muted autoplay:
- Shaka "Angel One" Widevine (VP9 + AAC, licence `cwip-shaka-proxy.appspot.com/no_auth`): `encrypted` events,
  `keySystem()` `com.widevine.alpha`, `mediaKeys` set, 768x576 frames on screen (screenshot showed the decoded
  picture), `currentTime` 3 → 7.4 s in 20 s. A later licence request timed out (Shaka 6007/1003), readyState fell
  to 1-2.
- Google "Tears of Steel" Widevine (H.264 + AAC, licence `proxy.uat.widevine.com/proxy?provider=widevine_test`): no
  errors, 320x143, `currentTime` 1.9 → 11.2 s in 30 s with 24 s buffered ahead, so decode-bound, not network-bound.
- Bitmovin "Art of Motion" via the same cwip proxy: licence request timed out, no frames. Proxy, not Bone, most
  likely (Angel One's first licence from it worked).
- Same Angel One stream unencrypted: 6.2 → 25.4 s in 20 s (real time). The protected path (MediaCodec with
  MediaCrypto on the emulator's goldfish decoders, L3) runs at ~0.3x here; logcat shows transient
  `CryptoException.ERROR_NO_KEY` before the licence lands. Real-phone speed unknown.

Not checked: hardware-secure (L1) levels and real services (Netflix, Spotify, Disney+) on a real phone.
