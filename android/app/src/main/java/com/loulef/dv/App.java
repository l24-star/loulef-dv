package com.loulef.dv;

import android.app.Application;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.text.TextUtils;
import android.util.Log;

import com.yausername.youtubedl_android.YoutubeDL;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns the on-device yt-dlp engine. Initialisation unpacks python + ffmpeg,
 * so it happens once on a background thread and is shared by every screen.
 *
 * <p>Nothing in here may block the UI thread: the splash shows progress and a
 * watchdog, and a stuck python interpreter can never freeze the app forever.</p>
 */
public class App extends Application {

    public interface InitCallback {
        void onReady();

        void onError(String message);
    }

    private static final String TAG = "LoulefEngine";

    /** Unzips the runtime (slow on first boot, never called twice at once). */
    private static volatile ExecutorService enginePool;
    /** Waits for the latch and delivers the callback without blocking anyone. */
    private static final ExecutorService CALLBACKS = Executors.newCachedThreadPool();
    /** Owns the python probe so it can be interrupted. */
    private static final ExecutorService PROBE = Executors.newSingleThreadExecutor();
    /** Fires if the whole boot never completes. */
    private static final ScheduledExecutorService WATCHDOG = Executors.newSingleThreadScheduledExecutor();

    private static final AtomicBoolean STARTED = new AtomicBoolean(false);
    private static volatile boolean delivered = false;
    private static volatile int generation = 0;

    private static volatile boolean ready = false;
    private static volatile boolean abandoned = false;
    private static volatile boolean resetRequested = false;
    private static volatile String error = null;
    private static volatile String version = "";
    private static volatile String stage = "";
    private static volatile CountDownLatch latch = new CountDownLatch(1);

    @Override
    public void onCreate() {
        super.onCreate();
    }

    public static void ensureInit(Context context, InitCallback callback) {
        final Context app = context.getApplicationContext();
        final AtomicBoolean once = new AtomicBoolean(false);

        if (ready) {
            callback.onReady();
            return;
        }
        if (error != null) {
            callback.onError(error);
            return;
        }

        if (STARTED.compareAndSet(false, true)) {
            delivered = false;
            final int gen = ++generation;
            final ExecutorService pool = Executors.newSingleThreadExecutor();
            enginePool = pool;
            pool.execute(() -> {
                try {
                    boot(app);
                    if (!abandoned && generation == gen) {
                        ready = true;
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "engine init failed", t);
                    if (!abandoned && generation == gen) {
                        error = friendly(t) + "\n" + describe(app);
                    }
                } finally {
                    latch.countDown();
                }
            });

            // Watchdog: never let the splash spin forever.
            WATCHDOG.schedule(() -> {
                if (generation != gen || delivered || ready) {
                    return;
                }
                Log.w(TAG, "engine boot timed out, stage=" + stage);
                abandoned = true;
                error = "Engine did not answer in time. Tap Retry.\n" + describe(app);
                latch.countDown();
            }, 100, TimeUnit.SECONDS);
        }

        CALLBACKS.execute(() -> {
            try {
                latch.await(130, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (!once.compareAndSet(false, true)) {
                return;
            }
            delivered = true;
            if (ready) {
                callback.onReady();
            } else {
                callback.onError(error == null ? "Engine failed to start" : error);
            }
        });
    }

    /** Two attempts: a clean unpack, then a rebuilt one on failure. */
    private static void boot(Context app) throws Throwable {
        if (resetRequested) {
            resetRequested = false;
            stage = "reset";
            resetEngine(app);
        }
        try {
            initOnce(app);
        } catch (Throwable first) {
            if (abandoned) {
                return;
            }
            Log.w(TAG, "first engine boot failed, rebuilding runtime", first);
            stage = "reset";
            resetEngine(app);
            initOnce(app);
        }
    }

    private static void initOnce(Context app) throws Throwable {
        stage = "unpacking";
        YoutubeDL.getInstance().init(app);
        // init() is only an unzip. Prove the interpreter really runs, with a
        // timeout so a broken python can never hang the splash screen.
        stage = "checking";
        String probe = probeVersion(app);
        if (probe == null || probe.trim().isEmpty()) {
            throw new IllegalStateException("python did not answer");
        }
        version = probe.trim();
        stage = "ready";
        Log.i(TAG, "engine ready: " + version);
    }

    private static String probeVersion(Context app) throws Exception {
        Future<String> future = PROBE.submit(() -> YoutubeDL.getInstance().version(app));
        try {
            return future.get(20, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new IOException("python check timed out");
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) {
                throw (Exception) cause;
            }
            throw new IOException(cause == null ? "python check failed" : cause.getMessage());
        }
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
        abandoned = false;
        delivered = false;
        version = "";
        stage = "";
        resetRequested = true;
        STARTED.set(false);
        latch = new CountDownLatch(1);
        ensureInit(context, callback);
    }

    public static boolean isReady() {
        return ready;
    }

    /** Cached during boot; never talks to python from the UI thread. */
    public static String engineVersion(Context context) {
        String v = version;
        return v == null || v.isEmpty() ? "—" : v;
    }

    /** Coarse progress for the splash ("unpacking", "checking", "ready"). */
    public static String stage() {
        return stage;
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
