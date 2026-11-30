# Quern TV

Native Android phone + Android TV client compatible with Stremio addons (protocol v3), Debrid services and personal media servers. Package `com.quern.app`, version 1.9.0 (code 18).

## Repository

- GitHub: `ShadowStudioApps/Quern`, **public**, MIT license. `main` is the only branch on the remote.
- CI: `.github/workflows/build-apk.yml` runs `gradle assembleRelease` on every push to `main` and uploads a debug-signed **test build** artifact (kept 7 days).
- Releases: official APKs go to GitHub Releases as `Quern-vX.Y.Z-release.apk`, built locally and signed with the Shadow Studio keystore. Publish one only when the user asks. Bump `versionCode`/`versionName` for each new release.
- `.gitignore` excludes `local.properties`, `keystore.properties`, `*.jks`/`*.keystore`, `apk/`, `build/` and `*.ps1`. `tools/measure.ps1` is force-added on purpose.

## Stack

- Kotlin 2.1.0, AGP 8.7.3, KSP 2.1.0-1.0.29, JDK 17
- Jetpack Compose BOM 2024.12.01 (UI 1.7.6) + Material3
- Media3 1.5.1 (ExoPlayer, HLS, DASH, OkHttp datasource)
- Coil 2.7.0, Room 2.6.1, OkHttp 4.12.0, kotlinx.serialization 1.7.3, Coroutines 1.9.0, ZXing 3.5.3, CameraX 1.5.3 (phone QR scanner)
- minSdk 24, targetSdk/compileSdk 35

Layout: `app/src/main/java/com/quern/app/` holds `data/` (addons, debrid, servers, metadata, sync, local, companion), `domain/model/`, `player/`, `ui/` (`QuernApp.kt`, `QuernViewModel.kt`, `screens/`, `components/`, `theme/`) and `di/AppContainer.kt`. `sync/supabase_schema.sql` describes the Quern account service schema.

## Hard rules

- The app is client-only. Never bundle, hardcode or suggest any addon, source or content, not even by name in code comments.
- The repo is public. Before every push, scan the diff for secrets, private IPs and personal data. Placeholders such as `192.168.1.10` or `you@example.com` are fine.
- Never read, edit or print `local.properties`, `keystore.properties`, keystores or API keys.
- After every change, verify it with `./gradlew assembleDebug` (and `assembleRelease` before installing on the TV). A step isn't done until the build passes.
- Ask before deleting files or adding or upgrading dependencies.
- Don't commit or push unless the user asks. Work on a branch, and merge into `main` only when asked.
- Use free tools only.
- Work one step at a time and stop after each step for review.

## Signing

- Local release builds are signed with the owner's keystore through `keystore.properties` at the repo root (read in `app/build.gradle.kts`). Without that file, release falls back to the debug key.
- Release certificate: `CN=SHADOW STUDIO, O=SHADOW STUDIO`, SHA-256 `efa7e9bcfd7171fbdd0f8a002b3f48d92936d6c477b792d0831f8f69f0f03b33`. Check signing only with `apksigner verify --print-certs`. The certificate must never contain personal names or locations.
- CI has no keystore and signs with its own debug key. Never install a CI APK on the TV.
- The user creates and holds the keystore. Claude never creates one, never asks for its password and never handles it.

## TV testing (Google TV Streamer "kirkwood", Android 14, adb over Wi-Fi)

- Install with `adb install -r` only. Never `adb uninstall` or `pm clear` without the user's explicit approval for that one time: user data lives on the device.
- The TV has two profiles (user 0 and user 10). A package removed from one profile is still installed in the other.
- If the adb server restarts, reconnect with `adb connect`. The TV may show an "Allow USB debugging?" prompt that the user must approve.
- After every release install, run `adb shell am start -W -n com.quern.app/.MainActivity`, wait about 10 seconds, and run `adb shell am force-stop com.quern.app`. Then run `adb shell cmd package compile -f -m speed-profile com.quern.app`. Compiling before the first launch can leave the package at `status=verify` because the profile is empty.
- Don't change any TV system settings.
- Drive the UI with `adb shell input keyevent …` and capture with `adb exec-out screencap -p`. Keycodes: 19 up, 20 down, 21 left, 22 right, 23 OK, 4 back, 224 wake.
- Inside Settings, never send OK (23) blind: take a screenshot first and confirm what has focus. A blind OK once applied the "TV" device preset and changed the user's navigation style.
- The TV can fall asleep between steps (`dumpsys power` → `mWakefulness=Asleep`, screenshots come back black). Send 224 before continuing.

## Performance measurement protocol (identical every time)

Run `.\tools\measure.ps1` from the repo root after installing the release build, launching once with `am start -W`, waiting about 10 seconds, force-stopping the app, and compiling with `speed-profile` in that order. Don't change its path or timing; if it must change, take a new baseline first.

1. Cold start ×3: `am force-stop`, then `am start -W -n com.quern.app/.MainActivity`, and record `TotalTime`.
2. If the "Who's watching?" picker is showing (checked with `uiautomator dump`), presses OK to keep the active profile. Then waits 10 s for Home to load.
3. Start position: rail Home, then RIGHT, DOWN, DOWN, which lands on the first card of row 2.
4. Each run: `dumpsys gfxinfo reset`, then 20× DPAD_RIGHT and 20× DPAD_LEFT with `sleep 0.12` in one on-device loop. The real interval is about 265 ms because `input keyevent` takes about 150 ms to spawn. It does 3 runs of about 10.6 s each.
5. Discards runs with fewer than 100 frames.
6. Prints cold starts, per-run frames, janky %, p50/p90/p95/p99, totals and TOTAL PSS.

Latest baseline (19 Home rows, Glossy Black, after the first-launch speed-profile compile): cold start 591–598 ms, janky 3.8–6%, p50 30–34 ms, PSS ~110 MB. Compare builds on the same day with the same content. The first run after launch often has a p99 spike.

## How key pieces work (don't regress)

- **Rail focus** (`ui/QuernApp.kt`, `QuernTvNavigationRail`): one persistent target per tab in a single focus group with the profile card. Entering the sidebar selects the current tab; DOWN from Settings reaches the profile card and UP returns. The direction toward content restores the last item via `ContentFocusMemory`. BACK from another tab switches to Home and re-syncs sidebar focus.
- **Persistent sidebar:** TV and WIDE layouts use a solid start-side sidebar (12% of the available width, at least 150 dp) and a 1 dp divider. Layout > Sidebar offers Always shown and Auto-hide (default on TV hardware). Auto-hide uses a 72 dp icon-only rail until it gains focus, with one 180 ms width tween and content measured beside it. Tab and profile focus targets stay mounted. The choice syncs per hardware class and older snapshots preserve the local choice. Compact sans tabs sit under the wordmark; the bottom profile card has single-line labels. Content is measured beside it and the row mirrors in RTL. COMPACT keeps its dock, and Details uses the full content window.
- **Backgrounds:** `ProfileBackgroundLayer` (`ui/components/ProfileBackgrounds.kt`) renders the active profile's built-in light-painting or dimmed custom image background behind every page; pages and the Scaffold are transparent. On Home and Detail, `AmbientBlurredBackdrop` (`ui/components/SoftGlowBackground.kt`) decodes the active title's artwork at 48×27 px (`Precision.EXACT`, memory-cached), bakes the dark theme veil (darker on Glossy/monochrome) + radial vignette once off-thread (`AmbientVeilTransformation`), stretches it full-screen with hardware bilinear filtering (`FilterQuality.Low`), and crossfades for ~380 ms only on item change. Never animate it, add `Modifier.blur`, or draw per-frame full-screen radial gradients (measured 72–79% janky on this TV).
- **RIGHT back to the same item:** `@Composable Modifier.tvClickable` (`ui/components/AdaptiveComponents.kt`) attaches a remembered `FocusRequester` whenever `LocalContentFocusMemory.current != null`, records it on `isFocused`, and clears it only on `DisposableEffect.onDispose` (cards keep a stable modifier chain with focus rings drawn in `drawWithCache` so losing focus never detaches the requester). Pressing `DPAD_RIGHT` (`DPAD_LEFT` in RTL) inside `QuernTvNavigationRail` invokes `onPreviewKeyEvent` → `ContentFocusMemory.restore()`, which requests focus directly on that exact remembered `FocusRequester` (falling back to the Home Hero primary CTA on fresh launch, or normal geometric search on tabs without a remembered item). Don't use `focusRestorer` or custom `FocusRequesterModifierNode.requestFocus()` on `.clickable()` cards (Compose 1.7.6 `DelegatingNode` quirks caused focus to fall through).
- **Hero banner & Home spacing:** On TV, the inset 16 dp rounded hero (~45% of screen height) is item 0 of the TV `LazyColumn` so Continue Watching (16:9 overlay cards) and the start of the first catalog row fit on the first screen and the hero scrolls away smoothly as you browse down with zero horizontal clip line and zero `CompositingStrategy.Offscreen` FBO (an offscreen top fading edge measured 93.2% janky). Focus across both Continue Watching and poster rows goes through a `MutableStateFlow` with a 220 ms `collectLatest` debounce feeding `AmbientBlurredBackdrop` and `HomeHeroSection` without recomposing `HomeScreen` or rows; auto-slide runs only while nothing is focused. `LumaHeroBanner` shows the title's meta logo below the reserved filter row (capped at 72 dp on TV; Stremio meta `logo` or TMDB `/images`, falling back to large bold text), a single metadata line, a synopsis up to 3 lines, a smart Resume/View Details CTA (episode tags only for series, with a secondary Details action beside Resume and a white primary fill when focused), and a top-right `HH:mm` clock on TV. `buildHeroBackdropRequest` (`720×405`, `HeroMeltTransformation`) is shared between the hero and the visibility-aware next-2-cards preloader so Coil caches only one transformed bitmap per title. `QuernHomeSpacing` defines shared gaps and rail-aligned insets; `HomeSkeletonScreen` matches the final sizes while loading.
- **Search and Library**: Search uses the inset search card and sidebar-aware focus. On TV the keyboard opens on OK; the arrow toward the sidebar exits the field in read-only mode, or at cursor position zero while editing. The Favorites grid shares Home's poster sizing. Search and Library retain scroll position and card focus through Details using ScreenMemory.
- **Cast results**: Details opens a named poster grid on cast selection. TMDB person IDs from title credits take precedence over name matches. Known-for titles come first, then dated combined credits newest first, with duplicates removed. Addon text search supplies the fallback when TMDB yields no titles. Programmatic Search leaves the TV keyboard closed. DOWN from an episode targets Cast directly.
- **Settings layout**: TV and WIDE use a group rail and content pane; COMPACT uses separate group and detail pages. The groups are Account, Profile, Addons & Catalogs, Appearance, Layout, Playback, Integrations, Advanced, and About. Each group has a safe pane-entry control. RIGHT (LEFT in RTL) or OK enters the pane; BACK returns to the group and then the app sidebar. Search opens the owning card or subpage. Account holds backup/import, Profile owns avatar/PIN/history, Addons & Catalogs owns catalog visibility and media servers, Appearance owns per-profile background and app icon, Layout owns Home row order and navigation, Playback includes subtitles, and About includes updates. The phone companion shortcut in Integrations is available only on TV hardware.
- **Playback, subtitle and poster preferences**: Playback exposes the seek step. Subtitles has a live preview with background color and default timing offset. Layout controls poster rating badges.
- **Home catalogs & manifest refresh** (`data/addons/AddonRepository.kt`, `data/QuernRepository.kt`): Home shows all enabled Home-eligible catalogs with no per-addon or total cap, with Continue Watching always first. Row order follows `AppSettings.homeRowOrder` (keys matching `visibilityKey`, `tmdb_*`, and `server_<id>_*`, synced in the `addons` section) first, then any remaining visible rows in default order (media servers, TMDB, then addon priority from `Settings > Addons & Catalogs` and manifest catalog order; empty `homeRowOrder` = default order). Catalogs requiring an extra stay off Home unless every required extra (excluding `search`) declares non-empty `options`, in which case the first option is fetched and titled `<Catalog> · <option>` (unless hidden in `hiddenCatalogKeys`). To keep start-up fast, the first 8 rows in effective order load in the initial batch and remaining rows stream in background batches of 6, appending to `LazyColumn` without moving focus or scroll. Installed addon manifests re-fetch automatically on app start at most once every 6h and manually via `Settings > Addons & Catalogs > Refresh Addons`, updating `manifestJson`/`name`/`baseUrl` in place while keeping `hiddenCatalogKeys` and `homeRowOrder` valid for catalogs that still exist.
- **Poster cards:** Coil `crossfade(false)`, one 150 ms tween read only in `graphicsLayer` (6% lift) and `drawWithCache` (soft accent glow + focus border via `drawOutline`), genre and rating overlays rendered on focus only (zero idle badge nodes).
- **Rejected:** `allowRgb565` for posters. It needs `allowHardware(false)`, which measured +24 MB PSS and no jank gain.
- **Dolby Vision** (`player/DolbyVisionFallback.kt`, `QuernRenderersFactory`): when no DV decoder supports profile 7 (`dvhe.07`), the track is presented as HEVC and the base layer plays as HDR10. Verified on the TV with `c2.mtk.hevc.decoder`. The TV's DV decoders cover profiles 4, 5, 8, 9 and 10 only.
- **Source memory:** Room v4 adds local-only `source_memory` (500 records). Results rank sources by title, addon, quality and service without storing URLs or credentials.
- **Source switching:** Media3 retries early playback failures up to three attempts, preserving position and track choices. The player also offers manual Switch Source.
- **Details controls:** Play / Resume selects the best playable source directly; the More options menu offers All Sources, Start over when applicable, favorites and the same trailer action as the Trailers section.
- **Playback frame rate:** TV uses the window's `preferredDisplayModeId` because the system content-matching option may be Never. When MKV omits fps, measure it from frame timestamps across 120 intervals. Playback info shows the content rate and actual display mode.
- **Data safety:** Room no longer uses `fallbackToDestructiveMigration`, so any schema change needs a version bump plus a migration. `SecureVault` stores only AES-GCM (`ENC:`); legacy `RAW:` entries migrate on read.
- **Account sync** (`data/sync/QuernSyncEngine.kt`, `docs/account-sync-format.md`): per-device-class settings live in `settings_tv` (TV hardware) and `settings_phone` (non-TV hardware), routed via `isTvHardware(context)` (`AdaptiveComponents.kt`) so phones never overwrite TVs. `activeProfileId` stays local per device. On a new device that starts with one profile, `QuernApp` watches `profilesAppliedCount` (incremented after `pullAll()` finishes `profiles` + `secrets`) and opens "Who's watching?" once if `profiles.size > 1` and it has not been shown this launch.
- **Account sign-out:** confirm, flush pending sync sections, then clear the Android device's account data and reset settings (including interface size). If offline or a save fails, offer Cancel or Sign out anyway. Delete account clears the same data after server deletion. Keep the device ID and restore from the server on the next sign-in without uploading a placeholder profile.
- **TV QR sign-in & Phone "Link a TV":** the signed-out TV account page shows the device-link QR + 6-digit code + LAN base URL, and advertises `_quern-link._tcp` via Android NSD (TXT: `v`, `n`, `s`, `pk` — nothing secret) ONLY while the QR is on screen. A signed-in phone has **Link a TV** (`PhoneLinkTvDialog`) in its Account card: it discovers TVs via NSD, offers **Scan QR** (isolated `PhoneQrScannerHost` with CameraX 1.5.3 + ZXing Y-plane in-RAM decoding, shown only when `PackageManager.FEATURE_CAMERA_ANY` is true, requesting `CAMERA` permission only on tap, releasing the camera immediately on close, never loaded on TV), and reveals a manual `http://<ip>:8787` field after ~8s (`GET /api/link/discover`). All three paths feed `DeviceLinkApproveDialog` (6-digit code, single-use ECDH + HKDF-SHA256 + AES-256-GCM envelope, 5-attempt lockout, LAN-only hosts). The QR URL also supports `quern://link`. Companion connection failures are isolated per socket. Account session credentials are encrypted and committed together before notifying the UI.
- **Hardware feature gating** (`ui/components/AdaptiveComponents.kt`, `isTvHardware(context)`): always decide which device-specific features appear by real hardware (`isTvHardware(context)`), **never** `settings.uiModeOverride` (which only overrides layout). Phone-only features (`Link a TV`, LAN TV discovery, in-app QR scanner, and future touch gestures/downloads) must never appear anywhere on a TV — not even in Settings or Settings search — and camera features additionally check `PackageManager.FEATURE_CAMERA_ANY`. TV-only features (the "sign in this TV" QR, Phone Companion QR, rail/remote hints) must never appear on a phone or tablet.
- **App updates** (`data/update/AppUpdateManager.kt`, `ReleaseNotesParser.kt`, `ui/components/WhatsNewDialog.kt`): checks `api.github.com/repos/ShadowStudioApps/Quern/releases` at most once every 12h automatically (silent on rate limits/offline) and on manual request, respects `AppSettings.updateChannel` (STABLE skips prereleases, BETA includes them), compares semantic versions, accepts only `Quern-vX.Y.Z-release.apk`, downloads to `cacheDir/updates/`, and opens the system installer via `FileProvider` (never auto-installs; explains unknown-sources block on Android 8+ TV). Shown as a dot on Settings in the rail/dock, a card at the top of Settings > About, and a one-time non-blocking banner on Home ("Later" hides until the next version). Both Home and Settings open a parsed bilingual "What's new" dialog before updating (combining any newer versions); target notes also persist before install to show a one-time post-update dialog once Home is visible (never on fresh install, falling back to a single `/releases/tags/v<VERSION_NAME>` lookup, toggleable in Settings > About alongside "What's new in this version").
- **Window layouts** (`ui/components/AdaptiveComponents.kt`, `QuernLayoutClass`): `QuernApp` provides `LocalQuernLayout` from `currentQuernLayout(settings.uiModeOverride)` (`AUTO` = real hardware via `isTvHardware(context)` -> `TV`, non-TV `screenWidthDp >= 600` -> `WIDE`, `< 600` -> `COMPACT`; `TV`/`PHONE` override layout only). Rotation and fold/unfold reclassify independently of `Interface size`. Hardware-only features (TV QR sign-in, Phone Companion QR, `settings_tv` vs `settings_phone`) remain strictly gated by `isTvHardware(context)`, never `uiModeOverride`. On non-TV, `QuernFloatingPhoneDock` keeps `navigationBarsPadding()` above system bars and every non-TV scrollable screen reserves bottom padding for dock + nav bar. Don't force blanket `sizeIn(48.dp)` in `Modifier.tvClickable` (breaks small pills/badges); apply `>= 48 dp` touch targets explicitly on compact interactive buttons, tabs, pills, and rows.
- **Interface size** (`ui/QuernApp.kt`, `Settings > Appearance`): steps 75/80/85/90/95/100% (`AppSettings.screenScalePercent`, synced per device class in `settings_tv` / `settings_phone`). Implemented at the root of `QuernApp` via `CompositionLocalProvider(LocalDensity provides Density(density * scale, fontScale))` across the full edge-to-edge screen (no shrinking frame, no black borders, never `graphicsLayer`) so layouts re-measure to full screen and fit more posters/rows with crisp text and exact focus rects; covers Home, Settings, profile picker, and player, and `QuernAlertDialog` re-injects `LocalQuernScaledDensity` into dialog windows. Poster and Continue Watching Coil decode sizes follow `LocalDensity`.
- **Sync code** (`QUERN1:`): holds only enabled addon URLs and a few settings. It doesn't include Debrid keys, servers, profiles or watch history.

## Open items

- Full JSON backup export (history, favorites, servers, profiles, optional keys) so users can move devices without losing data.
- French, Spanish, German, Turkish, Russian and Portuguese lack the new settings strings (only `values` and `values-ar` exist).
- All theme presets now have a transparent `borderTint` (design choice from the settings redesign).
- v1.7.0 was the first public release. The current version code is 18.
- Fixed in PART 1: "QUERN" logo wrap (`maxLines = 1, softWrap = false`), race-free `firstRowFocusRequester` targeting Continue Watching (or first catalog row) on DOWN from "View Details", rail focus syncing back to Home on BACK from another tab, LEFT from lower rows entering the rail on the selected tab instead of the profile button, and removal of the legacy BYO Supabase sign-in/push/pull path from `CloudSyncManager` (keeping Stremio import, JSON/backup import, and `QUERN1:` portable sync code).

## Step reports

End every step with a short report that covers:
- what changed, with `file:line`
- build results
- the measurement table, when performance is involved
- what the user should test by hand on the TV

## Communication

Reply to the user in Arabic, using masculine address, directly and concisely. Write code, comments, commit messages and prompts in English.
