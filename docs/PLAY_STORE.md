# Publishing Bone on Google Play

Play gets its own build: no GitHub self-updater, packed as a signed bundle (AAB). GitHub releases stay as they are.

## Build a release

1. Push to `play-store`, or run the **Play build** workflow. It builds `BONE_VERSION` with `BONE_PLAY_BUILD=true`
   and leaves `bone-arm64-v8a.apk` as a run artifact. No GitHub release is made.
2. Bundle and sign it on the owner's Mac (the key never goes to CI):

   ```sh
   export BONE_UPLOAD_STORE_PASSWORD="$(security find-generic-password -s bone-play-upload-key -w)"
   scripts/make_aab.py bone-arm64-v8a.apk bone-play.aab --aapt2 <aapt2> --bundletool <bundletool.jar> \
     --keystore ~/Private/bone-signing/bone-upload.jks
   ```

   It refuses an APK that still contains the self-updater, and drops `REQUEST_INSTALL_PACKAGES`.
3. Upload the AAB to a testing track. Every upload needs a higher versionCode, so bump `BONE_VERSION` first, or repack the
   same build with `--version-code OLD NEW`.

## Order in Play Console

1. Account: verify identity, declare trader status, verify phone. **Create app** stays disabled until then.
2. Create app: name from `store/play/listing.md`, English (US), App, Free.
3. App content (answers below), store listing (`store/play/`).
4. Internal testing: upload the AAB. This registers the package name for good.
5. Closed testing: 12 or more testers opted in for 14 days in a row, needed for personal accounts created after
   2023-11-13. Then apply for production access.

## App content answers

| Form | Answer |
|---|---|
| Privacy policy | `https://bone.sharath.page/privacy` (also linked in Bone Settings, which Play requires) |
| App access | All functionality available without special access |
| Ads | No, the app has no ads of its own |
| Content rating | Browser: unrestricted internet access Yes; everything else No |
| Target audience | 18 and over (a browser opens any site) |
| News, Health, Financial, Government | No to all |
| Advertising ID | Not used (no `AD_ID` permission) |
| Data safety | Collects: **Device or other IDs**, required, app functionality (Widevine registers the device with Google). Nothing else, not shared, encrypted in transit: Yes. Pages and searches the user opens are ordinary web browsing |
| `QUERY_ALL_PACKAGES` | Core use: web browser. Finds which installed apps can open a link. The list never leaves the device |

Foreground services (Play wants a video link for each; the recordings are in the owner's Drive, "Bone Play review"):

| Type | Form answer | Use |
|---|---|---|
| Media playback | Media playback | Audio and video from web pages keep playing in the background |
| Data sync | Network processing: Other | Downloads the user started; short clean-up while the app closes |

`QUERY_ALL_PACKAGES` needs a video too. `make_aab.py` drops the camera, microphone and media projection service
permissions: Chromium 160 has background capture and screen sharing off by default. Keep them, and declare them, if
Bone ever turns those features on.

## Play Console quirks

- Content rating: the browser question sits under **Miscellaneous**. "Online Content" is No: it means content the app
  itself features or promotes.
- Store graphics: after ticking files in the asset library, press **Attach to listing**. Generated graphics get the AI label.
- First upload shows "version code is significantly higher": expected. Codes start at 1,000,000,000 and the limit is
  2,100,000,000.
