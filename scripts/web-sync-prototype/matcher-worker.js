// HushPod Phase 0 Prototype — In-Browser Fingerprint & DAI Alignment Web Worker
// Matches AudioFingerprinter.kt & desktop-worker/hushpod_worker/fingerprint.py:
//   SAMPLE_RATE = 16000, HOP_SAMPLES = 1600 (100 ms), FFT_SIZE = 2048, 17 log-spaced bands (150..5500 Hz)

const SAMPLE_RATE = 16000;
const HOP_SAMPLES = 1600;
const FRAME_MS = 100;
const FFT_SIZE = 2048;
const NUM_BANDS = 17;
const MIN_RMS = 1e-3;
const MAX_HAMMING_DIST = 3;
const MIN_MATCH_FRAMES = 60; // 6.0 seconds
const MIN_ANCHOR_VOTES = 12;

// Precompute Hann window
const HANN = new Float32Array(FFT_SIZE);
for (let i = 0; i < FFT_SIZE; i++) {
  HANN[i] = 0.5 * (1 - Math.cos((2 * Math.PI * i) / (FFT_SIZE - 1)));
}

// Precompute log-spaced band bin edges (150..5500 Hz)
const BAND_EDGES = new Int32Array(NUM_BANDS + 1);
{
  const fMin = 150.0;
  const fMax = 5500.0;
  const ratio = Math.pow(fMax / fMin, 1.0 / NUM_BANDS);
  const maxBin = FFT_SIZE / 2;
  for (let i = 0; i <= NUM_BANDS; i++) {
    const freq = fMin * Math.pow(ratio, i);
    let bin = Math.round((freq * FFT_SIZE) / SAMPLE_RATE);
    if (bin < 1) bin = 1;
    if (bin > maxBin) bin = maxBin;
    if (i > 0 && bin <= BAND_EDGES[i - 1]) bin = Math.min(maxBin, BAND_EDGES[i - 1] + 1);
    BAND_EDGES[i] = bin;
  }
}

// Precompute bit-reversal & twiddle factors for radix-2 Cooley-Tukey FFT (2048)
const BIT_REV = new Uint16Array(FFT_SIZE);
{
  const bits = Math.log2(FFT_SIZE);
  for (let i = 0; i < FFT_SIZE; i++) {
    let x = i, y = 0;
    for (let b = 0; b < bits; b++) {
      y = (y << 1) | (x & 1);
      x >>= 1;
    }
    BIT_REV[i] = y;
  }
}

function fftInPlace(re, im) {
  for (let i = 0; i < FFT_SIZE; i++) {
    const j = BIT_REV[i];
    if (j > i) {
      let t = re[i]; re[i] = re[j]; re[j] = t;
      t = im[i]; im[i] = im[j]; im[j] = t;
    }
  }
  for (let size = 2; size <= FFT_SIZE; size <<= 1) {
    const half = size >> 1;
    const step = (-2 * Math.PI) / size;
    const wStepRe = Math.cos(step);
    const wStepIm = Math.sin(step);
    for (let start = 0; start < FFT_SIZE; start += size) {
      let wRe = 1.0, wIm = 0.0;
      for (let k = 0; k < half; k++) {
        const i0 = start + k;
        const i1 = i0 + half;
        const tRe = wRe * re[i1] - wIm * im[i1];
        const tIm = wRe * im[i1] + wIm * re[i1];
        re[i1] = re[i0] - tRe;
        im[i1] = im[i0] - tIm;
        re[i0] += tRe;
        im[i0] += tIm;
        const nextRe = wRe * wStepRe - wIm * wStepIm;
        wIm = wRe * wStepIm + wIm * wStepRe;
        wRe = nextRe;
      }
    }
  }
}

function popcount16(x) {
  x &= 0xffff;
  x = x - ((x >>> 1) & 0x5555);
  x = (x & 0x3333) + ((x >>> 2) & 0x3333);
  return (((x + (x >>> 4)) & 0x0f0f) * 0x0101) >>> 8;
}

function computeFingerprint(pcm16k) {
  const t0 = performance.now();
  const nFrames = pcm16k.length < FFT_SIZE ? 0 : 1 + Math.floor((pcm16k.length - FFT_SIZE) / HOP_SAMPLES);
  const hashes = new Uint16Array(nFrames);
  const active = new Uint8Array(nFrames);

  const re = new Float32Array(FFT_SIZE);
  const im = new Float32Array(FFT_SIZE);
  const prevFreqDiff = new Float32Array(NUM_BANDS - 1);
  const bandEnergy = new Float32Array(NUM_BANDS);

  for (let f = 0; f < nFrames; f++) {
    const offset = f * HOP_SAMPLES;
    let sumSq = 0;
    for (let i = 0; i < FFT_SIZE; i++) {
      const s = pcm16k[offset + i];
      sumSq += s * s;
      re[i] = s * HANN[i];
      im[i] = 0;
    }
    const rms = Math.sqrt(sumSq / FFT_SIZE);
    active[f] = rms >= MIN_RMS ? 1 : 0;

    fftInPlace(re, im);

    for (let b = 0; b < NUM_BANDS; b++) {
      const lo = BAND_EDGES[b];
      const hi = BAND_EDGES[b + 1];
      let pSum = 0;
      for (let k = lo; k < hi; k++) {
        pSum += re[k] * re[k] + im[k] * im[k];
      }
      bandEnergy[b] = Math.log1p(pSum / Math.max(1, hi - lo));
    }

    let hash = 0;
    for (let b = 0; b < NUM_BANDS - 1; b++) {
      const freqDiff = bandEnergy[b + 1] - bandEnergy[b];
      if (f > 0 && freqDiff - prevFreqDiff[b] > 0) {
        hash |= 1 << b;
      }
      prevFreqDiff[b] = freqDiff;
    }
    hashes[f] = hash;
  }

  return {
    durationMs: Math.round((pcm16k.length * 1000) / SAMPLE_RATE),
    nFrames,
    hashes,
    active,
    fpMs: Math.round(performance.now() - t0)
  };
}

// Find aligned continuous runs between reference (phone) and target (browser) fingerprints
function matchFingerprints(refFp, targetFp) {
  const t0 = performance.now();
  const index = new Map();
  for (let i = 0; i < refFp.nFrames; i++) {
    if (!refFp.active[i]) continue;
    const h = refFp.hashes[i];
    let list = index.get(h);
    if (!list) {
      list = [];
      index.set(h, list);
    }
    list.push(i);
  }

  // Vote on lag = targetFrame - refFrame
  const lagVotes = new Map();
  for (let j = 0; j < targetFp.nFrames; j++) {
    if (!targetFp.active[j]) continue;
    const refs = index.get(targetFp.hashes[j]);
    if (!refs || refs.length > 24) continue;
    for (let k = 0; k < refs.length; k++) {
      const lag = j - refs[k];
      lagVotes.set(lag, (lagVotes.get(lag) || 0) + 1);
    }
  }

  // Candidate lags sorted by vote count
  const candidateLags = Array.from(lagVotes.entries())
    .filter(([, v]) => v >= MIN_ANCHOR_VOTES)
    .sort((a, b) => b[1] - a[1])
    .slice(0, 12)
    .map(([lag]) => lag);

  // Extract continuous aligned runs for each candidate lag
  const segments = [];
  for (const lag of candidateLags) {
    const startRef = Math.max(0, -lag);
    const endRef = Math.min(refFp.nFrames, targetFp.nFrames - lag);
    let runStart = -1;
    let gap = 0;
    let lastMatch = -1;

    for (let i = startRef; i < endRef; i++) {
      const j = i + lag;
      const ok = refFp.active[i] && targetFp.active[j] &&
        popcount16(refFp.hashes[i] ^ targetFp.hashes[j]) <= MAX_HAMMING_DIST;

      if (ok) {
        if (runStart < 0) runStart = i;
        lastMatch = i;
        gap = 0;
      } else if (runStart >= 0) {
        gap++;
        if (gap > 4) {
          const len = lastMatch - runStart + 1;
          if (len >= MIN_MATCH_FRAMES) {
            segments.push({
              refStartMs: runStart * FRAME_MS,
              refEndMs: (lastMatch + 1) * FRAME_MS,
              targetStartMs: (runStart + lag) * FRAME_MS,
              targetEndMs: (lastMatch + 1 + lag) * FRAME_MS,
              offsetMs: lag * FRAME_MS,
              frames: len
            });
          }
          runStart = -1;
          gap = 0;
        }
      }
    }
    if (runStart >= 0) {
      const len = lastMatch - runStart + 1;
      if (len >= MIN_MATCH_FRAMES) {
        segments.push({
          refStartMs: runStart * FRAME_MS,
          refEndMs: (lastMatch + 1) * FRAME_MS,
          targetStartMs: (runStart + lag) * FRAME_MS,
          targetEndMs: (lastMatch + 1 + lag) * FRAME_MS,
          offsetMs: lag * FRAME_MS,
          frames: len
        });
      }
    }
  }

  segments.sort((a, b) => a.refStartMs - b.refStartMs);
  return {
    segments,
    candidateLagCount: candidateLags.length,
    matchMs: Math.round(performance.now() - t0)
  };
}

self.onmessage = (e) => {
  const { type } = e.data;

  if (type === 'synthetic') {
    // Generate 1 hour of deterministic pseudo-speech signal (16 kHz mono = 57.6M samples)
    // Simulate a 30s pre-roll swap + 45s mid-roll ad inserted at 30:00
    const seconds = e.data.seconds || 3600;
    const n = seconds * SAMPLE_RATE;
    const genStart = performance.now();
    const refPcm = new Float32Array(n);
    let seed = 1337;
    for (let i = 0; i < n; i++) {
      seed = (seed * 1664525 + 1013904223) >>> 0;
      const noise = ((seed & 0xffff) / 32768 - 1) * 0.25;
      refPcm[i] = noise * (0.4 + 0.6 * Math.abs(Math.sin(i * 0.0007)));
    }

    const preRollShift = 15 * SAMPLE_RATE; // +15s longer pre-roll in browser
    const midRollAt = Math.floor(seconds / 2) * SAMPLE_RATE;
    const midRollLen = 45 * SAMPLE_RATE; // +45s new mid-roll inserted in browser
    const targetPcm = new Float32Array(n + preRollShift + midRollLen);

    // Pre-roll filler
    for (let i = 0; i < preRollShift; i++) {
      targetPcm[i] = Math.sin(i * 0.08) * 0.2;
    }
    // First half copied
    targetPcm.set(refPcm.subarray(0, midRollAt), preRollShift);
    // Mid-roll filler
    for (let i = 0; i < midRollLen; i++) {
      targetPcm[preRollShift + midRollAt + i] = Math.cos(i * 0.11) * 0.2;
    }
    // Second half copied
    targetPcm.set(refPcm.subarray(midRollAt), preRollShift + midRollAt + midRollLen);
    const genMs = Math.round(performance.now() - genStart);

    const refFp = computeFingerprint(refPcm);
    const targetFp = computeFingerprint(targetPcm);
    const match = matchFingerprints(refFp, targetFp);

    self.postMessage({
      type: 'result',
      mode: 'synthetic',
      seconds,
      genMs,
      refFp: { nFrames: refFp.nFrames, fpMs: refFp.fpMs, durationMs: refFp.durationMs },
      targetFp: { nFrames: targetFp.nFrames, fpMs: targetFp.fpMs, durationMs: targetFp.durationMs },
      match
    });
    return;
  }

  if (type === 'compare') {
    const { refPcm, targetPcm } = e.data;
    const refFp = computeFingerprint(refPcm);
    const targetFp = computeFingerprint(targetPcm);
    const match = matchFingerprints(refFp, targetFp);
    self.postMessage({
      type: 'result',
      mode: 'compare',
      refFp: { nFrames: refFp.nFrames, fpMs: refFp.fpMs, durationMs: refFp.durationMs },
      targetFp: { nFrames: targetFp.nFrames, fpMs: targetFp.fpMs, durationMs: targetFp.durationMs },
      match
    });
  }
};
