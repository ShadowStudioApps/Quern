/**
 * Stremio v3 manifest normalization, validation, and Home row catalog rules.
 * Mirrors:
 * - app/src/main/java/com/quern/app/data/addons/StremioAddonClient.kt (normalizeManifestUrl)
 * - app/src/main/java/com/quern/app/domain/model/AddonModels.kt (requiredExtras, defaultHomeExtraArgs, visibilityKey)
 * - app/src/main/java/com/quern/app/data/addons/AddonRepository.kt (planHomeCatalogs duplicate rowId suffixing)
 */

export function normalizeManifestUrl(rawUrl) {
  let cleaned = String(rawUrl ?? "").trim();
  if (!cleaned) return "";
  if (/^stremio:\/\//i.test(cleaned)) {
    cleaned = "https://" + cleaned.slice("stremio://".length);
  }
  if (!/^https?:\/\//i.test(cleaned)) {
    cleaned = "https://" + cleaned;
  }
  if (/\/manifest\.json$/i.test(cleaned)) {
    return cleaned;
  }
  return cleaned.replace(/\/+$/, "") + "/manifest.json";
}

export function extractHost(url) {
  try {
    return new URL(url).host || url;
  } catch {
    return url;
  }
}

/**
 * Validates a Stremio v3 manifest object: must have id, name, version, resources[], types[].
 */
export function validateManifest(obj) {
  if (!obj || typeof obj !== "object" || Array.isArray(obj)) {
    return { valid: false, reason: "Manifest must be a JSON object." };
  }
  if (typeof obj.id !== "string" || !obj.id.trim()) {
    return { valid: false, reason: "Missing manifest id." };
  }
  if (typeof obj.name !== "string" || !obj.name.trim()) {
    return { valid: false, reason: "Missing manifest name." };
  }
  if (typeof obj.version !== "string" || !obj.version.trim()) {
    return { valid: false, reason: "Missing manifest version." };
  }
  if (!Array.isArray(obj.resources)) {
    return { valid: false, reason: "Missing resources array." };
  }
  if (!Array.isArray(obj.types)) {
    return { valid: false, reason: "Missing types array." };
  }
  return { valid: true, manifest: obj };
}

export async function fetchManifestInBrowser(rawUrl, timeoutMs = 8000) {
  const manifestUrl = normalizeManifestUrl(rawUrl);
  if (!manifestUrl) {
    return { ok: false, manifestUrl: "", error: "EMPTY_URL" };
  }
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const resp = await fetch(manifestUrl, {
      method: "GET",
      headers: { Accept: "application/json" },
      signal: controller.signal,
    });
    if (!resp.ok) {
      return { ok: false, manifestUrl, error: `HTTP_${resp.status}` };
    }
    const data = await resp.json();
    const check = validateManifest(data);
    if (!check.valid) {
      return { ok: false, manifestUrl, error: "INVALID_MANIFEST", reason: check.reason };
    }
    return { ok: true, manifestUrl, manifest: check.manifest };
  } catch (err) {
    return {
      ok: false,
      manifestUrl,
      error: err?.name === "AbortError" ? "TIMEOUT" : "FETCH_FAILED",
    };
  } finally {
    clearTimeout(timer);
  }
}

/**
 * Exact mirror of CatalogDefinition.requiredExtras (AddonModels.kt:59-67).
 */
export function getRequiredExtras(catalog) {
  const extra = Array.isArray(catalog?.extra) ? catalog.extra : [];
  const extraRequired = Array.isArray(catalog?.extraRequired) ? catalog.extraRequired : [];
  const requiredNames = new Set(extraRequired.filter((n) => typeof n === "string"));

  const explicit = extra.filter(
    (e) => e && typeof e === "object" && (e.isRequired === true || requiredNames.has(e.name))
  );
  const explicitNames = new Set(explicit.map((e) => e.name));
  const missingLegacy = extraRequired
    .filter((reqName) => typeof reqName === "string" && !explicitNames.has(reqName))
    .map((name) => ({ name, isRequired: true, options: null }));

  return [...explicit, ...missingLegacy];
}

/**
 * Exact mirror of CatalogDefinition.defaultHomeExtraArgs (AddonModels.kt:74-85).
 * Returns `{}` if no extra is required, `{ name: firstOption }` if every required extra
 * (excluding free-text `search`) has non-empty options, or `null` if the catalog stays off Home.
 */
export function defaultHomeExtraArgs(catalog) {
  const req = getRequiredExtras(catalog);
  if (req.length === 0) return {};
  if (req.some((e) => String(e.name || "").toLowerCase() === "search")) return null;
  const resolved = {};
  for (const extraItem of req) {
    const opts = Array.isArray(extraItem.options) ? extraItem.options : [];
    const firstOpt = opts.find((o) => typeof o === "string" && o.trim().length > 0)?.trim();
    if (!firstOpt) return null;
    resolved[extraItem.name] = firstOpt;
  }
  return resolved;
}

export function isHomeEligibleCatalog(catalog) {
  return defaultHomeExtraArgs(catalog) !== null;
}

/**
 * Exact mirror of CatalogDefinition.visibilityKey (AddonModels.kt:90).
 */
export function catalogVisibilityKey(addonId, catalog) {
  return `${addonId}_${catalog.type}_${catalog.id}`;
}

/**
 * Classifies keys in `homeRowOrder` that the website cannot resolve from addon manifests
 * so they remain visible as read-only rows and keep their exact order.
 */
export function classifySpecialRowKey(key) {
  if (typeof key !== "string") return "unknown";
  if (key.startsWith("tmdb_")) return "tmdb";
  if (key.startsWith("server_")) return "server";
  if (key.startsWith("collection_")) return "collection";
  return "unknown";
}

/**
 * Builds the ordered list of Home rows from enabled addons' fetched manifests + `homeRowOrder`
 * + `hiddenCatalogKeys`.
 *
 * Returns:
 * - `catalogRows`: all Home-eligible addon catalogs (visible or hidden), with `rowId`, `visibilityKey`,
 *   `addonName`, `catalogName`, `type`, `optionLabel`, `hidden`.
 * - `orderedRows`: rows in effective `homeRowOrder` order (resolved catalogs + preserved read-only
 *   tmdb/server/collection/unknown keys, followed by any remaining resolved catalogs in default order).
 */
export function buildHomeRowsModel(addons, manifestsByUrl, hiddenCatalogKeys, homeRowOrder) {
  const hiddenSet = new Set(hiddenCatalogKeys || []);
  const usedRowIds = new Set();
  const catalogRows = [];

  for (const addon of addons || []) {
    if (addon.enabled === false) continue;
    const manifest = manifestsByUrl.get(addon.manifestUrl);
    if (!manifest || !Array.isArray(manifest.catalogs)) continue;
    for (const cat of manifest.catalogs) {
      if (!cat || typeof cat.type !== "string" || typeof cat.id !== "string") continue;
      const extraArgs = defaultHomeExtraArgs(cat);
      if (extraArgs === null) continue;
      const visKey = catalogVisibilityKey(manifest.id, cat);
      let rowId = visKey;
      if (usedRowIds.has(rowId)) {
        let suffix = 2;
        while (usedRowIds.has(`${visKey}#${suffix}`)) suffix++;
        rowId = `${visKey}#${suffix}`;
      }
      usedRowIds.add(rowId);

      const firstOptionLabel = Object.values(extraArgs).find((v) => v && v.trim()) || "";
      catalogRows.push({
        kind: "catalog",
        rowId,
        visibilityKey: visKey,
        addonName: manifest.name || addon.name || extractHost(addon.manifestUrl),
        catalogName: (typeof cat.name === "string" && cat.name.trim()) ? cat.name.trim() : cat.id,
        type: cat.type,
        optionLabel: firstOptionLabel,
        hidden: hiddenSet.has(visKey),
      });
    }
  }

  const byRowId = new Map(catalogRows.map((r) => [r.rowId, r]));
  const orderedRows = [];
  const seen = new Set();

  for (const key of homeRowOrder || []) {
    if (!key || seen.has(key)) continue;
    seen.add(key);
    const resolved = byRowId.get(key);
    if (resolved) {
      orderedRows.push(resolved);
    } else {
      orderedRows.push({
        kind: "readonly",
        rowId: key,
        specialType: classifySpecialRowKey(key),
      });
    }
  }

  for (const row of catalogRows) {
    if (!seen.has(row.rowId)) {
      seen.add(row.rowId);
      orderedRows.push(row);
    }
  }

  return { catalogRows, orderedRows };
}

export function configureUrl(url,manifest) {
  return manifest?.behaviorHints?.configurable === true ? configTarget(url) : null;
}

export function configTarget(url) {
  try {
    const base = new URL(normalizeManifestUrl(url));
    if (base.protocol !== "https:" || base.username || base.password) return null;
    base.pathname = base.pathname.replace(/\/manifest\.json$/i,"/configure");
    base.search = base.hash = "";
    return base.href;
  } catch { return null; }
}

export function replaceAddon(state,original,result,manifests) {
  const {manifestUrl,manifest} = result;
  if (!result.ok || !validateManifest(manifest).valid || !state.addons.some(a=>a.manifestUrl===original))
    throw new Error("Invalid or stale edit");
  if (state.addons.some(a=>a.manifestUrl!==original && normalizeManifestUrl(a.manifestUrl)===manifestUrl))
    throw new Error("Duplicate URL");
  const addons = state.addons.map(a=>a.manifestUrl===original ? {...a,manifestUrl,name:manifest.name} : a);
  const old = manifests.get(original);
  const affected = [old?.id,manifest.id].filter(Boolean);
  const valid = new Set();
  for (const a of addons) {
    const m = a.manifestUrl===manifestUrl ? manifest : manifests.get(a.manifestUrl);
    // An unavailable sibling may share this ID and own a hidden key.
    if (!m) return {...state,addons};
    for (const c of m.catalogs || []) valid.add(catalogVisibilityKey(m.id,c));
  }
  const keep = key => valid.has(key) || !affected.some(id=>key.startsWith(id+"_"));
  return {...state,addons,hiddenCatalogKeys:state.hiddenCatalogKeys.filter(keep),
    homeRowOrder:state.homeRowOrder.filter(k=>k.startsWith("collection_") || keep(k.split("#")[0]))};
}
