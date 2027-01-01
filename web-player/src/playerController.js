// HushPod Web Player — picks an episode, loads it, and keeps the listening position in sync.
// Has no page code, so tests can run it with a fake audio element.

import { browserToPhoneMs, phoneToBrowserMs } from "./alignment.js";
import { loadEpisode } from "./episodeLoader.js";

const SAVE_EVERY_MS = 15_000;
/** R2 signed URLs last 15 minutes; renew proactively before resuming if older than 12 minutes. */
const SIGNED_URL_REFRESH_MS = 12 * 60 * 1000;
/** How often to look for filters the phone is still sending, and for how long it's called "almost ready". */
const WAIT_CHECK_MS = 5_000;
const WAIT_SLOW_CHECK_MS = 30_000;
const WAIT_ALMOST_READY_MS = 2 * 60 * 1000;
const WAIT_GIVE_UP_MS = 30 * 60 * 1000;
const WAIT_TOO_LONG = "Your phone hasn't sent the filters for this episode yet. Open HushPod on your phone to send them.";
/** Played to within this much of the end counts as finished. */
const FINISHED_MARGIN_MS = 5_000;

const resultId = (record) => (record ? `${record.file_sha256}:${record.made_at ?? ""}` : null);

export class PlayerController {
  /**
   * @param sync { findSegments(episode), findPlayback(episode), savePlayback(episode, record), keys } or null
   */
  constructor({ engine, api, sync = null, load = loadEpisode, onStatus = () => {}, onEpisode = () => {}, onFinished = () => {}, onFilters = () => {}, now = Date.now, setTimer = (fn, ms) => setTimeout(fn, ms), clearTimer = (id) => clearTimeout(id) }) {
    this.engine = engine;
    this.api = api;
    this.sync = sync;
    this.load = load;
    this.onStatus = onStatus;
    this.onEpisode = onEpisode;
    this.onFinished = onFinished;
    /** Called when the phone's filters have arrived, or are taking too long. */
    this.onFilters = onFilters;
    this.setTimer = setTimer;
    this.clearTimer = clearTimer;
    this.now = now;
    /** Play episodes the phone hasn't filtered yet without asking first. */
    this.playRightAway = false;
    this.episode = null;
    this.loaded = null;
    /** Which result the open episode was loaded with, so a newer one can be told apart from it. */
    this.loadedWith = null;
    this._abort = null;
    /** While the phone is still sending the filters: { since, arrived, late, timer }. */
    this._wait = null;
    this._lastSavedAt = 0;
    this._lastSavedMs = -1;
    this._lastSyncedListenedAt = 0;
    this._signedAt = 0;
    this._renewed = false;

    const audio = engine.audio;
    audio.addEventListener("timeupdate", () => {
      if (!audio.paused && this.now() - this._lastSavedAt >= SAVE_EVERY_MS) this.savePosition();
    });
    audio.addEventListener("pause", () => this.savePosition());
    audio.addEventListener("seeked", () => this.savePosition());
    audio.addEventListener("ended", () => this._finished());
    audio.addEventListener("playing", () => this.onStatus(""));
  }

  /**
   * Whether the open episode plays without its filters, and without asking. Never one the phone has filtered:
   * those are listed as "Filtered", so if that fails here, the listener decides.
   */
  get playsUnfiltered() {
    return this.playRightAway && this.engine.hasAudio && Boolean(this.loaded) && this.loaded.state !== "matched" && !this.sync?.findSegments(this.episode);
  }

  /** Whether filters have arrived since the open episode was loaded without them. */
  get hasNewFilters() {
    if (this._wait?.arrived) return true;
    const id = this.loaded?.state === "unscanned" ? resultId(this.sync?.findSegments(this.episode) ?? null) : null;
    return id !== null && id !== this.loadedWith;
  }

  /** Whether the open episode's filters are on their way from the phone. */
  get almostReady() {
    return Boolean(this._wait) && !this._wait.late;
  }

  _waitForPhone() {
    const wait = { since: this.now(), arrived: false, late: false, timer: null };
    this._wait = wait;
    const { waiting } = this.loaded;
    const check = async () => {
      const arrived = await waiting.arrived().catch(() => false);
      if (this._wait !== wait) return; // Another episode was opened meanwhile.
      if (arrived) {
        wait.arrived = true;
        this.onFilters();
        return;
      }
      if (!wait.late && this.now() - wait.since >= WAIT_ALMOST_READY_MS) {
        wait.late = true;
        this.loaded.message = WAIT_TOO_LONG;
        if (this.engine.filterState === "unscanned") this.onStatus(WAIT_TOO_LONG);
        this.onFilters();
      }
      if (this.now() - wait.since >= WAIT_GIVE_UP_MS) return; // Opening the episode again starts over.
      wait.timer = this.setTimer(check, wait.late ? WAIT_SLOW_CHECK_MS : WAIT_CHECK_MS);
    };
    wait.timer = this.setTimer(check, WAIT_CHECK_MS);
  }

  _stopWaiting() {
    if (this._wait) this.clearTimer(this._wait.timer);
    this._wait = null;
  }

  /** Stops whatever is playing at once, then loads `episode`. Resolves to true if it's ready to play. */
  async open(episode, { autoplay = false } = {}) {
    this._abort?.abort();
    this.savePosition();
    const isSame = this.episode?.guid === episode.guid && this.episode?.feedUrl === episode.feedUrl;
    const waited = isSame ? { download: this.loaded?.waiting?.download ?? null, with: this.loadedWith } : null;
    this._stopWaiting();
    this.loaded?.release();
    this.loaded = null;
    this.episode = episode;
    this._renewed = false;
    this._signedAt = 0;
    this._lastSavedMs = -1;
    this._lastSyncedListenedAt = 0;
    const abort = new AbortController();
    this._abort = abort;

    const about = { title: episode.title || "Episode", artist: episode.showTitle || "", artwork: episode.imageUrl || "" };
    this.engine.setEpisode({ src: "", state: "preparing", ...about });
    this.onEpisode(episode);
    this.onStatus("Getting this episode ready…");

    let result;
    try {
      const record = this.sync?.findSegments(episode) ?? null;
      this.loadedWith = resultId(record);
      result = await this.load(episode, record, {
        api: this.api,
        keys: this.sync?.keys,
        signal: abort.signal,
        download: waited?.with === this.loadedWith ? waited?.download ?? null : null,
        onStage: (text) => {
          if (!abort.signal.aborted) this.onStatus(text);
        },
      });
    } catch (err) {
      if (abort.signal.aborted) return false;
      this.engine.setEpisode({ src: "", state: "error", ...about });
      this.onStatus("This episode couldn't be loaded. Try again.");
      return false;
    }
    if (abort.signal.aborted) {
      result.release();
      return false;
    }

    this.loaded = result;
    if (result.kind === "signed") this._signedAt = this.now();
    this.engine.setEpisode({ src: result.src, segments: result.segments, state: result.state, ...about });
    this._resume();
    const ready = result.state === "matched" || this.playsUnfiltered;
    if (result.waiting) this._waitForPhone();
    this.onStatus(ready ? "" : result.message);
    if (autoplay && ready) await this.play();
    return ready;
  }

  _resume() {
    const saved = this.sync?.findPlayback(this.episode);
    if (!saved || saved.played || !(saved.positionMs > 0)) return;
    this._lastSyncedListenedAt = Math.max(this._lastSyncedListenedAt, saved.listenedAt || 0);
    const ms = this.loaded.alignment ? phoneToBrowserMs(this.loaded.alignment, saved.positionMs) : saved.positionMs;
    this.engine.startAt(ms / 1000);
  }

  /** Moves the paused browser player when a newer position arrives from another device. */
  syncRemotePosition(saved) {
    if (!this.episode || !this.loaded || !this.engine.audio.paused || !saved || saved.played || !(saved.positionMs > 0)) {
      return null;
    }
    const remoteAt = saved.listenedAt || 0;
    if (remoteAt <= Math.max(this._lastSavedAt, this._lastSyncedListenedAt)) return null;
    const targetMs = this.loaded.alignment ? phoneToBrowserMs(this.loaded.alignment, saved.positionMs) : saved.positionMs;
    const targetSec = targetMs / 1000;
    if (Math.abs(targetSec - (this.engine.audio.currentTime || 0)) < 2) return null;
    this._lastSyncedListenedAt = remoteAt;
    this._lastSavedMs = saved.positionMs;
    this.engine.startAt(targetSec);
    return { seconds: targetSec };
  }

  async play({ userChoseUnfiltered = this.playsUnfiltered } = {}) {
    const { episode, loaded } = this;
    if (this.loaded?.kind === "signed" && this._signedAt > 0 && this.now() - this._signedAt >= SIGNED_URL_REFRESH_MS) {
      await this._renewSignedUrl(this.engine.audio.currentTime || this.engine.lastTimeSec);
      if (episode !== this.episode) return false;
    }
    try {
      const started = await this.engine.play({ userChoseUnfiltered });
      if (started || episode !== this.episode) return started;
      const state = this.engine.filterState;
      if (state === "unscanned" && this.engine.hasAudio) {
        // While the phone is sending the filters, that explains it better.
        this.onStatus(this._wait ? this.loaded.message : "This episode isn't filtered. To hear it anyway, choose Play without filtering.");
      } else if (state === "error" && this.episode) {
        this.onStatus("This episode couldn't be loaded. Choose it again to retry.");
      }
      return false;
    } catch (err) {
      if (episode !== this.episode || loaded !== this.loaded || err?.name === "AbortError") return false;
      this.onStatus(err?.name === "NotAllowedError" ? "Ready. Press play to start." : "Playback failed. Choose the episode again to retry.");
      return false;
    }
  }

  async _renewSignedUrl(atSec) {
    if (this.loaded?.kind !== "signed" || !this.episode) return false;
    const { episode, loaded } = this;
    const url = await this.api
      .getSignedAudioUrl(this.sync?.findSegments(episode)?.file_sha256)
      .catch(() => null);
    if (!url || episode !== this.episode || loaded !== this.loaded) return false;
    this._signedAt = this.now();
    this.engine.setEpisode({
      src: url,
      segments: loaded.segments,
      state: "matched",
      title: episode.title || "Episode",
      artist: episode.showTitle || "",
      artwork: episode.imageUrl || "",
    });
    this.engine.startAt(atSec);
    return true;
  }

  /** Tries the file's own address when the show's link doesn't work in a browser. Carries on if it was playing. */
  async _tryPlainUrl() {
    const { episode, loaded } = this;
    const wasPlaying = this.engine.allowUnfiltered;
    const atSec = this.engine.lastTimeSec;
    this.loaded = { ...loaded, src: loaded.plainSrc, plainSrc: "" };
    this.engine.setEpisode({
      src: loaded.plainSrc,
      state: "unscanned",
      title: episode.title || "Episode",
      artist: episode.showTitle || "",
      artwork: episode.imageUrl || "",
    });
    this.engine.startAt(atSec);
    if (wasPlaying) await this.play({ userChoseUnfiltered: true });
    return true;
  }

  /** The cloud's link lasts 15 minutes. Gets a new one and carries on, once per link. */
  async handleAudioError() {
    if (this.loaded?.kind === "direct" && this.loaded.plainSrc && this.episode) return this._tryPlainUrl();
    if (this.loaded?.kind !== "signed" || this._renewed || !this.episode) return false;
    this._renewed = true;
    const renewed = await this._renewSignedUrl(this.engine.lastTimeSec);
    if (!renewed) return false;
    const started = await this.play();
    // It worked, so the next link that runs out may be renewed too.
    if (started) this._renewed = false;
    return started;
  }

  _record(played) {
    const audio = this.engine.audio;
    const browserMs = Math.round((audio.currentTime || 0) * 1000);
    const alignment = this.loaded.alignment;
    const seconds = Number.isFinite(audio.duration) ? audio.duration : 0;
    const durationMs = Math.round(
      alignment && this.loaded.kind === "aligned" ? browserToPhoneMs(alignment, seconds * 1000) : seconds * 1000
    );
    return {
      feedUrl: this.episode.feedUrl,
      guid: this.episode.guid,
      title: this.episode.title || "",
      showTitle: this.episode.showTitle || "",
      imageUrl: this.episode.imageUrl || "",
      audioUrl: this.episode.audioUrl || "",
      positionMs: Math.round(alignment ? browserToPhoneMs(alignment, browserMs) : browserMs),
      durationMs,
      played,
      // Without a comparison, this copy's times can differ from the phone's by the length of an ad.
      approximate: !alignment,
      listenedAt: this.now(),
    };
  }

  savePosition() {
    if (!this.sync || !this.loaded || !this.episode?.feedUrl || !this.episode?.guid || !this.engine.hasStarted) return;
    const record = this._record(false);
    if (record.positionMs <= 0 || Math.abs(record.positionMs - this._lastSavedMs) < 1000) return;
    if (record.durationMs > 0 && record.positionMs >= record.durationMs - FINISHED_MARGIN_MS) return; // "ended" saves this.
    this._lastSavedMs = record.positionMs;
    this._lastSavedAt = this.now();
    this._lastSyncedListenedAt = Math.max(this._lastSyncedListenedAt, record.listenedAt);
    this.sync.savePlayback(this.episode, record);
  }

  _finished() {
    const episode = this.episode;
    if (!episode || !this.loaded) return;
    if (this.sync && episode.feedUrl && episode.guid) {
      this.sync.savePlayback(episode, { ...this._record(true), positionMs: 0 });
    }
    this.onFinished(episode);
  }
}
