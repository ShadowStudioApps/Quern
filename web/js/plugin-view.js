import { t } from "./i18n.js";
import { pluginEdit, choices, fetchPluginManifest, nextTime, publicHttps, tombstone } from "./plugins.js";

export function newPluginViewState() {
  return {url:"",preview:null,details:new Map(),expanded:new Set()};
}

export function pluginsView(el,section,ui,busy,commit,attachDrag) {
  if (!section) return el("div",{class:"card",role:"alert",text:t("pluginUnreadable")});
  const all = section.state.repositories;
  const rows = all.filter(r=>!r.deleted).sort((a,b)=>(a.order ?? 0)-(b.order ?? 0));
  const button = (key,onClick,style="ghost",disabled=false) => el("button",{
    type:"button",class:"btn btn-sm btn-"+style,text:t(key),onClick,disabled:busy || disabled
  });
  const meta = text => el("div",{class:"item-meta",text});
  const count = length => t("pluginCount",{count:length});
  const changed = (row,fields) => ({...row,...fields,updatedAt:nextTime(row)});
  function toggle(enabled,name,update) {
    const input = el("input",{type:"checkbox",role:"switch",checked:enabled,disabled:busy,
      "aria-label":name,onChange:e=>update(e.target.checked)});
    return el("label",{class:"plugin-toggle"},[input,t(enabled?"enabledLabel":"disabledLabel")]);
  }

  const input = el("input",{class:"input input-ltr",type:"url",dir:"ltr",id:"plugin-url",
    placeholder:"https://example.com/plugins.json",autocomplete:"off",spellcheck:"false",disabled:busy});
  input.value = ui.url;
  const check = el("button",{type:"submit",class:"btn btn-primary",disabled:busy,text:t("pluginCheck")});
  const preview = el("div",{"aria-live":"polite"});
  const editing = rows.find(r=>r.repoId===ui.editId);
  const duplicate = m => rows.some(r=>r!==editing && (r.repoId===m.repoId || r.manifestUrl.trim()===m.url));
  function showPreview() {
    const m = ui.preview;
    if (!m) return;
    if (editing && m.repoId!==editing.repoId) {
      ui.preview = null;
      preview.textContent = t("differentRepo");
      return;
    }
    if (duplicate(m)) {
      ui.preview = null;
      preview.textContent = t("pluginDuplicate");
      return;
    }
    const cancel = button("cancelButton",()=>{
      ui.preview = null;
      preview.replaceChildren();
      input.focus();
    });
    const consent = !editing || pluginEdit(editing,m,all).consent;
    const confirm = button(editing ? (consent?"acceptEdit":"saveEdit") : "pluginConfirm",()=>{
      if (ui.preview !== m || duplicate(m) || m.url !== input.value.trim()) return;
      if (editing) return commit([pluginEdit(editing,m,all).record],true);
      const previous = all.find(r=>r.repoId===m.repoId);
      const order = rows.length ? (rows.at(-1).order ?? 0)+1 : 0;
      commit([{repoId:m.repoId,manifestUrl:m.url,acceptedAt:Date.now(),updatedAt:nextTime(previous),
        enabled:true,order,plugins:choices({},m)}],true);
    },"primary");
    preview.replaceChildren(el("section",{class:"preview-box plugin-preview"},[
      el("h3",{text:t(consent?"disclosure_title":"editRepo")}),
      el("strong",{dir:"auto",text:m.name}),el("bdi",{text:new URL(m.url).host}),count(m.plugins.length),
      el("strong",{text:t("disclosure_hosts_label")}),
      el("div",{dir:"ltr",text:m.hosts.join(", ")}),
      consent ? el("p",{text:t("disclosure_body")}) : null,el("div",{class:"inline-form"},[cancel,confirm])
    ]));
  }
  input.oninput = ()=>{
    ui.ticket = null;
    ui.url = input.value;
    ui.preview = null;
    preview.replaceChildren();
    check.disabled = false;
    check.textContent = t("pluginCheck");
  };
  async function verify(e) {
    e.preventDefault();
    if (busy || check.disabled) return;
    ui.preview = null;
    const url = publicHttps(input.value);
    if (!url) {
      preview.textContent = t("pluginInvalidUrl");
      return;
    }
    check.disabled = true;
    check.textContent = t("pluginChecking");
    preview.replaceChildren();
    const ticket = ui.ticket = Symbol();
    try {
      const manifest = await fetchPluginManifest(url);
      if (!input.isConnected || ui.ticket !== ticket || url !== input.value.trim()) return;
      ui.preview = {...manifest,url};
      if (!duplicate(ui.preview)) ui.details.set(url,Promise.resolve(manifest));
      showPreview();
    } catch {
      if (ui.ticket === ticket && url === input.value.trim()) preview.textContent = t("pluginInvalid");
    } finally {
      if (ui.ticket === ticket) {
        check.disabled = false;
        check.textContent = t("pluginCheck");
      }
    }
  }
  showPreview();
  const add = el("section",{class:"card"},[
    el("h2",{text:t("pluginsHead")}),el("p",{class:"subtitle",text:t("pluginDevices")}),
    el("label",{for:"plugin-url",text:t(editing?"editRepo":"pluginUrl")}),
    el("form",{class:"inline-form",novalidate:true,onSubmit:verify},[input,check,
      editing ? button("cancelButton",()=>startEdit(null)) : null]),preview
  ]);

  function startEdit(row) {
    ui.editId = row?.repoId;
    ui.url = row?.manifestUrl || "";
    ui.ticket = ui.preview = null;
    const panel = pluginsView(el,section,ui,busy,commit,attachDrag);
    add.parentNode.replaceWith(panel);
    panel.querySelector("input").focus();
  }

  function reorder(from,to) {
    if (busy || from===to || !rows[from] || !rows[to]) return;
    const sorted = [...rows];
    sorted.splice(to,0,...sorted.splice(from,1));
    commit(sorted.flatMap((row,order)=>(row.order ?? 0)===order ? [] : [changed(row,{order})]));
  }

  const list = el("ul",{class:"list"});
  rows.forEach((row,index)=>{
    const host = new URL(row.manifestUrl).host;
    const title = el("bdi",{text:host});
    const note = meta(t("pluginChecking"));
    const main = el("div",{class:"item-main"},[el("strong",{},[title]),note,
      row.acceptedAt > 0 ? null : el("span",{class:"pill",text:t("pluginPending")})]);
    const tools = el("div",{class:"inline-form"},[
      toggle(row.enabled !== false,host,enabled=>commit([changed(row,{enabled})])),
      button("editAction",()=>startEdit(row)),
      button("moveUp",()=>reorder(index,index-1),"ghost",index===0),
      button("moveDown",()=>reorder(index,index+1),"ghost",index===rows.length-1),
      button("removeButton",()=>{
        if (window.confirm(t("pluginRemove")+"\n"+host)) commit([tombstone(row.repoId,nextTime(row))]);
      },"danger")
    ]);
    const details = el("details",{open:ui.expanded.has(row.repoId)});
    details.ontoggle = ()=> {
      if (details.isConnected) ui.expanded[details.open?"add":"delete"](row.repoId);
    };
    function fill(manifest) {
      const options = choices(row,manifest);
      details.replaceChildren(el("summary",{text:count(options.length)}));
      for (const p of options) {
        const name = manifest?.plugins.find(item=>item.id===p.pluginId)?.name || p.pluginId;
        details.append(el("div",{class:"plugin-option"},[el("bdi",{text:name}),
          toggle(p.enabled,name,enabled=>commit([changed(row,{
            plugins:options.map(other=>other===p ? {...other,enabled} : other)
          })]))]));
      }
    }
    fill(null);
    list.append(el("li",{class:"list-item",draggable:String(!busy),"data-index":index},[
      el("span",{class:"drag-handle","aria-hidden":"true",text:"⠿"}),main,tools,details
    ]));
    const url = row.manifestUrl.trim();
    if (!ui.details.has(url)) ui.details.set(url,fetchPluginManifest(url).catch(()=>null));
    ui.details.get(url).then(m=>{
      if (m?.repoId !== row.repoId) {
        note.textContent = t("pluginDetails");
        return;
      }
      title.textContent = m.name;
      note.textContent = host;
      fill(m);
    });
  });
  if (!busy) attachDrag(list,reorder);
  return el("div",{class:"plugin-panel"},[add,el("section",{class:"card"},[
    el("h2",{text:t("pluginRepos")}),
    el("p",{class:"subtitle",text:t(rows.length?"dragHint":"pluginEmpty")}),list
  ])]);
}
