# Lumière

![Lumière](app/src/main/res/drawable-nodpi/logo_full.png)

Lumière for Android: an app for TVs and one for phones, built from this repo.

**The TV app** (`io.betterstremio.tv`) is a native Android TV app for [BetterStremio](https://github.com/Adefender/Lumiere), with the navigation and layout of Stremio's own TV app plus
BetterStremio's features: the customised Home page, Calendar and Library, all synced through your Stremio account.

**The phone app** (`io.betterstremio.phone`) is BetterStremio's web app, which has a phone layout, with a native player under it.

An unofficial fan project: not made, endorsed or supported by Stremio. It comes without add-ons or content.

## Install on a TV

You need an Android TV or box with Android 6 or newer, and a Stremio account.

1. On the TV, get the APK from the [latest release](https://github.com/Adefender/Lumiere-AndroidTV/releases/latest): open the page in a TV
   browser, or download it on a phone or PC and copy it over with a USB stick or *Send Files to TV*.
2. Open the file with a file manager and allow *Install unknown apps* for it when asked.
3. Open Lumière and log in with the code it shows, at link.stremio.com or by scanning the QR code.
4. Add-ons come from your Stremio account. Install new ones on a phone or PC; they appear on the TV.
5. Choose the first and second languages for audio and subtitles in Settings.

New versions are offered in the app. The first update asks to allow installing unknown apps for Lumière itself.
On first start the app downloads Stremio's streaming server (4 MB) from Stremio, unless Stremio's own TV app is already running one.

## Install on a phone

You need Android 8 or newer. Get the APK from the newest release tagged `phone-v…` in the [list](https://github.com/Adefender/Lumiere-AndroidTV/releases),
open it and allow the browser to install apps when asked. New versions are offered in the app.

In the player: tap for the controls, double tap a side to seek 10 s or the middle to pause, slide up or down for brightness (left)
and volume (right), hold for 2x. The fullscreen button turns between landscape and portrait. Leaving the app while a video plays
keeps it in a small window. For anime signs and karaoke in their own look, turn on Settings > Player > Style ASS subtitles.

## What it's made of

- **UI**: Kotlin and Jetpack Compose for TV. Original code; nothing is taken from the official app.
- **Core**: Stremio's open-source [stremio-core-kotlin](https://github.com/Stremio/stremio-core-kotlin) (account, add-ons,
  library, streams, progress).
- **Player**: ExoPlayer (Media3 1.9) with the TV's hardware decoders, plus Jellyfin's FFmpeg audio decoders.
- **Streaming server**: Stremio's `server.js` on [nodejs-mobile](https://github.com/nodejs-mobile/nodejs-mobile) v18.20.4.
  It starts only when no other Stremio server answers on port 11470 (the official TV app keeps one running).
  It isn't open source, so neither this repo nor the APK contains it: `ServerFile.kt` downloads it from Stremio and checks its SHA-256.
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
core/Addons           installing, updating and removing add-ons; core/PhonePage serves the page for the phone
core/CalendarData     episodes from Cinemeta, 100 shows per request
core/MalProgress      episodes watched on MyAnimeList, from the MAL add-on; same rules as the web app
core/MalPage          an anime's MyAnimeList page and edits to the user's entry, through the MAL add-on; people from AniList
WebUiActivity         the web app in a WebView (ShellBridge, MpvPlayer, nodejs-project/)
```

`app/src/main` is shared, `app/src/tv` and `app/src/phone` are one app each. The phone app is `PhoneActivity` (rotation, touch,
picture-in-picture, updates) on top of `WebUiActivity`; the touch handling in the page is in `nodejs-project/android-shell.js`.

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

## Skipping intros and endings

A button appears for the recap, the opening and the ending (then it's *Next Episode*). OK presses it for 10 s; after that it's among the
controls. Settings → Skip intros and endings has the order of the sources, using only one, skipping by itself, and off.

- `core/SkipTimes.kt` asks [IntroDB](https://introdb.app) (all shows) and [AniSkip](https://api.aniskip.com) (anime) when an episode starts.
  They get the show's ID and the episode number, nothing about the account. The second is asked only for what the first doesn't have.
- `core/AnimeMap.kt` finds AniSkip's MyAnimeList entry with `app/src/tv/assets/anime-map.tsv`. Before a release, `node scripts/anime-map.js`
  updates it (copy it to `assets/anime-map.tsv` of the web app, which has the same feature) from [Fribb/anime-lists](https://github.com/Fribb/anime-lists) and [Anime-Lists](https://github.com/Anime-Lists/anime-lists).
- People submit the times, so some are off, mostly when the video is another cut.

## Add-ons

The Addons page lists the installed add-ons and Stremio's catalogs of others. Add-ons are configured on a phone:

- **Configure** shows a QR code of the add-on's own page (settings, signing in again). Afterwards the TV reads the add-on again.
- **Add with phone** shows a QR code of a page on the TV itself, for pasting an add-on's link. The phone has to be on the same
  network. The page exists only while the code is on screen and answers only under the random path in the code.

## Home screen and alerts

- **TV**: `core/WatchNext.kt` keeps Continue Watching in the Watch Next row of the TV's own home screen.
- **Phone**: `EpisodeAlerts.kt` announces new episodes of the shows in the library. The page lists them (`useEpisodeAlerts.ts` in the
  web app), and a background job asks Cinemeta about every two hours.

## Updates

`core/Updater.kt` reads the latest GitHub release of `Adefender/Lumiere-AndroidTV` (`UPDATE_URL` in `app/build.gradle.kts`), at start
and from Settings. To release: raise the app's version there, build, and attach the APK to a release:

- **TV**: tag `v<version>`, marked as the latest release.
- **Phone**: tag `phone-v<version>`, created with `gh release create --latest=false`. TV apps up to 0.6.0 install whatever APK the latest
  release has, so a phone release must never be the latest.

Every release must be signed with the same key (`~/.android/debug.keystore` on this machine): **back it up**.
Before a release, `scripts/prepare.sh --rebuild-web` with BetterStremio pushed: the web UI is built from its published commit.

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
# Git Bash: downloads nodejs-mobile, builds the web UI, assembles assets
scripts/prepare.sh                # add --rebuild-web after pushing BetterStremio
```
```powershell
# PowerShell: builds app\build\outputs\apk\tv\release\app-tv-release.apk and the same for phone
powershell -ExecutionPolicy Bypass -File scripts\build.ps1 assembleTvRelease assemblePhoneRelease
```

`prepare.sh` only reads from the BetterStremio repo. Its webpack output goes to `.cache/web` here.
Downloaded and generated files (`libnode.so`, the web build) are gitignored and never committed.

Tests for the sync (against a stand-in for Stremio's API): `scripts\build.ps1 testTvReleaseUnitTest`.

## Install with adb

Use the release build; debug builds are much slower on a TV. It is signed with this machine's debug key, so updates must be built here too.

TV: Settings → Device Preferences → About → press *Build* 7× → Developer options → enable *USB/Network debugging*:

```powershell
M:\AndroidDev\sdk\platform-tools\adb.exe connect <TV-IP>:5555
M:\AndroidDev\sdk\platform-tools\adb.exe install -r M:\Git\BetterStremio-AndroidTV\app\build\outputs\apk\tv\release\app-tv-release.apk
M:\AndroidDev\sdk\platform-tools\adb.exe shell cmd package compile -m speed -f io.betterstremio.tv
```

The last command compiles the app ahead of time. Run it after every install: on the Philips TV it halved the slow frames.

The TV asks you to allow the debugging connection the first time.

## Status

See `NOTES.md`.

## Licence

GPL-3.0, see `LICENSE`. Parts of a release under other licences:

| Part | Licence |
|---|---|
| [stremio-core](https://github.com/Stremio/stremio-core) | MIT |
| [stremio-core-kotlin](https://github.com/Stremio/stremio-core-kotlin) | published by Stremio without a licence file |
| [BetterStremio](https://github.com/Adefender/Lumiere) web UI (a separate program in the APK) | GPL-2.0 |
| [Jellyfin's Media3 FFmpeg decoder](https://github.com/jellyfin/jellyfin-androidx-media) | GPL-3.0 |
| [ass-media](https://github.com/peerless2012/ass-android) / [libass](https://github.com/libass/libass) | MIT / ISC |
| [ZXing](https://github.com/zxing/zxing) (QR codes) | Apache-2.0 |
| [nodejs-mobile](https://github.com/nodejs-mobile/nodejs-mobile) | MIT |
| `anime-map.tsv`, from [Fribb/anime-lists](https://github.com/Fribb/anime-lists) | ODbL 1.0 |
| AndroidX, Media3, Compose, Coil | Apache-2.0 |

Stremio is a trademark of its owner.
