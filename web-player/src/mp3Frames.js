// HushPod Web Player — splits an MP3 into short pieces that can be decoded one at a time.
// Decoding an hour in one go needs over a gigabyte of memory, which crashes phones and tablets.

const BITRATES = {
  // [version is 1][layer 3], kbit/s
  1: [0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320],
  2: [0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160],
};
const SAMPLE_RATES = { 3: [44100, 48000, 32000], 2: [22050, 24000, 16000], 0: [11025, 12000, 8000] };

/** Reads one Layer III frame header, or returns null. */
export function readFrameHeader(bytes, at) {
  if (at + 4 > bytes.length || bytes[at] !== 0xff || (bytes[at + 1] & 0xe0) !== 0xe0) return null;
  const version = (bytes[at + 1] >> 3) & 3; // 3: MPEG-1, 2: MPEG-2, 0: MPEG-2.5
  const layer = (bytes[at + 1] >> 1) & 3;
  const bitrateIndex = bytes[at + 2] >> 4;
  const rateIndex = (bytes[at + 2] >> 2) & 3;
  if (version === 1 || layer !== 1 || bitrateIndex === 0 || bitrateIndex === 15 || rateIndex === 3) return null;
  const sampleRate = SAMPLE_RATES[version][rateIndex];
  const samples = version === 3 ? 1152 : 576;
  const kbps = BITRATES[version === 3 ? 1 : 2][bitrateIndex];
  const padding = (bytes[at + 2] >> 1) & 1;
  const size = Math.floor(((samples / 8) * kbps * 1000) / sampleRate) + padding;
  return { size, samples, sampleRate };
}

/** Byte offsets of every frame, or null if this isn't a plain MP3. */
export function indexMp3(bytes) {
  let at = 0;
  if (bytes[0] === 0x49 && bytes[1] === 0x44 && bytes[2] === 0x33) {
    at = 10 + ((bytes[6] & 127) << 21) + ((bytes[7] & 127) << 14) + ((bytes[8] & 127) << 7) + (bytes[9] & 127);
  }
  const limit = Math.min(bytes.length, at + 65536);
  // Three headers in a row, so a stray 0xFF in a picture isn't taken for audio.
  const isStart = (i) => {
    for (let n = 0; n < 3; n++) {
      const h = readFrameHeader(bytes, i);
      if (!h) return false;
      i += h.size;
    }
    return true;
  };
  while (at < limit && !isStart(at)) at++;
  if (at >= limit) return null;

  const { sampleRate, samples } = readFrameHeader(bytes, at);
  const offsets = [];
  while (at < bytes.length) {
    const header = readFrameHeader(bytes, at);
    if (header && header.sampleRate === sampleRate) {
      if (at + header.size > bytes.length) break;
      offsets.push(at);
      at += header.size;
      continue;
    }
    // Hosts join files when they insert ads, which can leave tags in the middle.
    let next = at + 1;
    while (next < bytes.length && !isStart(next)) next++;
    if (next >= bytes.length) break;
    const h = readFrameHeader(bytes, next);
    if (h.sampleRate !== sampleRate) return null;
    at = next;
  }
  offsets.push(at);
  return { offsets, sampleRate, samples };
}

/**
 * Pieces to decode in order: { bytes, samples, seconds }. Each has a few extra frames in front,
 * because MP3 frames borrow data from the ones before. Keep only the last `seconds` of each.
 */
export function* mp3Pieces(bytes, index, pieceSeconds = 60, extraFrames = 12) {
  const { offsets, sampleRate, samples } = index;
  const count = offsets.length - 1;
  const perPiece = Math.max(1, Math.round((pieceSeconds * sampleRate) / samples));
  for (let from = 0; from < count; from += perPiece) {
    const to = Math.min(count, from + perPiece);
    yield {
      bytes: bytes.slice(offsets[Math.max(0, from - extraFrames)], offsets[to]),
      startSec: (from * samples) / sampleRate,
      endSec: (to * samples) / sampleRate,
      isFirst: from === 0,
      progress: to / count,
    };
  }
}
