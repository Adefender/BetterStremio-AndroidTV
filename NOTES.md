# Status and what's left

## Phone app 0.1.0, 2026-12-28

Tested on an emulator (a TV image at phone size, so no phone hardware): browsing, playback, embedded audio and subtitles, ASS styling,
rotation, every touch gesture, Back, Home, the keyboard, stremio:// links, and updating itself.
Not tested: a real phone, picture-in-picture (the emulator has none), status bar and camera cut-out spacing, logging in, torrents.

## Tested on the TV (Philips TPM191E, Android 12, 32-bit ARM, 2 GB), 2026-12-21
- Login by code, synced catalog order and titles, BetterStremio row layouts, Continue Watching.
- Home, Details, streams, Discover, Library, Calendar (Month, Week, Countdowns), Search, Addons, Settings.
- A 1080p H.264 stream with Dolby Digital Plus from a debrid add-on: resume, seek, subtitle and audio panels, embedded
  subtitles, next episode (continues with the same add-on and binge group, otherwise shows the streams).
- Smoothness on Home, same key presses in both apps, after ahead-of-time compilation:

| | BetterStremio | Official app |
|---|---|---|
| Median frame | 22-26 ms | 28-31 ms |
| 95th percentile | 57-101 ms | 53-97 ms |
| Median GPU time | 6-7 ms | 8-9 ms |

After adding Spotlight and Featured rows (2026-12-22): median 22-26 ms, GPU 4-5 ms, 90th percentile 48-73 ms.

Also tested on 2026-12-22:
- ASS subtitles: signs, moving and rotated text, karaoke and speech together, embedded fonts, size, delay, "My style", plain SRT.
- Automatic choice of the audio and subtitle language from the settings.
- Spotlight, Featured rows, Week and Countdowns, the loading logo.
- Updating: the whole update from the GitHub release (0.5.0 to 0.5.1) on the emulator; on the TV up to the offer and the permission screen.

Customize Home and two-way sync, on the real account between the TV and the web app: move, rename, hide, layout, card size and shape.

Second-choice audio and subtitle languages: with two test videos on the TV; the add-on part only in unit tests.

First start on an empty emulator: `server.js` downloaded from Stremio, checked and running.

Add-ons (0.6.0), on the emulator with stand-in add-ons: installing from Community and from the phone page, configuring by QR code
(the add-on is read again afterwards), uninstalling. Requests to add-ons when playback starts, which subtitles and MyAnimeList
tracking need (0.5.3), the same way.

## Not tested
- **The phone page from a real phone**, and signing in to MyAnimeList through it.
- **The final install step of an update** on the TV itself.
- **Choosing tracks remembered per show** from another device.
- **The app's own streaming server with the native UI.** The official app's server held port 11470 during the tests, so
  BetterStremio used that one. Its own server starts when that port is free (official app disabled or uninstalled).
- **Torrent streams without debrid**, 4K, HEVC, HDR, DTS and TrueHD on this TV.
- **Add-on subtitles** (OpenSubtitles) in the native player, and the end-of-episode change to the next one.
- **Logging out, changing languages** from the TV.

## Gaps
- Add-ons can't be reordered on the TV.
- Subtitle style and languages don't sync; that needs new synced settings in the web app too.
- The Projectivy launcher keeps an app's old banner until it refreshes its own copy.
- No audio delay or intro skipping in the native player.
- While the player's controls are open they cover the lowest line of ASS subtitles; plain subtitles move up.
- Trailers and external links open in another app.
- Release builds use the debug key. A proper keystore would allow builds from other machines.
- One universal APK; per-ABI splits would make it much smaller.
- The web UI is updated with `scripts/prepare.sh --rebuild-web` and a new build.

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
