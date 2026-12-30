/**
 * Watch progress, saved items, media servers and per-device-class settings.
 * Every edit re-reads the newest row, changes one thing and writes it back with a revision check.
 * Rows are only ever updated, never created, and unknown fields are kept.
 */
import { ConflictError, UndecryptableError, defaultSyncTransport } from "./sync.js";
import { decryptPayload, encryptPayload } from "./crypto.js";

const ENCRYPTED = {progress:true, favorites:false, secrets:true, settings_tv:false, settings_phone:false};
export const SECTIONS = Object.keys(ENCRYPTED);

// Allowed values mirror the enums and ranges the Android app accepts.
export const DEVICE_SETTINGS = [
  {key:"preferredQuality", options:["HIGHEST","P1080","P720","P480"], onlyIfSynced:true},
  {key:"maxResolutionCap", options:["UNLIMITED","P1080","P720"]},
  {key:"hideDolbyVision", options:[true,false]},
  {key:"hideRemux", options:[true,false]},
  {key:"cachedOnlySources", options:[true,false]},
  {key:"bufferProfile", options:["LOW","BALANCED","HIGH"]},
  {key:"matchFrameRate", options:[true,false]},
  {key:"stillWatchingEnabled", options:[true,false]},
  {key:"stillWatchingEpisodes", options:[2,3,4]},
  {key:"screenScalePercent", options:[75,80,85,90,95,100]},
  {key:"cardSize", options:["COMPACT","STANDARD","LARGE","XLARGE"]},
  {key:"fontScale", options:["COMPACT","STANDARD","LARGE"]},
  {key:"amoledPureBlack", options:[true,false]},
  {key:"sidebarAutoHide", options:[true,false], tvOnly:true}
];

const isObject = value => Boolean(value) && typeof value === "object" && !Array.isArray(value);

function valid(section, data) {
  if (!isObject(data) || (data.formatVersion ?? 1) !== 1) return false;
  if (section === "progress" || section === "favorites") return Array.isArray(data.items) && data.items.every(isObject);
  if (section === "secrets") return data.servers === undefined || (Array.isArray(data.servers) && data.servers.every(isObject));
  return isObject(data.values);
}

/** `{revision, data}`, or null when the row does not exist. Throws when it cannot be read safely. */
export async function readSection(row, section, key) {
  if (!row) return null;
  const revision = Number(row.revision);
  if (row.encrypted !== ENCRYPTED[section] || !Number.isSafeInteger(revision) || revision <= 0)
    throw new UndecryptableError(section);
  const text = row.encrypted ? await decryptPayload(row.payload, key) : row.payload;
  let data;
  try { data = JSON.parse(text); } catch { throw new UndecryptableError(section); }
  if (!valid(section, data)) throw new UndecryptableError(section);
  return {revision, data};
}

export async function editSection({userId, section, key, change, transport = defaultSyncTransport}) {
  for (let attempt = 0; ; attempt++) {
    const current = await readSection(await transport.fetchSectionRow(userId, section), section, key);
    if (!current) throw new ConflictError();
    const next = change(current.data);
    const text = JSON.stringify(next);
    const payload = ENCRYPTED[section] ? await encryptPayload(text, key) : text;
    try {
      await transport.patchSectionRow(userId, section, current.revision, payload, ENCRYPTED[section]);
      return next;
    } catch (error) {
      if (!(error instanceof ConflictError) || attempt) throw error;
    }
  }
}

const sameItem = (a, b) => a.profileId === b.profileId && a.contentId === b.contentId;

// Same rule as the overview counts: the app treats 92% as finished.
export const isWatched = item => item.durationMs > 0 && item.positionMs >= Math.floor(item.durationMs * 0.92);

/** Keeps the overview counts in step with a section that was just edited or reloaded. */
export function updateStats(stats, section, view) {
  if (!stats || view?.status !== "ok") return;
  if (section === "progress") {
    stats.progress = view.data.length;
    stats.completed = view.data.filter(isWatched).length;
  } else if (section === "favorites") stats.saved = view.data.length;
}

/** Replaces an item with a tombstone so other devices remove it instead of uploading it again. */
export const removeItem = (seen, now = Date.now()) => data => {
  const item = data.items.find(i => sameItem(i, seen));
  if (!item || item.deleted) return data;
  if ((item.updatedAt || 0) > (seen.updatedAt || 0)) throw new ConflictError();
  const tombstone = {profileId:item.profileId, contentId:item.contentId,
    updatedAt:Math.max(now, (item.updatedAt || 0) + 1), deleted:true};
  return {...data, items:data.items.map(i => i === item ? tombstone : i)};
};

function changeServer(data, id, apply) {
  const servers = data.servers || [];
  if (!servers.some(s => s.id === id)) throw new ConflictError();
  return {...data, servers:apply(servers)};
}
export const enableServer = (id, enabled) => data =>
  changeServer(data, id, servers => servers.map(s => s.id === id ? {...s, enabled} : s));
export const removeServer = id => data =>
  changeServer(data, id, servers => servers.filter(s => s.id !== id));

export const setSetting = (name, value) => data => {
  const values = {...data.values, [name]:value};
  // The app ignores an AMOLED value that does not carry this stamp.
  if (name === "amoledPureBlack") values.amoledModeVersion = 1;
  return {...data, values};
};

function host(url) {
  try { return new URL(url).host; } catch { return ""; }
}

/** What the page is allowed to keep. Server passwords, tokens and full URLs never leave this function. */
function view(section, data) {
  if (section === "secrets") return (data.servers || []).map(s => ({id:s.id, name:String(s.name || ""),
    type:String(s.type || ""), host:host(s.baseUrl), enabled:s.enabled !== false}));
  if (section.startsWith("settings_")) return {...data.values};
  return data.items.filter(i => !i.deleted).sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0));
}

export function sectionView(section, data) {
  return {status:"ok", data:view(section, data)};
}

export async function loadSectionView(row, section, key) {
  try {
    const current = await readSection(row, section, key);
    return current ? sectionView(section, current.data) : {status:"missing"};
  } catch {
    return {status:"unreadable"};
  }
}

export async function loadLibrary(rows, key) {
  const entries = await Promise.all(SECTIONS.map(async section =>
    [section, await loadSectionView(rows.find(r => r.section === section), section, key)]));
  return Object.fromEntries(entries);
}
