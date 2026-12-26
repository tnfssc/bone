// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

package org.chromium.bone.update;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;

import org.chromium.bone.update.BoneUpdateLogic.Channel;
import org.chromium.bone.update.BoneUpdateLogic.Release;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * In-app auto-updater for Bone: checks GitHub Releases, streams ARM64 APKs with mandatory
 * SHA-256 verification against {@code SHA256SUMS.txt}, and installs via Android's
 * {@link PackageInstaller} session API (zero upstream Chromium patches).
 */
@NullMarked
public final class BoneUpdater {
    public enum Status {
        IDLE,
        CHECKING,
        UP_TO_DATE,
        AVAILABLE,
        DOWNLOADING,
        VERIFYING,
        READY_TO_INSTALL,
        INSTALLING,
        ERROR,
    }

    public record Snapshot(
            Status status,
            Channel channel,
            boolean autoCheck,
            String installedVersion,
            long lastCheckedMs,
            @Nullable Release release,
            long downloadedBytes,
            long totalBytes,
            @Nullable File apkFile,
            @Nullable String message) {
        public boolean hasUpdate() {
            return release != null
                    && (status == Status.AVAILABLE
                            || status == Status.DOWNLOADING
                            || status == Status.VERIFYING
                            || status == Status.READY_TO_INSTALL
                            || status == Status.INSTALLING);
        }

        public int progressPercent() {
            if (totalBytes <= 0L) return -1;
            return (int) Math.max(0L, Math.min(100L, (downloadedBytes * 100L) / totalBytes));
        }
    }

    public interface Listener {
        void onUpdateStateChanged(Snapshot snapshot);
    }

    private static final String PREFS = "bone_prefs_v1";
    private static final String KEY_AUTO_CHECK = "update_auto_check";
    private static final String KEY_CHANNEL = "update_channel";
    private static final String KEY_LAST_CHECK_MS = "update_last_check_ms";
    private static final String KEY_NOTIFIED_TAG = "update_notified_tag";
    private static final String UPDATES_DIR = "bone_updates";
    private static final String EXPECTED_RELEASE_PACKAGE = "org.bone.browser";

    private static final long AUTO_CHECK_INTERVAL_MS = 12L * 3600_000L;
    private static final int CONNECT_TIMEOUT_MS = 12_000;
    private static final int READ_TIMEOUT_MS = 25_000;
    private static final int MAX_REDIRECTS = 5;
    private static final int MAX_JSON_BYTES = 1024 * 1024;
    private static final int MAX_SUMS_BYTES = 64 * 1024;

    private static volatile @Nullable BoneUpdater sInstance;

    private final Context mAppContext;
    private final SharedPreferences mPrefs;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "BoneUpdater");
        t.setDaemon(true);
        return t;
    });
    private final CopyOnWriteArrayList<Listener> mListeners = new CopyOnWriteArrayList<>();
    private final AtomicBoolean mCancelDownload = new AtomicBoolean(false);
    private final String mInstalledVersion;

    private volatile Snapshot mSnapshot;
    private volatile boolean mBusy;
    private volatile boolean mPendingInstallAfterPermission;
    private volatile @Nullable HttpURLConnection mActiveDownloadConn;
    private @Nullable WeakReference<Activity> mActiveInstallActivity;
    private @Nullable BroadcastReceiver mActiveReceiver;

    public static BoneUpdater get(Context ctx) {
        BoneUpdater inst = sInstance;
        if (inst != null) return inst;
        synchronized (BoneUpdater.class) {
            if (sInstance == null) sInstance = new BoneUpdater(ctx.getApplicationContext());
            return sInstance;
        }
    }

    private BoneUpdater(Context appCtx) {
        mAppContext = appCtx;
        mPrefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        mInstalledVersion = readInstalledVersion(appCtx);
        Channel ch = readChannel();
        mSnapshot = new Snapshot(
                Status.IDLE,
                ch,
                isAutoCheckEnabled(),
                mInstalledVersion,
                getLastCheckedMs(),
                null,
                0L,
                0L,
                null,
                null);
        mExecutor.execute(this::cleanupStaleFiles);
    }

    public Snapshot snapshot() {
        return mSnapshot;
    }

    public void addListener(Listener l) {
        mListeners.addIfAbsent(l);
        Snapshot cur = mSnapshot;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            l.onUpdateStateChanged(cur);
        } else {
            mMain.post(() -> l.onUpdateStateChanged(mSnapshot));
        }
    }

    public void removeListener(Listener l) {
        mListeners.remove(l);
    }

    public boolean isAutoCheckEnabled() {
        return mPrefs.getBoolean(KEY_AUTO_CHECK, true);
    }

    public void setAutoCheckEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(KEY_AUTO_CHECK, enabled).apply();
        Snapshot cur = mSnapshot;
        publish(new Snapshot(
                cur.status(), cur.channel(), enabled, cur.installedVersion(), cur.lastCheckedMs(),
                cur.release(), cur.downloadedBytes(), cur.totalBytes(), cur.apkFile(), cur.message()));
    }

    public Channel channel() {
        return readChannel();
    }

    public void setChannel(Channel channel) {
        Channel prev = readChannel();
        mPrefs.edit().putString(KEY_CHANNEL, channel.prefValue).apply();
        if (prev != channel) {
            cancelDownload();
            publish(new Snapshot(
                    Status.IDLE, channel, isAutoCheckEnabled(), mInstalledVersion,
                    getLastCheckedMs(), null, 0L, 0L, null, null));
            checkForUpdates(true);
        }
    }

    public long getLastCheckedMs() {
        return mPrefs.getLong(KEY_LAST_CHECK_MS, 0L);
    }

    /** True once per release tag so the user gets at most one non-intrusive toast per version. */
    public boolean consumeToastForTag(String tagName) {
        if (TextUtils.isEmpty(tagName)) return false;
        String last = mPrefs.getString(KEY_NOTIFIED_TAG, "");
        if (tagName.equals(last)) return false;
        mPrefs.edit().putString(KEY_NOTIFIED_TAG, tagName).apply();
        return true;
    }

    /** Schedules a silent, throttled (12h) background check when auto-check is on and online. */
    public void maybeAutoCheck() {
        if (!isAutoCheckEnabled() || mBusy) return;
        long now = System.currentTimeMillis();
        if (now - getLastCheckedMs() < AUTO_CHECK_INTERVAL_MS) return;
        if (!isNetworkAvailable()) return;
        checkForUpdates(false);
    }

    /** Checks GitHub Releases for a newer version on the active channel. */
    public void checkForUpdates(boolean userInitiated) {
        if (mBusy) return;
        mBusy = true;
        Channel ch = readChannel();
        if (userInitiated) {
            publish(new Snapshot(
                    Status.CHECKING, ch, isAutoCheckEnabled(), mInstalledVersion,
                    getLastCheckedMs(), null, 0L, 0L, null, null));
        }
        mExecutor.execute(() -> {
            try {
                String json = fetchText(BoneUpdateLogic.RELEASES_API_URL, MAX_JSON_BYTES, true);
                List<Release> releases = BoneUpdateLogic.parseReleasesJson(json);
                long now = System.currentTimeMillis();
                mPrefs.edit().putLong(KEY_LAST_CHECK_MS, now).apply();

                Release best = BoneUpdateLogic.selectBestRelease(releases, ch, mInstalledVersion);
                if (best == null) {
                    publish(new Snapshot(
                            Status.UP_TO_DATE, ch, isAutoCheckEnabled(), mInstalledVersion,
                            now, null, 0L, 0L, null, null));
                    return;
                }
                File existing = cachedApkFile(best.tagName());
                if (existing.isFile() && existing.length() > 0L) {
                    String sums = fetchText(best.sha256Url(), MAX_SUMS_BYTES, false);
                    String expected = BoneUpdateLogic.parseSha256Sums(sums, BoneUpdateLogic.APK_ASSET_NAME);
                    if (expected != null && expected.equals(sha256File(existing))) {
                        publish(new Snapshot(
                                Status.READY_TO_INSTALL, ch, isAutoCheckEnabled(), mInstalledVersion,
                                now, best, existing.length(), existing.length(), existing, null));
                        return;
                    }
                    // Stale/corrupt cached file; delete so fresh download succeeds cleanly.
                    //noinspection ResultOfMethodCallIgnored
                    existing.delete();
                }
                publish(new Snapshot(
                        Status.AVAILABLE, ch, isAutoCheckEnabled(), mInstalledVersion,
                        now, best, 0L, best.apkSizeBytes(), null, null));
            } catch (Exception e) {
                if (userInitiated) {
                    publish(new Snapshot(
                            Status.ERROR, ch, isAutoCheckEnabled(), mInstalledVersion,
                            getLastCheckedMs(), null, 0L, 0L, null, friendlyError(e)));
                }
            } finally {
                mBusy = false;
            }
        });
    }

    /** Downloads the available release, verifies SHA-256 against SHA256SUMS.txt, and launches install. */
    public void downloadAndInstall(Activity activity) {
        Snapshot cur = mSnapshot;
        Release rel = cur.release();
        if (rel == null) return;
        if (cur.status() == Status.READY_TO_INSTALL && cur.apkFile() != null && cur.apkFile().isFile()) {
            install(activity);
            return;
        }
        if (mBusy) return;
        mBusy = true;
        mCancelDownload.set(false);
        WeakReference<Activity> actRef = new WeakReference<>(activity);
        Channel ch = cur.channel();

        publish(new Snapshot(
                Status.DOWNLOADING, ch, isAutoCheckEnabled(), mInstalledVersion,
                cur.lastCheckedMs(), rel, 0L, rel.apkSizeBytes(), null, null));

        mExecutor.execute(() -> {
            File dir = updatesDir();
            File finalApk = cachedApkFile(rel.tagName());
            File partApk = new File(dir, safeFileToken(rel.tagName()) + ".apk.part");
            try {
                if (!dir.isDirectory() && !dir.mkdirs()) {
                    throw new IOException("Unable to create update cache directory");
                }
                // 1. Fetch & parse SHA256SUMS.txt first (tiny) before transferring ~135 MB.
                String sums = fetchText(rel.sha256Url(), MAX_SUMS_BYTES, false);
                String expectedSha = BoneUpdateLogic.parseSha256Sums(sums, BoneUpdateLogic.APK_ASSET_NAME);
                if (expectedSha == null) {
                    throw new IOException("Missing SHA-256 checksum for " + BoneUpdateLogic.APK_ASSET_NAME);
                }
                if (mCancelDownload.get()) {
                    restoreAvailable(ch, rel, cur.lastCheckedMs());
                    return;
                }

                // 2. If already cached with valid digest, skip download.
                if (finalApk.isFile() && expectedSha.equals(sha256File(finalApk))) {
                    publish(new Snapshot(
                            Status.READY_TO_INSTALL, ch, isAutoCheckEnabled(), mInstalledVersion,
                            cur.lastCheckedMs(), rel, finalApk.length(), finalApk.length(), finalApk, null));
                    mBusy = false;
                    mMain.post(() -> {
                        Activity a = actRef.get();
                        if (a != null && !a.isFinishing() && !a.isDestroyed()) install(a);
                    });
                    return;
                }

                // 3. Stream APK while hashing SHA-256 in a single pass.
                String actualSha = downloadWithSha256(rel, partApk, ch, cur.lastCheckedMs());
                if (mCancelDownload.get()) {
                    //noinspection ResultOfMethodCallIgnored
                    partApk.delete();
                    restoreAvailable(ch, rel, cur.lastCheckedMs());
                    return;
                }

                publish(new Snapshot(
                        Status.VERIFYING, ch, isAutoCheckEnabled(), mInstalledVersion,
                        cur.lastCheckedMs(), rel, partApk.length(), Math.max(rel.apkSizeBytes(), partApk.length()),
                        null, null));

                if (!expectedSha.equals(actualSha)) {
                    //noinspection ResultOfMethodCallIgnored
                    partApk.delete();
                    throw new IOException("SHA-256 checksum mismatch");
                }
                if (finalApk.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    finalApk.delete();
                }
                if (!partApk.renameTo(finalApk)) {
                    //noinspection ResultOfMethodCallIgnored
                    partApk.delete();
                    throw new IOException("Failed to finalize downloaded APK");
                }

                // Prune any older cached APKs once the new one is verified.
                cleanupOtherFiles(finalApk.getName());

                publish(new Snapshot(
                        Status.READY_TO_INSTALL, ch, isAutoCheckEnabled(), mInstalledVersion,
                        cur.lastCheckedMs(), rel, finalApk.length(), finalApk.length(), finalApk, null));
                mBusy = false;
                mMain.post(() -> {
                    Activity a = actRef.get();
                    if (a != null && !a.isFinishing() && !a.isDestroyed()) install(a);
                });
            } catch (Exception e) {
                //noinspection ResultOfMethodCallIgnored
                partApk.delete();
                if (mCancelDownload.get()) {
                    restoreAvailable(ch, rel, cur.lastCheckedMs());
                } else {
                    publish(new Snapshot(
                            Status.ERROR, ch, isAutoCheckEnabled(), mInstalledVersion,
                            cur.lastCheckedMs(), rel, 0L, rel.apkSizeBytes(), null, friendlyError(e)));
                }
            } finally {
                mBusy = false;
            }
        });
    }

    public void cancelDownload() {
        mCancelDownload.set(true);
        HttpURLConnection conn = mActiveDownloadConn;
        if (conn != null) {
            mActiveDownloadConn = null;
            new Thread(() -> {
                try { conn.disconnect(); } catch (RuntimeException ignored) {}
            }, "BoneUpdaterCancel").start();
        }
    }

    /** Called when an Activity resumes so a pending install continues automatically after permission grant. */
    public void onActivityResumed(Activity activity) {
        if (!mPendingInstallAfterPermission) return;
        if (mAppContext.getPackageManager().canRequestPackageInstalls()) {
            mPendingInstallAfterPermission = false;
            Snapshot cur = mSnapshot;
            if (cur.status() == Status.READY_TO_INSTALL && cur.apkFile() != null && cur.apkFile().isFile()) {
                install(activity);
            }
        }
    }

    /** Hands the verified cached APK to Android's {@link PackageInstaller}. */
    public void install(Activity activity) {
        Snapshot cur = mSnapshot;
        Release rel = cur.release();
        File apkFile = cur.apkFile();
        if (rel == null || apkFile == null || !apkFile.isFile()) return;
        if (mBusy) return;

        PackageManager pm = mAppContext.getPackageManager();
        if (!pm.canRequestPackageInstalls()) {
            mPendingInstallAfterPermission = true;
            publish(new Snapshot(
                    Status.READY_TO_INSTALL, cur.channel(), isAutoCheckEnabled(), mInstalledVersion,
                    cur.lastCheckedMs(), rel, apkFile.length(), apkFile.length(), apkFile,
                    "Allow 'Install unknown apps' for Bone, then return to finish"));
            try {
                Intent intent = new Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + mAppContext.getPackageName()));
                activity.startActivity(intent);
            } catch (RuntimeException e) {
                mPendingInstallAfterPermission = false;
                publish(new Snapshot(
                        Status.ERROR, cur.channel(), isAutoCheckEnabled(), mInstalledVersion,
                        cur.lastCheckedMs(), rel, apkFile.length(), apkFile.length(), apkFile,
                        "Unable to open install permission settings"));
            }
            return;
        }

        mPendingInstallAfterPermission = false;
        mBusy = true;
        mActiveInstallActivity = new WeakReference<>(activity);
        publish(new Snapshot(
                Status.INSTALLING, cur.channel(), isAutoCheckEnabled(), mInstalledVersion,
                cur.lastCheckedMs(), rel, apkFile.length(), apkFile.length(), apkFile, null));

        mExecutor.execute(() -> {
            PackageInstaller.Session session = null;
            int sessionId = -1;
            try {
                PackageInfo archiveInfo = pm.getPackageArchiveInfo(apkFile.getAbsolutePath(), 0);
                if (archiveInfo == null || TextUtils.isEmpty(archiveInfo.packageName)) {
                    throw new IOException("Downloaded file is not a valid Android package");
                }
                String targetPkg = archiveInfo.packageName;
                if (!EXPECTED_RELEASE_PACKAGE.equals(targetPkg)
                        && !mAppContext.getPackageName().equals(targetPkg)) {
                    throw new IOException("Unexpected package ID: " + targetPkg);
                }

                PackageInstaller installer = pm.getPackageInstaller();
                PackageInstaller.SessionParams params =
                        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                params.setAppPackageName(targetPkg);
                params.setSize(apkFile.length());
                params.setInstallReason(PackageManager.INSTALL_REASON_USER);
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);

                sessionId = installer.createSession(params);
                session = installer.openSession(sessionId);
                try (InputStream in = new BufferedInputStream(new FileInputStream(apkFile), 64 * 1024);
                        OutputStream out = session.openWrite("bone_update.apk", 0, apkFile.length())) {
                    byte[] buf = new byte[64 * 1024];
                    int read;
                    while ((read = in.read(buf)) != -1) {
                        out.write(buf, 0, read);
                    }
                    session.fsync(out);
                }

                String action = mAppContext.getPackageName() + ".BONE_UPDATE_INSTALL_" + sessionId;
                registerInstallReceiver(action, rel, apkFile, cur.channel(), cur.lastCheckedMs());

                Intent cb = new Intent(action).setPackage(mAppContext.getPackageName());
                PendingIntent pi = PendingIntent.getBroadcast(
                        mAppContext,
                        sessionId,
                        cb,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
                session.commit(pi.getIntentSender());
                session.close();
                session = null;
            } catch (Exception e) {
                if (session != null) {
                    try { session.abandon(); } catch (RuntimeException ignored) {}
                    try { session.close(); } catch (RuntimeException ignored) {}
                } else if (sessionId >= 0) {
                    try { pm.getPackageInstaller().abandonSession(sessionId); } catch (RuntimeException ignored) {}
                }
                unregisterInstallReceiver();
                mBusy = false;
                publish(new Snapshot(
                        Status.ERROR, cur.channel(), isAutoCheckEnabled(), mInstalledVersion,
                        cur.lastCheckedMs(), rel, apkFile.length(), apkFile.length(), apkFile,
                        friendlyError(e)));
            }
        });
    }

    private void registerInstallReceiver(
            String action, Release rel, File apkFile, Channel ch, long lastCheckedMs) {
        unregisterInstallReceiver();
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    Intent confirm = extractConfirmIntent(intent);
                    if (confirm != null) {
                        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        Activity a = mActiveInstallActivity != null ? mActiveInstallActivity.get() : null;
                        try {
                            if (a != null && !a.isFinishing() && !a.isDestroyed()) a.startActivity(confirm);
                            else mAppContext.startActivity(confirm);
                            return;
                        } catch (RuntimeException ignored) {}
                    }
                }
                unregisterInstallReceiver();
                mBusy = false;
                if (status == PackageInstaller.STATUS_SUCCESS) {
                    //noinspection ResultOfMethodCallIgnored
                    apkFile.delete();
                    publish(new Snapshot(
                            Status.UP_TO_DATE, ch, isAutoCheckEnabled(), mInstalledVersion,
                            lastCheckedMs, null, 0L, 0L, null, "Update installed"));
                } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
                    publish(new Snapshot(
                            Status.READY_TO_INSTALL, ch, isAutoCheckEnabled(), mInstalledVersion,
                            lastCheckedMs, rel, apkFile.length(), apkFile.length(), apkFile, null));
                } else {
                    String detail = installFailureLabel(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
                    publish(new Snapshot(
                            Status.ERROR, ch, isAutoCheckEnabled(), mInstalledVersion,
                            lastCheckedMs, rel, apkFile.length(), apkFile.length(), apkFile, detail));
                }
            }
        };
        mActiveReceiver = receiver;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            mAppContext.registerReceiver(receiver, new IntentFilter(action), Context.RECEIVER_NOT_EXPORTED);
        } else {
            mAppContext.registerReceiver(receiver, new IntentFilter(action));
        }
    }

    @SuppressWarnings("deprecation")
    private static @Nullable Intent extractConfirmIntent(Intent intent) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                : intent.getParcelableExtra(Intent.EXTRA_INTENT);
    }

    private void unregisterInstallReceiver() {
        BroadcastReceiver r = mActiveReceiver;
        if (r != null) {
            mActiveReceiver = null;
            try { mAppContext.unregisterReceiver(r); } catch (RuntimeException ignored) {}
        }
    }

    private void restoreAvailable(Channel ch, Release rel, long lastCheckedMs) {
        publish(new Snapshot(
                Status.AVAILABLE, ch, isAutoCheckEnabled(), mInstalledVersion,
                lastCheckedMs, rel, 0L, rel.apkSizeBytes(), null, null));
    }

    private void publish(Snapshot next) {
        mSnapshot = next;
        mMain.post(() -> {
            for (Listener l : mListeners) l.onUpdateStateChanged(next);
        });
    }

    private Channel readChannel() {
        return Channel.fromPref(mPrefs.getString(KEY_CHANNEL, null), mInstalledVersion);
    }

    private boolean isNetworkAvailable() {
        ConnectivityManager cm = mAppContext.getSystemService(ConnectivityManager.class);
        if (cm == null) return true;
        Network active = cm.getActiveNetwork();
        if (active == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(active);
        return caps != null
                && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    // -------------------------------------------------------------------------
    // Networking & SHA-256 streaming
    // -------------------------------------------------------------------------

    private HttpURLConnection openVerifiedConnection(String urlStr, boolean githubApi) throws IOException {
        String current = urlStr;
        for (int hops = 0; hops <= MAX_REDIRECTS; hops++) {
            if (!BoneUpdateLogic.isAllowedDownloadUrl(current)) {
                throw new IOException("Blocked non-GitHub update URL");
            }
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", "Bone/" + mInstalledVersion + " (Android)");
            if (githubApi) {
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            }
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307
                    || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (TextUtils.isEmpty(loc)) throw new IOException("Empty redirect location");
                current = URI.create(current).resolve(loc).toString();
                continue;
            }
            if (code == 403 || code == 429) {
                conn.disconnect();
                throw new IOException("GitHub rate limit reached; try again shortly");
            }
            if (code < 200 || code >= 300) {
                conn.disconnect();
                throw new IOException("HTTP " + code);
            }
            return conn;
        }
        throw new IOException("Too many redirects");
    }

    private String fetchText(String urlStr, int maxBytes, boolean githubApi) throws IOException {
        HttpURLConnection conn = openVerifiedConnection(urlStr, githubApi);
        try (InputStream in = new BufferedInputStream(conn.getInputStream())) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            int total = 0;
            int read;
            while ((read = in.read(buf)) != -1) {
                total += read;
                if (total > maxBytes) throw new IOException("Response too large");
                out.write(buf, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            conn.disconnect();
        }
    }

    private String downloadWithSha256(Release rel, File partApk, Channel ch, long lastCheckedMs)
            throws IOException {
        HttpURLConnection conn = openVerifiedConnection(rel.apkUrl(), false);
        mActiveDownloadConn = conn;
        try (InputStream in = new BufferedInputStream(conn.getInputStream(), 64 * 1024);
                OutputStream out = new FileOutputStream(partApk)) {
            MessageDigest md = sha256Digest();
            long contentLen = conn.getContentLengthLong();
            long total = contentLen > 0L ? contentLen : rel.apkSizeBytes();
            byte[] buf = new byte[64 * 1024];
            long downloaded = 0L;
            long lastEmitMs = 0L;
            int read;
            while ((read = in.read(buf)) != -1) {
                if (mCancelDownload.get()) return "";
                out.write(buf, 0, read);
                md.update(buf, 0, read);
                downloaded += read;
                long now = SystemClock.uptimeMillis();
                if (now - lastEmitMs >= 100L) {
                    lastEmitMs = now;
                    publish(new Snapshot(
                            Status.DOWNLOADING, ch, isAutoCheckEnabled(), mInstalledVersion,
                            lastCheckedMs, rel, downloaded, Math.max(total, downloaded), null, null));
                }
            }
            out.flush();
            return toHex(md.digest());
        } finally {
            if (mActiveDownloadConn == conn) mActiveDownloadConn = null;
            conn.disconnect();
        }
    }

    // -------------------------------------------------------------------------
    // Cache & formatting helpers
    // -------------------------------------------------------------------------

    private File updatesDir() {
        return new File(mAppContext.getCacheDir(), UPDATES_DIR);
    }

    private File cachedApkFile(String tagName) {
        return new File(updatesDir(), safeFileToken(tagName) + ".apk");
    }

    private void cleanupStaleFiles() {
        File dir = updatesDir();
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            String name = f.getName();
            if (name.endsWith(".part")) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
                continue;
            }
            if (name.endsWith(".apk")) {
                String tag = name.substring(0, name.length() - 4);
                BoneUpdateLogic.BoneVersion v = BoneUpdateLogic.BoneVersion.parse(tag);
                if (v == null || !BoneUpdateLogic.isNewer(v, mInstalledVersion)) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        }
    }

    private void cleanupOtherFiles(String keepFileName) {
        File[] files = updatesDir().listFiles();
        if (files == null) return;
        for (File f : files) {
            if (!keepFileName.equals(f.getName())) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }

    private static String safeFileToken(String tagName) {
        return tagName.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private static String readInstalledVersion(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            if (pi != null && !TextUtils.isEmpty(pi.versionName)) return pi.versionName;
        } catch (Exception ignored) {}
        return "0.0.0";
    }

    private static MessageDigest sha256Digest() throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 unavailable", e);
        }
    }

    private static String sha256File(File f) throws IOException {
        MessageDigest md = sha256Digest();
        try (InputStream in = new BufferedInputStream(new FileInputStream(f), 64 * 1024)) {
            byte[] buf = new byte[64 * 1024];
            int read;
            while ((read = in.read(buf)) != -1) md.update(buf, 0, read);
        }
        return toHex(md.digest());
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >>> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString().toLowerCase(Locale.US);
    }

    private static String friendlyError(Exception e) {
        String msg = e.getMessage();
        if (msg == null || msg.isEmpty()) return "Update failed (" + e.getClass().getSimpleName() + ")";
        if (msg.contains("Unable to resolve host") || msg.contains("Failed to connect")) {
            return "Couldn't reach GitHub — check your connection";
        }
        return msg;
    }

    private static String installFailureLabel(int status, @Nullable String extraMsg) {
        return switch (status) {
            case PackageInstaller.STATUS_FAILURE_BLOCKED -> "Installation was blocked by Android";
            case PackageInstaller.STATUS_FAILURE_CONFLICT -> "Signature conflict with installed package";
            case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "APK is incompatible with this device";
            case PackageInstaller.STATUS_FAILURE_INVALID -> "Downloaded APK failed package validation";
            case PackageInstaller.STATUS_FAILURE_STORAGE -> "Not enough free storage to install update";
            default -> !TextUtils.isEmpty(extraMsg) ? extraMsg : "Installation failed";
        };
    }
}
