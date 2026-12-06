"use strict";

const {
  app,
  BrowserWindow,
  ipcMain,
  dialog,
  shell,
  clipboard,
  Notification,
  Menu
} = require("electron");
const path = require("path");
const fs = require("fs");
const { Engine } = require("./engine");

app.setAppUserModelId("com.loulef.dv");
app.setName("LOULEF D.V");

let win = null;
let engine = null;
let activeJob = null;

const userFile = (name) => path.join(app.getPath("userData"), name);

const DEFAULT_SETTINGS = () => ({
  downloadDir: path.join(app.getPath("videos"), "LOULEF D.V"),
  notifications: true,
  cookies: "",
  autoAnalyze: true
});

function readJson(file, fallback) {
  try {
    return JSON.parse(fs.readFileSync(file, "utf8"));
  } catch (e) {
    return fallback;
  }
}

function writeJson(file, value) {
  try {
    fs.mkdirSync(path.dirname(file), { recursive: true });
    fs.writeFileSync(file, JSON.stringify(value, null, 2), "utf8");
  } catch (e) {}
}

let settings = null;
function getSettings() {
  if (!settings) {
    settings = Object.assign(DEFAULT_SETTINGS(), readJson(userFile("settings.json"), {}));
    if (!settings.downloadDir) settings.downloadDir = DEFAULT_SETTINGS().downloadDir;
    try {
      fs.mkdirSync(settings.downloadDir, { recursive: true });
    } catch (e) {}
  }
  return settings;
}

function saveSettings(patch) {
  settings = Object.assign(getSettings(), patch || {});
  writeJson(userFile("settings.json"), settings);
  return settings;
}

function getHistory() {
  const list = readJson(userFile("history.json"), []);
  return Array.isArray(list) ? list : [];
}

function saveHistory(list) {
  writeJson(userFile("history.json"), list.slice(0, 200));
}

function addHistory(entry) {
  const list = getHistory();
  list.unshift(entry);
  saveHistory(list);
}

function notify(title, body) {
  try {
    if (!getSettings().notifications) return;
    if (!Notification.isSupported()) return;
    const n = new Notification({
      title,
      body,
      icon: path.join(app.getAppPath(), "assets", "icon.png")
    });
    n.show();
  } catch (e) {}
}

function binDir() {
  return app.isPackaged
    ? path.join(process.resourcesPath, "bin")
    : path.join(app.getAppPath(), "resources", "bin");
}

function createWindow() {
  win = new BrowserWindow({
    width: 1220,
    height: 800,
    minWidth: 980,
    minHeight: 640,
    show: false,
    frame: false,
    backgroundColor: "#05070d",
    title: "LOULEF D.V",
    icon: path.join(app.getAppPath(), "assets", "icon.png"),
    webPreferences: {
      preload: path.join(__dirname, "..", "preload", "preload.js"),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      spellcheck: false
    }
  });

  win.loadFile(path.join(__dirname, "..", "renderer", "index.html"));

  win.once("ready-to-show", () => {
    win.show();
  });

  win.on("maximize", () => win.webContents.send("window:state", { maximized: true }));
  win.on("unmaximize", () => win.webContents.send("window:state", { maximized: false }));

  win.webContents.setWindowOpenHandler(({ url }) => {
    if (/^https?:\/\//i.test(url)) shell.openExternal(url);
    return { action: "deny" };
  });

  win.on("closed", () => {
    win = null;
    if (engine) engine.cancelAll();
  });
}

function registerIpc() {
  ipcMain.handle("app:info", async () => {
    const s = getSettings();
    return {
      version: app.getVersion(),
      platform: process.platform,
      arch: process.arch,
      engine: engine ? await engine.version() : null,
      downloadDir: s.downloadDir,
      notifications: s.notifications,
      cookies: s.cookies,
      autoAnalyze: s.autoAnalyze,
      videosDir: app.getPath("videos")
    };
  });

  ipcMain.handle("clipboard:read", () => clipboard.readText());

  ipcMain.handle("dialog:choose-dir", async () => {
    const result = await dialog.showOpenDialog(win, {
      title: "Choose download folder",
      defaultPath: getSettings().downloadDir,
      properties: ["openDirectory", "createDirectory"]
    });
    if (result.canceled || !result.filePaths[0]) return null;
    const dir = result.filePaths[0];
    saveSettings({ downloadDir: dir });
    return dir;
  });

  ipcMain.handle("dialog:choose-cookies", async () => {
    const result = await dialog.showOpenDialog(win, {
      title: "Choose cookies.txt (optional)",
      properties: ["openFile"],
      filters: [{ name: "Cookies", extensions: ["txt"] }]
    });
    if (result.canceled || !result.filePaths[0]) return getSettings().cookies;
    saveSettings({ cookies: result.filePaths[0] });
    return settings.cookies;
  });

  ipcMain.handle("settings:set", (event, patch) => {
    const next = Object.assign({}, patch || {});
    if (next.downloadDir) {
      try {
        fs.mkdirSync(next.downloadDir, { recursive: true });
      } catch (e) {}
    }
    return saveSettings(next);
  });

  ipcMain.handle("probe", async (event, { url }) => {
    const clean = String(url || "").trim();
    if (!/^https?:\/\//i.test(clean)) throw new Error("Paste a valid link starting with http:// or https://");
    if (clean.length > 2048) throw new Error("That link is too long.");
    return engine.probe(clean, { cookies: getSettings().cookies });
  });

  ipcMain.handle("download:start", async (event, payload) => {
    if (activeJob) throw new Error("A download is already running. Wait for it to finish.");
    const s = getSettings();
    const sender = event.sender;
    const job = engine.start(
      {
        url: payload.url,
        selector: payload.selector,
        height: payload.height,
        fps: payload.fps,
        title: payload.title,
        dir: s.downloadDir,
        cookies: s.cookies
      },
      {
        onProgress: (p) => {
          if (!sender.isDestroyed()) sender.send("download:progress", p);
        },
        onDone: (done) => {
          activeJob = null;
          const entry = {
            id: done.id,
            title: payload.title || path.basename(done.file || "video"),
            url: payload.url,
            height: payload.height || null,
            fps: payload.fps || null,
            file: done.file,
            size: done.size,
            thumbnail: payload.thumbnail || null,
            extractor: payload.extractor || null,
            date: new Date().toISOString(),
            status: "completed"
          };
          addHistory(entry);
          if (!sender.isDestroyed()) sender.send("download:done", entry);
          notify("Download complete", entry.title);
        },
        onError: (err) => {
          activeJob = null;
          if (!sender.isDestroyed()) sender.send("download:error", err);
          if (!err.canceled) notify("Download failed", err.message);
        }
      }
    );
    activeJob = job.id;
    return job;
  });

  ipcMain.handle("download:cancel", (event, { id }) => {
    const ok = engine.cancel(id);
    activeJob = null;
    return ok;
  });

  ipcMain.handle("history:list", () => getHistory());

  ipcMain.handle("history:remove", (event, { id }) => {
    const list = getHistory().filter((h) => h.id !== id);
    saveHistory(list);
    return list;
  });

  ipcMain.handle("history:clear", () => {
    saveHistory([]);
    return [];
  });

  ipcMain.handle("file:show", (event, { file }) => {
    if (file && fs.existsSync(file)) shell.showItemInFolder(file);
    return true;
  });

  ipcMain.handle("file:open", (event, { file }) => {
    if (file && fs.existsSync(file)) shell.openPath(file);
    return true;
  });

  ipcMain.handle("folder:open", (event, { dir }) => {
    const target = dir || getSettings().downloadDir;
    try {
      fs.mkdirSync(target, { recursive: true });
    } catch (e) {}
    shell.openPath(target);
    return target;
  });

  ipcMain.handle("link:open", (event, { url }) => {
    if (/^https?:\/\//i.test(url || "")) shell.openExternal(url);
    return true;
  });

  ipcMain.handle("window:minimize", () => win && win.minimize());
  ipcMain.handle("window:maximize", () => {
    if (!win) return;
    win.isMaximized() ? win.unmaximize() : win.maximize();
  });
  ipcMain.handle("window:close", () => win && win.close());
}

const singleLock = app.requestSingleInstanceLock();
if (!singleLock) {
  app.quit();
} else {
  app.on("second-instance", () => {
    if (win) {
      if (win.isMinimized()) win.restore();
      win.focus();
    }
  });

  app.whenReady().then(() => {
    engine = new Engine({ binDir: binDir() });
    getSettings();
    Menu.setApplicationMenu(null);
    registerIpc();
    createWindow();

    app.on("activate", () => {
      if (BrowserWindow.getAllWindows().length === 0) createWindow();
    });
  });

  app.on("window-all-closed", () => {
    if (process.platform !== "darwin") app.quit();
  });

  app.on("before-quit", () => {
    if (engine) engine.cancelAll();
  });
}
