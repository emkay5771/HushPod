// HushPod Web Player — lines up the browser's copy of an episode with the phone's copy.
//
// Podcast hosts can put different ads in every download, so the phone's times are wrong for this
// copy after the first different ad. The fingerprints show which parts are the same and how far
// each one moved. Everything here is plain calculation, so it is tested without a browser.

import { FRAME_MS } from "./fingerprint.js";

const MAX_BIT_DIFFERENCES = 3;
const MIN_VOTES = 12;
const MAX_CANDIDATES = 40;
const MIN_RUN_FRAMES = 60; // 6 seconds
const MAX_RUN_GAP_FRAMES = 10;
const MIN_RUN_MATCH_RATIO = 0.5;
const MIN_LEFTOVER_FRAMES = 20;
const BRIDGE_MS = 1500;
/** Below this share of the phone's copy, the two files aren't treated as the same episode. */
export const MIN_COVERAGE = 0.5;
export const UNCHECKED_LABEL = "a part your phone hasn't checked";

function bitCount16(x) {
  x -= (x >>> 1) & 0x5555;
  x = (x & 0x3333) + ((x >>> 2) & 0x3333);
  x = (x + (x >>> 4)) & 0x0f0f;
  return (x + (x >>> 8)) & 0x1f;
}

/** Shifts (in steps) that many frames agree on, best first, without near-duplicates. */
function candidateShifts(phone, browser) {
  const phases = browser.phases;
  const index = new Map();
  for (let i = 0; i < phone.nFrames; i++) {
    if (!phone.active[i]) continue;
    const list = index.get(phone.hashes[i]);
    if (list) list.push(i);
    else index.set(phone.hashes[i], [i]);
  }
  const base = phone.nFrames * phases;
  const votes = new Int32Array(base + browser.nFrames + 1);
  for (let q = 0; q < browser.nFrames; q++) {
    if (!browser.active[q]) continue;
    const frames = index.get(browser.hashes[q]);
    if (!frames || frames.length > 24) continue;
    for (const i of frames) votes[q - i * phases + base] += 1;
  }
  const ranked = [];
  for (let v = 0; v < votes.length; v++) if (votes[v] >= MIN_VOTES) ranked.push(v);
  ranked.sort((a, b) => votes[b] - votes[a]);
  const picked = [];
  for (const v of ranked) {
    if (picked.some((p) => Math.abs(p - v) <= 4)) continue;
    picked.push(v);
    if (picked.length === MAX_CANDIDATES) break;
  }
  return picked.map((v) => v - base);
}

/** Stretches where both copies sound the same at one shift. */
function runsAtShift(phone, browser, shift) {
  const phases = browser.phases;
  const from = Math.max(0, Math.ceil(-shift / phases));
  const to = Math.min(phone.nFrames, Math.ceil((browser.nFrames - shift) / phases));
  const runs = [];
  let start = -1;
  let last = -1;
  const close = () => {
    if (start < 0) return;
    const same = (i) => {
      const q = i * phases + shift;
      return (
        phone.active[i] === 1 &&
        browser.active[q] === 1 &&
        bitCount16(phone.hashes[i] ^ browser.hashes[q]) <= MAX_BIT_DIFFERENCES
      );
    };
    // A chance match just past an ad boundary must not stretch the run into the ad.
    const solidFrom = (i, dir) => {
      let n = 0;
      for (let k = 0; k < 5; k++) if (i + k * dir >= start && i + k * dir <= last && same(i + k * dir)) n++;
      return same(i) && n >= 3;
    };
    let a = start;
    let b = last;
    while (a < b && !solidFrom(a, 1)) a++;
    while (b > a && !solidFrom(b, -1)) b--;
    let matched = 0;
    let quiet = 0;
    for (let i = a; i <= b; i++) {
      if (same(i)) matched++;
      else if (!phone.active[i] && !browser.active[i * phases + shift]) quiet++;
    }
    const length = b - a + 1;
    if (matched + quiet >= MIN_RUN_FRAMES && matched >= MIN_RUN_FRAMES / 2 && matched >= MIN_RUN_MATCH_RATIO * (length - quiet)) {
      runs.push({ from: a, to: b + 1, shift, matched });
    }
    start = -1;
  };
  let gap = 0;
  for (let i = from; i < to; i++) {
    const q = i * phases + shift;
    if (!phone.active[i] && !browser.active[q]) continue; // Silence in both says nothing.
    if (
      phone.active[i] &&
      browser.active[q] &&
      bitCount16(phone.hashes[i] ^ browser.hashes[q]) <= MAX_BIT_DIFFERENCES
    ) {
      if (start < 0) start = i;
      last = i;
      gap = 0;
    } else if (start >= 0 && ++gap > MAX_RUN_GAP_FRAMES) {
      close();
      gap = 0;
    }
  }
  close();
  return runs;
}

/**
 * Finds the parts that are the same in both copies.
 * Returns { pieces: [{ phoneStartMs, phoneEndMs, offsetMs }], coverage, durationMs, uncheckedMs }.
 * browser time = phone time + offsetMs inside a piece.
 */
export function alignFingerprints(phone, browser) {
  const phases = browser.phases;
  const stepMs = FRAME_MS / phases;
  const runs = candidateShifts(phone, browser)
    .flatMap((shift) => runsAtShift(phone, browser, shift))
    .sort((a, b) => b.matched - a.matched);

  const chosen = [];
  for (const run of runs) {
    let { from, to } = run;
    let ok = true;
    for (const c of chosen) {
      // Cut away what a better run already explains, in the phone's copy and in the browser's.
      const cFrom = Math.min(c.from, Math.ceil((c.from * phases + c.shift - run.shift) / phases));
      const cTo = Math.max(c.to, Math.ceil((c.to * phases + c.shift - run.shift) / phases));
      if (from >= c.from) from = Math.max(from, cTo);
      else to = Math.min(to, cFrom);
      if (to - from < MIN_LEFTOVER_FRAMES) {
        ok = false;
        break;
      }
    }
    if (!ok) continue;
    // Ads change, but the episode itself never plays in another order.
    const inOrder = chosen.every(
      (c) => (from < c.from) === (from * phases + run.shift < c.from * phases + c.shift)
    );
    if (inOrder) chosen.push({ from, to, shift: run.shift });
  }
  chosen.sort((a, b) => a.from - b.from);

  const pieces = [];
  for (const c of chosen) {
    const piece = {
      phoneStartMs: c.from * FRAME_MS,
      phoneEndMs: Math.min(c.to * FRAME_MS, phone.durationMs),
      offsetMs: c.shift * stepMs,
    };
    const prev = pieces[pieces.length - 1];
    if (
      prev &&
      Math.abs(prev.offsetMs - piece.offsetMs) <= 2 * stepMs &&
      piece.phoneStartMs - prev.phoneEndMs <= BRIDGE_MS
    ) {
      prev.phoneEndMs = piece.phoneEndMs;
    } else {
      pieces.push(piece);
    }
  }
  const covered = pieces.reduce((sum, p) => sum + p.phoneEndMs - p.phoneStartMs, 0);
  const durationMs = browser.durationMs;
  const unchecked = findUnchecked(pieces, durationMs, (startMs, endMs) => {
    let loud = 0;
    let total = 0;
    for (let q = Math.floor(startMs / stepMs); q < endMs / stepMs && q < browser.nFrames; q++) {
      total++;
      loud += browser.active[q];
    }
    return total === 0 || loud / total < 0.3;
  });
  return {
    pieces,
    coverage: phone.durationMs > 0 ? covered / phone.durationMs : 0,
    durationMs,
    unchecked,
  };
}

/** Parts of the browser's copy that the phone never heard (other ads), except short or silent ones. */
function findUnchecked(pieces, durationMs, isQuiet) {
  const parts = [];
  let at = 0;
  for (const p of [...pieces, null]) {
    // A frame matches only if the one before it does too, so real audio starts one frame earlier.
    const end = p ? p.phoneStartMs + p.offsetMs - FRAME_MS : durationMs;
    if (end - at > BRIDGE_MS && !isQuiet(at, end)) parts.push({ startMs: at, endMs: end });
    if (p) at = p.phoneEndMs + p.offsetMs;
  }
  return parts;
}

/** For a file that is byte-for-byte the one the phone checked. */
export function identicalAlignment(durationMs = Number.MAX_SAFE_INTEGER) {
  return {
    pieces: [{ phoneStartMs: 0, phoneEndMs: Number.MAX_SAFE_INTEGER, offsetMs: 0 }],
    coverage: 1,
    durationMs,
    unchecked: [],
  };
}

function nearestPiece(pieces, phoneMs) {
  let best = null;
  let bestDistance = Infinity;
  for (const p of pieces) {
    const distance = Math.max(0, p.phoneStartMs - phoneMs, phoneMs - p.phoneEndMs);
    if (distance < bestDistance) {
      best = p;
      bestDistance = distance;
    }
  }
  return { piece: best, distance: bestDistance };
}

/** Moves the phone's segments to this copy's times and adds a skip over every unchecked part. */
export function mapSegments(segments, alignment) {
  const out = [];
  for (const seg of segments || []) {
    const isSkip = seg.action === "skip" || seg.action === "micro_skip" || seg.action === "mark";
    const overlapping = alignment.pieces.filter(
      (p) => p.phoneStartMs < seg.end_ms && p.phoneEndMs > seg.start_ms
    );
    if (isSkip) {
      for (const p of overlapping) {
        out.push({
          ...seg,
          start_ms: Math.max(seg.start_ms, p.phoneStartMs) + p.offsetMs,
          end_ms: Math.min(seg.end_ms, p.phoneEndMs) + p.offsetMs,
        });
      }
      continue;
    }
    // A bleep keeps its full length even at the edge of a piece.
    let targets = overlapping;
    if (targets.length === 0) {
      const { piece, distance } = nearestPiece(alignment.pieces, (seg.start_ms + seg.end_ms) / 2);
      targets = piece && distance <= BRIDGE_MS ? [piece] : [];
    }
    for (const p of targets) {
      out.push({ ...seg, start_ms: Math.max(0, seg.start_ms + p.offsetMs), end_ms: seg.end_ms + p.offsetMs });
    }
  }
  for (const part of alignment.unchecked) {
    out.push({ start_ms: part.startMs, end_ms: part.endMs, action: "skip", label: UNCHECKED_LABEL, unchecked: true });
  }

  // Touching skips become one, so the player jumps once.
  const skips = out.filter((s) => s.action === "skip").sort((a, b) => a.start_ms - b.start_ms);
  const joined = [];
  for (const s of skips) {
    const prev = joined[joined.length - 1];
    if (prev && s.start_ms <= prev.end_ms + 300) {
      prev.end_ms = Math.max(prev.end_ms, s.end_ms);
      if (prev.unchecked && !s.unchecked) {
        prev.label = s.label;
        prev.unchecked = false;
      }
    } else {
      joined.push({ ...s });
    }
  }
  return [...out.filter((s) => s.action !== "skip"), ...joined].sort((a, b) => a.start_ms - b.start_ms);
}

/** A saved position (phone time) in this copy. */
export function phoneToBrowserMs(alignment, phoneMs) {
  const { piece } = nearestPiece(alignment.pieces, phoneMs);
  if (!piece) return 0;
  return Math.max(0, Math.min(Math.max(phoneMs, piece.phoneStartMs), piece.phoneEndMs) + piece.offsetMs);
}

/** A position in this copy as phone time, to save and sync. */
export function browserToPhoneMs(alignment, browserMs) {
  let last = 0;
  for (const p of alignment.pieces) {
    if (browserMs < p.phoneStartMs + p.offsetMs) return p === alignment.pieces[0] ? 0 : last;
    if (browserMs <= p.phoneEndMs + p.offsetMs) return browserMs - p.offsetMs;
    last = p.phoneEndMs;
  }
  return last;
}
