// HushPod Web Player — Client-Side E2EE & Pairing Crypto (WebCrypto)
// - Browser receives ONLY the derived sync_key (never the Account Secret).
// - All sync payloads are compressed (gzip) before AES-256-GCM encryption.
// - Record keys & R2 object keys are HMAC-SHA256 hashed so Postgres/R2 never see feed URLs or file SHAs.

const encoder = new TextEncoder();
const decoder = new TextDecoder();

export function bytesToHex(bytes) {
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

export function hexToBytes(hex) {
  const out = new Uint8Array(hex.length / 2);
  for (let i = 0; i < out.length; i++) {
    out[i] = parseInt(hex.slice(i * 2, i * 2 + 2), 16);
  }
  return out;
}

export function bytesToBase64(bytes) {
  let bin = "";
  for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
  return btoa(bin);
}

export function base64ToBytes(b64) {
  const bin = atob(b64);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

export async function sha256Hex(input) {
  const data = typeof input === "string" ? encoder.encode(input) : input;
  const digest = await crypto.subtle.digest("SHA-256", data);
  return bytesToHex(new Uint8Array(digest));
}

export function generateClaimSecret() {
  const bytes = crypto.getRandomValues(new Uint8Array(32));
  return bytesToHex(bytes);
}

export async function generatePairingKeypair() {
  const pair = await crypto.subtle.generateKey(
    { name: "X25519" },
    true,
    ["deriveBits"]
  );
  const pubRaw = new Uint8Array(await crypto.subtle.exportKey("raw", pair.publicKey));
  return {
    privateKey: pair.privateKey,
    publicKeyBase64: bytesToBase64(pubRaw),
  };
}

/**
 * Unwraps the derived sync_key encrypted by Android's `WebSyncCrypto.wrapSyncKeyForBrowser`.
 * Uses X25519 + HKDF-SHA256 + AES-256-GCM bound to sessionId and both public keys via AAD.
 */
export async function unwrapSyncKeyFromPhone(
  browserPrivateKey,
  browserPubKeyBase64,
  sessionId,
  wrappedJson
) {
  const env = typeof wrappedJson === "string" ? JSON.parse(wrappedJson) : wrappedJson;
  if (!env || env.v !== 1 || !env.epk || !env.n || !env.c) {
    throw new Error("Invalid wrapped sync key envelope");
  }
  const phonePubRaw = base64ToBytes(env.epk);
  if (phonePubRaw.length !== 32) {
    throw new Error("Invalid ephemeral X25519 public key length");
  }
  const phonePubKey = await crypto.subtle.importKey(
    "raw",
    phonePubRaw,
    { name: "X25519" },
    false,
    []
  );
  const sharedBits = await crypto.subtle.deriveBits(
    { name: "X25519", public: phonePubKey },
    browserPrivateKey,
    256
  );
  const normalizedBrowserPubB64 = bytesToBase64(base64ToBytes(browserPubKeyBase64.trim()));
  const context = `${sessionId}|${env.epk}|${normalizedBrowserPubB64}`;
  const ikm = await crypto.subtle.importKey("raw", sharedBits, "HKDF", false, ["deriveKey"]);
  const wrapKey = await crypto.subtle.deriveKey(
    {
      name: "HKDF",
      hash: "SHA-256",
      salt: encoder.encode("hushpod-web-sync-v1"),
      info: encoder.encode(`hushpod-pair-wrap-v1|${context}`),
    },
    ikm,
    { name: "AES-GCM", length: 256 },
    false,
    ["decrypt"]
  );
  const plaintext = await crypto.subtle.decrypt(
    {
      name: "AES-GCM",
      iv: base64ToBytes(env.n),
      additionalData: encoder.encode(context),
    },
    wrapKey,
    base64ToBytes(env.c)
  );
  return new Uint8Array(plaintext);
}

export async function deriveHmacKey(syncKeyBytes) {
  const ikm = await crypto.subtle.importKey("raw", syncKeyBytes, "HKDF", false, ["deriveKey"]);
  return crypto.subtle.deriveKey(
    {
      name: "HKDF",
      hash: "SHA-256",
      salt: encoder.encode("hushpod-web-sync-v1"),
      info: encoder.encode("record-key-hmac"),
    },
    ikm,
    { name: "HMAC", hash: "SHA-256", length: 256 },
    false,
    ["sign"]
  );
}

export async function hmacKeyHash(hmacKey, rawKey) {
  const sig = await crypto.subtle.sign("HMAC", hmacKey, encoder.encode(rawKey));
  return bytesToHex(new Uint8Array(sig));
}

export async function gzipBytes(bytes) {
  const cs = new CompressionStream("gzip");
  const writer = cs.writable.getWriter();
  writer.write(bytes);
  writer.close();
  return new Uint8Array(await new Response(cs.readable).arrayBuffer());
}

export async function gunzipBytes(bytes) {
  const ds = new DecompressionStream("gzip");
  const writer = ds.writable.getWriter();
  writer.write(bytes);
  writer.close();
  return new Uint8Array(await new Response(ds.readable).arrayBuffer());
}

export async function importSyncAesKey(syncKeyBytes) {
  return crypto.subtle.importKey("raw", syncKeyBytes, { name: "AES-GCM" }, false, ["encrypt", "decrypt"]);
}

export async function compressAndEncrypt(aesKey, obj, keyVersion = 1) {
  const jsonBytes = encoder.encode(JSON.stringify(obj));
  const compressed = await gzipBytes(jsonBytes);
  const nonce = crypto.getRandomValues(new Uint8Array(12));
  const ct = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv: nonce }, aesKey, compressed));
  return JSON.stringify({
    v: keyVersion,
    n: bytesToBase64(nonce),
    c: bytesToBase64(ct),
  });
}

export async function decryptAndDecompress(aesKey, envelopeJson) {
  const env = typeof envelopeJson === "string" ? JSON.parse(envelopeJson) : envelopeJson;
  const nonce = base64ToBytes(env.n);
  const ct = base64ToBytes(env.c);
  const compressed = new Uint8Array(await crypto.subtle.decrypt({ name: "AES-GCM", iv: nonce }, aesKey, ct));
  const jsonBytes = await gunzipBytes(compressed);
  return JSON.parse(decoder.decode(jsonBytes));
}

/**
 * Encrypts a file (fingerprint) for storage: 1 version byte, 12-byte nonce, AES-256-GCM data.
 * `context` ties the file to its name, so one stored file can't be swapped for another.
 * Matches WebSyncCrypto.encryptBlob on the phone.
 */
export async function encryptBlob(aesKey, bytes, context) {
  const nonce = crypto.getRandomValues(new Uint8Array(12));
  const ct = new Uint8Array(
    await crypto.subtle.encrypt({ name: "AES-GCM", iv: nonce, additionalData: encoder.encode(context) }, aesKey, bytes)
  );
  const out = new Uint8Array(13 + ct.length);
  out[0] = 1;
  out.set(nonce, 1);
  out.set(ct, 13);
  return out;
}

export async function decryptBlob(aesKey, blob, context) {
  if (blob.length < 29 || blob[0] !== 1) throw new Error("Unknown file format");
  return new Uint8Array(
    await crypto.subtle.decrypt(
      { name: "AES-GCM", iv: blob.slice(1, 13), additionalData: encoder.encode(context) },
      aesKey,
      blob.slice(13)
    )
  );
}
