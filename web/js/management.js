import { t } from "./i18n.js";
import { profileGate } from "./pins.js";

export function profileRow(el, profile, pins, user, select) {
  const row = el("li",{class:"profile-line"});
  const guarded = pins?.has(profile.id);
  const label = el("span",{class:"item-title",text:profile.name});
  function close() {
    row.replaceChildren(label);
    if (!pins) return row.append(el("span",{text:t("unavailable")}));
    if (select) {
      row.replaceChildren(el("button",{class:"btn btn-sm",text:profile.name,onClick:guarded ? challenge : details}));
      return;
    }
    row.append(el("button",{class:"btn",text:t(guarded ? "lockedProfile":"viewProfile"),
      onClick:guarded ? challenge : details}));
  }
  const cancel = () => el("button",{type:"button",class:"btn",text:t("closeDetail"),onClick:close});
  function details() {
    if (select) return select(profile.id);
    const dot = el("span",{class:"avatar-dot","aria-hidden":"true"});
    const hex = "#" + (profile.avatarColorHex >>> 0).toString(16).padStart(8,"0").slice(-6);
    dot.style.backgroundColor = hex;
    row.replaceChildren(label,cancel(),el("div",{class:"profile-info"},[
      dot,t("profileColor")+" "+hex,el("p",{text:t("pinStatus")+" — "+t(guarded?"enabledPin":"disabledPin")}),
      el("p",{text:t("profilePicture")+" — "+(profile.avatarKey || t(profile.avatarUrl?"customPicture":"defaultPicture"))})
    ]));
    row.querySelector("button").focus();
  }
  function challenge() {
    const msg = el("span",{role:"status"});
    row.replaceChildren(label,cancel(),msg);
    let gate;
    try {
      gate = profileGate(user,profile.id);
      if (!gate.left()) { msg.textContent=t("blockedPin"); return; }
    } catch { msg.textContent=t("unavailable"); return; }
    const input = el("input",{type:"password",inputmode:"numeric",autocomplete:"off",
      maxlength:4,required:true,pattern:"[0-9٠-٩]{4}",class:"input","aria-label":t("pinPrompt"),placeholder:t("pinPrompt")});
    const button = el("button",{class:"btn btn-primary",text:t("checkPin"),type:"submit"});
    const form = el("form",{class:"pin-form",autocomplete:"off",onSubmit:async event=>{
      event.preventDefault();
      if (button.disabled) return;
      button.disabled=true;
      try {
        const result = gate.check(input.value.replace(/[٠-٩]/g,x => String(x.charCodeAt(0)-1632)),pins.get(profile.id));
        input.value="";
        const ok = await result;
        if (!form.isConnected) return;
        if (ok) return details();
        if (!gate.left()) { form.remove(); msg.textContent=t("blockedPin"); return; }
        msg.textContent=t("badPin",{n:gate.left()});
        button.disabled=false;
        input.focus();
      } catch { msg.textContent=t("unavailable"); }
    }},[input,button]);
    row.append(form);
    input.focus();
  }
  close();
  return row;
}

// Pages are rebuilt after every edit; keeping fetched images avoids reloading them each time.
const artworkCache = new Map();

// Keep img-src restricted to local resources and data images.
export function artwork(el, image) {
  const tile = el("span",{class:"art","aria-hidden":"true"});
  let url;
  try { url = new URL(image); } catch { return tile; }
  if (url.protocol !== "https:" || url.username || url.password || !globalThis.IntersectionObserver) return tile;
  if (artworkCache.has(url.href)) {
    tile.append(el("img",{alt:"",src:artworkCache.get(url.href)}));
    return tile;
  }
  const observer = new IntersectionObserver(async entries => {
    if (!entries.some(e => e.isIntersecting)) return;
    observer.disconnect();
    try {
      const response = await fetch(url,{credentials:"omit",referrerPolicy:"no-referrer",redirect:"error"});
      if (!response.ok || +response.headers.get("Content-Length") > 2000000) return;
      const blob = await response.blob();
      if (!/^image\/(webp|png|jpeg|avif)$/.test(blob.type) || blob.size>2000000) return;
      const reader = new FileReader();
      reader.onload = () => {
        if (artworkCache.size >= 200) artworkCache.delete(artworkCache.keys().next().value);
        artworkCache.set(url.href, reader.result);
        tile.append(el("img",{loading:"lazy",alt:"",src:reader.result}));
      };
      reader.readAsDataURL(blob);
    } catch { /* Keep placeholder when the image host disallows browser access. */ }
  });
  observer.observe(tile);
  return tile;
}

export function collectionsView(el, section, busy, commit) {
  const panel = el("section",{class:"card"},[el("h2",{text:t("sets")}),el("p",{class:"subtitle",text:t("setHelp")})]);
  if (!section || !section.data.collections.length) {
    panel.append(el("p",{text:t(section?"noSets":"unavailable")}));
    return panel;
  }
  function list(items,parent) {
    const ul = el("ul",{class:parent?"folders":"sets"});
    let from;
    items.forEach((item,index)=>{
      const name = parent ? item.title : item.name;
      const edit = (action,value,target) => commit({setId:parent?.id || item.id,folderId:parent?item.id:null,action,value,target});
      const move = to => edit("move",null,items[to].id);
      const button = (key,click,off=false) => el("button",{class:"btn btn-sm",text:t(key),
        "aria-label":t(key)+" "+name,disabled:busy || off,onClick:click});
      const controls = el("div",{class:"row-actions"},[
        button("moveUp",()=>move(index-1),!index),
        button("moveDown",()=>move(index+1),index===items.length-1),
        button("rename",()=>{
          const next = prompt(t("rename"),name)?.trim();
          if (next && next!==name && next.length<=120) edit("rename",next);
        }),
        parent ? null : button(item.pinned?"unpinSet":"pinSet",()=>edit("pin",!item.pinned)),
        button("deleteItem",()=>{ if (confirm(t("deleteAsk",{name}))) edit("delete"); })
      ]);
      const line = el("div",{class:"set-line",draggable:String(!busy)},[
        parent ? artwork(el,item.image) : null,el("strong",{text:name}),
        parent ? null : el("span",{text:t(item.pinned?"pinned":"notPinned")}),controls
      ]);
      line.ondragstart = event => { from=index; event.dataTransfer.setData("text/plain",String(index)); };
      line.ondragover = event => { if (from!=null) event.preventDefault(); };
      line.ondrop = event => {
        event.preventDefault();
        if (from!=null && from!==index) commit({action:"move",setId:parent?.id || items[from].id,folderId:parent?items[from].id:null,target:item.id});
      };
      line.ondragend = () => { from=null; };
      ul.append(el("li",{},[line,parent?null:list(item.folders,item)]));
    });
    return ul;
  }
  panel.append(list(section.data.collections,null));
  return panel;
}
