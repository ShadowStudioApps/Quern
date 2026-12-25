package com.quern.app.data.companion

import com.quern.app.data.servers.ServerUrlSanitizer
import com.quern.app.domain.model.AppLanguage
import com.quern.app.domain.model.AppSettings
import com.quern.app.domain.model.AppThemePreset
import com.quern.app.domain.model.AudioLanguage
import com.quern.app.domain.model.DebridAccountStatus
import com.quern.app.domain.model.DebridServiceType
import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.MediaServerConfig
import com.quern.app.domain.model.NavigationStyle
import com.quern.app.domain.model.PlayerEngine
import com.quern.app.domain.model.SubtitleLanguage
import com.quern.app.domain.model.TmdbConfig
import java.util.Locale

/** Everything the dashboard shows, gathered first so the page can be rendered and tested on its own. */
internal data class CompanionDashboardData(
    val settings: AppSettings,
    val installedAddons: List<InstalledAddon> = emptyList(),
    val debridStatuses: Map<DebridServiceType, DebridAccountStatus> = emptyMap(),
    val servers: List<MediaServerConfig> = emptyList(),
    val favoritesCount: Int = 0,
    val progressCount: Int = 0,
    val tmdb: TmdbConfig = TmdbConfig(),
    val lastImport: String = "",
    val isSignedIn: Boolean = false,
    val email: String = "",
    val diagnosticReport: String = ""
)

/** [syncCode] is non-null only for the page that follows an approval on the TV. */
internal fun renderCompanionDashboard(
    data: CompanionDashboardData,
    session: CompanionSession,
    statusMsg: String,
    initialTab: String,
    syncCode: String?
): String {
    val pairField = """<input type="hidden" name="session_token" value="${session.formToken}"/>"""
    val settings = data.settings
    val installedAddons = data.installedAddons
    val debridStatuses = data.debridStatuses
    val connectedDebrid = debridStatuses.values.count { it.isConnected }
    val servers = data.servers
    val tmdb = data.tmdb
        val activeProfile = settings.activeProfile
        val activeAvatarColor = String.format(Locale.US, "#%06X", activeProfile.avatarColorHex and 0xFFFFFF)

        val profilesOverviewHtml = settings.profiles.mapIndexed { idx, p ->
            val hex = String.format(Locale.US, "#%06X", p.avatarColorHex and 0xFFFFFF)
            val isAct = p.id == settings.activeProfileId
            val lockIcon = if (p.isLocked) " 🔒" else ""
            """<div class="profile-card">
                <div class="avatar" style="background:$hex">${escapeHtml(p.name.take(2).uppercase())}</div>
                <div>
                  <div class="p-name">${escapeHtml(p.name)}$lockIcon</div>
                  <div class="p-sub">${if (isAct) "Primary — Active" else "Profile ${idx + 1}"}</div>
                </div>
              </div>"""
        }.joinToString("")

        val profilesManageHtml = settings.profiles.joinToString("") { p ->
            val hex = String.format(Locale.US, "#%06X", p.avatarColorHex and 0xFFFFFF)
            val isAct = p.id == settings.activeProfileId
            """<div class="list-row">
                <div style="display:flex;align-items:center;gap:12px">
                  <div class="avatar" style="background:$hex">${escapeHtml(p.name.take(2).uppercase())}</div>
                  <div>
                    <div class="p-name">${escapeHtml(p.name)} ${if (p.isLocked) "<span class='badge'>PIN Locked</span>" else ""}</div>
                    <div class="p-sub">${if (isAct) "Currently active on TV" else if (p.isLocked) "Select it on the TV and enter its PIN" else "Click switch to activate"}</div>
                  </div>
                </div>
                <form method="POST" action="/profile-switch" style="margin:0">
                  $pairField
                  <input type="hidden" name="tab" value="profiles"/>
                  <input type="hidden" name="id" value="${escapeHtml(p.id)}"/>
                  <button class="btn-sm ${if (isAct || p.isLocked) "btn-muted" else ""}" ${if (isAct || p.isLocked) "disabled" else ""}>${if (isAct) "Active" else if (p.isLocked) "On TV" else "Switch"}</button>
                </form>
              </div>"""
        }

        val addonListHtml = if (installedAddons.isEmpty()) {
            "<p class='muted'>No addons installed yet. Paste any Stremio-compatible manifest.json URL above.</p>"
        } else {
            installedAddons.joinToString("") { a ->
                """<div class="list-row">
                    <div style="min-width:0">
                      <div class="p-name">${escapeHtml(a.manifest.name)} <span class="badge">v${escapeHtml(a.manifest.version)}</span></div>
                      <div class="p-sub mono">${escapeHtml(hostOf(a.manifestUrl).orEmpty())}</div>
                    </div>
                    <form method="POST" action="/addon-remove" data-confirm style="margin:0">
                      $pairField
                      <input type="hidden" name="tab" value="addons"/>
                      <input type="hidden" name="id" value="${session.addonId(a.manifestUrl)}"/>
                      <button class="btn-sm btn-danger">Remove</button>
                    </form>
                  </div>"""
            }
        }

        val debridServices = listOf(
            DebridServiceType.TORBOX,
            DebridServiceType.REAL_DEBRID,
            DebridServiceType.ALL_DEBRID,
            DebridServiceType.PREMIUMIZE
        )
        val debridCardsHtml = debridServices.joinToString("") { svc ->
            val st = debridStatuses[svc]
            val badgeHtml = if (st?.isConnected == true) {
                "<span class='badge badge-green'>Connected • ${escapeHtml(st.username ?: st.plan ?: "Active")}</span>"
            } else {
                "<span class='badge'>Not Connected</span>"
            }
            """<div class="card">
                <div class="card-head">
                  <h3>${escapeHtml(svc.displayName)}</h3>
                  $badgeHtml
                </div>
              </div>"""
        }

        val serversListHtml = if (servers.isEmpty()) {
            "<p class='muted'>No personal media servers connected yet.</p>"
        } else {
            servers.joinToString("") { srv ->
                """<div class="list-row">
                    <div>
                      <div class="p-name">${escapeHtml(srv.name)} <span class="badge">${escapeHtml(srv.type.displayName)}</span></div>
                      <div class="p-sub mono">${escapeHtml(ServerUrlSanitizer.strip(srv.baseUrl))}</div>
                    </div>
                    <form method="POST" action="/server-remove" data-confirm style="margin:0">
                      $pairField
                      <input type="hidden" name="tab" value="servers"/>
                      <input type="hidden" name="id" value="${escapeHtml(srv.id)}"/>
                      <button class="btn-sm btn-danger">Remove</button>
                    </form>
                  </div>"""
            }
        }

        fun <T : Enum<T>> optionsFor(entries: List<T>, selected: T, label: (T) -> String): String =
            entries.joinToString("") { item ->
                val sel = if (item == selected) "selected" else ""
                "<option value='${item.name}' $sel>${escapeHtml(label(item))}</option>"
            }

        return """
        <!doctype html>
        <html lang="en">
        <head>
        <meta charset="utf-8"/>
        <meta name="viewport" content="width=device-width,initial-scale=1"/>
        <title>Quern — Dashboard</title>
        <style>
          :root {
            --bg: #0B0B0D;
            --sidebar: #0E0E11;
            --card: #141418;
            --card-hover: #1A1A20;
            --border: #23232A;
            --text: #F3F4F6;
            --muted: #8B8E98;
            --accent: #345372;
            --accent-hi: #70A4D6;
            --green: #10B981;
            --danger: #EF4444;
          }
          * { box-sizing: border-box; }
          body {
            margin: 0;
            background: var(--bg);
            color: var(--text);
            font-family: -apple-system, BlinkMacSystemFont, "Inter", "Segoe UI", Roboto, sans-serif;
            display: flex;
            min-height: 100vh;
          }
          .sidebar {
            width: 248px;
            flex-shrink: 0;
            background: var(--sidebar);
            border-right: 1px solid var(--border);
            padding: 20px 14px;
            display: flex;
            flex-direction: column;
            gap: 20px;
          }
          .brand {
            padding: 4px 10px 12px;
            border-bottom: 1px solid var(--border);
          }
          .brand-title { font-size: 18px; font-weight: 900; letter-spacing: 3px; color: #FFF; }
          .brand-sub { font-size: 11px; color: var(--muted); margin-top: 2px; }
          .nav-section { display: flex; flex-direction: column; gap: 3px; }
          .nav-label {
            font-size: 11px;
            font-weight: 700;
            letter-spacing: 1px;
            color: #6B6E78;
            padding: 6px 12px;
            text-transform: uppercase;
          }
          .nav-item {
            display: flex;
            justify-content: space-between;
            align-items: center;
            padding: 10px 12px;
            border-radius: 10px;
            color: #B4B7C2;
            font-size: 14px;
            font-weight: 500;
            cursor: pointer;
            border: none;
            background: transparent;
            text-align: left;
            width: 100%;
            transition: background .15s, color .15s;
          }
          .nav-item:hover { background: #18181D; color: #FFF; }
          .nav-item.active { background: #1F1F26; color: #FFF; font-weight: 700; }
          .nav-count { font-size: 12px; color: #6E717C; font-weight: 600; }
          .main {
            flex: 1;
            padding: 32px 38px 64px;
            max-width: 1080px;
            width: 100%;
          }
          h1 { margin: 0 0 6px; font-size: 26px; font-weight: 800; letter-spacing: -.4px; }
          .page-sub { color: var(--muted); font-size: 14px; margin-bottom: 24px; }
          .section-head {
            display: flex;
            justify-content: space-between;
            align-items: center;
            font-size: 11px;
            font-weight: 700;
            letter-spacing: 1px;
            color: #6E717C;
            text-transform: uppercase;
            margin: 24px 0 12px;
          }
          .grid-3 { display: grid; grid-template-columns: repeat(3, 1fr); gap: 12px; }
          .grid-6 { display: grid; grid-template-columns: repeat(6, 1fr); gap: 12px; }
          .grid-2 { display: grid; grid-template-columns: repeat(2, 1fr); gap: 14px; }
          .stat-card {
            background: var(--card);
            border: 1px solid var(--border);
            border-radius: 14px;
            padding: 16px 18px;
          }
          .stat-label { font-size: 10px; font-weight: 700; letter-spacing: 1px; color: #6E717C; text-transform: uppercase; margin-bottom: 8px; }
          .stat-value { font-size: 15px; font-weight: 700; color: #FFF; display: flex; align-items: center; gap: 8px; }
          .tile {
            background: var(--card);
            border: 1px solid var(--border);
            border-radius: 14px;
            padding: 16px;
            cursor: pointer;
            transition: border-color .15s, background .15s;
          }
          .tile:hover { border-color: var(--accent-hi); background: var(--card-hover); }
          .tile-num { font-size: 24px; font-weight: 800; color: #FFF; }
          .tile-lbl { font-size: 12px; color: var(--muted); margin-top: 6px; }
          .profiles-row { display: grid; grid-template-columns: repeat(auto-fill, minmax(210px, 1fr)); gap: 12px; }
          .profile-card {
            background: var(--card);
            border: 1px solid var(--border);
            border-radius: 14px;
            padding: 14px 16px;
            display: flex;
            align-items: center;
            gap: 12px;
          }
          .avatar {
            width: 36px; height: 36px; border-radius: 50%;
            display: flex; align-items: center; justify-content: center;
            font-weight: 800; font-size: 13px; color: #FFF; flex-shrink: 0;
          }
          .avatar-sm { width: 22px; height: 22px; font-size: 10px; }
          .p-name { font-size: 14px; font-weight: 700; color: #FFF; }
          .p-sub { font-size: 12px; color: var(--muted); margin-top: 2px; }
          .mono { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 11px; word-break: break-all; }
          .card {
            background: var(--card);
            border: 1px solid var(--border);
            border-radius: 16px;
            padding: 20px;
            margin-bottom: 14px;
          }
          .card-head { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; gap: 10px; }
          h3 { margin: 0; font-size: 16px; font-weight: 700; color: #FFF; }
          input, select, textarea {
            width: 100%;
            padding: 11px 13px;
            border-radius: 10px;
            border: 1px solid var(--border);
            background: #0B0B0D;
            color: #FFF;
            font-size: 13.5px;
            outline: none;
            margin-bottom: 10px;
          }
          input:focus, select:focus, textarea:focus { border-color: var(--accent-hi); }
          .inline-form { display: flex; gap: 10px; align-items: center; }
          .inline-form input { margin-bottom: 0; flex: 1; }
          .btn-primary {
            padding: 11px 18px;
            border-radius: 10px;
            border: none;
            background: #FFF;
            color: #0B0B0D;
            font-weight: 700;
            font-size: 13px;
            cursor: pointer;
            white-space: nowrap;
          }
          .btn-primary:hover { background: #E5E7EB; }
          .btn-accent { background: var(--accent); color: #FFF; }
          .btn-accent:hover { background: #3E6388; }
          .btn-sm {
            padding: 7px 13px;
            border-radius: 8px;
            border: 1px solid var(--border);
            background: #1C1C22;
            color: #FFF;
            font-size: 12px;
            font-weight: 600;
            cursor: pointer;
          }
          .btn-danger { border-color: rgba(239,68,68,.4); color: #FCA5A5; background: rgba(127,29,29,.25); }
          .btn-muted { opacity: .55; cursor: default; }
          .helper-link {
            margin-top: 10px;
            font-size: 12.5px;
            color: var(--muted);
          }
          .helper-link a {
            color: var(--accent-hi);
            font-weight: 700;
            text-decoration: none;
            border-bottom: 1px dashed var(--accent-hi);
            padding-bottom: 1px;
          }
          .helper-link a:hover { color: #FFF; border-color: #FFF; }
          .badge {
            display: inline-block;
            font-size: 11px;
            font-weight: 600;
            padding: 3px 9px;
            border-radius: 999px;
            background: #1E1E26;
            color: var(--muted);
            border: 1px solid var(--border);
          }
          .badge-green { background: rgba(16,185,129,.14); color: #6EE7B7; border-color: rgba(16,185,129,.35); }
          .list-row {
            display: flex;
            justify-content: space-between;
            align-items: center;
            gap: 12px;
            padding: 12px 0;
            border-top: 1px solid var(--border);
          }
          .list-row:first-of-type { border-top: none; padding-top: 4px; }
          .toast {
            background: rgba(16,185,129,.14);
            border: 1px solid rgba(16,185,129,.45);
            color: #A7F3D0;
            padding: 12px 16px;
            border-radius: 12px;
            margin-bottom: 20px;
            font-size: 13.5px;
            font-weight: 600;
          }
          .muted { color: var(--muted); font-size: 13px; }
          .link-btn { color: var(--muted); font-size: 12px; cursor: pointer; text-transform: none; letter-spacing: 0; font-weight: 600; }
          .link-btn:hover { color: #FFF; }
          .panel { display: none; }
          .panel.active { display: block; }
          .field-label { display: block; font-size: 12px; color: var(--muted); margin-bottom: 5px; font-weight: 600; }
          .check-row { display: flex; align-items: center; gap: 10px; margin: 10px 0 14px; font-size: 13.5px; }
          .check-row input { width: auto; margin: 0; }
          @media (max-width: 860px) {
            body { flex-direction: column; }
            .sidebar { width: 100%; border-right: none; border-bottom: 1px solid var(--border); padding: 14px; gap: 10px; }
            .nav-section { flex-direction: row; flex-wrap: wrap; gap: 6px; }
            .nav-label { display: none; }
            .nav-item { width: auto; padding: 8px 12px; font-size: 13px; gap: 8px; }
            .main { padding: 20px 16px 56px; }
            .grid-3, .grid-2 { grid-template-columns: 1fr; }
            .grid-6 { grid-template-columns: repeat(2, 1fr); }
            .inline-form { flex-direction: column; align-items: stretch; }
          }
        </style>
        </head>
        <body>
          <aside class="sidebar">
            <div class="brand">
              <div class="brand-title">QUERN</div>
              <div class="brand-sub">TV Companion • By SHADOW STUDIO</div>
              <div style="margin-top:8px"><span class="badge badge-green">Paired with this browser</span></div>
              <div class="brand-sub" style="margin-top:6px;color:#FBBF24">Plain HTTP (LAN only)</div>
            </div>

            <div class="nav-section">
              <div class="nav-label">General</div>
              <button class="nav-item" data-tab="overview" onclick="openTab('overview')"><span>Overview</span></button>
              <button class="nav-item" data-tab="profiles" onclick="openTab('profiles')"><span>Profiles</span><span class="nav-count">${settings.profiles.size}</span></button>
            </div>

            <div class="nav-section">
              <div class="nav-label">Sync Data</div>
              <button class="nav-item" data-tab="backup" onclick="openTab('backup')"><span>Backup / النسخ الاحتياطي</span></button>
              <button class="nav-item" data-tab="import" onclick="openTab('import')"><span>Stremio / Backup Sync</span></button>
              <button class="nav-item" data-tab="debrid" onclick="openTab('debrid')"><span>Debrid &amp; API Keys</span><span class="nav-count">$connectedDebrid</span></button>
              <button class="nav-item" data-tab="addons" onclick="openTab('addons')"><span>Addons &amp; Plugins</span><span class="nav-count">${installedAddons.size}</span></button>
              <button class="nav-item" data-tab="servers" onclick="openTab('servers')"><span>Media Servers</span><span class="nav-count">${servers.size}</span></button>
            </div>

            <div class="nav-section">
              <div class="nav-label">System</div>
              <button class="nav-item" data-tab="settings" onclick="openTab('settings')"><span>TV Settings</span></button>
              <button class="nav-item" data-tab="account" onclick="openTab('account')"><span>Account &amp; Sync</span></button>
              <button class="nav-item" data-tab="diagnostics" onclick="openTab('diagnostics')"><span>Diagnostics</span></button>
            </div>
          </aside>

          <main class="main">
            ${if (statusMsg.isNotBlank()) """<div class="toast">${escapeHtml(statusMsg)}</div>""" else ""}

            <!-- OVERVIEW -->
            <section id="panel-overview" class="panel">
              <h1>Overview</h1>
              <div class="page-sub">Manage synced data across web, mobile, and TV.</div>

              <div class="grid-3">
                <div class="stat-card">
                  <div class="stat-label">Account</div>
                  <div class="stat-value">${if (data.isSignedIn) escapeHtml(data.email) else "Local TV Device"}</div>
                </div>
                <div class="stat-card">
                  <div class="stat-label">Active Profile</div>
                  <div class="stat-value">
                    <span class="avatar avatar-sm" style="background:$activeAvatarColor">${escapeHtml(activeProfile.name.take(2).uppercase())}</span>
                    ${escapeHtml(activeProfile.name)}
                  </div>
                </div>
                <div class="stat-card">
                  <div class="stat-label">Last Sync</div>
                  <div class="stat-value">${escapeHtml(data.lastImport)}</div>
                </div>
              </div>

              <div class="section-head"><span>Sync Data</span></div>
              <div class="grid-6">
                <div class="tile" onclick="openTab('addons')"><div class="tile-num">${installedAddons.size}</div><div class="tile-lbl">Addons</div></div>
                <div class="tile" onclick="openTab('debrid')"><div class="tile-num">$connectedDebrid</div><div class="tile-lbl">Debrid Services</div></div>
                <div class="tile" onclick="openTab('servers')"><div class="tile-num">${servers.size}</div><div class="tile-lbl">Media Servers</div></div>
                <div class="tile"><div class="tile-num">${data.progressCount}</div><div class="tile-lbl">Watch Progress</div></div>
                <div class="tile"><div class="tile-num">${data.favoritesCount}</div><div class="tile-lbl">Library Items</div></div>
                <div class="tile" onclick="openTab('profiles')"><div class="tile-num">${settings.profiles.size}</div><div class="tile-lbl">Profiles</div></div>
              </div>

              <div class="section-head">
                <span>Profiles</span>
                <span class="link-btn" onclick="openTab('profiles')">Manage</span>
              </div>
              <div class="profiles-row">$profilesOverviewHtml</div>
            </section>

            ${backupPanel(session.formToken)}
            <!-- STREMIO / BACKUP SYNC -->
            <section id="panel-import" class="panel">
              <h1>Stremio &amp; Backup Sync</h1>
              <div class="page-sub">Import Addons, Library, and Watch Progress from a JSON backup or manifest links.</div>

              <div class="card">
                <div class="card-head"><h3>Sync from Stremio Account</h3></div>
                <div class="muted">Sign in to Stremio on your TV: Settings &rarr; Integrations. Passwords and keys are never entered on this page.</div>
              </div>

              <div class="card">
                <div class="card-head">
                  <h3>Bulk Import Addons &amp; JSON Backup</h3>
                  <span class="badge">JSON Backup / Manifest List</span>
                </div>
                <form method="POST" action="/json-import" data-confirm>
                  $pairField
                  <input type="hidden" name="tab" value="import"/>
                  <label class="field-label">Paste an Exported JSON Backup, Backup URL, or Multiple manifest.json Links</label>
                  <textarea name="data" rows="6" placeholder="Paste a JSON backup or one or more https://.../manifest.json URLs (one per line)..." required></textarea>
                  <button type="submit" class="btn-primary btn-accent">Import Addons &amp; Backup</button>
                </form>
              </div>
            </section>

            <!-- DEBRID & API KEYS -->
            <section id="panel-debrid" class="panel">
              <h1>Debrid &amp; API Keys</h1>
              <div class="page-sub">Service status. API keys are entered on your TV: Settings &rarr; Integrations. They are never entered on this page.</div>

              $debridCardsHtml

              <div class="card">
                <div class="card-head">
                  <h3>TMDB Metadata</h3>
                  ${when {
                    tmdb.hasUserKey -> "<span class='badge badge-green'>Using your own key (${escapeHtml(tmdb.language)})</span>"
                    tmdb.isUsingBuiltInKey -> "<span class='badge badge-green'>Built in (${escapeHtml(tmdb.language)})</span>"
                    else -> "<span class='badge'>Optional</span>"
                  }}
                </div>
                <form method="POST" action="/tmdb" class="inline-form">
                  $pairField
                  <input type="hidden" name="tab" value="debrid"/>
                  <select name="lang">
                    <option value="en-US" ${if (tmdb.language == "en-US") "selected" else ""}>English (en-US)</option>
                    <option value="ar-SA" ${if (tmdb.language == "ar-SA") "selected" else ""}>Arabic (ar-SA)</option>
                  </select>
                  <button type="submit" class="btn-primary">Save Language</button>
                </form>
                <div class="helper-link">To use your own TMDB key, enter it on your TV: Settings &rarr; Integrations.</div>
              </div>
            </section>

            <!-- ADDONS & PLUGINS -->
            <section id="panel-addons" class="panel">
              <h1>Addons &amp; Plugins</h1>
              <div class="page-sub">Paste any Stremio v3 manifest.json URL to install instantly on your TV.</div>

              <div class="card">
                <div class="card-head"><h3>Install Addon URL</h3></div>
                <form method="POST" action="/addon" data-confirm class="inline-form">
                  $pairField
                  <input type="hidden" name="tab" value="addons"/>
                  <input name="url" placeholder="https://.../manifest.json or stremio://..." required/>
                  <button type="submit" class="btn-primary">Install to TV</button>
                </form>
              </div>

              <div class="card">
                <div class="card-head"><h3>Add Plugin Repository URL</h3></div>
                <form method="POST" action="/plugin-repo" class="inline-form">
                  $pairField
                  <input type="hidden" name="tab" value="addons"/>
                  <input name="url" placeholder="https://example.com/plugins.json" required/>
                  <button type="submit" class="btn-primary">Send to TV</button>
                </form>
              </div>

              <div class="card">
                <div class="card-head"><h3>Installed Addons (${installedAddons.size})</h3></div>
                $addonListHtml
              </div>
            </section>

            <!-- MEDIA SERVERS -->
            <section id="panel-servers" class="panel">
              <h1>Media Servers</h1>
              <div class="page-sub">Your personal Jellyfin, Emby, Plex, or WebDAV servers.</div>

              <div class="card">
                <div class="card-head"><h3>Add Personal Server</h3></div>
                <div class="muted">Add a server on your TV: Settings &rarr; Addons &amp; Catalogs. Server passwords and tokens are never entered on this page.</div>
              </div>

              <div class="card">
                <div class="card-head"><h3>Connected Servers (${servers.size})</h3></div>
                $serversListHtml
              </div>
            </section>

            <!-- PROFILES -->
            <section id="panel-profiles" class="panel">
              <h1>Profiles</h1>
              <div class="page-sub">Switch or create profiles. To lock a profile with a PIN, use Settings &rarr; Profile on your TV.</div>

              <div class="card">
                <div class="card-head"><h3>Existing Profiles</h3></div>
                $profilesManageHtml
              </div>

              <div class="card">
                <div class="card-head"><h3>Create New Profile</h3></div>
                <form method="POST" action="/profile-create">
                  $pairField
                  <input type="hidden" name="tab" value="profiles"/>
                  <div class="grid-2">
                    <input name="name" placeholder="Profile Name" required/>
                    <select name="color">
                      <option value="D97736">Warm Orange</option>
                      <option value="8C3B5E">Berry Purple</option>
                      <option value="0E7C7B">Deep Teal</option>
                      <option value="345372">Slate Blue</option>
                      <option value="10B981">Emerald</option>
                    </select>
                  </div>
                  <button type="submit" class="btn-primary">Create Profile</button>
                </form>
              </div>
            </section>

            <!-- TV SETTINGS -->
            <section id="panel-settings" class="panel">
              <h1>TV Settings</h1>
              <div class="page-sub">Configure Quern playback engine, appearance, and navigation remotely from your phone.</div>

              <div class="card">
                <form method="POST" action="/tv-settings">
                  $pairField
                  <input type="hidden" name="tab" value="settings"/>
                  <div class="grid-2">
                    <div>
                      <label class="field-label">Player Engine</label>
                      <select name="player_engine">${optionsFor(PlayerEngine.entries, settings.playerEngine) { it.labelEn }}</select>
                    </div>
                    <div>
                      <label class="field-label">App Language</label>
                      <select name="language">${optionsFor(AppLanguage.entries, settings.language) { it.displayName }}</select>
                    </div>
                    <div>
                      <label class="field-label">Theme</label>
                      <select name="theme">${optionsFor(AppThemePreset.entries, settings.theme) { it.displayNameEn }}</select>
                    </div>
                    <div>
                      <label class="field-label">Navigation Style</label>
                      <select name="nav_style">${optionsFor(NavigationStyle.entries, settings.navigationStyle) { it.labelEn }}</select>
                    </div>
                    <div>
                      <label class="field-label">Preferred Subtitle Language</label>
                      <select name="sub_lang">${optionsFor(SubtitleLanguage.entries, settings.subtitleLanguage) { it.displayNameEn }}</select>
                    </div>
                    <div>
                      <label class="field-label">Preferred Audio Language</label>
                      <select name="audio_lang">${optionsFor(AudioLanguage.entries, settings.audioLanguage) { it.displayNameEn }}</select>
                    </div>
                  </div>
                  <button type="submit" class="btn-primary">Apply Settings to TV</button>
                </form>
              </div>
            </section>

            <!-- ACCOUNT & SYNC -->
            <section id="panel-account" class="panel">
              <h1>Account &amp; Sync</h1>
              <div class="page-sub">Sync addons, watch history, and settings across multiple TVs and phones.</div>

              <div class="card">
                <div class="card-head">
                  <h3>Quern Account</h3>
                  ${if (data.isSignedIn) "<span class='badge badge-green'>${escapeHtml(data.email)}</span>" else "<span class='badge'>Not Signed In</span>"}
                </div>
                ${if (data.isSignedIn) """
                <div class="page-sub">This TV is linked to <b>${escapeHtml(data.email)}</b>. Your addons, settings and watch history follow you to every TV signed in to this account.</div>
                <div class="page-sub">To sign out, use Settings &rarr; Accounts &amp; Sync on your TV.</div>
                """ else """
                <div class="page-sub">To sign in, scan the QR code on the TV (Settings &rarr; Account) with a signed-in Quern phone app, or use Link a TV in that app. Create new accounts in the phone app. Passwords are never entered on this page.</div>
                """}
              </div>

              <div class="card">
                <div class="card-head"><h3>Instant Multi-TV Sync Code</h3></div>
                <label class="field-label">Export Code (approve on your TV to show it)</label>
                ${if (syncCode != null) "<textarea rows=\"3\" readonly>${escapeHtml(syncCode)}</textarea>" else ""}
                <form method="POST" action="/sync-export" data-confirm class="inline-form">
                  $pairField
                  <input type="hidden" name="tab" value="account"/>
                  <button type="submit" class="btn-primary">Show Code</button>
                </form>
                <form method="POST" action="/sync-import" data-confirm class="inline-form">
                  $pairField
                  <input type="hidden" name="tab" value="account"/>
                  <input name="code" placeholder="Paste QUERN1:... sync code from another TV" required/>
                  <button type="submit" class="btn-primary">Import Code</button>
                </form>
              </div>
            </section>

            <!-- DIAGNOSTICS -->
            <section id="panel-diagnostics" class="panel">
              <h1>Diagnostic Report</h1>
              <div class="page-sub">Sanitized plain-text report from this TV. No URLs, IPs, emails, tokens, or Debrid keys are included.</div>
              <div class="card">
                <div class="card-head">
                  <h3>Report Preview</h3>
                  <a href="/diagnostics.txt" download="quern-diagnostic-report.txt" class="btn-primary btn-accent" style="text-decoration:none">Download .txt</a>
                </div>
                <pre style="white-space:pre-wrap;word-break:break-word;background:#0a0c10;border:1px solid #262b36;border-radius:10px;padding:12px;max-height:460px;overflow:auto;font-size:12px;line-height:1.45">${escapeHtml(data.diagnosticReport)}</pre>
              </div>
            </section>
          </main>

          <div id="tvwait" hidden style="position:fixed;inset:0;background:rgba(0,0,0,.85);display:flex;align-items:center;justify-content:center;text-align:center;padding:24px;font-size:20px;z-index:99">Confirm on your TV · أكد على التلفزيون</div>
          <style>#tvwait[hidden]{display:none!important}</style>
          <script>
            document.addEventListener('submit', e => { if (e.target.hasAttribute('data-confirm')) document.getElementById('tvwait').hidden = false; });
            window.addEventListener('pageshow', () => document.getElementById('tvwait').hidden = true);
            function openTab(name) {
              document.querySelectorAll('.panel').forEach(p => p.classList.remove('active'));
              document.querySelectorAll('.nav-item').forEach(b => b.classList.remove('active'));
              const panel = document.getElementById('panel-' + name) || document.getElementById('panel-overview');
              panel.classList.add('active');
              const btn = document.querySelector('.nav-item[data-tab="' + name + '"]');
              if (btn) btn.classList.add('active');
              try { history.replaceState(null, '', '#' + name); } catch (e) {}
            }
            (function init() {
              const hash = (location.hash || '').replace('#', '').toLowerCase();
              const valid = ['overview','profiles','backup','import','debrid','addons','servers','settings','account','diagnostics'];
              const serverTab = '${escapeHtml(initialTab)}';
              if (valid.includes(hash)) {
                openTab(hash);
              } else if (valid.includes(serverTab)) {
                openTab(serverTab);
              } else {
                openTab('overview');
              }
            })();
          </script>
        </body>
        </html>
        """.trimIndent()
    }

internal fun escapeHtml(raw: String): String = raw
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")
    .replace("'", "&#39;")
