package com.loulef.dv;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.mapper.VideoInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private static final int REQ_NOTIFICATIONS = 90;
    private static final int REQ_STORAGE = 91;

    private View panelDownloader;
    private View panelHistory;
    private View panelSettings;
    private LinearLayout navDownload;
    private LinearLayout navHistory;
    private LinearLayout navSettings;

    private EditText etUrl;
    private TextView btnAnalyze;
    private View previewCard;
    private ImageView thumbImage;
    private TextView durationBadge;
    private TextView previewTitle;
    private TextView previewMeta;
    private View qualityCard;
    private RecyclerView qualityList;
    private TextView sizeValue;
    private View progressCard;
    private TextView progressTitle;
    private LinearProgressIndicator progressBar;
    private TextView progressPercent;
    private TextView progressLine;
    private TextView statusText;

    private RecyclerView historyList;
    private View historyEmpty;
    private TextView engineVersionView;
    private TextView updateStatus;
    private TextView aboutVersion;
    private View btnUpdateEngine;

    private final List<Engine.Quality> qualities = new ArrayList<>();
    private QualityAdapter qualityAdapter;
    private HistoryAdapter historyAdapter;
    private Engine.Quality selected;
    private String currentUrl;
    private String currentTitle;
    private String currentThumb;
    private boolean analyzing;
    private SharedPreferences prefs;

    private final android.content.BroadcastReceiver receiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null) {
                return;
            }
            if (DownloadService.EVENT_PROGRESS.equals(action)) {
                onProgress(intent.getFloatExtra(DownloadService.EXTRA_PERCENT, 0f),
                        intent.getStringExtra(DownloadService.EXTRA_LINE));
            } else if (DownloadService.EVENT_DONE.equals(action)) {
                onDone(intent.getStringExtra(DownloadService.EXTRA_NAME));
            } else if (DownloadService.EVENT_ERROR.equals(action)) {
                onError(intent.getStringExtra(DownloadService.EXTRA_MESSAGE));
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        findViewById(android.R.id.content).startAnimation(
                android.view.animation.AnimationUtils.loadAnimation(this, R.anim.fade_in));
        prefs = getSharedPreferences("loulef_settings", 0);

        bindViews();
        setupNavigation();
        setupDownloader();
        setupHistory();
        setupSettings();
        requestNotifications();
        syncServiceState();
        refreshHistory();
    }

    private void bindViews() {
        panelDownloader = findViewById(R.id.panelDownloader);
        panelHistory = findViewById(R.id.panelHistory);
        panelSettings = findViewById(R.id.panelSettings);
        navDownload = findViewById(R.id.navDownload);
        navHistory = findViewById(R.id.navHistory);
        navSettings = findViewById(R.id.navSettings);

        etUrl = findViewById(R.id.etUrl);
        btnAnalyze = findViewById(R.id.btnAnalyze);
        previewCard = findViewById(R.id.previewCard);
        thumbImage = findViewById(R.id.thumbImage);
        durationBadge = findViewById(R.id.durationBadge);
        previewTitle = findViewById(R.id.previewTitle);
        previewMeta = findViewById(R.id.previewMeta);
        qualityCard = findViewById(R.id.qualityCard);
        qualityList = findViewById(R.id.qualityList);
        sizeValue = findViewById(R.id.sizeValue);
        progressCard = findViewById(R.id.progressCard);
        progressTitle = findViewById(R.id.progressTitle);
        progressBar = findViewById(R.id.progressBar);
        progressPercent = findViewById(R.id.progressPercent);
        progressLine = findViewById(R.id.progressLine);
        statusText = findViewById(R.id.statusText);

        historyList = findViewById(R.id.historyList);
        historyEmpty = findViewById(R.id.historyEmpty);
        engineVersionView = findViewById(R.id.engineVersion);
        updateStatus = findViewById(R.id.updateStatus);
        aboutVersion = findViewById(R.id.aboutVersion);
        btnUpdateEngine = findViewById(R.id.btnUpdateEngine);
    }

    private void setupNavigation() {
        navDownload.setOnClickListener(v -> showPanel(0));
        navHistory.setOnClickListener(v -> showPanel(1));
        navSettings.setOnClickListener(v -> showPanel(2));
        showPanel(0);
    }

    private void showPanel(int index) {
        View target = index == 0 ? panelDownloader : index == 1 ? panelHistory : panelSettings;
        boolean changed = target.getVisibility() != View.VISIBLE;
        panelDownloader.setVisibility(index == 0 ? View.VISIBLE : View.GONE);
        panelHistory.setVisibility(index == 1 ? View.VISIBLE : View.GONE);
        panelSettings.setVisibility(index == 2 ? View.VISIBLE : View.GONE);
        if (changed) {
            target.startAnimation(android.view.animation.AnimationUtils.loadAnimation(this, R.anim.panel_in));
        }
        navDownload.setSelected(index == 0);
        navHistory.setSelected(index == 1);
        navSettings.setSelected(index == 2);
        if (index == 1) {
            refreshHistory();
        }
    }

    private void setupDownloader() {
        findViewById(R.id.btnPaste).setOnClickListener(v -> pasteLink());
        btnAnalyze.setOnClickListener(v -> analyze());
        findViewById(R.id.btnDownload).setOnClickListener(v -> startDownload());
        findViewById(R.id.btnCancel).setOnClickListener(v -> cancelDownload());
        findViewById(R.id.btnPreview).setOnClickListener(v -> openSource());

        qualityAdapter = new QualityAdapter();
        qualityList.setLayoutManager(new LinearLayoutManager(this, RecyclerView.HORIZONTAL, false));
        qualityList.setAdapter(qualityAdapter);
    }

    private void setupHistory() {
        historyAdapter = new HistoryAdapter();
        historyList.setLayoutManager(new LinearLayoutManager(this));
        historyList.setAdapter(historyAdapter);
        findViewById(R.id.btnClearHistory).setOnClickListener(v -> confirmClearHistory());
    }

    private void setupSettings() {
        engineVersionView.setText(App.engineVersion(this));
        aboutVersion.setText(getString(R.string.app_name) + " · v" + BuildConfig.VERSION_NAME
                + " · Android " + Build.VERSION.RELEASE);

        com.google.android.material.materialswitch.MaterialSwitch switcher =
                findViewById(R.id.switchNotifications);
        switcher.setChecked(prefs.getBoolean("notifications", true));
        switcher.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.edit().putBoolean("notifications", isChecked).apply());

        btnUpdateEngine.setOnClickListener(v -> updateEngine());
        findViewById(R.id.btnClearAllHistory).setOnClickListener(v -> confirmClearHistory());
    }

    private void requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
        }
        if (Build.VERSION.SDK_INT <= 28
                && ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_STORAGE && grantResults.length > 0
                && grantResults[0] != PackageManager.PERMISSION_GRANTED) {
            status(getString(R.string.storage_permission));
        }
    }

    private void pasteLink() {
        ClipboardManager manager = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (manager == null || !manager.hasPrimaryClip()) {
            return;
        }
        ClipData clip = manager.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            return;
        }
        CharSequence text = clip.getItemAt(0).coerceToText(this);
        if (text == null) {
            return;
        }
        String value = text.toString().trim();
        if (value.isEmpty()) {
            return;
        }
        etUrl.setText(value);
        etUrl.setSelection(value.length());
        if (value.startsWith("http")) {
            analyze();
        }
    }

    private void analyze() {
        final String url = etUrl.getText().toString().trim();
        if (url.isEmpty()) {
            status(getString(R.string.link_required));
            return;
        }
        if (!url.startsWith("http")) {
            status(getString(R.string.link_required));
            return;
        }
        if (analyzing) {
            return;
        }
        analyzing = true;
        setAnalyzing(true);
        status(getString(R.string.analyzing));
        previewCard.setVisibility(View.GONE);
        qualityCard.setVisibility(View.GONE);

        new Thread(() -> {
            try {
                VideoInfo info = Engine.info(url);
                runOnUiThread(() -> showInfo(url, info));
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    analyzing = false;
                    setAnalyzing(false);
                    status(getString(R.string.analyze_failed, friendly(t)));
                });
            }
        }, "loulef-analyze").start();
    }

    private void setAnalyzing(boolean busy) {
        btnAnalyze.setEnabled(!busy);
        btnAnalyze.setAlpha(busy ? 0.55f : 1f);
        btnAnalyze.setText(busy ? getString(R.string.analyzing) : getString(R.string.analyze));
    }

    private void showInfo(String url, VideoInfo info) {
        analyzing = false;
        setAnalyzing(false);
        currentUrl = url;
        currentTitle = info.getTitle() == null ? "Untitled video" : info.getTitle();
        currentThumb = info.getThumbnail();

        previewCard.setVisibility(View.VISIBLE);
        previewTitle.setText(currentTitle);

        StringBuilder meta = new StringBuilder();
        if (info.getUploader() != null && !info.getUploader().isEmpty()) {
            meta.append(info.getUploader());
        }
        if (info.getExtractor() != null && !info.getExtractor().isEmpty()) {
            if (meta.length() > 0) {
                meta.append(" · ");
            }
            meta.append(info.getExtractor());
        }
        if (info.getDuration() > 0) {
            if (meta.length() > 0) {
                meta.append(" · ");
            }
            meta.append(Engine.formatDuration(info.getDuration()));
        }
        previewMeta.setText(meta.toString());

        String duration = Engine.formatDuration(info.getDuration());
        durationBadge.setText(duration);
        durationBadge.setVisibility(duration.isEmpty() ? View.GONE : View.VISIBLE);

        if (currentThumb != null && !currentThumb.isEmpty()) {
            Glide.with(this)
                    .load(currentThumb)
                    .transition(DrawableTransitionOptions.withCrossFade(220))
                    .centerCrop()
                    .into(thumbImage);
        } else {
            thumbImage.setImageDrawable(null);
        }

        qualities.clear();
        qualities.addAll(Engine.qualities(info));
        selected = qualities.isEmpty() ? null : qualities.get(0);
        qualityAdapter.notifyDataSetChanged();
        qualityCard.setVisibility(View.VISIBLE);
        updateSize();
        status("");
    }

    private void updateSize() {
        if (selected == null) {
            sizeValue.setText(R.string.size_placeholder);
            return;
        }
        String size = Engine.formatSize(selected.size);
        sizeValue.setText(size);
    }

    private void startDownload() {
        if (DownloadService.running) {
            status(getString(R.string.download_started));
            return;
        }
        if (selected == null) {
            status(getString(R.string.select_quality));
            return;
        }
        if (currentUrl == null) {
            status(getString(R.string.link_required));
            return;
        }

        Intent intent = new Intent(this, DownloadService.class)
                .setAction(DownloadService.ACTION_START)
                .putExtra(DownloadService.EXTRA_URL, currentUrl)
                .putExtra(DownloadService.EXTRA_FORMAT, selected.formatId)
                .putExtra(DownloadService.EXTRA_HEIGHT, selected.height)
                .putExtra(DownloadService.EXTRA_QUALITY, selected.label)
                .putExtra(DownloadService.EXTRA_TITLE, currentTitle)
                .putExtra(DownloadService.EXTRA_THUMB, currentThumb);
        ContextCompat.startForegroundService(this, intent);

        progressCard.setVisibility(View.VISIBLE);
        progressBar.setProgress(0);
        progressPercent.setText(R.string.progress_zero);
        progressLine.setText("");
        progressTitle.setText(currentTitle);
        DownloadService.running = true;
        status(getString(R.string.download_started));
    }

    private void cancelDownload() {
        startService(new Intent(this, DownloadService.class)
                .setAction(DownloadService.ACTION_CANCEL));
        DownloadService.running = false;
        progressCard.setVisibility(View.GONE);
        status(getString(R.string.cancelled));
    }

    private void onProgress(float percent, String line) {
        progressCard.setVisibility(View.VISIBLE);
        progressBar.setProgress(Math.round(percent * 100));
        progressPercent.setText(String.format(Locale.US, "%d%%", Math.round(percent * 100)));
        progressLine.setText(line == null ? "" : line);
        if (currentTitle != null) {
            progressTitle.setText(currentTitle);
        }
    }

    private void onDone(String name) {
        progressCard.setVisibility(View.GONE);
        DownloadService.running = false;
        String message = getString(R.string.download_complete);
        if (name != null && !name.isEmpty()) {
            message = message + " · " + name;
        }
        status(message);
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        refreshHistory();
    }

    private void onError(String message) {
        progressCard.setVisibility(View.GONE);
        DownloadService.running = false;
        status(message == null ? getString(R.string.download_failed) : message);
    }

    private void syncServiceState() {
        if (DownloadService.running) {
            progressCard.setVisibility(View.VISIBLE);
            progressBar.setProgress(Math.round(DownloadService.progress * 100));
            progressPercent.setText(String.format(Locale.US, "%d%%",
                    Math.round(DownloadService.progress * 100)));
            progressLine.setText(DownloadService.statusLine);
            progressTitle.setText(DownloadService.activeTitle);
        }
    }

    private void openSource() {
        if (currentUrl == null) {
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)));
        } catch (Exception ignored) {
        }
    }

    private void updateEngine() {
        btnUpdateEngine.setEnabled(false);
        updateStatus.setText(R.string.updating);
        final Context app = getApplicationContext();
        new Thread(() -> {
            String message;
            try {
                YoutubeDL.UpdateStatus result = YoutubeDL.getInstance()
                        .updateYoutubeDL(app, YoutubeDL.UpdateChannel._STABLE);
                message = result == YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE
                        ? getString(R.string.engine_current)
                        : getString(R.string.engine_updated);
            } catch (Throwable t) {
                message = getString(R.string.engine_update_failed, friendly(t));
            }
            final String finalMessage = message;
            runOnUiThread(() -> {
                btnUpdateEngine.setEnabled(true);
                updateStatus.setText(finalMessage);
                engineVersionView.setText(App.engineVersion(MainActivity.this));
            });
        }, "loulef-update").start();
    }

    private void refreshHistory() {
        List<HistoryStore.Item> items = HistoryStore.load(this);
        historyAdapter.setItems(items);
        historyEmpty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        historyList.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void confirmClearHistory() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.clear_history)
                .setMessage(R.string.clear_history_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.clear, (dialog, which) -> {
                    HistoryStore.clear(this);
                    refreshHistory();
                    status(getString(R.string.history_cleared));
                })
                .show();
    }

    private void status(String message) {
        statusText.setText(message == null ? "" : message);
        statusText.setTextColor(ContextCompat.getColor(this,
                message != null && message.startsWith(getString(R.string.download_complete))
                        ? R.color.ok : R.color.muted));
    }

    @Override
    protected void onStart() {
        super.onStart();
        android.content.IntentFilter filter = new android.content.IntentFilter();
        filter.addAction(DownloadService.EVENT_PROGRESS);
        filter.addAction(DownloadService.EVENT_DONE);
        filter.addAction(DownloadService.EVENT_ERROR);
        LocalBroadcastManager.getInstance(this).registerReceiver(receiver, filter);
    }

    @Override
    protected void onStop() {
        LocalBroadcastManager.getInstance(this).unregisterReceiver(receiver);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        syncServiceState();
        refreshHistory();
    }

    @Override
    public void onBackPressed() {
        if (panelDownloader.getVisibility() != View.VISIBLE) {
            showPanel(0);
        } else {
            super.onBackPressed();
        }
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
        if (low.contains("403") || low.contains("forbidden")) {
            return getString(R.string.error_blocked);
        }
        if (low.contains("timed out") || low.contains("network") || low.contains("unable to download")) {
            return getString(R.string.error_network);
        }
        if (raw.length() > 200) {
            raw = raw.substring(0, 200) + "…";
        }
        return raw.isEmpty() ? getString(R.string.download_failed) : raw;
    }

    private class QualityAdapter extends RecyclerView.Adapter<QualityAdapter.VH> {

        class VH extends RecyclerView.ViewHolder {
            final TextView label;
            final TextView meta;

            VH(@NonNull View itemView) {
                super(itemView);
                label = itemView.findViewById(R.id.qLabel);
                meta = itemView.findViewById(R.id.qMeta);
            }
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull android.view.ViewGroup parent, int viewType) {
            View view = getLayoutInflater().inflate(R.layout.item_quality, parent, false);
            return new VH(view);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            Engine.Quality q = qualities.get(position);
            holder.label.setText(q.label);
            String meta = q.ext.toUpperCase(Locale.US);
            if (q.size > 0) {
                meta = meta + " · " + Engine.formatSize(q.size);
            }
            holder.meta.setText(meta);
            holder.itemView.setSelected(q == selected);
            holder.itemView.setOnClickListener(v -> {
                selected = q;
                notifyDataSetChanged();
                updateSize();
            });
        }

        @Override
        public int getItemCount() {
            return qualities.size();
        }
    }

    private class HistoryAdapter extends RecyclerView.Adapter<HistoryAdapter.VH> {

        private final List<HistoryStore.Item> items = new ArrayList<>();

        void setItems(List<HistoryStore.Item> next) {
            items.clear();
            items.addAll(next);
            notifyDataSetChanged();
        }

        class VH extends RecyclerView.ViewHolder {
            final ImageView thumb;
            final TextView title;
            final TextView meta;
            final View delete;

            VH(@NonNull View itemView) {
                super(itemView);
                thumb = itemView.findViewById(R.id.hThumb);
                title = itemView.findViewById(R.id.hTitle);
                meta = itemView.findViewById(R.id.hMeta);
                delete = itemView.findViewById(R.id.hDelete);
            }
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull android.view.ViewGroup parent, int viewType) {
            return new VH(getLayoutInflater().inflate(R.layout.item_history, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            HistoryStore.Item item = items.get(position);
            holder.title.setText(item.title);
            holder.meta.setText(item.quality + " · " + item.size + " · "
                    + HistoryStore.formatDate(item.date));
            if (item.thumbnail != null && item.thumbnail.startsWith("http")) {
                Glide.with(MainActivity.this).load(item.thumbnail).centerCrop().into(holder.thumb);
            } else {
                holder.thumb.setImageDrawable(null);
            }
            holder.itemView.setOnClickListener(v -> openVideo(item.uri));
            holder.delete.setOnClickListener(v -> {
                HistoryStore.remove(MainActivity.this, item.uri);
                refreshHistory();
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }

    private void openVideo(String uri) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(Uri.parse(uri), "video/*");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(intent);
        } catch (Exception e) {
            status(getString(R.string.open_failed));
        }
    }
}
