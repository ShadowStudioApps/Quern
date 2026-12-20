import { t, getLang } from "./i18n.js";
import {
  repo, latest, releases, downloadOptions, releaseAction, notes,
  windowsReleasesUrl, windowsReleases, windowsDownloadOptions, windowsReleaseAction,
  platformOrder, mergeReleases
} from "./releases.js";

const paths = {
  skip:"M4 5l11 7-11 7zM19 5v14",
  seek:"M2 5h20v12H2zM9 9l5 2-5 2zM2 21h20M16 19v4",
  continue:"M4 9a9 9 0 1 1 1 9M4 3v6h5M11 8l6 4-6 4z",
  profiles:"M17 20H3c0-8 14-8 14 0ZM6 7a4 4 0 1 0 8 0 4 4 0 1 0-8 0M17 5q6 3 0 6m1 3q4 1 4 6",
  link:"M3 3h6v6H3zM15 3h6v6h-6zM3 15h6v6H3zM15 15h3v3h3m-6 3h1m5-6h.1",
  plugins:"M4 4h6a2 2 0 1 1 4 0h6v6a2 2 0 1 0 0 4v6h-6a2 2 0 1 0-4 0H4v-6a2 2 0 1 1 0-4z",
  servers:"M3 4h18v6H3zM3 14h18v6H3zM6 7h1m3 0h1M6 17h1m3 0h1",
  backup:"M12 16V3m-5 5 5-5 5 5M3 14v6h18v-6",
  vision:"M2 4h20v14H2zM8 21h8M7 8v6a3 3 0 0 0 0-6zm10 0v6a3 3 0 0 1 0-6z",
  languages:"M12 2a10 10 0 1 1-.01 0M2 12h20M12 2q-9 10 0 20 9-10 0-20",
  home:"M3 10l9-8 9 8v11h-6v-8H9v8H3z",
  search:"M17 10a7 7 0 1 1-14 0 7 7 0 0 1 14 0m-2 5 6 6",
  library:"M4 4h4v16H4zM12 4v16M16 4l4 16",
  settings:"M4 6h6m4 0h6M4 12h10m4 0h2M4 18h3m4 0h9M10 4v4h4V4zM14 10v4h4v-4zM7 16v4h4v-4z",
  download:"M12 3v12m-5-5 5 5 5-5M4 16v4h16v-4",
  windows:"M3 5.5l8-1.1v7.1H3zM13 4.1 21 3v8.5h-8zM3 12.5h8v7.1l-8-1.1zM13 12.5h8V21l-8-1.1z"
};

function icon(key) {
  const svg = document.createElementNS("http://www.w3.org/2000/svg","svg");
  const path = document.createElementNS(svg.namespaceURI,"path");
  svg.setAttribute("viewBox","0 0 24 24");
  svg.setAttribute("aria-hidden","true");
  svg.setAttribute("class","glyph");
  path.setAttribute("d",paths[key]);
  svg.append(path);
  return svg;
}

function product(el) {
  const films = [
    ["harbour","Harbour Nine"], ["ferry","Night Ferry"], ["paper","Paper Rivers"],
    ["copper","Copper Moon"], ["velvet","Velvet Hours"], ["north","North of Anywhere"]
  ];
  const title = i => el("bdi",{dir:"ltr",text:films[i][1]});
  const art = i => el("img",{src:"/assets/scene-"+films[i][0]+".svg",alt:"",loading:"lazy"});
  const menu = phone => el("div",{class:"rail"},[
    ...["home","search","library","settings"].map((key,i) =>
      el("span",{},[icon(key),phone && i ? null : t(["home","previewSearch","libraryGroup","previewSettings"][i])]))
  ]);
  const shelf = (heading,ids,resume=false) => el("div",{class:resume?"shelf resume":"shelf"},[
    el("strong",{text:t(heading)}),
    el("div",{},ids.map(i => el("div",{class:"poster"},[art(i),title(i)])))
  ]);
  const screen = phone => el("div",{class:phone?"phone":"tv"},[
    menu(phone),
    el("div",{class:"display"},[
      el("div",{class:"film-band"},[
        art(0), title(0), el("bdi",{dir:"ltr",text:"2026   ★ 8.7"}),
        phone ? null : el("span",{text:t("previewStory")}),
        el("strong",{text:t("previewDetails")})
      ]),
      phone ? null : shelf("continueHead",[1,2,4,5],true),
      shelf("previewShelf",phone?[3,5,2]:[3,5,2,4,1])
    ])
  ]);
  return el("div",{class:"product","aria-hidden":"true"},[screen(false),screen(true)]);
}

const date = iso => new Date(iso).toLocaleDateString(getLang(),{year:"numeric",month:"long",day:"numeric",timeZone:"UTC"});

let swept = false;
export function landing(el) {
  const crystal = el("div",{class:swept ? "crystal" : "crystal sweep"},[
    el("picture",{},[
      el("source",{type:"image/webp",srcset:"/assets/hero-640.webp 640w, /assets/hero-1024.webp 1024w",
        sizes:"(max-width: 760px) min(54vw, 260px), min(34vw, 460px)"}),
      el("img",{src:"/assets/hero-1024.jpg",alt:"",width:1024,height:1024,fetchpriority:"high"})
    ])
  ]);
  swept = true;
  if (matchMedia("(pointer:fine) and (min-width: 900px) and (prefers-reduced-motion: no-preference)").matches) {
    crystal.onpointermove = e => {
      const r = crystal.getBoundingClientRect();
      const tilt = n => Math.max(-2.5, Math.min(2.5, (n-.5)*5));
      crystal.style.transform = "perspective(900px) rotateY("+tilt((e.clientX-r.left)/r.width)+"deg) rotateX("+tilt((r.top-e.clientY)/r.height+1)+"deg)";
    };
    crystal.onpointerleave = () => crystal.style.transform = "";
  }
  document.querySelector('meta[name="description"]').content = t("heroBody");
  const order = platformOrder();
  const androidBtn = el("a",{class:order[0]==="android"?"cta":"secondary",href:latest},[icon("download"),t("downloadAndroid")]);
  const androidInfo = el("div",{class:"build-info"});
  const androidSlot = el("div",{class:"download-slot","data-platform":"android"},[androidBtn,androidInfo]);
  const windowsBtn = el("a",{class:order[0]==="windows"?"cta":"secondary",href:windowsReleasesUrl},[icon("windows"),t("downloadWindows")]);
  const windowsInfo = el("div",{class:"build-info"});
  const windowsSlot = el("div",{class:"download-slot","data-platform":"windows"},[
    windowsBtn,windowsInfo,el("p",{class:"smartscreen-note",text:t("windowsSmartScreen")})
  ]);
  const windowsSectionBtn = el("a",{class:"secondary",href:windowsReleasesUrl},[icon("windows"),t("downloadWindows")]);
  const windowsSectionInfo = el("div",{class:"build-info"});
  const slots = {android:androidSlot, windows:windowsSlot};
  const actions = el("div",{class:"hero-actions"},order.map(platform => slots[platform]));
  releases().then(items => {
    const result = downloadOptions(items);
    androidBtn.href = result.url;
    androidInfo.replaceChildren();
    if (result.version) androidInfo.append(el("bdi",{text:result.version}),el("time",{datetime:result.date,text:date(result.date)}));
    if (result.beta) androidSlot.append(el("div",{class:"beta-wrap"},[
      el("a",{class:"secondary",href:result.beta.url},[icon("download"),t("downloadBeta")]),
      el("div",{class:"build-info"},[el("bdi",{text:result.beta.version}),el("time",{datetime:result.beta.date,text:date(result.beta.date)})]),
      el("div",{class:"beta-note",text:t("betaNote")})
    ]));
  });
  windowsReleases().then(items => {
    const result = windowsDownloadOptions(items);
    windowsBtn.href = result.url;
    windowsSectionBtn.href = result.url;
    const label = result.prerelease ? t("downloadWindowsBeta") : t("downloadWindows");
    windowsBtn.replaceChildren(icon("windows"),label);
    windowsSectionBtn.replaceChildren(icon("windows"),label);
    windowsInfo.replaceChildren();
    windowsSectionInfo.replaceChildren();
    if (result.version) {
      for (const target of [windowsInfo, windowsSectionInfo]) {
        target.append(el("bdi",{text:result.version}));
        if (result.date) target.append(el("time",{datetime:result.date,text:date(result.date)}));
        if (result.prerelease) target.append(el("span",{class:"pill",text:t("beta")}));
      }
    }
    if (result.beta) windowsSlot.append(el("div",{class:"beta-wrap"},[
      el("a",{class:"secondary",href:result.beta.url},[icon("windows"),t("downloadWindowsBeta")]),
      el("div",{class:"build-info"},[el("bdi",{text:result.beta.version})]),
      el("div",{class:"beta-note",text:t("betaNote")})
    ]));
  });
  const links = el("div",{class:"release-info"},[
    el("a",{href:repo+"/releases",text:t("allReleases")}),
    el("a",{href:windowsReleasesUrl,text:t("windowsReleasesLink")})
  ]);
  const title = key => el("h2",{text:t(key)});
  return el("div",{class:"landing"},[
    el("section",{class:"hero grid"},[
      el("div",{class:"intro"},[
        el("h1",{},[t("heroFirst"),el("br"),t("heroLast")]),
        el("p",{text:t("heroBody")}),
        actions,links
      ]),crystal
    ]),
    product(el),
    el("aside",{class:"install"},[el("strong",{text:t("alsoPhone")}),el("span",{text:t("installTv")}),el("span",{text:t("installPhone")})]),
    el("section",{class:"windows-showcase grid",id:"windows"},[
      el("div",{class:"windows-copy"},[
        title("windowsSectionTitle"),
        el("p",{text:t("windowsSectionBody")}),
        el("div",{class:"windows-cta"},[windowsSectionBtn,windowsSectionInfo]),
        el("p",{class:"smartscreen-note",text:t("windowsSmartScreen")})
      ]),
      el("figure",{class:"windows-shot"},[
        el("img",{src:"/assets/windows-home.webp",alt:t("windowsScreenshotAlt"),width:2000,height:1050,loading:"lazy"})
      ])
    ]),
    el("section",{class:"benefits"},[title("features"),
      el("ul",{},["skip","seek","continue","profiles","link","servers","plugins","backup","vision","languages"].map(key =>
        el("li",{},[icon(key),el("div",{},[el("h3",{text:t(key+"Head")}),el("p",{text:t(key+"Copy")})])])))
    ]),
    el("div",{class:"closing grid"},[
      el("section",{},[title("privateHead"),el("p",{text:t("privateBody")}),el("a",{href:"/privacy",text:t("navPrivacy")})]),
      el("section",{},[title("sourceHead"),el("p",{text:t("sourceBody")}),el("a",{href:repo,text:t("github")}),el("a",{href:repo+"/issues",text:t("issues")})])
    ])
  ]);
}

export function newsPage(el) {
  const feed = el("div",{class:"feed",text:t("newsLoading")});
  Promise.all([releases(), windowsReleases()]).then(([androidItems, windowsItems]) => {
    feed.replaceChildren();
    const items = mergeReleases(androidItems, windowsItems);
    if (!items.length) {
      feed.append(el("p",{text:t("newsEmpty")}),el("div",{class:"release-info"},[
        el("a",{href:latest,text:t("platformAndroid")+" - "+t("releases")}),
        el("a",{href:windowsReleasesUrl,text:t("platformWindows")+" - "+t("releases")})
      ]));
      return;
    }
    const options = downloadOptions(androidItems);
    for (const r of items) {
      const isWindows = r.platform === "windows";
      const action = isWindows ? windowsReleaseAction(r) : releaseAction(r, options);
      const link = !action ? null : action.version
        ? el("a",{class:"cta",href:action.url},[icon(isWindows?"windows":"download"),t(isWindows?"downloadSetup":"downloadBuild")+" ",el("bdi",{text:action.version})])
        : el("a",{class:"tag-link",href:action.url,text:t("viewOnGithub")});
      feed.append(el("article",{"data-platform":r.platform},[
        el("div",{class:"release-meta"},[
          el("span",{class:"pill pill-platform",text:t(isWindows?"platformWindows":"platformAndroid")}),
          el("h2",{dir:"ltr",text:r.tag_name}),el("time",{datetime:r.published_at,text:date(r.published_at)}),
          r.prerelease ? el("span",{class:"pill",text:t("beta")}) : null]),
        el("div",{class:"release-body"},[notes(el,String(r.body || "")),link])
      ]));
    }
  });
  return el("section",{class:"news"},[el("h1",{text:t("news")}),el("p",{text:t("newsIntro")}),feed]);
}
