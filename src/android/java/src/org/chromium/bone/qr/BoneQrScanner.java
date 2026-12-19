// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.qr;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.util.SparseArray;
import android.view.Display;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.gms.vision.Frame;
import com.google.android.gms.vision.barcode.Barcode;
import com.google.android.gms.vision.barcode.BarcodeDetector;

import org.chromium.base.ActivityState;
import org.chromium.base.ApplicationStatus;
import org.chromium.base.Log;
import org.chromium.bone.ui.BoneAccent;
import org.chromium.bone.ui.BoneIconDrawable;
import org.chromium.bone.ui.BoneIconDrawable.Glyph;
import org.chromium.bone.ui.BoneSurfaces;
import org.chromium.bone.ui.BoneTheme;
import org.chromium.bone.ui.BoneUiKit;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.ui.base.WindowAndroid;
import org.chromium.ui.widget.Toast;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.function.Consumer;

/** Full-screen Camera2 QR scanner backed by Play Services' barcode detector. */
@NullMarked
public final class BoneQrScanner {
    private static final String TAG = "BoneQrScanner";
    private static final int ANALYSIS_WIDTH = 1280, ANALYSIS_HEIGHT = 720;
    private static @Nullable BoneQrScanner sActive;

    private final Activity mActivity;
    private final Consumer<String> mOnResult;
    private final Dialog mDialog;
    private final TextureView mPreview;
    private final TextView mMessage;
    private final ImageButton mTorchButton;
    private final BoneIconDrawable mTorchOffIcon, mTorchOnIcon;
    private final GradientDrawable mTorchBg;
    private final BarcodeDetector mDetector;
    private final HandlerThread mThread = new HandlerThread("BoneQrScanner");
    private final Handler mHandler, mUiHandler;

    private volatile @Nullable CameraDevice mCamera;
    private @Nullable CameraCaptureSession mSession;
    private CaptureRequest.@Nullable Builder mPreviewRequest;
    private @Nullable ImageReader mReader;
    private @Nullable Size mPreviewSize;
    private int mSensorOrientation;
    private volatile boolean mDone, mDetectorNotReadyShown;
    private boolean mHasFlash, mTorchOn, mClosed;
    private @Nullable Surface mPreviewSurface;
    private byte @Nullable [] mBuffer;

    private final ApplicationStatus.ActivityStateListener mActivityListener =
            (activity, state) -> {
                if (state == ActivityState.PAUSED
                        || state == ActivityState.STOPPED
                        || state == ActivityState.DESTROYED) {
                    close();
                }
            };

    private BoneQrScanner(Activity activity, Consumer<String> onResult) {
        mActivity = activity;
        mOnResult = onResult;
        mThread.start();
        mHandler = new Handler(mThread.getLooper());
        mUiHandler = new Handler(activity.getMainLooper());
        mDetector =
                new BarcodeDetector.Builder(activity.getApplicationContext())
                        .setBarcodeFormats(Barcode.QR_CODE)
                        .build();

        float dp = activity.getResources().getDisplayMetrics().density;
        FrameLayout root = new FrameLayout(activity);
        root.setBackgroundColor(0xFF0A0A0C);
        mPreview = new TextureView(activity);
        root.addView(mPreview, new FrameLayout.LayoutParams(-1, -1));
        root.addView(new Viewfinder(activity), new FrameLayout.LayoutParams(-1, -1));

        LinearLayout labels = BoneUiKit.col(activity);
        labels.setGravity(Gravity.CENTER_HORIZONTAL);
        mMessage = label(activity, "Point at a QR code", 16, 0xFFFFFFFF);
        labels.addView(mMessage);
        labels.addView(label(activity, "Tap anywhere to close", 13, 0x8CFFFFFF));
        FrameLayout.LayoutParams labelLp = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        labelLp.topMargin = Math.round(2 * (216 / 2f - 40 + 36) * dp);
        root.addView(labels, labelLp);

        mTorchOffIcon = new BoneIconDrawable(dp, Glyph.TORCH_OFF, 22f, 1.8f).setColor(0xFFF4F4F6);
        mTorchOnIcon = new BoneIconDrawable(dp, Glyph.TORCH_ON, 22f, 1.8f).setColor(0xFF141418);
        mTorchBg = BoneSurfaces.oval(0x9916161B, 0x38FFFFFF, Math.max(1, Math.round(dp)));
        mTorchButton = new ImageButton(activity);
        mTorchButton.setImageDrawable(mTorchOffIcon);
        mTorchButton.setScaleType(ImageView.ScaleType.CENTER);
        mTorchButton.setBackground(mTorchBg);
        mTorchButton.setContentDescription("Toggle flashlight");
        mTorchButton.setTooltipText("Toggle flashlight");
        mTorchButton.setVisibility(View.GONE);
        mTorchButton.setOnClickListener(v -> toggleTorch());
        int torchSize = Math.round(52 * dp);
        FrameLayout.LayoutParams torchLp =
                new FrameLayout.LayoutParams(
                        torchSize, torchSize, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        torchLp.bottomMargin = Math.round(40 * dp);
        root.addView(mTorchButton, torchLp);
        root.setOnApplyWindowInsetsListener(
                (v, insets) -> {
                    int margin =
                            insets.getInsets(WindowInsets.Type.navigationBars()).bottom
                                    + Math.round(32 * dp);
                    BoneUiKit.setMarginsIfChanged(mTorchButton, 0, 0, 0, margin);
                    return insets;
                });
        root.setOnClickListener(v -> close());

        mDialog = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        mDialog.setContentView(root);
        mDialog.setOnDismissListener(d -> release());
        Window w = mDialog.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            w.setDecorFitsSystemWindows(false);
            w.setNavigationBarContrastEnforced(false);
            WindowManager.LayoutParams a = w.getAttributes();
            a.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            w.setAttributes(a);
        }
    }

    private static TextView label(Context ctx, String text, int sp, int color) {
        TextView tv = BoneUiKit.text(ctx, text, sp, color, BoneTheme.TYPE_REGULAR);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, 4, 0, 4);
        return tv;
    }

    public static void show(
            Activity activity, @Nullable WindowAndroid window, Consumer<String> onResult) {
        if (window == null || activity.isFinishing() || activity.isDestroyed() || sActive != null) {
            return;
        }
        if (window.hasPermission(Manifest.permission.CAMERA)) {
            new BoneQrScanner(activity, onResult).start();
            return;
        }
        if (!window.canRequestPermission(Manifest.permission.CAMERA)) {
            Toast.makeText(
                            activity,
                            "Allow the camera in Settings > Apps > Bone to scan QR codes",
                            Toast.LENGTH_LONG)
                    .show();
            return;
        }
        window.requestPermissions(
                new String[] {Manifest.permission.CAMERA},
                (perms, res) -> {
                    if (!activity.isFinishing()
                            && !activity.isDestroyed()
                            && sActive == null
                            && res.length > 0
                            && res[0] == PackageManager.PERMISSION_GRANTED) {
                        new BoneQrScanner(activity, onResult).start();
                    }
                });
    }

    private void start() {
        if (mActivity.isFinishing() || mActivity.isDestroyed()) {
            release();
            return;
        }
        sActive = this;
        try {
            mDialog.show();
        } catch (RuntimeException e) {
            Log.w(TAG, "Cannot show QR dialog", e);
            release();
            return;
        }
        ApplicationStatus.registerStateListenerForActivity(mActivityListener, mActivity);
        if (!mDetector.isOperational()) {
            Log.w(TAG, "Barcode detector not operational");
            mDetectorNotReadyShown = true;
            mMessage.setText("QR scanning needs Google Play services");
        }
        mPreview.setSurfaceTextureListener(
                new TextureView.SurfaceTextureListener() {
                    @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { openCamera(); }
                    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { applyTransform(); }
                    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { close(); return true; }
                    @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {}
                });
        if (mPreview.isAvailable()) openCamera();
    }

    @SuppressLint("MissingPermission")
    private void openCamera() {
        CameraManager mgr = (CameraManager) mActivity.getSystemService(Context.CAMERA_SERVICE);
        try {
            String id = backCamera(mgr);
            if (id == null) {
                mMessage.setText("No camera");
                return;
            }
            CameraCharacteristics info = mgr.getCameraCharacteristics(id);
            Integer orient = info.get(CameraCharacteristics.SENSOR_ORIENTATION);
            mSensorOrientation = orient == null ? 90 : orient;
            mHasFlash = Boolean.TRUE.equals(info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE));
            mTorchButton.setVisibility(mHasFlash ? View.VISIBLE : View.GONE);
            mPreviewSize = pickSize(info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP));
            mgr.openCamera(
                    id,
                    new CameraDevice.StateCallback() {
                        @Override
                        public void onOpened(CameraDevice camera) {
                            if (mClosed) {
                                camera.close();
                                return;
                            }
                            mCamera = camera;
                            preparePreview();
                        }

                        @Override
                        public void onDisconnected(CameraDevice camera) {
                            camera.close();
                            mCamera = null;
                        }

                        @Override
                        public void onError(CameraDevice camera, int error) {
                            Log.w(TAG, "Camera error " + error);
                            camera.close();
                            mCamera = null;
                        }
                    },
                    mUiHandler);
        } catch (CameraAccessException | SecurityException e) {
            Log.w(TAG, "Cannot open camera", e);
            mMessage.setText("Camera unavailable");
        }
    }

    private static @Nullable String backCamera(CameraManager mgr) throws CameraAccessException {
        String fallback = null;
        for (String id : mgr.getCameraIdList()) {
            Integer facing = mgr.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
            if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) return id;
            if (fallback == null) fallback = id;
        }
        return fallback;
    }

    private static Size pickSize(@Nullable StreamConfigurationMap map) {
        Size best = new Size(ANALYSIS_WIDTH, ANALYSIS_HEIGHT);
        if (map == null) return best;
        Size[] sizes = map.getOutputSizes(ImageFormat.YUV_420_888);
        if (sizes == null || sizes.length == 0) return best;
        Arrays.sort(
                sizes,
                (a, b) ->
                        Long.compare(
                                (long) b.getWidth() * b.getHeight(),
                                (long) a.getWidth() * a.getHeight()));
        for (Size s : sizes) {
            if (s.getWidth() <= ANALYSIS_WIDTH && s.getHeight() <= ANALYSIS_HEIGHT) return s;
        }
        return sizes[sizes.length - 1];
    }

    private void preparePreview() {
        Size size = mPreviewSize;
        SurfaceTexture texture = mPreview.getSurfaceTexture();
        if (mClosed || size == null || texture == null) return;
        texture.setDefaultBufferSize(size.getWidth(), size.getHeight());
        applyTransform();
        Surface preview = mPreviewSurface = new Surface(texture);
        mHandler.post(() -> startSession(preview));
    }

    private void startSession(Surface preview) {
        CameraDevice camera = mCamera;
        Size size = mPreviewSize;
        if (mDone || camera == null || size == null) return;
        ImageReader reader =
                ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.YUV_420_888, 2);
        reader.setOnImageAvailableListener(this::onImage, mHandler);
        mReader = reader;
        try {
            CaptureRequest.Builder req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            req.addTarget(preview);
            req.addTarget(reader.getSurface());
            req.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            req.set(
                    CaptureRequest.FLASH_MODE,
                    mTorchOn ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
            mPreviewRequest = req;
            camera.createCaptureSession(
                    Arrays.asList(preview, reader.getSurface()),
                    new CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(CameraCaptureSession session) {
                            if (mDone) {
                                session.close();
                                return;
                            }
                            mSession = session;
                            try {
                                session.setRepeatingRequest(req.build(), null, mHandler);
                            } catch (CameraAccessException | IllegalStateException e) {
                                Log.w(TAG, "Cannot start preview", e);
                            }
                        }

                        @Override
                        public void onConfigureFailed(CameraCaptureSession session) {
                            Log.w(TAG, "Camera session failed");
                        }
                    },
                    mHandler);
        } catch (CameraAccessException | IllegalStateException e) {
            Log.w(TAG, "Cannot start camera session", e);
        }
    }

    private void applyTransform() {
        Size size = mPreviewSize;
        int viewW = mPreview.getWidth(), viewH = mPreview.getHeight();
        if (size == null || viewW == 0 || viewH == 0) return;
        boolean swap = mSensorOrientation == 90 || mSensorOrientation == 270;
        float bufW = swap ? size.getHeight() : size.getWidth();
        float bufH = swap ? size.getWidth() : size.getHeight();
        Display display = mPreview.getDisplay();
        int degrees =
                switch (display != null ? display.getRotation() : Surface.ROTATION_0) {
                    case Surface.ROTATION_90 -> 90;
                    case Surface.ROTATION_180 -> 180;
                    case Surface.ROTATION_270 -> 270;
                    default -> 0;
                };
        boolean turned = degrees == 90 || degrees == 270;
        float shownW = turned ? bufH : bufW, shownH = turned ? bufW : bufH;
        float cx = viewW / 2f, cy = viewH / 2f;
        float scale = Math.max(viewW / shownW, viewH / shownH);
        Matrix matrix = new Matrix();
        matrix.setScale(bufW / viewW, bufH / viewH, cx, cy);
        if (degrees != 0) matrix.postRotate(-degrees, cx, cy);
        matrix.postScale(scale, scale, cx, cy);
        mPreview.setTransform(matrix);
    }

    private void onImage(ImageReader reader) {
        Image image = reader.acquireLatestImage();
        if (image == null) return;
        try {
            if (mDone || !mDetector.isOperational()) return;
            if (mDetectorNotReadyShown) {
                mDetectorNotReadyShown = false;
                mUiHandler.post(
                        () -> {
                            if (!mClosed) mMessage.setText("Point at a QR code");
                        });
            }
            int w = image.getWidth(), h = image.getHeight(), size = w * h * 3 / 2;
            byte[] buf = mBuffer;
            if (buf == null || buf.length != size) {
                buf = mBuffer = new byte[size];
                Arrays.fill(buf, w * h, size, (byte) 128);
            }
            Image.Plane luma = image.getPlanes()[0];
            ByteBuffer src = luma.getBuffer();
            int stride = luma.getRowStride();
            for (int row = 0; row < h; row++) {
                src.position(row * stride);
                src.get(buf, row * w, Math.min(w, src.remaining()));
            }
            SparseArray<Barcode> codes =
                    mDetector.detect(
                            new Frame.Builder()
                                    .setImageData(ByteBuffer.wrap(buf), w, h, ImageFormat.NV21)
                                    .build());
            for (int i = 0; i < codes.size(); i++) {
                String text = codes.valueAt(i).rawValue;
                if (text == null || text.isEmpty()) continue;
                mDone = true;
                mUiHandler.post(
                        () -> {
                            if (mClosed) return;
                            mPreview.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
                            BoneUiKit.dismissQuietly(mDialog);
                            mOnResult.accept(text);
                        });
                return;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Decode failed", e);
        } finally {
            image.close();
        }
    }

    private void toggleTorch() {
        if (!mHasFlash || mClosed) return;
        mTorchOn = !mTorchOn;
        mTorchBg.setColor(mTorchOn ? 0xFFF4F4F6 : 0x9916161B);
        mTorchButton.setImageDrawable(mTorchOn ? mTorchOnIcon : mTorchOffIcon);
        mTorchButton.setContentDescription(mTorchOn ? "Turn off flashlight" : "Turn on flashlight");
        mTorchButton.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        boolean on = mTorchOn;
        mHandler.post(
                () -> {
                    CameraCaptureSession session = mSession;
                    CaptureRequest.Builder req = mPreviewRequest;
                    if (mDone || session == null || req == null) return;
                    try {
                        req.set(
                                CaptureRequest.FLASH_MODE,
                                on ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
                        session.setRepeatingRequest(req.build(), null, mHandler);
                    } catch (CameraAccessException | IllegalStateException e) {
                        Log.w(TAG, "Cannot toggle flashlight", e);
                    }
                });
    }

    private void close() {
        mClosed = mDone = true;
        BoneUiKit.dismissQuietly(mDialog);
    }

    private void release() {
        if (sActive == this) sActive = null;
        mClosed = mDone = true;
        ApplicationStatus.unregisterActivityStateListener(mActivityListener);
        Surface preview = mPreviewSurface;
        mPreviewSurface = null;
        CameraDevice camera = mCamera;
        mCamera = null;
        mHandler.post(
                () -> {
                    if (mSession != null) mSession.close();
                    if (camera != null) camera.close();
                    if (mReader != null) mReader.close();
                    mSession = null;
                    mPreviewRequest = null;
                    mReader = null;
                    mDetector.release();
                    if (preview != null) mUiHandler.post(preview::release);
                    mThread.quitSafely();
                });
    }

    private static final class Viewfinder extends View {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mRect = new RectF();
        private final float mDp;

        Viewfinder(Context context) {
            super(context);
            mDp = context.getResources().getDisplayMetrics().density;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float side = 216 * mDp, cx = getWidth() / 2f, cy = getHeight() / 2f - 40 * mDp;
            mRect.set(cx - side / 2, cy - side / 2, cx + side / 2, cy + side / 2);
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeWidth(3 * mDp);
            mPaint.setColor(0xEBFFFFFF);
            canvas.drawRoundRect(mRect, 30 * mDp, 30 * mDp, mPaint);
            mPaint.setStyle(Paint.Style.FILL);
            mPaint.setColor(BoneAccent.highlight(getContext(), true, false));
            canvas.drawRect(mRect.left + 14 * mDp, cy - mDp, mRect.right - 14 * mDp, cy + mDp, mPaint);
        }
    }
}
