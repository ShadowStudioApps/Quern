import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { WEBSITE_URL } from "../js/config.js";
import { pbkdf2Sync } from "node:crypto";
import { verifyPin, profileGate, readPins } from "../js/pins.js";
import { encryptPayload } from "../js/crypto.js";
import { latest, repo, downloadOptions, inlineParts } from "../js/releases.js";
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
  assert.equal(downloadOptions([stable,{...beta,published_at:"2026-01-01"}]).beta,undefined);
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
test("locales expose the same strings",()=>assert.deepEqual(Object.keys(STRINGS_EN).sort(),Object.keys(STRINGS_AR).sort()));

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
