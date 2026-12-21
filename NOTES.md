# Status and what's left

## Tested on your TV
- **Philips TPM191E, Android 12, 32-bit ARM (armeabi-v7a):** installs over adb and the UI loads. The embedded Node runs on ARM.
- **Conflict with the official app.** The official Stremio app (`com.stremio.one`) runs a permanent foreground `ServerService`,
  started at boot, that holds port 11470. `server.js` hard-codes that port. Ours falls back to 11471, which the UI doesn't use,
  so BetterStremio ends up using the official app's server. The app detects this (`/android-status`) and shows a dialog.
  The fix is to disable or uninstall the official app: `adb shell pm disable-user --user 0 com.stremio.one` (reversible with
  `pm enable com.stremio.one`).

## Not verified yet
- **A real TV (ARM).** Only the x86_64 Android TV emulator was tested. The arm64-v8a and armeabi-v7a builds are in the APK but have never run.
- **Logging in.** Not tried: you log in yourself.
- **Addon streams.** Not tried: Torrentio-style addons need an account with addons installed. The tested path was a magnet link,
  which uses the same server code (`/create`, then `/{infoHash}/{fileIdx}`).
- **Codecs on real hardware:** HEVC/10-bit/HDR, AC3/E-AC3/DTS/TrueHD in MKV. ExoPlayer uses the TV's hardware decoders, so
  results depend on the TV. Jellyfin's FFmpeg extension covers audio formats the TV can't decode (software decode).
- **The startup freeze.** It happened once, on the very first launch after the first install on the emulator ("Input dispatching timed out").
  It did not happen again in later cold starts. Watch for it on the TV. `adb logcat -s NodeRunner NODEJS MpvPlayer ShellBridge`
  shows what the app is doing.

## Player gaps (MpvPlayer is a subset of mpv)
- **Subtitle styling.** Embedded subtitles render with ExoPlayer's SubtitleView. Size and vertical position map from
  `sub-scale`/`sub-pos`. Colours, bold and `sub-delay` are only echoed back, not applied. ASS styling is basic.
  Addon/external subtitles are drawn by the web UI (withHTMLSubtitles), so they work normally.
- **Audio delay.** Not supported. The app never reports `audio-delay`, so the UI hides that control.
- **Audio passthrough** (`audio-spdif`). Not wired; capability reported as false. ExoPlayer can pass through AC3/E-AC3 to
  an AVR when the TV reports support; a setting could switch `DefaultAudioSink` behaviour.
- **Transcoding/HLS.** The server's ffmpeg-based transcoding is stubbed (`android_bridge`). If a format ExoPlayer can't
  play turns up often, the fallback would be libVLC (`org.videolan.android:libvlc-all`) behind the same MpvPlayer interface.
- **Live streams without duration.** These rely on `mpv-event-video-ready` (sent on first frame), so they load, but the
  progress bar behaves like mpv's (no duration).
- **Picture-in-picture, Chromecast from the TV, Discord.** Off (capabilities false or ignored).

## App gaps
- **Updating the web UI** means rebuilding the APK (`scripts/prepare.sh --rebuild-web`, then the build). An option would be to serve
  the UI from a URL (like `--webui-url`) behind a debug setting.
- **Server cache.** The android `server.js` defaults the torrent cache to 0 MB (memory only) on Android. If seeking in torrents
  feels slow, raise it in BetterStremio → Settings → Streaming.
- **Server lifetime.** The server runs only while the app process lives. A foreground service would keep torrents seeding or
  downloading in the background, if you ever want that.
- **Release signing.** Only a debug APK is built. For a long-term install, add a release keystore so updates don't need an
  uninstall. A debug APK built on another machine has a different signature.
- **ABI splits.** The universal APK is about 75 MB. `splits { abi { ... } }` would make about 30 MB per-device APKs.
- **Not ported from stremio-shell-ng:** autoupdater, mpv config picker, cache directory picker, interface-scale IPC.
  None of them matter on a TV.

## Web UI notes for the BetterStremio repo (not changed from here)
These are D-pad/TV observations, for the session working in `M:\Git\BetterStremio`:
1. **Focus ring clipped at row edges.** When focus moves to the last visible poster in a Home row, the row doesn't scroll it fully into view,
   so the right edge of the card and its focus outline are cut off. Scrolling the focused card into view with some inline padding
   (`scrollIntoView({ block: 'nearest', inline: 'nearest' })` plus row `scroll-padding-inline`) would fix it.
2. **Focus outline styling.** The app injects a generic `:focus-visible` outline (purple, 3px). A TV-specific focus style in the
   web UI (e.g. a scale-up plus outline on posters, applied when `html.android-tv` is present) would look better and could
   replace the injected CSS.
3. **Search field on TV.** Typing in the search box opens the TV keyboard. Pasting a magnet link and pressing the keyboard's "Go"
   didn't start playback; it returned to Home. Desktop relies on paste and Enter. The Android app handles magnet/stremio links
   through VIEW intents, so this only matters for typed links.
4. **Escape-only dialogs.** Dialogs that close on `event.code === 'Escape'` work with Back. Any dialog that only closes by
   clicking outside it won't close with Back; worth checking new dialogs from the settings-sync work.
5. **Desktop-only settings.** Settings that only make sense on desktop are already hidden, because the shell reports those
   capabilities as false. Nothing to do unless new shell-only settings are added.
