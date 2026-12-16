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

export function downloadOptions(items) {
  const published = items.filter(r => !r.draft)
    .sort((a,b) => Date.parse(b.published_at) - Date.parse(a.published_at));
  const stable = published.filter(r => !r.prerelease).map(apk).find(Boolean);
  if (!stable) return {url:latest};

  const beta = published.find(r => r.prerelease);
  if (beta && Date.parse(beta.published_at) > Date.parse(stable.date)
      && beta.html_url?.startsWith(repo + "/releases/tag/")) {
    const build = apk(beta);
    if (build) return {...stable, beta:{...build, html_url:beta.html_url}};
  }
  return stable;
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
