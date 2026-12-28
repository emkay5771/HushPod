import assert from "node:assert/strict";
import { test } from "node:test";
import {
  UNCHECKED_LABEL,
  alignFingerprints,
  browserToPhoneMs,
  identicalAlignment,
  mapSegments,
  phoneToBrowserMs,
} from "../src/alignment.js";
import { SAMPLE_RATE, computeFingerprint } from "../src/fingerprint.js";

/** Speech-like sound: random tones that change about five times a second. */
function speech(seconds, seed) {
  let s = seed >>> 0;
  const random = () => ((s = (Math.imul(s, 1664525) + 1013904223) >>> 0) / 4294967296);
  const out = new Float32Array(Math.round(seconds * SAMPLE_RATE));
  let at = 0;
  while (at < out.length) {
    const length = Math.round((0.1 + random() * 0.2) * SAMPLE_RATE);
    const tones = Array.from({ length: 6 }, () => [150 + random() * 5000, random() * 0.15]);
    for (let i = 0; i < length && at < out.length; i++, at++) {
      let v = (random() - 0.5) * 0.02;
      for (const [hz, amp] of tones) v += amp * Math.sin((2 * Math.PI * hz * i) / SAMPLE_RATE);
      out[at] = v * Math.sin((Math.PI * i) / length);
    }
  }
  return out;
}

function join(...parts) {
  const out = new Float32Array(parts.reduce((n, p) => n + p.length, 0));
  let at = 0;
  for (const p of parts) {
    out.set(p, at);
    at += p.length;
  }
  return out;
}

const partA = speech(60, 1);
const partB = speech(90, 2);
const partC = speech(40, 3);
const phoneAd1 = speech(15, 11);
const phoneAd2 = speech(30, 12);
// Lengths that aren't a whole number of frames, as real ads are.
const webAd1 = speech(22.137, 21);
const webAd2 = speech(30, 22);

// Phone: ad 0-15, A 15-75, ad 75-105, B 105-195, C 195-235
const phone = computeFingerprint(join(phoneAd1, partA, phoneAd2, partB, partC));
// Browser: other ad 0-22.137, A, other ad of the SAME length, B, new ad, C
const webAd3 = speech(12.6, 23);
const browserPcm = join(webAd1, partA, webAd2, partB, webAd3, partC);
const browser = computeFingerprint(browserPcm, { phases: 10 });
const alignment = alignFingerprints(phone, browser);
const SHIFT = 7137;

test("finds how far each part moved, to within 10 ms", () => {
  assert.ok(alignment.coverage > 0.75 && alignment.coverage < 0.85, `coverage ${alignment.coverage}`);
  const at = (phoneMs) => phoneToBrowserMs(alignment, phoneMs) - phoneMs;
  for (const ms of [16_000, 45_000, 74_000, 106_000, 150_000, 194_000]) {
    assert.ok(Math.abs(at(ms) - SHIFT) <= 10, `${ms}: ${at(ms)}`);
  }
  assert.ok(Math.abs(at(200_000) - (SHIFT + 12_600)) <= 10, `C: ${at(200_000)}`);
});

test("moves bleeps, drops the phone's own ads and skips ads the phone never heard", () => {
  const mapped = mapSegments(
    [
      { start_ms: 0, end_ms: 15_000, action: "skip", label: "sponsor read" },
      { start_ms: 30_000, end_ms: 30_400, action: "bleep", label: "word" },
      { start_ms: 75_000, end_ms: 105_000, action: "skip", label: "sponsor read" },
      { start_ms: 80_000, end_ms: 80_300, action: "bleep", label: "word in the phone's ad" },
      { start_ms: 210_000, end_ms: 210_500, action: "mute", label: "word" },
    ],
    alignment
  );
  const words = mapped.filter((s) => s.action !== "skip");
  assert.equal(words.length, 2);
  assert.ok(Math.abs(words[0].start_ms - (30_000 + SHIFT)) <= 10);
  assert.ok(Math.abs(words[1].start_ms - (210_000 + SHIFT + 12_600)) <= 10);

  const near = (a, b) => Math.abs(a - b) <= 250;
  const skips = mapped.filter((s) => s.action === "skip");
  assert.equal(skips.length, 3, JSON.stringify(skips));
  assert.ok(near(skips[0].start_ms, 0) && near(skips[0].end_ms, 22_137), JSON.stringify(skips[0]));
  // Same length as the phone's ad, so nothing moved, but the sound is different.
  assert.ok(near(skips[1].start_ms, 82_137) && near(skips[1].end_ms, 112_137), JSON.stringify(skips[1]));
  assert.ok(near(skips[2].start_ms, 202_137) && near(skips[2].end_ms, 214_737), JSON.stringify(skips[2]));
  assert.equal(skips[2].label, UNCHECKED_LABEL);
});

test("a saved position survives the trip to the browser and back", () => {
  for (const ms of [20_000, 100_000, 120_000, 230_000]) {
    const back = browserToPhoneMs(alignment, phoneToBrowserMs(alignment, ms));
    const expected = ms === 100_000 ? 105_000 : ms; // Inside the phone's ad: the nearest real part.
    assert.ok(Math.abs(back - expected) <= 300, `${ms} -> ${back}`);
  }
  assert.equal(browserToPhoneMs(alignment, 5_000), 0);
});

test("a different episode isn't accepted, even with the same intro", () => {
  const other = computeFingerprint(join(partA, speech(170, 99)), { phases: 10 });
  assert.ok(alignFingerprints(phone, other).coverage < 0.3);
});

test("the same file keeps every segment where it is", () => {
  const segments = [{ start_ms: 100, end_ms: 200, action: "bleep", label: "x" }];
  assert.deepEqual(mapSegments(segments, identicalAlignment()), segments);
});

test("an identical re-download has nothing unchecked", () => {
  const same = alignFingerprints(phone, computeFingerprint(join(phoneAd1, partA, phoneAd2, partB, partC), { phases: 10 }));
  assert.equal(same.pieces.length, 1);
  assert.equal(same.pieces[0].offsetMs, 0);
  assert.deepEqual(same.unchecked, []);
  assert.ok(same.coverage > 0.99);
});
