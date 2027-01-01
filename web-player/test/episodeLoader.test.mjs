import assert from "node:assert/strict";
import { test } from "node:test";
import { computeFingerprint } from "../src/audioMatch.js";
import { deriveHmacKey, encryptBlob, hmacKeyHash, importSyncAesKey, sha256Hex } from "../src/crypto.js";
import { loadEpisode, plainUrl, readSegments, secureUrl } from "../src/episodeLoader.js";

const keyBytes = new Uint8Array(32).fill(7);
const keys = { aesKey: await importSyncAesKey(keyBytes), hmacKey: await deriveHmacKey(keyBytes) };
const audio = new Uint8Array(5000).map((_, i) => i % 251);
const sha = await sha256Hex(audio);
const episode = { audioUrl: "https://host.example/a.mp3", durationMs: 60_000 };
const segments = [{ start_ms: 1000, end_ms: 1400, action: "bleep", label: "word", confidence: 1 }];
const record = (file_sha256) => ({ file_sha256, segments, audio_duration_ms: 60_000 });

function options(over = {}) {
  return {
    api: { getSignedAudioUrl: async () => null, getBlob: async () => null, ...over.api },
    keys,
    fetchImpl: over.fetchImpl ?? (async () => new Response(audio, { headers: { "content-type": "audio/mpeg" } })),
    createObjectURL: () => "blob:x",
    revokeObjectURL: () => {},
    decoder: over.decoder,
    createWorker: over.createWorker,
  };
}

test("an episode that wasn't scanned is never called ready", async () => {
  const result = await loadEpisode(episode, null, options());
  assert.equal(result.state, "unscanned");
  assert.deepEqual(result.segments, []);
});

test("a scan record that makes no sense isn't trusted", () => {
  assert.equal(readSegments({ file_sha256: sha, segments: [{ start_ms: 5, end_ms: 1, action: "bleep" }] }), null);
  assert.equal(readSegments({ file_sha256: sha, segments: [{ start_ms: 1, end_ms: 5, action: "dance" }] }), null);
  assert.equal(readSegments({ segments: [] }), null);
  assert.deepEqual(readSegments({ file_sha256: sha, segments: [] }), []);
});

test("uses the cloud's exact copy when there is one", async () => {
  const result = await loadEpisode(episode, record(sha), options({ api: { getSignedAudioUrl: async () => "https://r2.example/x" } }));
  assert.equal(result.kind, "signed");
  assert.deepEqual(result.segments, segments);
});

test("the same file needs no comparison", async () => {
  const result = await loadEpisode(episode, record(sha), options());
  assert.equal(result.kind, "identical");
  assert.equal(result.state, "matched");
});

test("a different file without a fingerprint isn't called ready", async () => {
  const result = await loadEpisode(episode, record("b".repeat(64)), options());
  assert.equal(result.state, "unscanned");
  assert.match(result.message, /still sending/);
  assert.equal(await result.waiting.arrived(), false);
  assert.deepEqual(result.waiting.download.bytes, audio);
});

test("waiting for the phone doesn't download the episode again", async () => {
  let downloads = 0;
  const fetchImpl = async () => {
    downloads++;
    return new Response(audio, { headers: { "content-type": "audio/mpeg" } });
  };
  const first = await loadEpisode(episode, record("b".repeat(64)), options({ fetchImpl }));
  const again = await loadEpisode(episode, record(sha), { ...options({ fetchImpl }), download: first.waiting.download });
  assert.equal(downloads, 1);
  assert.equal(again.kind, "identical");
  const fromCloud = await loadEpisode(episode, { ...record("b".repeat(64)), made_by: "web" }, options());
  assert.equal(fromCloud.waiting, undefined); // No phone will ever send these.
});

test("a host that blocks browsers gets a plain explanation", async () => {
  const result = await loadEpisode(
    episode,
    record(sha),
    options({
      fetchImpl: async () => {
        throw new TypeError("Failed to fetch");
      },
    })
  );
  assert.equal(result.state, "unscanned");
  assert.match(result.message, /ad blocker.*only allows it in apps/);
});

test("a different file is compared, and its bleeps move", async () => {
  // Minute-long clips decoded by a stand-in, so this runs without a browser. The real worker code runs.
  const noise = (seconds, seed) => {
    let s = seed;
    let tone = 0;
    return Float32Array.from({ length: seconds * 16000 }, (_, i) => {
      s = (Math.imul(s, 1664525) + 1013904223) >>> 0;
      if (i % 2400 === 0) tone = 200 + (s % 4000);
      return ((s >>> 16) / 65536 - 0.5) * 0.1 + 0.3 * Math.sin((2 * Math.PI * tone * i) / 16000);
    });
  };
  const show = noise(60, 5);
  const ad = noise(8, 6);
  const phoneSha = "c".repeat(64);
  const pcm = computeFingerprint(show);
  const raw = new Uint8Array(16 + pcm.nFrames * 2 + Math.ceil(pcm.nFrames / 8));
  raw.set([0x48, 0x50, 0x46, 0x32]);
  const view = new DataView(raw.buffer);
  view.setUint32(4, pcm.nFrames, true);
  view.setBigUint64(8, BigInt(pcm.durationMs), true);
  pcm.hashes.forEach((h, i) => view.setUint16(16 + i * 2, h, true));
  pcm.active.forEach((a, i) => (raw[16 + pcm.nFrames * 2 + (i >> 3)] |= a << (i & 7)));
  const zlib = new Uint8Array(await new Response(new Blob([raw]).stream().pipeThrough(new CompressionStream("deflate"))).arrayBuffer());
  const keyHash = await hmacKeyHash(keys.hmacKey, phoneSha);
  const stored = await encryptBlob(keys.aesKey, zlib, `fingerprint|${keyHash}`);

  const posted = [];
  globalThis.self = { postMessage: (m) => posted.push(m) };
  await import("../src/matcherWorker.js");
  const createWorker = () => {
    const worker = {
      terminate() {},
      postMessage: async (data) => {
        self.postMessage = (m) => worker.onmessage({ data: structuredClone(m) });
        self.onmessage({ data });
      },
    };
    return worker;
  };
  const channel = new Float32Array(ad.length + show.length);
  channel.set(ad);
  channel.set(show, ad.length);

  const result = await loadEpisode(episode, record(phoneSha), options({
    api: { getBlob: async (kind, hash) => (kind === "fingerprints" && hash === keyHash ? stored : null) },
    decoder: async () => ({ numberOfChannels: 1, length: channel.length, getChannelData: () => channel }),
    createWorker,
  }));
  assert.equal(result.state, "matched");
  assert.equal(result.kind, "aligned");
  const bleep = result.segments.find((s) => s.action === "bleep");
  assert.ok(Math.abs(bleep.start_ms - 9000) <= 10, String(bleep.start_ms));
  const skip = result.segments.find((s) => s.action === "skip");
  assert.ok(skip.start_ms === 0 && Math.abs(skip.end_ms - 8000) <= 250, JSON.stringify(skip));
});

test("http links are upgraded, and other kinds of links are refused", () => {
  assert.equal(secureUrl("http://host.example/a.mp3"), "https://host.example/a.mp3");
  assert.equal(secureUrl("http://localhost:9000/a.mp3"), "http://localhost:9000/a.mp3");
  assert.equal(secureUrl("http://localhost.evil.example/a.mp3"), "https://localhost.evil.example/a.mp3");
  assert.equal(secureUrl("javascript:alert(1)"), "");
});

test("the file's own address is found behind download counters", () => {
  assert.equal(
    plainUrl("https://www.podtrac.com/pts/redirect.mp3/pdst.fm/e/pfx.vpixl.com/2jSe3/mgln.ai/e/121/traffic.megaphone.fm/ABC1.mp3?updated=5"),
    "https://traffic.megaphone.fm/ABC1.mp3?updated=5"
  );
  assert.equal(plainUrl("https://traffic.megaphone.fm/ABC1.mp3"), "");
  assert.equal(plainUrl("https://files.example/shows/part.one.mp3/ep.mp3"), "");
  assert.equal(plainUrl(""), "");
});

test("when a download counter blocks browsers, the file's own address is used for the phone's filters", async () => {
  const asked = [];
  const fetchImpl = async (url) => {
    asked.push(url);
    if (!url.startsWith("https://files.example/")) throw new TypeError("Failed to fetch");
    return new Response(audio, { headers: { "content-type": "audio/mpeg" } });
  };
  const result = await loadEpisode({ ...episode, audioUrl: "https://count.example/e/files.example/a.mp3" }, record(sha), options({ fetchImpl }));
  assert.equal(result.state, "matched");
  assert.deepEqual(asked, ["https://count.example/e/files.example/a.mp3", "https://files.example/a.mp3"]);
});
