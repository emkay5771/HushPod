import assert from "node:assert/strict";
import { test } from "node:test";
import { decodeAudio } from "../src/episodeLoader.js";
import { indexMp3, mp3Pieces, readFrameHeader } from "../src/mp3Frames.js";

/** MPEG-1 Layer III, 128 kbit/s: 417 bytes a frame at 44.1 kHz, one more when padded. */
function frame({ rateIndex = 0, padded = false, fill = 0 } = {}) {
  const header = [0xff, 0xfb, 0x90 | (rateIndex << 2) | (padded ? 2 : 0), 0x00];
  const size = readFrameHeader(new Uint8Array([...header, 0]), 0).size;
  const out = new Uint8Array(size).fill(fill);
  out.set(header);
  return out;
}
const join = (...parts) => new Uint8Array(parts.flatMap((p) => [...p]));
const frames = (n, options) => Array.from({ length: n }, () => frame(options));

function id3(length) {
  const tag = new Uint8Array(10 + length).fill(0x20);
  tag.set([0x49, 0x44, 0x33, 4, 0, 0, 0, 0, (length >> 7) & 127, length & 127]);
  return tag;
}

test("reads frame sizes, with and without padding", () => {
  assert.equal(frame().length, 417);
  assert.equal(frame({ padded: true }).length, 418);
  assert.equal(readFrameHeader(new Uint8Array([0xff, 0xfb, 0xf0, 0]), 0), null);
  assert.equal(readFrameHeader(new Uint8Array([0x49, 0x44, 0x33, 4]), 0), null);
});

test("skips a tag in front, and a tag left in the middle where files were joined", () => {
  const index = indexMp3(join(id3(300), ...frames(20), id3(200), ...frames(10, { padded: true })));
  assert.equal(index.offsets.length - 1, 30);
  assert.equal(index.sampleRate, 44100);
  assert.equal(index.offsets[0], 310);
});

test("leaves out a last frame that was cut off", () => {
  const bytes = join(...frames(10));
  assert.equal(indexMp3(bytes.slice(0, bytes.length - 100)).offsets.length - 1, 9);
});

test("a file that isn't MP3, or that changes sample rate, is decoded another way", () => {
  assert.equal(indexMp3(new Uint8Array(5000)), null);
  assert.equal(indexMp3(join(...frames(10), ...frames(10, { rateIndex: 1 }))), null);
});

test("pieces cover the whole episode once, in order, with a few frames of overlap", () => {
  const bytes = join(...frames(100));
  const index = indexMp3(bytes);
  const pieces = [...mp3Pieces(bytes, index, 1, 12)]; // 38 frames a second
  assert.equal(pieces.length, 3);
  assert.equal(pieces[0].startSec, 0);
  for (let i = 1; i < pieces.length; i++) assert.equal(pieces[i].startSec, pieces[i - 1].endSec);
  assert.equal(pieces.at(-1).endSec, (100 * 1152) / 44100);
  assert.deepEqual(pieces.map((p) => p.bytes.length / 417), [38, 38 + 12, 24 + 12]);
  assert.equal(pieces.at(-1).progress, 1);
});

test("pieces keep the player's timing when the decoder drops the silence at the start", async () => {
  const bytes = join(...frames(5000)); // 130.6 seconds, so three pieces
  const { offsets } = indexMp3(bytes);
  const perFrame = (1152 / 44100) * 16000;
  const dropped = 819; // what Chrome leaves out for a file made with LAME
  // Each sample's value is its place in the episode, counted in decoded samples.
  const decoder = async (buffer) => {
    const count = buffer.byteLength / 417;
    const first = calls === 0 ? 0 : Math.min(offsets.length - 1, calls * 2297) - 12;
    calls++;
    const all = Float32Array.from({ length: Math.round(count * perFrame) }, (_, i) => first * perFrame + i);
    const pcm = all.slice(dropped);
    return { numberOfChannels: 1, length: pcm.length, getChannelData: () => pcm };
  };
  let calls = 0;
  let at = 0;
  for await (const { samples } of decodeAudio(bytes, { decoder })) {
    for (const i of [0, samples.length - 1]) assert.ok(Math.abs(samples[i] - (at + i + dropped)) <= 2);
    at += samples.length;
  }
  assert.equal(calls, 3);
  assert.ok(Math.abs(at + dropped - 5000 * perFrame) <= 2);
});
