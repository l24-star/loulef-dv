"use strict";

const { spawn } = require("child_process");
const fs = require("fs");
const fsp = require("fs/promises");
const path = require("path");
const os = require("os");

const isWin = process.platform === "win32";

const FRIENDLY = [
  [/Unsupported URL/i, "This link isn't supported. Paste a direct video page from TikTok, Instagram, Facebook, X or another supported site."],
  [/Video unavailable/i, "This video is unavailable (deleted, private or blocked)."],
  [/This video is private/i, "This video is private."],
  [/login required|Sign in|log in|authentication/i, "This link needs a logged-in session. Add a cookies.txt file in Settings."],
  [/HTTP Error 403/i, "The platform refused the request (403). Try again later or add cookies in Settings."],
  [/HTTP Error 404/i, "Video not found (404). Check the link."],
  [/HTTP Error 429|Too Many Requests/i, "Too many requests. Wait a minute and try again."],
  [/timed out|Timeout/i, "The connection timed out. Check your internet and try again."],
  [/is not a valid URL/i, "That doesn't look like a valid link."],
  [/Unable to download|Unable to extract/i, "Couldn't read this video. The platform may have changed something — update the app."],
  [/No space left/i, "Not enough free disk space."],
  [/ENOENT/i, "A required component is missing. Reinstall the app."],
  [/ffmpeg/i, "ffmpeg error while merging the video. Try another quality."],
  [/Requested format is not available/i, "That quality isn't available for this video. Pick another one."]
];

function friendly(raw) {
  const text = String(raw || "").replace(/\u001b\[[0-9;]*m/g, "").trim();
  for (const [rx, msg] of FRIENDLY) {
    if (rx.test(text)) return msg;
  }
  const tail = text.split(/\r?\n/).filter(Boolean).slice(-2).join(" ");
  return tail ? tail.slice(0, 300) : "Something went wrong.";
}

function humanBytes(n) {
  if (!n || !isFinite(n)) return null;
  const units = ["B", "KB", "MB", "GB"];
  let i = 0;
  let v = n;
  while (v >= 1024 && i < units.length - 1) {
    v /= 1024;
    i++;
  }
  return v.toFixed(v >= 100 ? 0 : v >= 10 ? 1 : 2) + " " + units[i];
}

function runOnce(exe, args, { timeout = 90000, collectLimit = 64 * 1024 * 1024 } = {}) {
  return new Promise((resolve, reject) => {
    const child = spawn(exe, args, { windowsHide: true });
    let out = "";
    let err = "";
    let settled = false;
    const timer = setTimeout(() => {
      if (settled) return;
      settled = true;
      try {
        if (isWin) spawn("taskkill", ["/pid", String(child.pid), "/T", "/F"], { windowsHide: true });
        else child.kill("SIGKILL");
      } catch (e) {}
      reject(new Error("Timed out while reading the link."));
    }, timeout);

    child.stdout.on("data", (d) => {
      if (out.length < collectLimit) out += d.toString("utf8");
    });
    child.stderr.on("data", (d) => {
      if (err.length < 64 * 1024) err += d.toString("utf8");
    });
    child.on("error", (e) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      reject(new Error(friendly(e.message)));
    });
    child.on("close", (code) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      if (code === 0) resolve(out);
      else reject(new Error(friendly(err || out)));
    });
  });
}

/* 60 fps first: if the source offers 50/60 fps at this height, ignore the 30 fps variants */
function pickVideoAtHeight(videos, height) {
  const candidates = videos.filter((f) => f.height === height);
  const highFps = candidates.filter((f) => (f.fps || 0) >= 50);
  const pool = highFps.length ? highFps : candidates;
  return pool.sort((a, b) => scoreFormat(b) - scoreFormat(a))[0];
}

function scoreFormat(f) {
  const fps = f.fps || 0;
  /* prefer H.264 (plays everywhere on Windows/Android), then mp4 container */
  const codecBonus = String(f.vcodec || "").startsWith("avc") || String(f.vcodec || "").startsWith("h264") ? 400 : 0;
  const ext = f.ext === "mp4" ? 200 : f.ext === "webm" ? 50 : 0;
  const hdr = f.dynamic_range && f.dynamic_range !== "SDR" ? -60 : 0;
  return codecBonus + ext + fps * 4 + (f.tbr || 0) / 10 + hdr;
}

function estimateBytes(format, duration) {
  if (!format) return 0;
  const known = format.filesize || format.filesize_approx;
  if (known) return known;
  const kbps = format.tbr || format.abr || 0;
  if (kbps && Number.isFinite(duration) && duration > 0) return (kbps * 1000 * duration) / 8;
  return 0;
}

/* Build a selector that still resolves after a re-extraction. Stream ids from
   some sites (TikTok, Instagram, Facebook, YouTube live) are temporary: the id
   returned by the analysis step can be gone when the download starts, which made
   yt-dlp answer "Requested format is not available" even though the height was
   listed. The id is kept as a preference, every fallback is height based. */
function heightSelector(height, hasAudio) {
  const parts = [];
  if (Number.isFinite(height) && height > 0) {
    if (!hasAudio) parts.push(`bestvideo[height<=${height}]+bestaudio`);
    parts.push(`best[height<=${height}]`);
  }
  parts.push("bestvideo*+bestaudio", "best");
  return parts.join("/");
}

function buildQualities(info) {
  const formats = Array.isArray(info.formats) ? info.formats : [];
  const duration = Number.isFinite(info.duration) ? info.duration : 0;
  const videos = formats.filter(
    (f) => f.vcodec && f.vcodec !== "none" && Number.isFinite(f.height) && f.height > 0
  );
  const audios = formats
    .filter((f) => (!f.vcodec || f.vcodec === "none") && f.acodec && f.acodec !== "none")
    .sort((a, b) => (b.abr || b.tbr || 0) - (a.abr || a.tbr || 0));
  const bestAudio = audios[0] || null;
  const audioSize = estimateBytes(bestAudio, duration);

  const heights = [...new Set(videos.map((v) => v.height))].sort((a, b) => b - a);
  const seen = new Set();
  const out = [];

  for (const height of heights) {
    const pick = pickVideoAtHeight(videos, height);
    if (!pick || seen.has(pick.format_id)) continue;
    seen.add(pick.format_id);

    const hasAudio = pick.acodec && pick.acodec !== "none";
    const videoSize = estimateBytes(pick, duration);
    const size = videoSize ? videoSize + (hasAudio ? 0 : audioSize) : 0;

    out.push({
      formatId: pick.format_id,
      height,
      label:
        height >= 2160 ? "4K" : height >= 1440 ? "2K" : height >= 1080 ? "1080p" : height + "p",
      fps: pick.fps ? Math.round(pick.fps) : null,
      ext: "mp4",
      size: size || null,
      sizeText: humanBytes(size),
      hasAudio,
      selector: hasAudio
        ? `${pick.format_id}/${heightSelector(height, true)}`
        : `${pick.format_id}+bestaudio/${heightSelector(height, false)}`
    });
  }

  /* fall back to a single "best" choice when the site hides formats */
  if (!out.length) {
    out.push({
      formatId: "best",
      height: info.height || 0,
      label: info.height ? info.height + "p" : "Best",
      fps: info.fps ? Math.round(info.fps) : null,
      ext: "mp4",
      size: null,
      sizeText: null,
      hasAudio: true,
      selector: "bestvideo+bestaudio/best"
    });
  }

  return out;
}

class Engine {
  constructor({ binDir }) {
    this.binDir = binDir;
    this.ytdlp = path.join(binDir, isWin ? "yt-dlp.exe" : "yt-dlp");
    this.ffmpeg = path.join(binDir, isWin ? "ffmpeg.exe" : "ffmpeg");
    this.jobs = new Map();
  }

  async version() {
    try {
      return (await runOnce(this.ytdlp, ["--version"], { timeout: 15000 })).trim();
    } catch (e) {
      return null;
    }
  }

  async probe(url, { cookies } = {}) {
    const args = [
      url,
      "-J",
      "--no-playlist",
      "--no-warnings",
      "--no-progress",
      "--socket-timeout",
      "20",
      "--retries",
      "2",
      "--ffmpeg-location",
      this.ffmpeg
    ];
    if (cookies && fs.existsSync(cookies)) args.unshift("--cookies", cookies);
    if (!fs.existsSync(this.ytdlp)) throw new Error("The downloader engine is missing. Reinstall the app.");

    const raw = await runOnce(this.ytdlp, args, { timeout: 90000 });
    let info;
    try {
      info = JSON.parse(raw);
    } catch (e) {
      throw new Error("Couldn't read the video information.");
    }
    if (!info || (!info.formats && !info.url)) throw new Error("This link has no downloadable video.");

    const qualities = buildQualities(info);
    const formats = Array.isArray(info.formats) ? info.formats : [];
    const preview =
      formats
        .filter((f) => f.url && f.vcodec && f.vcodec !== "none" && f.acodec && f.acodec !== "none" && f.ext === "mp4")
        .sort((a, b) => (b.height || 0) - (a.height || 0))[0] ||
      formats.filter((f) => f.url && f.ext === "mp4").sort((a, b) => (b.height || 0) - (a.height || 0))[0] ||
      null;

    return {
      id: info.id || null,
      title: info.title || info.fulltitle || "Untitled video",
      uploader: info.uploader || info.channel || info.creator || null,
      thumbnail: info.thumbnail || (Array.isArray(info.thumbnails) && info.thumbnails.length ? info.thumbnails.at(-1).url : null),
      previewUrl: preview ? preview.url : null,
      duration: Number.isFinite(info.duration) ? info.duration : null,
      webpageUrl: info.webpage_url || url,
      extractor: info.extractor_key || info.extractor || null,
      live: !!info.is_live,
      qualities
    };
  }

  start({ url, selector, height, fps, title, dir, cookies }, callbacks) {
    if (!fs.existsSync(dir)) fs.mkdirSync(dir, { recursive: true });

    const id = "dl_" + Date.now().toString(36) + Math.random().toString(36).slice(2, 6);
    const tmp = path.join(os.tmpdir(), `loulef-${id}.txt`);
    const template = path.join(dir, "%(title).150B [%(id)s].%(ext)s");

    const buildArgs = (sel) => {
      const a = [
        url,
        "-f",
        sel || "bestvideo+bestaudio/best",
        "--merge-output-format",
        "mp4",
        "-o",
        template,
        "--no-playlist",
        "--newline",
        "--no-warnings",
        "--no-mtime",
        "--retries",
        "3",
        "--fragment-retries",
        "3",
        "--concurrent-fragments",
        "4",
        "--ffmpeg-location",
        this.ffmpeg,
        "--progress-template",
        "download:%(progress)j",
        "--print-to-file",
        "after_move:filepath",
        tmp
      ];
      if (cookies && fs.existsSync(cookies)) a.unshift("--cookies", cookies);
      return a;
    };

    const handle = { id, child: null, canceled: false };
    this.jobs.set(id, handle);

    let stdoutBuf = "";
    let stderr = "";
    let lastEmit = 0;
    let attempt = 0;

    const emit = (data) => {
      const now = Date.now();
      if (now - lastEmit < 120 && data.percent < 100) return;
      lastEmit = now;
      callbacks.onProgress({ id, ...data });
    };

    const onClose = async (code) => {
      this.jobs.delete(id);
      if (handle.canceled) {
        callbacks.onError({ id, canceled: true, message: "Download canceled." });
        return;
      }
      if (code !== 0) {
        /* the format id expired between the analysis and the download: retry
           once with a pure "best" selector so the user still gets the video */
        if (attempt === 0 && /Requested format is not available|not available for this video/i.test(stderr)) {
          attempt = 1;
          stdoutBuf = "";
          stderr = "";
          lastEmit = 0;
          this.jobs.set(id, handle);
          callbacks.onProgress({ id, percent: 0, downloaded: 0, total: null, speed: null, eta: null, status: "retrying" });
          launch("bestvideo*+bestaudio/best");
          return;
        }
        callbacks.onError({ id, message: friendly(stderr) });
        return;
      }
      let file = null;
      try {
        const txt = await fsp.readFile(tmp, "utf8");
        file = txt.trim().split(/\r?\n/).filter(Boolean).pop() || null;
      } catch (e) {}
      try {
        await fsp.unlink(tmp);
      } catch (e) {}
      if (!file || !fs.existsSync(file)) {
        /* try to find the newest file in the folder */
        try {
          const files = await fsp.readdir(dir);
          const newest = files
            .map((f) => ({ f, t: fs.statSync(path.join(dir, f)).mtimeMs }))
            .sort((a, b) => b.t - a.t)[0];
          if (newest) file = path.join(dir, newest.f);
        } catch (e) {}
      }
      callbacks.onDone({
        id,
        file,
        size: file && fs.existsSync(file) ? fs.statSync(file).size : null,
        height,
        fps,
        title
      });
    };

    const launch = (sel) => {
      const child = spawn(this.ytdlp, buildArgs(sel), { windowsHide: true });
      handle.child = child;

      child.stdout.on("data", (chunk) => {
        stdoutBuf += chunk.toString("utf8");
        const lines = stdoutBuf.split(/\r?\n/);
        stdoutBuf = lines.pop() || "";
        for (const line of lines) {
          /* yt-dlp prints the progress template as raw JSON (the "download:" part
             only selects the progress type, it is not echoed in the output). */
          const text = line.trim();
          let raw = null;
          if (text.startsWith("{")) raw = text;
          else if (text.startsWith("download:")) raw = text.slice(9);
          if (!raw) continue;
          try {
            const p = JSON.parse(raw);
            const total = p.total_bytes || p.total_bytes_estimate || 0;
            const done = p.downloaded_bytes || 0;
            const percent = total ? Math.min(100, (done / total) * 100) : 0;
            emit({
              percent,
              downloaded: done,
              total: total || null,
              speed: p.speed || null,
              eta: Number.isFinite(p.eta) ? p.eta : null,
              filename: p.filename || null,
              status: p.status || "downloading"
            });
          } catch (e) {}
        }
      });

      child.stderr.on("data", (d) => {
        if (stderr.length < 32 * 1024) stderr += d.toString("utf8");
      });

      child.on("error", (e) => {
        this.jobs.delete(id);
        callbacks.onError({ id, message: friendly(e.message) });
      });

      child.on("close", onClose);
      return child;
    };

    launch(selector);

    return { id };
  }

  cancel(id) {
    const job = this.jobs.get(id);
    if (!job) return false;
    job.canceled = true;
    try {
      if (isWin) spawn("taskkill", ["/pid", String(job.child.pid), "/T", "/F"], { windowsHide: true });
      else job.child.kill("SIGKILL");
    } catch (e) {
      try {
        job.child.kill("SIGKILL");
      } catch (err) {}
    }
    return true;
  }

  cancelAll() {
    for (const id of [...this.jobs.keys()]) this.cancel(id);
  }
}

module.exports = { Engine, friendly, humanBytes };
