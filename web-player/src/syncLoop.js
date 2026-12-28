// HushPod Web Player — Two-Way Encrypted Sync Loop
// Uses non-extractable CryptoKey handles from keyStore.js (never raw syncKey bytes).

import { compressAndEncrypt, decryptAndDecompress, hmacKeyHash } from "./crypto.js";

/**
 * Every record carries its own name, encrypted. The server only sees a hash of the name, so after a
 * recovery (new key, new hashes) the phone needs it to give each record its new name.
 */
const RAW_KEY_FIELD = "_rk";

export function playbackKey(feedUrl, guid) {
  return `${feedUrl}\n${guid}`;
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
    this.filterProfile = null;
    this._timer = null;
    this._pulling = null;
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
    this.filterProfile = null;
    localStorage.removeItem("hp_last_seq");
    localStorage.removeItem("hp_queue_rev");
  }

  start(intervalMs = 30000) {
    this.pullAll().catch(() => {});
    if (this._timer) clearInterval(this._timer);
    this._timer = setInterval(() => {
      if (navigator.onLine) this.pullAll().catch(() => {});
    }, intervalMs);
  }

  stop() {
    if (this._timer) {
      clearInterval(this._timer);
      this._timer = null;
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
      });
    return this._pulling;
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

  async pushQueueWithReapply(buildNextQueue, maxRetries = 3) {
    if (!this.keys?.aesKey) return false;
    let remoteItems = this.queue;
    let expectedRev = this.queueRevision;
    for (let i = 0; i < maxRetries; i++) {
      const nextItems = buildNextQueue(remoteItems);
      const encrypted = await compressAndEncrypt(this.keys.aesKey, { items: nextItems });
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

  /** The newest scan of this episode: by its exact file if known, else by show and episode. */
  _findScan(episode) {
    let best = null;
    for (const record of this.segments.values()) {
      if (episode.fileSha256 && record.file_sha256 === episode.fileSha256) return record;
      const sameEpisode =
        episode.guid && record.episode_guid === episode.guid && record.original_feed_url === episode.feedUrl;
      if (sameEpisode && (!best || (record.scan_version ?? 0) > (best.scan_version ?? 0))) best = record;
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
