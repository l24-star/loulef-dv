package com.loulef.dv;

import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import com.yausername.youtubedl_android.mapper.VideoFormat;
import com.yausername.youtubedl_android.mapper.VideoInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Analyse + format selection helpers shared by the UI and the service. */
public final class Engine {

    private Engine() {
    }

    public static VideoInfo info(String url) throws Exception {
        YoutubeDLRequest request = new YoutubeDLRequest(url);
        request.addOption("--no-playlist");
        request.addOption("--no-warnings");
        return YoutubeDL.getInstance().getInfo(request);
    }

    public static List<Quality> qualities(VideoInfo info) {
        List<Quality> out = new ArrayList<>();
        List<VideoFormat> formats = info.getFormats();
        if (formats == null) {
            return out;
        }

        /* highest frame rate offered at each height, so 60 fps wins over 30 fps */
        Map<Integer, Integer> maxFps = new TreeMap<>(Collections.reverseOrder());
        for (VideoFormat f : formats) {
            if (f.getHeight() <= 0) {
                continue;
            }
            String vcodec = f.getVcodec();
            if (vcodec == null || "none".equalsIgnoreCase(vcodec)) {
                continue;
            }
            maxFps.put(f.getHeight(), Math.max(maxFps.getOrDefault(f.getHeight(), 0), f.getFps()));
        }

        Map<Integer, VideoFormat> best = new TreeMap<>(Collections.reverseOrder());
        for (VideoFormat f : formats) {
            if (f.getHeight() <= 0) {
                continue;
            }
            String vcodec = f.getVcodec();
            if (vcodec == null || "none".equalsIgnoreCase(vcodec)) {
                continue;
            }
            if (maxFps.getOrDefault(f.getHeight(), 0) >= 50 && f.getFps() < 50) {
                continue;
            }
            VideoFormat current = best.get(f.getHeight());
            if (current == null || score(f) > score(current)) {
                best.put(f.getHeight(), f);
            }
        }

        int added = 0;
        for (Map.Entry<Integer, VideoFormat> entry : best.entrySet()) {
            if (added >= 6) {
                break;
            }
            VideoFormat f = entry.getValue();
            Quality q = new Quality();
            q.height = f.getHeight();
            q.fps = f.getFps();
            q.formatId = f.getFormatId();
            q.ext = f.getExt() == null ? "mp4" : f.getExt();
            q.label = q.height + "p";
            if (q.fps > 0) {
                q.label = q.label + " · " + q.fps + " FPS";
            }
            long size = f.getFileSize();
            if (size <= 0) {
                size = f.getFileSizeApproximate();
            }
            if (size <= 0 && f.getTbr() > 0 && info.getDuration() > 0) {
                size = (long) (f.getTbr() * 1000L / 8L) * Math.max(1, info.getDuration());
            }
            q.size = size;
            out.add(q);
            added++;
        }

        Quality bestQ = new Quality();
        bestQ.height = info.getHeight();
        bestQ.fps = 0;
        bestQ.formatId = "best";
        bestQ.ext = "mp4";
        bestQ.label = "Best available";
        bestQ.size = 0;
        out.add(bestQ);
        return out;
    }

    private static int score(VideoFormat f) {
        int s = 0;
        String ext = f.getExt();
        if ("mp4".equalsIgnoreCase(ext)) {
            s += 40;
        }
        String vcodec = f.getVcodec();
        if (vcodec != null && vcodec.startsWith("avc")) {
            s += 30;
        }
        s += Math.min(120, f.getFps() * 2);
        s += Math.min(30, f.getTbr() / 100);
        if (f.getFileSize() > 0) {
            s += 5;
        }
        return s;
    }

    public static String formatExpression(Quality q) {
        if (q == null) {
            return "bestvideo*+bestaudio/best";
        }
        return formatExpressionFromIdAndHeight(q.formatId, q.height);
    }

    /**
     * Build a selector that survives a re-extraction. Stream ids from some sites
     * (TikTok, Instagram, Facebook, YouTube live) are temporary: the id shown by
     * the analysis step can be gone when the download starts, which made yt-dlp
     * answer "Requested format is not available" even though the height exists.
     * So the id is only a preference and every fallback is height based.
     */
    public static String formatExpressionFromIdAndHeight(String formatId, int height) {
        StringBuilder sb = new StringBuilder();
        boolean hasId = formatId != null && !formatId.isEmpty() && !"best".equals(formatId);
        if (hasId) {
            sb.append(formatId).append("+bestaudio/").append(formatId).append('/');
        }
        if (height > 0) {
            sb.append("bestvideo[height<=").append(height).append("]+bestaudio/")
                    .append("best[height<=").append(height).append("]/");
        }
        sb.append("bestvideo*+bestaudio/best");
        return sb.toString();
    }

    public static String formatExpressionFromId(String formatId) {
        return formatExpressionFromIdAndHeight(formatId, 0);
    }

    public static String formatDuration(int seconds) {
        if (seconds <= 0) {
            return "";
        }
        int h = seconds / 3600;
        int m = (seconds % 3600) / 60;
        int s = seconds % 60;
        if (h > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.US, "%d:%02d", m, s);
    }

    public static String formatSize(long bytes) {
        if (bytes <= 0) {
            return "—";
        }
        double mb = bytes / (1024.0 * 1024.0);
        if (mb >= 1024) {
            return String.format(Locale.US, "%.1f GB", mb / 1024.0);
        }
        if (mb >= 1) {
            return String.format(Locale.US, "%.0f MB", mb);
        }
        return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
    }

    public static class Quality {
        public String formatId;
        public String label;
        public String ext;
        public int height;
        public int fps;
        public long size;
    }
}
