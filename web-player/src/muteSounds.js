// The sounds that can cover a word. The phone sends the name of the one it uses; these are the same
// ones, so an episode sounds alike in both places.

/** The free tones, with the numbers the phone uses (BleepTone.kt). Each partial is [Hz, level]. */
export const TONES = {
  soft: { partials: [[620, 0.11]], fadeSec: 0.02 },
  warm: { name: "Warm boop", partials: [[440, 0.12 / 1.3], [880, (0.28 * 0.12) / 1.3], [1320, (0.1 * 0.12) / 1.3]], fadeSec: 0.025 },
  classic: { name: "Classic bleep", partials: [[1000, 0.34]], fadeSec: 0.008 },
};

/** Recorded sounds, in the sounds folder under these names. */
export const RECORDED = {
  quack: "Quack",
  drop: "Water drop",
  glass: "Glass",
  pluck: "Pluck",
  drum: "Drum",
  dial: "Dial turn",
  static: "Radio static",
  chord: "Warm chord",
};

/** The soft tone stands in for anything this page doesn't have: an older app, a newer one, or the person's own sound. */
export function knownSound(id) {
  return Object.hasOwn(TONES, id ?? "") || Object.hasOwn(RECORDED, id ?? "") ? id : "soft";
}

/** What the phone calls it, or null for the usual bleep. */
export const soundName = (id) => RECORDED[knownSound(id)] ?? TONES[knownSound(id)].name ?? null;

export const soundUrl = (id) => new URL(`../sounds/${id}.wav`, import.meta.url);

/** Reads a recorded sound. Doing it offline works before the first click, when a page may not play anything yet. */
export async function readSound(id) {
  const resp = await fetch(soundUrl(id));
  if (!resp.ok) throw new Error(`${id}: ${resp.status}`);
  const Offline = window.OfflineAudioContext || window.webkitOfflineAudioContext;
  return new Offline(1, 1, 44100).decodeAudioData(await resp.arrayBuffer());
}
