"use strict";

const $ = (sel) => document.querySelector(sel);

const ui = {
  views: document.querySelectorAll(".view"),
  nav: document.querySelectorAll(".nav__item"),
  form: $("#urlForm"),
  input: $("#urlInput"),
  paste: $("#pasteBtn"),
  analyze: $("#analyzeBtn"),
  hint: $("#urlHint"),
  result: $("#result"),
  thumb: $("#thumb"),
  duration: $("#duration"),
  live: $("#liveBadge"),
  source: $("#source"),
  title: $("#videoTitle"),
  uploader: $("#videoUploader"),
  stats: $("#stats"),
  openSource: $("#openSource"),
  chips: $("#qualityChips"),
  qualityHint: $("#qualityHint"),
  savePath: $("#savePath"),
  estSize: $("#estSize"),
  download: $("#downloadBtn"),
  progressCard: $("#progressCard"),
  progThumb: $("#progThumb"),
  progTitle: $("#progTitle"),
  progMeta: $("#progMeta"),
  barFill: $("#barFill"),
  progPercent: $("#progPercent"),
  progSpeed: $("#progSpeed"),
  progEta: $("#progEta"),
  cancel: $("#cancelBtn"),
  historyList: $("#historyList"),
  openFolder: $("#openFolderBtn"),
  clearHistory: $("#clearHistoryBtn"),
  settingsDir: $("#settingsDir"),
  pickDir: $("#pickDir"),
  openDir: $("#openDir"),
  notif: $("#notifToggle"),
  cookiesText: $("#cookiesText"),
  pickCookies: $("#pickCookies"),
  clearCookies: $("#clearCookies"),
  version: $("#versionText"),
  engineVersion: $("#engineVersion"),
  engineText: $("#engineText"),
  engineBadge: $("#engineBadge"),
  siteLink: $("#siteLink"),
  toasts: $("#toasts"),
  previewModal: $("#previewModal"),
  previewVideo: $("#previewVideo"),
  previewTitle: $("#previewTitle"),
  previewBtn: $("#previewBtn"),
  previewClose: $("#previewClose")
};

const state = {
  info: null,
  video: null,
  selected: 0,
  job: null,
  busy: false,
  downloadDir: "",
  lastProgress: null,
  history: [],
  lastAnalyzed: ""
};

/* ------------------------------- utils ------------------------------- */
function toast(title, message, kind = "info", ms = 5200) {
  const node = document.createElement("div");
  node.className = "toast" + (kind === "error" ? " toast--error" : kind === "ok" ? " toast--ok" : "");
  node.innerHTML = "<div><b></b><span></span></div>";
  node.querySelector("b").textContent = title;
  node.querySelector("span").textContent = message || "";
  ui.toasts.appendChild(node);
  setTimeout(() => {
    node.classList.add("is-out");
    setTimeout(() => node.remove(), 300);
  }, ms);
}

function cleanError(e) {
  let msg = String((e && e.message) || e || "Something went wrong.");
  msg = msg.replace(/^Error invoking remote method '[^']+':\s*/i, "").replace(/^Error:\s*/i, "");
  return msg;
}

function fmtDuration(sec) {
  if (!Number.isFinite(sec)) return "—";
  const s = Math.round(sec);
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const r = s % 60;
  return h ? `${h}:${String(m).padStart(2, "0")}:${String(r).padStart(2, "0")}` : `${m}:${String(r).padStart(2, "0")}`;
}

function fmtBytes(n) {
  if (!n || !Number.isFinite(n)) return "—";
  const u = ["B", "KB", "MB", "GB"];
  let i = 0;
  let v = n;
  while (v >= 1024 && i < u.length - 1) {
    v /= 1024;
    i++;
  }
  return v.toFixed(v >= 100 ? 0 : v >= 10 ? 1 : 2) + " " + u[i];
}

function fmtSpeed(n) {
  if (!n || !Number.isFinite(n)) return "—";
  return fmtBytes(n) + "/s";
}

function fmtEta(sec) {
  if (!Number.isFinite(sec) || sec <= 0) return "—";
  const m = Math.floor(sec / 60);
  const s = Math.round(sec % 60);
  return m ? `${m}m ${String(s).padStart(2, "0")}s` : `${s}s`;
}

function fmtDate(iso) {
  try {
    return new Date(iso).toLocaleString(undefined, { day: "2-digit", month: "short", hour: "2-digit", minute: "2-digit" });
  } catch (e) {
    return "";
  }
}

function setHint(text, kind) {
  ui.hint.textContent = text || "";
  ui.hint.classList.toggle("is-error", kind === "error");
  ui.hint.classList.toggle("is-ok", kind === "ok");
}

function setBusy(busy) {
  state.busy = busy;
  ui.analyze.disabled = busy;
  ui.paste.disabled = busy;
  const spinner = ui.analyze.querySelector(".spinner");
  const label = ui.analyze.querySelector(".btn__label");
  if (spinner) spinner.hidden = !busy;
  if (label) label.textContent = busy ? "Reading…" : "Analyze";
}

/* ------------------------------- views ------------------------------- */
function showView(name) {
  ui.views.forEach((v) => v.classList.toggle("is-active", v.id === "view-" + name));
  ui.nav.forEach((b) => b.classList.toggle("is-active", b.dataset.view === name));
  if (name === "history") loadHistory();
}

ui.nav.forEach((btn) => btn.addEventListener("click", () => showView(btn.dataset.view)));

/* ------------------------------ analyze ------------------------------ */
async function analyze() {
  const url = ui.input.value.trim();
  if (state.busy) return;
  if (!url) {
    setHint("Paste a video link first.", "error");
    ui.input.focus();
    return;
  }
  if (!/^https?:\/\//i.test(url)) {
    setHint("That doesn't look like a link. It must start with http:// or https://", "error");
    return;
  }

  setBusy(true);
  setHint("Reading the video…");
  state.lastAnalyzed = url;
  try {
    const info = await window.loulef.probe(url);
    state.video = info;
    state.selected = 0;
    renderVideo(info);

    /* default to the best quality up to 1080p */
    const list = info.qualities || [];
    const idx = list.findIndex((q) => q.height && q.height <= 1080);
    state.selected = idx >= 0 ? idx : 0;

    renderQualities();
    ui.result.hidden = false;
    setHint("Video ready. Pick a quality and download.", "ok");
    ui.result.scrollIntoView({ behavior: "smooth", block: "nearest" });
  } catch (e) {
    const msg = cleanError(e);
    setHint(msg, "error");
    toast("Couldn't read the link", msg, "error");
    ui.result.hidden = true;
    state.video = null;
  } finally {
    setBusy(false);
  }
}

function renderVideo(info) {
  ui.title.textContent = info.title || "Untitled video";
  ui.uploader.textContent = info.uploader ? "by " + info.uploader : "";
  ui.uploader.style.display = info.uploader ? "" : "none";
  ui.duration.textContent = fmtDuration(info.duration);
  ui.live.hidden = !info.live;
  ui.source.textContent = (info.extractor || "VIDEO").replace(/_/g, " ").toUpperCase();

  if (info.thumbnail) {
    ui.thumb.src = info.thumbnail;
    ui.thumb.onerror = () => {
      ui.thumb.removeAttribute("src");
    };
  } else {
    ui.thumb.removeAttribute("src");
  }

  const stats = [];
  if (info.duration) stats.push(fmtDuration(info.duration));
  if (info.live) stats.push("Live stream");
  const maxQ = (info.qualities || []).find((q) => q.height);
  if (maxQ) stats.push((maxQ.label || maxQ.height + "p") + " max");
  const fps = (info.qualities || []).find((q) => q.fps);
  if (fps) stats.push(fps.fps + " FPS");
  ui.stats.innerHTML = "";
  stats.forEach((s) => {
    const span = document.createElement("span");
    span.textContent = s;
    ui.stats.appendChild(span);
  });
}

function renderQualities() {
  const list = state.video ? state.video.qualities : [];
  ui.chips.innerHTML = "";
  list.forEach((q, i) => {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "chip" + (i === state.selected ? " is-active" : "");
    const bits = [];
    if (q.fps) bits.push(q.fps + " FPS");
    if (q.sizeText) bits.push(q.sizeText);
    if (q.height >= 1080) bits.push("Full HD");
    else if (q.height >= 720) bits.push("HD");
    btn.innerHTML = "<b></b><small></small>";
    btn.querySelector("b").textContent = q.label || q.height + "p";
    btn.querySelector("small").textContent = bits.join(" · ") || "Best quality";
    btn.addEventListener("click", () => {
      state.selected = i;
      renderQualities();
    });
    ui.chips.appendChild(btn);
  });

  const current = list[state.selected];
  ui.estSize.textContent = current ? current.sizeText || "—" : "—";
  ui.qualityHint.textContent = current ? (current.height ? current.height + "p" : "") + (current.fps ? " · " + current.fps + " FPS" : "") : "";
}

/* ------------------------------ download ------------------------------ */
async function startDownload() {
  if (!state.video || state.job) return;
  const q = state.video.qualities[state.selected];
  if (!q) return;

  ui.download.disabled = true;
  try {
    const job = await window.loulef.download({
      url: state.video.webpageUrl,
      selector: q.selector,
      height: q.height,
      fps: q.fps,
      title: state.video.title,
      thumbnail: state.video.thumbnail,
      extractor: state.video.extractor
    });
    state.job = job.id;
    state.lastProgress = null;

    ui.progTitle.textContent = state.video.title || "Downloading…";
    ui.progMeta.textContent = "Starting…";
    ui.progThumb.src = state.video.thumbnail || "";
    ui.progThumb.style.visibility = state.video.thumbnail ? "visible" : "hidden";
    ui.progPercent.textContent = "0%";
    ui.progSpeed.textContent = "—";
    ui.progEta.textContent = "—";
    ui.barFill.style.width = "0%";
    ui.barFill.classList.remove("is-done");
    ui.cancel.disabled = false;
    ui.cancel.textContent = "Cancel";
    ui.progressCard.hidden = false;
    setHint("Download started…", "ok");
    ui.progressCard.scrollIntoView({ behavior: "smooth", block: "nearest" });
  } catch (e) {
    const msg = cleanError(e);
    toast("Can't start the download", msg, "error");
    setHint(msg, "error");
  } finally {
    ui.download.disabled = false;
  }
}

window.loulef.onProgress((p) => {
  if (!state.job || p.id !== state.job) return;
  state.lastProgress = p;
  const total = p.total || 0;
  const percent = total ? Math.min(99.9, (p.downloaded / total) * 100) : p.percent || 0;
  ui.barFill.style.width = percent.toFixed(1) + "%";
  ui.progPercent.textContent = percent.toFixed(1) + "%";
  ui.progSpeed.textContent = fmtSpeed(p.speed);
  ui.progEta.textContent = p.eta ? "ETA " + fmtEta(p.eta) : "ETA —";
  ui.progMeta.textContent = total
    ? fmtBytes(p.downloaded) + " of " + fmtBytes(total)
    : p.filename
    ? String(p.filename).split(/[\\/]/).pop()
    : "Downloading…";
  if (percent >= 99.9) ui.progMeta.textContent = "Merging audio and video…";
});

window.loulef.onDone((entry) => {
  state.job = null;
  ui.barFill.style.width = "100%";
  ui.barFill.classList.add("is-done");
  ui.progPercent.textContent = "100%";
  ui.progSpeed.textContent = "Done";
  ui.progEta.textContent = "";
  ui.progMeta.textContent = "Saved · " + (entry.size ? fmtBytes(entry.size) : "file ready");
  ui.cancel.disabled = true;
  ui.cancel.textContent = "Saved";
  toast("Download complete", entry.title, "ok");
  loadHistory();
});

window.loulef.onError((err) => {
  state.job = null;
  ui.cancel.disabled = true;
  ui.cancel.textContent = err.canceled ? "Canceled" : "Error";
  ui.progMeta.textContent = err.canceled ? "Download canceled." : err.message;
  ui.barFill.style.width = "0%";
  ui.progPercent.textContent = "0%";
  ui.progSpeed.textContent = "—";
  ui.progEta.textContent = "—";
  toast(err.canceled ? "Download canceled" : "Download failed", err.canceled ? "The file was not saved." : err.message, err.canceled ? "info" : "error");
});

ui.cancel.addEventListener("click", async () => {
  if (!state.job) return;
  ui.cancel.disabled = true;
  ui.cancel.textContent = "Stopping…";
  try {
    await window.loulef.cancel(state.job);
  } catch (e) {}
});

/* ------------------------------ history ------------------------------ */
async function loadHistory() {
  try {
    const list = await window.loulef.history();
    state.history = list || [];
    renderHistory();
  } catch (e) {}
}

function renderHistory() {
  ui.historyList.innerHTML = "";
  if (!state.history.length) {
    const empty = document.createElement("div");
    empty.className = "empty";
    empty.innerHTML =
      '<svg viewBox="0 0 24 24"><path d="M4 5h16v14H4z"/><path d="M9 9h6M9 13h6M9 17h4"/></svg><b>No downloads yet</b><span>Your finished videos will appear here.</span>';
    ui.historyList.appendChild(empty);
    return;
  }

  state.history.forEach((h) => {
    const item = document.createElement("article");
    item.className = "hitem";

    const thumb = document.createElement("div");
    thumb.className = "hitem__thumb";
    if (h.thumbnail) {
      const img = document.createElement("img");
      img.src = h.thumbnail;
      img.alt = "";
      img.onerror = () => img.remove();
      thumb.appendChild(img);
    }

    const body = document.createElement("div");
    body.className = "hitem__body";
    const title = document.createElement("p");
    title.className = "hitem__title";
    title.textContent = h.title || "Video";
    const meta = document.createElement("p");
    meta.className = "hitem__meta";
    const bits = [];
    if (h.height) bits.push(`<b>${h.height}p</b>`);
    if (h.fps) bits.push(`${h.fps} FPS`);
    if (h.size) bits.push(fmtBytes(h.size));
    bits.push(fmtDate(h.date));
    meta.innerHTML = bits.join(" · ");
    body.appendChild(title);
    body.appendChild(meta);

    const actions = document.createElement("div");
    actions.className = "hitem__actions";

    const play = iconButton(
      '<svg viewBox="0 0 24 24"><path d="M8 5v14l11-7z"/></svg>',
      "Play video",
      () => window.loulef.openFile(h.file),
      h.file
    );
    const folder = iconButton(
      '<svg viewBox="0 0 24 24"><path d="M3 7h17v12H3z"/><path d="M3 7l2-3h6l2 3"/></svg>',
      "Show in folder",
      () => window.loulef.showFile(h.file),
      h.file
    );
    const del = iconButton(
      '<svg viewBox="0 0 24 24"><path d="M5 7h14M9 7V5h6v2M7 7l1 13h8l1-13"/></svg>',
      "Remove from history",
      async () => {
        state.history = await window.loulef.removeHistory(h.id);
        renderHistory();
      },
      true
    );
    actions.appendChild(play);
    actions.appendChild(folder);
    actions.appendChild(del);

    item.appendChild(thumb);
    item.appendChild(body);
    item.appendChild(actions);
    ui.historyList.appendChild(item);
  });
}

function iconButton(svg, label, onClick, arg) {
  const b = document.createElement("button");
  b.className = "iconbtn" + (arg === true ? " iconbtn--danger" : "");
  b.title = label;
  b.setAttribute("aria-label", label);
  b.innerHTML = svg;
  b.addEventListener("click", onClick);
  return b;
}

ui.clearHistory.addEventListener("click", async () => {
  const ok = confirm("Clear the download history? Files on disk are not deleted.");
  if (!ok) return;
  state.history = await window.loulef.clearHistory();
  renderHistory();
});

ui.openFolder.addEventListener("click", () => window.loulef.openFolder(state.downloadDir));

/* ------------------------------ settings ------------------------------ */
async function loadInfo() {
  try {
    const info = await window.loulef.info();
    state.info = info;
    state.downloadDir = info.downloadDir;
    ui.settingsDir.textContent = info.downloadDir;
    ui.savePath.textContent = info.downloadDir;
    ui.notif.checked = !!info.notifications;
    ui.version.textContent = "Version " + info.version;
    ui.engineVersion.textContent = info.engine || "unavailable";
    ui.engineText.textContent = info.engine ? "Engine " + info.engine : "Engine unavailable";
    ui.engineBadge.querySelector(".dot").className = "dot " + (info.engine ? "" : "dot--bad");
    ui.cookiesText.textContent = info.cookies
      ? info.cookies
      : "Not set — needed for private / login-only videos.";
  } catch (e) {
    ui.engineText.textContent = "Engine unavailable";
    ui.engineBadge.querySelector(".dot").className = "dot dot--bad";
  }
}

ui.pickDir.addEventListener("click", async () => {
  const dir = await window.loulef.chooseDir();
  if (!dir) return;
  state.downloadDir = dir;
  ui.settingsDir.textContent = dir;
  ui.savePath.textContent = dir;
  toast("Folder updated", dir, "ok", 3200);
});

ui.openDir.addEventListener("click", () => window.loulef.openFolder(state.downloadDir));

ui.notif.addEventListener("change", async () => {
  await window.loulef.setSettings({ notifications: ui.notif.checked });
  toast(ui.notif.checked ? "Notifications on" : "Notifications off", "", "info", 2200);
});

ui.pickCookies.addEventListener("click", async () => {
  const path = await window.loulef.chooseCookies();
  ui.cookiesText.textContent = path || "Not set — needed for private / login-only videos.";
  if (path) toast("Cookies file saved", path, "ok", 3200);
});

ui.clearCookies.addEventListener("click", async () => {
  await window.loulef.setSettings({ cookies: "" });
  ui.cookiesText.textContent = "Not set — needed for private / login-only videos.";
});

ui.savePath.addEventListener("click", () => window.loulef.chooseDir().then((dir) => {
  if (!dir) return;
  state.downloadDir = dir;
  ui.savePath.textContent = dir;
  ui.settingsDir.textContent = dir;
}));

ui.siteLink.addEventListener("click", () => window.loulef.openLink("https://l24-stargithubio.vercel.app/its-me-louay/"));

/* ------------------------------ url actions ------------------------------ */
ui.form.addEventListener("submit", (e) => {
  e.preventDefault();
  analyze();
});

ui.paste.addEventListener("click", async () => {
  try {
    const text = await window.loulef.readClipboard();
    if (!text) {
      setHint("Clipboard is empty. Copy a video link first.", "error");
      return;
    }
    const value = text.trim().slice(0, 2048);
    ui.input.value = value;
    ui.input.focus();
    if (/^https?:\/\//i.test(value)) {
      setHint("Link pasted. Reading the video…");
      analyze();
    } else {
      setHint("Link pasted. Press Analyze.");
    }
  } catch (e) {}
});

/* auto-detect a link right after the user pastes it */
let autoTimer = null;
ui.input.addEventListener("paste", () => {
  clearTimeout(autoTimer);
  autoTimer = setTimeout(() => {
    const value = ui.input.value.trim();
    if (/^https?:\/\/\S+$/i.test(value) && value !== state.lastAnalyzed && !state.busy) analyze();
  }, 350);
});

ui.input.addEventListener("keydown", (e) => {
  if (e.key === "Enter") {
    e.preventDefault();
    analyze();
  }
});

ui.openSource.addEventListener("click", () => {
  if (state.video) window.loulef.openLink(state.video.webpageUrl);
});

/* ------------------------------ preview ------------------------------ */
function closePreview() {
  ui.previewModal.hidden = true;
  try {
    ui.previewVideo.pause();
  } catch (e) {}
  ui.previewVideo.removeAttribute("src");
  ui.previewVideo.load();
}

function openPreview() {
  const url = state.video && state.video.previewUrl;
  if (!url) {
    toast("Preview unavailable", "This source hides its stream. You can still download the video.", "info");
    return;
  }
  ui.previewTitle.textContent = state.video.title || "Preview";
  ui.previewModal.hidden = false;
  ui.previewVideo.src = url;
  const playing = ui.previewVideo.play();
  if (playing && playing.catch) {
    playing.catch(() => {
      /* autoplay can be blocked; the user can press play inside the player */
    });
  }
}

ui.previewBtn.addEventListener("click", openPreview);
ui.previewClose.addEventListener("click", closePreview);
ui.previewModal.querySelector("[data-preview-close]").addEventListener("click", closePreview);
ui.previewVideo.addEventListener("error", () => {
  if (!ui.previewModal.hidden && state.video) {
    closePreview();
    toast("Preview unavailable", "The source blocked the preview. Download the video instead.", "info");
  }
});

document.addEventListener("keydown", (e) => {
  if (e.key === "Escape" && !ui.previewModal.hidden) closePreview();
});

ui.download.addEventListener("click", startDownload);

/* ------------------------------ window ------------------------------ */
$("#winMin").addEventListener("click", () => window.loulef.minimize());
$("#winMax").addEventListener("click", () => window.loulef.maximize());
$("#winClose").addEventListener("click", () => window.loulef.close());
$("#titlebar").addEventListener("dblclick", (e) => {
  if (e.target.closest(".winbtn")) return;
  window.loulef.maximize();
});

/* ------------------------------ boot ------------------------------ */
loadInfo();
loadHistory();
ui.input.focus();
