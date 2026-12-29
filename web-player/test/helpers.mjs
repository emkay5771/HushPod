/** A stand-in for the <audio> element that behaves like a browser where the player depends on it. */
export class FakeAudio extends EventTarget {
  constructor() {
    super();
    this.src = "";
    this.paused = true;
    this.currentTime = 0;
    this.playbackRate = 1;
    this.duration = NaN;
    this.readyState = 0;
    this.playedSources = [];
  }
  removeAttribute(name) {
    if (name === "src") this.src = "";
  }
  load() {
    this.paused = true;
    this.currentTime = 0;
    this.readyState = 0;
    this.duration = NaN;
  }
  async play() {
    if (!this.src) throw new DOMException("no source", "NotSupportedError");
    this.paused = false;
    this.playedSources.push(this.src);
    this.dispatchEvent(new Event("playing"));
  }
  pause() {
    if (this.paused) return;
    this.paused = true;
    this.dispatchEvent(new Event("pause"));
  }
  /** The browser has read the file's length. */
  ready(durationSec = 3600) {
    this.duration = durationSec;
    this.readyState = 1;
    this.dispatchEvent(new Event("loadedmetadata"));
  }
  at(seconds) {
    this.currentTime = seconds;
    this.dispatchEvent(new Event("timeupdate"));
  }
  fail() {
    this.paused = true;
    this.dispatchEvent(new Event("error"));
  }
}

class FakeParam {
  constructor() {
    this.value = 1;
    this.events = [];
  }
  cancelScheduledValues() {
    this.events = [];
  }
  setValueAtTime(value, time) {
    this.events.push([value, time]);
  }
  linearRampToValueAtTime(value, time) {
    this.events.push([value, time]);
  }
  setTargetAtTime(value) {
    this.value = value;
  }
}

export class FakeAudioContext {
  static last = null;
  constructor() {
    this.currentTime = 0;
    this.state = "running";
    this.destination = {};
    this.tones = [];
    this.oscillators = [];
    this.clips = [];
    FakeAudioContext.last = this;
  }
  createGain() {
    const node = { gain: new FakeParam(), connect: (x) => (node.to = x) };
    return node;
  }
  createMediaElementSource() {
    return { connect: (x) => x };
  }
  createOscillator() {
    const osc = { frequency: {}, setPeriodicWave: (wave) => (osc.wave = wave), connect: (x) => (osc.to = x), start: (at) => this.tones.push(at), stop() {} };
    this.oscillators.push(osc);
    return osc;
  }
  createPeriodicWave(_cosines, sines, options) {
    return { sines, options };
  }
  createBufferSource() {
    const clip = { connect: (x) => (clip.to = x), start: (at) => (clip.startedAt = at), stop: (at) => (clip.stoppedAt = at ?? "now") };
    this.clips.push(clip);
    return clip;
  }
  async resume() {}
}

globalThis.window = { AudioContext: FakeAudioContext };
