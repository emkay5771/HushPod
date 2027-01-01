import assert from "node:assert/strict";
import { test } from "node:test";
import { readFileSync } from "node:fs";
import { deriveHmacKey, importSyncAesKey } from "../src/crypto.js";
import { loadEpisode } from "../src/episodeLoader.js";
import { SyncLoop } from "../src/syncLoop.js";
import { loadTranscript } from "../src/transcript.js";
import { CloudScans, buildRecord, buildSegments, filtersFor, scanProblem, scanRequest, withCurrentFilters } from "../src/webScan.js";

globalThis.localStorage ??= { getItem: () => null, setItem() {}, removeItem() {} };
const raw = new Uint8Array(32).fill(7);
const keys = { aesKey: await importSyncAesKey(raw), hmacKey: await deriveHmacKey(raw) };
const sha = "a".repeat(64);
const FEED = "https://feeds.example.com/show.rss";
const episode = { feedUrl: FEED, guid: "ep-1", title: "One", showTitle: "Show", audioUrl: "https://cdn.example.com/1.mp3", durationMs: 60_000 };
const profile = {
  settings: { profanity: "STANDARD", explicit: false, religious: false },
  wordMuting: true,
  muteAction: "bleep",
  adPolicy: "AUTO_SKIP",
  adSkipScope: "MODERATE_AND_HIGH",
  adSkipClasses: ["sponsor_ad"],
  customRules: [{ id: 1, pattern: "banana", enabled: true }, { id: 2, pattern: "cherry", enabled: false }],
};
const word = (text, start) => ({ text, start, end: start + 0.3 });
const bundle = {
  fileSha256: sha,
  episodeId: "x",
  durationSec: 60,
  pipelineVersion: 6,
  wordIndexBlob: { words: [word("Hello", 1), word("banana", 5), word("cherry", 9)], segments: [{ start: 1, end: 10, text: "Hello banana cherry" }] },
  adSegments: [
    { startMs: 20_000, endMs: 30_000, confidence: 0.7, isHighConfidence: false, label: "Sponsor", adClass: "sponsor_ad" },
    { startMs: 40_000, endMs: 45_000, confidence: 0.99, isHighConfidence: true, label: "House Promo", adClass: "house_promo" },
  ],
  chapters: [{ startMs: 0, title: "Start", source: "auto" }],
};

/** The cloud and the sync server, as far as filtering goes. */
function cloud(states = [{ state: "READY", fileSha256: sha }]) {
  const blobs = new Map();
  return {
    blobs,
    submitted: [],
    pushed: [],
    async submitJob(request) {
      this.submitted.push(request);
      return { data: { jobId: "job-1", state: "STAGING", rev: 1 } };
    },
    async getJob() {
      const next = states.length > 1 ? states.shift() : states[0];
      if (next instanceof Error) throw next;
      return { data: next };
    },
    async getBundle() {
      return bundle;
    },
    async putBlob(_kind, name, bytes) {
      blobs.set(name, bytes);
    },
    async getBlob(_kind, name) {
      return blobs.get(name) ?? null;
    },
    async syncPush(records) {
      this.pushed.push(...records);
      return { data: { accepted: records.length } };
    },
    async getSignedAudioUrl() {
      return null;
    },
  };
}

function setup(api, storage = memory()) {
  const sync = new SyncLoop(api, keys);
  sync.filterProfile = profile;
  const done = [];
  const seen = [];
  const scans = new CloudScans({ api, getSync: () => sync, storage, wait: async () => {}, onChange: (e) => seen.push(scans.find(e)?.percent ?? null), onDone: (e, error) => done.push(error) });
  return { sync, scans, done, seen, storage };
}
function memory() {
  const map = new Map();
  return { getItem: (k) => map.get(k) ?? null, setItem: (k, v) => map.set(k, v), removeItem: (k) => map.delete(k) };
}
const until = async (check) => {
  for (let i = 0; i < 400 && !check(); i++) await new Promise((r) => setTimeout(r, 5));
  assert.ok(check(), "took too long");
};

test("words and ads become the same moments the phone would send", () => {
  const segments = buildSegments(bundle.wordIndexBlob.words, bundle.adSegments, filtersFor(profile, FEED));
  assert.deepEqual(segments.map((s) => [s.action, s.start_ms >= 4000 && s.start_ms < 5000 ? "banana" : s.start_ms]), [["bleep", "banana"], ["skip", 20_000], ["mark", 40_000]]);
  const cautious = filtersFor({ ...profile, adSkipScope: "HIGH_CONFIDENCE_ONLY" }, FEED);
  assert.equal(buildSegments([], bundle.adSegments, cautious)[0].action, "mark");
  assert.equal(buildSegments([], [{ ...bundle.adSegments[0], confidence: 0.79999999 }], cautious)[0].action, "skip", "the phone rounds this to 0.8");
  assert.deepEqual(buildSegments(bundle.wordIndexBlob.words, bundle.adSegments, { ...cautious, wordMuting: false, adPolicy: "OFF" }), []);
});

test("a show's own settings come before the general ones", () => {
  const withShow = (show) => filtersFor({ ...profile, shows: { [FEED]: show } }, FEED);
  assert.equal(withShow({ profanity: "STRICT" }).settings.profanity, "STRICT");
  assert.equal(withShow({ wordMuting: false }).wordMuting, false);
  assert.equal(withShow({ adPolicy: "OFF" }).adPolicy, "OFF");
  assert.deepEqual(withShow({ adSkipClasses: ["house_promo"] }).skipClasses, ["house_promo"]);
  assert.equal(filtersFor({ ...profile, wordMuting: false, shows: { [FEED]: { profanity: "LIGHT" } } }, FEED).wordMuting, true);
  assert.equal(filtersFor(null, FEED), null);
  assert.equal(filtersFor({ settings: { profanity: "?" } }, FEED), null, "never guess the filters");
});

test("the phone and the browser ask for an episode the same way", () => {
  assert.equal(scanRequest(episode).episodeId, `${FEED}:ep-1`);
  assert.equal(scanRequest({ ...episode, episodeId: 0 }).episodeId, `${FEED}:ep-1`);
  assert.equal(scanRequest({ ...episode, episodeId: "from-phone" }).episodeId, "from-phone");
  const full = scanRequest({ ...episode, language: "en", transcriptUrl: "https://x/t.vtt", transcriptType: "text/vtt" });
  assert.deepEqual([full.language, full.feedTranscriptUrl, full.feedTranscriptMime, full.podcastOrigin], ["en", "https://x/t.vtt", "text/vtt", FEED]);
  assert.ok(!("force" in full));
});

test("a filtered episode is saved with its transcript, and is found from then on", async () => {
  const api = cloud([{ state: "TRANSCRIBING", progressPercent: 40, rev: 2 }, { state: "TRANSCRIBING", progressPercent: 30, rev: 3 }, { state: "READY", fileSha256: sha }]);
  const { sync, scans, done, seen, storage } = setup(api);
  await scans.start(episode);
  assert.equal(scans.find({ ...episode }).percent, 0);
  assert.match(storage.getItem("hp_cloud_scans"), /job-1/);
  await until(() => done.length);
  assert.deepEqual(done, [null]);
  assert.deepEqual(seen, [0, 40, null], "progress never goes back");
  assert.equal(storage.getItem("hp_cloud_scans"), "[]");
  const record = sync.findSegments(episode);
  assert.equal(record.file_sha256, sha);
  assert.deepEqual(record.chapters, [{ start_ms: 0, title: "Start", source: "auto" }]);
  assert.equal(api.pushed[0].scanVersion, 6);
  assert.ok(!JSON.stringify(api.pushed).includes("banana"), "the server can't read it");
  assert.equal((await loadTranscript(sha, { api, keys })).cues[0].text, "Hello banana cherry");
});

test("a lost connection doesn't stop it, and a reload picks it up again", async () => {
  const lost = new Error("offline");
  const api = cloud([lost, lost, { state: "READY", fileSha256: sha }]);
  const storage = memory();
  storage.setItem("hp_cloud_scans", JSON.stringify([{ jobId: "job-1", episode }]));
  const { scans, done, sync } = setup(api, storage);
  scans.resume();
  scans.resume();
  assert.equal(scans.running.length, 1);
  await until(() => done.length);
  assert.ok(sync.findSegments(episode));
  assert.equal(api.submitted.length, 0);
});

test("says why an episode couldn't be filtered", async () => {
  const failed = setup(cloud([{ state: "FAILED", errorCode: "X" }]));
  await failed.scans.start(episode);
  await until(() => failed.done.length);
  assert.match(scanProblem(failed.done[0]), /no hours were used/);
  const quota = setup(cloud([Object.assign(new Error("402"), { status: 402 })]));
  await quota.scans.start(episode);
  await until(() => quota.done.length);
  assert.match(scanProblem(quota.done[0]), /enough hours/);
  assert.match(scanProblem({ status: 429, code: "TOO_MANY_UNPAID_JOBS" }), /tomorrow/);
  const refused = cloud();
  refused.submitJob = async () => {
    throw Object.assign(new Error("429"), { status: 429, code: "TOO_MANY_CONCURRENT_JOBS" });
  };
  const { scans } = setup(refused);
  await assert.rejects(scans.start(episode), (err) => /already/.test(scanProblem(err)));
  assert.equal(scans.find(episode), null);
});

test("unlinking forgets what was running", async () => {
  const { scans, done, storage } = setup(cloud([{ state: "TRANSCRIBING", progressPercent: 5 }]));
  await scans.start(episode);
  scans.stop();
  await new Promise((r) => setTimeout(r, 20));
  assert.deepEqual([scans.running, done, storage.getItem("hp_cloud_scans")], [[], [], null]);
});

test("a filter changed on the phone also changes what was filtered in a browser", async () => {
  const api = cloud();
  const { sync, scans, done } = setup(api);
  await scans.start(episode);
  await until(() => done.length);
  const before = sync.findSegments(episode);
  assert.equal(await withCurrentFilters(before, sync, api), before);
  sync.filterProfile = { ...profile, customRules: [{ id: 3, pattern: "hello", enabled: true }] };
  const after = await withCurrentFilters(before, sync, api);
  assert.ok(after.segments[0].start_ms < 1100 && after.segments[0].action === "bleep");
  assert.equal(sync.findSegments(episode).filters_key, after.filters_key, "saved for the other browsers");
  api.blobs.clear();
  sync.filterProfile = profile;
  assert.equal(await withCurrentFilters(after, sync, api), null, "never play old filters as if they were current");
  const phoneMade = { file_sha256: sha, segments: [] };
  assert.equal(await withCurrentFilters(phoneMade, sync, api), phoneMade);
});

test("the copy made for this browser is used while the cloud keeps it, then the phone's", async () => {
  const sync = new SyncLoop({}, keys);
  const phone = { file_sha256: "b".repeat(64), original_feed_url: FEED, episode_guid: "ep-1", scan_version: 6, segments: [] };
  const web = await buildRecord(episode, bundle, filtersFor(profile, FEED));
  sync.segments.set("p", phone);
  sync.segments.set("w", web);
  const fromQueue = { ...episode, fileSha256: phone.file_sha256 };
  assert.equal(sync.findSegments(fromQueue), web);
  web.made_at -= 8 * 24 * 3_600_000;
  assert.equal(sync.findSegments(fromQueue), phone);
  assert.equal(sync.findSegments(episode), phone);
});

test("after a week it offers to filter again instead of blaming the phone", async () => {
  const record = await buildRecord(episode, bundle, filtersFor(profile, FEED));
  const fetchImpl = async () => new Response(new Uint8Array(2000), { headers: { "content-type": "audio/mpeg" } });
  const result = await loadEpisode(episode, record, { api: cloud(), keys, fetchImpl, canFilterHere: true });
  assert.equal(result.state, "unscanned");
  assert.match(result.message, /only kept for a week/);
  const never = await loadEpisode(episode, null, { api: cloud(), keys, canFilterHere: true });
  assert.equal(never.message, "This episode hasn't been filtered yet.");
});

test("everything the page loads is saved for offline use", () => {
  const sw = readFileSync(new URL("../sw.js", import.meta.url), "utf8");
  for (const name of ["webScan", "wordFilter"]) assert.ok(sw.includes(`./src/${name}.js`));
});
