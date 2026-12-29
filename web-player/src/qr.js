// Minimal zero-dependency QR Code SVG generator (Byte mode, ECC Level L, Versions 1..10).
// Supports pairing payloads up to 271 UTF-8 bytes (our link is about 110 bytes, which is Version 6).

const CAPACITY_L = [0, 17, 32, 53, 78, 106, 134, 154, 192, 230, 271];
const ECC_CODEWORDS_L = [0, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18];
const NUM_BLOCKS_L = [0, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4];
const ALIGN_POS = [
  [],
  [],
  [6, 18],
  [6, 22],
  [6, 26],
  [6, 30],
  [6, 34],
  [6, 22, 38],
  [6, 24, 42],
  [6, 26, 46],
  [6, 28, 50],
];

const GF_EXP = new Uint8Array(512);
const GF_LOG = new Uint8Array(256);
(() => {
  let x = 1;
  for (let i = 0; i < 255; i++) {
    GF_EXP[i] = x;
    GF_LOG[x] = i;
    x <<= 1;
    if (x & 0x100) x ^= 0x11d;
  }
  for (let i = 255; i < 512; i++) GF_EXP[i] = GF_EXP[i - 255];
})();

function gfMul(a, b) {
  return a === 0 || b === 0 ? 0 : GF_EXP[GF_LOG[a] + GF_LOG[b]];
}

function rsGeneratorPoly(degree) {
  let poly = [1];
  for (let i = 0; i < degree; i++) {
    const next = new Array(poly.length + 1).fill(0);
    for (let j = 0; j < poly.length; j++) {
      next[j] ^= poly[j];
      next[j + 1] ^= gfMul(poly[j], GF_EXP[i]);
    }
    poly = next;
  }
  return poly;
}

function rsRemainder(data, degree) {
  const gen = rsGeneratorPoly(degree);
  const res = new Uint8Array(degree);
  for (const byte of data) {
    const factor = byte ^ res[0];
    res.copyWithin(0, 1);
    res[degree - 1] = 0;
    for (let i = 0; i < degree; i++) {
      res[i] ^= gfMul(gen[i + 1], factor);
    }
  }
  return res;
}

function chooseVersion(byteLen) {
  for (let v = 1; v <= 10; v++) {
    if (byteLen <= CAPACITY_L[v]) return v;
  }
  throw new Error(`QR payload too long (${byteLen} bytes, max 271)`);
}

function encodeData(bytes, version) {
  const totalData = (CAPACITY_L[version] + (version >= 10 ? 3 : 2)) * 1;
  // Recompute exact total data codewords from matrix module count
  const size = 17 + 4 * version;
  const dataCodewordsPerBlock = (() => {
    const blocks = NUM_BLOCKS_L[version];
    const ec = ECC_CODEWORDS_L[version];
    const maxData = getTotalDataCodewords(version);
    const shortLen = Math.floor(maxData / blocks);
    const longBlocks = maxData % blocks;
    return { blocks, ec, maxData, shortLen, longBlocks };
  })();

  const bits = [];
  const pushBits = (val, len) => {
    for (let i = len - 1; i >= 0; i--) bits.push((val >>> i) & 1);
  };
  pushBits(0b0100, 4); // Byte mode
  pushBits(bytes.length, version >= 10 ? 16 : 8);
  for (const b of bytes) pushBits(b, 8);

  const maxBits = dataCodewordsPerBlock.maxData * 8;
  for (let i = 0; i < 4 && bits.length < maxBits; i++) bits.push(0);
  while (bits.length % 8 !== 0) bits.push(0);
  const codewords = [];
  for (let i = 0; i < bits.length; i += 8) {
    let cw = 0;
    for (let j = 0; j < 8; j++) cw = (cw << 1) | bits[i + j];
    codewords.push(cw);
  }
  const pad = [0xec, 0x11];
  let pi = 0;
  while (codewords.length < dataCodewordsPerBlock.maxData) {
    codewords.push(pad[pi++ & 1]);
  }
  void totalData;
  void size;

  const { blocks, ec, shortLen, longBlocks } = dataCodewordsPerBlock;
  const dataBlocks = [];
  const ecBlocks = [];
  let offset = 0;
  for (let b = 0; b < blocks; b++) {
    const len = shortLen + (b >= blocks - longBlocks ? 1 : 0);
    const slice = codewords.slice(offset, offset + len);
    offset += len;
    dataBlocks.push(slice);
    ecBlocks.push(rsRemainder(slice, ec));
  }

  const out = [];
  const maxDataLen = shortLen + (longBlocks > 0 ? 1 : 0);
  for (let i = 0; i < maxDataLen; i++) {
    for (let b = 0; b < blocks; b++) {
      if (i < dataBlocks[b].length) out.push(dataBlocks[b][i]);
    }
  }
  for (let i = 0; i < ec; i++) {
    for (let b = 0; b < blocks; b++) out.push(ecBlocks[b][i]);
  }
  return out;
}

function getTotalDataCodewords(version) {
  const size = 17 + 4 * version;
  let total = size * size;
  total -= 3 * 64; // finders + separators
  total -= 2 * (size - 16); // timing
  total -= 31; // format info + dark module
  if (version >= 7) total -= 36; // version info
  const align = ALIGN_POS[version];
  if (align.length > 0) {
    const count = align.length * align.length - 3;
    total -= count * 25;
    if (align.length >= 3) total += (align.length - 2) * 2 * 5;
  }
  return Math.floor(total / 8) - NUM_BLOCKS_L[version] * ECC_CODEWORDS_L[version];
}

function createMatrix(version) {
  const size = 17 + 4 * version;
  const mod = Array.from({ length: size }, () => new Int8Array(size)); // 0=empty, 1=white, 2=black
  const func = Array.from({ length: size }, () => new Uint8Array(size));
  const setFunc = (r, c, dark) => {
    mod[r][c] = dark ? 2 : 1;
    func[r][c] = 1;
  };
  const placeFinder = (tr, tc) => {
    for (let r = -1; r <= 7; r++) {
      for (let c = -1; c <= 7; c++) {
        const rr = tr + r;
        const cc = tc + c;
        if (rr < 0 || rr >= size || cc < 0 || cc >= size) continue;
        const dark =
          r >= 0 && r <= 6 && c >= 0 && c <= 6 &&
          (r === 0 || r === 6 || c === 0 || c === 6 || (r >= 2 && r <= 4 && c >= 2 && c <= 4));
        setFunc(rr, cc, dark);
      }
    }
  };
  placeFinder(0, 0);
  placeFinder(0, size - 7);
  placeFinder(size - 7, 0);

  for (let i = 8; i < size - 8; i++) {
    setFunc(6, i, i % 2 === 0);
    setFunc(i, 6, i % 2 === 0);
  }
  setFunc(size - 8, 8, true);

  const align = ALIGN_POS[version];
  for (let i = 0; i < align.length; i++) {
    for (let j = 0; j < align.length; j++) {
      const r0 = align[i];
      const c0 = align[j];
      if (func[r0][c0]) continue;
      for (let dr = -2; dr <= 2; dr++) {
        for (let dc = -2; dc <= 2; dc++) {
          setFunc(r0 + dr, c0 + dc, Math.max(Math.abs(dr), Math.abs(dc)) !== 1);
        }
      }
    }
  }

  // Reserve format info cells
  for (let i = 0; i <= 8; i++) {
    if (!func[8][i]) setFunc(8, i, false);
    if (!func[i][8]) setFunc(i, 8, false);
  }
  for (let i = size - 8; i < size; i++) {
    setFunc(8, i, false);
    setFunc(i, 8, false);
  }
  return { size, mod, func, setFunc };
}

function writeFormatInfo(m, mask) {
  const { size, setFunc } = m;
  const data = (0b01 << 3) | mask; // ECC L = 01
  let rem = data << 10;
  for (let i = 4; i >= 0; i--) {
    if (rem & (1 << (i + 10))) rem ^= 0x537 << i;
  }
  const bits = ((data << 10) | rem) ^ 0x5412;
  const getBit = (i) => ((bits >>> i) & 1) === 1;
  for (let i = 0; i <= 5; i++) setFunc(i, 8, getBit(i));
  setFunc(7, 8, getBit(6));
  setFunc(8, 8, getBit(7));
  setFunc(8, 7, getBit(8));
  for (let i = 9; i < 15; i++) setFunc(8, 14 - i, getBit(i));
  for (let i = 0; i < 8; i++) setFunc(8, size - 1 - i, getBit(i));
  for (let i = 8; i < 15; i++) setFunc(size - 15 + i, 8, getBit(i));
  setFunc(size - 8, 8, true); // always dark
}

export function renderQrSvg(text, { margin = 2, sizePx = 192 } = {}) {
  const bytes = new TextEncoder().encode(String(text));
  const version = chooseVersion(bytes.length);
  const codewords = encodeData(bytes, version);
  const m = createMatrix(version);
  const { size, mod, func } = m;

  // Place data bits in zig-zag columns (mask 0: (r + c) % 2 === 0)
  const mask = 0;
  let bitIdx = 0;
  const totalBits = codewords.length * 8;
  for (let right = size - 1; right >= 1; right -= 2) {
    if (right === 6) right = 5;
    for (let vert = 0; vert < size; vert++) {
      const upward = ((right + 1) & 2) === 0;
      const r = upward ? size - 1 - vert : vert;
      for (let j = 0; j < 2; j++) {
        const c = right - j;
        if (func[r][c]) continue;
        let dark = false;
        if (bitIdx < totalBits) {
          dark = ((codewords[bitIdx >>> 3] >>> (7 - (bitIdx & 7))) & 1) === 1;
          bitIdx++;
        }
        if ((r + c) % 2 === 0) dark = !dark;
        mod[r][c] = dark ? 2 : 1;
      }
    }
  }
  writeFormatInfo(m, mask);

  const dim = size + margin * 2;
  const parts = [`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${dim} ${dim}" width="${sizePx}" height="${sizePx}" shape-rendering="crispEdges" role="img" aria-label="QR code to link this browser">`];
  parts.push(`<rect width="${dim}" height="${dim}" fill="#ffffff"/>`);
  let d = "";
  for (let r = 0; r < size; r++) {
    for (let c = 0; c < size; c++) {
      if (mod[r][c] === 2) d += `M${c + margin},${r + margin}h1v1h-1z`;
    }
  }
  parts.push(`<path d="${d}" fill="#0e1415"/></svg>`);
  return parts.join("");
}
