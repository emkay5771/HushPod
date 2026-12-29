// HushPod Web Player — Cloud Gateway API Client
// Matches /Users/mkievman/Documents/ChatGPT/HushPod-Cloud/gateway/src/routes/webSync*.ts

const PROD_API_BASE = "https://api.hushpod.app";
const STAGING_API_BASE = "https://api-staging.hushpod.app";

export function resolveApiBase(loc = window.location) {
  const host = (loc?.hostname || "").toLowerCase();
  const isLocalDev = host === "localhost" || host === "127.0.0.1";
  if (isLocalDev) {
    const params = new URLSearchParams(loc?.search || "");
    const override = params.get("api");
    if (override) return override.replace(/\/+$/, "");
  }
  if (
    host === "beta.hushpod.app" ||
    host === "hushpod-web-staging.pages.dev" ||
    host.endsWith(".hushpod-web-staging.pages.dev")
  ) {
    return STAGING_API_BASE;
  }
  return PROD_API_BASE;
}

export function detectBrowserName() {
  const ua = navigator.userAgent || "";
  const browser = /Edg\//.test(ua)
    ? "Edge"
    : /Firefox\//.test(ua)
      ? "Firefox"
      : /Chrome\//.test(ua)
        ? "Chrome"
        : /Safari\//.test(ua)
          ? "Safari"
          : "Browser";
  const os = /iPhone|iPad/.test(ua)
    ? "iPhone"
    : /Mac OS X/.test(ua)
    ? "Mac"
    : /Windows/.test(ua)
      ? "Windows"
      : /Android/.test(ua)
        ? "Android"
        : /Linux/.test(ua)
          ? "Linux"
          : "Desktop";
  return `${browser} on ${os}`;
}

export class HushPodApi {
  constructor(baseUrl = resolveApiBase(), token = null) {
    this.baseUrl = baseUrl;
    this.token = token;
    this.onTokenRefreshed = null;
    this.onAuthExpired = null;
    this._refreshPromise = null;
  }

  setToken(token) {
    this.token = token;
  }

  async refreshAccessToken() {
    if (this._refreshPromise) return this._refreshPromise;
    this._refreshPromise = (async () => {
      try {
        const resp = await fetch(`${this.baseUrl}/v1/auth/refresh`, {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          credentials: "include",
          body: "{}",
        });
        // Fix #28: Only treat explicit 401 as revoked/expired. On 503/5xx/429 keep keys and retry later.
        if (resp.status === 401) {
          return { status: "revoked", token: null };
        }
        if (!resp.ok) {
          return { status: "transient", token: null };
        }
        const data = await resp.json().catch(() => null);
        if (!data?.accessToken) {
          return { status: "transient", token: null };
        }
        this.token = data.accessToken;
        if (this.onTokenRefreshed) this.onTokenRefreshed(data);
        return { status: "ok", token: data.accessToken };
      } catch {
        return { status: "transient", token: null };
      } finally {
        this._refreshPromise = null;
      }
    })();
    return this._refreshPromise;
  }

  async _json(method, path, body, auth = true, isRetry = false) {
    const headers = {};
    if (body !== undefined) headers["Content-Type"] = "application/json";
    if (auth && this.token) headers["Authorization"] = `Bearer ${this.token}`;
    const resp = await fetch(`${this.baseUrl}${path}`, {
      method,
      headers,
      credentials: path === "/v1/pair/claim" || path === "/v1/auth/refresh" || path.startsWith("/v1/devices/") ? "include" : "same-origin",
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
    if (resp.status === 401 && auth && !isRetry && path !== "/v1/auth/refresh") {
      const refreshed = await this.refreshAccessToken();
      if (refreshed.status === "ok" && refreshed.token) {
        return this._json(method, path, body, auth, true);
      }
      if (refreshed.status === "revoked" && this.onAuthExpired) {
        this.onAuthExpired();
      }
    }
    const data = await resp.json().catch(() => ({}));
    if (!resp.ok) {
      const err = new Error(data.message || data.error || `HTTP ${resp.status}`);
      err.status = resp.status;
      err.code = data.error;
      err.data = data;
      throw err;
    }
    return { status: resp.status, data };
  }

  // Pairing
  pairStart(webPubKey, claimSecretHash, deviceName = detectBrowserName()) {
    return this._json("POST", "/v1/pair/start", { webPubKey, claimSecretHash, deviceName }, false);
  }
  pairClaim(sessionId, claimSecret, pairingCode) {
    return this._json("POST", "/v1/pair/claim", { sessionId, claimSecret, pairingCode }, false);
  }
  pairAck(sessionId, claimSecret) {
    return this._json("POST", "/v1/pair/ack", { sessionId, claimSecret }, false);
  }

  // Devices
  listDevices() {
    return this._json("GET", "/v1/devices");
  }
  renameDevice(deviceId, deviceName) {
    return this._json("PATCH", `/v1/devices/${encodeURIComponent(deviceId)}`, { deviceName });
  }
  revokeDevice(deviceId) {
    return this._json("DELETE", `/v1/devices/${encodeURIComponent(deviceId)}`);
  }

  // Sync
  syncPush(records) {
    return this._json("POST", "/v1/sync/push", { clientNowMs: Date.now(), records });
  }
  syncPull(since = 0, limit = 200) {
    return this._json("GET", `/v1/sync/pull?since=${since}&limit=${limit}`);
  }
  getQueue() {
    return this._json("GET", "/v1/sync/queue");
  }
  postQueue(expectedRevision, payload) {
    return this._json("POST", "/v1/sync/queue", { expectedRevision, payload });
  }
  getEventsTicket() {
    return this._json("POST", "/v1/sync/events-ticket", {});
  }
  eventsWsUrl(ticket) {
    const wsBase = this.baseUrl.replace(/^https:/i, "wss:").replace(/^http:/i, "ws:");
    return `${wsBase}/v1/sync/events?ticket=${encodeURIComponent(ticket)}`;
  }

  // Entitlement & discovery
  getEntitlement() {
    return this._json("GET", "/v1/me/entitlement");
  }
  fetchRss(url) {
    return this._json("POST", "/v1/rss", { url });
  }
  searchPodcasts(q) {
    return this._json("GET", `/v1/podcasts/search?q=${encodeURIComponent(q)}`);
  }

  // Filtering in the cloud
  submitJob(request) {
    return this._json("POST", "/v1/jobs", request);
  }
  /** Answers when something has changed since `sinceRev`, or after `waitMs`. */
  getJob(jobId, { waitMs = 0, sinceRev = -1 } = {}) {
    return this._json("GET", `/v1/jobs/${encodeURIComponent(jobId)}?waitMs=${waitMs}&sinceRev=${sinceRev}`);
  }
  /** The words, ads and chapters found in a file. */
  async getBundle(fileSha256) {
    return (await this._json("GET", `/v1/episodes/${fileSha256}/bundle`)).data;
  }

  /** A 15-minute link to the exact file the cloud scanned, or null if there is none (any more). */
  async getSignedAudioUrl(fileSha256) {
    if (!/^[0-9a-f]{64}$/.test(fileSha256 || "")) return null;
    const { data } = await this._json("GET", `/v1/episodes/${fileSha256}/signed-audio`);
    return data.url || null;
  }

  // On-demand E2EE R2 blobs
  async getBlob(kind, keyHash, isRetry = false) {
    const resp = await fetch(`${this.baseUrl}/v1/sync-${kind}/${keyHash}`, {
      headers: this.token ? { Authorization: `Bearer ${this.token}` } : {},
    });
    if (resp.status === 401 && !isRetry && (await this.refreshAccessToken()).status === "ok") {
      return this.getBlob(kind, keyHash, true);
    }
    if (resp.status === 404) return null;
    if (!resp.ok) throw new Error(`Failed to fetch ${kind}: HTTP ${resp.status}`);
    return new Uint8Array(await resp.arrayBuffer());
  }

  async putBlob(kind, keyHash, bytes, isRetry = false) {
    const resp = await fetch(`${this.baseUrl}/v1/sync-${kind}/${keyHash}`, {
      method: "PUT",
      headers: { "Content-Type": "application/octet-stream", ...(this.token ? { Authorization: `Bearer ${this.token}` } : {}) },
      body: bytes,
    });
    if (resp.status === 401 && !isRetry && (await this.refreshAccessToken()).status === "ok") {
      return this.putBlob(kind, keyHash, bytes, true);
    }
    if (!resp.ok) throw new Error(`Failed to save ${kind}: HTTP ${resp.status}`);
  }
}
