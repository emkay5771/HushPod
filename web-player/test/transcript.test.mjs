import assert from "node:assert/strict";
import { test } from "node:test";
import { deriveHmacKey, encryptBlob, hmacKeyHash, importSyncAesKey } from "../src/crypto.js";
import { buildTranscriptCues, formatCueText, loadTranscript } from "../src/transcript.js";

async function gzipJson(obj) {
  const bytes = new TextEncoder().encode(JSON.stringify(obj));
  const cs = new CompressionStream("gzip");
  const writer = cs.writable.getWriter();
  writer.write(bytes);
  writer.close();
  return new Uint8Array(await new Response(cs.readable).arrayBuffer());
}

test("loadTranscript decrypts, decompresses, and maps timestamps via alignment", async () => {
  const rawKey = crypto.getRandomValues(new Uint8Array(32));
  const aesKey = await importSyncAesKey(rawKey);
  const hmacKey = await deriveHmacKey(rawKey);
  const sha = "a".repeat(64);
  const keyHash = await hmacKeyHash(hmacKey, sha);
  const gz = await gzipJson({
    words: [
      { start: 10.0, end: 10.4, text: "Hello" },
      { start: 10.5, end: 10.9, text: "darn" },
      { start: 11.0, end: 11.4, text: "world." },
    ],
    segments: [{ start: 10.0, end: 11.4, text: "Hello darn world.", speaker: 0 }],
  });
  const encrypted = await encryptBlob(aesKey, gz, `transcript|${keyHash}`);
  const api = {
    getBlob: async (kind, hash) => (kind === "transcripts" && hash === keyHash ? encrypted : null),
  };
  const alignment = {
    pieces: [{ phoneStartMs: 0, phoneEndMs: 60_000, offsetMs: 5_000 }],
    coverage: 1,
    durationMs: 65_000,
    unchecked: [],
  };

  const result = await loadTranscript(sha, { api, keys: { aesKey, hmacKey }, alignment });
  assert.equal(result.cues.length, 1);
  assert.equal(result.cues[0].startSec, 15);
  assert.equal(result.cues[0].endSec, 16.4);
  assert.equal(result.cues[0].words[1].startSec, 15.5);

  const wordSeg = [{ start_ms: 15_450, end_ms: 15_950, action: "bleep" }];
  assert.equal(formatCueText(result.cues[0], wordSeg, true), "Hello •••• world.");
  assert.equal(formatCueText(result.cues[0], wordSeg, false), "Hello darn world.");
});

test("buildTranscriptCues falls back to grouping words when segments are absent", () => {
  const cues = buildTranscriptCues({
    words: [
      { start: 1.0, end: 1.3, text: "First" },
      { start: 1.4, end: 1.8, text: "line." },
      { start: 2.5, end: 2.9, text: "Second" },
      { start: 3.0, end: 3.4, text: "line." },
    ],
    segments: [],
  });
  assert.equal(cues.length, 2);
  assert.equal(cues[0].text, "First line.");
  assert.equal(cues[1].text, "Second line.");
});
