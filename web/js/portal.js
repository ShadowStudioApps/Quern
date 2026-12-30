import { t, getLang } from "./i18n.js";
import { profileRow } from "./management.js";
import { configureUrl, configTarget, normalizeManifestUrl, fetchManifestInBrowser, replaceAddon } from "./addons.js";

const groups = [
  [null,["overview"]],
  ["libraryGroup",["progress","saved","collections"]],
  ["sourcesGroup",["addons","plugins","home","servers"]],
  ["peopleGroup",["profiles"]],
  ["devicesGroup",["tv","phone","devices"]],
  ["account",["password","delete"]]
];
const titles = {
  overview:"overview",progress:"progressTitle",saved:"savedTitle",collections:"sets",
  addons:"navAddons",plugins:"pluginsHead",home:"navHomeRows",servers:"serversTitle",
  profiles:"profilesTitle",tv:"tvTitle",phone:"phoneTitle",devices:"devicesTitle",
  password:"navSecurity",delete:"deleteTitle"
};
export function pageFor(part) {
  if (part==="security") return "password";
  return Object.hasOwn(titles,part) ? part : "overview";
}

export function shell(el,state,navigate,logout) {
  const page = state.activeTab;
  const name = t(titles[page]);
  const menu = el("nav",{class:"portal-nav","aria-label":t("account")});
  for (const [group,pages] of groups) {
    if (group) menu.append(el("h3",{text:t(group)}));
    for (const id of pages) {
      const href = "/account/"+id;
      menu.append(el("a",{href,text:t(titles[id]),"aria-current":page===id?"page":null,
        onClick:e=>{
          if (e.ctrlKey || e.metaKey || e.shiftKey || e.altKey) return;
          e.preventDefault();
          if (!state.busy) navigate(href);
        }}));
    }
  }
  const main = el("div",{class:"portal-content"},[
    el("header",{class:"portal-head"},[
      el("div",{},[el("h1",{text:name}),el("p",{text:t(page+"Intro")})]),
      el("button",{class:"btn btn-sm",disabled:state.busy,text:t("signOut"),onClick:logout})
    ])
  ]);
  const phone = el("details",{class:"portal-mobile"},[
    el("summary",{text:t("account")+" · "+name}),
  ]);
  // Keep a single interactive navigation tree across breakpoints.
  const aside = el("aside",{},[phone,menu]);
  return {main,root:el("div",{class:"portal"},[aside,main])};
}

export function profileChips(el,state,select) {
  const chips = el("ul",{class:"profile-chips"});
  for (const p of state.profiles) {
    const chip = profileRow(el,p,state.pins,state.session.userId,select);
    if (p.id===state.activeProfile) chip.classList.add("current");
    chips.append(chip);
  }
  return chips;
}

export function overview(el,state,select) {
  const {session,profiles,stats,plugins,collections,addonsSection} = state;
  const active = profiles.find(p=>p.id===state.activeProfile);
  const last = stats?.updated ? new Date(stats.updated).toLocaleString(getLang(),{dateStyle:"medium",timeStyle:"short"}) : "—";
  const metrics = [
    ["addons",addonsSection?.state?.addons.length],
    ["plugins",plugins?.state.repositories.filter(r=>!r.deleted).reduce((sum,r)=>sum+(r.plugins?.length||0),0)],
    ["progress",stats?.progress],["saved",stats?.saved],
    ["collections",collections?.data.collections.length],["completed",stats?.completed]
  ];
  return el("div",{},[
    el("section",{class:"identity"},[
      el("div",{},[el("bdi",{text:session.email}),el("p",{text:t("emailFixed")})]),
      el("div",{},[el("span",{text:t("lastSync")}),el("strong",{text:last})])
    ]),
    el("section",{class:"portal-profiles"},[
      el("h2",{text:t("browserProfile")}),
      el("p",{text:active?.name || t(profiles.length?"pickProfile":"emptyProfiles")}),profileChips(el,state,select)
    ]),
    el("dl",{class:"portal-counts"},metrics.map(([id,value])=>el("div",{},[
      el("dt",{text:t(titles[id] || "completedTitle")}),
      el("dd",{text:value==null?"—":value.toLocaleString(getLang())})
    ])))
  ]);
}

function modal(el,title) {
  const dialog = el("dialog",{class:"portal-dialog","aria-labelledby":"dialog-title"},[
    el("h2",{id:"dialog-title",text:t(title)})
  ]);
  document.body.append(dialog);
  dialog.onclose = ()=>dialog.remove();
  return dialog;
}

export function dangerPage(el,state,remove) {
  const email = state.session.email;
  function ask() {
    const dialog = modal(el,"deleteTitle");
    const input = el("input",{class:"input",dir:"ltr",autocomplete:"off",type:"email",id:"confirm-email"});
    const cancel = el("button",{type:"button",class:"btn",text:t("cancelButton"),onClick:()=>dialog.close()});
    const confirm = el("button",{type:"submit",class:"btn btn-danger",disabled:true,text:t("deleteTitle")});
    const error = el("p",{role:"alert"});
    input.oninput = ()=>{confirm.disabled = input.value!==email;};
    dialog.append(el("form",{onSubmit:async e=>{
      e.preventDefault();
      if (confirm.disabled || input.value!==email) return;
      cancel.disabled = confirm.disabled = input.disabled = true;
      dialog.oncancel = e=>e.preventDefault();
      try {
        await remove(input.value);
        dialog.close();
      } catch {
        error.textContent = t("deleteFailed");
        dialog.oncancel = null;
        cancel.disabled = input.disabled = confirm.disabled = false;
      }
    }},[el("p",{text:t("deleteWarning")}),el("label",{for:input.id,text:t("typeEmail")}),
      el("bdi",{text:email}),input,error,el("div",{class:"inline-form"},[cancel,confirm])]));
    dialog.showModal();
    input.focus();
  }
  return el("section",{class:"danger-zone"},[el("bdi",{text:email}),el("p",{text:t("deleteWarning")}),
    el("button",{class:"btn btn-danger",disabled:state.busy,onClick:ask,text:t("deleteTitle")})]);
}

export function addonActions(el,state,addon,commit) {
  const original = addon.manifestUrl;
  const manifests = state.manifestsByUrl;
  const href = configureUrl(original,manifests.get(original));
  function edit() {
    const dialog = modal(el,"editAddon");
    const input = el("input",{id:"replace-url",class:"input",dir:"ltr",autocomplete:"off",required:true,value:original});
    const message = el("p",{role:"status"});
    const check = el("button",{class:"btn",type:"submit",text:t("checkManifestButton")});
    const save = el("button",{class:"btn btn-primary",type:"button",disabled:true,text:t("saveEdit")});
    let verified;
    input.oninput = ()=>{verified=null;save.disabled=true;message.textContent="";};
    save.onclick = ()=>{
      if (!verified || verified.manifestUrl!==normalizeManifestUrl(input.value)) return;
      manifests.set(verified.manifestUrl, verified.manifest);
      dialog.close();
      commit(cur=>replaceAddon(cur,original,verified,manifests));
    };
    dialog.append(el("form",{onSubmit:async e=>{
      e.preventDefault();
      const url = normalizeManifestUrl(input.value);
      input.oninput();
      if (!configTarget(url)) {
        message.textContent=t("invalidEditUrl");
        return;
      }
      if (state.addonsSection.state.addons.some(a=>a!==addon && normalizeManifestUrl(a.manifestUrl)===url)) {
        message.textContent=t("duplicateAddonError");
        return;
      }
      check.disabled=true;
      const result=await fetchManifestInBrowser(url);
      check.disabled=false;
      if (url!==normalizeManifestUrl(input.value) || !dialog.open) return;
      if (!result.ok) {message.textContent=t("editCheckFailed");return;}
      verified=result;
      save.disabled=false;
      message.textContent=result.manifest.name+" · "+result.manifest.version;
    }},[el("label",{for:input.id,text:t("manifestUrlLabel")}),input,message,el("div",{class:"inline-form"},[
      el("button",{class:"btn",type:"button",text:t("cancelButton"),onClick:()=>dialog.close()}),check,save
    ])]));
    dialog.showModal();
  }
  return [href ? el("a",{class:"btn btn-sm",href,target:"_blank",rel:"noopener noreferrer",text:t("configureAction")}) : null,
    el("button",{class:"btn btn-sm",text:t("editAction"),disabled:state.busy,onClick:edit})];
}
