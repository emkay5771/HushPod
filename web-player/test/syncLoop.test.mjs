import assert from "node:assert/strict";
import { afterEach, beforeEach, test } from "node:test";
import { compressAndEncrypt, decryptAndDecompress, importSyncAesKey } from "../src/crypto.js";
import { SyncLoop } from "../src/syncLoop.js";

const aesKey = await importSyncAesKey(new Uint8Array(32).fill(7));
const seal = (queue) => compressAndEncrypt(aesKey, queue);
const settle = () => new Promise((resolve) => setTimeout(resolve, 10));
const A = { feedUrl: "f", guid: "a", title: "A" };
const B = { feedUrl: "f", guid: "b", title: "B" };

/** The server's side of the queue: one saved copy with a number, and a refusal for anyone who hasn't seen it. */
function server(payload = null) {
  return {
    revision: payload ? 1 : 0,
    payload,
    pulls: 0,
    posts: 0,
    async syncPull() {
      this.pulls++;
      return { data: { records: [], serverSeq: 0 } };
    },
    async getQueue() {
      return { data: { revision: this.revision, payload: this.payload } };
    },
    async postQueue(expected, next) {
      this.posts++;
      if (expected !== this.revision) throw Object.assign(new Error("conflict"), { status: 409, data: { revision: this.revision, payload: this.payload } });
      this.payload = next;
      return { data: { revision: ++this.revision } };
    },
    saved() {
      return decryptAndDecompress(aesKey, this.payload);
    },
  };
}

class FakeSocket extends EventTarget {
  static OPEN = 1;
  static CONNECTING = 0;
  static all = [];
  constructor() {
    super();
    this.readyState = 1;
    FakeSocket.all.push(this);
  }
  close() {}
}

beforeEach(() => {
  globalThis.localStorage = { setItem() {}, removeItem() {} };
  globalThis.WebSocket = FakeSocket;
  FakeSocket.all = [];
});
const loops = [];
afterEach(() => {
  loops.splice(0).forEach((loop) => loop.stop());
  delete globalThis.localStorage;
  delete globalThis.WebSocket;
});
function loopWith(api) {
  const loop = new SyncLoop(api, { aesKey });
  loops.push(loop);
  return loop;
}

test("a change that arrives during a sync is picked up by one more sync", async () => {
  const api = server();
  let letGo;
  api.syncPull = async () => {
    api.pulls++;
    if (api.pulls === 1) await new Promise((resolve) => (letGo = resolve));
    return { data: { records: [], serverSeq: 0 } };
  };
  const loop = loopWith(api);
  loop._started = true;
  const running = loop.pullAll();
  loop._pullChange();
  loop._pullChange();
  letGo();
  await running;
  await settle();
  assert.equal(api.pulls, 2);
});

test("asking twice while waiting for a ticket opens one connection", async () => {
  const api = { ...server(), getEventsTicket: async () => ({ data: { ticket: "t" } }), eventsWsUrl: () => "wss://x" };
  const loop = loopWith(api);
  loop._started = true;
  loop.connectEvents();
  loop.connectEvents();
  await settle();
  assert.equal(FakeSocket.all.length, 1);
});

test("a ticket that arrives after stopping opens nothing", async () => {
  const api = { ...server(), getEventsTicket: async () => ({ data: { ticket: "t" } }), eventsWsUrl: () => "wss://x" };
  const loop = loopWith(api);
  loop._started = true;
  loop.connectEvents();
  loop.stop();
  await settle();
  assert.equal(FakeSocket.all.length, 0);
});

test("the device that played last decides what's current", async () => {
  const api = server(await seal({ items: [], current: A, currentAt: 1000 }));
  const loop = loopWith(api);
  await loop.pullQueue();
  assert.equal(loop.currentEpisode.guid, "a");
  assert.equal(loop.snapshot().currentAt, 1000);

  // Played here just now, while the phone changed the list but played nothing.
  api.payload = await seal({ items: [B], current: A, currentAt: 1000 });
  api.revision = 2;
  assert.equal(await loop.setCurrentEpisode(B), true);
  const saved = await api.saved();
  assert.deepEqual([saved.current.guid, saved.items.length], ["b", 1]);
  assert.ok(saved.currentAt > 1000);

  // An older answer doesn't undo it, and a newer one does.
  api.payload = await seal({ items: [], current: A, currentAt: 2000 });
  await loop.pullQueue();
  assert.equal(loop.currentEpisode.guid, "b");
  api.payload = await seal({ items: [], current: A, currentAt: Date.now() + 5000 });
  await loop.pullQueue();
  assert.equal(loop.currentEpisode.guid, "a");
});

test("finishing an episode clears it everywhere", async () => {
  const api = server(await seal({ items: [A], current: A, currentAt: 1000 }));
  const loop = loopWith(api);
  await loop.pullQueue();
  // The list and the episode change at the same moment, and neither push may undo the other.
  await Promise.all([loop.setCurrentEpisode(null), loop.pushQueueWithReapply((items) => items.filter((x) => x.guid !== "a"))]);
  const saved = await api.saved();
  assert.deepEqual([saved.current, saved.items], [null, []]);
  assert.ok(saved.currentAt > 1000);
  assert.equal(api.posts, 2);
});

test("a phone that doesn't say when is still followed", async () => {
  const api = server(await seal({ items: [], current: A }));
  const loop = loopWith(api);
  await loop.pullQueue();
  assert.equal(loop.currentEpisode.guid, "a");
  api.payload = await seal({ items: [], current: B });
  await loop.pullQueue();
  assert.equal(loop.currentEpisode.guid, "b");
});
