# Publishing Bone on Google Play

Play gets its own build: no GitHub self-updater, packed as a signed bundle (AAB). GitHub releases stay as they are.

## Release

Pushing a `vX.Y.Z` tag runs **Play release** (`.github/workflows/play-release.yml`) next to the GitHub release. It
builds the Play variant, signs the bundle and sends it to closed testing (`alpha`); testers get it once Google approves.
Edit `store/play/whatsnew-en-US.txt` (500 characters at most) before tagging.

- Production: promote the tested release in Play Console. That ships the bundle testers used; a rebuild would not.
- By hand: run the workflow from `main` and pick a track. `none` only builds, `dry_run` uploads, validates and discards.
- Every upload needs a higher versionCode, so a new `BONE_VERSION`.
- The API accepts only `draft` releases until Google has approved the app for the first time.

### Access

| What | Where |
|---|---|
| Upload key | `google-play` environment secrets `PLAY_UPLOAD_KEYSTORE_BASE64`, `PLAY_UPLOAD_STORE_PASSWORD`; original on the owner's Mac |
| Google login | Workload Identity Federation (`PLAY_WORKLOAD_IDENTITY_PROVIDER`): GitHub's signed token for this repo and environment becomes a 30-minute Google token. No key file |
| Google Cloud project | `sharath-ai-play` on the owner's personal Google account; pool `github`, provider `github` |
| Service account | `PLAY_SERVICE_ACCOUNT`, `bone-play-release@sharath-ai-play.iam.gserviceaccount.com`. In Play Console: Bone only, view app information and release to testing tracks |

**Play access check** (`play-access-check.yml`) tests all of this in a minute without a build and changes nothing on Play:
`gh workflow run play-access-check.yml`. Run it after changing any of the above.

Another app reuses the project and pool: give it its own service account, and let only that repo's environment use it
(`attribute.deploy` is `<repository id>:<environment>`).

Google holds the real app signing key. If the upload key leaks, reset it under Play Console → App signing.

### Bundle on the Mac

```sh
export BONE_UPLOAD_STORE_PASSWORD="$(security find-generic-password -s bone-play-upload-key -w)"
scripts/make_aab.py bone-arm64-v8a.apk bone-play.aab --aapt2 <aapt2> --bundletool <bundletool.jar> \
  --keystore ~/Private/bone-signing/bone-upload.jks
```

It refuses an APK that still contains the self-updater, and drops permissions the Play build doesn't use. To repack a
build Play already has, add `--version-code OLD NEW`.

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
