// HushPod Web Player — IndexedDB Key Store for Non-Extractable Sync Keys
// Stores derived WebCrypto AES-GCM and HMAC-SHA256 CryptoKey objects with extractable=false.
// Never stores the raw syncKey bytes in localStorage or anywhere extractable by JS after import.

const DB_NAME = "hushpod-web-keys";
const DB_VERSION = 1;
const STORE_NAME = "keys";
const RECORD_ID = "active";

function openDb() {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(STORE_NAME)) {
        db.createObjectStore(STORE_NAME);
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error || new Error("Failed to open IndexedDB key store"));
  });
}

function runTx(mode, action) {
  return openDb().then(
    (db) =>
      new Promise((resolve, reject) => {
        const tx = db.transaction(STORE_NAME, mode);
        const store = tx.objectStore(STORE_NAME);
        let result;
        const req = action(store);
        req.onsuccess = () => {
          result = req.result;
        };
        tx.oncomplete = () => {
          db.close();
          resolve(result);
        };
        tx.onerror = () => {
          db.close();
          reject(tx.error || new Error("IndexedDB transaction failed"));
        };
        tx.onabort = () => {
          db.close();
          reject(tx.error || new Error("IndexedDB transaction aborted"));
        };
      })
  );
}

/**
 * Saves non-extractable CryptoKey handles for sync decryption and record-key HMAC hashing.
 * Callers MUST await this BEFORE calling `/v1/pair/ack`.
 */
export async function saveSyncKeys(aesKey, hmacKey) {
  if (!aesKey || !hmacKey) {
    throw new Error("Both aesKey and hmacKey are required");
  }
  await runTx("readwrite", (store) =>
    store.put(
      {
        aesKey,
        hmacKey,
        savedAt: Date.now(),
      },
      RECORD_ID
    )
  );
}

export async function loadSyncKeys() {
  try {
    const row = await runTx("readonly", (store) => store.get(RECORD_ID));
    if (!row?.aesKey || !row?.hmacKey) return null;
    return { aesKey: row.aesKey, hmacKey: row.hmacKey };
  } catch {
    return null;
  }
}

export async function clearSyncKeys() {
  try {
    await runTx("readwrite", (store) => store.delete(RECORD_ID));
  } catch {
    // Ignore storage clear errors during best-effort unlink cleanup.
  }
}
