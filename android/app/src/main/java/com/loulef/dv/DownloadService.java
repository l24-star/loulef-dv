package com.loulef.dv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.provider.MediaStore;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import kotlin.Unit;
import kotlin.jvm.functions.Function3;

/** Runs one yt-dlp download in the foreground, then publishes it to Movies/LOULEF D.V. */
public class DownloadService extends Service {

    public static final String ACTION_START = "com.loulef.dv.action.START";
    public static final String ACTION_CANCEL = "com.loulef.dv.action.CANCEL";

    public static final String EXTRA_URL = "url";
    public static final String EXTRA_FORMAT = "format";
    public static final String EXTRA_HEIGHT = "height";
    public static final String EXTRA_QUALITY = "quality";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_THUMB = "thumb";

    public static final String EVENT_PROGRESS = "com.loulef.dv.event.PROGRESS";
    public static final String EVENT_DONE = "com.loulef.dv.event.DONE";
    public static final String EVENT_ERROR = "com.loulef.dv.event.ERROR";
    public static final String EXTRA_PERCENT = "percent";
    public static final String EXTRA_LINE = "line";
    public static final String EXTRA_NAME = "name";
    public static final String EXTRA_SIZE = "size";
    public static final String EXTRA_URI = "uri";
    public static final String EXTRA_MESSAGE = "message";

    private static final String CHANNEL = "loulef_downloads";
    private static final int NOTIFICATION_ID = 42;
    private static final String PROCESS_ID = "loulef-download";

    public static volatile boolean running = false;
    public static volatile float progress = 0f;
    public static volatile String statusLine = "";
    public static volatile String activeTitle = "";

    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private Thread worker;
    private String title;
    private String quality;
    private String thumb;

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            return START_NOT_STICKY;
        }
        if (ACTION_CANCEL.equals(intent.getAction())) {
            cancel();
            return START_NOT_STICKY;
        }

        final String url = intent.getStringExtra(EXTRA_URL);
        final String format = intent.getStringExtra(EXTRA_FORMAT);
        final int formatHeight = intent.getIntExtra(EXTRA_HEIGHT, 0);
        title = intent.getStringExtra(EXTRA_TITLE);
        quality = intent.getStringExtra(EXTRA_QUALITY);
        thumb = intent.getStringExtra(EXTRA_THUMB);
        if (url == null || url.isEmpty()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (title == null || title.trim().isEmpty()) {
            title = "video";
        }

        running = true;
        progress = 0f;
        statusLine = getString(R.string.preparing);
        activeTitle = title;
        cancelled.set(false);

        ServiceCompat.startForeground(this, NOTIFICATION_ID,
                buildNotification(title, 0, getString(R.string.preparing)),
                Build.VERSION.SDK_INT >= 29 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC : 0);

        worker = new Thread(() -> download(url, format, formatHeight), "loulef-download");
        worker.start();
        return START_NOT_STICKY;
    }

    private void cancel() {
        cancelled.set(true);
        try {
            YoutubeDL.getInstance().destroyProcessById(PROCESS_ID);
        } catch (Throwable ignored) {
        }
        broadcastError(getString(R.string.cancelled));
        stopForeground(true);
        running = false;
        stopSelf();
    }

    private void download(String url, String formatId, int formatHeight) {
        // The service can be restarted by the system; make sure the engine is up.
        long deadline = System.currentTimeMillis() + 90_000L;
        while (!App.isReady() && System.currentTimeMillis() < deadline && !cancelled.get()) {
            try {
                Thread.sleep(250L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (!App.isReady()) {
            fail(getString(R.string.download_failed));
            return;
        }

        File dir = new File(getCacheDir(), "downloads");
        if (!dir.exists() && !dir.mkdirs()) {
            fail(getString(R.string.error_storage));
            return;
        }
        cleanup(dir);

        try {
            YoutubeDLRequest request = new YoutubeDLRequest(url);
            request.addOption("-f", Engine.formatExpressionFromIdAndHeight(formatId, formatHeight));
            request.addOption("--no-playlist");
            request.addOption("--no-warnings");
            request.addOption("--merge-output-format", "mp4");
            request.addOption("-o", new File(dir, "%(title).70B [%(id)s].%(ext)s").getAbsolutePath());
            request.addOption("--newline");
            request.addOption("--no-mtime");

            Function3<Float, Long, String, Unit> callback = (percent, eta, line) -> {
                if (cancelled.get()) {
                    return Unit.INSTANCE;
                }
                float p = percent == null ? 0f : percent;
                progress = Math.max(0f, Math.min(1f, p));
                String status = String.format(Locale.US, "%d%%", Math.round(progress * 100));
                if (eta != null && eta > 0 && progress < 1f) {
                    status = status + " · " + formatEta(eta);
                }
                statusLine = status;
                broadcastProgress(progress, status);
                updateNotification(progress, status);
                return Unit.INSTANCE;
            };

            YoutubeDL.getInstance().execute(request, PROCESS_ID, callback);

            File output = newestFile(dir);
            if (output == null) {
                fail(getString(R.string.error_no_file));
                return;
            }

            statusLine = getString(R.string.saving);
            updateNotification(1f, getString(R.string.saving));
            Saved saved = saveToGallery(output);
            if (saved == null) {
                fail(getString(R.string.error_save));
                return;
            }

            HistoryStore.Item item = new HistoryStore.Item();
            item.title = title;
            item.quality = quality == null ? "" : quality;
            item.size = Engine.formatSize(saved.size);
            item.uri = saved.uri.toString();
            item.date = System.currentTimeMillis();
            item.thumbnail = thumb == null ? "" : thumb;
            HistoryStore.add(this, item);

            //noinspection ResultOfMethodCallIgnored
            output.delete();

            progress = 1f;
            running = false;
            statusLine = getString(R.string.download_complete);
            updateNotification(1f, getString(R.string.download_complete));

            Intent done = new Intent(EVENT_DONE);
            done.putExtra(EXTRA_NAME, saved.name);
            done.putExtra(EXTRA_SIZE, saved.size);
            done.putExtra(EXTRA_URI, saved.uri.toString());
            LocalBroadcastManager.getInstance(this).sendBroadcast(done);
            notifyFinished(saved.name);

            stopForeground(false);
            stopSelf();
        } catch (Throwable t) {
            if (cancelled.get()) {
                return;
            }
            fail(friendly(t));
        }
    }

    private void fail(String message) {
        running = false;
        progress = 0f;
        statusLine = message;
        broadcastError(message);
        stopForeground(true);
        stopSelf();
    }

    private void broadcastProgress(float percent, String line) {
        Intent i = new Intent(EVENT_PROGRESS);
        i.putExtra(EXTRA_PERCENT, percent);
        i.putExtra(EXTRA_LINE, line);
        LocalBroadcastManager.getInstance(this).sendBroadcast(i);
    }

    private void broadcastError(String message) {
        Intent i = new Intent(EVENT_ERROR);
        i.putExtra(EXTRA_MESSAGE, message);
        LocalBroadcastManager.getInstance(this).sendBroadcast(i);
    }

    private static class Saved {
        Uri uri;
        String name;
        long size;
    }

    private Saved saveToGallery(File file) {
        String name = file.getName();
        String mime = name.toLowerCase(Locale.US).endsWith(".webm") ? "video/webm" : "video/mp4";
        long size = file.length();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Video.Media.DISPLAY_NAME, name);
                values.put(MediaStore.Video.Media.MIME_TYPE, mime);
                values.put(MediaStore.Video.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_MOVIES + "/LOULEF D.V");
                values.put(MediaStore.Video.Media.IS_PENDING, 1);
                Uri uri = getContentResolver().insert(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
                if (uri == null) {
                    return null;
                }
                try (InputStream in = new FileInputStream(file);
                     OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) {
                        return null;
                    }
                    copy(in, out);
                }
                values.clear();
                values.put(MediaStore.Video.Media.IS_PENDING, 0);
                getContentResolver().update(uri, values, null, null);
                Saved saved = new Saved();
                saved.uri = uri;
                saved.name = name;
                saved.size = size;
                return saved;
            } else {
                File movies = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES);
                File folder = new File(movies, "LOULEF D.V");
                if (!folder.exists() && !folder.mkdirs()) {
                    return null;
                }
                File out = uniqueTarget(folder, name);
                try (InputStream in = new FileInputStream(file);
                     OutputStream os = new FileOutputStream(out)) {
                    copy(in, os);
                }
                MediaScannerConnection.scanFile(this,
                        new String[]{out.getAbsolutePath()}, new String[]{mime}, null);
                Saved saved = new Saved();
                saved.uri = Uri.fromFile(out);
                saved.name = out.getName();
                saved.size = out.length();
                return saved;
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static File uniqueTarget(File folder, String name) {
        File target = new File(folder, name);
        int index = 1;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        while (target.exists()) {
            target = new File(folder, base + " (" + index + ")" + ext);
            index++;
        }
        return target;
    }

    private static void copy(InputStream in, OutputStream out) throws Exception {
        byte[] buffer = new byte[64 * 1024];
        int read;
        while ((read = in.read(buffer)) > 0) {
            out.write(buffer, 0, read);
        }
        out.flush();
    }

    private static File newestFile(File dir) {
        File best = null;
        File[] files = dir.listFiles();
        if (files == null) {
            return null;
        }
        for (File f : files) {
            if (!f.isFile() || f.getName().endsWith(".part") || f.getName().endsWith(".ytdl")) {
                continue;
            }
            if (best == null || f.lastModified() > best.lastModified()) {
                best = f;
            }
        }
        return best;
    }

    private static void cleanup(File dir) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        long cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L;
        for (File f : files) {
            if (f.lastModified() < cutoff) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                NotificationChannel channel = new NotificationChannel(CHANNEL,
                        getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW);
                channel.setDescription(getString(R.string.notif_channel_desc));
                channel.setShowBadge(false);
                manager.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildNotification(String text, float percent, String line) {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent cancel = new Intent(this, DownloadService.class).setAction(ACTION_CANCEL);
        PendingIntent cancelPending = PendingIntent.getService(this, 1, cancel,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_download)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(text)
                .setContentIntent(content)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setProgress(100, Math.round(percent * 100), percent <= 0)
                .addAction(0, getString(R.string.cancel), cancelPending);

        if (line != null && !line.isEmpty()) {
            builder.setSubText(line);
        }
        return builder.build();
    }

    private void updateNotification(float percent, String text) {
        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.notify(NOTIFICATION_ID, buildNotification(title, percent, text));
        }
    }

    private void notifyFinished(String name) {
        if (!getSharedPreferences("loulef_settings", 0).getBoolean("notifications", true)) {
            return;
        }
        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification done = new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_check)
                .setContentTitle(getString(R.string.download_complete))
                .setContentText(name)
                .setContentIntent(content)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build();
        manager.notify(NOTIFICATION_ID, done);
    }

    private static String formatEta(long seconds) {
        if (seconds < 60) {
            return seconds + "s";
        }
        long m = seconds / 60;
        long s = seconds % 60;
        return m + "m " + s + "s";
    }

    private String friendly(Throwable t) {
        String raw = t.getMessage() == null ? "" : t.getMessage();
        String low = raw.toLowerCase(Locale.US);
        if (low.contains("unsupported url")) {
            return getString(R.string.error_unsupported);
        }
        if (low.contains("private")) {
            return getString(R.string.error_private);
        }
        if (low.contains("sign in") || low.contains("login") || low.contains("cookie")) {
            return getString(R.string.error_login);
        }
        if (low.contains("http error 403") || low.contains("forbidden")) {
            return getString(R.string.error_blocked);
        }
        if (low.contains("unable to download") || low.contains("timed out") || low.contains("network")) {
            return getString(R.string.error_network);
        }
        if (low.contains("ffmpeg")) {
            return getString(R.string.error_merge);
        }
        if (raw.length() > 220) {
            raw = raw.substring(0, 220) + "…";
        }
        return raw.isEmpty() ? getString(R.string.download_failed) : raw;
    }
}
