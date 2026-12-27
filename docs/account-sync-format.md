# Quern account sync format (v1)

The shared contract between the Android app and the Quern website. Both read and write the same rows in the Supabase table `quern_sync_sections` (see `sync/supabase_schema.sql`). Any change to this format needs a new `formatVersion` and must stay readable by the previous app release.

## Accounts and keys

Users sign up with email + password. **The raw password is derived locally for direct sign-in and is never sent to Supabase. The separate local browser fallback is described below.** Both the app and the website derive two values from it:

| Value | How | Used for |
|---|---|---|
| `masterKey` (32 bytes) | PBKDF2-HMAC-SHA256(password, salt = `"quern-v1:" + lowercase(trim(email))`, 600 000 iterations) | Only to derive the two below. Kept in memory, never stored. |
| `authSecret` | base64url-no-padding(HMAC-SHA256(key = masterKey, message = `"quern-auth-v1"`)) | Sent to Supabase Auth **as the account password**. |
| `encKey` (AES-256) | HMAC-SHA256(key = masterKey, message = `"quern-enc-v1"`) | Encrypts the private sections. Stored on the device in the Android Keystore-backed `SecureVault`; held in session memory on the website. |

The password and the salt are UTF-8 bytes. Passwords need at least 8 characters. Reference: `app/src/main/java/com/quern/app/data/sync/AccountCrypto.kt`.

Consequences:
- Supabase (and Shadow Studio) can't read encrypted sections and never sees the real password.
- "Forgot password" cannot decrypt old private rows with a different password. If possible, reuse the original password on the reset form. Keep the device holding the data signed in. Enter the new password in place on the phone, or link the TV again by QR from a phone signed into the same account with the new password. A full sign-out destroys local copies. Make a full backup before discarding them.
- Changing the password while signed in: decrypt with the old `encKey`, then re-encrypt everything with the new one, then update the Supabase password to the new `authSecret`.

### Encrypted payload format

`v1.<base64url(iv 12 bytes)>.<base64url(AES-256-GCM ciphertext + 16-byte tag)>`, plaintext UTF-8 JSON. The row is stored with `encrypted = true`.

## Sections

One row per `(user_id, section)`. `payload` is JSON (or an encrypted payload when `encrypted = true`). Every JSON payload has `"formatVersion": 1`.

| Section | Encrypted | Content |
|---|---|---|
| `addons` | yes | Installed addons, order, enabled flag, hidden catalogs, and custom Home row order. Manifest URLs often contain personal tokens. |
| `secrets` | yes | Debrid API keys, media servers (with passwords and tokens), TMDB key, Trakt tokens, profile PIN hashes. |
| `collections` | no | Account-wide ordered collection sets, folders, pin state, and source IDs. Shared by all profiles and hardware classes. |
| `settings` | no | Shared entries of `AppSettings` across all devices (excludes `profiles`, `activeProfileId`, `hiddenCatalogKeys`, `homeRowOrder`, and the per-device-class keys in `settings_tv` / `settings_phone`). `hiddenCatalogKeys` and `homeRowOrder` travel in `addons`. |
| `settings_tv` | no | Per-device-class settings shared across Android TV devices only (`navigationStyle`, `sidebarAutoHide`, `cardSize`, `fontScale`, `bufferProfile`, `playerEngine`, `preferredExternalPlayerPackage`, `appIcon`, `uiModeOverride`, `screenScalePercent`, `matchFrameRate`, `amoledPureBlack`, `amoledModeVersion`, `preferredQuality`). Read and written only by TV hardware. |
| `settings_phone` | no | Same keys and schema as `settings_tv`, shared across phones/tablets only. Read and written only by non-TV hardware so a phone never overwrites a TV's layout. |
| `profiles` | no | Profile ids, names, avatar colours (no PINs). `activeProfileId` stays local per device. |
| `favorites` | no | Library/favorites list, with deletions kept as tombstones. |
| `plugins` | yes | Per-repository consent, enabled state, order and removals. |
| `progress` | yes | Watch progress / Continue Watching. Encrypted because it reveals viewing history; `lastStreamUrl` is never synced (it may contain tokens). |
| `device_<id>` | no | One row per device: name, model, app version, last seen. `<id>` is 12 random lowercase letters, generated once per install. |

### Plugins

The encrypted version-1 payload contains a `repositories` array. Each entry is keyed by
`repoId`, with `manifestUrl`, `enabled` (default true), `order` (default 0), `updatedAt`
(Unix milliseconds), optional `acceptedAt` (Unix milliseconds), and `plugins` (default empty).
Each nested choice contains `pluginId`, `enabled`, and `order`. A deletion contains only
`repoId`, `updatedAt`, and `deleted: true` and is retained for 60 days. The newest whole
repository wins. On equal timestamps a deletion wins, then canonical record text breaks ties.

Devices queue incoming installs durably and validate the manifest locally. A missing disclosure
timestamp requires confirmation in Plugins settings, including for repositories migrated from
Room v6. Accepted installs retry on subsequent syncs. Script bytes, URLs from manifests, hashes,
failure counters and circuit-breaker state remain local. Debug loopback repositories are excluded.
The master `pluginsEnabled` preference belongs to `settings_tv` or `settings_phone`.
Sign-out and account deletion release the sandbox and clear installed repositories, cached scripts
and pending restores through the normal account cleanup.

### `addons`
```json
{
  "formatVersion": 1,
  "addons": [
    { "manifestUrl": "https://…/manifest.json", "name": "…", "enabled": true, "order": 0 }
  ],
  "hiddenCatalogKeys": ["<addonId>_<type>_<catalogId>"],
  "homeRowOrder": ["<addonId>_<type>_<catalogId>", "tmdb_trending_movies", "server_<serverId>_latest"]
}
```
`manifestJson` isn't synced: each device fetches the manifest itself. `homeRowOrder` is an optional ordered array of Home row keys (addon catalog keys, `tmdb_*`, and `server_<serverId>_<library>`); empty means default order, unknown or missing keys are skipped, and older snapshots that omit it keep the device's local order.

### `secrets`
```json
{
  "formatVersion": 1,
  "debrid": { "TORBOX": "…", "REAL_DEBRID": "…", "ALL_DEBRID": "…", "PREMIUMIZE": "…" },
  "servers": [
    { "id": "…", "name": "…", "type": "JELLYFIN", "baseUrl": "http://…", "username": "…", "userId": "…", "password": "…", "token": "…", "enabled": true }
  ],
  "tmdb": { "apiKey": "…", "language": "ar-SA" },
  "trakt": { "clientId": "…", "clientSecret": "…", "accessToken": "…", "refreshToken": "…", "username": "…" },
  "profilePins": { "<profileId>": "<PinHasher output>" }
}
```

### `settings`
```json
{ "formatVersion": 1, "values": { "theme": "GLOSSY_BLACK", "language": "ARABIC", "subtitleLanguage": "ARABIC", "...": "..." } }
```
Enum values use their Kotlin `name`. Unknown keys are ignored and unknown enum values fall back to the current/default value, so older apps survive newer websites or newer app releases.

### `settings_tv` and `settings_phone`
```json
{
  "formatVersion": 1,
  "values": {
    "navigationStyle": "SIDEBAR_LEFT",
    "sidebarAutoHide": true,
    "cardSize": "STANDARD",
    "fontScale": "STANDARD",
    "bufferProfile": "BALANCED",
    "playerEngine": "MEDIA3_EXOPLAYER",
    "preferredExternalPlayerPackage": "",
    "appIcon": "SLATE_BLUE",
    "uiModeOverride": "AUTO",
    "screenScalePercent": 100,
    "matchFrameRate": true,
    "amoledPureBlack": false,
    "amoledModeVersion": 1
  }
}
```
Device-class routing uses Android hardware TV detection (`UiModeManager.currentModeType == UI_MODE_TYPE_TELEVISION` or `Configuration.UI_MODE_TYPE_TELEVISION`, independent of `uiModeOverride`):
- Android TV devices read and write only `settings_tv` and never read or write `settings_phone`.
- Phones and tablets read and write only `settings_phone` and never read or write `settings_tv`.
- `sidebarAutoHide` defaults to on for TV hardware and off for phones and tablets. Older snapshots that omit it preserve the local value.
- AMOLED defaults to off. The first local load clears the old flag once. Only device-class snapshots explicitly stamped with `amoledModeVersion: 1` may change `amoledPureBlack`. Old shared settings, unstamped snapshots and portable codes cannot enable AMOLED.
- The shared `theme` key now selects a crystal palette. Legacy theme and `accentColor` keys are accepted and folded into the closest palette. Explicit profile background keys are preserved during migration and sync. An absent key uses the current theme's crystal.
- `matchFrameRate` defaults to on for TV hardware and off for phones. Older snapshots that omit it preserve the local value.
- Unknown keys in `values` are ignored and unknown enum values keep the device's current value. `screenScalePercent` (`75`–`100`, default `100`) scales root `LocalDensity` edge-to-edge so more posters and rows fit on screen without black borders. `activeProfileId` is never synced so each device still asks "Who's watching?".

### `collections`

The section is an ordered snapshot with `version: 1` and a `collections` array. Each collection has an ID, name, pin flag, and ordered folders. A folder has an ID, title, source kind and source ID, and optionally discover filters, media type, sort and artwork. Source IDs are numeric metadata IDs or a catalog visibility key. Artwork is limited to public metadata image URLs. No access tokens, API keys, server URLs, or manifest URLs are stored. The same JSON serves as the portable collection set.

Collection sets are shared across the account so a user can arrange the same folders on TV and phone. On first link, incoming collections take precedence by ID and locally unique collections are appended. Subsequent updates follow the section revision, including deletions. The existing Home order setting can contain `collection_<id>` keys for pinned rows.

### `profiles`
```json
{ "formatVersion": 1, "profiles": [ { "id": "main", "name": "…", "avatarColorHex": 4282339954, "avatarKey": "astronaut", "avatarUrl": null, "backgroundKey": "aurora", "backgroundUrl": null } ] }
```
`avatarKey` is one of the built-in picture keys in `ui/components/ProfileAvatars.kt` (`fox`, `astronaut`, `person_nora`, …) or `null` for a serif Monogram tinted by `avatarColorHex`. Legacy keys (`paw`, `rocket`, `gamer`, …) map transparently to their closest built-in picture; unknown keys fall back to Monogram. `avatarUrl` is an optional `https://` custom avatar image URL (non-HTTPS values are ignored; load failures fall back to Monogram; older releases ignore the field). `backgroundKey` is one of the built-in light-painting background keys in `ui/components/ProfileBackgrounds.kt` (`midnight`, `ember`, `aurora`, `orchid`, `tide`, `dune`, `nebula`, `monsoon`, `obsidian`) or one of the six `crystal_*` keys (`crystal_ruby`, `crystal_amethyst`, `crystal_aurora`, `crystal_amber`, `crystal_emerald`, `crystal_rosegold`; retired `crystal_onyx`/`crystal_slate`/`crystal_silver`/`crystal_sapphire` keys map transparently on read). A null key uses the selected theme’s crystal; unknown keys fall back to `midnight`. `backgroundUrl` is an optional `https://` custom background image URL (non-HTTPS values are ignored; dimmed for readability and falls back to `backgroundKey` on error; older releases ignore the field). PIN hashes travel only in the encrypted `secrets` section.

### `favorites` and `progress`
```json
{ "formatVersion": 1, "items": [ { "profileId": "main", "contentId": "tt…", "title": "…", "mediaType": "movie", "posterUrl": "…", "updatedAt": 1763880000000, "deleted": false } ] }
```
Items are per profile: `(profileId, contentId)` is the key. `favorites` items also carry `backdropUrl`, `year`, `rating`, `origin` and `sourceId` (`updatedAt` is when it was added). `progress` items also carry `backdropUrl`, `positionMs`, `durationMs`, `episodeId` and `episodeLabel`. A deleted item is `{ "profileId", "contentId", "updatedAt": <deletion time>, "deleted": true }`; devices keep deletions for 60 days (table `sync_tombstones`, Room v3), then drop them.

### `device_<id>`
```json
{ "formatVersion": 1, "name": "Living room TV", "model": "Google TV Streamer", "platform": "android-tv", "appVersion": "1.8.0", "lastSeen": 1763880000000 }
```

## Sync rules

- **Pull** on sign-in, on app start, when returning to the foreground, and every 10 minutes while open. Only sections whose server `revision` is newer than the last one this device saw get downloaded.
- **Push** a section a few seconds after it changes locally (debounced; `progress` waits until it has been quiet for 30 s, since playback saves it every few seconds), using an optimistic check: `PATCH …?user_id=eq.<uid>&section=eq.<s>&revision=eq.<lastSeen>`. If no row was updated, someone else changed it first: pull, merge, push again. A section that doesn't exist yet is created with `POST` (a `409` means another device created it first: pull).
- Each device remembers, per section, the last revision it saw and a hash of its local data right after the last pull or push. It uploads only when that hash changes, so data that came from the server is never echoed back.
- **First link** (a device signs in to an account that already has data): `addons`, `profiles` and `secrets` are merged (server items first or winning, then items only this device had), `settings` and the device's own `settings_tv` / `settings_phone` section take the server copy. Afterwards it's last writer wins as below.
- **Profile picker after first sync**: if a freshly linked device starts with one local profile and the first sync pulls multiple profiles, the app opens "Who's watching?" once `profiles` (and any accompanying `secrets` PINs) have been applied, provided the picker has not already been shown during this launch.
- `secrets` only accepts real PIN hashes (`PinHasher` format) in `profilePins`; anything else is ignored. A profile missing from `profilePins` has no PIN.
- Android keeps a local-only HMAC-SHA256 fingerprint (key = encKey, message = UTF-8 `quern-local-sync-fingerprint-v1`) in the sync user's vault state. Session expiry preserves it. Full sign-out, account deletion and switching sync users remove it. It never travels on the wire or in logs.
- A changed or missing fingerprint, pending restore or key mismatch forces a read of every encrypted row (`addons`, `plugins`, `secrets`, `progress`) before private uploads. Settings, profiles, favorites, collections and device presence continue syncing independently.
- Decrypt readable rows first. Skip applying a revision already applied locally even when its hash is blank or dirty. This preserves first-link merges and local edits until they can upload. Reapply during a full restore and retry an incomplete addons pull.
- An unreadable row with an unknown timestamp or one at or after the session’s server `last_sign_in_at` blocks private writes. Only offer password entry. A proven same-user key change permits automatic recovery of older unreadable rows outside full restore if the local copy has data or the device synced exactly that revision. Empty defaults and tombstones alone cannot replace unseen revisions automatically.
- When automatic recovery is unavailable and all unreadable rows predate sign-in, the signed-in user may choose **Start fresh with this device**. Check other devices first. Cancel is the default. Confirmation permits even an empty local replacement, bound to this login and the displayed set of unreadable revisions. Re-read and apply readable changes before writing. A changed snapshot invalidates the confirmation. Each replacement uses revision compare-and-set. On conflict re-read the winner without reusing consent.
- A failed or interrupted pass keeps the previous checkpoint. Retry verifies completed writes and requires fresh confirmation for remaining manual replacements. Only after success, store the fingerprint and clear the restore marker together. The website never overwrites unreadable rows.
- **Merging:**
  - `favorites` and `progress`: per item, the newest `updatedAt` wins (deletions included).
  - `addons`, `settings`, `settings_tv`, `settings_phone`, `profiles`, `secrets`, and `collections`: the whole section, last writer wins. The website and the TV both edit these deliberately, so the newest edit is the intended one.
- Each device keeps its own `device_<id>` row up to date and never writes another device's row.
- **Sign-out** on Android asks for confirmation, then flushes pending changes across every section this device owns. If the server is unreachable, the credentials are stale, or a changed section conflicts, the user can cancel or confirm losing unsynced edits on this device. After confirmation and any save, Android clears its local account data, including the current device class's settings (including interface size), storage for all profiles, secrets, tombstones, and sync revisions and hashes. It keeps the installation's device ID. The next sign-in restores server sections without merging in the default placeholder profile. "Delete account" calls `rpc/quern_delete_my_account`, which removes the user and every row, then clears the same local data.

## Device linking (v2 — one-scan relay + LAN fallback)

Signing in on an Android TV without typing an email, password, or 6-digit code uses an ephemeral, end-to-end encrypted handshake between a signed-in phone and the TV. The primary transport is a short-lived Supabase relay table (`public.quern_device_links` in `sync/supabase_schema.sql`), so it works on any network including mobile data; local Wi-Fi NSD (`_quern-link._tcp`) and manual LAN address entry remain available as a same-Wi-Fi fallback using the same v2 one-tap crypto.

### Goals and security properties

- The password and derived credentials never travel in plaintext; the Supabase relay only ever sees AES-256-GCM ciphertext (`envelope`), which is cleared to `NULL` as soon as the TV fetches it once.
- A photo of the TV's QR code contains **nothing secret** (only `v=2`, random 128-bit `session_id`, ephemeral EC P-256 SPKI public key, and URL-encoded TV display name).
- Each device keeps its own Supabase session (own rotating refresh token): the phone sends `{ "v": 1, "email", "authSecret", "encKey" }` inside the encrypted envelope, and the TV calls Supabase `POST /auth/v1/token?grant_type=password` with `authSecret` to obtain its own independent session.
- On the phone, `authSecret` is stored alongside `encKey` in Android Keystore-backed `SecureVault` (AES-256-GCM) and cleared on sign-out.
- Single-use, 5-minute TTL, TV rate-limited to 1 active session at a time, and tokens, keys, envelopes, and session ids are never logged.

### Supabase relay table (`public.quern_device_links`)

| Column | Type | Notes |
|---|---|---|
| `session_id` | `text primary key` | Random 128-bit base64url (22 chars). |
| `tv_public_key` | `text not null` | Ephemeral EC P-256 X.509 SPKI base64url. |
| `tv_name` | `text not null` | Friendly TV name shown on the phone confirm sheet. |
| `created_at` | `timestamptz` | Default `now()`. |
| `expires_at` | `timestamptz` | Default `now() + interval '5 minutes'`. |
| `envelope` | `text null` | Sealed v2 JSON envelope; set once by the phone and wiped to `null` when consumed. |
| `approved_by` | `uuid null` | Set to `auth.uid()` on approval. |
| `consumed` | `boolean` | Default `false`; flipped to `true` once the TV polls and receives `envelope`. |

RLS and RPCs (no direct `SELECT`/`UPDATE`/`DELETE` grants for `anon` or `authenticated`, so nobody can list rows):
- `anon` may `INSERT` into `public.quern_device_links` (`Prefer: return=minimal`) only when `envelope is null`, `approved_by is null`, `consumed = false`, and `expires_at <= now() + interval '5 minutes'`.
- `quern_link_poll(p_session text)` (`SECURITY DEFINER`, `anon`): runs expired-row cleanup, checks exact `session_id`, returns `{ "status": "pending" | "expired" | "consumed" }` or `{ "status": "approved", "envelope": "..." }` once while atomically setting `consumed = true, envelope = null`.
- `quern_link_cancel(p_session text)` (`SECURITY DEFINER`, `anon`): deletes an unapproved, unconsumed row by exact `session_id` when the TV closes or refreshes the QR.
- `quern_link_approve(p_session text, p_envelope text)` (`SECURITY DEFINER`, `authenticated`): runs cleanup, locks the row by exact `session_id`, writes `envelope` + `approved_by = auth.uid()` once on a non-expired, unapproved row, and returns `'approved'`, `'already_used'`, or `'expired'`.
- `quern_link_status(p_session text)` (`SECURITY DEFINER`, `authenticated`): lets the approving user poll whether `consumed` flipped to `true` (`'pending'`, `'consumed'`, or `'expired'`).

### Handshake steps (v2)

1. **TV opens the QR** (while signed out on Home empty state or Settings → Accounts & Sync):
   - Generates an ephemeral EC P-256 key pair (`secp256r1`) and a 128-bit random `sessionId` (base64url, 22 chars).
   - Inserts the relay row into `public.quern_device_links` (5-minute TTL) and displays a high-contrast QR encoding:
     ```text
     quern://link?v=2&s=<sessionId>&pk=<tvPublicKeySpkiB64Url>&n=<urlEncodedDeviceName>
     ```
   - Also advertises `_quern-link._tcp` via Android NSD (`v=2`, `n`, `s`, `pk`) and exposes `GET /api/link/discover` as a same-Wi-Fi fallback.
   - Polls `rpc/quern_link_poll` every 2 s while visible on screen, stopping immediately on dispose or background (`ON_STOP`), and auto-refreshes every 5 minutes.
2. **Phone scans the QR (works on mobile data) or discovers the TV on Wi-Fi**:
   - Scanning `quern://link?v=2&...` with the phone camera or the in-app CameraX + ZXing scanner (`Settings → Accounts & Sync → Link a TV`) opens the one-tap confirm sheet: `"Sign in to <TV name>?"` + warning + `[Allow]` / `[Cancel]` (no 6-digit code to type).
   - If the phone is signed out, Quern navigates to the Account sign-in screen first and automatically returns to the confirm sheet once signed in.
   - Same-Wi-Fi NSD discovery and manual `http://<tv-ip>:8787` entry in `PhoneLinkTvDialog` feed the same one-tap confirm sheet.
3. **Phone encrypts and approves**:
   - Generates an ephemeral EC P-256 key pair, computes `sharedSecret = ECDH(phonePriv, tvPub)`, and derives a 32-byte AES-256-GCM key with HKDF-SHA256 (RFC 5869):
     - `salt = UTF-8("quern-link-v2:" + sessionId)`
     - `info = UTF-8("quern-link-aes256gcm-v2:" + tvPublicKeyB64 + ":" + phonePublicKeyB64)`
     - `aad  = UTF-8("quern-link-v2:" + sessionId + ":" + tvPublicKeyB64 + ":" + normalizedTvName)`
   - Encrypts `{ "v": 1, "email": "...", "authSecret": "...", "encKey": "<base64url 32 bytes>" }` with AES-256-GCM (random 12-byte IV, 128-bit tag) into the JSON envelope:
     ```json
     {
       "v": 2,
       "s": "<sessionId>",
       "pk": "<phonePublicKeySpkiB64Url>",
       "iv": "<base64url 12 bytes>",
       "ct": "<base64url ciphertext + 16-byte tag>"
     }
     ```
   - For relay QRs, calls `rpc/quern_link_approve(p_session, p_envelope)` and polls `rpc/quern_link_status(p_session)` for ~20 s until the TV consumes the envelope (`"TV signed in"`). For LAN fallback, POSTs the same v2 envelope directly to `POST http://<tv-ip>:8787/api/link/complete`.
4. **TV decrypts, signs in, and wipes**:
   - Opens the v2 envelope with its ephemeral private key, matching `sessionId`, `tvPublicKeyB64`, and `tvName` AAD, immediately wipes the ephemeral key pair and stops NSD/polling, calls Supabase password grant with `authSecret`, stores `encKey` and `authSecret` in `SecureVault`, shows `"Signed in"`, and triggers the initial account sync so Home fills automatically.

Reference: `app/src/main/java/com/quern/app/data/sync/DeviceLinkCrypto.kt`, `DeviceLinkClient.kt`, and `data/companion/TvWebCompanionServer.kt`. All primitives (`P-256` SPKI, `ECDH`, `HKDF-SHA256`, `AES-256-GCM`) map 1:1 to browser WebCrypto.
