// HushPod Web Player — Two-Way Encrypted Sync Loop
// Uses non-extractable CryptoKey handles from keyStore.js (never raw syncKey bytes).

import { COPY_KEPT_MS } from "./webScan.js";
import { compressAndEncrypt, decryptAndDecompress, hmacKeyHash } from "./crypto.js";

/**
 * Every record carries its own name, encrypted. The server only sees a hash of the name, so after a
 * recovery (new key, new hashes) the phone needs it to give each record its new name.
 */
const RAW_KEY_FIELD = "_rk";

export function playbackKey(feedUrl, guid) {
  return `${feedUrl}\n${guid}`;
}

const readCurrent = (parsed) => ({
  episode: parsed?.current && typeof parsed.current === "object" ? parsed.current : null,
  // Older versions of the app don't say when.
  at: Number.isFinite(parsed?.currentAt) ? parsed.currentAt : null,
});

/** The device that played last decides what's current. */
function newerCurrent(mine, theirs) {
  if (theirs.at === null) return { episode: theirs.episode, at: 0 };
  return theirs.at >= mine.at ? theirs : mine;
}

export class SyncLoop {
  constructor(api, keys, { onStateChange, onSyncResult } = {}) {
    this.api = api;
    this.keys = keys; // { aesKey, hmacKey }
    this.onStateChange = onStateChange || (() => {});
    this.onSyncResult = onSyncResult || (() => {});
    // Fix #27: records live in memory for this session, so always hydrate from seq 0 on page load.
    this.lastSeq = 0;
    this.queueRevision = 0;
    this.subscriptions = new Map();
    this.playback = new Map();
    this.segments = new Map();
    this.folders = new Map();
    this.stations = new Map();
    this.queue = [];
    this.currentEpisode = null;
    /** When the current episode was last played or finished, on whichever device did it last. */
    this.currentAt = 0;
    this.filterProfile = null;
    this._timer = null;
    this._pulling = null;
    this._changedMeanwhile = false;
    this._queuePush = Promise.resolve();
    this._started = false;
    this._ws = null;
    this._connecting = null;
    this._wsReconnectTimer = null;
    this._wsBackoffMs = 2000;
    this._wsOpen = false;
  }

  resetState() {
    this.stop();
    this.lastSeq = 0;
    this.queueRevision = 0;
    this.subscriptions.clear();
    this.playback.clear();
    this.segments.clear();
    this.folders.clear();
    this.stations.clear();
    this.queue = [];
    this.currentEpisode = null;
    this.currentAt = 0;
    this.filterProfile = null;
    localStorage.removeItem("hp_last_seq");
    localStorage.removeItem("hp_queue_rev");
  }

  start(intervalMs = 20000) {
    this._started = true;
    this._baseIntervalMs = intervalMs;
    this.pullAll().catch(() => {});
    this._restartPollTimer();
    this.connectEvents();
  }

  _restartPollTimer() {
    if (this._timer) clearInterval(this._timer);
    if (!this._started) return;
    // Slow fallback when WebSocket push is connected; faster polling otherwise.
    const every = this._wsOpen ? 60000 : (this._baseIntervalMs || 20000);
    this._timer = setInterval(() => {
      if (navigator.onLine) this.pullAll().catch(() => {});
    }, every);
  }

  stop() {
    this._started = false;
    if (this._timer) {
      clearInterval(this._timer);
      this._timer = null;
    }
    this.disconnectEvents();
  }

  connectEvents() {
    if (!this._started || typeof WebSocket === "undefined" || typeof this.api?.getEventsTicket !== "function") return;
    if (typeof navigator !== "undefined" && navigator.onLine === false) return;
    if (this._connecting) return; // Already waiting for a ticket.
    if (this._ws && (this._ws.readyState === WebSocket.OPEN || this._ws.readyState === WebSocket.CONNECTING)) return;
    clearTimeout(this._wsReconnectTimer);
    this._wsReconnectTimer = null;
    const attempt = {};
    this._connecting = attempt;

    this.api
      .getEventsTicket()
      .then(({ data }) => {
        if (this._connecting !== attempt) return; // Stopped, or started again, meanwhile.
        this._connecting = null;
        if (!data?.ticket || !this.api?.eventsWsUrl) return;
        const ws = new WebSocket(this.api.eventsWsUrl(data.ticket));
        this._ws = ws;
        ws.addEventListener("open", () => {
          this._wsOpen = true;
          this._wsBackoffMs = 2000;
          this._restartPollTimer();
        });
        ws.addEventListener("message", (event) => {
          try {
            const msg = JSON.parse(String(event.data || ""));
            if (msg?.type === "sync") this._pullChange();
          } catch {
            // Ignore non-JSON frames such as "pong".
          }
        });
        const handleClosed = () => {
          if (this._ws === ws) this._ws = null;
          if (this._wsOpen) {
            this._wsOpen = false;
            this._restartPollTimer();
          }
          if (!this._started) return;
          const wait = this._wsBackoffMs;
          this._wsBackoffMs = Math.min(30000, this._wsBackoffMs * 2);
          clearTimeout(this._wsReconnectTimer);
          this._wsReconnectTimer = setTimeout(() => this.connectEvents(), wait);
        };
        ws.addEventListener("close", handleClosed);
        ws.addEventListener("error", () => {
          try { ws.close(); } catch {}
        });
      })
      .catch(() => {
        if (this._connecting !== attempt) return;
        this._connecting = null;
        const wait = this._wsBackoffMs;
        this._wsBackoffMs = Math.min(30000, this._wsBackoffMs * 2);
        clearTimeout(this._wsReconnectTimer);
        this._wsReconnectTimer = setTimeout(() => this.connectEvents(), wait);
      });
  }

  disconnectEvents() {
    clearTimeout(this._wsReconnectTimer);
    this._wsReconnectTimer = null;
    this._connecting = null;
    this._wsOpen = false;
    if (this._ws) {
      const ws = this._ws;
      this._ws = null;
      try { ws.close(1000, "stopped"); } catch {}
    }
  }

  /** Runs one sync at a time, and reports whether it worked so the page never claims more than that. */
  pullAll() {
    this._pulling ??= this._pullAll()
      .then(
        () => this.onSyncResult({ ok: true }),
        (error) => {
          this.onSyncResult({ ok: false, error });
          throw error;
        }
      )
      .finally(() => {
        this._pulling = null;
        if (!this._changedMeanwhile) return;
        this._changedMeanwhile = false;
        if (this._started) this.pullAll().catch(() => {});
      });
    return this._pulling;
  }

  /** Another device saved something. The sync that's running may already be past it, so look once more after it. */
  _pullChange() {
    if (this._pulling) this._changedMeanwhile = true;
    else this.pullAll().catch(() => {});
  }

  async _pullAll() {
    if (!this.keys?.aesKey) return;
    let hasMore = true;
    while (hasMore) {
      const { data } = await this.api.syncPull(this.lastSeq, 200);
      for (const rec of data.records || []) {
        if (rec.deleted) {
          this._deleteRecord(rec.recordType, rec.recordKeyHash);
          continue;
        }
        try {
          const { [RAW_KEY_FIELD]: _name, ...obj } = await decryptAndDecompress(this.keys.aesKey, rec.payload);
          this._applyRecord(rec.recordType, rec.recordKeyHash, obj);
        } catch {
          // Skip undecryptable records rather than crashing the sync loop.
        }
      }
      if (typeof data.serverSeq === "number" && data.serverSeq > this.lastSeq) {
        this.lastSeq = data.serverSeq;
        localStorage.setItem("hp_last_seq", String(this.lastSeq));
      }
      hasMore = Boolean(data.hasMore && (data.records || []).length > 0);
    }
    await this.pullQueue();
    this.onStateChange(this.snapshot());
  }

  async pullQueue() {
    const { data } = await this.api.getQueue();
    this.queueRevision = data.revision || 0;
    localStorage.setItem("hp_queue_rev", String(this.queueRevision));
    if (data.payload) {
      try {
        const parsed = await decryptAndDecompress(this.keys.aesKey, data.payload);
        if (Array.isArray(parsed?.items)) this.queue = parsed.items;
        this._setCurrent(newerCurrent(this._current(), readCurrent(parsed)));
      } catch {
        // Never overwrite a newer queue we could not decrypt.
      }
    }
  }

  async pushRecord(recordType, rawKey, obj, { scanVersion = null, deleted = false } = {}) {
    if (!this.keys?.aesKey || !this.keys?.hmacKey) return false;
    const recordKeyHash = await hmacKeyHash(this.keys.hmacKey, rawKey);
    const payload = await compressAndEncrypt(this.keys.aesKey, { ...obj, [RAW_KEY_FIELD]: rawKey });
    const { data } = await this.api.syncPush([
      { recordType, recordKeyHash, clientTs: Date.now(), scanVersion, payload, deleted },
    ]);
    if (deleted) this._deleteRecord(recordType, recordKeyHash);
    else this._applyRecord(recordType, recordKeyHash, obj);
    this.onStateChange(this.snapshot());
    return (data.accepted || 0) > 0;
  }

  _current() {
    return { episode: this.currentEpisode, at: this.currentAt };
  }

  _setCurrent({ episode, at }) {
    this.currentEpisode = episode;
    this.currentAt = at;
  }

  /** One at a time: finishing an episode changes the list and what's playing at once. */
  pushQueueWithReapply(buildNextQueue, maxRetries = 3) {
    const push = this._queuePush.then(() => this._pushQueue(buildNextQueue, maxRetries));
    this._queuePush = push.catch(() => {});
    return push;
  }

  async _pushQueue(buildNextQueue, maxRetries) {
    if (!this.keys?.aesKey) return false;
    let remoteItems = this.queue;
    let expectedRev = this.queueRevision;
    for (let i = 0; i < maxRetries; i++) {
      const nextItems = buildNextQueue(remoteItems);
      const { episode, at } = this._current();
      const body = { items: nextItems, current: episode, currentAt: at };
      const encrypted = await compressAndEncrypt(this.keys.aesKey, body);
      try {
        const { data } = await this.api.postQueue(expectedRev, encrypted);
        this.queue = nextItems;
        this.queueRevision = data.revision;
        localStorage.setItem("hp_queue_rev", String(this.queueRevision));
        this.onStateChange(this.snapshot());
        return true;
      } catch (err) {
        if (err.status === 409) {
          expectedRev = err.data?.revision ?? expectedRev;
          if (err.data?.payload === null) {
            remoteItems = [];
          } else if (typeof err.data?.payload === "string") {
            try {
              const parsed = await decryptAndDecompress(this.keys.aesKey, err.data.payload);
              remoteItems = Array.isArray(parsed?.items) ? parsed.items : [];
              const theirs = readCurrent(parsed);
              // Without a time there's nothing to compare, and what was just done here is the best guess.
              if (theirs.at !== null || !at) this._setCurrent(newerCurrent(this._current(), theirs));
            } catch {
              return false; // Refuse to overwrite undecryptable newer queue.
            }
          }
          this.queueRevision = expectedRev;
        } else {
          return false;
        }
      }
    }
    return false;
  }

  /** Tells the other devices what's playing here, or with null that it's finished. */
  async setCurrentEpisode(episode) {
    if (!episode) {
      if (!this.currentEpisode) return true;
      this._setCurrent({ episode: null, at: Date.now() });
      return this.pushQueueWithReapply((items) => items);
    }
    if (!episode.feedUrl || !episode.guid) return false;
    const clean = {
      episodeId: episode.episodeId || "",
      guid: episode.guid,
      feedUrl: episode.feedUrl,
      title: episode.title || "",
      showTitle: episode.showTitle || "",
      audioUrl: episode.audioUrl || "",
      imageUrl: episode.imageUrl || "",
      durationMs: episode.durationMs || 0,
      fileSha256: episode.fileSha256 || null,
      scanned: Boolean(episode.scanned || this.findSegments(episode)),
    };
    this._setCurrent({ episode: clean, at: Date.now() });
    return this.pushQueueWithReapply((items) => items);
  }

  /**
   * What to filter in this episode. A station can have filters of its own, so an episode played from one
   * (`episode.stationId`) gets those, or null until the phone has sent them.
   */
  findSegments(episode) {
    const scan = this._findScan(episode);
    const station = episode.stationId ? this.findStation(episode.stationId) : null;
    if (!scan || !station?.ownFilters) return scan;
    const own = station.segments?.[scan.file_sha256];
    return Array.isArray(own) ? { ...scan, segments: own } : null;
  }

  findStation(id) {
    for (const station of this.stations.values()) if (station.id === id) return station;
    return null;
  }

  /**
   * The scan to use for this episode. One made in a browser comes first while the cloud still has its copy,
   * since that copy is sure to play here. Then its exact file if known, else the newest for this show and episode.
   */
  _findScan(episode) {
    const rank = (record) => {
      const sameFile = episode.fileSha256 && record.file_sha256 === episode.fileSha256;
      const sameEpisode =
        episode.guid && record.episode_guid === episode.guid && record.original_feed_url === episode.feedUrl;
      if (!sameFile && !sameEpisode) return 0;
      if (record.made_by === "web" && Date.now() - (record.made_at ?? 0) < COPY_KEPT_MS) return 4;
      return sameFile ? 3 : record.made_by === "web" ? 1 : 2;
    };
    let best = null;
    let bestRank = 0;
    for (const record of this.segments.values()) {
      const at = rank(record);
      const newer = (record.scan_version ?? 0) - (best?.scan_version ?? 0) || (record.made_at ?? 0) - (best?.made_at ?? 0);
      if (at > bestRank || (at && at === bestRank && newer > 0)) [best, bestRank] = [record, at];
    }
    return best;
  }

  findPlayback(episode) {
    for (const record of this.playback.values()) {
      if (record.guid === episode.guid && record.feedUrl === episode.feedUrl) return record;
    }
    return null;
  }

  savePlayback(episode, record) {
    return this.pushRecord("playback", playbackKey(episode.feedUrl, episode.guid), record).catch(() => false);
  }

  _applyRecord(type, keyHash, obj) {
    if (type === "subscription") this.subscriptions.set(keyHash, obj);
    else if (type === "playback") this.playback.set(keyHash, obj);
    else if (type === "segments") this.segments.set(keyHash, obj);
    else if (type === "folder") this.folders.set(keyHash, obj);
    else if (type === "station") this.stations.set(keyHash, obj);
    else if (type === "filter_profile") this.filterProfile = obj;
  }

  _deleteRecord(type, keyHash) {
    if (type === "subscription") this.subscriptions.delete(keyHash);
    else if (type === "playback") this.playback.delete(keyHash);
    else if (type === "segments") this.segments.delete(keyHash);
    else if (type === "folder") this.folders.delete(keyHash);
    else if (type === "station") this.stations.delete(keyHash);
  }

  snapshot() {
    const inOrder = (map) => Array.from(map.values()).sort((a, b) => (a.sortOrder ?? 0) - (b.sortOrder ?? 0));
    return {
      subscriptions: Array.from(this.subscriptions.values()),
      queue: this.queue,
      currentEpisode: this.currentEpisode,
      currentAt: this.currentAt,
      playback: Array.from(this.playback.values()),
      folders: inOrder(this.folders),
      stations: inOrder(this.stations),
      playbackCount: this.playback.size,
      segmentsCount: this.segments.size,
      filterProfile: this.filterProfile,
      lastSeq: this.lastSeq,
    };
  }
}
