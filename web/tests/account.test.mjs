import test from "node:test";
import assert from "node:assert/strict";

import { decryptPayload, encryptPayload } from "../js/crypto.js";
import { ConflictError, UndecryptableError } from "../js/sync.js";
import { updateUserPassword } from "../js/supabase.js";
import {
  editSection, enableServer, loadLibrary, removeItem, removeServer, sectionView, setSetting, updateStats,
} from "../js/account-data.js";

const key = new Uint8Array(32).fill(7);

async function row(section, data, encrypted) {
  const text = JSON.stringify(data);
  return {section, revision:1, encrypted, payload:encrypted ? await encryptPayload(text, key) : text};
}

async function open(stored) {
  return JSON.parse(stored.encrypted ? await decryptPayload(stored.payload, key) : stored.payload);
}

function server(rows) {
  const map = new Map(rows.map(r => [r.section, {...r}]));
  return {
    map,
    writes: 0,
    beforeWrite: null,
    async fetchSectionRow(user, section) { return map.has(section) ? {...map.get(section)} : null; },
    async patchSectionRow(user, section, revision, payload, encrypted) {
      if (this.beforeWrite) { const run = this.beforeWrite; this.beforeWrite = null; await run(); }
      const current = map.get(section);
      if (!current || current.revision !== revision) throw new ConflictError();
      this.writes++;
      map.set(section, {section, revision:revision + 1, payload, encrypted});
      return revision + 1;
    },
  };
}

const secrets = {
  formatVersion: 1,
  debrid: {REAL_DEBRID: "key-value"},
  servers: [
    {id: "a", name: "Home", type: "JELLYFIN", baseUrl: "http://192.168.1.10:8096", username: "u", password: "p", token: "t", enabled: true},
    {id: "b", name: "Cabin", type: "PLEX", baseUrl: "http://192.168.1.11:32400", token: "t2", enabled: true, extra: 1},
  ],
  tmdb: {apiKey: "", language: "ar-SA"},
  trakt: {clientId: "c"},
  profilePins: {main: "hash"},
  future: {kept: true},
};

test("server edits change one server and leave every other secret alone", async () => {
  const stub = server([await row("secrets", secrets, true)]);
  await editSection({userId: "u", section: "secrets", key, change: enableServer("a", false), transport: stub});
  let saved = await open(stub.map.get("secrets"));
  assert.equal(stub.map.get("secrets").encrypted, true);
  assert.deepEqual(saved, {...secrets, servers: [{...secrets.servers[0], enabled: false}, secrets.servers[1]]});

  await editSection({userId: "u", section: "secrets", key, change: removeServer("a"), transport: stub});
  saved = await open(stub.map.get("secrets"));
  assert.deepEqual(saved, {...secrets, servers: [secrets.servers[1]]});
});

test("the page never receives server passwords, tokens or full addresses", async () => {
  const library = await loadLibrary([await row("secrets", secrets, true)], key);
  assert.deepEqual(library.secrets.data[0], {id: "a", name: "Home", type: "JELLYFIN", host: "192.168.1.10:8096", enabled: true});
  assert.equal(library.progress.status, "missing");
});

const item = {profileId: "main", contentId: "tt1", title: "One", updatedAt: 5000};

test("removing an item leaves a newer tombstone and keeps the rest", async () => {
  const other = {profileId: "kid", contentId: "tt1", title: "One", updatedAt: 10};
  const stub = server([await row("progress", {formatVersion: 1, items: [item, other]}, true)]);
  await editSection({userId: "u", section: "progress", key, change: removeItem(item, 1000), transport: stub});
  assert.deepEqual((await open(stub.map.get("progress"))).items,
    [{profileId: "main", contentId: "tt1", updatedAt: 5001, deleted: true}, other]);
});

test("an item that changed on another device is not removed", async () => {
  const stub = server([await row("favorites", {formatVersion: 1, items: [{...item, updatedAt: 9000}]}, false)]);
  await assert.rejects(editSection({userId: "u", section: "favorites", key, change: removeItem(item), transport: stub}), ConflictError);
  assert.equal(stub.writes, 0);
});

test("a write that loses the race is redone on the newer copy", async () => {
  const stub = server([await row("settings_tv", {formatVersion: 1, values: {hideRemux: false, sourceOrder: ["x"]}}, false)]);
  stub.beforeWrite = async () => stub.map.set("settings_tv",
    {...await row("settings_tv", {formatVersion: 1, values: {hideRemux: false, sourceOrder: ["y"]}}, false), revision: 2});
  await editSection({userId: "u", section: "settings_tv", key, change: setSetting("hideRemux", true), transport: stub});
  assert.deepEqual((await open(stub.map.get("settings_tv"))).values, {hideRemux: true, sourceOrder: ["y"]});
});

test("AMOLED is stamped so the app accepts it", async () => {
  const stub = server([await row("settings_phone", {formatVersion: 1, values: {}}, false)]);
  await editSection({userId: "u", section: "settings_phone", key, change: setSetting("amoledPureBlack", true), transport: stub});
  assert.deepEqual((await open(stub.map.get("settings_phone"))).values, {amoledPureBlack: true, amoledModeVersion: 1});
});

test("missing, unreadable, newer-format and wrongly stored rows are never written", async () => {
  const wrongKey = new Uint8Array(32).fill(9);
  const cases = [
    [[], key, ConflictError],
    [[await row("secrets", secrets, true)], wrongKey, UndecryptableError],
    [[await row("secrets", secrets, false)], key, UndecryptableError],
    [[await row("secrets", {...secrets, formatVersion: 2}, true)], key, UndecryptableError],
    [[await row("secrets", {formatVersion: 1, servers: "nope"}, true)], key, UndecryptableError],
  ];
  for (const [rows, used, expected] of cases) {
    const stub = server(rows);
    await assert.rejects(editSection({userId: "u", section: "secrets", key: used, change: removeServer("a"), transport: stub}), expected);
    assert.equal(stub.writes, 0);
  }
});

test("overview counts follow an edited section", () => {
  const stats = {progress: 2, saved: 3, completed: 1};
  updateStats(stats, "progress", sectionView("progress", {items: [
    {profileId: "main", contentId: "a", positionMs: 10, durationMs: 100},
    {profileId: "main", contentId: "b", deleted: true}]}));
  updateStats(stats, "favorites", {status: "unreadable"});
  assert.deepEqual(stats, {progress: 1, saved: 3, completed: 0});
});

test("reusing the old password is recognised, so the reset page can treat it as done", async () => {
  const real = globalThis.fetch;
  globalThis.fetch = async () => new Response(JSON.stringify({error_code: "same_password"}), {status: 422});
  try {
    await assert.rejects(updateUserPassword("token", "secret"), {code: "SAME_PASSWORD"});
  } finally {
    globalThis.fetch = real;
  }
});
