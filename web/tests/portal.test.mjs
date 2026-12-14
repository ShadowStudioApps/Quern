import test from "node:test";
import assert from "node:assert/strict";

import { pageFor } from "../js/portal.js";
import { configureUrl, replaceAddon } from "../js/addons.js";
import { pluginEdit } from "../js/plugins.js";
import { deleteAccount, saveSession } from "../js/supabase.js";

function makeMemoryStorage() {
  const map = new Map();
  return {
    getItem: (k) => (map.has(k) ? map.get(k) : null),
    setItem: (k, v) => map.set(k, String(v)),
    removeItem: (k) => map.delete(k),
    clear: () => map.clear(),
    get size() {
      return map.size;
    },
  };
}

test("pageFor: maps known pages, maps legacy security to password, and falls back to overview", () => {
  assert.equal(pageFor("overview"), "overview");
  assert.equal(pageFor("addons"), "addons");
  assert.equal(pageFor("plugins"), "plugins");
  assert.equal(pageFor("home"), "home");
  assert.equal(pageFor("collections"), "collections");
  assert.equal(pageFor("profiles"), "profiles");
  assert.equal(pageFor("devices"), "devices");
  assert.equal(pageFor("password"), "password");
  assert.equal(pageFor("delete"), "delete");
  assert.equal(pageFor("progress"), "progress");
  assert.equal(pageFor("saved"), "saved");
  assert.equal(pageFor("servers"), "servers");
  assert.equal(pageFor("tv"), "tv");
  assert.equal(pageFor("phone"), "phone");

  // Legacy /account/security alias -> password
  assert.equal(pageFor("security"), "password");

  // Unknown / empty / prototype keys -> overview
  assert.equal(pageFor(undefined), "overview");
  assert.equal(pageFor(""), "overview");
  assert.equal(pageFor("unknown-page"), "overview");
  assert.equal(pageFor("toString"), "overview");
});

test("configureUrl: only when behaviorHints.configurable === true, https only, correct /configure path", () => {
  const configurable = { behaviorHints: { configurable: true } };
  assert.equal(
    configureUrl("https://example.com/addon/manifest.json", configurable),
    "https://example.com/addon/configure"
  );
  assert.equal(
    configureUrl("https://example.com/addon/manifest.json?foo=1#bar", configurable),
    "https://example.com/addon/configure"
  );
  assert.equal(
    configureUrl("stremio://example.com/addon", configurable),
    "https://example.com/addon/configure"
  );

  // Non-configurable or missing behaviorHints -> null
  assert.equal(configureUrl("https://example.com/manifest.json", { behaviorHints: { configurable: false } }), null);
  assert.equal(configureUrl("https://example.com/manifest.json", { behaviorHints: { configurable: "true" } }), null);
  assert.equal(configureUrl("https://example.com/manifest.json", {}), null);
  assert.equal(configureUrl("https://example.com/manifest.json", null), null);

  // HTTP or credentials in URL -> null
  assert.equal(configureUrl("http://example.com/manifest.json", configurable), null);
  assert.equal(configureUrl("https://user:pass@example.com/manifest.json", configurable), null);
});

test("replaceAddon: keeps position, enabled state, and still-existing hidden catalogs; rejects stale edits", () => {
  const urlA = "https://example.com/a/manifest.json";
  const urlB = "https://example.com/b/manifest.json";
  const urlBNew = "https://example.com/b-v2/manifest.json";

  const manifestA = {
    id: "com.example.a",
    name: "Addon A",
    version: "1.0.0",
    resources: ["catalog"],
    types: ["movie"],
    catalogs: [{ type: "movie", id: "top" }],
  };
  const manifestBOld = {
    id: "com.example.b",
    name: "Addon B",
    version: "1.0.0",
    resources: ["catalog"],
    types: ["movie"],
    catalogs: [
      { type: "movie", id: "kept" },
      { type: "movie", id: "removed" },
    ],
  };
  const manifestBNew = {
    id: "com.example.b",
    name: "Addon B v2",
    version: "2.0.0",
    resources: ["catalog"],
    types: ["movie"],
    catalogs: [
      { type: "movie", id: "kept" },
      { type: "movie", id: "added" },
    ],
  };
  const manifests = new Map([
    [urlA, manifestA],
    [urlB, manifestBOld],
  ]);

  const state = {
    formatVersion: 1,
    addons: [
      { manifestUrl: urlA, name: "Addon A", enabled: true, order: 0 },
      { manifestUrl: urlB, name: "Addon B", enabled: false, order: 1, customField: "keep" },
    ],
    hiddenCatalogKeys: [
      "com.example.a_movie_top",
      "com.example.b_movie_kept",
      "com.example.b_movie_removed",
    ],
    homeRowOrder: [
      "tmdb_trending_movies",
      "collection_xyz",
      "com.example.b_movie_kept",
      "com.example.b_movie_removed",
      "com.example.a_movie_top",
    ],
  };

  const next = replaceAddon(
    state,
    urlB,
    { ok: true, manifestUrl: urlBNew, manifest: manifestBNew },
    manifests
  );

  // Position (index 1), enabled (false), and unknown fields preserved
  assert.equal(next.addons.length, 2);
  assert.equal(next.addons[0].manifestUrl, urlA);
  assert.equal(next.addons[1].manifestUrl, urlBNew);
  assert.equal(next.addons[1].name, "Addon B v2");
  assert.equal(next.addons[1].enabled, false);
  assert.equal(next.addons[1].order, 1);
  assert.equal(next.addons[1].customField, "keep");

  // Still-existing hidden catalogs kept; removed catalog pruned
  assert.deepEqual(next.hiddenCatalogKeys, [
    "com.example.a_movie_top",
    "com.example.b_movie_kept",
  ]);
  // Special rows + still-existing rows kept; removed catalog pruned
  assert.deepEqual(next.homeRowOrder, [
    "tmdb_trending_movies",
    "collection_xyz",
    "com.example.b_movie_kept",
    "com.example.a_movie_top",
  ]);

  // Stale edit (original URL no longer in state) is rejected
  assert.throws(
    () =>
      replaceAddon(
        state,
        "https://example.com/missing/manifest.json",
        { ok: true, manifestUrl: urlBNew, manifest: manifestBNew },
        manifests
      ),
    /Invalid or stale edit/
  );

  // Duplicate URL matching another addon is rejected
  assert.throws(
    () =>
      replaceAddon(
        state,
        urlB,
        { ok: true, manifestUrl: urlA, manifest: manifestA },
        manifests
      ),
    /Duplicate URL/
  );
});

test("pluginEdit: keeps order, enabled state and choices; asks for consent again when host changes", () => {
  const row = {
    repoId: "example.repo",
    manifestUrl: "https://one.example.com/plugins.json",
    enabled: false,
    order: 2,
    acceptedAt: 1_700_000_000_000,
    updatedAt: 1_700_000_000_000,
    plugins: [
      { pluginId: "p1", enabled: false, order: 0 },
      { pluginId: "p2", enabled: true, order: 1 },
    ],
  };

  // Same host -> no re-consent needed; keeps acceptedAt, order, enabled, and existing choices + adds p3
  const sameHost = pluginEdit(
    row,
    {
      repoId: "example.repo",
      url: "https://one.example.com/v2/plugins.json",
      plugins: [{ id: "p1" }, { id: "p2" }, { id: "p3" }],
    },
    [row]
  );
  assert.equal(sameHost.consent, false);
  assert.equal(sameHost.record.acceptedAt, row.acceptedAt);
  assert.equal(sameHost.record.order, 2);
  assert.equal(sameHost.record.enabled, false);
  assert.equal(sameHost.record.manifestUrl, "https://one.example.com/v2/plugins.json");
  assert.deepEqual(sameHost.record.plugins, [
    { pluginId: "p1", enabled: false, order: 0 },
    { pluginId: "p2", enabled: true, order: 1 },
    { pluginId: "p3", enabled: true, order: 2 },
  ]);

  // Different host -> requires consent again and refreshes acceptedAt
  const diffHost = pluginEdit(
    row,
    {
      repoId: "example.repo",
      url: "https://two.example.com/plugins.json",
      plugins: [{ id: "p1" }, { id: "p2" }],
    },
    [row]
  );
  assert.equal(diffHost.consent, true);
  assert.ok(diffHost.record.acceptedAt > row.acceptedAt);
  assert.equal(diffHost.record.order, 2);
  assert.equal(diffHost.record.enabled, false);
  assert.deepEqual(diffHost.record.plugins, row.plugins);

  // Mismatched repoId rejected
  assert.throws(() =>
    pluginEdit(
      row,
      { repoId: "other.repo", url: "https://two.example.com/plugins.json", plugins: [] },
      [row]
    )
  );
});

test("deleteAccount: calls RPC with POST and clears sessionStorage; refuses on email mismatch", async () => {
  const prevStorage = globalThis.sessionStorage;
  const storage = makeMemoryStorage();
  globalThis.sessionStorage = storage;

  try {
    const session = {
      accessToken: "tok",
      refreshToken: "ref",
      userId: "user-123",
      email: "owner@example.com",
      signedInAt: "2026-12-14T00:00:00Z",
    };
    saveSession(session);
    assert.equal(storage.size, 1);

    let called = false;
    await assert.rejects(
      () =>
        deleteAccount(session, "wrong@example.com", async () => {
          called = true;
          return { ok: true, status: 200 };
        }),
      /Account mismatch/
    );
    assert.equal(called, false);
    assert.equal(storage.size, 1);

    // Matching email sends POST /rest/v1/rpc/quern_delete_my_account and clears sessionStorage
    let reqUrl = "";
    let reqOpts = null;
    await deleteAccount(session, "owner@example.com", async (url, opts) => {
      reqUrl = url;
      reqOpts = opts;
      return { ok: true, status: 204 };
    });
    assert.equal(reqUrl, "/rest/v1/rpc/quern_delete_my_account");
    assert.equal(reqOpts.method, "POST");
    assert.equal(reqOpts.body, "{}");
    assert.equal(reqOpts.redirect, "error");
    assert.equal(storage.size, 0);
  } finally {
    globalThis.sessionStorage = prevStorage;
  }
});
