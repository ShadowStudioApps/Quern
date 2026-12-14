import test from "node:test";
import assert from "node:assert/strict";
import { choices, fetchPluginManifest, mergeRecords, parsePlugins, publicHttps,
  serializePlugins, tombstone, validateManifest } from "../js/plugins.js";
import { ConflictError, readPluginSection, savePlugins } from "../js/sync.js";
import { decryptPayload, encryptPayload } from "../js/crypto.js";

const url = "https://example.com/manifest";
const choice = {pluginId:"one",enabled:false,order:1};
const row = {repoId:"repo",updatedAt:20,manifestUrl:url,enabled:false,order:2,acceptedAt:10,plugins:[choice]};
const section = {formatVersion:1,repositories:[row]};
const entry = {id:"one",name:"01",version:"1",scriptUrl:"https://example.com/script",
  hosts:["EXAMPLE.com"],types:[" Movie ","series"]};
const manifest = {formatVersion:1,id:" repo ",name:"01",version:"1",plugins:[entry]};

test("repoId comes from the trimmed manifest ID and metadata excludes script references",()=>{
  assert.deepEqual(validateManifest(manifest),{repoId:"repo",name:"01",hosts:["example.com"],plugins:[{id:"one",name:"01"}]});
  for (const fields of [{formatVersion:2},{id:"A"},{plugins:[]},{plugins:[entry,entry]},
    {plugins:Array(51).fill(entry)},{name:"a".repeat(81)},{version:"a".repeat(33)}])
    assert.throws(()=>validateManifest({...manifest,...fields}));
  for (const fields of [{scriptUrl:"http://example.com"},{types:[]},{types:["bad"]},{sha256:"xyz"},
    {hosts:[]},{hosts:["*.example.com"]},{hosts:Array(11).fill("example.com")}])
    assert.throws(()=>validateManifest({...manifest,plugins:[{...entry,...fields}]}));
});

test("portable fields and unknown v1 extensions survive nested edits",()=>{
  assert.deepEqual(parsePlugins(serializePlugins(section)),section);
  const extended = {...section,future:true,repositories:[{...row,x:2,plugins:[{...choice,y:3}]}]};
  assert.deepEqual(parsePlugins(serializePlugins(extended)),extended);
  assert.deepEqual(choices(row,{plugins:[{id:"two"},{id:"one"}]}),[{pluginId:"two",enabled:true,order:0},choice]);
  assert.throws(()=>parsePlugins('{"formatVersion":2,"repositories":[]}'));
});

test("public HTTPS only, debug loopback filtered on both read and write",()=>{
  assert.equal(publicHttps(" "+url+" "),url);
  assert.ok(publicHttps("https://example.com:8443/a?b=c"));
  for (const bad of ["http://example.com","http://127.0.0.1","https://127.0.0.1","https://[::1]",
    "https://localhost","https://example.local","https://a.home.arpa","https://a.lan","https://a.internal",
    "https://example.com:0","https://example.com:65536","https://u@example.com","https://example.com./",
    "https://example.com/a b","https://exa_mple.com","https://example.com/%zz","https://2130706433"]) {
    assert.equal(publicHttps(bad),null,bad);
    const badSection = {...section,repositories:[{...row,manifestUrl:bad}]};
    assert.deepEqual(parsePlugins(JSON.stringify(badSection)).repositories,[]);
    assert.deepEqual(JSON.parse(serializePlugins(badSection)).repositories,[]);
  }
});

test("whole newest record wins, deletion wins ties, later installs survive",()=>{
  const newer = {...row,updatedAt:21,plugins:[]}, other = {...row,repoId:"other"};
  const removed = tombstone("repo",21);
  assert.deepEqual(mergeRecords([newer,row]),[newer]);
  assert.deepEqual(mergeRecords([removed,newer,row,other]),[other,removed]);
  assert.deepEqual(mergeRecords([removed,{...newer,updatedAt:22}]),[{...newer,updatedAt:22}]);
});

test("tie uses Kotlin property order and omits defaults regardless of wire order",()=>{
  const a = {...row,order:0,enabled:true,plugins:[]};
  const b = {...a,order:9};
  // At the first differing field, order sorts above acceptedAt.
  assert.deepEqual(mergeRecords([a,b]),[b]);
  assert.deepEqual(mergeRecords([b,a]),[b]);
  const c = {...row,manifestUrl:url+"z",enabled:true};
  assert.deepEqual(mergeRecords([row,c]),[c]);
});

test("tombstones have three fields and expire strictly after 60 days",()=>{
  const old = {...row,deleted:true};
  const data = {...section,repositories:[old,row]};
  const cutoff = 20+60*86400000;
  assert.deepEqual(JSON.parse(serializePlugins(data,cutoff)).repositories,[{repoId:"repo",updatedAt:20,deleted:true}]);
  assert.deepEqual(JSON.parse(serializePlugins(data,cutoff+1)).repositories,[]);
});

test("fetch only the manifest without credentials and enforce streamed byte limit",async t=>{
  const original = globalThis.fetch;
  t.after(()=>{globalThis.fetch=original;});
  const calls=[];
  globalThis.fetch=async (target,options)=>{
    calls.push(target);
    assert.equal(options.credentials,"omit");
    assert.equal(options.redirect,"error");
    return new Response(JSON.stringify(manifest));
  };
  assert.equal((await fetchPluginManifest(url)).repoId,"repo");
  assert.deepEqual(calls,[url]);
  globalThis.fetch=async()=>new Response(JSON.stringify(manifest)+" ".repeat(256*1024));
  await assert.rejects(fetchPluginManifest(url));
});

test("encrypted revision retry merges edits without resurrecting a newer deletion",async()=>{
  const key = new Uint8Array(32);
  const now = Date.now();
  const remote = {...section,extra:5,repositories:[tombstone("repo",now)]};
  const payload = await encryptPayload(JSON.stringify(remote),key);
  const latest = {encrypted:true,revision:2,payload};
  await assert.rejects(readPluginSection({...latest,encrypted:false},key));
  await assert.rejects(readPluginSection({...latest,payload:"invalid"},key));
  const calls=[];
  const result = await savePlugins("test",key,{revision:1,state:section},[row,{...row,repoId:"other"}],{
    fetchSectionRow:async()=>latest,
    patchSectionRow:async(user,section,rev,body,encrypted)=>{
      calls.push(rev);
      assert.equal(section,"plugins");
      assert.equal(encrypted,true);
      if(rev===1) throw new ConflictError();
      const data = JSON.parse(await decryptPayload(body,key));
      assert.equal(data.extra,5);
      assert.deepEqual(data.repositories,[{...row,repoId:"other"},tombstone("repo",now)]);
      return 3;
    }
  });
  assert.deepEqual(calls,[1,2]);
  assert.equal(result.revision,3);
});

test("first add inserts encrypted plugins only, and a second conflict stops the retry",async()=>{
  const key = new Uint8Array(32);
  const start = await readPluginSection(null,key);
  const result = await savePlugins("test",key,start,[row],{
    insertSectionRow:async(user,name,payload,encrypted)=>{
      assert.equal(name,"plugins");
      assert.equal(encrypted,true);
      assert.deepEqual(JSON.parse(await decryptPayload(payload,key)),section);
      return 1;
    }
  });
  assert.deepEqual(result.state,section);
  let attempts = 0;
  const payload = await encryptPayload(JSON.stringify(section),key);
  const fresh = await savePlugins("test",key,result,[{...row,updatedAt:21}],{
    patchSectionRow:async()=>{attempts++;throw new ConflictError();},
    fetchSectionRow:async()=>({revision:1+attempts,encrypted:true,payload})
  });
  assert.equal(attempts,2);
  assert.equal(fresh.conflict,true);
  assert.deepEqual(fresh.state,section);
});
