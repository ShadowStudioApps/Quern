import test from "node:test";
import assert from "node:assert/strict";

import {
  KDF_ITERATIONS,
  b64urlEncode,
  decryptPayload,
  deriveKeys,
  encryptPayload,
  normalizeEmail,
} from "../js/crypto.js";
import {
  buildHomeRowsModel,
  catalogVisibilityKey,
  defaultHomeExtraArgs,
  extractHost,
  normalizeManifestUrl,
  validateManifest,
} from "../js/addons.js";
import {
  ConflictError,
  UndecryptableError,
  changePasswordReencryptAll,
  loadAddonsSection,
  parseAddonsPayload,
  saveAddonsWithTransform,
  serializeAddonsPayload,
} from "../js/sync.js";

// Shared fixed vectors — mirrored identically in AccountCryptoWebParityTest.kt
const VECTOR_EMAIL = "  Test.User@Example.COM ";
const VECTOR_PASSWORD = "correct-horse-battery-staple";
const EXPECTED_AUTH_SECRET = "p4aIh_uAvziS32TpcNF_8Ge2PZxLVlTsJnataB_yyi8";
const EXPECTED_ENC_KEY_B64 = "QjSjSsypQooBMD1g5gszAjeEKz947Cd1nKkd39F9XW4";
const FIXED_IV = new Uint8Array([1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12]);
const SAMPLE_ADDONS_JSON = JSON.stringify({
  formatVersion: 1,
  addons: [
    {
      manifestUrl: "https://example.com/manifest.json",
      name: "Example Addon",
      enabled: true,
      order: 0,
    },
  ],
  hiddenCatalogKeys: ["com.example.addon_movie_top"],
  homeRowOrder: [
    "com.example.addon_movie_top",
    "tmdb_trending_movies",
    "server_srv1_latest",
  ],
});
const EXPECTED_SEALED_PAYLOAD =
  "v1.AQIDBAUGBwgJCgsM.2SeNacb4tlaBqGXODsxcerFUBCPcxjSe2jhpwLeSXaH5ISNEkq9zypZ6KrAbI5dpAfDZryXBaR2B_72IqwhrNAmHhfwfTEiJzewcFVCBdw-QpJKnpWSQFvHJwyjeDhOd3wJq3jbdf9okp9R6gMpMUWvrZkRF4lggrjbPvoAifZLw9CrZHLT5jL_nvrxsRpeGNb4wCw9v7MnATfwVOsaIK5iQvE1bJMnII8WPVw29Tb34OgEXmk9ZCrNiZuL8Y8pcUTayqoDunfw6fjpupV-h1DX0aR7HieasrYRJFqMYxKObf5AeoCLNBP-XNouNYoUeXACA99svISMErzRExtw7eNzi6KiEZ_iqRn50dJpAZixZAw4xBx2fFbqDIQs4ERaXpQ";

test("crypto: deriveKeys matches fixed Android AccountCrypto vector", async () => {
  assert.equal(KDF_ITERATIONS, 600_000);
  assert.equal(normalizeEmail(VECTOR_EMAIL), "test.user@example.com");

  const keys = await deriveKeys(VECTOR_EMAIL, VECTOR_PASSWORD);
  assert.equal(keys.authSecret, EXPECTED_AUTH_SECRET);
  assert.equal(b64urlEncode(keys.encKeyBytes), EXPECTED_ENC_KEY_B64);
  assert.equal(keys.encKeyBytes.length, 32);

  // Deterministic encryption matches fixed vector byte-for-byte
  const sealed = await encryptPayload(SAMPLE_ADDONS_JSON, keys.encKeyBytes, FIXED_IV);
  assert.equal(sealed, EXPECTED_SEALED_PAYLOAD);

  // Decryption round-trip
  const decrypted = await decryptPayload(EXPECTED_SEALED_PAYLOAD, keys.encKeyBytes);
  assert.equal(decrypted, SAMPLE_ADDONS_JSON);

  // Wrong key returns null
  const wrongKey = new Uint8Array(32).fill(9);
  assert.equal(await decryptPayload(EXPECTED_SEALED_PAYLOAD, wrongKey), null);
});

test("addons: URL normalization, manifest validation, and Home eligibility mirror Android", () => {
  assert.equal(
    normalizeManifestUrl("stremio://example.com/addon"),
    "https://example.com/addon/manifest.json"
  );
  assert.equal(
    normalizeManifestUrl("example.com/manifest.json"),
    "https://example.com/manifest.json"
  );
  assert.equal(extractHost("https://example.com/secret-token/manifest.json"), "example.com");

  assert.equal(
    validateManifest({
      id: "com.example.addon",
      name: "Example",
      version: "1.0.0",
      resources: ["catalog", "stream"],
      types: ["movie"],
    }).valid,
    true
  );
  assert.equal(validateManifest({ id: "x", name: "x" }).valid, false);

  assert.equal(
    catalogVisibilityKey("com.example.addon", { type: "movie", id: "top" }),
    "com.example.addon_movie_top"
  );

  // No required extras -> eligible
  assert.deepEqual(defaultHomeExtraArgs({ type: "movie", id: "top", extra: [] }), {});
  // Required search -> off Home
  assert.equal(
    defaultHomeExtraArgs({
      type: "movie",
      id: "search",
      extra: [{ name: "search", isRequired: true }],
    }),
    null
  );
  // Required extra with options -> eligible with first option
  assert.deepEqual(
    defaultHomeExtraArgs({
      type: "movie",
      id: "genre",
      extra: [{ name: "genre", isRequired: true, options: ["Action", "Drama"] }],
    }),
    { genre: "Action" }
  );
  // Legacy extraRequired without options -> off Home
  assert.equal(
    defaultHomeExtraArgs({
      type: "movie",
      id: "legacy",
      extra: [],
      extraRequired: ["genre"],
    }),
    null
  );

  // Home rows preserve tmdb_*, server_*, collection_*, and unknown keys in place
  const manifests = new Map([
    [
      "https://example.com/manifest.json",
      {
        id: "com.example.addon",
        name: "Example",
        version: "1.0.0",
        resources: ["catalog"],
        types: ["movie"],
        catalogs: [
          { type: "movie", id: "top", name: "Top Movies" },
          { type: "movie", id: "search", extra: [{ name: "search", isRequired: true }] },
        ],
      },
    ],
  ]);
  const model = buildHomeRowsModel(
    [{ manifestUrl: "https://example.com/manifest.json", name: "Example", enabled: true, order: 0 }],
    manifests,
    ["com.example.addon_movie_top"],
    ["tmdb_trending_movies", "server_srv1_latest", "collection_abc", "com.example.addon_movie_top"]
  );
  assert.equal(model.catalogRows.length, 1);
  assert.equal(model.catalogRows[0].hidden, true);
  assert.deepEqual(
    model.orderedRows.map((r) => (r.kind === "readonly" ? `${r.specialType}:${r.rowId}` : r.rowId)),
    [
      "tmdb:tmdb_trending_movies",
      "server:server_srv1_latest",
      "collection:collection_abc",
      "com.example.addon_movie_top",
    ]
  );
});

test("sync: preserves unknown fields, retries once on conflict, and never overwrites undecryptable data", async () => {
  const key = new Uint8Array(32).fill(7);
  const rawWithUnknown = JSON.stringify({
    formatVersion: 1,
    futureFlag: "keep-me",
    addons: [
      {
        manifestUrl: "https://example.com/manifest.json",
        name: "Example",
        enabled: true,
        order: 0,
        futureAddonField: 42,
      },
    ],
    hiddenCatalogKeys: [],
    homeRowOrder: [],
  });
  const parsed = parseAddonsPayload(rawWithUnknown);
  const roundTripped = JSON.parse(serializeAddonsPayload(parsed));
  assert.equal(roundTripped.futureFlag, "keep-me");
  assert.equal(roundTripped.addons[0].futureAddonField, 42);

  // Conflict retry once succeeds
  let serverRev = 3;
  let serverCipher = await encryptPayload(rawWithUnknown, key);
  let patchCalls = 0;
  const transport = {
    async fetchSectionRow() {
      return { section: "addons", revision: serverRev, encrypted: true, payload: serverCipher };
    },
    async patchSectionRow(_uid, _sec, expectedRev, payload) {
      patchCalls++;
      if (expectedRev !== serverRev) throw new ConflictError();
      serverRev += 1;
      serverCipher = payload;
      return serverRev;
    },
    async insertSectionRow() {
      throw new Error("unexpected insert");
    },
  };

  // Client thinks revision is stale (2 instead of 3)
  const res = await saveAddonsWithTransform({
    userId: "u1",
    encKeyBytes: key,
    currentRevision: 2,
    currentState: parsed,
    readable: true,
    applyChange: (cur) => ({
      ...cur,
      addons: cur.addons.map((a) => ({ ...a, enabled: false })),
    }),
    transport,
  });
  assert.equal(res.status, "saved");
  assert.equal(res.revision, 4);
  assert.equal(patchCalls, 2);
  assert.equal(res.state.addons[0].enabled, false);
  assert.equal(res.state.raw.futureFlag, "keep-me");

  // Undecryptable section refuses to write
  const badKey = new Uint8Array(32).fill(1);
  const loadedBad = await loadAddonsSection("u1", badKey, transport);
  assert.equal(loadedBad.readable, false);
  assert.equal(loadedBad.undecryptable, true);
  await assert.rejects(
    () =>
      saveAddonsWithTransform({
        userId: "u1",
        encKeyBytes: badKey,
        currentRevision: loadedBad.revision,
        currentState: loadedBad.state,
        readable: loadedBad.readable,
        applyChange: (s) => s,
        transport,
      }),
    UndecryptableError
  );
});

test("sync: changePasswordReencryptAll re-encrypts all encrypted rows before updating password, and aborts if old key fails", async () => {
  const oldKey = new Uint8Array(32).fill(3);
  const newKey = new Uint8Array(32).fill(4);
  const rows = [
    {
      section: "addons",
      revision: 5,
      encrypted: true,
      payload: await encryptPayload(SAMPLE_ADDONS_JSON, oldKey),
    },
    {
      section: "profiles",
      revision: 2,
      encrypted: false,
      payload: JSON.stringify({ formatVersion: 1, profiles: [] }),
    },
  ];
  let passwordUpdatedTo = null;
  const transport = {
    async fetchAllRows() {
      return rows.map((r) => ({ ...r }));
    },
    async patchSectionRow(_uid, sec, expectedRev, payload) {
      const target = rows.find((r) => r.section === sec);
      if (!target || target.revision !== expectedRev) throw new ConflictError();
      target.payload = payload;
      target.revision += 1;
      return target.revision;
    },
    async updatePassword(secret) {
      passwordUpdatedTo = secret;
    },
  };

  // Wrong old key aborts without modifying anything
  await assert.rejects(
    () =>
      changePasswordReencryptAll({
        userId: "u1",
        oldEncKeyBytes: new Uint8Array(32).fill(9),
        newEncKeyBytes: newKey,
        newAuthSecret: "new-secret",
        transport,
      }),
    UndecryptableError
  );
  assert.equal(passwordUpdatedTo, null);
  assert.equal(rows[0].revision, 5);

  // Correct old key re-encrypts encrypted rows and updates password
  const out = await changePasswordReencryptAll({
    userId: "u1",
    oldEncKeyBytes: oldKey,
    newEncKeyBytes: newKey,
    newAuthSecret: "new-secret",
    transport,
  });
  assert.equal(out.reencryptedCount, 1);
  assert.equal(passwordUpdatedTo, "new-secret");
  assert.equal(rows[0].revision, 6);
  assert.equal(await decryptPayload(rows[0].payload, newKey), SAMPLE_ADDONS_JSON);
});
