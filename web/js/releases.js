export const repo = "https://github.com/ShadowStudioApps/Quern";
export const latest = repo + "/releases/latest";
const endpoint = "https://api.github.com/repos/ShadowStudioApps/Quern/releases?per_page=10";
const cacheKey = "quern_releases_v1";
const cacheTtlMs = 3 * 60 * 1000;
let request;
let fetchedAt = 0;

export function releases() {
  if (!request || Date.now() - fetchedAt >= cacheTtlMs) {
    fetchedAt = Date.now();
    request = load().catch(() => []);
  }
  return request;
}

async function load() {
  try {
    const cache = JSON.parse(sessionStorage.getItem(cacheKey));
    const age = Date.now() - cache.time;
    if (age >= 0 && age < cacheTtlMs && Array.isArray(cache.items)) {
      fetchedAt = cache.time;
      return cache.items;
    }
  } catch { /* Storage can be disabled. */ }
  const response = await fetch(endpoint, { credentials: "omit", signal: AbortSignal.timeout(8000) });
  if (!response.ok) throw Error("Unavailable");
  const items = (await response.json()).filter(r => !r.draft && r.tag_name && Date.parse(r.published_at))
    .sort((a,b) => Date.parse(b.published_at) - Date.parse(a.published_at)).slice(0,10);
  try { sessionStorage.setItem(cacheKey, JSON.stringify({time: Date.now(), items})); } catch {}
  return items;
}

function apk(release) {
  const asset = release.assets?.find(a => /^Quern-v\d+\.\d+\.\d+-release\.apk$/.test(a.name)
    && a.browser_download_url?.startsWith(repo + "/releases/download/"));
  if (asset) return {url:asset.browser_download_url, version:asset.name.slice(6,-12), date:release.published_at};
}

// A later stable patch must not hide a beta that is still a newer version.
function isNewer(beta, stable) {
  const order = beta.version.localeCompare(stable.version, undefined, {numeric:true});
  return order > 0 || (order === 0 && Date.parse(beta.date) > Date.parse(stable.date));
}

export function downloadOptions(items) {
  const published = (Array.isArray(items) ? items : []).filter(r => !r.draft)
    .sort((a,b) => Date.parse(b.published_at) - Date.parse(a.published_at));
  const stable = published.filter(r => !r.prerelease).map(apk).find(Boolean);
  if (!stable) return {url:latest};

  const beta = published.find(r => r.prerelease);
  if (beta && beta.html_url?.startsWith(repo + "/releases/tag/")) {
    const build = apk(beta);
    if (build && isNewer(build, stable)) return {...stable, beta:{...build, html_url:beta.html_url}};
  }
  return stable;
}

export const windowsRepo = "https://github.com/ShadowStudioApps/Quern-Windows";
export const windowsReleasesUrl = windowsRepo + "/releases";
const windowsEndpoint = "https://api.github.com/repos/ShadowStudioApps/Quern-Windows/releases?per_page=10";
const windowsCacheKey = "quern_windows_releases_v1";
export const windowsSetupPattern = /^Quern-Windows-v\d+\.\d+\.\d+-setup\.exe$/;
let windowsRequest;
let windowsFetchedAt = 0;

export function windowsReleases() {
  if (!windowsRequest || Date.now() - windowsFetchedAt >= cacheTtlMs) {
    windowsFetchedAt = Date.now();
    windowsRequest = loadWindows().catch(() => []);
  }
  return windowsRequest;
}

async function loadWindows() {
  try {
    const cache = JSON.parse(sessionStorage.getItem(windowsCacheKey));
    const age = Date.now() - cache.time;
    if (age >= 0 && age < cacheTtlMs && Array.isArray(cache.items)) {
      windowsFetchedAt = cache.time;
      return cache.items;
    }
  } catch { /* Storage can be disabled. */ }
  const response = await fetch(windowsEndpoint, { credentials: "omit", signal: AbortSignal.timeout(8000) });
  if (!response.ok) throw Error("Unavailable");
  const raw = await response.json();
  if (!Array.isArray(raw)) throw Error("Unavailable");
  const items = raw.filter(r => !r.draft && r.tag_name && Date.parse(r.published_at))
    .sort((a,b) => Date.parse(b.published_at) - Date.parse(a.published_at)).slice(0,10);
  try { sessionStorage.setItem(windowsCacheKey, JSON.stringify({time: Date.now(), items})); } catch {}
  return items;
}

function windowsSetup(release) {
  const asset = release.assets?.find(a => windowsSetupPattern.test(a.name)
    && a.browser_download_url?.startsWith(windowsRepo + "/releases/download/"));
  if (asset) {
    return {
      url: asset.browser_download_url,
      version: asset.name.slice("Quern-Windows-".length, -"-setup.exe".length),
      date: release.published_at,
      prerelease: Boolean(release.prerelease)
    };
  }
}

export function windowsDownloadOptions(items) {
  const published = (Array.isArray(items) ? items : []).filter(r => !r.draft)
    .sort((a,b) => Date.parse(b.published_at) - Date.parse(a.published_at));
  const stable = published.filter(r => !r.prerelease).map(windowsSetup).find(Boolean);
  if (!stable) {
    const prerelease = published.filter(r => r.prerelease).map(windowsSetup).find(Boolean);
    return prerelease || {url:windowsReleasesUrl};
  }
  const beta = published.find(r => r.prerelease);
  if (beta && beta.html_url?.startsWith(windowsRepo + "/releases/tag/")) {
    const build = windowsSetup(beta);
    if (build && isNewer(build, stable)) return {...stable, beta:{...build, html_url:beta.html_url}};
  }
  return stable;
}

export function windowsReleaseAction(release) {
  const asset = windowsSetup(release);
  if (asset) return {url:asset.url, version:asset.version};
  if (release.html_url?.startsWith(windowsRepo + "/releases/tag/")) return {url:release.html_url};
  return null;
}

export function isWindowsUserAgent(ua = globalThis.navigator?.userAgent || "") {
  const value = String(ua || "");
  return /windows/i.test(value) && !/windows phone/i.test(value);
}

export function platformOrder(ua = globalThis.navigator?.userAgent || "") {
  return isWindowsUserAgent(ua) ? ["windows", "android"] : ["android", "windows"];
}

export function mergeReleases(androidItems, windowsItems) {
  const tag = (items, platform) => (Array.isArray(items) ? items : [])
    .filter(r => r && !r.draft && r.tag_name && Date.parse(r.published_at))
    .map(r => ({...r, platform}));
  return [...tag(androidItems, "android"), ...tag(windowsItems, "windows")]
    .sort((a,b) => Date.parse(b.published_at) - Date.parse(a.published_at));
}

export function releaseAction(release, options) {
  const asset = apk(release);
  const build = asset && [options, options.beta].find(item => item?.url === asset.url);
  if (build) return {url:build.url, version:build.version};
  if (release.html_url?.startsWith(repo + "/releases/tag/")) return {url:release.html_url};
  return null;
}

export function inlineParts(text) {
  return text.split(/(\*\*[^*\n]+\*\*|\[[^\]\n]+\]\([^)\n]+\))/g).map(part => {
    if (part.startsWith("**") && part.endsWith("**")) return {tag:"strong", text:part.slice(2,-2)};
    const link = part.match(/^\[([^\]]+)\]\((.+)\)$/);
    if (link) {
      try {
        const u = new URL(link[2]);
        if (u.protocol === "https:" && !u.username && !u.password)
          return {tag:"a", text:link[1], href:u.href, target:"_blank", rel:"noopener noreferrer"};
      } catch {}
      return {text: link[1]};
    }
    return {text: part};
  });
}

export function notes(el, body) {
  const wrap = el("div", {class:"notes", dir:"auto"});
  let list;
  for (const line of body.split(/\r?\n/)) {
    const match = line.match(/^\s*(#{1,6}|[-*+]|\d+\.)\s+/);
    const marker = match?.[1] || "";
    const content = inlineParts(line.slice(match?.[0].length || 0)).map(({tag,...props}) =>
      tag ? el(tag, props) : document.createTextNode(props.text));
    if (marker && !marker.startsWith("#")) {
      const type = marker.endsWith(".") ? "ol" : "ul";
      if (list?.localName !== type) wrap.append(list = el(type));
      list.append(el("li", {}, content));
    } else {
      list = null;
      if (line.trim()) wrap.append(el(marker ? "h3" : "p", {}, content));
    }
  }
  return wrap;
}
