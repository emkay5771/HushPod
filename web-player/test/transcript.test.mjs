import assert from "node:assert/strict";
import { test } from "node:test";
import { deriveHmacKey, encryptBlob, hmacKeyHash, importSyncAesKey } from "../src/crypto.js";
import { buildTranscriptCues, formatCueText, loadTranscript, speakerName, transcriptLines} from "../src/transcript.js";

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

test("lines inside a skipped part give way to one line about it", () => {
  const cues = [[0, 8], [8, 20], [20, 68], [68, 75]].map(([startSec, endSec]) => ({ startSec, endSec, text: "x" }));
  const ad = { start_ms: 8000, end_ms: 68_000, action: "skip" };
  assert.deepEqual(transcriptLines(cues, [ad]), [{ cue: 0 }, { skipped: ad }, { cue: 3 }]);
  assert.deepEqual(transcriptLines(cues, [ad], { skipAds: false }), [{ cue: 0 }, { cue: 1 }, { cue: 2 }, { cue: 3 }]);
  assert.deepEqual(transcriptLines(cues, [{ ...ad, action: "mark" }]).length, 4);
});

test("a word that's cut out is hidden too, and without word times the whole line is", () => {
  const cue = { startSec: 0, endSec: 2, text: "a darn thing", words: [{ startSec: 0, endSec: 0.4, text: "a" }, { startSec: 0.5, endSec: 1, text: "darn" }, { startSec: 1.1, endSec: 2, text: "thing" }] };
  const cut = [{ start_ms: 500, end_ms: 1000, action: "micro_skip" }];
  assert.equal(formatCueText(cue, cut), "a •••• thing");
  assert.equal(formatCueText({ ...cue, words: [] }, cut), "••••");
});

test("speakers have the names the phone uses, and none when the scan didn't tell them apart", () => {
  const cues = buildTranscriptCues({ words: [], segments: [{ start: 0, end: 5, text: "Hi", speaker: 0 }, { start: 5, end: 9, text: "Hello", speaker: 1 }, { start: 9, end: 12, text: "Bye" }] });
  assert.deepEqual(cues.map(speakerName), ["Speaker 1", "Speaker 2", ""]);
});
