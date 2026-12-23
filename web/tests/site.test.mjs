import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { WEBSITE_URL } from "../js/config.js";
import { pbkdf2Sync } from "node:crypto";
import { verifyPin, profileGate, readPins } from "../js/pins.js";
import { encryptPayload } from "../js/crypto.js";
import {
  latest, repo, downloadOptions, releaseAction, inlineParts,
  windowsRepo, windowsReleasesUrl, windowsSetupPattern, windowsDownloadOptions, windowsReleaseAction,
  isWindowsUserAgent, platformOrder, mergeReleases
} from "../js/releases.js";
import { STRINGS_EN } from "../js/strings-en.js";
import { STRINGS_AR } from "../js/strings-ar.js";

test("Android and web use the same canonical website for email redirects",()=>{
  const config = new URL("../../app/src/main/java/com/quern/app/data/sync/QuernCloudConfig.kt", import.meta.url);
  const androidUrl = readFileSync(config,"utf8").match(/^\s*const val WEBSITE_URL\s*=\s*"([^"]+)"/m)?.[1];
  assert.equal(WEBSITE_URL,"https://quernapp.com");
  assert.equal(androidUrl,WEBSITE_URL);
});

const salt = Buffer.alloc(16,7);
const hash = "pbkdf2v1:100000:"+salt.toString("base64")+":"+pbkdf2Sync("0123",salt,100000,32,"sha256").toString("base64");

test("PIN matches the Android UTF-8 PBKDF2 format and fails closed",async()=>{
  assert.equal(await verifyPin("0123",hash),true);
  for (const bad of [null,"",hash.replace("100000","9999"),hash+"x",hash.replace("v1","v2")])
    assert.equal(await verifyPin("0123",bad),false);
  const key = new Uint8Array(32);
  const row = {encrypted:true,payload:await encryptPayload(JSON.stringify({profilePins:{p:hash}}),key)};
  assert.equal((await readPins(row,key)).get("p"),hash);
  assert.equal(await readPins(row,key.fill(9)),null);
  assert.equal(await readPins({...row,encrypted:false},key),null);
});

test("only counters persist, five failures lock just this profile for this session",async()=>{
  const map = new Map();
  const storage = {getItem:k=>map.get(k),setItem:(k,v)=>map.set(k,v),removeItem:k=>map.delete(k)};
  for(let i=0;i<5;i++) assert.equal(await profileGate("user","p",storage).check("0000",hash),false);
  assert.equal(await profileGate("user","p",storage).check("0123",hash),false);
  assert.equal(await profileGate("user","q",storage).check("0123",hash),true);
  assert.deepEqual([...map.values()],["5"]);
});

test("download skips drafts, invalid APK names and older betas",()=>{
  const asset={name:"Quern-v1.2.3-release.apk",browser_download_url:repo+"/releases/download/v1.2.3/Quern-v1.2.3-release.apk"};
  const stable={published_at:"2026-01-02",assets:[asset]};
  const preview={name:"Quern-v2.0.0-release.apk",browser_download_url:repo+"/releases/download/v2.0.0/Quern-v2.0.0-release.apk"};
  const beta={prerelease:true,html_url:repo+"/releases/tag/v2.0.0",published_at:"2026-01-03",assets:[preview]};
  const bad={...stable,assets:[{...asset,name:"test.apk"}]};
  assert.equal(downloadOptions([bad,beta,{...stable,draft:true}]).url,latest);
  const chosen=downloadOptions([beta,bad,stable]);
  assert.equal(chosen.url,asset.browser_download_url);
  assert.equal(chosen.version,"v1.2.3");
  assert.deepEqual(chosen.beta,{url:preview.browser_download_url,version:"v2.0.0",date:beta.published_at,html_url:beta.html_url});
  assert.equal(downloadOptions([stable,{...beta,assets:[{...preview,browser_download_url:"https://example.com/file.apk"}]}]).beta,undefined);
  assert.equal(downloadOptions([stable,{...beta,draft:true}]).beta,undefined);
  assert.equal(downloadOptions([stable,{...beta,published_at:"2026-01-01"}]).beta.version,"v2.0.0");
  const older={name:"Quern-v1.2.0-release.apk",browser_download_url:repo+"/releases/download/v1.2.0/Quern-v1.2.0-release.apk"};
  assert.equal(downloadOptions([stable,{...beta,assets:[older]}]).beta,undefined);
});

test("a missing APK on the newest prerelease hides beta even when an older beta has one",()=>{
  const assets=[{name:"Quern-v1.0.0-release.apk",browser_download_url:repo+"/releases/download/v1.0.0/Quern-v1.0.0-release.apk"}];
  const beta={prerelease:true,html_url:repo+"/releases/tag/v1.0.0",published_at:"2026-01-02",assets};
  const newest={...beta,published_at:"2026-01-03",assets:[{...assets[0],name:"debug.apk"}]};
  assert.equal(downloadOptions([{published_at:"2026-01-01",assets},beta,newest]).beta,undefined);
});

test("release text only creates safe links and bold spans",()=>{
  const parts=inlineParts("<img> **Test** [OK](https://example.com) [bad](javascript:alert) [bad](http://example.com)");
  assert.deepEqual(parts.filter(x=>x.tag).map(x=>x.tag),["strong","a"]);
  assert.equal(parts.find(x=>x.href).rel,"noopener noreferrer");
  assert.ok(parts[0].text.includes("<img>"));
});
test("locales share keys and include the new controls",()=>{
  assert.deepEqual(Object.keys(STRINGS_EN).sort(),Object.keys(STRINGS_AR).sort());
  for (const dict of [STRINGS_EN,STRINGS_AR])
    for (const key of ["downloadBuild","viewOnGithub","showPassword","hidePassword","previewDetails","previewStory"])
      assert.ok(dict[key]?.trim(),key);
});

test("News matches current downloads by validated asset URL even with a repeated version",()=>{
  const name = "Quern-v1.15.0-release.apk";
  const row = (tag,day,prerelease) => ({
    tag_name:"v1.15.0", published_at:"2026-01-0"+day, prerelease,
    html_url:repo+"/releases/tag/"+tag,
    assets:[{name,browser_download_url:repo+"/releases/download/"+tag+"/"+name}]
  });
  const stable=row("stable",2,false), beta=row("beta",3,true), old=row("old",1,true);
  const bad={...stable,assets:[{...stable.assets[0],name:"invalid.apk"}]};
  const options=downloadOptions([old,beta,stable,bad]);
  for(const item of [stable,beta])
    assert.deepEqual(releaseAction(item,options),{url:item.assets[0].browser_download_url,version:"v1.15.0"});
  for(const item of [old,bad])
    assert.deepEqual(releaseAction(item,options),{url:item.html_url});
  assert.equal(releaseAction({...old,html_url:"https://example.com/"},options),null);
});

test("home and news reuse the three-minute cache and recover with the releases link on failure",async t=>{
  const network = globalThis.fetch;
  const storage = Object.getOwnPropertyDescriptor(globalThis,"sessionStorage");
  const saved = new Map();
  t.after(()=>{
    globalThis.fetch = network;
    if (storage) Object.defineProperty(globalThis,"sessionStorage",storage);
    else delete globalThis.sessionStorage;
  });
  Object.defineProperty(globalThis,"sessionStorage",{configurable:true,value:{
    getItem:k=>saved.get(k),setItem:(k,v)=>saved.set(k,v)
  }});
  let calls=0;
  globalThis.fetch = async ()=>{
    calls++;
    return new Response(JSON.stringify([{tag_name:"v1.0.0",published_at:"2026-01-01"}]));
  };
  const first = await import("../js/releases.js?home");
  await Promise.all([first.releases(),first.releases()]);
  const next = await import("../js/releases.js?news");
  assert.equal((await next.releases()).length,1);
  assert.equal(calls,1);
  for (const [key,value] of saved) saved.set(key,JSON.stringify({...JSON.parse(value),time:Date.now()-180001}));
  globalThis.fetch = async ()=>{calls++;return new Response(null,{status:403});};
  const expired = await import("../js/releases.js?expired");
  assert.equal(downloadOptions(await expired.releases()).url,latest);
  assert.equal(calls,2);
});

test("Windows asset regex matches only valid Quern-Windows setup installers",()=>{
  assert.equal(windowsSetupPattern.test("Quern-Windows-v1.0.0-setup.exe"),true);
  assert.equal(windowsSetupPattern.test("Quern-Windows-v12.3.45-setup.exe"),true);
  for (const bad of [
    "Quern-v1.0.0-release.apk",
    "Quern-Windows-1.0.0-setup.exe",
    "Quern-Windows-v1.0-setup.exe",
    "Quern-Windows-v1.0.0-beta-setup.exe",
    "Quern-Windows-v1.0.0-portable.zip",
    "Quern-Windows-v1.0.0-setup.exe.sha256"
  ]) {
    assert.equal(windowsSetupPattern.test(bad),false,bad);
  }
});

test("Windows download prefers stable, falls back to newest prerelease with asset, then releases page",()=>{
  const setup1={name:"Quern-Windows-v1.0.0-setup.exe",browser_download_url:windowsRepo+"/releases/download/v1.0.0/Quern-Windows-v1.0.0-setup.exe"};
  const setup2={name:"Quern-Windows-v1.1.0-setup.exe",browser_download_url:windowsRepo+"/releases/download/v1.1.0/Quern-Windows-v1.1.0-setup.exe"};
  const setupBeta={name:"Quern-Windows-v1.2.0-setup.exe",browser_download_url:windowsRepo+"/releases/download/v1.2.0/Quern-Windows-v1.2.0-setup.exe"};
  const pre1={tag_name:"v1.0.0",prerelease:true,html_url:windowsRepo+"/releases/tag/v1.0.0",published_at:"2026-12-20T11:38:10Z",assets:[setup1]};
  const preNoAsset={tag_name:"v1.0.1",prerelease:true,html_url:windowsRepo+"/releases/tag/v1.0.1",published_at:"2026-12-21T00:00:00Z",assets:[{name:"notes.txt",browser_download_url:windowsRepo+"/releases/download/v1.0.1/notes.txt"}]};
  const wrongOrigin={tag_name:"v1.0.2",prerelease:true,html_url:windowsRepo+"/releases/tag/v1.0.2",published_at:"2026-12-22T00:00:00Z",assets:[{...setup1,browser_download_url:"https://example.com/Quern-Windows-v1.0.0-setup.exe"}]};
  const stable={tag_name:"v1.1.0",prerelease:false,html_url:windowsRepo+"/releases/tag/v1.1.0",published_at:"2026-12-25T00:00:00Z",assets:[setup2]};
  const newerBeta={tag_name:"v1.2.0",prerelease:true,html_url:windowsRepo+"/releases/tag/v1.2.0",published_at:"2026-12-26T00:00:00Z",assets:[setupBeta]};

  // Only prerelease exists -> returns prerelease labelled as prerelease
  assert.deepEqual(windowsDownloadOptions([pre1,preNoAsset,wrongOrigin]),{
    url:setup1.browser_download_url,
    version:"v1.0.0",
    date:pre1.published_at,
    prerelease:true
  });

  // Stable exists -> returns stable (not prerelease)
  const stableOnly=windowsDownloadOptions([pre1,stable]);
  assert.equal(stableOnly.url,setup2.browser_download_url);
  assert.equal(stableOnly.version,"v1.1.0");
  assert.equal(stableOnly.prerelease,false);
  assert.equal(stableOnly.beta,undefined);

  // Stable + newer beta -> attaches beta
  const withBeta=windowsDownloadOptions([stable,newerBeta]);
  assert.equal(withBeta.url,setup2.browser_download_url);
  assert.deepEqual(withBeta.beta,{
    url:setupBeta.browser_download_url,
    version:"v1.2.0",
    date:newerBeta.published_at,
    prerelease:true,
    html_url:newerBeta.html_url
  });

  // Empty, draft-only, or bad assets -> falls back to releases page
  assert.deepEqual(windowsDownloadOptions([]),{url:windowsReleasesUrl});
  assert.deepEqual(windowsDownloadOptions([{...pre1,draft:true},preNoAsset,wrongOrigin]),{url:windowsReleasesUrl});
});

test("platform ordering puts Windows first only for desktop Windows user agents",()=>{
  const winUa="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36";
  const winPhoneUa="Mozilla/5.0 (Windows Phone 10.0; Android 6.0.1; Microsoft; Lumia 950)";
  const androidUa="Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Mobile Safari/537.36";
  const macUa="Mozilla/5.0 (Macintosh; Intel Mac OS X 14_5) AppleWebKit/605.1.15 Safari/605.1.15";
  const linuxUa="Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36";

  assert.equal(isWindowsUserAgent(winUa),true);
  assert.deepEqual(platformOrder(winUa),["windows","android"]);
  for (const ua of [winPhoneUa,androidUa,macUa,linuxUa,""]) {
    assert.equal(isWindowsUserAgent(ua),false,ua);
    assert.deepEqual(platformOrder(ua),["android","windows"],ua);
  }
});

test("Android and Windows release caches are isolated and failures do not break the other feed",async t=>{
  const network = globalThis.fetch;
  const storage = Object.getOwnPropertyDescriptor(globalThis,"sessionStorage");
  const saved = new Map();
  t.after(()=>{
    globalThis.fetch = network;
    if (storage) Object.defineProperty(globalThis,"sessionStorage",storage);
    else delete globalThis.sessionStorage;
  });
  Object.defineProperty(globalThis,"sessionStorage",{configurable:true,value:{
    getItem:k=>saved.get(k),setItem:(k,v)=>saved.set(k,v)
  }});

  const androidPayload=[{tag_name:"v1.15.0",published_at:"2026-12-10T00:00:00Z",assets:[{name:"Quern-v1.15.0-release.apk",browser_download_url:repo+"/releases/download/v1.15.0/Quern-v1.15.0-release.apk"}]}];
  const calls=[];
  globalThis.fetch = async url=>{
    calls.push(String(url));
    if (String(url).includes("Quern-Windows")) throw new TypeError("offline");
    return new Response(JSON.stringify(androidPayload));
  };

  const mod = await import("../js/releases.js?isolated");
  const [androidItems, windowsItems] = await Promise.all([mod.releases(), mod.windowsReleases()]);
  assert.equal(androidItems.length,1);
  assert.deepEqual(windowsItems,[]);
  assert.equal(windowsDownloadOptions(windowsItems).url,windowsReleasesUrl);
  assert.equal(saved.has("quern_releases_v1"),true);
  assert.equal(saved.has("quern_windows_releases_v1"),false);

  const merged = mergeReleases(androidItems, windowsItems);
  assert.equal(merged.length,1);
  assert.equal(merged[0].platform,"android");
  assert.equal(releaseAction(merged[0],downloadOptions(androidPayload)).version,"v1.15.0");

  // Windows succeeds and gets its own cache key; malformed JSON returns []
  const winPayload=[{tag_name:"v1.0.0",prerelease:true,published_at:"2026-12-20T11:38:10Z",assets:[{name:"Quern-Windows-v1.0.0-setup.exe",browser_download_url:windowsRepo+"/releases/download/v1.0.0/Quern-Windows-v1.0.0-setup.exe"}]}];
  globalThis.fetch = async url=>{
    calls.push(String(url));
    if (String(url).includes("Quern-Windows")) return new Response(JSON.stringify(winPayload));
    return new Response(JSON.stringify({message:"bad shape"}));
  };
  const mod2 = await import("../js/releases.js?winok");
  const winItems2 = await mod2.windowsReleases();
  assert.equal(winItems2.length,1);
  assert.equal(saved.has("quern_windows_releases_v1"),true);
  assert.equal(windowsReleaseAction(winItems2[0]).version,"v1.0.0");

  const combined = mergeReleases(androidPayload, winItems2);
  assert.deepEqual(combined.map(r=>[r.platform,r.tag_name]),[["windows","v1.0.0"],["android","v1.15.0"]]);
  assert.equal(mergeReleases(null,undefined).length,0);
  assert.ok(calls.some(u=>u.includes("Quern-Windows")));
  assert.ok(calls.some(u=>u.includes("/Quern/releases")));

  // Non-array JSON for Android fails silently
  saved.delete("quern_releases_v1");
  const mod3 = await import("../js/releases.js?badjson");
  assert.deepEqual(await mod3.releases(),[]);
});

test("every site language includes all Windows release strings",()=>{
  const required=[
    "downloadAndroid",
    "downloadWindows",
    "downloadWindowsBeta",
    "windowsSmartScreen",
    "windowsSectionTitle",
    "windowsSectionBody",
    "windowsScreenshotAlt",
    "windowsReleasesLink",
    "platformAndroid",
    "platformWindows",
    "downloadApk",
    "downloadSetup"
  ];
  for (const [lang, dict] of [["en",STRINGS_EN],["ar",STRINGS_AR]]) {
    for (const key of required) {
      assert.equal(typeof dict[key],"string",`${lang}.${key}`);
      assert.ok(dict[key].trim().length>0,`${lang}.${key} empty`);
    }
  }
});
