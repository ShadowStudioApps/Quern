import { t, getLang } from "./i18n.js";
import { repo, latest, releases, downloadOptions, notes } from "./releases.js";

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
  download:"M12 3v12m-5-5 5 5 5-5M4 16v4h16v-4"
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
  const screen = name => el("div",{class:name},[
    el("div",{class:"rail"},[el("img",{src:"/favicon.png",alt:""}), ...["home","search","library","profiles"].map(icon)]),
    el("div",{class:"display"},[
      el("div",{class:"film-band"},[el("i"),el("i"),el("i"),icon("skip")]),
      ...[0,1].map(() => el("div",{class:"shelf"},Array.from({length:7},()=>el("i"))))
    ])
  ]);
  return el("div",{class:"product","aria-hidden":"true"},[screen("tv"),screen("phone")]);
}

const date = iso => new Date(iso).toLocaleDateString(getLang(),{year:"numeric",month:"long",day:"numeric",timeZone:"UTC"});

let swept = false;
export function landing(el, signedIn) {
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
  const download = el("a",{class:"cta"},[icon("download"),t("download")]);
  const info = el("div",{class:"build-info"});
  const actions = el("div",{class:"hero-actions"},[el("div",{},[download,info])]);
  releases().then(items => {
    const result = downloadOptions(items);
    download.href = result.url;
    if (result.version) info.append(el("bdi",{text:result.version}),el("time",{datetime:result.date,text:date(result.date)}));
    if (result.beta) actions.append(el("div",{},[
      el("a",{class:"secondary",href:result.beta.url},[icon("download"),t("downloadBeta")]),
      el("div",{class:"build-info"},[el("bdi",{text:result.beta.version})]),
      el("div",{class:"beta-note",text:t("betaNote")})
    ]));
  });
  const links = el("div",{class:"release-info"},[
    el("a",{href:repo+"/releases",text:t("allReleases")}),
    el("a",{href:"/news",text:t("news")}),
    el("a",{href:"/account",text:t(signedIn?"account":"signInButton")})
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
    el("section",{class:"benefits grid"},[title("features"),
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
  releases().then(items=>{
    feed.replaceChildren();
    if (!items.length) feed.append(el("p",{text:t("newsEmpty")}),el("a",{href:latest,text:t("releases")}));
    for (const r of items) {
      feed.append(el("article",{},[
        el("div",{},[el("h2",{dir:"ltr",text:r.tag_name}),el("time",{datetime:r.published_at,text:date(r.published_at)}),
          r.prerelease ? el("span",{class:"pill",text:t("beta")}) : null]),
        notes(el,String(r.body || ""))
      ]));
    }
  });
  return el("section",{class:"news"},[el("h1",{text:t("news")}),el("p",{text:t("newsIntro")}),feed]);
}
