# Lumière

BetterStremio for Android TV. The app is called Lumière; its package is still `io.betterstremio.tv`.

A native Android TV app for [BetterStremio](../BetterStremio), with the navigation and layout of Stremio's own TV app plus
BetterStremio's features: the customised Home page, Calendar and Library, all synced through your Stremio account.

- **UI**: Kotlin and Jetpack Compose for TV. Original code; nothing is taken from the official app.
- **Core**: Stremio's open-source [stremio-core-kotlin](https://github.com/Stremio/stremio-core-kotlin) (account, add-ons,
  library, streams, progress).
- **Player**: ExoPlayer (Media3 1.9) with the TV's hardware decoders, plus Jellyfin's FFmpeg audio decoders.
- **Streaming server**: Stremio's `server.js` on [nodejs-mobile](https://github.com/nodejs-mobile/nodejs-mobile) v18.20.4.
  It starts only when no other Stremio server answers on port 11470 (the official TV app keeps one running).
- **Web UI**: the full BetterStremio web app is still inside (Settings → Web UI), for anything the native UI doesn't have.

## How it fits together

```
BetterStremioApp      starts the streaming server if needed, then the core
MainActivity          login, screen stack, Back
├─ ui/MainScreen      side rail: Search, Home, Discover, Library, Calendar, Addons, Settings
├─ ui/DetailsScreen   seasons, episodes, streams by add-on
└─ ui/PlayerScreen    ExoPlayer and its controls
core/StremioCore      stremio-core state as Compose state; storage in files/core-storage
core/AccountSync      BetterStremio settings (library item "betterstremio:settings") and Stremio's catalog order
core/HomeLayout       turns both into Home rows
core/CalendarData     episodes from Cinemeta, 100 shows per request
WebUiActivity         the web app in a WebView (ShellBridge, MpvPlayer, nodejs-project/)
```

## Customizing and sync

Home is customized on either device (here: Settings → Home, the button under the last row, or the remote's Menu key) and syncs both ways:

- `core/AccountSync.kt` keeps BetterStremio's settings (Home layout, Calendar tab, Library sort and filter) in the same hidden library
  item as the web app, and Stremio's catalog order (order, names, hidden rows) in `premiumPrefs.catalogWeights`.
  That second part only applies when the account has the `catalogWeights` feature or a running subscription, the same test as
  stremio-core; without it these are stored in the Home layout.
- It syncs at start, when the app comes back to the screen, every 5 minutes, and 1.5 s after a change. Changes that can't be sent
  wait on the device. They are put on top of the account's newest copy, setting by setting; for the same setting the last one wins.
- Not synced: whether Spotlight is on (a switch per device, on the web too), subtitle style and languages.
- Spotlight from add-on catalogs isn't shown on the TV.

## Subtitles

`ui/SubtitleStyle.kt` has the style, its panel and the delay. ASS/SSA tracks are drawn by libass (`ass-media`) with their own fonts,
positions and animation; "My style" draws them as plain text in the chosen style. The style and the languages are kept on the
TV: Stremio stores them per device, not in the account.

Settings has a first and a second choice for audio and for subtitles (Stremio's own settings, per device). Subtitles are chosen by
`core/Languages.kt`: first language in the file, first language from an add-on, then the second language the same way.

## Updates

`core/Updater.kt` reads the latest GitHub release of `Adefender/BetterStremio-AndroidTV` (`UPDATE_URL` in `app/build.gradle.kts`), at start
and from Settings. To release: raise `versionName`, build, and attach the APK to a release tagged `v<versionName>`.
Every release must be signed with the same key (`~/.android/debug.keystore` on this machine): **back it up**.
The releases must be public, so `server.js` has to come out of the APK first (see `NOTES.md`).

To test: `-PappVersion=0.1.9 -PupdateUrl=http://localhost:8099/latest -PdevHooks=true`. The last one also allows
`adb shell am start -n io.betterstremio.tv/.MainActivity --es play <video URL>`.

## Remote control

- **D-pad** moves, **OK** opens, **Left** from the first column opens the side rail.
- **Back** returns to where you were. On Home, press it twice to leave.
- **In the player**: Left/Right seek 10 s, OK/Up/Down show the controls, and the media keys work.

## Build

Requirements: JDK 17, Android SDK (platform 36, build-tools, NDK 27.2.12479018, CMake 3.22.1), Git Bash, and the
BetterStremio repo with `node_modules` installed. On this machine all of these live in `M:\AndroidDev`.

```bash
# Git Bash: downloads server.js + nodejs-mobile, builds the web UI, assembles assets
scripts/prepare.sh                # add --rebuild-web after changing BetterStremio
```
```powershell
# PowerShell: builds app\build\outputs\apk\release\app-release.apk
powershell -ExecutionPolicy Bypass -File scripts\build.ps1 assembleRelease
```

`prepare.sh` only reads from the BetterStremio repo. Its webpack output goes to `.cache/web` here.
Downloaded and generated files (`server.js`, `libnode.so`, the web build) are gitignored and never committed.
`server.js` is Stremio's proprietary build, so don't redistribute APKs that contain it.

Tests for the sync (against a stand-in for Stremio's API): `scripts\build.ps1 testReleaseUnitTest`.

## Install on the TV

Use the release APK (about 96 MB; arm64-v8a, armeabi-v7a and x86_64). Debug builds are much slower on a TV. It is signed with
this machine's debug key, so updates must be built here too.

**With adb** (TV: Settings → Device Preferences → About → press *Build* 7× → Developer options → enable *USB/Network debugging*):

```powershell
M:\AndroidDev\sdk\platform-tools\adb.exe connect <TV-IP>:5555
M:\AndroidDev\sdk\platform-tools\adb.exe install -r M:\Git\BetterStremio-AndroidTV\app\build\outputs\apk\release\app-release.apk
M:\AndroidDev\sdk\platform-tools\adb.exe shell cmd package compile -m speed -f io.betterstremio.tv
```

The last command compiles the app ahead of time. Run it after every install: on the Philips TV it halved the slow frames.

The TV asks you to allow the debugging connection the first time.

**With a file manager**: copy `app-release.apk` to a USB stick (or use *Send Files to TV*), open it on the TV with a file manager
(e.g. *File Commander*/*X-plore*), and allow *Install unknown apps* for that file manager when asked.

Lumière then appears in the TV's app row. Log in with the code it shows, at link.stremio.com or by scanning the QR code.

## Status

See `NOTES.md`.
