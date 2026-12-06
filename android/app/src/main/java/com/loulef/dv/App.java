package com.loulef.dv;

import android.app.Application;
import android.content.Context;

import com.yausername.youtubedl_android.YoutubeDL;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns the on-device yt-dlp engine. Initialisation unpacks python + ffmpeg,
 * so it happens once on a background thread and is shared by every screen.
 */
public class App extends Application {

    public interface InitCallback {
        void onReady();

        void onError(String message);
    }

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
                    YoutubeDL.getInstance().init(app);
                    ready = true;
                } catch (Throwable t) {
                    error = friendly(t);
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

    public static void retry(Context context, InitCallback callback) {
        error = null;
        ready = false;
        STARTED.set(false);
        latch = new CountDownLatch(1);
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
