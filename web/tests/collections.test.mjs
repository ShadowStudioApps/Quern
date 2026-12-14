import test from "node:test";
import assert from "node:assert/strict";
import { ConflictError } from "../js/sync.js";
import { parseCollections, serializeCollections, editCollection, mergeCollections, saveCollection } from "../js/collections.js";

const folder = {id:"a",title:"A",source:"LIST",sourceId:"1",future:42};
const set = {id:"one",name:"One",pinned:false,folders:[folder,{...folder,id:"b",title:"B"}],custom:true};
const next = {id:"two",name:"Two",pinned:true,folders:[]};
const data = {version:1,collections:[set,next],future:{x:true}};

test("collection set round-trip preserves unknown fields at every level",()=>{
  assert.deepEqual(parseCollections(serializeCollections(data)),data);
  for(const invalid of [{...data,version:2},{...data,collections:[set,set]},
    {...data,collections:[{...set,name:"x".repeat(121)}]},
    {...data,collections:[{...set,folders:[folder,folder]}]}]) assert.throws(()=>serializeCollections(invalid));
});

test("first link appends only unique local IDs, later revisions include removals",()=>{
  const incoming = {...data,collections:[{...set,name:"New"}]};
  assert.deepEqual(mergeCollections(data,incoming,true).collections,[incoming.collections[0],next]);
  assert.deepEqual(mergeCollections(data,incoming),incoming);
});

test("edits use list order and removals without synthetic timestamps or tombstones",()=>{
  const edit = (source,args) => editCollection(source,{setId:"one",...args});
  let value = edit(data,{action:"pin",value:true});
  value = edit(value,{action:"move",target:"two"});
  value = edit(value,{action:"move",folderId:"b",target:"a"});
  value = edit(value,{action:"rename",folderId:"b",value:"Edited"});
  value = edit(value,{action:"delete",folderId:"a"});
  assert.deepEqual(value.collections,[next,{...set,pinned:true,folders:[{...folder,id:"b",title:"Edited"}]}]);
  assert.deepEqual(edit(value,{action:"delete"}).collections,[next]);
  assert.equal(data.collections[0].pinned,false);
});

test("one revision retry preserves concurrent changes and never resurrects deleted sets",async()=>{
  const revisions = [];
  const transport = {
    async patchSectionRow(user,key,rev,payload,encrypted) {
      revisions.push(rev);
      assert.equal(key,"collections");
      assert.equal(encrypted,false);
      if (rev===3) throw new ConflictError();
      assert.deepEqual(parseCollections(payload),{...data,other:7,collections:[{...set,name:"Edited"},next]});
      return 5;
    },
    async fetchSectionRow(){ return {revision:4,payload:JSON.stringify({...data,other:7})}; }
  };
  const save = () => saveCollection("u",{data,revision:3},{setId:"one",action:"rename",value:"Edited"},transport);
  assert.equal((await save()).revision,5);
  assert.deepEqual(revisions,[3,4]);
  transport.fetchSectionRow=async()=>null;
  await assert.rejects(save,ConflictError);
});
