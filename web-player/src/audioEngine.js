// HushPod Web Player — Web Audio Lookahead Filtering Engine (Fixed per #10)
// - Uses GainNode for volume ducking (10% level, 5 ms fade) because iOS Safari ignores audio.volume.
// - Cancels and reschedules all fades/bleeps on seek, pause, buffering, or playbackRate change.
// - Immediately mutes if playback starts or seeks inside a filtered word.
// - Scales scheduled delays by audio.playbackRate.
// - Enforces the safety rule: never auto-play unready/unscanned audio unless user opts in.

import { knownSound, readSound, TONES } from "./muteSounds.js";

const FADE_SEC = 0.005;
const DUCK_LEVEL = 0.1;
const LOOKAHEAD_SEC = 0.25;
/** Browsers slow timers to about once a second in a background tab, so look further ahead there. */
const HIDDEN_LOOKAHEAD_SEC = 2.5;

const MERGE_GAP_MS = 40;

function actionStrength(action) {
  if (action === "volume_duck") return 1;
  if (action === "bleep") return 2;
  if (action === "mute") return 3;
  return 4;
}

export function mergeWordSegments(segments) {
  const skipSegs = [];
  const wordSegs = [];
  for (const s of segments || []) {
    if (s.action === "skip" || s.action === "micro_skip") skipSegs.push(s);
    else wordSegs.push(s);
  }
  wordSegs.sort((a, b) => a.start_ms - b.start_ms);
  const merged = [];
  for (const seg of wordSegs) {
    const prev = merged[merged.length - 1];
    if (prev && seg.start_ms <= prev.end_ms + MERGE_GAP_MS) {
      prev.end_ms = Math.max(prev.end_ms, seg.end_ms);
      if (actionStrength(seg.action) > actionStrength(prev.action)) {
        prev.action = seg.action;
      }
    } else {
      merged.push({ ...seg });
    }
  }
  return [...skipSegs, ...merged].sort((a, b) => a.start_ms - b.start_ms);
}

export class HushAudioEngine {
  constructor(audioEl, { onSkip, onStateChange, onError, loadSound = readSound } = {}) {
    this.audio = audioEl;
    this.onSkip = onSkip || (() => {});
    this.onStateChange = onStateChange || (() => {});
    this.onError = onError || (() => {});
    this.ctx = null;
    this.gainNode = null;
    this.source = null;
    /** The last stop before the speakers, for the show and the bleeps alike. */
    this.outNode = null;
    this.volume = 1;
    this.muted = false;
    this.segments = [];
    this.skipAds = true;
    this.filterWords = true;
    this.wordMode = "match"; // match | bleep | mute | volume_duck
    this.allowUnfiltered = false;
    this.filterState = "unscanned"; // matched | preparing | unscanned | unfiltered | error
    this.hasAudio = false;
    /** True once this episode has actually played, so an unopened one never overwrites a saved position. */
    this.hasStarted = false;
    this.lastTimeSec = 0;
    this._episodeNumber = 0;
    this.lastSkipStartSec = null;
    this.undoBypassIndex = null;
    this._timer = null;
    this._scheduledBleeps = new Set();
    this._activeSounds = new Set();
    this.muteSound = "soft";
    this._loadSound = loadSound;
    this._recorded = new Map();

    // Fix #10: Cancel schedule on seek/pause/ratechange/waiting, and pause timer while buffering.
    for (const ev of ["seeking", "seeked", "ratechange", "pause"]) {
      this.audio.addEventListener(ev, () => this.resetSchedule());
    }
    this.audio.addEventListener("waiting", () => {
      this.resetSchedule();
      this._stopScheduler();
    });
    this.audio.addEventListener("playing", () => {
      this._tick();
      this._startScheduler();
    });
    this.audio.addEventListener("timeupdate", () => {
      this.lastTimeSec = this.audio.currentTime;
      this._tick();
    });
    // Fix #32: never leave "Filtered" showing if audio fails to load.
    this.audio.addEventListener("error", () => {
      if (!this.hasAudio) return; // Left over from the previous episode.
      this.resetSchedule();
      this._stopScheduler();
      this.filterState = "error";
      this.onStateChange("error");
      this.onError("This episode couldn't be loaded. Choose it again to retry.");
    });
  }

  ensureGraph() {
    if (this.ctx) return;
    const AudioCtx = window.AudioContext || window.webkitAudioContext;
    this.ctx = new AudioCtx();
    this.gainNode = this.ctx.createGain();
    this.gainNode.gain.value = 1.0;
    this.source = this.ctx.createMediaElementSource(this.audio);
    this.source.connect(this.gainNode);
    this.outNode = this.ctx.createGain();
    this.outNode.gain.value = this.muted ? 0 : this.volume;
    this.gainNode.connect(this.outNode);
    this.outNode.connect(this.ctx.destination);
  }

  /** Don't use the audio element's own volume: the bleeps don't go through it, and iPhones ignore it. */
  setVolume(volume, muted = false) {
    this.volume = Math.max(0, Math.min(1, volume));
    this.muted = muted;
    if (!this.outNode) return;
    const gain = this.outNode.gain;
    gain.cancelScheduledValues(this.ctx.currentTime);
    gain.setTargetAtTime(muted ? 0 : this.volume, this.ctx.currentTime, 0.01); // A short fade, so it doesn't click.
  }

  setFilterPrefs({ skipAds, filterWords, wordMode } = {}) {
    if (typeof skipAds === "boolean") this.skipAds = skipAds;
    if (typeof filterWords === "boolean") this.filterWords = filterWords;
    if (wordMode === "match" || wordMode === "bleep" || wordMode === "mute" || wordMode === "volume_duck") {
      this.wordMode = wordMode;
    }
    this.resetSchedule();
    if (!this.audio.paused) this._tick();
  }

  /** The sound the phone covers words with. It plays when words are filtered the same way as there. */
  async setMuteSound(id) {
    const sound = knownSound(id);
    if (sound !== this.muteSound) {
      this.muteSound = sound;
      this.resetSchedule();
      if (!this.audio.paused) this._tick();
    }
    if (TONES[sound] || this._recorded.has(sound)) return;
    this._recorded.set(sound, null); // Being read. The soft tone plays until it's here.
    try {
      this._recorded.set(sound, await this._loadSound(sound));
    } catch {
      this._recorded.delete(sound); // Tried again after the next sync.
    }
  }

  /** Covers a word from [startAt] for [durSec]. Recorded sounds repeat until the word ends, like on the phone. */
  _coverWord(startAt, durSec, inside) {
    const sound = this.wordMode === "match" ? this.muteSound : "soft";
    const recorded = this._recorded.get(sound);
    const tone = TONES[sound] ?? TONES.soft;
    const fade = Math.min(recorded ? FADE_SEC : tone.fadeSec, durSec / 2);
    const level = this.ctx.createGain();
    let source;
    if (recorded) {
      source = this.ctx.createBufferSource();
      source.buffer = recorded;
      source.loop = true;
    } else {
      source = this.ctx.createOscillator();
      const base = tone.partials[0][0];
      const sines = new Float32Array(1 + tone.partials.at(-1)[0] / base);
      for (const [hz, amount] of tone.partials) sines[hz / base] = amount;
      source.setPeriodicWave(this.ctx.createPeriodicWave(new Float32Array(sines.length), sines, { disableNormalization: true }));
      source.frequency.value = base;
    }
    level.gain.setValueAtTime(inside ? 1 : 0, startAt);
    if (!inside) level.gain.linearRampToValueAtTime(1, startAt + fade);
    level.gain.setValueAtTime(1, startAt + durSec - fade);
    level.gain.linearRampToValueAtTime(0, startAt + durSec);
    source.connect(level).connect(this.outNode);
    this._activeSounds.add(source);
    source.onended = () => this._activeSounds.delete(source);
    source.start(startAt);
    source.stop(startAt + durSec + 0.02);
  }

  resetSchedule() {
    this._scheduledBleeps.clear();
    if (this.gainNode && this.ctx) {
      this.gainNode.gain.cancelScheduledValues(this.ctx.currentTime);
      this.gainNode.gain.setValueAtTime(1.0, this.ctx.currentTime);
    }
    for (const sound of this._activeSounds) {
      try { sound.stop(); } catch {}
    }
    this._activeSounds.clear();
  }

  setEpisode({ src, segments = [], state = "matched", title = "", artist = "", artwork = "" }) {
    this._episodeNumber += 1;
    // Fix #32: always stop the previous episode first. Otherwise it keeps playing, without its
    // bleeps, under the new title.
    this.hasAudio = false;
    this.audio.pause();
    this._stopScheduler();
    this.resetSchedule();
    this.audio.removeAttribute("src");
    this.audio.load();

    this.segments = mergeWordSegments(segments);
    // Fix #11: never mark an episode "matched" if it has no playable audio source.
    this.filterState = !src && state === "matched" ? "unscanned" : state;
    this.allowUnfiltered = false;
    this.hasStarted = false;
    this.lastTimeSec = 0;
    this.lastSkipStartSec = null;
    this.undoBypassIndex = null;
    if (src) {
      this.audio.src = src;
      this.hasAudio = true;
    }
    this._updateMediaSession({ title, artist, artwork });
    this.onStateChange(this.filterState);
  }

  /** Sets where playback begins, now or as soon as the audio's length is known. */
  startAt(seconds) {
    if (!(seconds > 0)) return;
    const episode = this._episodeNumber;
    this.lastTimeSec = seconds;
    const seek = () => {
      if (episode !== this._episodeNumber) return;
      const end = Number.isFinite(this.audio.duration) ? this.audio.duration : Infinity;
      this.audio.currentTime = Math.min(seconds, Math.max(0, end - 1));
    };
    if (this.audio.readyState >= 1) seek();
    else {
      this.audio.addEventListener("loadedmetadata", seek, { once: true });
      this.audio.preload = "metadata";
      this.audio.load();
    }
  }

  /** Call from a click: browsers only let sound start after one, and loading can take a while. */
  unlock() {
    this.ensureGraph();
    if (this.ctx.state === "suspended") this.ctx.resume().catch(() => {});
  }

  async play({ userChoseUnfiltered = false } = {}) {
    if (!this.hasAudio) return false;
    if (userChoseUnfiltered && this.filterState === "unscanned") {
      this.allowUnfiltered = true;
      this.filterState = "unfiltered";
      this.onStateChange(this.filterState);
    }
    // Filtering runs only in "matched", so nothing else may play unless the listener chose it.
    const allowed = this.filterState === "matched" || (this.filterState === "unfiltered" && this.allowUnfiltered);
    if (!allowed) return false;
    const episode = this._episodeNumber;
    this.ensureGraph();
    if (this.ctx.state === "suspended") await this.ctx.resume();
    if (episode !== this._episodeNumber) return false;
    this.resetSchedule();
    await this.audio.play();
    if (episode !== this._episodeNumber) return false;
    this.hasStarted = true;
    this._tick(); // Immediate check if starting inside a filtered word/ad
    this._startScheduler();
    return true;
  }

  pause() {
    this.audio.pause();
    this.resetSchedule();
    this._stopScheduler();
  }

  undoLastSkip() {
    if (this.lastSkipStartSec == null) return false;
    const target = this.lastSkipStartSec;
    this.undoBypassIndex = this.segments.findIndex(
      (s) => Math.abs(s.start_ms / 1000 - target) < 0.05
    );
    this.lastSkipStartSec = null;
    this.audio.currentTime = target;
    return true;
  }

  _startScheduler() {
    this._stopScheduler();
    this._timer = setInterval(() => this._tick(), 30);
  }

  _stopScheduler() {
    if (this._timer) {
      clearInterval(this._timer);
      this._timer = null;
    }
  }

  _tick() {
    if (this.audio.paused || this.filterState !== "matched" || !this.ctx) return;
    const rate = Math.max(0.25, this.audio.playbackRate || 1.0);
    const nowMs = this.audio.currentTime * 1000;
    const hidden = typeof document !== "undefined" && document.hidden;
    const lookaheadMs = nowMs + (hidden ? HIDDEN_LOOKAHEAD_SEC : LOOKAHEAD_SEC) * rate * 1000;
    const ctxNow = this.ctx.currentTime;

    for (let i = 0; i < this.segments.length; i++) {
      const seg = this.segments[i];
      // A word the phone cuts out is still a word, so it follows the word filter and its setting here.
      const isWord = seg.action !== "skip" && seg.action !== "mark";
      if (isWord ? !this.filterWords : !this.skipAds) continue;
      const action = isWord && this.wordMode !== "match" ? this.wordMode : seg.action;
      if (action === "skip" || action === "micro_skip") {
        if (nowMs >= seg.start_ms && nowMs < seg.end_ms) {
          if (this.undoBypassIndex === i) continue; // Bypass once after user taps Undo
          this.lastSkipStartSec = seg.start_ms / 1000;
          this.audio.currentTime = seg.end_ms / 1000;
          this.onSkip(seg);
          break;
        } else if (this.undoBypassIndex === i && (nowMs < seg.start_ms - 500 || nowMs >= seg.end_ms)) {
          this.undoBypassIndex = null;
        }
      } else if (action === "bleep" || action === "mute" || action === "volume_duck") {
        const inside = nowMs >= seg.start_ms && nowMs < seg.end_ms;
        const upcoming = seg.start_ms >= nowMs && seg.start_ms <= lookaheadMs;
        if (!this._scheduledBleeps.has(i) && (inside || upcoming)) {
          this._scheduledBleeps.add(i);
          const delaySec = Math.max(0, (seg.start_ms - nowMs) / 1000 / rate);
          const remainingMs = inside ? seg.end_ms - nowMs : seg.end_ms - seg.start_ms;
          const durSec = Math.max(0.05, remainingMs / 1000 / rate);
          const startAt = ctxNow + delaySec;
          const targetGain = action === "volume_duck" ? DUCK_LEVEL : 0.0;

          if (inside) {
            // Mute immediately if playback started or sought inside a filtered word.
            this.gainNode.gain.setValueAtTime(targetGain, ctxNow);
          } else {
            this.gainNode.gain.setValueAtTime(1.0, startAt);
            this.gainNode.gain.linearRampToValueAtTime(targetGain, startAt + Math.min(FADE_SEC, durSec / 2));
          }
          this.gainNode.gain.setValueAtTime(targetGain, startAt + Math.max(0, durSec - FADE_SEC));
          this.gainNode.gain.linearRampToValueAtTime(1.0, startAt + durSec);

          if (action === "bleep") this._coverWord(startAt, durSec, inside);
        }
      }
    }
  }

  _updateMediaSession({ title, artist, artwork }) {
    if (typeof navigator === "undefined" || !("mediaSession" in navigator)) return;
    navigator.mediaSession.metadata = new MediaMetadata({
      title,
      artist,
      album: "HushPod",
      artwork: artwork ? [{ src: artwork, sizes: "512x512", type: "image/jpeg" }] : [],
    });
    navigator.mediaSession.setActionHandler("play", () => this.play().catch(() => {}));
    navigator.mediaSession.setActionHandler("pause", () => this.pause());
    navigator.mediaSession.setActionHandler("seekbackward", () => {
      this.audio.currentTime = Math.max(0, this.audio.currentTime - 15);
    });
    navigator.mediaSession.setActionHandler("seekforward", () => {
      this.audio.currentTime = Math.min(this.audio.duration || Infinity, this.audio.currentTime + 30);
    });
  }
}
