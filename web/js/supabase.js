/**
 * Plain fetch client for Supabase Auth and PostgREST (no supabase-js).
 * Mirrors app/src/main/java/com/quern/app/data/sync/QuernAccount.kt.
 *
 * Persistence policy:
 * - Access & refresh tokens, userId, email, signedInAt live in sessionStorage ONLY.
 * - Encryption key (encKey) is NEVER persisted; it stays in memory in app state.
 */

import { SUPABASE_URL, SUPABASE_PUBLISHABLE_KEY, WEBSITE_URL } from "./config.js";
import { normalizeEmail } from "./crypto.js";

const SESSION_KEY = "quern_web_session_v1";

export class ApiError extends Error {
  constructor(code, message, status = 0) {
    super(message);
    this.name = "ApiError";
    this.code = code;
    this.status = status;
  }
}

export function loadSession() {
  try {
    const raw = globalThis.sessionStorage?.getItem(SESSION_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw);
    if (!parsed || typeof parsed.accessToken !== "string" || !parsed.accessToken) return null;
    return {
      accessToken: parsed.accessToken,
      refreshToken: parsed.refreshToken || "",
      userId: parsed.userId || "",
      email: parsed.email || "",
      signedInAt: parsed.signedInAt || "",
    };
  } catch {
    return null;
  }
}

export function saveSession(session) {
  if (!globalThis.sessionStorage) return;
  if (!session) {
    globalThis.sessionStorage.removeItem(SESSION_KEY);
    return;
  }
  const clean = {
    accessToken: String(session.accessToken || ""),
    refreshToken: String(session.refreshToken || ""),
    userId: String(session.userId || ""),
    email: normalizeEmail(session.email || ""),
    signedInAt: String(session.signedInAt || ""),
  };
  globalThis.sessionStorage.setItem(SESSION_KEY, JSON.stringify(clean));
}

export function clearSession() {
  try {
    globalThis.sessionStorage?.removeItem(SESSION_KEY);
  } catch {
    // Ignore storage failures on restricted contexts.
  }
}

function classifyServerError(status, bodyText) {
  let obj = null;
  try {
    obj = JSON.parse(bodyText);
  } catch {
    obj = null;
  }
  const errorCode = String(obj?.error_code || obj?.error || "");
  const message =
    obj?.msg || obj?.error_description || obj?.message || `HTTP ${status}`;

  let code = "SERVER";
  if (status === 429 || errorCode.includes("rate_limit")) {
    code = "RATE_LIMITED";
  } else if (errorCode === "email_not_confirmed") {
    code = "EMAIL_NOT_CONFIRMED";
  } else if (errorCode === "weak_password") {
    code = "WEAK_PASSWORD";
  } else if (errorCode === "same_password") {
    code = "SAME_PASSWORD";
  } else if (
    errorCode === "invalid_credentials" ||
    errorCode === "refresh_token_not_found" ||
    errorCode === "refresh_token_already_used" ||
    status === 401
  ) {
    code = "WRONG_CREDENTIALS";
  } else if (errorCode === "email_address_invalid") {
    code = "INVALID_EMAIL";
  } else if (errorCode === "user_already_exists") {
    code = "USER_EXISTS";
  }
  return new ApiError(code, String(message), status);
}

async function rawFetch(url, options = {}) {
  const headers = {
    apikey: SUPABASE_PUBLISHABLE_KEY,
    "Content-Type": "application/json",
    ...(options.headers || {}),
  };
  let resp;
  try {
    resp = await fetch(url, { ...options, headers });
  } catch {
    throw new ApiError("NETWORK", "Network error", 0);
  }
  return resp;
}

async function authPost(path, body) {
  const resp = await rawFetch(`${SUPABASE_URL}${path}`, {
    method: "POST",
    body: JSON.stringify(body),
  });
  const text = await resp.text();
  if (!resp.ok) throw classifyServerError(resp.status, text);
  if (!text) return {};
  try {
    return JSON.parse(text);
  } catch {
    return {};
  }
}

function extractSessionFromAuthResponse(data, fallbackEmail = "") {
  const accessToken = data?.access_token || "";
  const refreshToken = data?.refresh_token || "";
  const user = data?.user || {};
  const userId = user.id || "";
  const email = normalizeEmail(user.email || fallbackEmail);
  const signedInAt = user.last_sign_in_at || "";
  if (!accessToken || !userId) {
    return null;
  }
  return { accessToken, refreshToken, userId, email, signedInAt };
}

export async function signInWithAuthSecret(email, authSecret) {
  const cleanEmail = normalizeEmail(email);
  const data = await authPost("/auth/v1/token?grant_type=password", {
    email: cleanEmail,
    password: authSecret,
  });
  const session = extractSessionFromAuthResponse(data, cleanEmail);
  if (!session) throw new ApiError("SERVER", "Incomplete session");
  saveSession(session);
  return session;
}

export async function signUpWithAuthSecret(email, authSecret) {
  const cleanEmail = normalizeEmail(email);
  const redirect = encodeURIComponent(`${WEBSITE_URL}/confirmed`);
  const data = await authPost(`/auth/v1/signup?redirect_to=${redirect}`, {
    email: cleanEmail,
    password: authSecret,
  });
  const session = extractSessionFromAuthResponse(data, cleanEmail);
  if (session) {
    saveSession(session);
    return { confirmed: true, session };
  }
  return { confirmed: false, session: null };
}

export async function resendConfirmation(email) {
  const cleanEmail = normalizeEmail(email);
  await authPost("/auth/v1/resend", {
    type: "signup",
    email: cleanEmail,
  });
}

export async function requestPasswordReset(email) {
  const cleanEmail = normalizeEmail(email);
  const redirect = encodeURIComponent(`${WEBSITE_URL}/reset`);
  await authPost(`/auth/v1/recover?redirect_to=${redirect}`, {
    email: cleanEmail,
  });
}

export async function getUserFromAccessToken(accessToken) {
  const resp = await rawFetch(`${SUPABASE_URL}/auth/v1/user`, {
    method: "GET",
    headers: { Authorization: `Bearer ${accessToken}` },
  });
  const text = await resp.text();
  if (!resp.ok) throw classifyServerError(resp.status, text);
  return JSON.parse(text);
}

export async function updateUserPassword(accessToken, newAuthSecret) {
  const resp = await rawFetch(`${SUPABASE_URL}/auth/v1/user`, {
    method: "PUT",
    headers: { Authorization: `Bearer ${accessToken}` },
    body: JSON.stringify({ password: newAuthSecret }),
  });
  const text = await resp.text();
  if (!resp.ok) throw classifyServerError(resp.status, text);
  return text ? JSON.parse(text) : {};
}

let refreshInFlight = null;

export async function refreshSession() {
  if (refreshInFlight) return refreshInFlight;
  refreshInFlight = (async () => {
    const current = loadSession();
    if (!current || !current.refreshToken) {
      clearSession();
      throw new ApiError("WRONG_CREDENTIALS", "Session expired", 401);
    }
    try {
      const data = await authPost("/auth/v1/token?grant_type=refresh_token", {
        refresh_token: current.refreshToken,
      });
      const updated = extractSessionFromAuthResponse(data, current.email);
      if (!updated) throw new ApiError("SERVER", "Refresh returned no token");
      saveSession(updated);
      return updated;
    } catch (err) {
      if (err instanceof ApiError && err.code === "WRONG_CREDENTIALS") {
        clearSession();
      }
      throw err;
    } finally {
      refreshInFlight = null;
    }
  })();
  return refreshInFlight;
}

export async function authorizedFetch(pathOrUrl, options = {}) {
  const session = loadSession();
  if (!session || !session.accessToken) {
    throw new ApiError("WRONG_CREDENTIALS", "Not signed in", 401);
  }
  const url = pathOrUrl.startsWith("http") ? pathOrUrl : `${SUPABASE_URL}${pathOrUrl}`;
  const first = await rawFetch(url, {
    ...options,
    headers: {
      ...(options.headers || {}),
      Authorization: `Bearer ${session.accessToken}`,
    },
  });
  if (first.status !== 401) return first;

  const refreshed = await refreshSession();
  return rawFetch(url, {
    ...options,
    headers: {
      ...(options.headers || {}),
      Authorization: `Bearer ${refreshed.accessToken}`,
    },
  });
}

export async function signOutRemoteAndClear() {
  try {
    const session = loadSession();
    if (session?.accessToken) {
      await authorizedFetch("/auth/v1/logout?scope=local", {
        method: "POST",
        body: "",
      });
    }
  } catch {
    // Always clear local session even if remote logout fails.
  } finally {
    clearSession();
  }
}

/**
 * Parses Supabase redirect parameters from window.location.hash and search,
 * then strips tokens from the address bar via history.replaceState.
 */
export function consumeAuthRedirectParams() {
  const hashStr = (globalThis.location?.hash || "").replace(/^#/, "");
  const searchStr = (globalThis.location?.search || "").replace(/^\?/, "");
  const hashParams = new URLSearchParams(hashStr);
  const queryParams = new URLSearchParams(searchStr);

  const get = (k) => hashParams.get(k) || queryParams.get(k) || "";
  const result = {
    accessToken: get("access_token"),
    refreshToken: get("refresh_token"),
    type: get("type"),
    error: get("error"),
    errorCode: get("error_code"),
    errorDescription: get("error_description"),
  };

  if ((hashStr || searchStr) && globalThis.history?.replaceState) {
    globalThis.history.replaceState(null, "", globalThis.location.pathname);
  }
  return result;
}

// The RPC deletes the authenticated account. Clear browser state only on success.
export async function deleteAccount(session, typed, request = authorizedFetch) {
  const current = loadSession();
  if (!session?.email || !session.userId || current?.userId !== session.userId ||
      current.email !== session.email || typed !== session.email) throw new Error("Account mismatch");
  const response = await request("/rest/v1/rpc/quern_delete_my_account", {
    method:"POST", body:"{}", redirect:"error"
  });
  if (!response.ok) throw new ApiError("SERVER", "Deletion failed", response.status);
  globalThis.sessionStorage?.clear();
}
