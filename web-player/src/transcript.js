// HushPod Web Player — Encrypted Word-Level Transcript Loader & Masking
// Reads gzipped WordIndexBlob files uploaded by Android (WebSyncTranscripts.kt) from R2.

import { phoneToBrowserMs } from "./alignment.js";
import { decryptBlob, gunzipBytes, hmacKeyHash } from "./crypto.js";

const WORD_ACTIONS = new Set(["bleep", "mute", "volume_duck", "micro_skip"]);
const decoder = new TextDecoder();

/** Stands in for a filtered word. The page shows what happened to it instead. */
export const HIDDEN_WORD = "••••";

/**
 * Normalizes a WordIndexBlob ({ words, segments }) into playable cues mapped to the browser timeline.
 */
export function buildTranscriptCues(blob, alignment = null) {
  if (!blob || typeof blob !== "object") return [];
  const toBrowserSec = (sec) => {
    const ms = Math.max(0, Math.round((Number(sec) || 0) * 1000));
    return (alignment ? phoneToBrowserMs(alignment, ms) : ms) / 1000;
  };
  const words = Array.isArray(blob.words) ? blob.words : [];
  const rawSegments = Array.isArray(blob.segments) ? blob.segments : [];

  if (rawSegments.length > 0) {
    return rawSegments
      .filter((s) => typeof s?.text === "string" && s.text.trim())
      .map((s) => {
        const startRaw = Number(s.start) || 0;
        const endRaw = Math.max(startRaw, Number(s.end) || startRaw);
        const cueWords = words.filter((w) => {
          const ws = Number(w?.start);
          return Number.isFinite(ws) && ws >= startRaw - 0.15 && ws <= endRaw + 0.15;
        });
        return {
          startSec: toBrowserSec(startRaw),
          endSec: toBrowserSec(endRaw),
          text: s.text.trim(),
          speaker: typeof s.speaker === "number" ? s.speaker : null,
          words: cueWords.map((w) => ({
            startSec: toBrowserSec(w.start),
            endSec: toBrowserSec(w.end),
            text: String(w.text || ""),
          })),
        };
      });
  }

  // Fallback: group individual words into ~10s cues when segments are absent.
  const cues = [];
  let bucket = [];
  const flush = () => {
    if (!bucket.length) return;
    cues.push({
      startSec: bucket[0].startSec,
      endSec: bucket[bucket.length - 1].endSec,
      text: bucket.map((w) => w.text).join(" ").trim(),
      speaker: null,
      words: bucket,
    });
    bucket = [];
  };
  for (const w of words) {
    const text = String(w?.text || "").trim();
    if (!text) continue;
    const item = { startSec: toBrowserSec(w.start), endSec: toBrowserSec(w.end), text };
    if (bucket.length && (item.startSec - bucket[0].startSec >= 10 || /[.!?]$/.test(bucket[bucket.length - 1].text))) {
      flush();
    }
    bucket.push(item);
  }
  flush();
  return cues;
}

/**
 * Fetches, decrypts, and decompresses the episode's word-level transcript, or returns null if none.
 */
export async function loadTranscript(fileSha256, { api, keys, alignment = null } = {}) {
  if (!/^[0-9a-f]{64}$/.test(fileSha256 || "") || !api?.getBlob || !keys?.aesKey || !keys?.hmacKey) {
    return null;
  }
  const keyHash = await hmacKeyHash(keys.hmacKey, fileSha256);
  const encrypted = await api.getBlob("transcripts", keyHash);
  if (!encrypted) return null;
  const gzipped = await decryptBlob(keys.aesKey, encrypted, `transcript|${keyHash}`);
  const jsonBytes = await gunzipBytes(gzipped);
  const parsed = JSON.parse(decoder.decode(jsonBytes));
  const cues = buildTranscriptCues(parsed, alignment);
  return cues.length ? { cues } : null;
}

/**
 * Masks words falling inside any word-filter segment (bleep/mute/volume_duck) when maskWords is true.
 * Returns plain text; caller must HTML-escape before inserting into the DOM.
 */
export function formatCueText(cue, segments = [], maskWords = true) {
  if (!cue?.text) return "";
  if (!maskWords) return cue.text;
  const wordSegs = (segments || []).filter(
    (s) => WORD_ACTIONS.has(s?.action) && s.end_ms > cue.startSec * 1000 - 200 && s.start_ms < cue.endSec * 1000 + 200
  );
  if (!wordSegs.length) return cue.text;

  if (Array.isArray(cue.words) && cue.words.length > 0) {
    return cue.words
      .map((w) => {
        const ws = w.startSec * 1000;
        const we = w.endSec * 1000;
        const hit = wordSegs.some((s) => we > s.start_ms + 20 && ws < s.end_ms - 20);
        if (!hit) return w.text;
        const punct = w.text.match(/[.,!?;:"')\]}]+$/)?.[0] || "";
        return `${HIDDEN_WORD}${punct}`;
      })
      .join(" ")
      .replace(/\s+/g, " ")
      .replace(/••••(?: ••••)+/g, HIDDEN_WORD) // Several in a row read better as one.
      .trim();
  }

  // Without word times there's no telling which word it is, so hide the line.
  return HIDDEN_WORD;
}

/** The name the phone gives a speaker too. The scan counts from 0. */
export function speakerName(cue) {
  return cue?.speaker == null ? "" : `Speaker ${cue.speaker + 1}`;
}

/**
 * The transcript as it plays: [{ cue: 0 }, { skipped: segment }, …]. Lines inside a part that's skipped are
 * left out, with one entry in their place.
 */
export function transcriptLines(cues, segments = [], { skipAds = true } = {}) {
  const lines = cues.map((c, index) => ({ at: (c.startSec + c.endSec) * 500, cue: index }));
  if (!skipAds) return lines.map(({ cue }) => ({ cue }));
  const skips = segments.filter((s) => s.action === "skip");
  return lines
    .filter(({ at }) => !skips.some((s) => at >= s.start_ms && at < s.end_ms))
    .concat(skips.map((skipped) => ({ at: skipped.start_ms, skipped })))
    .sort((a, b) => a.at - b.at)
    .map(({ at: _at, ...line }) => line);
}
