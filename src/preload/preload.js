"use strict";

const { contextBridge, ipcRenderer } = require("electron");

const on = (channel) => (cb) => {
  const handler = (_event, payload) => cb(payload);
  ipcRenderer.on(channel, handler);
  return () => ipcRenderer.removeListener(channel, handler);
};

contextBridge.exposeInMainWorld("loulef", {
  info: () => ipcRenderer.invoke("app:info"),
  readClipboard: () => ipcRenderer.invoke("clipboard:read"),
  chooseDir: () => ipcRenderer.invoke("dialog:choose-dir"),
  chooseCookies: () => ipcRenderer.invoke("dialog:choose-cookies"),
  setSettings: (patch) => ipcRenderer.invoke("settings:set", patch),
  probe: (url) => ipcRenderer.invoke("probe", { url }),
  download: (payload) => ipcRenderer.invoke("download:start", payload),
  cancel: (id) => ipcRenderer.invoke("download:cancel", { id }),
  history: () => ipcRenderer.invoke("history:list"),
  removeHistory: (id) => ipcRenderer.invoke("history:remove", { id }),
  clearHistory: () => ipcRenderer.invoke("history:clear"),
  showFile: (file) => ipcRenderer.invoke("file:show", { file }),
  openFile: (file) => ipcRenderer.invoke("file:open", { file }),
  openFolder: (dir) => ipcRenderer.invoke("folder:open", { dir }),
  openLink: (url) => ipcRenderer.invoke("link:open", { url }),
  minimize: () => ipcRenderer.invoke("window:minimize"),
  maximize: () => ipcRenderer.invoke("window:maximize"),
  close: () => ipcRenderer.invoke("window:close"),
  onProgress: on("download:progress"),
  onDone: on("download:done"),
  onError: on("download:error"),
  onWindowState: on("window:state")
});
