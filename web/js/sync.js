/**
 * Account sync client for `quern_sync_sections`, mirroring QuernSyncEngine.kt:
 * - Same row schema, formatVersion = 1, encrypted flag, revision compare-and-set.
 * - Preserves all unknown fields on round-trip.
 * - Never writes a section that failed to decrypt or parse.
 * - On conflict (HTTP 409 or empty PATCH representation), reloads, re-applies the user's
 *   single change, and retries once; if still conflicting, reloads and reports conflict.
 * - Safe password change: decrypts every encrypted row with old key -> re-encrypts every
 *   row with new key -> updates Supabase password; aborts without changing password if any step fails.
 */

import { parsePlugins, serializePlugins, mergeRecords } from "./plugins.js";
import { readPins } from "./pins.js";
import { SYNC_TABLE, WEB_DEVICE_ID } from "./config.js";
import { decryptPayload, encryptPayload } from "./crypto.js";
import { ApiError, authorizedFetch, loadSession, updateUserPassword } from "./supabase.js";

export class ConflictError extends Error {
  constructor(message = "Section changed on another device") {
    super(message);
    this.name = "ConflictError";
  }
}

export class UndecryptableError extends Error {
  constructor(section) {
    super(`Could not decrypt section: ${section}`);
    this.name = "UndecryptableError";
    this.section = section;
  }
}

/**
 * Normalizes a parsed `addons` JSON object while preserving every unknown field in `raw`.
 */
export function parseAddonsPayload(jsonText) {
  const parsed = JSON.parse(jsonText);
  if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
    throw new Error("Invalid addons payload object");
  }
  const rawAddons = Array.isArray(parsed.addons) ? parsed.addons : [];
  const addons = rawAddons
    .filter((a) => a && typeof a === "object" && typeof a.manifestUrl === "string" && a.manifestUrl.trim())
    .map((a, idx) => ({
      ...a,
      manifestUrl: a.manifestUrl.trim(),
      name: typeof a.name === "string" ? a.name : "",
      enabled: a.enabled !== false,
      order: typeof a.order === "number" && Number.isFinite(a.order) ? a.order : idx,
    }))
    .sort((a, b) => a.order - b.order)
    .map((a, idx) => ({ ...a, order: idx }));

  const hiddenCatalogKeys = Array.isArray(parsed.hiddenCatalogKeys)
    ? Array.from(new Set(parsed.hiddenCatalogKeys.filter((k) => typeof k === "string" && k.trim())))
    : [];

  const homeRowOrder = Array.isArray(parsed.homeRowOrder)
    ? Array.from(new Set(parsed.homeRowOrder.filter((k) => typeof k === "string" && k.trim())))
    : [];

  return {
    raw: parsed,
    formatVersion: typeof parsed.formatVersion === "number" ? parsed.formatVersion : 1,
    addons,
    hiddenCatalogKeys,
    homeRowOrder,
  };
}

/**
 * Serializes an addons state back to JSON, preserving any unknown top-level and per-addon keys.
 */
export function serializeAddonsPayload(state) {
  const base = state.raw && typeof state.raw === "object" && !Array.isArray(state.raw)
    ? { ...state.raw }
    : {};
  base.formatVersion = typeof state.formatVersion === "number" ? state.formatVersion : 1;
  base.addons = (state.addons || []).map((a, idx) => ({
    ...a,
    manifestUrl: String(a.manifestUrl || "").trim(),
    name: String(a.name || ""),
    enabled: a.enabled !== false,
    order: idx,
  }));
  base.hiddenCatalogKeys = Array.from(new Set(state.hiddenCatalogKeys || [])).sort();
  base.homeRowOrder = Array.from(new Set(state.homeRowOrder || []));
  return JSON.stringify(base);
}

export function createEmptyAddonsState() {
  return {
    raw: { formatVersion: 1 },
    formatVersion: 1,
    addons: [],
    hiddenCatalogKeys: [],
    homeRowOrder: [],
  };
}

export function parseProfilesPayload(jsonText) {
  try {
    const parsed = JSON.parse(jsonText);
    const list = Array.isArray(parsed?.profiles) ? parsed.profiles : [];
    return list
      .filter((p) => p && typeof p === "object" && typeof p.name === "string" && p.name.trim())
      .map((p) => ({
        id: String(p.id || ""),
        name: p.name.trim(),
        avatarKey: typeof p.avatarKey === "string" ? p.avatarKey : "",
        avatarUrl: Boolean(p.avatarUrl),
        avatarColorHex: typeof p.avatarColorHex === "number" ? p.avatarColorHex : 0xff345372,
      }));
  } catch {
    return [];
  }
}

export function parseDeviceRow(row) {
  try {
    const parsed = JSON.parse(row.payload || "{}");
    return {
      section: row.section,
      id: row.section.replace(/^device_/, ""),
      name: String(parsed.name || parsed.model || row.section),
      model: String(parsed.model || ""),
      platform: String(parsed.platform || ""),
      appVersion: String(parsed.appVersion || ""),
      lastSeen: typeof parsed.lastSeen === "number" ? parsed.lastSeen : Date.parse(row.updated_at || "") || 0,
    };
  } catch {
    return {
      section: row.section,
      id: row.section.replace(/^device_/, ""),
      name: row.section,
      model: "",
      platform: "",
      appVersion: "",
      lastSeen: Date.parse(row.updated_at || "") || 0,
    };
  }
}

/**
 * Default PostgREST transport backed by supabase.js `authorizedFetch`.
 */
export const defaultSyncTransport = {
  async fetchAllRows(userId) {
    const qs = new URLSearchParams({
      select: "section,revision,encrypted,payload,updated_at,updated_by",
      user_id: `eq.${userId}`,
    });
    const resp = await authorizedFetch(`/rest/v1/${SYNC_TABLE}?${qs.toString()}`, {
      method: "GET",
    });
    const text = await resp.text();
    if (!resp.ok) throw new ApiError(resp.status === 401 ? "WRONG_CREDENTIALS" : "SERVER", `HTTP ${resp.status}`, resp.status);
    return text ? JSON.parse(text) : [];
  },

  async fetchSectionRow(userId, section) {
    const qs = new URLSearchParams({
      select: "section,revision,encrypted,payload,updated_at,updated_by",
      user_id: `eq.${userId}`,
      section: `eq.${section}`,
    });
    const resp = await authorizedFetch(`/rest/v1/${SYNC_TABLE}?${qs.toString()}`, {
      method: "GET",
    });
    const text = await resp.text();
    if (!resp.ok) throw new ApiError(resp.status === 401 ? "WRONG_CREDENTIALS" : "SERVER", `HTTP ${resp.status}`, resp.status);
    const arr = text ? JSON.parse(text) : [];
    return Array.isArray(arr) && arr.length > 0 ? arr[0] : null;
  },

  async insertSectionRow(userId, section, payload, encrypted) {
    const resp = await authorizedFetch(`/rest/v1/${SYNC_TABLE}`, {
      method: "POST",
      headers: { Prefer: "return=representation" },
      body: JSON.stringify({
        user_id: userId,
        section,
        payload,
        encrypted,
        updated_by: WEB_DEVICE_ID,
      }),
    });
    const text = await resp.text();
    if (resp.status === 409) throw new ConflictError();
    if (!resp.ok) throw new ApiError("SERVER", `HTTP ${resp.status}`, resp.status);
    const arr = text ? JSON.parse(text) : [];
    const row = Array.isArray(arr) ? arr[0] : null;
    if (!row) throw new ConflictError();
    return Number(row.revision) || 1;
  },

  async patchSectionRow(userId, section, expectedRevision, payload, encrypted) {
    const qs = new URLSearchParams({
      user_id: `eq.${userId}`,
      section: `eq.${section}`,
      revision: `eq.${expectedRevision}`,
    });
    const resp = await authorizedFetch(`/rest/v1/${SYNC_TABLE}?${qs.toString()}`, {
      method: "PATCH",
      headers: { Prefer: "return=representation" },
      body: JSON.stringify({
        payload,
        encrypted,
        updated_by: WEB_DEVICE_ID,
      }),
    });
    const text = await resp.text();
    if (resp.status === 409) throw new ConflictError();
    if (!resp.ok) throw new ApiError("SERVER", `HTTP ${resp.status}`, resp.status);
    const arr = text ? JSON.parse(text) : [];
    const row = Array.isArray(arr) ? arr[0] : null;
    if (!row) throw new ConflictError();
    return Number(row.revision) || expectedRevision + 1;
  },

  async updatePassword(newAuthSecret) {
    const session = loadSession();
    if (!session?.accessToken) throw new ApiError("WRONG_CREDENTIALS", "Not signed in", 401);
    return updateUserPassword(session.accessToken, newAuthSecret);
  },
};

/**
 * Loads and decodes the `addons` section.
 * Returns `{ revision, state, readable, undecryptable, parseError }`.
 */
export async function loadAddonsSection(userId, encKeyBytes, transport = defaultSyncTransport) {
  const row = await transport.fetchSectionRow(userId, "addons");
  if (!row) {
    return {
      revision: 0,
      state: createEmptyAddonsState(),
      readable: true,
      undecryptable: false,
      parseError: false,
    };
  }
  const plain = row.encrypted
    ? await decryptPayload(row.payload, encKeyBytes)
    : row.payload;
  if (plain === null || plain === undefined) {
    return {
      revision: Number(row.revision) || 0,
      state: null,
      readable: false,
      undecryptable: true,
      parseError: false,
    };
  }
  try {
    const state = parseAddonsPayload(plain);
    return {
      revision: Number(row.revision) || 0,
      state,
      readable: true,
      undecryptable: false,
      parseError: false,
    };
  } catch {
    return {
      revision: Number(row.revision) || 0,
      state: null,
      readable: false,
      undecryptable: false,
      parseError: true,
    };
  }
}

/**
 * Uploads an updated `addons` state produced by pure `applyChange(currentState) -> nextState`.
 * - Refuses to write if the current section wasn't readable.
 * - On ConflictError: reloads from server, re-applies `applyChange` once, and retries.
 * - If the retry also conflicts: reloads and returns `{ status: "conflict_reloaded", revision, state }`.
 */
export async function saveAddonsWithTransform({
  userId,
  encKeyBytes,
  currentRevision,
  currentState,
  readable,
  applyChange,
  transport = defaultSyncTransport,
}) {
  if (!readable || !currentState) {
    throw new UndecryptableError("addons");
  }

  async function tryWrite(rev, baseState) {
    const nextState = applyChange(baseState);
    const jsonText = serializeAddonsPayload(nextState);
    const encrypted = await encryptPayload(jsonText, encKeyBytes);
    const newRev =
      rev === 0
        ? await transport.insertSectionRow(userId, "addons", encrypted, true)
        : await transport.patchSectionRow(userId, "addons", rev, encrypted, true);
    return { status: "saved", revision: newRev, state: parseAddonsPayload(jsonText) };
  }

  try {
    return await tryWrite(currentRevision, currentState);
  } catch (err) {
    if (!(err instanceof ConflictError)) throw err;
  }

  // First conflict: reload fresh server state, re-apply the single change, retry once.
  const fresh = await loadAddonsSection(userId, encKeyBytes, transport);
  if (!fresh.readable || !fresh.state) {
    throw new UndecryptableError("addons");
  }
  try {
    return await tryWrite(fresh.revision, fresh.state);
  } catch (err) {
    if (!(err instanceof ConflictError)) throw err;
  }

  // Second conflict: reload and notify caller ("Changed on another device, reloaded").
  const reloaded = await loadAddonsSection(userId, encKeyBytes, transport);
  if (!reloaded.readable || !reloaded.state) {
    throw new UndecryptableError("addons");
  }
  return {
    status: "conflict_reloaded",
    revision: reloaded.revision,
    state: reloaded.state,
  };
}

export async function readPluginSection(row,key) {
  if (!row) return {revision:0,state:{formatVersion:1,repositories:[]}};
  const revision = Number(row.revision);
  if (row.encrypted !== true || !Number.isSafeInteger(revision) || revision <= 0)
    throw new UndecryptableError("plugins");
  const text = await decryptPayload(row.payload,key);
  if (!text) throw new UndecryptableError("plugins");
  return {revision,state:parsePlugins(text)};
}

// Keep the original edit timestamps on retry. A newer device edit must win.
export async function savePlugins(userId,key,current,edits,transport = defaultSyncTransport) {
  if (!current?.state) throw new UndecryptableError("plugins");
  let base = current;
  for (let attempt = 0; attempt < 2; attempt++) {
    const repositories = mergeRecords([...base.state.repositories,...edits]);
    const text = serializePlugins({...base.state,repositories});
    if (attempt && text === serializePlugins(base.state)) return {...base,conflict:true};
    const payload = await encryptPayload(text,key);
    try {
      const revision = base.revision === 0
        ? await transport.insertSectionRow(userId,"plugins",payload,true)
        : await transport.patchSectionRow(userId,"plugins",base.revision,payload,true);
      return {revision,state:parsePlugins(text),conflict:attempt > 0};
    } catch (error) {
      if (!(error instanceof ConflictError)) throw error;
      base = await readPluginSection(await transport.fetchSectionRow(userId,"plugins"),key);
    }
  }
  return {...base,conflict:true};
}

/**
 * Loads overview data for the signed-in dashboard:
 * addons (encrypted), profiles (plaintext), devices (`device_*`, plaintext), plus any encrypted rows count.
 */
export async function overviewStats(rows,key) {
  async function items(section) {
    const row = rows.find(r=>r.section===section);
    if (!row) return [];
    if (section==="progress" && !row.encrypted) return null;
    try {
      const data = JSON.parse(row.encrypted ? await decryptPayload(row.payload,key) : row.payload);
      return data.items.filter(item=>!item.deleted);
    } catch { return null; }
  }
  const progress = await items("progress");
  const saved = await items("favorites");
  return {
    updated:rows.reduce((max,row)=>Math.max(max,Date.parse(row.updated_at)||0),0),
    progress:progress?.length, saved:saved?.length,
    completed:progress?.filter(r=>r.durationMs>0 && r.positionMs>=Math.floor(r.durationMs*0.92)).length
  };
}

export async function loadDashboardData(userId, encKeyBytes, transport = defaultSyncTransport) {
  const rows = await transport.fetchAllRows(userId);
  const bySection = new Map(rows.map((r) => [r.section, r]));

  let addonsSection = {
    revision: 0,
    state: createEmptyAddonsState(),
    readable: true,
    undecryptable: false,
    parseError: false,
  };

  const addonsRow = bySection.get("addons");
  if (addonsRow) {
    const plain = addonsRow.encrypted
      ? await decryptPayload(addonsRow.payload, encKeyBytes)
      : addonsRow.payload;
    if (plain === null || plain === undefined) {
      addonsSection = {
        revision: Number(addonsRow.revision) || 0,
        state: null,
        readable: false,
        undecryptable: true,
        parseError: false,
      };
    } else {
      try {
        addonsSection = {
          revision: Number(addonsRow.revision) || 0,
          state: parseAddonsPayload(plain),
          readable: true,
          undecryptable: false,
          parseError: false,
        };
      } catch {
        addonsSection = {
          revision: Number(addonsRow.revision) || 0,
          state: null,
          readable: false,
          undecryptable: false,
          parseError: true,
        };
      }
    }
  }

  const profilesRow = bySection.get("profiles");
  const profiles = profilesRow && !profilesRow.encrypted ? parseProfilesPayload(profilesRow.payload || "") : [];

  const devices = rows
    .filter((r) => typeof r.section === "string" && r.section.startsWith("device_"))
    .map(parseDeviceRow)
    .sort((a, b) => b.lastSeen - a.lastSeen);

  const encryptedRows = rows.filter((r) => r.encrypted);
  const pins = await readPins(bySection.get("secrets"),encKeyBytes);
  const plugins = await readPluginSection(bySection.get("plugins"),encKeyBytes).catch(()=>null);
  return { rows, stats:await overviewStats(rows,encKeyBytes), addonsSection, plugins, profiles, pins, collectionsRow:bySection.get("collections"), devices, encryptedRowCount: encryptedRows.length };
}

/**
 * Verifies a candidate encryption key against existing encrypted rows on the account.
 * Returns:
 * - `{ ok: true, hasEncryptedRows: true }` if at least one encrypted row exists and ALL decrypt cleanly;
 * - `{ ok: false, hasEncryptedRows: true }` if any encrypted row fails to decrypt;
 * - `{ ok: true, hasEncryptedRows: false }` if the account has no encrypted rows yet.
 */
export async function verifyEncKeyAgainstRows(userId, encKeyBytes, transport = defaultSyncTransport) {
  const rows = await transport.fetchAllRows(userId);
  const encryptedRows = rows.filter((r) => r.encrypted && typeof r.payload === "string");
  if (encryptedRows.length === 0) {
    return { ok: true, hasEncryptedRows: false };
  }
  for (const row of encryptedRows) {
    const plain = await decryptPayload(row.payload, encKeyBytes);
    if (plain === null) {
      return { ok: false, hasEncryptedRows: true };
    }
  }
  return { ok: true, hasEncryptedRows: true };
}

/**
 * Change password while signed in (docs/account-sync-format.md):
 * 1. Fetch all rows.
 * 2. Decrypt EVERY encrypted row with oldEncKeyBytes. If ANY fails, abort immediately (nothing changed).
 * 3. Re-encrypt every decrypted row with newEncKeyBytes and PATCH with revision CAS.
 *    If any PATCH fails, attempt best-effort rollback of already-patched rows and abort without
 *    changing the Supabase password.
 * 4. Update the Supabase password to newAuthSecret.
 */
export async function changePasswordReencryptAll({
  userId,
  oldEncKeyBytes,
  newEncKeyBytes,
  newAuthSecret,
  transport = defaultSyncTransport,
}) {
  const rows = await transport.fetchAllRows(userId);
  const encryptedRows = rows.filter((r) => r.encrypted && typeof r.payload === "string");

  const decrypted = [];
  for (const row of encryptedRows) {
    const plain = await decryptPayload(row.payload, oldEncKeyBytes);
    if (plain === null) {
      throw new UndecryptableError(row.section);
    }
    decrypted.push({
      section: row.section,
      oldRevision: Number(row.revision) || 0,
      oldPayload: row.payload,
      plain,
    });
  }

  const patched = [];
  try {
    for (const item of decrypted) {
      const reencrypted = await encryptPayload(item.plain, newEncKeyBytes);
      const newRev = await transport.patchSectionRow(
        userId,
        item.section,
        item.oldRevision,
        reencrypted,
        true
      );
      patched.push({ ...item, newRev });
    }
    await transport.updatePassword(newAuthSecret);
  } catch (err) {
    // Best-effort rollback of any sections already re-encrypted so old key remains usable.
    for (const item of patched) {
      try {
        await transport.patchSectionRow(userId, item.section, item.newRev, item.oldPayload, true);
      } catch {
        // Ignore rollback failure.
      }
    }
    throw err;
  }

  return { reencryptedCount: patched.length };
}
