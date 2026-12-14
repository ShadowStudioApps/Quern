import { decryptPayload } from "./crypto.js";

export async function readPins(row, key) {
  if (!row) return new Map();
  if (!row.encrypted) return null;
  try {
    const secrets = JSON.parse(await decryptPayload(row.payload, key));
    if (!secrets || typeof secrets !== "object" || Array.isArray(secrets)) return null;
    const pins = secrets.profilePins === undefined ? {} : secrets.profilePins;
    if (!pins || typeof pins !== "object" || Array.isArray(pins)) return null;
    return new Map(Object.entries(pins));
  } catch { return null; }
}

export async function verifyPin(input, hash) {
  if (!/^\d{4}$/.test(input) || typeof hash !== "string") return false;
  const [prefix, n, salt, expected, ...extra] = hash.split(":");
  if (prefix !== "pbkdf2v1" || extra.length || !/^\d+$/.test(n) || +n < 10000 || +n > 1000000) return false;
  const bytes = new TextEncoder().encode(input);
  try {
    const decode = value => Uint8Array.from(atob(value), ch => ch.charCodeAt(0));
    const s = decode(salt), ref = decode(expected);
    if (s.length !== 16 || ref.length !== 32) return false;
    const key = await crypto.subtle.importKey("raw",bytes,"PBKDF2",false,["deriveBits"]);
    const bits = await crypto.subtle.deriveBits({name:"PBKDF2",hash:"SHA-256",salt:s,iterations:+n},key,256);
    const candidate = new Uint8Array(bits);
    let diff = 0;
    for (let i=0;i<32;i++) diff |= candidate[i] ^ ref[i];
    candidate.fill(0);
    return diff === 0;
  } catch { return false; }
  finally { bytes.fill(0); }
}

const pending = new Set();
export function profileGate(user, id, storage = sessionStorage) {
  const name = "quern_pin_failures:" + JSON.stringify([user,id]);
  const left = () => Math.max(0,5 - Number(storage.getItem(name) || 0));
  return {left, async check(pin,hash) {
    if (!left() || pending.has(name)) return false;
    pending.add(name);
    try {
      const ok = await verifyPin(pin,hash);
      if (ok) storage.removeItem(name);
      else storage.setItem(name,String(6-left()));
      return ok;
    } finally { pending.delete(name); }
  }};
}
