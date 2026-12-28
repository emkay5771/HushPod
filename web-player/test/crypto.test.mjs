// A file locked by the phone opens in the browser and the other way round (WebSyncFileTest.kt reads the same case).
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { base64ToBytes, decryptBlob, encryptBlob, hexToBytes, importSyncAesKey } from "../src/crypto.js";

const shared = JSON.parse(readFileSync(new URL("../../shared/sync-file-test-case.json", import.meta.url), "utf8"));
const key = await importSyncAesKey(hexToBytes(shared.syncKeyHex));
const plain = base64ToBytes(shared.plainBase64);

test("opens the shared locked file", async () => {
  assert.deepEqual(new Uint8Array(await decryptBlob(key, base64ToBytes(shared.lockedBase64), shared.context)), plain);
});

test("a file under another name, or changed, doesn't open", async () => {
  await assert.rejects(decryptBlob(key, base64ToBytes(shared.lockedBase64), "fingerprint|other"));
  const changed = base64ToBytes(shared.lockedBase64);
  changed[changed.length - 1] ^= 1;
  await assert.rejects(decryptBlob(key, changed, shared.context));
});

test("locks and opens again", async () => {
  const locked = await encryptBlob(key, plain, "x");
  assert.deepEqual(new Uint8Array(await decryptBlob(key, locked, "x")), plain);
});
