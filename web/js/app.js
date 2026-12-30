import { shell, pageFor, overview, dangerPage, addonActions } from "./portal.js";
import { editSection, loadLibrary, loadSectionView, sectionView, updateStats } from "./account-data.js";
import { itemsPage, serversPage, settingsPage } from "./account-views.js";
import { pluginsView, newPluginViewState } from "./plugin-view.js";
import { landing, newsPage } from "./public.js";
import { repo } from "./releases.js";
import { saveCollection, sectionFromRow } from "./collections.js";
import { collectionsView, profileRow } from "./management.js";
import {
  MIN_PASSWORD_LENGTH,
  deriveKeys,
  normalizeEmail,
} from "./crypto.js";
import {
  ApiError,
  clearSession,
  deleteAccount,
  consumeAuthRedirectParams,
  getUserFromAccessToken,
  loadSession,
  requestPasswordReset,
  resendConfirmation,
  signInWithAuthSecret,
  signOutRemoteAndClear,
  signUpWithAuthSecret,
  updateUserPassword,
} from "./supabase.js";
import {
  ConflictError,
  UndecryptableError,
  changePasswordReencryptAll,
  defaultSyncTransport,
  loadDashboardData,
  saveAddonsWithTransform,
  savePlugins,
  verifyEncKeyAgainstRows,
} from "./sync.js";
import {
  buildHomeRowsModel,
  extractHost,
  fetchManifestInBrowser,
  isHomeEligibleCatalog,
  normalizeManifestUrl,
} from "./addons.js";
import { applyDocumentDirection, getLang, t, toggleLang } from "./i18n.js";

const EMAIL_REGEX = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;

// In-memory state ONLY for encKeyBytes (never persisted to storage).
const appState = {
  route: resolveInitialRoute(),
  authView: "signin",
  pendingConfirmEmail: "",
  activeTab: "overview",
  activeProfile: null,
  stats:null,
  pins: null,
  collections: null,
  library: null,
  session: loadSession(),
  encKeyBytes: null,
  redirectParams: consumeAuthRedirectParams(),
  resetRecoveryToken: "",
  resetEmailPrefill: "",
  resetDone: false,

  loadingDashboard: false,
  addonsSection: null,
  plugins: null,
  pluginView: newPluginViewState(),
  profiles: [],
  devices: [],
  manifestsByUrl: new Map(),
  loadingManifests: false,

  revealedUrls: new Set(),
  pendingRemoveUrl: null,
  addPreview: null, // { manifestUrl, ok, manifest?, error?, reason? }

  statusBanner: null, // { kind: "ok"|"warn"|"error", text: string }
  busy: false,
};

function resolveInitialRoute() {
  const path = (globalThis.location?.pathname || "/").replace(/\/+$/, "") || "/";
  if (path === "/confirmed") return "confirmed";
  if (path === "/reset") return "reset";
  if (path === "/privacy") return "privacy";
  if (path === "/news") return "news";
  if (path === "/account" || path.startsWith("/account/")) return "account";
  return "home";
}

function readAccountPath() {
  const part = location.pathname.split("/")[2];
  appState.activeTab = pageFor(part);
  appState.authView = ["signup","forgot"].includes(part) ? part : "signin";
}

function navigate(path) {
  if (globalThis.history?.pushState) {
    globalThis.history.pushState(null, "", path);
  }
  appState.route = resolveInitialRoute();
  readAccountPath();
  appState.statusBanner = null;
  render();
}

function el(tag, attrs = {}, children = []) {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (v === null || v === undefined || v === false) continue;
    if (k === "class") node.className = v;
    else if (k === "text") node.textContent = v;
    else if (k.startsWith("on") && typeof v === "function") {
      node.addEventListener(k.slice(2).toLowerCase(), v);
    } else if (v === true) {
      node.setAttribute(k, "");
    } else {
      node.setAttribute(k, String(v));
    }
  }
  const list = Array.isArray(children) ? children : [children];
  for (const child of list) {
    if (child === null || child === undefined || child === false) continue;
    if (typeof child === "string") {
      node.appendChild(document.createTextNode(child));
    } else {
      node.appendChild(child);
    }
  }
  return node;
}

function mapApiError(err) {
  if (err instanceof UndecryptableError) return t(err.section === "plugins" ? "pluginUnreadable" : "undecryptableBody");
  if (err instanceof ApiError) {
    switch (err.code) {
      case "INVALID_EMAIL":
        return t("errInvalidEmail");
      case "WEAK_PASSWORD":
        return t("errShortPassword");
      case "WRONG_CREDENTIALS":
        return t("errWrongCredentials");
      case "EMAIL_NOT_CONFIRMED":
        return t("errEmailNotConfirmed");
      case "RATE_LIMITED":
        return t("errRateLimited");
      case "NETWORK":
        return t("errNetwork");
      case "USER_EXISTS":
        return t("errUserExists");
      default:
        return t("errServer");
    }
  }
  return t("errServer");
}

function formatLastSeen(ms) {
  if (!ms || ms <= 0) return "—";
  try {
    return new Intl.DateTimeFormat(getLang() === "ar" ? "ar" : "en", {
      dateStyle: "medium",
      timeStyle: "short",
    }).format(new Date(ms));
  } catch {
    return new Date(ms).toISOString().slice(0, 16).replace("T", " ");
  }
}

async function commitCollection(edit) {
  if (appState.busy || !appState.collections) return;
  appState.busy = true;
  const user = appState.session.userId;
  render();
  try {
    const saved = await saveCollection(user,appState.collections,edit);
    if (appState.session?.userId !== user) return;
    appState.collections = saved;
    appState.statusBanner = {kind:"ok",text:t("saved")};
  } catch {
    appState.statusBanner = {kind:"error",text:t("changedElsewhere")};
  } finally {
    appState.busy = false;
    render();
  }
}

async function commitSection(section, change) {
  if (appState.busy || !appState.session || !appState.encKeyBytes) return;
  const session = appState.session;
  // A private copy: signing out clears the shared key in place.
  const key = appState.encKeyBytes.slice();
  appState.busy = true;
  appState.statusBanner = {kind:"ok",text:t("saving")};
  // Rendering replaces the control that was used; give keyboard users their place back.
  const focused = document.activeElement?.id;
  render();
  let view, banner = {kind:"ok",text:t("saved")};
  try {
    view = sectionView(section, await editSection({userId:session.userId,section,key,change}));
  } catch (err) {
    banner = err instanceof ConflictError
      ? {kind:"warn",text:t("conflictReloaded")}
      : {kind:"error",text:mapApiError(err)};
    try {
      view = await loadSectionView(await defaultSyncTransport.fetchSectionRow(session.userId,section),section,key);
    } catch { /* Offline: keep what is on screen. */ }
  } finally {
    key.fill(0);
  }
  if (appState.session !== session) return;
  if (view && appState.library) appState.library[section] = view;
  updateStats(appState.stats, section, view);
  appState.busy = false;
  appState.statusBanner = banner;
  render();
  if (focused) document.getElementById(focused)?.focus({preventScroll:true});
}

async function fetchDashboard() {
  if (location.pathname === "/account/signup") history.replaceState(null,"","/account");
  if (!appState.session || !appState.encKeyBytes) return;
  appState.loadingDashboard = true;
  render();
  try {
    const session = appState.session;
    const data = await loadDashboardData(session.userId, appState.encKeyBytes);
    const library = await loadLibrary(data.rows, appState.encKeyBytes);
    if (appState.session !== session) return;
    appState.library = library;
    appState.addonsSection = data.addonsSection;
    appState.plugins = data.plugins;
    appState.pluginView = newPluginViewState();
    appState.stats = data.stats;
    appState.profiles = data.profiles;
    appState.activeProfile = data.pins ? data.profiles.find(p=>!data.pins.has(p.id))?.id : null;
    appState.pins = data.pins;
    try { appState.collections = sectionFromRow(data.collectionsRow); }
    catch { appState.collections = null; }
    appState.devices = data.devices;
    appState.loadingDashboard = false;
    render();
    if (data.addonsSection.readable && data.addonsSection.state) {
      loadMissingManifests(data.addonsSection.state.addons);
    }
  } catch (err) {
    appState.loadingDashboard = false;
    if (err instanceof ApiError && err.code === "WRONG_CREDENTIALS") {
      clearLocalCredentials();
    }
    appState.statusBanner = { kind: "error", text: mapApiError(err) };
    render();
  }
}

async function loadMissingManifests(addons) {
  const cache = appState.manifestsByUrl;
  const missing = (addons || []).filter((a) => !appState.manifestsByUrl.has(a.manifestUrl));
  if (missing.length === 0) return;
  appState.loadingManifests = true;
  render();
  await Promise.all(
    missing.map(async (addon) => {
      const res = await fetchManifestInBrowser(addon.manifestUrl, 8000);
      if (res.ok) {
        cache.set(addon.manifestUrl, res.manifest);
      }
    })
  );
  if (cache !== appState.manifestsByUrl) return;
  appState.loadingManifests = false;
  if (["addons","home"].includes(appState.activeTab)) render();
}

function clearLocalCredentials() {
  if (appState.encKeyBytes) {
    appState.encKeyBytes.fill(0);
    appState.encKeyBytes = null;
  }
  clearSession();
  appState.session = null;
  appState.loadingDashboard = false;
  appState.addonsSection = null;
  appState.plugins = null;
  appState.pluginView = newPluginViewState();
  appState.profiles = [];
  appState.pins = appState.collections = appState.library = null;
  appState.devices = [];
  appState.manifestsByUrl = new Map();
  appState.loadingManifests = false;
  appState.stats = appState.activeProfile = null;
  appState.revealedUrls.clear();
  appState.pendingRemoveUrl = null;
  appState.addPreview = null;
}

async function handleSignOut() {
  appState.busy = true;
  render();
  try {
    await signOutRemoteAndClear();
  } finally {
    clearLocalCredentials();
    appState.busy = false;
    appState.authView = "signin";
    appState.statusBanner = null;
    navigate("/account");
  }
}

async function commitAddonsChange(applyChange) {
  if (!appState.session || !appState.encKeyBytes || !appState.addonsSection) return;
  appState.busy = true;
  appState.statusBanner = { kind: "ok", text: t("saving") };
  render();
  try {
    const res = await saveAddonsWithTransform({
      userId: appState.session.userId,
      encKeyBytes: appState.encKeyBytes,
      currentRevision: appState.addonsSection.revision,
      currentState: appState.addonsSection.state,
      readable: appState.addonsSection.readable,
      applyChange,
    });
    appState.addonsSection = {
      ...appState.addonsSection,
      revision: res.revision,
      state: res.state,
    };
    appState.statusBanner =
      res.status === "conflict_reloaded"
        ? { kind: "warn", text: t("conflictReloaded") }
        : { kind: "ok", text: t("saved") };
    appState.busy = false;
    render();
    loadMissingManifests(res.state.addons);
  } catch (err) {
    appState.busy = false;
    appState.statusBanner = { kind: "error", text: mapApiError(err) };
    render();
  }
}

// ------------------------------------------------------------------ Topbar & Footer

function switchLanguage() {
  return el("button",{class:"language",type:"button",lang:getLang()==="en"?"ar":"en",text:t("langSwitch"),
    onClick:()=>{toggleLang();render();}});
}

function renderTopbar() {
  const link = (path,key,route) => el("a",{href:path,text:t(key),
    "aria-current":appState.route===route ? "page" : null});
  const account = appState.session;
  return el("header",{class:"mast"},[
    el("div",{class:"bound"},[
      el("a",{class:"brand",href:"/",dir:"ltr"},[
        el("img",{src:"/favicon.png",alt:"",width:42,height:42}), t("wordmark")
      ]),
      el("nav",{},[link("/","home","home"),link("/news","news","news"),
        link("/account",account?"account":"signInButton","account"),switchLanguage()])
    ])
  ]);
}

function xLink() {
  const svg = document.createElementNS("http://www.w3.org/2000/svg","svg");
  const path = document.createElementNS(svg.namespaceURI,"path");
  svg.setAttribute("viewBox","0 0 24 24");
  svg.setAttribute("aria-hidden","true");
  path.setAttribute("d","M18.244 2.25h3.308l-7.227 8.26 8.502 11.24H16.17l-5.214-6.817L4.99 21.75H1.68l7.73-8.835L1.254 2.25H8.08l4.713 6.231zm-1.161 17.52h1.833L7.084 4.126H5.117z");
  svg.append(path);
  return el("a",{class:"x-link",href:"https://x.com/QuernTV","aria-label":"X @QuernTV",title:"@QuernTV"},[svg]);
}

function renderFooter() {
  return el("footer",{class:"end"},[el("div",{class:"bound"},[
    el("span",{text:t("studio")}),el("a",{href:"/privacy",text:t("navPrivacy")}),
    el("a",{href:"/news",text:t("news")}),el("a",{href:repo,text:t("github")}),
    xLink(),switchLanguage()
  ])]);
}

function renderBanner(banner) {
  if (!banner) return null;
  const cls =
    banner.kind === "error"
      ? "banner banner-error"
      : banner.kind === "warn"
      ? "banner banner-warn"
      : "banner banner-ok";
  return el("div", { class: cls, role: "status" }, [
    banner.title ? el("strong", { text: banner.title }) : null,
    el("span", { text: banner.text }),
  ]);
}

// ------------------------------------------------------------------ Auth Pages

function renderAuthPages() {
  const wrap = el("div", { class: "auth-wrap" });
  const card = el("section", { class: "card" });

  if (appState.authView === "check_email") {
    card.appendChild(el("h1", { text: t("checkEmailTitle") }));
    card.appendChild(
      el("p", {
        class: "subtitle",
        text: t("checkEmailBody", { email: appState.pendingConfirmEmail }),
      })
    );
    if (appState.statusBanner) card.appendChild(renderBanner(appState.statusBanner));
    card.appendChild(
      el("div", { class: "row-actions" }, [
        el("button", {
          type: "button",
          class: "btn btn-primary",
          disabled: appState.busy,
          text: t("resendEmailButton"),
          onClick: async () => {
            appState.busy = true;
            render();
            try {
              await resendConfirmation(appState.pendingConfirmEmail);
              appState.statusBanner = { kind: "ok", text: t("resendSent") };
            } catch (err) {
              appState.statusBanner = { kind: "error", text: mapApiError(err) };
            } finally {
              appState.busy = false;
              render();
            }
          },
        }),
        el("button", {
          type: "button",
          class: "btn",
          text: t("backToSignIn"),
          onClick: () => {
            navigate("/account");
          },
        }),
      ])
    );
    wrap.appendChild(card);
    return wrap;
  }

  if (appState.authView === "forgot") {
    card.appendChild(el("h1", { text: t("forgotTitle") }));
    card.appendChild(
      el("div", { class: "banner banner-warn" }, [
        el("strong", { text: t("forgotWarningTitle") }),
        el("span", { text: t("forgotWarningBody") }),
      ])
    );
    if (appState.statusBanner) card.appendChild(renderBanner(appState.statusBanner));

    const emailInput = el("input", {
      id: "forgot-email",
      type: "email",
      class: "input input-ltr",
      autocomplete: "email",
      required: true,
      placeholder: t("emailPlaceholder"),
    });
    const form = el(
      "form",
      {
        onSubmit: async (e) => {
          e.preventDefault();
          const email = normalizeEmail(emailInput.value);
          if (!EMAIL_REGEX.test(email)) {
            appState.statusBanner = { kind: "error", text: t("errInvalidEmail") };
            render();
            return;
          }
          appState.busy = true;
          appState.statusBanner = null;
          render();
          try {
            await requestPasswordReset(email);
            appState.statusBanner = {
              kind: "ok",
              text: t("resetSentBody", { email }),
            };
          } catch (err) {
            appState.statusBanner = { kind: "error", text: mapApiError(err) };
          } finally {
            appState.busy = false;
            render();
          }
        },
      },
      [
        el("div", { class: "field" }, [
          el("label", { for: "forgot-email", text: t("emailLabel") }),
          emailInput,
        ]),
        el("button", {
          type: "submit",
          class: "btn btn-primary btn-block",
          disabled: appState.busy,
          text: appState.busy ? t("sendingReset") : t("sendResetButton"),
        }),
      ]
    );
    card.appendChild(form);
    card.appendChild(
      el("div", { class: "form-links" }, [
        el("a", {
          href: "/account",
          text: t("backToSignIn"),
          onClick: (e) => {
            e.preventDefault();
            navigate("/account");
          },
        }),
      ])
    );
    wrap.appendChild(card);
    return wrap;
  }

  const isSignUp = appState.authView === "signup";
  card.appendChild(el("h1", { text: isSignUp ? t("signUpTitle") : t("signInTitle") }));
  card.appendChild(
    el("p", { class: "subtitle", text: isSignUp ? t("signUpSubtitle") : t("signInSubtitle") })
  );
  if (appState.statusBanner) card.appendChild(renderBanner(appState.statusBanner));

  const emailInput = el("input", {
    id: "auth-email",
    type: "email",
    class: "input input-ltr",
    autocomplete: "email",
    required: true,
    placeholder: t("emailPlaceholder"),
  });
  const pwInput = el("input", {
    id: "auth-password",
    type: "password",
    class: "input input-ltr",
    autocomplete: isSignUp ? "new-password" : "current-password",
    required: true,
    minlength: String(MIN_PASSWORD_LENGTH),
  });
  const confirmInput = isSignUp
    ? el("input", {
        id: "auth-confirm",
        type: "password",
        class: "input input-ltr",
        autocomplete: "new-password",
        required: true,
        minlength: String(MIN_PASSWORD_LENGTH),
      })
    : null;

  const hidePasswords = [];
  function passwordControl(input) {
    const toggle = el("button", {type:"button", class:"password-toggle", "aria-controls":input.id});
    function reveal(visible) {
      input.type = visible ? "text" : "password";
      toggle.setAttribute("aria-pressed", String(visible));
      toggle.textContent = t(visible ? "hidePassword" : "showPassword");
    }
    toggle.onclick = () => reveal(input.type === "password");
    hidePasswords.push(() => reveal(false));
    reveal(false);
    return el("div", {class:"password-control"}, [input, toggle]);
  }

  const form = el(
    "form",
    {
      onSubmit: async (e) => {
        e.preventDefault();
        hidePasswords.forEach(hide => hide());
        const email = normalizeEmail(emailInput.value);
        const pw = pwInput.value;
        if (!EMAIL_REGEX.test(email)) {
          appState.statusBanner = { kind: "error", text: t("errInvalidEmail") };
          render();
          return;
        }
        if (pw.length < MIN_PASSWORD_LENGTH) {
          appState.statusBanner = { kind: "error", text: t("errShortPassword") };
          render();
          return;
        }
        if (isSignUp && pw !== confirmInput.value) {
          appState.statusBanner = { kind: "error", text: t("errPasswordMismatch") };
          render();
          return;
        }

        appState.busy = true;
        appState.statusBanner = null;
        render();
        try {
          const keys = await deriveKeys(email, pw);
          if (isSignUp) {
            const res = await signUpWithAuthSecret(email, keys.authSecret);
            if (res.confirmed && res.session) {
              appState.session = res.session;
              appState.encKeyBytes = keys.encKeyBytes;
              appState.busy = false;
              await fetchDashboard();
              return;
            }
            keys.encKeyBytes.fill(0);
            appState.pendingConfirmEmail = email;
            appState.authView = "check_email";
          } else {
            const session = await signInWithAuthSecret(email, keys.authSecret);
            appState.session = session;
            appState.encKeyBytes = keys.encKeyBytes;
            appState.busy = false;
            await fetchDashboard();
            return;
          }
        } catch (err) {
          appState.statusBanner = { kind: "error", text: mapApiError(err) };
        } finally {
          appState.busy = false;
          render();
        }
      },
    },
    [
      el("div", { class: "field" }, [
        el("label", { for: "auth-email", text: t("emailLabel") }),
        emailInput,
      ]),
      el("div", { class: "field" }, [
        el("label", { for: "auth-password", text: t("passwordLabel") }),
        passwordControl(pwInput),
      ]),
      confirmInput
        ? el("div", { class: "field" }, [
            el("label", { for: "auth-confirm", text: t("confirmPasswordLabel") }),
            passwordControl(confirmInput),
          ])
        : null,
      el("button", {
        type: "submit",
        class: "btn btn-primary btn-block",
        disabled: appState.busy,
        text: appState.busy
          ? isSignUp
            ? t("signingUp")
            : t("signingIn")
          : isSignUp
          ? t("signUpButton")
          : t("signInButton"),
      }),
    ]
  );

  card.appendChild(form);
  card.appendChild(
    el("div", { class: "form-links" }, [
      el("span", {}, [
        isSignUp ? t("haveAccountPrompt") + " " : t("noAccountPrompt") + " ",
        el("a", {
          href: isSignUp ? "/account" : "/account/signup",
          text: isSignUp ? t("signInLink") : t("createAccountLink"),
          onClick: (e) => {
            e.preventDefault();
            navigate(isSignUp ? "/account" : "/account/signup");
          },
        }),
      ]),
      !isSignUp
        ? el("a", {
            href: "/account/forgot",
            text: t("forgotPasswordLink"),
            onClick: (e) => {
              e.preventDefault();
              navigate("/account/forgot");
            },
          })
        : null,
    ])
  );

  wrap.appendChild(card);
  return wrap;
}

// ------------------------------------------------------------------ Unlock after reload

function renderUnlockPage() {
  const wrap = el("div", { class: "auth-wrap" });
  const card = el("section", { class: "card" });
  card.appendChild(el("h1", { text: t("unlockTitle") }));
  card.appendChild(
    el("p", {
      class: "subtitle",
      text: t("unlockSubtitle", { email: appState.session?.email || "" }),
    })
  );
  if (appState.statusBanner) card.appendChild(renderBanner(appState.statusBanner));

  const pwInput = el("input", {
    id: "unlock-password",
    type: "password",
    class: "input input-ltr",
    autocomplete: "current-password",
    required: true,
  });

  const form = el(
    "form",
    {
      onSubmit: async (e) => {
        e.preventDefault();
        const pw = pwInput.value;
        if (pw.length < MIN_PASSWORD_LENGTH) {
          appState.statusBanner = { kind: "error", text: t("errShortPassword") };
          render();
          return;
        }
        appState.busy = true;
        appState.statusBanner = null;
        render();
        try {
          const email = appState.session.email;
          const keys = await deriveKeys(email, pw);
          const check = await verifyEncKeyAgainstRows(appState.session.userId, keys.encKeyBytes);
          if (check.hasEncryptedRows && !check.ok) {
            keys.encKeyBytes.fill(0);
            appState.statusBanner = { kind: "error", text: t("unlockWrongPassword") };
            appState.busy = false;
            render();
            return;
          }
          if (!check.hasEncryptedRows) {
            // Verify password against Supabase Auth when no encrypted rows exist yet.
            const session = await signInWithAuthSecret(email, keys.authSecret);
            appState.session = session;
          }
          appState.encKeyBytes = keys.encKeyBytes;
          appState.busy = false;
          await fetchDashboard();
        } catch (err) {
          appState.statusBanner = { kind: "error", text: mapApiError(err) };
          appState.busy = false;
          render();
        }
      },
    },
    [
      el("div", { class: "field" }, [
        el("label", { for: "unlock-password", text: t("passwordLabel") }),
        pwInput,
      ]),
      el("button", {
        type: "submit",
        class: "btn btn-primary btn-block",
        disabled: appState.busy,
        text: appState.busy ? t("unlocking") : t("unlockButton"),
      }),
    ]
  );

  card.appendChild(form);
  wrap.appendChild(card);
  return wrap;
}

// ------------------------------------------------------------------ /confirmed & /reset & /privacy

function renderConfirmedPage() {
  const wrap = el("div", { class: "auth-wrap" });
  const card = el("section", { class: "card" });
  const hasError = Boolean(appState.redirectParams?.error);

  card.appendChild(
    el("h1", { text: hasError ? t("confirmedErrorTitle") : t("confirmedTitle") })
  );
  card.appendChild(
    el("p", {
      class: "subtitle",
      text: hasError ? t("confirmedErrorBody") : t("confirmedBody"),
    })
  );
  card.appendChild(
    el("button", {
      type: "button",
      class: "btn btn-primary btn-block",
      text: t("signInButton"),
      onClick: () => {
        appState.authView = "signin";
        navigate("/account");
      },
    })
  );
  wrap.appendChild(card);
  return wrap;
}

function renderResetPage() {
  const wrap = el("div", { class: "auth-wrap" });
  const card = el("section", { class: "card" });

  if (appState.resetDone) {
    card.appendChild(el("h1", { text: t("resetSuccessTitle") }));
    card.appendChild(el("p", { class: "subtitle", text: t("resetSuccessBody") }));
    card.appendChild(
      el("button", {
        type: "button",
        class: "btn btn-primary btn-block",
        text: t("signInButton"),
        onClick: () => {
          appState.authView = "signin";
          navigate("/account");
        },
      })
    );
    wrap.appendChild(card);
    return wrap;
  }

  const token = appState.resetRecoveryToken;
  card.appendChild(el("h1", { text: t("resetPageTitle") }));
  if (!token) {
    card.appendChild(el("div", { class: "banner banner-error", text: t("resetNoToken") }));
    card.appendChild(
      el("button", {
        type: "button",
        class: "btn btn-block",
        text: t("backToSignIn"),
        onClick: () => {
          navigate("/account/forgot");
        },
      })
    );
    wrap.appendChild(card);
    return wrap;
  }

  card.appendChild(el("p", { class: "subtitle", text: t("resetPageSubtitle") }));
  if (appState.statusBanner) card.appendChild(renderBanner(appState.statusBanner));

  const emailInput = el("input", {
    id: "reset-email",
    type: "email",
    class: "input input-ltr",
    autocomplete: "email",
    required: true,
    value: appState.resetEmailPrefill,
    placeholder: t("emailPlaceholder"),
  });
  const pwInput = el("input", {
    id: "reset-password",
    type: "password",
    class: "input input-ltr",
    autocomplete: "new-password",
    required: true,
    minlength: String(MIN_PASSWORD_LENGTH),
  });
  const confirmInput = el("input", {
    id: "reset-confirm",
    type: "password",
    class: "input input-ltr",
    autocomplete: "new-password",
    required: true,
    minlength: String(MIN_PASSWORD_LENGTH),
  });

  const acknowledged = el("input", { type: "checkbox", required: true });
  const form = el(
    "form",
    {
      onSubmit: async (e) => {
        e.preventDefault();
        if (!acknowledged.checked) return;
        const email = normalizeEmail(emailInput.value);
        const pw = pwInput.value;
        if (!EMAIL_REGEX.test(email)) {
          appState.statusBanner = { kind: "error", text: t("errInvalidEmail") };
          render();
          return;
        }
        if (pw.length < MIN_PASSWORD_LENGTH) {
          appState.statusBanner = { kind: "error", text: t("errShortPassword") };
          render();
          return;
        }
        if (pw !== confirmInput.value) {
          appState.statusBanner = { kind: "error", text: t("errPasswordMismatch") };
          render();
          return;
        }
        appState.busy = true;
        appState.statusBanner = null;
        render();
        try {
          const keys = await deriveKeys(email, pw);
          try {
            await updateUserPassword(token, keys.authSecret);
          } catch (err) {
            // The page recommends reusing the old password, which the server refuses to set again.
            if (err?.code !== "SAME_PASSWORD") throw err;
          }
          keys.encKeyBytes.fill(0);
          appState.resetRecoveryToken = "";
          appState.resetDone = true;
        } catch (err) {
          appState.statusBanner = { kind: "error", text: mapApiError(err) };
        } finally {
          appState.busy = false;
          render();
        }
      },
    },
    [
      el("div", { class: "field" }, [
        el("label", { for: "reset-email", text: t("emailLabel") }),
        emailInput,
      ]),
      el("div", { class: "field" }, [
        el("label", { for: "reset-password", text: t("newPasswordLabel") }),
        pwInput,
      ]),
      el("div", { class: "field" }, [
        el("label", { for: "reset-confirm", text: t("confirmNewPasswordLabel") }),
        confirmInput,
      ]),
      el("div", { class: "banner banner-warn" }, [
        el("strong", { text: t("forgotWarningTitle") }),
        el("span", { text: t("forgotWarningBody") }),
        el("strong", { text: t("resetReuse") }),
      ]),
      el("label", { class: "reset-ack" }, [acknowledged, " ", t("resetAcknowledge")]),
      el("button", {
        type: "submit",
        class: "btn btn-primary btn-block",
        disabled: appState.busy,
        text: appState.busy ? t("updatingPassword") : t("setNewPasswordButton"),
      }),
    ]
  );

  card.appendChild(form);
  wrap.appendChild(card);
  return wrap;
}

function renderPrivacyPage() {
  const card = el("article", { class: "card privacy-prose" }, [
    el("h1", { text: t("privacyTitle") }),
    el("p", { class: "subtitle", text: t("privacyUpdated") }),
    el("h2", { text: t("privacyStoredHeading") }),
    el("p", { text: t("privacyStoredBody") }),
    el("h2", { text: t("privacyEncryptedHeading") }),
    el("p", { text: t("privacyEncryptedBody") }),
    el("h2", { text: t("privacyTrackingHeading") }),
    el("p", { text: t("privacyTrackingBody") }),
    el("h2", { text: t("privacyDeleteHeading") }),
    el("p", { text: t("privacyDeleteBody") }),
    el("button", {
      type: "button",
      class: "btn",
      text: appState.session ? t("backToAccount") : t("backToSignIn"),
      onClick: () => navigate("/account"),
    }),
  ]);
  return card;
}

// ------------------------------------------------------------------ Dashboard

async function commitPlugins(edits,added = false) {
  const {session,encKeyBytes,plugins,pluginView} = appState;
  if (!session || !encKeyBytes || !plugins || appState.busy) return;
  appState.busy = true;
  appState.statusBanner = {kind:"ok",text:t("saving")};
  render();
  try {
    const result = await savePlugins(session.userId,encKeyBytes,plugins,edits);
    if (appState.session !== session) return;
    appState.plugins = result;
    if (added) {
      pluginView.editId = null;
      pluginView.url = "";
      pluginView.preview = null;
    }
    appState.statusBanner = result.conflict ? {kind:"warn",text:t("conflictReloaded")} : {kind:"ok",text:t("saved")};
  } catch (err) {
    if (appState.session === session) appState.statusBanner = {kind:"error",text:mapApiError(err)};
  } finally {
    appState.busy = false;
    render();
  }
}

function renderDashboard() {
  const {root,main:container} = shell(el,appState,navigate,handleSignOut);

  if (appState.statusBanner) {
    container.appendChild(renderBanner(appState.statusBanner));
  }

  if (appState.loadingDashboard) {
    container.appendChild(el("div", { class: "card empty", text: t("loadingCatalogs") }));
    return root;
  }

  if (appState.activeTab === "overview") {
    container.append(overview(el,appState,id=>{appState.activeProfile=id;render();}));
  } else if (appState.activeTab === "delete") {
    container.append(dangerPage(el,appState,async typed=>{
      await deleteAccount(appState.session,typed);
      clearLocalCredentials();
      location.replace("/account");
    }));
  } else if (appState.activeTab === "addons") {
    container.appendChild(renderAddonsTab());
  } else if (appState.activeTab === "plugins") {
    container.appendChild(pluginsView(el,appState.plugins,appState.pluginView,appState.busy,commitPlugins,attachDragReorder));
  } else if (appState.activeTab === "home") {
    container.appendChild(renderHomeRowsTab());
  } else if (appState.activeTab === "collections") {
    container.appendChild(collectionsView(el,appState.collections,appState.busy,commitCollection));
  } else if (appState.activeTab === "profiles") {
    container.appendChild(renderProfilesDevicesTab());
  } else if (appState.activeTab === "devices") {
    container.appendChild(renderProfilesDevicesTab(true));
  } else if (appState.activeTab === "password") {
    container.appendChild(renderSecurityTab());
  } else if (appState.activeTab === "progress" || appState.activeTab === "saved") {
    const section = appState.activeTab === "saved" ? "favorites" : "progress";
    container.append(itemsPage(el,appState,section,id=>{appState.activeProfile=id;render();},commitSection));
  } else if (appState.activeTab === "servers") {
    container.append(serversPage(el,appState,commitSection));
  } else if (appState.activeTab === "tv" || appState.activeTab === "phone") {
    container.append(settingsPage(el,appState,appState.activeTab,commitSection));
  }

  return root;
}

function attachDragReorder(listEl, onReorder) {
  let dragFromIndex = -1;
  listEl.addEventListener("dragstart", (e) => {
    const li = e.target.closest("li[data-index]");
    if (!li) return;
    dragFromIndex = Number(li.dataset.index);
    li.classList.add("dragging");
    e.dataTransfer.effectAllowed = "move";
  });
  listEl.addEventListener("dragover", (e) => {
    const li = e.target.closest("li[data-index]");
    if (!li) return;
    e.preventDefault();
    e.dataTransfer.dropEffect = "move";
    for (const child of listEl.children) child.classList.remove("drag-over");
    li.classList.add("drag-over");
  });
  listEl.addEventListener("dragleave", (e) => {
    const li = e.target.closest("li[data-index]");
    if (li) li.classList.remove("drag-over");
  });
  listEl.addEventListener("drop", (e) => {
    e.preventDefault();
    const li = e.target.closest("li[data-index]");
    for (const child of listEl.children) {
      child.classList.remove("drag-over");
      child.classList.remove("dragging");
    }
    if (!li || dragFromIndex < 0) return;
    const toIndex = Number(li.dataset.index);
    if (toIndex !== dragFromIndex && Number.isFinite(toIndex)) {
      onReorder(dragFromIndex, toIndex);
    }
    dragFromIndex = -1;
  });
  listEl.addEventListener("dragend", () => {
    for (const child of listEl.children) {
      child.classList.remove("drag-over");
      child.classList.remove("dragging");
    }
    dragFromIndex = -1;
  });
}

function moveArrayItem(arr, from, to) {
  const copy = [...arr];
  const [item] = copy.splice(from, 1);
  copy.splice(to, 0, item);
  return copy;
}

function renderAddonsTab() {
  const frag = el("div");
  const sec = appState.addonsSection;

  if (!sec || !sec.readable) {
    frag.appendChild(
      el("section", { class: "card" }, [
        el("div", { class: "banner banner-error" }, [
          el("strong", { text: t("undecryptableTitle") }),
          el("span", { text: t("undecryptableBody") }),
        ]),
      ])
    );
    return frag;
  }

  const addons = sec.state.addons;

  // Add addon card
  const urlInput = el("input", {
    id: "addon-url-input",
    type: "url",
    class: "input input-ltr",
    placeholder: t("manifestUrlPlaceholder"),
    value: appState.addPreview?.manifestUrl || "",
  });

  const addCard = el("section", { class: "card" }, [
    el("h2", { text: t("addAddonHeading") }),
    el(
      "form",
      {
        class: "inline-form",
        onSubmit: async (e) => {
          e.preventDefault();
          const normalized = normalizeManifestUrl(urlInput.value);
          if (!normalized) return;
          if (addons.some((a) => normalizeManifestUrl(a.manifestUrl) === normalized)) {
            appState.statusBanner = { kind: "error", text: t("duplicateAddonError") };
            appState.addPreview = null;
            render();
            return;
          }
          appState.busy = true;
          appState.statusBanner = null;
          appState.addPreview = null;
          render();
          const res = await fetchManifestInBrowser(normalized, 8000);
          appState.busy = false;
          if (res.ok) {
            appState.addPreview = { manifestUrl: res.manifestUrl, ok: true, manifest: res.manifest };
          } else if (res.error === "INVALID_MANIFEST") {
            appState.statusBanner = { kind: "error", text: t("manifestInvalidError") };
          } else {
            appState.addPreview = { manifestUrl: res.manifestUrl, ok: false, error: res.error };
          }
          render();
        },
      },
      [
        urlInput,
        el("button", {
          type: "submit",
          class: "btn btn-primary",
          disabled: appState.busy,
          text: appState.busy ? t("checkingManifest") : t("checkManifestButton"),
        }),
      ]
    ),
  ]);

  if (appState.addPreview) {
    const pv = appState.addPreview;
    if (pv.ok) {
      const m = pv.manifest;
      const eligibleCount = (m.catalogs || []).filter(isHomeEligibleCatalog).length;
      addCard.appendChild(
        el("div", { class: "preview-box" }, [
          el("h3", { text: m.name }),
          el("p", {
            class: "item-meta",
            text: t("manifestPreviewMeta", { count: eligibleCount, version: m.version }),
          }),
          el("div", { class: "row-actions" }, [
            el("button", {
              type: "button",
              class: "btn btn-primary btn-sm",
              disabled: appState.busy,
              text: t("confirmAddButton"),
              onClick: async () => {
                const entry = {
                  manifestUrl: pv.manifestUrl,
                  name: m.name,
                  enabled: true,
                };
                appState.manifestsByUrl.set(pv.manifestUrl, m);
                appState.addPreview = null;
                await commitAddonsChange((cur) => {
                  if (cur.addons.some((a) => normalizeManifestUrl(a.manifestUrl) === entry.manifestUrl)) {
                    return cur;
                  }
                  return { ...cur, addons: [...cur.addons, { ...entry, order: cur.addons.length }] };
                });
              },
            }),
            el("button", {
              type: "button",
              class: "btn btn-sm",
              text: t("cancelButton"),
              onClick: () => {
                appState.addPreview = null;
                render();
              },
            }),
          ]),
        ])
      );
    } else {
      const fallbackName = extractHost(pv.manifestUrl);
      addCard.appendChild(
        el("div", { class: "preview-box" }, [
          el("div", { class: "banner banner-warn", text: t("manifestCorsWarning") }),
          el("div", { class: "row-actions" }, [
            el("button", {
              type: "button",
              class: "btn btn-primary btn-sm",
              disabled: appState.busy,
              text: t("addAnywayButton"),
              onClick: async () => {
                const entry = {
                  manifestUrl: pv.manifestUrl,
                  name: fallbackName,
                  enabled: true,
                };
                appState.addPreview = null;
                await commitAddonsChange((cur) => {
                  if (cur.addons.some((a) => normalizeManifestUrl(a.manifestUrl) === entry.manifestUrl)) {
                    return cur;
                  }
                  return { ...cur, addons: [...cur.addons, { ...entry, order: cur.addons.length }] };
                });
              },
            }),
            el("button", {
              type: "button",
              class: "btn btn-sm",
              text: t("cancelButton"),
              onClick: () => {
                appState.addPreview = null;
                render();
              },
            }),
          ]),
        ])
      );
    }
  }

  frag.appendChild(addCard);

  // Installed addons list card
  const listCard = el("section", { class: "card" }, [
    el("div", { class: "section-header" }, [
      el("div", {}, [
        el("h2", { text: t("addonsTitle") }),
        el("p", { class: "subtitle", text: t("addonsSubtitle") }),
      ]),
    ]),
  ]);

  if (addons.length === 0) {
    listCard.appendChild(el("p", { class: "empty", text: t("emptyAddons") }));
  } else {
    listCard.appendChild(el("p", { class: "item-meta", text: t("dragHint") }));
    const ul = el("ul", { class: "list" });

    addons.forEach((addon, idx) => {
      const isRevealed = appState.revealedUrls.has(addon.manifestUrl);
      const displayUrl = isRevealed ? addon.manifestUrl : extractHost(addon.manifestUrl);
      const isConfirmingRemove = appState.pendingRemoveUrl === addon.manifestUrl;

      const li = el(
        "li",
        {
          class: "list-item",
          draggable: "true",
          "data-index": String(idx),
        },
        [
          el("span", { class: "drag-handle", "aria-hidden": "true", text: "⋮⋮" }),
          el("div", { class: "item-main" }, [
            el("div", { class: "item-title" }, [
              el("span", { text: addon.name || extractHost(addon.manifestUrl) }),
              el("span", {
                class: addon.enabled ? "pill pill-accent" : "pill pill-muted",
                text: addon.enabled ? t("enabledLabel") : t("disabledLabel"),
              }),
            ]),
            el("div", { class: "item-meta mono input-ltr", text: displayUrl }),
          ]),
          el("div", { class: "row-actions" }, [
            ...addonActions(el,appState,addon,commitAddonsChange),
            el("button", {
              type: "button",
              class: "btn btn-sm btn-ghost",
              text: isRevealed ? t("hideUrl") : t("showUrl"),
              onClick: () => {
                if (isRevealed) appState.revealedUrls.delete(addon.manifestUrl);
                else appState.revealedUrls.add(addon.manifestUrl);
                render();
              },
            }),
            el("button", {
              type: "button",
              class: "btn btn-sm",
              disabled: appState.busy,
              text: addon.enabled ? t("disabledLabel") : t("enabledLabel"),
              onClick: () =>
                commitAddonsChange((cur) => ({
                  ...cur,
                  addons: cur.addons.map((a) =>
                    a.manifestUrl === addon.manifestUrl ? { ...a, enabled: !a.enabled } : a
                  ),
                })),
            }),
            el("button", {
              type: "button",
              class: "btn btn-sm",
              disabled: appState.busy || idx === 0,
              "aria-label": t("moveUp"),
              text: "↑",
              onClick: () =>
                commitAddonsChange((cur) => ({
                  ...cur,
                  addons: moveArrayItem(cur.addons, idx, idx - 1),
                })),
            }),
            el("button", {
              type: "button",
              class: "btn btn-sm",
              disabled: appState.busy || idx === addons.length - 1,
              "aria-label": t("moveDown"),
              text: "↓",
              onClick: () =>
                commitAddonsChange((cur) => ({
                  ...cur,
                  addons: moveArrayItem(cur.addons, idx, idx + 1),
                })),
            }),
            el("button", {
              type: "button",
              class: "btn btn-sm btn-danger",
              disabled: appState.busy,
              text: t("removeButton"),
              onClick: () => {
                appState.pendingRemoveUrl = addon.manifestUrl;
                render();
              },
            }),
          ]),
          isConfirmingRemove
            ? el("div", { class: "confirm-bar" }, [
                el("span", {
                  text: t("confirmRemovePrompt", {
                    name: addon.name || extractHost(addon.manifestUrl),
                  }),
                }),
                el("div", { class: "row-actions" }, [
                  el("button", {
                    type: "button",
                    class: "btn btn-sm btn-danger",
                    disabled: appState.busy,
                    text: t("confirmRemoveButton"),
                    onClick: async () => {
                      appState.pendingRemoveUrl = null;
                      await commitAddonsChange((cur) => ({
                        ...cur,
                        addons: cur.addons.filter((a) => a.manifestUrl !== addon.manifestUrl),
                      }));
                    },
                  }),
                  el("button", {
                    type: "button",
                    class: "btn btn-sm",
                    text: t("cancelButton"),
                    onClick: () => {
                      appState.pendingRemoveUrl = null;
                      render();
                    },
                  }),
                ]),
              ])
            : null,
        ]
      );
      ul.appendChild(li);
    });

    attachDragReorder(ul, (from, to) => {
      commitAddonsChange((cur) => ({
        ...cur,
        addons: moveArrayItem(cur.addons, from, to),
      }));
    });
    listCard.appendChild(ul);
  }

  frag.appendChild(listCard);
  return frag;
}

function renderHomeRowsTab() {
  const sec = appState.addonsSection;
  if (!sec || !sec.readable) {
    return el("section", { class: "card" }, [
      el("div", { class: "banner banner-error" }, [
        el("strong", { text: t("undecryptableTitle") }),
        el("span", { text: t("undecryptableBody") }),
      ]),
    ]);
  }

  const state = sec.state;
  const { orderedRows } = buildHomeRowsModel(
    state.addons,
    appState.manifestsByUrl,
    state.hiddenCatalogKeys,
    state.homeRowOrder
  );

  const card = el("section", { class: "card" }, [
    el("div", { class: "section-header" }, [
      el("div", {}, [
        el("h2", { text: t("homeRowsTitle") }),
        el("p", { class: "subtitle", text: t("homeRowsSubtitle") }),
      ]),
      el("button", {
        type: "button",
        class: "btn btn-sm",
        disabled: appState.busy || state.homeRowOrder.length === 0,
        text: t("resetOrderButton"),
        onClick: () =>
          commitAddonsChange((cur) => ({
            ...cur,
            homeRowOrder: [],
          })),
      }),
    ]),
  ]);

  if (appState.loadingManifests) {
    card.appendChild(el("p", { class: "item-meta", text: t("loadingCatalogs") }));
  }

  if (orderedRows.length === 0) {
    card.appendChild(el("p", { class: "empty", text: t("emptyHomeRows") }));
    return card;
  }

  card.appendChild(el("p", { class: "item-meta", text: t("dragHint") }));
  const ul = el("ul", { class: "list" });

  const applyNewRowOrder = (fromIdx, toIdx) => {
    const keys = orderedRows.map((r) => r.rowId);
    const reordered = moveArrayItem(keys, fromIdx, toIdx);
    commitAddonsChange((cur) => ({
      ...cur,
      homeRowOrder: reordered,
    }));
  };

  orderedRows.forEach((row, idx) => {
    const isReadonly = row.kind === "readonly";
    let titleText;
    let metaText;
    if (isReadonly) {
      titleText =
        row.specialType === "tmdb"
          ? t("specialTmdb")
          : row.specialType === "server"
          ? t("specialServer")
          : row.specialType === "collection"
          ? t("specialCollection")
          : t("specialUnknown");
      metaText = row.rowId;
    } else {
      titleText = row.catalogName;
      metaText = row.optionLabel
        ? t("catalogMetaWithOption", {
            addon: row.addonName,
            type: row.type,
            option: row.optionLabel,
          })
        : t("catalogMeta", { addon: row.addonName, type: row.type });
    }

    const li = el(
      "li",
      {
        class: "list-item",
        draggable: "true",
        "data-index": String(idx),
      },
      [
        el("span", { class: "drag-handle", "aria-hidden": "true", text: "⋮⋮" }),
        el("div", { class: "item-main" }, [
          el("div", { class: "item-title" }, [
            el("span", { text: titleText }),
            isReadonly
              ? el("span", { class: "pill pill-muted", text: t("readonlyTag") })
              : el("span", {
                  class: row.hidden ? "pill pill-muted" : "pill pill-accent",
                  text: row.hidden ? t("rowHidden") : t("rowVisible"),
                }),
          ]),
          el("div", { class: isReadonly ? "item-meta mono" : "item-meta", text: metaText }),
        ]),
        el("div", { class: "row-actions" }, [
          !isReadonly
            ? el("button", {
                type: "button",
                class: "btn btn-sm",
                disabled: appState.busy,
                text: row.hidden ? t("rowVisible") : t("rowHidden"),
                onClick: () =>
                  commitAddonsChange((cur) => {
                    const set = new Set(cur.hiddenCatalogKeys);
                    if (set.has(row.visibilityKey)) set.delete(row.visibilityKey);
                    else set.add(row.visibilityKey);
                    return { ...cur, hiddenCatalogKeys: Array.from(set) };
                  }),
              })
            : null,
          el("button", {
            type: "button",
            class: "btn btn-sm",
            disabled: appState.busy || idx === 0,
            "aria-label": t("moveUp"),
            text: "↑",
            onClick: () => applyNewRowOrder(idx, idx - 1),
          }),
          el("button", {
            type: "button",
            class: "btn btn-sm",
            disabled: appState.busy || idx === orderedRows.length - 1,
            "aria-label": t("moveDown"),
            text: "↓",
            onClick: () => applyNewRowOrder(idx, idx + 1),
          }),
        ]),
      ]
    );
    ul.appendChild(li);
  });

  attachDragReorder(ul, applyNewRowOrder);
  card.appendChild(ul);
  return card;
}

function renderProfilesDevicesTab(devicesOnly=false) {
  const frag = el("div");

  // Profiles card (read-only)
  const profilesCard = el("section", { class: "card" }, [
    el("h2", { text: t("profilesTitle") }),
    el("p", { class: "subtitle", text: t("profilesSubtitle") }),
  ]);
  if (appState.profiles.length === 0) {
    profilesCard.appendChild(el("p", { class: "empty", text: t("emptyProfiles") }));
  } else {
    const ul = el("ul", { class: "list" });
    for (const p of appState.profiles) {
      ul.append(profileRow(el,p,appState.pins,appState.session.userId));
    }
    profilesCard.appendChild(ul);
  }
  if (!devicesOnly) return profilesCard;

  // Devices card (read-only; remove button intentionally omitted per spec)
  const devicesCard = el("section", { class: "card" }, [
    el("h2", { text: t("devicesTitle") }),
    el("p", { class: "subtitle", text: t("devicesSubtitle") }),
  ]);
  if (appState.devices.length === 0) {
    devicesCard.appendChild(el("p", { class: "empty", text: t("emptyDevices") }));
  } else {
    const ul = el("ul", { class: "list" });
    for (const d of appState.devices) {
      ul.appendChild(
        el("li", { class: "list-item" }, [
          el("div", { class: "item-main" }, [
            el("div", { class: "item-title" }, [
              el("span", { text: d.name }),
              d.appVersion
                ? el("span", {
                    class: "pill",
                    text: t("appVersionLabel", { version: d.appVersion }),
                  })
                : null,
            ]),
            el("div", {
              class: "item-meta",
              text: [d.model, t("lastSeenLabel", { time: formatLastSeen(d.lastSeen) })]
                .filter(Boolean)
                .join(", "),
            }),
          ]),
        ])
      );
    }
    devicesCard.appendChild(ul);
  }
  frag.appendChild(devicesCard);

  return frag;
}

function renderSecurityTab() {
  const card = el("section", { class: "card" }, [
    el("h2", { text: t("changePwTitle") }),
    el("p", { class: "subtitle", text: t("changePwSubtitle") }),
  ]);

  const currentPw = el("input", {
    id: "cpw-current",
    type: "password",
    class: "input input-ltr",
    autocomplete: "current-password",
    required: true,
    minlength: String(MIN_PASSWORD_LENGTH),
  });
  const newPw = el("input", {
    id: "cpw-new",
    type: "password",
    class: "input input-ltr",
    autocomplete: "new-password",
    required: true,
    minlength: String(MIN_PASSWORD_LENGTH),
  });
  const confirmPw = el("input", {
    id: "cpw-confirm",
    type: "password",
    class: "input input-ltr",
    autocomplete: "new-password",
    required: true,
    minlength: String(MIN_PASSWORD_LENGTH),
  });

  const form = el(
    "form",
    {
      onSubmit: async (e) => {
        e.preventDefault();
        if (currentPw.value.length < MIN_PASSWORD_LENGTH || newPw.value.length < MIN_PASSWORD_LENGTH) {
          appState.statusBanner = { kind: "error", text: t("errShortPassword") };
          render();
          return;
        }
        if (newPw.value !== confirmPw.value) {
          appState.statusBanner = { kind: "error", text: t("errPasswordMismatch") };
          render();
          return;
        }
        appState.busy = true;
        appState.statusBanner = null;
        render();
        try {
          const email = appState.session.email;
          const oldKeys = await deriveKeys(email, currentPw.value);
          const newKeys = await deriveKeys(email, newPw.value);
          try {
            const res = await changePasswordReencryptAll({
              userId: appState.session.userId,
              oldEncKeyBytes: oldKeys.encKeyBytes,
              newEncKeyBytes: newKeys.encKeyBytes,
              newAuthSecret: newKeys.authSecret,
            });
            if (appState.encKeyBytes) appState.encKeyBytes.fill(0);
            appState.encKeyBytes = newKeys.encKeyBytes;
            appState.statusBanner = {
              kind: "ok",
              text: t("changePwSuccess", { count: res.reencryptedCount }),
            };
          } catch (err) {
            newKeys.encKeyBytes.fill(0);
            if (err instanceof UndecryptableError) {
              appState.statusBanner = { kind: "error", text: t("changePwOldWrong") };
            } else {
              appState.statusBanner = { kind: "error", text: mapApiError(err) };
            }
          } finally {
            oldKeys.encKeyBytes.fill(0);
          }
        } finally {
          appState.busy = false;
          render();
        }
      },
    },
    [
      el("div", { class: "field" }, [
        el("label", { for: "cpw-current", text: t("currentPasswordLabel") }),
        currentPw,
      ]),
      el("div", { class: "field" }, [
        el("label", { for: "cpw-new", text: t("newPasswordLabel") }),
        newPw,
      ]),
      el("div", { class: "field" }, [
        el("label", { for: "cpw-confirm", text: t("confirmNewPasswordLabel") }),
        confirmPw,
      ]),
      el("button", {
        type: "submit",
        class: "btn btn-primary",
        disabled: appState.busy,
        text: appState.busy ? t("changingPw") : t("changePwButton"),
      }),
    ]
  );

  card.appendChild(form);
  return card;
}

// ------------------------------------------------------------------ Root render & bootstrap

function render() {
  applyDocumentDirection();
  const root = document.getElementById("app");
  if (!root) return;
  root.replaceChildren();
  root.appendChild(renderTopbar());

  const route = appState.route;
  document.title = route === "home" ? "Quern" : "Quern | " + t(({account:"account",news:"news",privacy:"navPrivacy",confirmed:"confirmedTitle",reset:"resetPageTitle"})[route]);
  const main = el("main", { class: ["home","news"].includes(route) ? "bound public" : "main" });
  if (route==="account" && appState.session && appState.encKeyBytes) main.classList.add("portal-wrap");
  if (route==="account" && appState.session && !appState.encKeyBytes) {
    main.append(el("div",{class:"session-bar"},[
      el("bdi",{text:appState.session.email}),
      el("button",{class:"btn btn-sm",disabled:appState.busy,text:t("signOut"),onClick:handleSignOut})
    ]));
  }
  if (route === "home") {
    main.append(landing(el));
  } else if (route === "news") {
    main.append(newsPage(el));
  } else if (route === "privacy") {
    main.appendChild(renderPrivacyPage());
  } else if (appState.route === "confirmed") {
    main.appendChild(renderConfirmedPage());
  } else if (appState.route === "reset") {
    main.appendChild(renderResetPage());
  } else if (!appState.session) {
    main.appendChild(renderAuthPages());
  } else if (!appState.encKeyBytes) {
    main.appendChild(renderUnlockPage());
  } else {
    main.appendChild(renderDashboard());
  }
  root.appendChild(main);
  root.appendChild(renderFooter());
}

async function init() {
  readAccountPath();
  globalThis.addEventListener("popstate", () => {
    appState.route = resolveInitialRoute();
    readAccountPath();
    render();
  });

  if (appState.route === "reset" && appState.redirectParams?.accessToken) {
    appState.resetRecoveryToken = appState.redirectParams.accessToken;
    try {
      const user = await getUserFromAccessToken(appState.resetRecoveryToken);
      if (user?.email) {
        appState.resetEmailPrefill = normalizeEmail(user.email);
      }
    } catch {
      // User can still enter email manually.
    }
  }

  render();
}

init();
