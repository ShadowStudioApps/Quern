/**
 * Byte-for-byte port of app/src/main/java/com/quern/app/data/sync/AccountCrypto.kt
 * using the standard Web Crypto API (works in browsers and Node 20+).
 *
 * - masterKey  = PBKDF2-HMAC-SHA256(password, "quern-v1:" + lowercase(trim(email)), 600_000, 32 bytes)
 * - authSecret = base64url(HMAC-SHA256(masterKey, "quern-auth-v1"))
 * - encKey     = HMAC-SHA256(masterKey, "quern-enc-v1")  (32 bytes, AES-256-GCM)
 * - payload    = "v1." + base64url(iv 12 bytes) + "." + base64url(ciphertext + 16-byte tag)
 */

export const KDF_ITERATIONS = 600_000;
export const MIN_PASSWORD_LENGTH = 8;
const PAYLOAD_PREFIX = "v1";
const GCM_IV_BYTES = 12;
const GCM_TAG_BITS = 128;

const encoder = new TextEncoder();
const decoder = new TextDecoder("utf-8", { fatal: true });

function getSubtle() {
  const c = globalThis.crypto;
  if (!c || !c.subtle) {
    throw new Error("Web Crypto API is unavailable (HTTPS or localhost is required).");
  }
  return c.subtle;
}

export function normalizeEmail(email) {
  return String(email ?? "").trim().toLowerCase();
}

export function b64urlEncode(bytes) {
  const u8 = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
  let binary = "";
  const chunkSize = 0x8000;
  for (let i = 0; i < u8.length; i += chunkSize) {
    const slice = u8.subarray(i, i + chunkSize);
    binary += String.fromCharCode(...slice);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

export function b64urlDecode(text) {
  if (typeof text !== "string" || !/^[A-Za-z0-9\-_]+$/.test(text)) {
    throw new Error("Invalid base64url input");
  }
  const padded = text.replace(/-/g, "+").replace(/_/g, "/") +
    "=".repeat((4 - (text.length % 4)) % 4);
  const binary = atob(padded);
  const out = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    out[i] = binary.charCodeAt(i);
  }
  return out;
}

async function hmacSha256(keyBytes, messageText) {
  const subtle = getSubtle();
  const key = await subtle.importKey(
    "raw",
    keyBytes,
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const sig = await subtle.sign("HMAC", key, encoder.encode(messageText));
  return new Uint8Array(sig);
}

/**
 * Derives { authSecret, encKeyBytes } from email + raw password.
 * The raw password never leaves the browser.
 */
export async function deriveKeys(email, password) {
  const subtle = getSubtle();
  const salt = encoder.encode("quern-v1:" + normalizeEmail(email));
  const passwordBytes = encoder.encode(password);

  const baseKey = await subtle.importKey(
    "raw",
    passwordBytes,
    { name: "PBKDF2" },
    false,
    ["deriveBits"]
  );
  passwordBytes.fill(0);

  const masterBits = await subtle.deriveBits(
    {
      name: "PBKDF2",
      salt,
      iterations: KDF_ITERATIONS,
      hash: "SHA-256",
    },
    baseKey,
    256
  );
  const master = new Uint8Array(masterBits);
  try {
    const auth = await hmacSha256(master, "quern-auth-v1");
    const encKeyBytes = await hmacSha256(master, "quern-enc-v1");
    return {
      authSecret: b64urlEncode(auth),
      encKeyBytes,
    };
  } finally {
    master.fill(0);
  }
}

/**
 * Encrypts UTF-8 plaintext to `v1.<iv>.<ciphertext+tag>`.
 * `ivOverride` is for deterministic parity tests only.
 */
export async function encryptPayload(plainText, encKeyBytes, ivOverride = null) {
  const subtle = getSubtle();
  const iv = ivOverride
    ? new Uint8Array(ivOverride)
    : globalThis.crypto.getRandomValues(new Uint8Array(GCM_IV_BYTES));
  if (iv.length !== GCM_IV_BYTES) {
    throw new Error("IV must be 12 bytes");
  }
  const aesKey = await subtle.importKey(
    "raw",
    encKeyBytes,
    { name: "AES-GCM" },
    false,
    ["encrypt"]
  );
  const sealed = await subtle.encrypt(
    { name: "AES-GCM", iv, tagLength: GCM_TAG_BITS },
    aesKey,
    encoder.encode(plainText)
  );
  return `${PAYLOAD_PREFIX}.${b64urlEncode(iv)}.${b64urlEncode(new Uint8Array(sealed))}`;
}

/**
 * Decrypts `v1.<iv>.<ciphertext+tag>` to a UTF-8 string, or returns null on bad format / wrong key.
 */
export async function decryptPayload(payload, encKeyBytes) {
  try {
    if (typeof payload !== "string") return null;
    const parts = payload.split(".");
    if (parts.length !== 3 || parts[0] !== PAYLOAD_PREFIX) return null;
    const iv = b64urlDecode(parts[1]);
    if (iv.length !== GCM_IV_BYTES) return null;
    const sealed = b64urlDecode(parts[2]);
    if (sealed.length < 16) return null;

    const subtle = getSubtle();
    const aesKey = await subtle.importKey(
      "raw",
      encKeyBytes,
      { name: "AES-GCM" },
      false,
      ["decrypt"]
    );
    const plain = await subtle.decrypt(
      { name: "AES-GCM", iv, tagLength: GCM_TAG_BITS },
      aesKey,
      sealed
    );
    return decoder.decode(new Uint8Array(plain));
  } catch {
    return null;
  }
}
