---
name: QR scan uses Camera2 plus Play services' barcode detector
description: Chromium 159 has no QR scanner on Android; the only decoder in tree is the GMS vision BarcodeDetector, so Bone's scanner works only with Google Play services
---

Found 2026-12-10 (read in source). `chrome/browser/share/qrcode` only generates codes; the only barcode decoder on
Android is `com.google.android.gms.vision.barcode.BarcodeDetector`, used by `services/shape_detection` and already
in the APK (play-services-vision). No ZXing or other decoder in `third_party`; bundling one was ruled out by the task.

`BoneQrScanner.java` (//bone/android:chrome_java): full-screen dialog, Camera2 back camera preview (TextureView,
centre-crop), Y plane of a ≤1280×720 YUV ImageReader fed to the GMS detector, QR only. Camera permission through
WindowAndroid. Result (changed 2026-12-10, review idea): http(s) → a snackbar showing host and path with an "Open" action for 10 s,
so a code never opens a page without a tap and the user sees where it goes; Open loads it in a new tab (or the
empty-state tab). Anything else → "+" search with the text typed in. Lifecycle (review item 12): the scanner closes
when the activity pauses or its preview surface goes away, the preview Surface is made and released on the UI thread,
a decode that lands after close is dropped, and the preview transform follows display rotation. Camera, rotation and
the snackbar from a real scan are not exercisable on the emulator (no camera scene); compiled only. Without Play services (detector not operational) it shows "QR scanning needs Google Play services".
Degoogled devices therefore get no scanning; a bundled decoder (ZXing, Apache-2.0) is the owner's call.
