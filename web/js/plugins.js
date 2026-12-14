// Mirrors PluginManifestValidator and PluginSync. Only display metadata survives validation.
const manifestLimit = 256 * 1024;
const retention = 60 * 86400000;
const idPattern = /^[a-z0-9._-]{2,64}$/;
const compare = (a,b) => a < b ? -1 : a > b ? 1 : 0;
const byId = (a,b) => compare(a.pluginId,b.pluginId);
function check(ok) {
  if (!ok) throw new Error("Invalid plugin data");
}

function publicHost(value) {
  if (typeof value !== "string") return null;
  const name = value.trim();
  if (!name || name.length > 253 || /[\s\x00-\x1f\x7f-\x9f\\/:?#@%*]/.test(name)) return null;
  let host;
  try { host = new URL("https://" + name).hostname; } catch { return null; }
  if (host.length > 253 || /\.(localhost|local|localdomain|internal|lan|home|home\.arpa|corp|intranet)$/.test(host)) return null;
  const labels = host.split(".");
  if (labels.length < 2 || !/^(?:[a-z]{2,63}|xn--[a-z0-9-]{2,59})$/.test(labels.at(-1))) return null;
  return labels.every(l => /^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$/.test(l)) ? host : null;
}

export function publicHttps(value) {
  if (typeof value !== "string") return null;
  const url = value.trim();
  const match = /^https:\/\/([a-z0-9.-]+)(?::\d*)?(?:[/?#]|$)/i.exec(url);
  if (!match || !publicHost(match[1]) || /[\s\x00-\x1f\x7f-\x9f\\<>"{}|^\x60]|%(?![\da-f]{2})/i.test(url)) return null;
  try { return new URL(url).port === "0" ? null : url; } catch { return null; }
}

export function validateManifest(raw) {
  function metadata(item) {
    const id = item.id.trim(), name = item.name.trim(), version = item.version.trim();
    check(idPattern.test(id) && name && name.length <= 80 && version && version.length <= 32);
    return {id,name};
  }
  check(raw.formatVersion === 1 && (raw.description == null || typeof raw.description === "string"));
  const {id:repoId,name} = metadata(raw);
  check(Array.isArray(raw.plugins) && raw.plugins.length && raw.plugins.length <= 50);
  const hosts = new Set(), ids = new Set();
  const plugins = raw.plugins.map(item => {
    const info = metadata(item);
    check(!ids.has(info.id) && publicHttps(item.scriptUrl));
    ids.add(info.id);
    check(item.sha256 == null || /^[a-f0-9]{64}$/i.test(item.sha256.trim()));
    check(Array.isArray(item.types) && item.types.length && item.types.every(t => /^(movie|series)$/i.test(t.trim())));
    check(Array.isArray(item.hosts) && item.hosts.length && item.hosts.length <= 10);
    for (const entry of item.hosts) {
      const host = publicHost(entry);
      check(host);
      hosts.add(host);
    }
    return info;
  });
  return {repoId,name,plugins,hosts:[...hosts]};
}

export async function fetchPluginManifest(url) {
  check(publicHttps(url));
  const response = await fetch(url,{credentials:"omit",redirect:"error",cache:"no-store",
    referrerPolicy:"no-referrer",signal:AbortSignal.timeout(8000),headers:{Accept:"application/json"}});
  const reader = response.body.getReader();
  try {
    check(response.ok && !(Number(response.headers.get("content-length")) > manifestLimit));
    check(!/javascript|ecmascript/i.test(response.headers.get("content-type") || ""));
    const decoder = new TextDecoder("utf-8",{fatal:true});
    let size = 0, text = "";
    while (true) {
      const {value,done} = await reader.read();
      if (done) break;
      size += value.byteLength;
      check(size <= manifestLimit);
      text += decoder.decode(value,{stream:true});
    }
    return validateManifest(JSON.parse(text + decoder.decode()));
  } finally {
    await reader.cancel().catch(()=>{});
  }
}

export const tombstone = (repoId,updatedAt) => ({repoId,updatedAt,deleted:true});
export const nextTime = record => Math.max(Date.now(), (record?.updatedAt ?? 0) + 1);
const int = n => Number.isInteger(n) && n >= -2147483648 && n <= 2147483647;

// Kotlin's Json defaults omit default properties. Unknown fields don't participate in ties.
function canonical(r) {
  if (r.deleted) return JSON.stringify(tombstone(r.repoId,r.updatedAt));
  const value = {repoId:r.repoId,updatedAt:r.updatedAt,manifestUrl:r.manifestUrl};
  if (r.enabled === false) value.enabled = false;
  if (r.order) value.order = r.order;
  if (r.acceptedAt != null) value.acceptedAt = r.acceptedAt;
  if (r.plugins?.length) value.plugins = [...r.plugins].sort(byId).map(({pluginId,enabled,order})=>({pluginId,enabled,order}));
  return JSON.stringify(value);
}

export function mergeRecords(records) {
  const winners = new Map();
  for (const row of records) {
    check(typeof row.repoId === "string" && Number.isSafeInteger(row.updatedAt));
    check(row.deleted === undefined || typeof row.deleted === "boolean");
    if (!row.repoId.trim() || (!row.deleted && !publicHttps(row.manifestUrl))) continue;
    const r = row.deleted ? tombstone(row.repoId,row.updatedAt) : {...row};
    if (!r.deleted) {
      check((r.enabled === undefined || typeof r.enabled === "boolean") && (r.order === undefined || int(r.order)));
      check(r.acceptedAt == null || Number.isSafeInteger(r.acceptedAt));
      if (r.plugins !== undefined) {
        check(Array.isArray(r.plugins));
        for (const p of r.plugins) check(typeof p.pluginId === "string" && typeof p.enabled === "boolean" && int(p.order));
        r.plugins = [...r.plugins].sort(byId);
      }
    }
    const old = winners.get(r.repoId);
    if (!old || (compare(r.updatedAt,old.updatedAt) || compare(!!r.deleted,!!old.deleted)
        || compare(canonical(r),canonical(old))) > 0) winners.set(r.repoId,r);
  }
  return [...winners.values()].sort((a,b)=>compare(a.repoId,b.repoId));
}

export function parsePlugins(text) {
  const data = JSON.parse(text);
  check(data.formatVersion === 1 && Array.isArray(data.repositories));
  return {...data,repositories:mergeRecords(data.repositories)};
}

export function serializePlugins(data,now = Date.now()) {
  const repositories = mergeRecords(data.repositories).filter(r => !r.deleted || r.updatedAt >= now-retention);
  return JSON.stringify({...data,formatVersion:1,repositories});
}

export function choices(record,manifest) {
  const saved = new Map((record.plugins || []).map(p=>[p.pluginId,p]));
  manifest?.plugins.forEach(({id},order)=>{
    if (!saved.has(id)) saved.set(id,{pluginId:id,enabled:true,order});
  });
  return [...saved.values()].sort((a,b)=>a.order-b.order);
}

export function pluginEdit(row,preview,records) {
  check(row.repoId===preview.repoId && publicHttps(preview.url));
  check(!records.some(r=>!r.deleted && r.repoId!==row.repoId && r.manifestUrl.trim()===preview.url));
  const consent = !(row.acceptedAt>0) || new URL(row.manifestUrl).host!==new URL(preview.url).host;
  return {consent,record:{...row,manifestUrl:preview.url,updatedAt:nextTime(row),
    acceptedAt:consent ? Date.now() : row.acceptedAt,plugins:choices(row,preview)}};
}
