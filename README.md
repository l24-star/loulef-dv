# LOULEF D.V

**Premium video downloader for Windows and Android — by It's Me Louay.**

Download videos from TikTok, Instagram, Facebook, X, YouTube, Reddit, Vimeo and 1000+ other
sites in the best quality the source allows: 4K, 1080p, 720p, up to 60 FPS, no account, no ads.

![LOULEF D.V home screen](assets/screenshots/shot-01-home.png)

## Download

| Platform | File | Notes |
| --- | --- | --- |
| Windows 10 / 11 (64-bit) | [`LOULEF-DV-Setup-1.0.2.exe`](../../releases/latest) | Per-user NSIS installer, no admin rights needed |
| Android 7.0+ | [`LOULEF-DV-1.0.3.apk`](../../releases/latest) | arm64-v8a, armeabi-v7a, x86, x86_64, universal |

Website: <https://l24-stargithubio.vercel.app/its-me-louay/download/>

## What changed in 1.0.3 (Android)

- Splash can no longer hang: the python probe stops after 20 s and the whole boot
  after 100 s, then shows a clear error with a working Retry button.
- Splash shows unpacking / checking / rebuilding stages; retry clears the runtime
  on a background thread so the UI never freezes.
- Settings reads the cached probe result instead of running python on the UI thread.

## What changed in 1.0.2 (Android)

- Engine boot now proves python really runs (`yt-dlp --version`) instead of trusting
  the unzip. On failure it rebuilds the unpacked runtime once, then shows the exact
  device state (ABI, launcher size, runtime size) so a report is actionable.
- x86 and x86_64 builds added for emulators, Chromebooks and Windows Subsystem for
  Android. ARM phones keep the arm64 / armv7 APKs.
- Screen transitions, panel fade/scale and a gentle splash logo animation; all
  cancelled when the screen leaves the foreground.

## Features

- URL input with clipboard **Paste** and automatic video detection
- Preview, resolution picker (4K / 1080p / 720p / original) with FPS and estimated size
- Real-time progress: percentage, speed and ETA
- Download **history** and a **custom save folder**
- Desktop / Android **notifications** when a download finishes
- Everything runs **on-device**: the yt-dlp + ffmpeg engine is bundled locally
- No watermark tricks, no DRM bypass, no login bypass — only what the platform officially serves

## How it works

LOULEF D.V wraps [yt-dlp](https://github.com/yt-dlp/yt-dlp) and FFmpeg behind a small native UI.

- **Windows** — Electron app. `yt-dlp.exe` and `ffmpeg.exe` ship as sidecars in
  `resources/bin`; downloads are written straight to the folder you choose.
- **Android** — native Java app using
  [youtubedl-android](https://github.com/yausername/youtubedl-android) `0.18.1`.
  Files are saved through MediaStore to `Movies/LOULEF D.V` (API 29+) or the public
  Movies folder on older versions.

## Repository layout

```
src/                 Electron main / preload / renderer (Windows)
assets/              Brand icon and screenshots
build/               Installer icon
android/             Native Android project (Gradle, Java, XML)
```

## Build from source

### Windows

Requirements: Node.js 20+, Windows 10/11.

```powershell
npm install
npm start          # run in development
npm run dist       # build the NSIS installer into dist/
```

Place `yt-dlp.exe` and `ffmpeg.exe` in `resources/bin/` before packaging.

### Android

Requirements: JDK 17, Android SDK platform 34 + build-tools 34.0.0, Gradle 8.7.

```powershell
gradle -p android :app:assembleRelease
```

Create `android/keystore.properties` with your own signing key:

```properties
storeFile=your-release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

The release build produces per-ABI APKs plus a universal APK under
`android/app/build/outputs/apk/release/`.

## Legal

Only download content you own or have permission to use. Some private, paid or
DRM-protected videos cannot be downloaded — by design.

© 2026 It's Me Louay. All rights reserved. "LOULEF D.V" and the LOULEF D.V logo are
trademarks of It's Me Louay.
