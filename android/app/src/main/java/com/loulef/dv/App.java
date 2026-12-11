package com.loulef.dv;

import android.app.Application;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.text.TextUtils;
import android.util.Log;

import com.yausername.youtubedl_android.YoutubeDL;

import java.io.File;
import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns the on-device yt-dlp engine. Initialisation unpacks python + ffmpeg,
 * so it happens once on a background thread and is shared by every screen.
 *
 * <p>init() only unzips files; it never proves that the python binary can run.
 * On some devices the bundled launcher fails at exec time, so every boot ends
 * with a real probe ({@code yt-dlp --version}). If the probe fails the unpacked
 * runtime is deleted and rebuilt once, then the exact device state is reported
 * instead of a silent "engine failed".</p>
 */
public class App extends Application {

    public interface InitCallback {
        void onReady();

        void onError(String message);
    }

    private static final String TAG = "LoulefEngine";
    private static final ExecutorService ENGINE = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean STARTED = new AtomicBoolean(false);

    private static volatile boolean ready = false;
    private static volatile String error = null;
    private static volatile CountDownLatch latch = new CountDownLatch(1);

    @Override
    public void onCreate() {
        super.onCreate();
    }

    public static void ensureInit(Context context, InitCallback callback) {
        final Context app = context.getApplicationContext();
        if (ready) {
            callback.onReady();
            return;
        }
        if (error != null) {
            callback.onError(error);
            return;
        }
        if (STARTED.compareAndSet(false, true)) {
            ENGINE.execute(() -> {
                try {
                    boot(app);
                    ready = true;
                } catch (Throwable t) {
                    Log.e(TAG, "engine init failed", t);
                    error = friendly(t) + "\n" + describe(app);
                } finally {
                    latch.countDown();
                }
            });
        }
        ENGINE.execute(() -> {
            try {
                latch.await();
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            if (ready) {
                callback.onReady();
            } else {
                callback.onError(error == null ? "Engine failed to start" : error);
            }
        });
    }

    /** Two attempts: a clean unpack, then a rebuilt one on failure. */
    private static void boot(Context app) throws Throwable {
        try {
            initOnce(app);
        } catch (Throwable first) {
            Log.w(TAG, "first engine boot failed, rebuilding runtime", first);
            resetEngine(app);
            initOnce(app);
        }
    }

    private static void initOnce(Context app) throws Throwable {
        YoutubeDL.getInstance().init(app);
        // init() is only an unzip. Prove the interpreter really runs.
        String version = YoutubeDL.getInstance().version(app);
        if (version == null || version.trim().isEmpty()) {
            throw new IllegalStateException("python did not answer");
        }
        Log.i(TAG, "engine ready: " + version);
    }

    /**
     * Removes the unpacked python runtime so the next init unzips it again.
     * The library caches the python payload size in shared preferences; clearing
     * the folders is enough because a missing folder forces a fresh unzip.
     */
    private static void resetEngine(Context app) {
        try {
            File root = new File(app.getNoBackupFilesDir(), "youtubedl-android");
            deleteTree(new File(root, "packages/python"));
            deleteTree(new File(root, "packages/ffmpeg"));
            resetInitializedFlag();
        } catch (Throwable t) {
            Log.w(TAG, "could not reset engine cache", t);
        }
    }

    private static void resetInitializedFlag() {
        try {
            Field field = YoutubeDL.class.getDeclaredField("initialized");
            field.setAccessible(true);
            field.set(null, false);
        } catch (Throwable ignored) {
        }
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteTree(child);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    public static void retry(Context context, InitCallback callback) {
        error = null;
        ready = false;
        STARTED.set(false);
        latch = new CountDownLatch(1);
        resetEngine(context.getApplicationContext());
        ensureInit(context, callback);
    }

    public static boolean isReady() {
        return ready;
    }

    public static String engineVersion(Context context) {
        try {
            String version = YoutubeDL.getInstance().version(context);
            if (version == null || version.isEmpty()) {
                version = YoutubeDL.getInstance().versionName(context);
            }
            return version == null || version.isEmpty() ? "2026.11.23" : version;
        } catch (Throwable t) {
            return "2026.11.23";
        }
    }

    /**
     * Human readable device state attached to engine errors, so a failure report
     * says whether the launcher, the ABI or the unpacked runtime is at fault.
     */
    public static String describe(Context context) {
        StringBuilder out = new StringBuilder();
        out.append("Device ").append(TextUtils.join("/", Build.SUPPORTED_ABIS));
        try {
            ApplicationInfo info = context.getApplicationInfo();
            File libPython = new File(info.nativeLibraryDir, "libpython.so");
            out.append(" · launcher ")
                    .append(libPython.exists() ? libPython.length() + " B" : "missing");
            File python = new File(new File(context.getNoBackupFilesDir(), "youtubedl-android"),
                    "packages/python/usr/lib/libpython3.12.so.1.0");
            out.append(" · runtime ")
                    .append(python.exists() ? python.length() + " B" : "missing");
            out.append(" · abi ")
                    .append(Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "unknown");
        } catch (Throwable t) {
            out.append(" · details unavailable");
        }
        return out.toString();
    }

    private static String friendly(Throwable t) {
        String message = t.getMessage();
        if (message == null || message.isEmpty()) {
            message = t.getClass().getSimpleName();
        }
        if (message.length() > 220) {
            message = message.substring(0, 220) + "…";
        }
        return message;
    }
}
