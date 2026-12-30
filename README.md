# Quern

A native media client for **Android TV / Google TV** and **Android phones**, built with Kotlin, Jetpack Compose and Media3 ExoPlayer. One APK runs on both, with a D-Pad-first TV interface and a touch interface for phones.

[Download Quern v1.17.1](https://github.com/ShadowStudioApps/Quern/releases/download/v1.17.1/Quern-v1.17.1-release.apk) · [Release notes](https://github.com/ShadowStudioApps/Quern/releases/tag/v1.17.1)

**Website: [quernapp.com](https://quernapp.com).** Download the stable or beta APK, read the release notes, and manage your Quern account from a browser: addons, plugins, Home rows, collections and profiles. Private sections are encrypted in your browser with the same keys the app uses.

**News: [@QuernTV on X](https://x.com/QuernTV).**

> **Quern ships empty.** It does not host, provide, bundle or recommend any content, catalog, addon or plugin. You connect your own Stremio-compatible addons, plugin repositories, media servers and services you are authorised to use.

| Home | Details |
|---|---|
| ![Home on Android TV](docs/screenshots/home.jpg) | ![Details page](docs/screenshots/details.jpg) |
| **Crystal themes** | **Eight app icons and matching TV banners** |
| ![Six crystal themes](docs/screenshots/themes.jpg) | ![App icon picker showing Aurora, Sunset, Emerald and Rose Gold with matching TV banners](docs/screenshots/app-icons.jpg) |
| **Previously on** | **Plugins** |
| ![Previously on recap in Details](docs/screenshots/previously-on.jpg) | ![Plugins settings](docs/screenshots/plugins.jpg) |

**Honest source badges**

![Source badges for cache, resolution, Dolby Vision, audio, codec and size](docs/screenshots/sources.jpg)

<sub>Screenshots from a Google TV Streamer. Artwork comes from TMDB through the user's own setup.</sub>

---

## Features

### TV-first interface
- Full D-Pad navigation with clear focus states. Focus returns to where you left it when you come back from the side rail.
- Three navigation styles: left sidebar, auto-hide sidebar, or top bar.
- Home with a hero spotlight that follows the focused title (title logo, a smart Resume / Details button and a clock), Continue Watching, custom Home row order, and configurable card size, shape, labels and corners across Home, Search and Library.
- Details with full-screen artwork, cast photos, trailers and **More like this**. Select a cast member to see their other titles.
- **Discover:** browse Movies, Series and Anime from your addons' catalogs, filtered by addon, genre and language.
- After playback, focus returns to the exact button or card you started from.
- **Collections:** build your own folders from TV networks, studios, genres, addon catalogs or TMDB lists and pin them as Home rows.
- TV, wide-screen and compact phone layouts, with interface size adjustable from 75% to 100%.
- Six crystal themes (Ruby, Amethyst, Aurora, Sunset, Emerald, Rose Gold) with matching backgrounds, navigation icons and logo colour, and an independent **AMOLED black** mode.
- Eight crystal app icons with matching TV banners (Slate, Amethyst, Ruby, Topaz, Aurora, Sunset, Emerald, Rose Gold), chosen in **Settings → Appearance**.
- Settings in nine groups (Account, Profile, Addons & Catalogs, Appearance, Layout, Playback, Integrations, Advanced, About) with search that jumps straight to the option.

### Addons
- Stremio addon protocol v3: catalogs, metadata, streams and subtitles.
- Install by manifest URL or from your phone: scan the QR code on the TV and paste addon URLs in your phone's browser (same Wi-Fi). Passwords and API keys are not entered there, because the local page is plain HTTP.
- Per-addon health checks, ordering and per-catalog visibility on Home.
- Home loads all eligible selected catalogs in order. Use **Refresh Addons** to update installed manifests on demand.
- Streams appear as each addon answers, so one slow addon doesn't block the rest.

### Plugins
- Add your own plugin repositories (HTTPS manifest) by URL or from your phone. Turn repositories and plugins on or off and set their order; their sources appear in Details marked **Plugin**.
- Plugins run in an isolated, permission-free sandbox process. They can only reach the hosts their repository declares (shown before you add it), with strict time, size and request limits.
- Play never waits for plugins. A plugin that hangs is stopped after a few seconds and paused after repeated failures.
- Repositories and choices sync with your Quern account; one switch turns all plugins off.

### Services and servers (all optional, nothing preconfigured)
- **Debrid:** TorBox, Real-Debrid, AllDebrid, Premiumize. Shows cache status and lets you browse your cloud library.
- **Personal servers:** Jellyfin, Emby, Plex, WebDAV.
- **Metadata and tracking:** TMDB and Trakt (device-code sign-in and scrobbling).

### Playback
- Media3 ExoPlayer with HLS and DASH. Preferred audio and subtitle language, subtitle size, colour and sync offset, playback speed, aspect ratio, and buffer presets for 4K remuxes.
- Resume from where you stopped, including instant Continue Watching resume for series with background next-episode preload, Up Next, "Still watching?", per-series audio/subtitle/addon memory, Watch Together, and Finish Episode & Stop.
- **Automatic Skip Recap/Intro/Credits:** found from the file's chapters (including Matroska chapters) and IntroDB, with the season's intro reused when other episodes agree. Chapter marks and names appear on the seek bar.
- **Play / Resume** selects a source directly with honest source badges, per-device source filters, and per-device codec failure learning. Early failures can switch sources automatically, and manual source switching keeps your playback position. Source results stay on the device.
- TV frame-rate matching restores the prior display mode when you exit. **Playback info** shows video, audio, refresh rate, buffer and dropped frames.
- **Dolby Vision profile 7** (dual-layer UHD Blu-ray remuxes): on devices without a profile 7 decoder, Quern plays the HEVC base layer as HDR10 instead of failing. Other Dolby Vision profiles play natively when the device supports them.
- Optional external player: VLC, MX Player, Just Player, mpv and other installed players.

### Profiles, sync and backup
- Multiple profiles with an optional PIN lock (asked on every app launch, not only when switching), and Spoiler Shield (hides unwatched episode titles, thumbnails and Previously On recaps). PINs are stored hashed, with lockout after repeated wrong attempts.
- Choose from 45 original crystal avatars or a custom avatar URL, and a background for each profile.
- A Quern account syncs addons, plugin repositories, collections, supported service settings, profiles, favorites and watch progress. TV and phone settings sync separately.
- Move a subset of your settings and enabled addon URLs with a portable sync code (`QUERN1:…`).
- **Full backup:** export everything (settings, profiles, addons, collections, plugins, favorites, watch progress and servers) to one file, optionally with keys and passwords, and lock the whole file with a password. Restore by merging or replacing this device's data. On TV, download and upload it from the phone companion page, without the keys and passwords option.
- Import addons, library and watch progress from a Stremio account or a JSON backup.

### Languages
- Follows the system language or a manual choice. All eight languages — English, Arabic (right-to-left), French, Spanish, German, Turkish, Russian, and Brazilian Portuguese — are fully translated.

---

## Privacy and security

- Debrid keys, server passwords and tokens are encrypted with AES-256-GCM through the Android Keystore and are never stored in plain text.
- Jellyfin, Emby and Plex access keys are never placed in image or video links. They are sent as a header only to the exact server you added, and never follow a redirect to another address. Saved history, favorites, sync and diagnostic reports carry clean links.
- Official service endpoints are HTTPS-only. Plain HTTP is allowed only for user-entered addresses such as LAN media servers and self-hosted addons.
- Plugins run in a separate isolated process with no access to your account, keys or files, and their network access is limited to declared public hosts.
- Quern includes no ads or analytics. It checks GitHub for app updates and uses the Quern account service when you sign in.
- Quern sends the title's IMDb ID and season/episode numbers (and, to reuse a season intro, those of up to three nearby episodes) to introdb.app to find recap, intro and credits times, unless you turn off online intro timings in Settings → Playback; nothing else is sent. To read chapters, Quern requests the first part of the video file from the same host that is already playing it.

---

## Install

1. Download the latest `Quern-vX.Y.Z-release.apk` from the [Releases](https://github.com/ShadowStudioApps/Quern/releases) page.
2. **Phone:** open the APK and allow installing from your browser or file manager.
3. **Android TV / Google TV:** use a sideloading app such as Downloader with the APK link, or install over adb: `adb install -r Quern-vX.Y.Z-release.apk`.

Requires Android 7.0 (API 24) or newer. Tested on a Google TV Streamer (Android 14). Existing users can check **Settings → About** for updates and release notes. Choose **Release Channel → Beta** there to get beta builds before they become stable.

### Signing

Official APKs on the Releases page are signed by **Shadow Studio**:

```
CN=SHADOW STUDIO, O=SHADOW STUDIO
SHA-256: efa7e9bcfd7171fbdd0f8a002b3f48d92936d6c477b792d0831f8f69f0f03b33
```

Check a download with `apksigner verify --print-certs <file>.apk`. Updates from the Releases page install over each other. An APK from any other source (including the CI test builds) has a different signature: Android will refuse to update over it, and uninstalling clears the app's data.

## Build from source

Needs JDK 17 and the Android SDK (compileSdk 35).

```bash
./gradlew assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`. Without your own `keystore.properties` it's signed with your local debug key.

To bundle a default TMDB API key in your build, copy `secrets.properties.example` to `secrets.properties` (git-ignored) and set `tmdbApiKey=`.

GitHub Actions builds every push to `main` as a short-lived, debug-signed **test build**. Use the Releases page for real installs.

## Quern account sync (optional)

1. Open **Settings → Account** and create or sign in to a Quern account.
2. On a signed-in phone, choose **Link a TV** and scan the account QR shown on the TV, or select a TV discovered on your local network. Confirm the code displayed on the TV.

When you sign out, Quern offers to sync pending changes before clearing the account data from that device. Signing back in restores the synced data. See the [account sync documentation](docs/account-sync-format.md) for the data format.

### Forgot your password?

> [!CAUTION]
> **Resetting a forgotten password can permanently lose your private data. This is how the encryption works, not a bug.**
>
> Your password is the key that locks your private data, and nobody else has it, including us. A new password can't unlock data that was locked with the old one.
>
> - **Still signed in on a TV or phone?** That device keeps its own copy. Don't sign out, uninstall Quern or clear its data. When Quern asks, enter the new password there and it uploads your data again. This can take up to about an hour after the reset.
> - **Not signed in on any device?** The private data in your account can't be recovered unless you have a [full backup](#profiles-sync-and-backup).

| Can be lost | Always kept |
|---|---|
| Addons and plugins | Profiles |
| Debrid keys, media servers and other connected services | Favorites |
| Watch progress | Collections |
| Profile PINs | App settings |

If you know your current password, use **Change password** in your account on [quernapp.com](https://quernapp.com) instead. It keeps everything. To be safe, export a full backup from **Settings → Account** now and then, and include keys and passwords if you want those restored too.

## Tech stack

Kotlin 2.1 · Jetpack Compose (Material 3) · Media3 1.5 · Coil · Room · OkHttp · kotlinx.serialization · CameraX · ZXing · QuickJS (quickjs-kt)

## License

[MIT](LICENSE)
