# Quern Plugins — Architecture & Design (v1)

> **Status**: Design only (STEP C1) — no code or dependencies added yet. Awaiting owner approval on the JavaScript runtime choice before starting C2.
>
> **Client-only policy**: Quern is strictly client-only. It never bundles, hardcodes, suggests, or names any third-party plugin, repository, or media provider in code, UI, tests, or documentation. The only sample URL used in this document is `https://example.com/plugins.json`.

---

## 1. User Flow (TV & Phone)

### Entry Point
**Settings → Addons & Catalogs → Plugins** (a dedicated sub-page alongside Addons and Media Servers, matching the existing two-pane TV / stacked phone Settings architecture).

### Management Actions
1. **Add repository by URL**:
   - **TV**: Pressing **Add repository** opens a `QuernAlertDialog` with a single-line HTTPS URL field (`tvTextFieldFocusEscape()`, `ImeAction.Done`), **Cancel** and **Continue** buttons. Before saving, Quern fetches `https://example.com/plugins.json`, validates the v1 schema, and shows a **Security & Hosts Disclosure** dialog listing the repository name, plugin count, and every declared network host. **Cancel** is the initial focus.
   - **TV Phone Companion**: On TV hardware only (`isTvHardware(context)`), the Plugins sub-page also shows a **Add from Phone (QR)** pill backed by `TvWebCompanionServer` (`POST /api/plugins/add`), letting the user paste a repository URL from their phone browser over LAN. The TV still displays the local confirmation/disclosure dialog before enabling it.
   - **Phone / Tablet**: Inline URL field + Paste + **Add repository**, followed by the same disclosure sheet.
2. **List, Enable/Disable, Reorder, Update, Remove**:
   - Repositories appear as collapsible cards showing repository name, host-only URL (`example.com`), version, last-updated time, and action pills: **Update**, **Move Up / Down**, **Remove** (delete confirmation keeps **Cancel** as initial focus).
   - Under each repository, its plugins are listed with: plugin name, supported types badge (`Movies`, `Series`), declared host count, **Enable/Disable** full-row focusable toggle (`tvClickable`), **Move Up / Down** priority buttons, and an error/circuit-breaker badge if disabled after repeated failures.
   - A top-level **Enable plugins** master kill-switch sits at the top of the Plugins page (off by default until the user adds a repository, or toggleable anytime to disable all plugin execution immediately).

### TV Screen Mocks

#### A. Settings → Addons & Catalogs → Plugins (TV)
```text
+----------------------------------------------------------------------------------+
| [<-] Plugins                                            [Enable plugins: (ON) ]  |
| Run user-installed source plugins locally on this device                         |
+----------------------------------------------------------------------------------+
| [ + Add repository ]   [ Add from Phone (QR) ]   [ Update all ]                  |
+----------------------------------------------------------------------------------+
| Repository: Example Repo (v1.2.0) · example.com                                  |
| [ Update ]  [ Up ]  [ Down ]  [ Remove ]                                         |
|                                                                                  |
|   * Example Movie Plugin (v1.0.0) · Movies · 1 host       [Up] [Down] [ (ON)  ]  |
|   * Example Series Plugin (v1.1.0) · Movies, Series · 2 hosts         [ (OFF) ]  |
+----------------------------------------------------------------------------------+
```

#### B. Pre-Enable Disclosure Dialog (TV)
```text
+----------------------------------------------------------------------+
| Add third-party plugin repository?                                   |
|                                                                      |
| Example Repo (example.com) — 2 plugins                               |
|                                                                      |
| Declared hosts these plugins may contact:                            |
|   • api.example.com                                                  |
|   • cdn.example.com                                                  |
|                                                                      |
| Third-party scripts run locally in a restricted sandbox. They have   |
| no access to your account, Debrid keys, or device files, but the     |
| hosts above will see your device IP address. Quern does not verify   |
| or endorse third-party repositories.                                 |
|                                                                      |
|                                       [ (Cancel) ]  [ Add & Enable ] |
+----------------------------------------------------------------------+
```
*(Initial DPAD focus is on **Cancel**.)*

#### C. Details → Sources (TV)
```text
+----------------------------------------------------------------------------------+
| [ All ] [ Addon A ] [ Plugin: Example Movie ] [ 4K ] [ 1080p ]                   |
| Active sources · 14 streams                                                      |
|                                                                                  |
| +------------------------------------------------------------------------------+ |
| | [1080p] Example Stream Title                                       [Plugin]  | |
| | 2.1 GB · Example Movie Plugin · Direct HTTPS                                 | |
| +------------------------------------------------------------------------------+ |
| +------------------------------------------------------------------------------+ |
| | [4K] Addon Stream Title                                            [Addon]   | |
| | 8.4 GB · Addon A · Cached                                                    | |
| +------------------------------------------------------------------------------+ |
+----------------------------------------------------------------------------------+
```

### Integration with Details, Ranking & Source Memory
- **`SourceOrigin.PLUGIN`**: Add a new `PLUGIN("Plugin")` enum value to `SourceOrigin` (`MediaModels.kt`). Each plugin stream maps to `StreamSource` with:
  - `origin = SourceOrigin.PLUGIN`
  - `providerName = plugin.name`
  - `addonId = "plugin:${repo.id}:${plugin.id}"` (stable internal key, never shown raw)
  - `url`, `headers`, `qualityBadges`, `sizeBytes`, `subtitles` populated from validated plugin output.
- **Details filter chips**: Plugin sources appear alongside Stremio addon and media server streams under **All**, with their own provider chip (`plugin.name`) and existing quality chips (`4K`, `1080p`, etc.).
- **Source ranking & `SourceMemory` (`QuernRepository.kt`)**:
  - Works out of the box with zero schema changes to `source_memory`: `recordPlaybackSourceResult` already hashes `source.addonId` with SHA-256 (`hashSourceMemoryId("plugin:${repo.id}:${plugin.id}")`) and stores only `(titleId, hashedAddonId, quality, service="", successes, failures, lastResultAt)` — never URLs, headers, or credentials.
  - On Details, plugin sources participate in the exact same `rankSources()` score (remembered success/failure ratio + preferred quality + direct playability), with repository/plugin priority acting as tie-breaker.
  - Media3 playback failover (up to 3 early-failure retries) and manual **Switch Source** treat plugin streams identically to direct-URL addon streams, passing validated `headers` through OkHttp.

---

## 2. Repository & Plugin Format (v1)

### Repository Manifest JSON (`https://example.com/plugins.json`)
```json
{
  "formatVersion": 1,
  "id": "com.example.repo",
  "name": "Example Repository",
  "version": "1.2.0",
  "description": "User-installed sample repository",
  "plugins": [
    {
      "id": "example_movies",
      "name": "Example Movie Plugin",
      "version": "1.0.0",
      "scriptUrl": "https://example.com/plugins/example_movies.js",
      "sha256": "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
      "types": ["movie", "series"],
      "hosts": ["api.example.com", "cdn.example.com"]
    }
  ]
}
```

#### Manifest Validation Rules
- `formatVersion` must equal `1` (unsupported versions are rejected with a clear message).
- Repository URL and every `scriptUrl` must be `https://` with a public host (no `http://`, `file://`, or LAN/loopback IPs).
- `id` and `plugin.id`: `^[a-z0-9._-]{2,64}$`.
- `types`: non-empty subset of `["movie", "series"]`.
- `hosts`: non-empty list of valid public hostnames (max 10 per plugin; wildcards `*` forbidden; exact hostname match only).
- `sha256`: optional hex SHA-256 of the UTF-8 script bytes; if present, Quern verifies it before caching or running the script.
- Caps: max 50 plugins per repository, max 256 KB per manifest JSON, max 512 KB per plugin JS file.

### Plugin Entry Point Contract (v1)
Each plugin script is a self-contained ES module / IIFE defining a global `getStreams(request)` async function (or exporting `getStreams` via `globalThis.quernPlugin = { version: 1, getStreams }`):

#### Input (`request`)
```json
{
  "contractVersion": 1,
  "type": "series",
  "tmdbId": 1396,
  "imdbId": "tt0903747",
  "title": "Example Title",
  "year": 2008,
  "season": 1,
  "episode": 1
}
```
*(For `type: "movie"`, `season` and `episode` are `null`.)*

#### Output (resolved `Promise` value)
```json
{
  "streams": [
    {
      "title": "1080p Direct",
      "url": "https://cdn.example.com/video/example.m3u8",
      "headers": {
        "Referer": "https://example.com/",
        "User-Agent": "Quern/1.0"
      },
      "quality": "1080p",
      "sizeBytes": 2254857830,
      "subtitles": [
        {
          "url": "https://cdn.example.com/subs/en.vtt",
          "language": "en",
          "label": "English"
        }
      ]
    }
  ]
}
```

#### Output Sanitization
- Max 30 streams per plugin invocation; excess entries are dropped.
- Every stream `url` and subtitle `url` must be `https://` (or `http://` only for public non-LAN hosts if playback requires it; private/LAN IPs and `file://`/`content://`/`javascript:` are strictly rejected).
- `headers`: max 8 headers per stream, allowlisted keys only (`User-Agent`, `Referer`, `Origin`, `Accept`, `Accept-Language`, `Range`), values stripped of CR/LF and capped at 512 chars.
- `quality`: normalized to Quern's badge vocabulary (`4K`, `1080p`, `720p`, `480p`, or omitted).
- `sizeBytes`: ignored if negative or > 500 GB.

---

## 3. JavaScript Runtime Options & Recommendation

Quern targets `minSdk = 24`, `compileSdk = 35`, ships a single universal release APK on GitHub (~14.0 MB today), and runs on both Android phones and Android TV devices (including the Google TV Streamer on Android 14 as well as older/budget AOSP TV boxes).

| Criterion | 1. `androidx.javascriptengine` (`JavaScriptSandbox`) | 2. Embedded QuickJS (`quickjs-kt` / QuickJS-NG) | 3. Mozilla Rhino (`org.mozilla:rhino`) |
|---|---|---|---|
| **Licence** | Apache 2.0 (free/OSS) | Apache 2.0 (wrapper) + MIT (QuickJS) (free/OSS) | MPL 2.0 (weak copyleft, free/OSS) |
| **APK size impact** | **~50–100 KB** (thin AIDL client; uses system WebView V8) | **~1.5–2.5 MB** (`arm64-v8a` + `armeabi-v7a` `.so`; ~3–4 MB if `x86` included) | **~1.5–2.5 MB** (pure DEX, no native `.so`) |
| **Memory (PSS)** | ~0–2 MB in Quern's process (~25–45 MB in separate WebView isolated process while active) | **~2–6 MB** in-process while active; freed immediately on close | ~10–25 MB on ART heap (GC pressure during parsing/execution) |
| **Startup time on TV** | ~150–350 ms cold sandbox process spawn; ~10–20 ms per isolate | **~3–10 ms** cold engine creation | ~80–200 ms context init; slower interpreted execution |
| **JS standard support** | Full V8 ES2024+ (`async/await`, `Promise`, modern RegExp) | Full ES2023+ (`async/await`, `Promise`, modules) | ES6 partial; `async/await` & modern syntax edge-case gaps |
| **Isolation** | **Strongest**: OS-level `isolatedProcess` (V8 crash/OOM cannot crash Quern); supports `maxHeapSizeBytes` | **Capability sandbox (in-process)**: zero OS/file/Java reflection globals; strict `memoryLimit` + interrupt timeout (native crash would affect hosting process unless placed in a `:plugin` service) | **Weakest**: in-process on ART with Java reflection bridge (`ClassShutter` misconfiguration risks Java access) |
| **`minSdk 24` & TV availability** | **Requires API 26+** AND system WebView ≥ 105 (≥ 119 for `MessagePort` async `fetch`). Fails on API 24–25 and stripped AOSP TV boxes (`JavaScriptSandbox.isSupported() == false`) | **100% coverage on API 24+** across all phones & TVs; zero dependency on system WebView | Works on API 24+ (interpreted mode only; official tests target API 26+) |
| **Async `fetch` bridge** | Indirect (requires `MessagePort` + JSON-RPC shim between Kotlin and isolated V8) | Direct idiomatic Kotlin coroutine `asyncFunction("quernFetch") { ... }` backed by OkHttp | Requires custom Promise/event-loop glue on background threads |
| **Maintenance status** | Active (Google AndroidX / Chromium team) | Active (`dokar3/quickjs-kt` + QuickJS-NG community fork) | Active (Mozilla community, focused mainly on server JVM) |

### Recommendation

**Approved by owner (Option 1 — Isolated `:plugin` QuickJS Process)**:
- **Runtime**: `io.github.dokar3:quickjs-kt:1.0.0-alpha13` (Apache 2.0 + MIT), pinned to exact version `1.0.0-alpha13` behind an internal `PluginJsRuntime` interface.
  - *Why `1.0.0-alpha13` in `:plugin`*: newer `quickjs-kt` releases (`1.0.7`–`1.1.0`) require `minCompileSdk = 36`/`37` and Kotlin `2.4.x`, and no other free/OSS QuickJS or QuickJS-NG binding on Maven Central exposes both `JS_SetInterruptHandler` and plain-JS host function binding on AGP `8.7.3` / Kotlin `2.1.0` / `compileSdk = 35`.
- **Process isolation & timeout kill**: runs inside `PluginSandboxService` (`android:process=":plugin"`, `android:isolatedProcess="true"`, `android:exported="false"`, `android:stopWithTask="true"`). `QuernApplication.onCreate()` exits immediately in `:plugin` using an API 24+ safe check (isolated UID range `90000..99999` + `/proc/self/cmdline` containing `:plugin`, avoiding API 28+ `Process.isIsolated()`/`Application.getProcessName()`), and no `ContentProvider`, `WorkManager`, or `androidx.startup` initializer runs in `:plugin`.
- **IPC**: Android Binder AIDL (`IPluginSandboxService`, `IPluginHostCallback`, `IPluginResultCallback`). `quernFetch` executes exclusively in the **main process** (so `:plugin` has zero network or storage permissions), streaming responses ≤ 2 MB over a `ParcelFileDescriptor` pipe to avoid Binder's 1 MB transaction buffer limit.
- **6 s kill switch & recovery**: on a 6 s timeout (e.g. `while(true){}`) or native crash, the main process cancels in-flight OkHttp calls, invokes `terminateProcess()` (`Process.killProcess(Process.myPid())` on a Binder thread) + `unbindService()`, catches `DeathRecipient`, records the failure for the 3-strike circuit breaker, and spawns a fresh `:plugin` process on the next invocation.
- **Packaging constraints (C2.2)**: ship only `arm64-v8a` and `armeabi-v7a` native libraries for `quickjs-kt` (exclude `lib/x86/libquickjs*.so` and `lib/x86_64/libquickjs*.so`) and report the exact release APK size change.

**Why QuickJS fits Quern best:**
1. **Works on every Quern device (`minSdk 24+`)**: No WebView version roulette on budget or AOSP Android TV boxes, and no API 24–25 exclusion.
2. **Matches Quern's performance & memory budget**: ~5 ms startup, ~3–6 MB transient RAM (closed right after Details finishes resolving sources), zero ART GC spikes, and zero risk of pushing `measure.ps1` past +10 MB PSS.
3. **Clean async `fetch` bridge & deterministic kill switch**: Coroutine-native `quernFetch` maps straight onto Quern's existing OkHttp client with host allowlisting, and QuickJS's native interrupt handler terminates infinite loops reliably at the exact timeout.
4. **Future-proof isolation path**: Putting it behind `PluginJsRuntime` lets us optionally move QuickJS into a dedicated `:plugin` service process in a later hardening step without changing the plugin contract.

**Alternative for owner consideration: Option 1 — `androidx.javascriptengine` only**
- Choose this instead if **minimum APK size (~80 KB vs ~2 MB)** and **OS-level `isolatedProcess` crash isolation** outweigh device coverage — accepting that devices on Android 7.x (API 24–25) or TVs without WebView ≥ 119 will show *"Plugins require Android 8+ with an up-to-date Android System WebView"* and disable the Plugins feature gracefully.

**Not recommended: Option 3 — Mozilla Rhino** (slower interpreted execution on ART, higher heap/GC impact, weaker reflection-based isolation, and incomplete modern `async/await` support).

---

## 4. Security Model

### Zero-Privilege Sandbox
- Plugins run in a fresh JS context per invocation with **no** `fs`, `process`, `require`, `XMLHttpRequest`, `WebSocket`, `localStorage`, or Java/Android bindings.
- Plugins have **zero access** to Room databases, `SharedPreferences`, `SecureVault`, Debrid API keys, media server credentials, or Quern account tokens.
- Only two globals are injected:
  1. `quernFetch(url, options)` — host-restricted HTTPS bridge.
  2. `quernLog(level, message)` — rate-limited debug logger (stripped of URLs/tokens in release logs).

### Host-Restricted `quernFetch` Bridge
- Uses a dedicated OkHttp `Call.Factory` (separate from authenticated Debrid/server/Supabase clients, **no** shared cookie jar, **no** Quern auth interceptors).
- **Strict host allowlist**: `url.host` (lowercased, IDN-normalized) must exactly match one of the plugin's declared `hosts` in the repository manifest.
- **SSRF / LAN block**: Before every connection (via custom OkHttp `Dns` check), resolved IPv4/IPv6 addresses are rejected if loopback (`127.0.0.0/8`, `::1`), private (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`, `fc00::/7`), link-local (`169.254.0.0/16`, `fe80::/10`), or unspecified (`0.0.0.0`, `::`).
- **Redirect enforcement**: `followRedirects(false)` in OkHttp; Quern handles up to 3 redirects manually, re-validating `https://`, declared `hosts`, and non-LAN DNS on **every hop**.
- **Resource caps**:
  - Per-request timeout: **5 s** (connect + read).
  - Response body cap: **2 MB** (streaming byte counter aborts immediately if exceeded).
  - Max `quernFetch` calls per `getStreams` invocation: **6**.
  - Allowed methods: `GET`, `POST` (request body capped at 64 KB).

### Execution Limits & Kill Switch
- **Per-plugin wall-clock timeout**: **6 s** (cancels in-flight OkHttp calls and triggers runtime interrupt/close).
- **Per-plugin JS heap limit**: **16 MB**.
- **Master kill switch**: `AppSettings.pluginsEnabled` toggle at the top of Settings → Addons & Catalogs → Plugins immediately disables all plugin execution without deleting repositories.
- **Automatic circuit breaker**: If a plugin times out or throws 3 consecutive times, Quern marks it `autoDisabled = true` with a visible status badge in Settings until the user re-enables or updates it.

### User Disclosure Before Enabling
- Adding or updating a repository whose declared `hosts` expand shows the pre-enable disclosure dialog (Section 1B) listing:
  - Repository name & host,
  - Full list of declared `hosts`,
  - Clear statement that third-party scripts run locally, cannot read account/Debrid/device secrets, that declared hosts see the device IP, and that Quern does not verify or endorse third-party repositories.
- **Cancel** is always the initial focus.

---

## 5. Storage & Account Sync

### Room Database (Schema v5 → v6)
Per `CLAUDE.md`, Room never uses `fallbackToDestructiveMigration`. C2 bumps `QuernDatabase` to **version 6** with `MIGRATION_5_6` creating two tables:

1. **`plugin_repositories`**:
   - `id` (`TEXT PRIMARY KEY` — manifest `id`)
   - `manifestUrl` (`TEXT NOT NULL UNIQUE`)
   - `name` (`TEXT NOT NULL`)
   - `version` (`TEXT NOT NULL`)
   - `enabled` (`INTEGER NOT NULL DEFAULT 1`)
   - `priority` (`INTEGER NOT NULL DEFAULT 0`)
   - `lastUpdatedAt` (`INTEGER NOT NULL`)
   - `manifestEtag` (`TEXT`)
2. **`installed_plugins`**:
   - `repoId` (`TEXT NOT NULL`)
   - `pluginId` (`TEXT NOT NULL`)
   - `name` (`TEXT NOT NULL`)
   - `version` (`TEXT NOT NULL`)
   - `scriptUrl` (`TEXT NOT NULL`)
   - `scriptSha256` (`TEXT`)
   - `typesJson` (`TEXT NOT NULL` — `["movie","series"]`)
   - `hostsJson` (`TEXT NOT NULL` — `["api.example.com"]`)
   - `cachedScript` (`TEXT` — local-only cached JS source; **never synced**)
   - `enabled` (`INTEGER NOT NULL DEFAULT 1`)
   - `autoDisabled` (`INTEGER NOT NULL DEFAULT 0`)
   - `consecutiveFailures` (`INTEGER NOT NULL DEFAULT 0`)
   - `priority` (`INTEGER NOT NULL DEFAULT 0`)
   - `PRIMARY KEY(repoId, pluginId)`

### Account Sync (`plugins` section)
- Add a new `plugins` section to `quern_sync_sections` (`docs/account-sync-format.md`) with **`encrypted = true`** (encrypted with `encKey` via AES-256-GCM, for the same reason as `addons`: repository URLs may contain personal tokens).
- **Payload (`formatVersion: 1`)**:
  ```json
  {
    "formatVersion": 1,
    "repositories": [
      {
        "manifestUrl": "https://example.com/plugins.json",
        "name": "Example Repository",
        "enabled": true,
        "order": 0
      }
    ],
    "pluginStates": [
      {
        "manifestUrl": "https://example.com/plugins.json",
        "pluginId": "example_movies",
        "enabled": true,
        "order": 0
      }
    ]
  }
  ```
- **Plugin JavaScript code is NEVER synced.** When another device pulls `plugins`, it records the repository URLs and enabled/order state, and fetches/validates manifests and scripts directly on-device on first use (or on manual refresh).
- **Backward compatibility**: Older app versions ignore unknown sync sections automatically; `QUERN1:` portable sync codes remain unchanged.
- **Sign-out / Delete account**: Clears `plugin_repositories` and `installed_plugins` along with all other account tables.

---

## 6. Performance Budget

- **Zero work at app start**:
  - Cold start does **not** load the JS runtime, does **not** read `cachedScript`, and does **not** refresh plugin repositories.
  - Home, Search, and Library never invoke plugins.
- **Lazy load on Details only**:
  - The JS runtime is initialized lazily only when the user opens a title's Details page (or selects an episode) **and** `pluginsEnabled == true` **and** at least one enabled plugin supports that `MediaType`.
  - After Details closes (or after 30 s idle), the runtime instance is closed so its native/isolate memory is returned to the OS immediately.
- **Parallel execution with strict bounds**:
  - Enabled plugins run in parallel with Stremio addons and media servers on `Dispatchers.IO` (capped at max 3 concurrent plugin evaluations).
  - Overall plugin phase timeout: **8 s** (per-plugin timeout **6 s**). Addon streams appear immediately as they arrive; plugin results stream in without delaying addon results or blocking the UI thread.
- **`.\tools\measure.ps1` acceptance budget** (current baseline: **4.8% janky**, **115.1 MB TOTAL PSS**, cold start **~570–600 ms**):
  - Cold start: **no regression** (0 ms added at launch).
  - Janky frames on Home: within **+1.0 percentage point** (≤ 5.8%).
  - TOTAL PSS on Home: within **+10 MB** (≤ 125 MB).

---

## 7. C2 Implementation Plan (Small, Buildable, TV-Testable Steps)

Each step ends with `./gradlew assembleDebug assembleRelease`, unit tests for new logic, and focused TV verification.

- **Step C2.1 — Room v6 schema, models & manifest parser (no JS runtime yet)**
  - Add `SourceOrigin.PLUGIN`, `PluginRepository` / `InstalledPlugin` domain models, `QuernDatabase` v5 → v6 (`MIGRATION_5_6`), DAOs, strict v1 manifest validator (`https://`, host validation, size caps, SHA-256 verification), and unit tests.
- **Step C2.2 — Host-restricted `quernFetch` bridge & `PluginJsRuntime` abstraction**
  - **Mandatory first gate**: pin an exact `quickjs-kt` version (shipping only `arm64-v8a` and `armeabi-v7a` native libraries) and prove with a unit test that a plugin running `while(true){}` is stopped at the 6 s limit and the app stays responsive. If `quickjs-kt` cannot interrupt a running script, stop and report before building further (fallbacks: a QuickJS-NG binding exposing an interrupt handler, or running plugins in a separate `:plugin` process — do not pick one without owner approval).
  - Implement `PluginJsRuntime`, `quernFetch` (host allowlist, non-LAN DNS guard, manual redirect re-validation, 5 s timeout, 2 MB body cap, 6-call cap), 6 s execution timeout, 16 MB heap limit, output sanitizer, and deterministic unit tests (including SSRF, infinite-loop timeout, and invalid-output rejection). Report the release APK size change.
- **Step C2.3 — Settings → Addons & Catalogs → Plugins UI (TV & Phone) + Companion QR**
  - Build the Plugins sub-page (master kill switch, Add repository URL dialog with `tvTextFieldFocusEscape()`, pre-enable disclosure dialog with **Cancel** initial focus, repository/plugin list with enable/disable, reorder, update, remove, circuit-breaker status) and add the TV-only `TvWebCompanionServer` endpoint.
  - TV verify: full DPAD flow with a local test server serving `https://example.com/plugins.json`-shaped fixtures (no real providers).
- **Step C2.4 — Details integration, parallel fetching, ranking & `SourceMemory`**
  - Wire lazy plugin execution into `QuernRepository` / `QuernViewModel` in parallel with addons (8 s overall cap, runtime closed after Details exit), surface `SourceOrigin.PLUGIN` chips in `DetailScreen`, and verify `SourceMemory` + playback header passthrough + failover.
  - TV verify: Details streams list, playback, source memory ranking, and runtime memory release on leaving Details.
- **Step C2.5 — Account sync (`plugins` encrypted section) & sign-out cleanup**
  - Add encrypted `plugins` section to `QuernSyncEngine` and `docs/account-sync-format.md` (URLs + enabled/order only, never script code), wire sign-out/delete cleanup, and add sync round-trip unit tests.
- **Step C2.6 — Performance, security & regression gate**
  - Run full unit test suite, `assembleDebug`, `assembleRelease`, install release on TV with `speed-profile`, run `.\tools\measure.ps1`, and confirm within +1 pt janky and +10 MB PSS with zero regressions.
