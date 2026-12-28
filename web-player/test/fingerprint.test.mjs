// The phone, the worker and the browser must make the same fingerprint from the same sound.
// shared/fingerprint-test-cases.json is also read by SharedFingerprintTest.kt and test_fingerprint_shared.py.
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { StreamingFingerprinter, computeFingerprint, parseFingerprintBytes } from "../src/fingerprint.js";

const { cases } = JSON.parse(readFileSync(new URL("../../shared/fingerprint-test-cases.json", import.meta.url), "utf8"));

/** Same steps as desktop-worker/tests/fingerprint_recipe.py. */
function buildPcm(recipe) {
  const out = [];
  for (const [kind, count, seed] of recipe) {
    let s = seed;
    for (let i = 0; i < count; i++) {
      if (kind === "silence") {
        out.push(0);
        continue;
      }
      s = (Math.imul(s, 1664525) + 1013904223) >>> 0;
      const noise = (s >>> 16) - 32768;
      const halfPeriod = 8 + ((Math.floor(i / 4000) * 5 + seed) % 29);
      const tone = Math.floor(i / halfPeriod) % 2 === 0 ? 9000 : -9000;
      out.push((tone + Math.floor(noise / 16)) / 32768);
    }
  }
  return Float32Array.from(out);
}

const bits = (active) => Array.from(active).join("");

for (const c of cases) {
  test(`${c.name}: same fingerprint as the shared file`, () => {
    const pcm = buildPcm(c.recipe);
    assert.equal(pcm.length, c.samples);
    const fp = computeFingerprint(pcm);
    assert.equal(fp.durationMs, c.durationMs);
    assert.deepEqual(Array.from(fp.hashes), c.hashes);
    assert.equal(bits(fp.active), c.active);
  });

  test(`${c.name}: the same when the sound arrives in uneven pieces`, () => {
    const pcm = buildPcm(c.recipe);
    const streaming = new StreamingFingerprinter();
    for (let at = 0, n = 1; at < pcm.length; at += n, n = (n * 7 + 3) % 9001) streaming.push(pcm.subarray(at, at + n));
    const fp = streaming.finish();
    assert.deepEqual(Array.from(fp.hashes), c.hashes);
    assert.equal(bits(fp.active), c.active);
  });

  test(`${c.name}: reads the shared bytes`, async () => {
    const fp = await parseFingerprintBytes(Buffer.from(c.bytesBase64, "base64"));
    assert.equal(fp.durationMs, c.durationMs);
    assert.deepEqual(Array.from(fp.hashes), c.hashes);
    assert.equal(bits(fp.active), c.active);
  });
}
