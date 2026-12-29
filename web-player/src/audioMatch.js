// HushPod Web Player — audio fingerprints (same recipe as the phone and the desktop/cloud worker)
//   16 kHz mono, one frame per 100 ms, 2048-point Hann FFT, 17 log-spaced bands (150..5500 Hz),
//   one 16-bit hash per frame. Checked by shared/fingerprint-test-cases.json in Kotlin, Python and here.

export const SAMPLE_RATE = 16000;
export const HOP_SAMPLES = 1600;
export const FRAME_MS = 100;
export const FFT_SIZE = 2048;
const NUM_BANDS = 17;
const MIN_RMS = 1e-3;

/**
 * Reads a zlib-compressed fingerprint from the phone or the worker.
 * "HPF2" has LSB-first active bits; older headerless files are MSB-first.
 */
export async function parseFingerprintBytes(zlibBytes) {
  const stream = new Blob([zlibBytes]).stream().pipeThrough(new DecompressionStream("deflate"));
  const raw = new Uint8Array(await new Response(stream).arrayBuffer());
  const isV2 = raw.length >= 4 && raw[0] === 0x48 && raw[1] === 0x50 && raw[2] === 0x46 && raw[3] === 0x32;
  const offset = isV2 ? 4 : 0;
  const view = new DataView(raw.buffer, raw.byteOffset, raw.byteLength);
  const nFrames = view.getUint32(offset, true);
  const durationMs = Number(view.getBigUint64(offset + 4, true));
  const hashStart = offset + 12;
  const packedStart = hashStart + nFrames * 2;
  if (raw.length < packedStart + Math.ceil(nFrames / 8)) throw new Error("Fingerprint is cut short");
  const hashes = new Uint16Array(nFrames);
  const active = new Uint8Array(nFrames);
  for (let i = 0; i < nFrames; i++) {
    hashes[i] = view.getUint16(hashStart + i * 2, true);
    const byte = raw[packedStart + (i >>> 3)];
    active[i] = (byte >>> (isV2 ? i & 7 : 7 - (i & 7))) & 1;
  }
  return { version: isV2 ? 2 : 1, durationMs, nFrames, hashes, active };
}

const HANN = new Float64Array(FFT_SIZE);
for (let i = 0; i < FFT_SIZE; i++) HANN[i] = 0.5 * (1 - Math.cos((2 * Math.PI * i) / (FFT_SIZE - 1)));

const BAND_EDGES = new Int32Array(NUM_BANDS + 1);
{
  const ratio = Math.pow(5500 / 150, 1 / NUM_BANDS);
  const maxBin = FFT_SIZE / 2;
  for (let i = 0; i <= NUM_BANDS; i++) {
    let bin = Math.min(maxBin, Math.max(1, Math.round((150 * Math.pow(ratio, i) * FFT_SIZE) / SAMPLE_RATE)));
    if (i > 0 && bin <= BAND_EDGES[i - 1]) bin = Math.min(maxBin, BAND_EDGES[i - 1] + 1);
    BAND_EDGES[i] = bin;
  }
}

const BIT_REV = new Uint16Array(FFT_SIZE);
const TWIDDLE_RE = new Float64Array(FFT_SIZE / 2);
const TWIDDLE_IM = new Float64Array(FFT_SIZE / 2);
{
  const bits = Math.log2(FFT_SIZE);
  for (let i = 0; i < FFT_SIZE; i++) {
    let x = i;
    let y = 0;
    for (let b = 0; b < bits; b++) {
      y = (y << 1) | (x & 1);
      x >>= 1;
    }
    BIT_REV[i] = y;
  }
  for (let i = 0; i < FFT_SIZE / 2; i++) {
    TWIDDLE_RE[i] = Math.cos((-2 * Math.PI * i) / FFT_SIZE);
    TWIDDLE_IM[i] = Math.sin((-2 * Math.PI * i) / FFT_SIZE);
  }
}

function fftInPlace(re, im) {
  for (let i = 0; i < FFT_SIZE; i++) {
    const j = BIT_REV[i];
    if (j > i) {
      let t = re[i];
      re[i] = re[j];
      re[j] = t;
      t = im[i];
      im[i] = im[j];
      im[j] = t;
    }
  }
  for (let size = 2; size <= FFT_SIZE; size <<= 1) {
    const half = size >> 1;
    const stride = FFT_SIZE / size;
    for (let start = 0; start < FFT_SIZE; start += size) {
      for (let k = 0; k < half; k++) {
        const wRe = TWIDDLE_RE[k * stride];
        const wIm = TWIDDLE_IM[k * stride];
        const i0 = start + k;
        const i1 = i0 + half;
        const tRe = wRe * re[i1] - wIm * im[i1];
        const tIm = wRe * im[i1] + wIm * re[i1];
        re[i1] = re[i0] - tRe;
        im[i1] = im[i0] - tIm;
        re[i0] += tRe;
        im[i0] += tIm;
      }
    }
  }
}

/**
 * Fingerprints audio that arrives in pieces, so an hour never has to be in memory at once.
 *
 * `phases` > 1 also makes the frames that start between the normal ones. An ad of any length can
 * shift the rest of the episode by a fraction of a frame, and hashes only agree when both copies
 * start a frame at nearly the same sample. With 10 phases that is never more than 5 ms off.
 */
export class StreamingFingerprinter {
  constructor({ phases = 1 } = {}) {
    if (HOP_SAMPLES % phases !== 0) throw new Error("phases must divide the hop");
    this.phases = phases;
    this.step = HOP_SAMPLES / phases;
    this.totalSamples = 0;
    this._buffer = new Float32Array(0);
    this._hashes = [];
    this._active = [];
    this._previous = Array.from({ length: phases }, () => new Float64Array(NUM_BANDS - 1));
    this._re = new Float64Array(FFT_SIZE);
    this._im = new Float64Array(FFT_SIZE);
  }

  push(samples) {
    this.totalSamples += samples.length;
    const pcm = new Float32Array(this._buffer.length + samples.length);
    pcm.set(this._buffer);
    pcm.set(samples, this._buffer.length);
    let at = 0;
    // Two real signals share one complex FFT.
    while (at + this.step + FFT_SIZE <= pcm.length) {
      this._framePair(pcm, at, at + this.step);
      at += 2 * this.step;
    }
    this._buffer = pcm.slice(at);
  }

  finish() {
    if (this._buffer.length >= FFT_SIZE) this._framePair(this._buffer, 0, -1);
    this._buffer = new Float32Array(0);
    return {
      durationMs: Math.round((this.totalSamples * 1000) / SAMPLE_RATE),
      phases: this.phases,
      nFrames: this._hashes.length,
      hashes: Uint16Array.from(this._hashes),
      active: Uint8Array.from(this._active),
    };
  }

  _framePair(pcm, first, second) {
    const re = this._re;
    const im = this._im;
    let sumA = 0;
    let sumB = 0;
    for (let i = 0; i < FFT_SIZE; i++) {
      const a = pcm[first + i];
      const b = second >= 0 ? pcm[second + i] : 0;
      sumA += a * a;
      sumB += b * b;
      re[i] = a * HANN[i];
      im[i] = b * HANN[i];
    }
    fftInPlace(re, im);
    this._addFrame(sumA, 1);
    if (second >= 0) this._addFrame(sumB, -1);
  }

  _addFrame(sumSq, sign) {
    const re = this._re;
    const im = this._im;
    const frame = this._hashes.length;
    const previous = this._previous[frame % this.phases];
    const isActive = Math.sqrt(sumSq / FFT_SIZE) >= MIN_RMS;
    let hash = 0;
    let lower = 0;
    for (let b = 0; b < NUM_BANDS; b++) {
      const lo = BAND_EDGES[b];
      const hi = BAND_EDGES[b + 1];
      let power = 0;
      for (let k = lo; k < hi; k++) {
        const m = FFT_SIZE - k;
        // sign 1: spectrum of the real part, sign -1: spectrum of the imaginary part.
        const r = sign > 0 ? re[k] + re[m] : im[k] + im[m];
        const q = sign > 0 ? im[k] - im[m] : re[m] - re[k];
        power += (r * r + q * q) / 4;
      }
      const energy = Math.log1p(power / Math.max(1, hi - lo));
      if (b > 0) {
        const diff = energy - lower;
        if (diff - previous[b - 1] > 0) hash |= 1 << (b - 1);
        previous[b - 1] = diff;
      }
      lower = energy;
    }
    this._hashes.push(isActive && frame >= this.phases ? hash : 0);
    this._active.push(isActive ? 1 : 0);
  }
}

export function computeFingerprint(pcm16k, options) {
  const fingerprinter = new StreamingFingerprinter(options);
  fingerprinter.push(pcm16k);
  return fingerprinter.finish();
}
