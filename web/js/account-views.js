import { t, getLang } from "./i18n.js";
import { artwork } from "./management.js";
import { profileChips } from "./portal.js";
import { DEVICE_SETTINGS, enableServer, isWatched, removeItem, removeServer, setSetting } from "./account-data.js";

const number = value => value.toLocaleString(getLang());
const note = (el, key) => el("p",{class:"empty",text:t(key)});
const serverNames = {JELLYFIN:"Jellyfin",EMBY:"Emby",PLEX:"Plex",WEBDAV:"WebDAV"};

function removeButton(el, busy, name, ask, run) {
  return el("button",{class:"btn btn-sm",type:"button",disabled:busy,text:t("removeButton"),
    "aria-label":t("removeButton")+" "+name,onClick:()=>{ if (confirm(t(ask,{name}))) run(); }});
}

function watched(el, item) {
  if (!(item.durationMs > 0)) return null;
  if (isWatched(item)) return el("span",{text:t("watched")});
  const percent = Math.max(0,Math.min(100,Math.round(item.positionMs / item.durationMs * 100)));
  return el("span",{class:"media-progress"},[
    el("progress",{max:100,value:percent,"aria-hidden":"true"}),
    el("span",{text:t("percentWatched",{n:number(percent)})})
  ]);
}

/** Watch progress and saved items of the profile selected in this browser. */
export function itemsPage(el, state, section, select, commit) {
  const page = el("div");
  if (!state.pins) { page.append(note(el,"unavailable")); return page; }
  if (!state.profiles.length) { page.append(note(el,"emptyProfiles")); return page; }
  page.append(profileChips(el,state,select));
  const active = state.profiles.find(p=>p.id===state.activeProfile);
  if (!active) { page.append(note(el,"pickProfile")); return page; }
  const loaded = state.library?.[section];
  if (loaded?.status === "unreadable") { page.append(note(el,"unavailable")); return page; }
  const items = (loaded?.data || []).filter(i=>i.profileId===active.id);
  if (!items.length) { page.append(note(el,section==="progress"?"progressEmpty":"savedEmpty")); return page; }
  const list = el("ul",{class:"media-list"});
  for (const item of items) {
    const name = item.title || item.contentId;
    const poster = artwork(el,item.posterUrl);
    poster.classList.add("poster");
    const meta = section === "progress" ? [item.episodeLabel, watched(el,item)] : [item.year, item.rating ? "★ "+item.rating : null];
    list.append(el("li",{class:"set-line"},[
      poster,
      el("div",{class:"media-main"},[
        el("strong",{},[el("bdi",{text:name})]),
        el("div",{class:"media-meta"},meta.filter(Boolean).map(part=>part instanceof Node ? part : el("bdi",{text:String(part)})))
      ]),
      el("div",{class:"row-actions"},[removeButton(el,state.busy,name,
        section==="progress"?"removeProgressAsk":"removeSavedAsk",()=>commit(section,removeItem(item)))])
    ]));
  }
  page.append(list);
  return page;
}

export function serversPage(el, state, commit) {
  const page = el("div",{},[el("p",{class:"page-note",text:t("serversHelp")})]);
  const loaded = state.library?.secrets;
  if (loaded?.status === "unreadable") { page.append(note(el,"unavailable")); return page; }
  const servers = loaded?.data || [];
  if (!servers.length) { page.append(note(el,"serversEmpty")); return page; }
  const list = el("ul",{class:"media-list"});
  for (const server of servers) {
    const name = server.name || serverNames[server.type] || server.type;
    const toggle = el("input",{type:"checkbox",role:"switch",checked:server.enabled,disabled:state.busy,
      "aria-label":t("enabledLabel")+" "+name});
    toggle.addEventListener("change",()=>commit("secrets",enableServer(server.id,toggle.checked)));
    list.append(el("li",{class:"set-line"},[
      el("div",{class:"media-main"},[
        el("strong",{},[el("bdi",{text:name})]),
        el("div",{class:"media-meta"},[serverNames[server.type] || server.type, server.host]
          .filter(Boolean).map(text=>el("bdi",{text})))
      ]),
      el("div",{class:"row-actions"},[
        el("label",{class:"plugin-toggle"},[toggle,el("span",{text:t(server.enabled?"enabledLabel":"disabledLabel")})]),
        removeButton(el,state.busy,name,"removeServerAsk",()=>commit("secrets",removeServer(server.id)))
      ])
    ]));
  }
  page.append(list);
  return page;
}

function optionLabel(value) {
  if (typeof value === "boolean") return t(value ? "optOn" : "optOff");
  return typeof value === "number" ? number(value) : t("value_"+value);
}

export function settingsPage(el, state, device, commit) {
  const section = "settings_"+device;
  const loaded = state.library?.[section];
  const page = el("div");
  if (loaded?.status !== "ok") {
    page.append(note(el,loaded?.status === "unreadable" ? "unavailable" : device+"SettingsMissing"));
    return page;
  }
  page.append(el("p",{class:"page-note",text:t("appliesNextSync")}));
  const list = el("ul",{class:"media-list"});
  for (const setting of DEVICE_SETTINGS) {
    if (setting.tvOnly && device !== "tv") continue;
    const current = loaded.data[setting.key];
    // Older app versions neither send nor apply this one, so it is offered only once a device has synced it.
    if (setting.onlyIfSynced && current === undefined) continue;
    const known = setting.options.includes(current);
    const id = "setting-"+setting.key;
    const select = el("select",{id,class:"input",disabled:state.busy},[
      known ? null : el("option",{disabled:true,selected:true,text:current === undefined ? t("notSet") : String(current)}),
      ...setting.options.map(value=>el("option",{value:String(value),selected:value===current,
        text:optionLabel(value)+(setting.key === "screenScalePercent" ? "%" : "")}))
    ]);
    select.addEventListener("change",()=>{
      const value = setting.options.find(option=>String(option)===select.value);
      if (value !== undefined) commit(section,setSetting(setting.key,value));
    });
    list.append(el("li",{class:"set-line setting-line"},[el("label",{for:id,text:t("setting_"+setting.key)}),select]));
  }
  page.append(list);
  return page;
}
