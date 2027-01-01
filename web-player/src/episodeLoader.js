// HushPod Web Player — gets an episode's audio and lines up the phone's segments with it.
//
// An episode is only called ready when one of these is true:
//   1. it is the exact file that was scanned (the cloud's 7-day copy, or a download with the same SHA-256)
//   2. its fingerprint matches the phone's, and every part that doesn't match is skipped
// Anything else is "unscanned", and plays only if the listener chooses to play it without filtering.

import { MIN_COVERAGE, identicalAlignment, mapSegments } from "./alignment.js";
import { decryptBlob, hmacKeyHash, sha256Hex } from "./crypto.js";
import { SAMPLE_RATE } from "./audioMatch.js";
import { indexMp3, mp3Pieces } from "./mp3Frames.js";

const MAX_DOWNLOAD_BYTES = 400 * 1024 * 1024;
/** Other formats are decoded in one go, which needs about 20 MB of memory a minute. */
const MAX_WHOLE_DECODE_MS = 45 * 60 * 1000;
const WORD_ACTIONS = new Set(["bleep", "mute", "volume_duck"]);
const ALL_ACTIONS = new Set([...WORD_ACTIONS, "skip", "micro_skip", "mark"]);

export class LoadError extends Error {
  constructor(code, message) {
    super(message);
    this.code = code;
  }
}

/** Browsers block http: audio on a secure page. Nearly every host also answers on https:. */
export function secureUrl(url) {
  const raw = String(url || "").trim();
  if (!/^https?:\/\//i.test(raw)) return "";
  if (/^http:\/\/(localhost|127\.0\.0\.1)([:/]|$)/i.test(raw)) return raw;
  return raw.replace(/^http:/i, "https:");
}

/**
 * The file's own address, without the download counters many shows put in front of it, or "" if there are none.
 * They send a browser from one to the next, and if one of them doesn't allow web pages, the browser refuses the file.
 */
export function plainUrl(url) {
  let parsed;
  try {
    parsed = new URL(url);
  } catch {
    return "";
  }
  const parts = parsed.pathname.split("/");
  for (let i = parts.length - 2; i > 0; i--) {
    if (/^([a-z0-9-]+\.)+[a-z]{2,}$/i.test(parts[i]) && !/\.(mp[34]|m4[ab]|aac|og[ga]|opus|wav|flac|php|html?)$/i.test(parts[i])) {
      return `https://${parts.slice(i).join("/")}${parsed.search}`;
    }
  }
  return "";
}

/** The phone's segments, or null if the record can't be trusted. */
export function readSegments(record) {
  if (!record || !Array.isArray(record.segments) || !/^[0-9a-f]{64}$/.test(record.file_sha256 || "")) return null;
  const ok = record.segments.every(
    (s) => Number.isFinite(s?.start_ms) && Number.isFinite(s?.end_ms) && s.end_ms > s.start_ms && ALL_ACTIONS.has(s.action)
  );
  return ok ? record.segments : null;
}

async function download(url, { signal, onProgress, fetchImpl, elsewhere }) {
  let resp;
  try {
    resp = await fetchImpl(url, { signal, credentials: "omit", referrerPolicy: "no-referrer" });
  } catch (err) {
    if (signal?.aborted) throw err;
    throw new LoadError("BLOCKED", `This episode couldn't be downloaded here. If you use an ad blocker, turn it off for this page and try again. Otherwise the show only allows it in apps. ${elsewhere}`);
  }
  if (!resp.ok) throw new LoadError("DOWNLOAD_FAILED", "This episode couldn't be downloaded. Try again later.");
  const total = Number(resp.headers.get("content-length")) || 0;
  if (total > MAX_DOWNLOAD_BYTES) throw new LoadError("TOO_LARGE", `This episode is too big to filter in a browser. ${elsewhere}`);
  const parts = [];
  let size = 0;
  const reader = resp.body.getReader();
  try {
    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      size += value.length;
      if (size > MAX_DOWNLOAD_BYTES) {
        await reader.cancel();
        throw new LoadError("TOO_LARGE", `This episode is too big to filter in a browser. ${elsewhere}`);
      }
      parts.push(value);
      if (total) onProgress(Math.min(1, size / total));
    }
  } catch (err) {
    if (err instanceof LoadError || signal?.aborted) throw err;
    throw new LoadError("DOWNLOAD_FAILED", "The download stopped partway. Try again.");
  }
  const bytes = new Uint8Array(size);
  let at = 0;
  for (const p of parts) {
    bytes.set(p, at);
    at += p.length;
  }
  return { bytes, type: (resp.headers.get("content-type") || "audio/mpeg").split(";")[0] };
}

function toMono(buffer) {
  const channels = Array.from({ length: buffer.numberOfChannels }, (_, i) => buffer.getChannelData(i));
  if (channels.length === 1) return channels[0];
  const out = new Float32Array(buffer.length);
  for (const data of channels) for (let i = 0; i < out.length; i++) out[i] += data[i] / channels.length;
  return out;
}

/** Decodes to 16 kHz mono in pieces, in order. */
export async function* decodeAudio(bytes, { durationMs = 0, signal, decoder }) {
  const index = indexMp3(bytes);
  if (!index) {
    if (!durationMs || durationMs > MAX_WHOLE_DECODE_MS) {
      throw new LoadError("TOO_LONG", "This episode is too long to filter in a browser.");
    }
    yield { samples: toMono(await decoder(bytes.slice().buffer)), progress: 1 };
    return;
  }
  for (const piece of mp3Pieces(bytes, index)) {
    signal?.throwIfAborted();
    const pcm = toMono(await decoder(piece.bytes.buffer));
    if (piece.isFirst) {
      // The first piece has the encoder's note about silence it added, and the decoder leaves that
      // silence out. The <audio> element does the same, so padding it back would put bleeps 50 ms late.
      yield { samples: pcm, progress: piece.progress };
      continue;
    }
    // Decoders drop or delay a little at the start, so count from the end.
    const wanted = Math.round(piece.endSec * SAMPLE_RATE) - Math.round(piece.startSec * SAMPLE_RATE);
    const samples = new Float32Array(wanted);
    const take = Math.min(wanted, pcm.length);
    samples.set(pcm.subarray(pcm.length - take), wanted - take);
    yield { samples, progress: piece.progress };
  }
}

function browserDecoder() {
  const Ctx = window.OfflineAudioContext || window.webkitOfflineAudioContext;
  const ctx = new Ctx(1, 1, SAMPLE_RATE);
  return (buffer) => ctx.decodeAudioData(buffer);
}

function browserWorker() {
  return new Worker(new URL("./matcherWorker.js", import.meta.url), { type: "module" });
}

/** Fingerprints this copy in the worker and compares it with the phone's fingerprint. */
export async function compareWithPhone(bytes, phoneFingerprint, { durationMs, signal, onProgress, decoder, createWorker }) {
  const worker = createWorker();
  let settle = null;
  const reply = () =>
    new Promise((resolve, reject) => {
      settle = { resolve, reject };
    });
  worker.onmessage = (e) => {
    const s = settle;
    settle = null;
    if (e.data.type === "error") s?.reject(new Error(e.data.message));
    else s?.resolve(e.data);
  };
  worker.onerror = (e) => settle?.reject(new Error(e.message || "The comparison failed to start"));
  const ask = (message, transfer = []) => {
    const answer = reply();
    worker.postMessage(message, transfer);
    return answer;
  };
  try {
    await ask({ type: "start", phoneFingerprint });
    for await (const { samples, progress } of decodeAudio(bytes, { durationMs, signal, decoder })) {
      signal?.throwIfAborted();
      const copy = samples.byteOffset === 0 && samples.byteLength === samples.buffer.byteLength ? samples : samples.slice();
      await ask({ type: "audio", samples: copy }, [copy.buffer]);
      onProgress(progress);
    }
    return (await ask({ type: "finish" })).alignment;
  } finally {
    worker.terminate();
  }
}

/**
 * @param episode { audioUrl, durationMs }
 * @param record  the synced segments record, or null if the episode wasn't scanned
 * @param options.download  the file an earlier try downloaded, so waiting for the phone doesn't download it again
 * @returns { state: "matched"|"unscanned", src, segments, alignment, kind, message, release(), waiting? }
 *   `waiting` { arrived(), download } is set when only the phone's fingerprint is missing.
 */
export async function loadEpisode(
  episode,
  record,
  {
    api,
    keys,
    signal,
    onStage = () => {},
    fetchImpl = (...args) => fetch(...args),
    decoder = null,
    createWorker = browserWorker,
    createObjectURL = (blob) => URL.createObjectURL(blob),
    revokeObjectURL = (url) => URL.revokeObjectURL(url),
    canFilterHere = false,
    download: earlier = null,
  }
) {
  // The cloud makes a copy that plays here, whatever is wrong with this one.
  const elsewhere = canFilterHere ? "Filter it here to get a copy that works." : "Listen on your phone instead.";
  const directUrl = secureUrl(episode.audioUrl);
  const unscanned = (message) => ({
    state: "unscanned",
    src: directUrl,
    plainSrc: plainUrl(directUrl),
    failMessage: `This episode couldn't be played here. ${elsewhere}`,
    segments: [],
    alignment: null,
    kind: "direct",
    message,
    release() {},
  });

  const segments = readSegments(record);
  if (!segments) {
    return unscanned(
      directUrl
        ? episode.scanned
          ? "Your phone is still sending the filters for this episode. You can play it here as soon as they arrive."
          : canFilterHere
            ? "This episode hasn't been filtered yet."
            : "Your phone hasn't filtered this episode yet. You can play it here as soon as it has."
        : "This episode has no audio link. Open it on your phone once to sync it again."
    );
  }

  // The cloud keeps the exact scanned file for 7 days, so there is nothing to line up.
  onStage("Getting this episode ready…");
  const signedUrl = await api.getSignedAudioUrl(record.file_sha256).catch(() => null);
  signal?.throwIfAborted();
  if (signedUrl) {
    const alignment = identicalAlignment(record.audio_duration_ms || undefined);
    return { state: "matched", src: signedUrl, segments: mapSegments(segments, alignment), alignment, kind: "signed", message: "", release() {} };
  }

  const listed = [secureUrl(record.final_audio_url), directUrl];
  const urls = [...new Set([...listed, ...listed.map(plainUrl)])].filter(Boolean);
  if (urls.length === 0) return unscanned("This episode has no audio link. Open it on your phone once to sync it again.");
  let file = earlier;
  let failure = null;
  for (const url of file ? [] : urls) {
    try {
      file = await download(url, {
        signal,
        fetchImpl,
        elsewhere,
        onProgress: (p) => onStage(`Downloading… ${Math.round(p * 100)}%`),
      });
      break;
    } catch (err) {
      signal?.throwIfAborted();
      if (!failure || listed.includes(url)) failure = err;
    }
  }
  if (!file) return unscanned(failure.message);

  const finish = (alignment, kind) => {
    const src = createObjectURL(new Blob([file.bytes], { type: file.type }));
    return {
      state: "matched",
      src,
      segments: mapSegments(segments, alignment),
      alignment,
      kind,
      message: "",
      release: () => revokeObjectURL(src),
    };
  };
  if ((await sha256Hex(file.bytes)) === record.file_sha256) {
    return finish(identicalAlignment(record.audio_duration_ms || undefined), "identical");
  }

  onStage("Lining up the filters…");
  try {
    const keyHash = await hmacKeyHash(keys.hmacKey, record.file_sha256);
    const blob = await api.getBlob("fingerprints", keyHash);
    if (!blob && record.made_by === "web") return unscanned("The filtered copy of this episode was only kept for a week.");
    if (!blob) {
      return {
        ...unscanned("Your phone is still sending the filters for this episode. They'll turn on here as soon as they arrive."),
        waiting: { arrived: async () => Boolean(await api.getBlob("fingerprints", keyHash)), download: file },
      };
    }
    const phoneFingerprint = await decryptBlob(keys.aesKey, blob, `fingerprint|${keyHash}`);
    const alignment = await compareWithPhone(file.bytes, phoneFingerprint, {
      durationMs: episode.durationMs || record.audio_duration_ms || 0,
      signal,
      decoder: decoder || browserDecoder(),
      createWorker,
      onProgress: (p) => onStage(`Lining up the filters… ${Math.round(p * 100)}%`),
    });
    signal?.throwIfAborted();
    if (alignment.coverage < MIN_COVERAGE) {
      return unscanned(`This copy is too different from the one on your phone, so its filters don't fit. ${elsewhere}`);
    }
    return finish(alignment, "aligned");
  } catch (err) {
    signal?.throwIfAborted();
    return unscanned(
      err instanceof LoadError ? `${err.message} ${elsewhere}` : "The filters couldn't be lined up with this copy. Try again." + (canFilterHere ? "" : " Or listen on your phone.")
    );
  }
}
