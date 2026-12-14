import { STRINGS_EN } from "./strings-en.js";
import { STRINGS_AR } from "./strings-ar.js";

const LANG_KEY = "quern_web_lang";
const DICTS = { en: STRINGS_EN, ar: STRINGS_AR };

let currentLang = detectInitialLang();

function detectInitialLang() {
  try {
    const saved = globalThis.sessionStorage?.getItem(LANG_KEY);
    if (saved === "ar" || saved === "en") return saved;
  } catch {
    // Ignore storage failures.
  }
  const navLang = (globalThis.navigator?.language || "en").toLowerCase();
  return navLang.startsWith("ar") ? "ar" : "en";
}

export function getLang() {
  return currentLang;
}

export function setLang(lang) {
  currentLang = lang === "ar" ? "ar" : "en";
  try {
    globalThis.sessionStorage?.setItem(LANG_KEY, currentLang);
  } catch {
    // Ignore storage failures.
  }
  applyDocumentDirection();
}

export function toggleLang() {
  setLang(currentLang === "ar" ? "en" : "ar");
  return currentLang;
}

export function applyDocumentDirection() {
  if (typeof document === "undefined") return;
  document.documentElement.lang = currentLang;
  document.documentElement.dir = currentLang === "ar" ? "rtl" : "ltr";
  document.title = t("appTitle");
}

export function t(key, vars = null) {
  const dict = DICTS[currentLang] || STRINGS_EN;
  let text = dict[key] ?? STRINGS_EN[key] ?? key;
  if (vars) {
    for (const [k, v] of Object.entries(vars)) {
      text = text.replaceAll(`{${k}}`, String(v));
    }
  }
  return text;
}
