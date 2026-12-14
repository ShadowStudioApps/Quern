import { ConflictError, defaultSyncTransport } from "./sync.js";

function check(ok) {
  if (!ok) throw new Error("Invalid collections");
}

export function parseCollections(text) {
  check(typeof text === "string" && text.length <= 250000);
  const data = JSON.parse(text);
  check(data?.version === 1 && Array.isArray(data.collections) && data.collections.length <= 100);
  const sets = new Set(), folders = new Set();
  function validate(item, title, ids) {
    check(typeof item?.id === "string" && /^[\w-]{1,64}$/.test(item.id) && !ids.has(item.id));
    ids.add(item.id);
    check(typeof title === "string" && title.trim() && title.length <= 120);
  }
  for (const set of data.collections) {
    validate(set, set?.name, sets);
    if (set.pinned === undefined) set.pinned = false;
    if (set.folders === undefined) set.folders = [];
    check(typeof set.pinned === "boolean" && Array.isArray(set.folders) && set.folders.length <= 100);
    for (const f of set.folders) {
      validate(f, f?.title, folders);
      check(typeof f.sourceId === "string");
      if (f.source === "CATALOG") check(f.sourceId.trim() && f.sourceId.length <= 512 && !/:\/\/|[?@]/.test(f.sourceId));
      else check(["DISCOVER","LIST"].includes(f.source) && /^\d+$/.test(f.sourceId) && +f.sourceId > 0 && +f.sourceId <= 2147483647);
    }
  }
  return data;
}

export function serializeCollections(data) {
  return JSON.stringify(parseCollections(JSON.stringify(data)));
}

// A first link keeps local-only sets. Later revisions are complete snapshots.
export function mergeCollections(local, incoming, firstLink = false) {
  if (!firstLink) return incoming;
  const ids = new Set(incoming.collections.map(c => c.id));
  return {...incoming, collections:[...incoming.collections, ...local.collections.filter(c => !ids.has(c.id))].slice(0,100)};
}

export function sectionFromRow(row) {
  if (!row) return {revision:0, data:{version:1, collections:[]}};
  check(!row.encrypted && Number.isSafeInteger(+row.revision) && +row.revision > 0);
  return {revision:+row.revision, data:parseCollections(row.payload)};
}

export function editCollection(data, {setId, folderId, action, value, target}) {
  const copy = structuredClone(data);
  const set = copy.collections.find(s => s.id === setId);
  if (!set) throw new ConflictError();
  const list = folderId ? set.folders : copy.collections;
  const from = list.findIndex(s => s.id === (folderId || setId));
  if (from < 0) throw new ConflictError();
  if (action === "delete") list.splice(from,1);
  else if (action === "move") {
    const to = list.findIndex(s => s.id === target);
    if (to < 0) throw new ConflictError();
    list.splice(to,0,...list.splice(from,1));
  } else if (action === "pin" && !folderId) set.pinned = value;
  else if (action === "rename") list[from][folderId ? "title" : "name"] = value.trim();
  else throw new Error("Invalid edit");
  return copy;
}

export async function saveCollection(userId, section, edit, transport = defaultSyncTransport) {
  let current = section;
  for (let attempt=0; attempt<2; attempt++) {
    const data = editCollection(current.data, edit);
    try {
      const revision = await transport.patchSectionRow(userId, "collections", current.revision, serializeCollections(data), false);
      return {revision,data};
    } catch (error) {
      if (!(error instanceof ConflictError) || attempt) throw error;
      current = sectionFromRow(await transport.fetchSectionRow(userId, "collections"));
    }
  }
}
