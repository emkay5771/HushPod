// HushPod Web Player: has the cloud filter an episode, and turns the result into the same records the phone makes.
//
// The browser sends only the episode's link. The words and ads that come back are matched here against the
// filters chosen on the phone, then saved encrypted, so other browsers get them too.

import { decryptBlob, encryptBlob, gunzipBytes, gzipBytes, hmacKeyHash, sha256Hex } from "./crypto.js";
import { findUnusableRules, hasValidFilterSettings, matchWords } from "./wordFilter.js";

const STORE_KEY = "hp_cloud_scans";
const POLL_WAIT_MS = 20_000;
const POLL_GAP_MS = 1500;
const MAX_RETRY_MS = 60_000;
/** The cloud keeps the file it filtered for this long, and that copy is the one this browser plays. */
export const COPY_KEPT_MS = 7 * 24 * 3_600_000;
const FINISHED = new Set(["READY", "FAILED", "CANCELLED"]);
const MAX_TRANSCRIPT_BYTES = 3_800_000;

const encoder = new TextEncoder();
const decoder = new TextDecoder();
const sameEpisode = (a, b) => a.feedUrl === b.feedUrl && a.guid === b.guid;

/**
 * The filters the phone would use for this show, or null until it has sent them.
 * Follows AudioPolicyResolver on the phone, without stations: those keep their own filters there.
 */
export function filtersFor(profile, feedUrl) {
  if (!profile || !hasValidFilterSettings(profile.settings)) return null;
  const show = profile.shows?.[feedUrl] ?? {};
  const wordMuting = show.wordMuting ?? (show.profanity ? true : profile.wordMuting !== false);
  const off = show.wordMuting === false;
  return {
    wordMuting,
    settings: {
      profanity: off ? "OFF" : (show.profanity ?? profile.settings.profanity),
      explicit: !off && Boolean(profile.settings.explicit),
      religious: !off && Boolean(profile.settings.religious),
    },
    muteAction: profile.muteAction || "bleep",
    adPolicy: show.adPolicy ?? profile.adPolicy ?? "AUTO_SKIP",
    // Older versions of the app don't send these two, so use what the app starts with.
    skipScope: profile.adSkipScope ?? "HIGH_CONFIDENCE_ONLY",
    skipClasses: show.adSkipClasses ?? profile.adSkipClasses ?? ["sponsor_ad"],
    customRules: (profile.customRules ?? []).filter((r) => r.enabled !== false),
  };
}

/** Changes whenever the filters do, so saved results can be told apart from out-of-date ones. */
const filtersKey = (filters) => sha256Hex(JSON.stringify(filters));

function isAutoSkipped(ad, { skipScope, skipClasses }) {
  if (!skipClasses.includes(ad.adClass)) return false;
  if (skipScope === "ALL_DETECTED") return true;
  const least = skipScope === "MODERATE_AND_HIGH" ? 0.65 : 0.8;
  return ad.isHighConfidence || Math.fround(ad.confidence) >= Math.fround(least); // The phone uses 32-bit numbers.
}

/** What to bleep and skip. Same rules as WebSyncScans.segments on the phone. */
export function buildSegments(words, ads, filters) {
  const out = [];
  if (filters.wordMuting) {
    const timed = words.map((w) => ({ text: w.text, startMs: Math.round(w.start * 1000), endMs: Math.round(w.end * 1000) }));
    const found = matchWords(filters.settings, timed, filters.customRules);
    if (!found) throw new Error("These filters can't be used here");
    for (const { startMs, endMs } of found) out.push({ start_ms: startMs, end_ms: endMs, action: filters.muteAction, label: "", confidence: 1 });
  }
  if (filters.adPolicy !== "OFF") {
    for (const ad of ads) {
      if (ad.endMs <= ad.startMs) continue;
      const skip = filters.adPolicy === "AUTO_SKIP" && isAutoSkipped(ad, filters);
      out.push({ start_ms: ad.startMs, end_ms: ad.endMs, action: skip ? "skip" : "mark", label: ad.label, confidence: Math.round(ad.confidence * 100) / 100 });
    }
  }
  return out.sort((a, b) => a.start_ms - b.start_ms || a.end_ms - b.end_ms);
}

function readAds(bundle) {
  return (bundle.adSegments ?? []).map((ad) => {
    const adClass = ad.adClass || "sponsor_ad";
    return {
      startMs: ad.startMs,
      endMs: ad.endMs,
      confidence: ad.confidence,
      isHighConfidence: Boolean(ad.isHighConfidence) && adClass === "sponsor_ad",
      label: ad.label || "",
      adClass,
    };
  });
}

/** The record the phone would have made for this episode, plus what's needed to make it again. */
export async function buildRecord(episode, bundle, filters, now = Date.now()) {
  const ads = readAds(bundle);
  const record = {
    schema_version: 1,
    original_feed_url: episode.feedUrl,
    episode_guid: episode.guid,
    file_sha256: bundle.fileSha256,
    final_audio_url: episode.audioUrl,
    audio_duration_ms: Math.round((bundle.durationSec || 0) * 1000),
    scan_version: bundle.pipelineVersion ?? 0,
    filter_settings: { ...filters.settings, wordMuting: filters.wordMuting, adPolicy: filters.adPolicy },
    segments: buildSegments(bundle.wordIndexBlob.words, ads, filters),
    made_by: "web",
    made_at: now,
    ads,
    filters_key: await filtersKey(filters),
  };
  const chapters = (bundle.chapters ?? []).filter((c) => c.title?.trim());
  if (chapters.length) record.chapters = chapters.map((c) => ({ start_ms: c.startMs, title: c.title, source: c.source || "auto" }));
  return record;
}

const transcriptName = async (keys, sha) => {
  const keyHash = await hmacKeyHash(keys.hmacKey, sha);
  return { keyHash, context: `transcript|${keyHash}` };
};

/**
 * A result made in a browser, with the filters as they are now. The phone updates its own when a filter
 * changes. Resolves to null if that isn't possible any more.
 */
export async function withCurrentFilters(record, sync, api) {
  if (record?.made_by !== "web") return record;
  const filters = filtersFor(sync.filterProfile, record.original_feed_url);
  if (!filters) return null;
  const key = await filtersKey(filters);
  if (key === record.filters_key) return record;
  const { keyHash, context } = await transcriptName(sync.keys, record.file_sha256);
  const blob = await api.getBlob("transcripts", keyHash);
  if (!blob) return null;
  const { words } = JSON.parse(decoder.decode(await gunzipBytes(await decryptBlob(sync.keys.aesKey, blob, context))));
  const next = {
    ...record,
    filter_settings: { ...filters.settings, wordMuting: filters.wordMuting, adPolicy: filters.adPolicy },
    segments: buildSegments(words, record.ads ?? [], filters),
    filters_key: key,
  };
  await sync.pushRecord("segments", record.file_sha256, next, { scanVersion: record.scan_version }).catch(() => {});
  return next;
}

/** Why an episode couldn't be filtered, in words. */
export function scanProblem(err) {
  if (err?.status === 402) return "You don't have enough hours of cloud filtering left for this episode.";
  if (err?.code === "TOO_MANY_CONCURRENT_JOBS") return "Several episodes are being filtered already. Try again when one of them is done.";
  if (err?.code === "TOO_MANY_UNPAID_JOBS") return "Many episodes were stopped or couldn't be filtered today. Try again tomorrow.";
  if (err?.code === "FEATURE_DISABLED") return "Filtering here needs HushPod Plus. You can get it in the app on your phone.";
  if (err?.code === "SCAN_GONE") return "This episode couldn't be filtered. Try again.";
  if (err?.code === "SCAN_FAILED") return "This episode couldn't be filtered, so no hours were used. Try again later.";
  return "Couldn't reach HushPod. Check your connection and try again.";
}

/** The request the phone would send for the same episode, so both get the same result. */
export function scanRequest(episode) {
  return {
    episodeId: typeof episode.episodeId === "string" && episode.episodeId ? episode.episodeId : `${episode.feedUrl}:${episode.guid}`,
    audioUrl: episode.audioUrl,
    title: (episode.title || "").slice(0, 500),
    podcastTitle: (episode.showTitle || "").slice(0, 500),
    podcastOrigin: episode.feedUrl,
    language: episode.language || null,
    feedTranscriptUrl: episode.transcriptUrl || null,
    feedTranscriptMime: episode.transcriptType || "",
    feedChaptersUrl: episode.feedChaptersUrl || null,
    feedChaptersType: episode.feedChaptersType || null,
  };
}

/** Episodes the cloud is filtering for this browser. They're remembered, so a reload picks them up again. */
export class CloudScans {
  /**
   * @param getSync  () => the SyncLoop, or null when this browser isn't linked
   * @param onChange (episode) => void, when one starts, moves on or stops
   * @param onDone   (episode, error|null) => void
   */
  constructor({ api, getSync, storage = globalThis.localStorage, onChange = () => {}, onDone = () => {}, wait = (ms) => new Promise((r) => setTimeout(r, ms)), now = Date.now }) {
    Object.assign(this, { api, getSync, storage, onChange, onDone, wait, now });
    this.running = [];
    this._stopped = {};
  }

  /** { episode, percent } while this episode is being filtered. */
  find(episode) {
    return (episode && this.running.find((scan) => sameEpisode(scan.episode, episode))) || null;
  }

  /** Picks up what was running when the page was last open. */
  resume() {
    let saved = [];
    try {
      saved = JSON.parse(this.storage.getItem(STORE_KEY) || "[]");
    } catch {}
    for (const { jobId, episode } of Array.isArray(saved) ? saved : []) {
      if (!jobId || !episode?.guid || this.find(episode)) continue;
      const scan = { jobId, episode, percent: 0 };
      this.running.push(scan);
      this._follow(scan);
    }
  }

  /** Forgets everything: another account may use this browser next. */
  stop() {
    this._stopped = {};
    this.running = [];
    this.storage.removeItem(STORE_KEY);
  }

  /** Rejects if the cloud won't take the episode. After that, onDone says how it went. */
  async start(episode) {
    if (this.find(episode)) return;
    const { feedUrl, guid, title, showTitle, audioUrl, imageUrl, durationMs, episodeId } = episode;
    const scan = { jobId: null, episode: { feedUrl, guid, title, showTitle, audioUrl, imageUrl, durationMs, episodeId }, percent: 0 };
    const session = this._stopped;
    this.running.push(scan);
    this.onChange(scan.episode);
    try {
      const { data } = await this.api.submitJob(scanRequest(episode));
      if (session !== this._stopped) return;
      scan.jobId = data.jobId;
      this._save();
      this._follow(scan, data);
    } catch (err) {
      if (session !== this._stopped) return;
      this._remove(scan);
      this.onChange(scan.episode);
      throw err;
    }
  }

  _save() {
    this.storage.setItem(STORE_KEY, JSON.stringify(this.running.filter((s) => s.jobId).map(({ jobId, episode }) => ({ jobId, episode }))));
  }

  _remove(scan) {
    this.running = this.running.filter((s) => s !== scan);
    this._save();
  }

  async _follow(scan, first = null) {
    const session = this._stopped;
    const gone = () => session !== this._stopped;
    let error = null;
    try {
      const job = await this._waitFor(scan, first, gone);
      if (gone()) return;
      await this._keep(scan.episode, job.fileSha256, gone);
    } catch (err) {
      error = err;
    }
    if (gone()) return;
    this._remove(scan);
    this.onChange(scan.episode);
    this.onDone(scan.episode, error);
  }

  async _waitFor(scan, job, gone) {
    let retryMs = 2000;
    for (;;) {
      if (job) {
        if (job.state === "READY" && job.fileSha256) return job;
        if (FINISHED.has(job.state)) throw Object.assign(new Error(job.errorMessage || job.state), { code: "SCAN_FAILED" });
        const percent = Math.max(scan.percent, Math.min(99, Math.round(job.progressPercent || 0)));
        if (percent !== scan.percent) {
          scan.percent = percent;
          this.onChange(scan.episode);
        }
        await this.wait(POLL_GAP_MS);
      }
      if (gone()) return job;
      try {
        job = (await this.api.getJob(scan.jobId, { waitMs: POLL_WAIT_MS, sinceRev: job?.rev ?? -1 })).data;
        retryMs = 2000;
      } catch (err) {
        if (err.status === 402) throw err;
        if (err.status === 404) throw Object.assign(err, { code: "SCAN_GONE" });
        // The cloud carries on by itself, so a lost connection only means asking again.
        job = null;
        await this.wait(retryMs);
        retryMs = Math.min(MAX_RETRY_MS, retryMs * 2);
        if (gone()) return null;
      }
    }
  }

  async _keep(episode, sha, gone) {
    const bundle = await this._tryTwice(() => this.api.getBundle(sha));
    const sync = this.getSync();
    if (gone() || !sync) return;
    const filters = filtersFor(sync.filterProfile, episode.feedUrl);
    if (!filters) throw new Error("The phone hasn't sent its filters");
    const record = await buildRecord(episode, { ...bundle, fileSha256: sha }, filters, this.now());
    const gzipped = await gzipBytes(encoder.encode(JSON.stringify(bundle.wordIndexBlob)));
    if (gzipped.length <= MAX_TRANSCRIPT_BYTES) {
      const { keyHash, context } = await transcriptName(sync.keys, sha);
      const blob = await encryptBlob(sync.keys.aesKey, gzipped, context);
      await this._tryTwice(() => this.api.putBlob("transcripts", keyHash, blob));
    }
    if (gone()) return;
    await this._tryTwice(() => sync.pushRecord("segments", sha, record, { scanVersion: record.scan_version }));
  }

  async _tryTwice(work) {
    try {
      return await work();
    } catch {
      await this.wait(2000);
      return work();
    }
  }
}

/** How many of the person's own words can't be looked for in a browser. */
export const unusableWords = (profile) => findUnusableRules(profile?.customRules).length;
