# BetterStremio for Android TV

A standalone Android TV app for [BetterStremio](../BetterStremio) (a customised stremio-web):

- **Web UI**: the BetterStremio production build, bundled in the APK and shown full-screen in a WebView.
- **Streaming server**: Stremio's own `server.js` (the official *android* build), running inside the app on
  [nodejs-mobile](https://github.com/nodejs-mobile/nodejs-mobile) v18.20.4. No PC and no official Stremio app needed.
- **Native playback**: ExoPlayer (Media3 1.9) plus Jellyfin's FFmpeg audio decoders (DTS, TrueHD, AC3/E-AC3 without hardware support).

## How it fits together

```
MainActivity
├─ PlayerView (ExoPlayer)        ← video renders here, under the page
└─ WebView (transparent)         → http://127.0.0.1:11480/  (BetterStremio UI)
     │  window.chrome.webview  ← android-shell.js (injected into index.html by main.js)
     └─ AndroidShell @JavascriptInterface → ShellBridge → MpvPlayer (mpv protocol on ExoPlayer)

Node.js thread (nodejs-mobile, same process)
└─ nodejs-project/main.js
   ├─ static server for the web UI on 127.0.0.1:11480
   └─ require('./server.js')  → Stremio streaming server on 127.0.0.1:11470
```

The web UI needs **no changes**. stremio-web already switches to `ShellVideo` when it finds
`window.chrome.webview`, the WebView2 IPC that stremio-shell-ng provides on Windows. The app provides that same
transport and answers ShellVideo's mpv commands (`mpv-command`, `mpv-set-prop`, `mpv-observe-prop` →
`mpv-prop-change`, `mpv-event-ended`, `mpv-event-video-ready`) with ExoPlayer. While a video plays, ShellVideo makes
the page background transparent, so the native video shows through, exactly like mpv under the shell on Windows.

Other shell features used:

| Feature | How |
|---|---|
| INIT properties | `streamingServerUrl=http://127.0.0.1:11470/`, `shellVersion=<app>-androidtv`; desktop-only capabilities off |
| `media-key` | Remote play/pause/play/pause/next keys |
| `open-media` | `magnet:` and `stremio://` VIEW intents (e.g. from a file manager or `adb`) |
| `win-set-visibility` | Echoed back as `win-visibility-changed` (the app is always full-screen) |
| `quit` | Closes the activity |

The official android `server.js` expects a native `android_bridge` binding, which it only uses to run ffmpeg/ffprobe for HLS
transcoding. `main.js` stubs it so those requests fail fast; playback is direct (no transcoding needed with ExoPlayer).

## Remote control

- **D-pad** moves focus in the web UI. `android-shell.js` adds a visible `:focus-visible` ring.
- **OK** activates.
- **Back** sends a real `Escape` key to the page, which closes menus, popups and dialogs and leaves the player, like on desktop.
  If nothing reacted, it goes back in history. On Home, press Back twice to leave the app.
- **Play/Pause, Play, Pause, Next** go to the web player as media keys. **Fast-forward/Rewind** seek like the arrow keys.

## Build

Requirements: JDK 17, Android SDK (platform 36, build-tools, NDK 27.2.12479018, CMake 3.22.1), Git Bash, and the
BetterStremio repo with `node_modules` installed. On this machine all of these live in `M:\AndroidDev`.

```bash
# Git Bash: downloads server.js + nodejs-mobile, builds the web UI, assembles assets
scripts/prepare.sh                # add --rebuild-web after changing BetterStremio
```
```powershell
# PowerShell: builds app\build\outputs\apk\debug\app-debug.apk
powershell -ExecutionPolicy Bypass -File scripts\build.ps1
```

`prepare.sh` only reads from the BetterStremio repo. Its webpack output goes to `.cache/web` here.
Downloaded and generated files (`server.js`, `libnode.so`, the web build) are gitignored and never committed.
`server.js` is Stremio's proprietary build, so don't redistribute APKs that contain it.

## Install on the TV

The debug APK is a universal build for arm64-v8a, armeabi-v7a and x86_64 (about 75 MB).

**With adb** (TV: Settings → Device Preferences → About → press *Build* 7× → Developer options → enable *USB/Network debugging*):

```powershell
M:\AndroidDev\sdk\platform-tools\adb.exe connect <TV-IP>:5555
M:\AndroidDev\sdk\platform-tools\adb.exe install -r M:\Git\BetterStremio-AndroidTV\app\build\outputs\apk\debug\app-debug.apk
```

The TV asks you to allow the debugging connection the first time.

**With a file manager**: copy `app-debug.apk` to a USB stick (or use *Send Files to TV*), open it on the TV with a file manager
(e.g. *File Commander*/*X-plore*), and allow *Install unknown apps* for that file manager when asked.

BetterStremio then appears in the TV's app row with its own banner. Log in from the profile menu (top right) → *Log in*.

## Tested

On the Android TV 16 (API 36) x86_64 emulator:

- The app starts, the embedded server comes up (`EngineFS server started at http://127.0.0.1:11470`) and the UI loads.
- The D-pad focus ring shows. Back closes popups and menus, leaves the player and goes back a page; Home asks for a second Back.
- A torrent (*Sintel*, public domain, magnet link) streamed through the bundled server and played in ExoPlayer, with the web
  player controls on top. Time and duration showed, pause and the remote play/pause key worked, Back stopped playback
  and the watch progress was saved.

## What's left

See `NOTES.md`.
