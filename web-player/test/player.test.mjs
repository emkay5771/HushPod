import assert from "node:assert/strict";
import { afterEach, test } from "node:test";
import { FakeAudio, FakeAudioContext } from "./helpers.mjs";
import { identicalAlignment } from "../src/alignment.js";
import { HushAudioEngine } from "../src/audioEngine.js";
import { PlayerController } from "../src/playerController.js";

const A = { feedUrl: "https://a.example/feed", guid: "a", title: "Episode A", audioUrl: "https://a.example/a.mp3" };
const B = { feedUrl: "https://a.example/feed", guid: "b", title: "Episode B", audioUrl: "" };
const matched = (src, extra = {}) => ({
  state: "matched",
  src,
  segments: [{ start_ms: 1000, end_ms: 1500, action: "bleep", label: "word" }],
  alignment: identicalAlignment(),
  kind: "identical",
  message: "",
  release() {},
  ...extra,
});
const unscanned = (src, message = "Your phone hasn't scanned this episode.") => ({
  state: "unscanned",
  src,
  segments: [],
  alignment: null,
  kind: "direct",
  message,
  release() {},
});

// The engine checks for filtered words every 30 ms while it plays. Stop it, or the tests never end.
const engines = [];
afterEach(() => engines.splice(0).forEach((engine) => engine._stopScheduler()));

function setup(results, { playback = null } = {}) {
  const audio = new FakeAudio();
  const timers = [];
  const seen = { status: "", state: "", saved: [], title: "", finished: null, downloads: [], filters: 0 };
  let controller = null;
  const engine = new HushAudioEngine(audio, {
    onStateChange: (s) => (seen.state = s),
    onError: async () => {
      if (!(await controller.handleAudioError())) seen.status = "Audio could not be loaded";
    },
  });
  engines.push(engine);
  let time = 1_000_000;
  controller = new PlayerController({
    engine,
    api: { getSignedAudioUrl: async () => "https://r2.example/new-link" },
    sync: {
      findSegments: () => ({ file_sha256: "a".repeat(64) }),
      findPlayback: () => playback,
      savePlayback: (episode, record) => seen.saved.push({ guid: episode.guid, ...record }),
    },
    load: async (episode, _record, { signal, download }) => {
      seen.downloads.push(download);
      const result = results[episode.guid];
      const value = typeof result === "function" ? await result(signal) : result;
      if (value instanceof Error) throw value;
      return value;
    },
    onStatus: (s) => (seen.status = s),
    onEpisode: (e) => (seen.title = e.title),
    onFinished: (e) => (seen.finished = e),
    onFilters: () => seen.filters++,
    now: () => time,
    setTimer: (fn, ms) => {
      const timer = { fn, ms };
      timers.push(timer);
      return timer;
    },
    clearTimer: (timer) => timers.splice(timers.indexOf(timer), timers.includes(timer) ? 1 : 0),
  });
  /** Lets the next check for the phone's filters happen. */
  const nextCheck = async () => {
    const timer = timers.shift();
    time += timer.ms;
    await timer.fn();
  };
  return { audio, engine, controller, seen, timers, nextCheck, tick: (ms) => (time += ms) };
}

test("picking an episode with no audio stops the one that was playing (#32)", async () => {
  const { audio, engine, controller, seen } = setup({ a: matched("blob:a"), b: unscanned("") });
  await controller.open(A, { autoplay: true });
  assert.equal(audio.paused, false);

  await controller.open(B, { autoplay: true });
  assert.equal(seen.title, "Episode B");
  assert.equal(audio.paused, true);
  assert.equal(audio.src, "");
  assert.equal(engine.hasAudio, false);
  // Nothing to play, so neither button may start the old audio again.
  assert.equal(await controller.play(), false);
  assert.equal(await controller.play({ userChoseUnfiltered: true }), false);
  assert.deepEqual(audio.playedSources, ["blob:a"]);
});

test("the old episode stops at once, even while the next one is still loading (#32)", async () => {
  let finishLoading;
  const { audio, controller, seen } = setup({
    a: matched("blob:a"),
    b: () => new Promise((resolve) => (finishLoading = () => resolve(matched("blob:b")))),
  });
  await controller.open(A, { autoplay: true });
  const opening = controller.open(B, { autoplay: true });
  assert.equal(audio.paused, true);
  assert.equal(audio.src, "");
  assert.equal(seen.state, "preparing");
  assert.equal(await controller.play(), false);
  finishLoading();
  await opening;
  assert.equal(audio.src, "blob:b");
});

test("a slow episode can't replace the one picked after it", async () => {
  let finishSlow;
  let released = false;
  const { audio, controller } = setup({
    b: () => new Promise((resolve) => (finishSlow = () => resolve(matched("blob:slow", { release: () => (released = true) })))),
    a: matched("blob:a"),
  });
  const slow = controller.open(B, { autoplay: true });
  await controller.open(A, { autoplay: true });
  finishSlow();
  assert.equal(await slow, false);
  assert.equal(audio.src, "blob:a");
  assert.equal(released, true);
});

test("old messages go away when an episode is picked and when it plays (#32)", async () => {
  const { audio, controller, seen } = setup({ a: matched("blob:a"), b: unscanned("https://x.example/b.mp3") });
  await controller.open(B);
  assert.match(seen.status, /hasn't scanned/);
  await controller.play();
  assert.match(seen.status, /without filtering/);

  await controller.open(A);
  assert.equal(seen.status, "");
  audio.fail();
  await new Promise((r) => setTimeout(r));
  assert.match(seen.status, /could not be loaded/);
  await controller.open(A, { autoplay: true });
  assert.equal(seen.status, "");
});

test("nothing plays after an audio error until the episode is loaded again (#32)", async () => {
  const { audio, engine, controller, seen } = setup({ a: matched("blob:a") });
  await controller.open(A);
  audio.fail();
  await new Promise((r) => setTimeout(r));
  assert.equal(engine.filterState, "error");
  assert.equal(await controller.play(), false);
  assert.equal(await controller.play({ userChoseUnfiltered: true }), false);
  assert.deepEqual(audio.playedSources, []);
  assert.match(seen.status, /Choose it again/);
  await controller.open(A);
  assert.equal(await controller.play(), true);
});

test("a load that fails says so and leaves nothing playing", async () => {
  const { audio, controller, seen } = setup({ a: matched("blob:a"), b: new Error("boom") });
  await controller.open(A, { autoplay: true });
  assert.equal(await controller.open(B), false);
  assert.equal(audio.src, "");
  assert.equal(seen.state, "error");
  assert.match(seen.status, /couldn't be loaded/);
});

test("an unscanned episode plays only after the listener chooses to", async () => {
  const { audio, controller, seen } = setup({ b: unscanned("https://x.example/b.mp3") });
  await controller.open(B, { autoplay: true });
  assert.deepEqual(audio.playedSources, []);
  assert.equal(await controller.play({ userChoseUnfiltered: true }), true);
  assert.equal(seen.state, "unfiltered");
});

test("a filtered word is silenced and bleeped", async () => {
  const { audio, engine, controller } = setup({ a: matched("blob:a") });
  await controller.open(A, { autoplay: true });
  engine.resetSchedule();
  audio.at(0.9);
  const ctx = FakeAudioContext.last;
  assert.equal(ctx.tones.length, 1);
  assert.ok(Math.abs(ctx.tones[0] - 0.1) < 1e-9);
  assert.ok(engine.gainNode.gain.events.some(([value]) => value === 0));
  engine.pause();
});

test("the position is saved in the phone's time, and used when the episode is opened again", async () => {
  const alignment = {
    pieces: [{ phoneStartMs: 10_000, phoneEndMs: 3_000_000, offsetMs: 7_000 }],
    coverage: 1,
    durationMs: 3_007_000,
    unchecked: [],
  };
  const { audio, controller, seen, tick } = setup(
    { a: matched("blob:a", { alignment, kind: "aligned" }) },
    { playback: { positionMs: 60_000, played: false } }
  );
  await controller.open(A);
  audio.ready(3007);
  assert.equal(audio.currentTime, 67);
  // Opening an episode without playing it must not count as listening.
  audio.at(67);
  assert.equal(seen.saved.length, 0);

  await controller.play();
  tick(16_000);
  audio.at(98);
  assert.equal(seen.saved.length, 1);
  assert.equal(seen.saved[0].positionMs, 91_000);
  assert.equal(seen.saved[0].approximate, false);
  audio.at(120);
  assert.equal(seen.saved.length, 1, "saves every 15 seconds, not every tick");
  audio.pause();
  assert.equal(seen.saved.at(-1).positionMs, 113_000);
});

test("filter toggles turn ad skips and word filtering off/on and override word mode", async () => {
  const audio = new FakeAudio();
  const skipped = [];
  const engine = new HushAudioEngine(audio, { onSkip: (s) => skipped.push(s) });
  engines.push(engine);
  engine.setEpisode(
    matched("blob:a", {
      segments: [
        { start_ms: 1000, end_ms: 1500, action: "bleep", label: "word" },
        { start_ms: 5000, end_ms: 15000, action: "skip", label: "sponsor_ad" },
      ],
    })
  );
  await engine.play();

  // Turn off word filtering -> no bleep tone scheduled.
  engine.setFilterPrefs({ filterWords: false });
  engine.resetSchedule();
  FakeAudioContext.last.tones.length = 0;
  audio.at(0.9);
  assert.equal(FakeAudioContext.last.tones.length, 0);

  // Turn word filtering back on in mute mode -> silenced, no bleep oscillator.
  engine.setFilterPrefs({ filterWords: true, wordMode: "mute" });
  engine.resetSchedule();
  FakeAudioContext.last.tones.length = 0;
  audio.at(0.9);
  assert.equal(FakeAudioContext.last.tones.length, 0);
  assert.ok(engine.gainNode.gain.events.some(([value]) => value === 0));

  // Turn off ad skipping -> seeking inside ad does not jump.
  engine.setFilterPrefs({ skipAds: false });
  audio.at(6.0);
  assert.equal(skipped.length, 0);
  assert.equal(audio.currentTime, 6.0);

  // Turn ad skipping back on -> immediately skips from current position inside ad to end.
  engine.setFilterPrefs({ skipAds: true });
  assert.equal(skipped.length, 1);
  assert.equal(audio.currentTime, 15.0);
  engine.pause();
});

test("syncRemotePosition moves paused player only for newer remote positions", async () => {
  const { audio, controller } = setup({ a: matched("blob:a") }, { playback: { positionMs: 30_000, played: false, listenedAt: 1000 } });
  await controller.open(A);
  audio.ready(600);
  assert.equal(audio.currentTime, 30);

  // Older timestamp ignored.
  assert.equal(controller.syncRemotePosition({ positionMs: 120_000, played: false, listenedAt: 900 }), null);
  assert.equal(audio.currentTime, 30);

  // Newer timestamp moves paused player.
  const moved = controller.syncRemotePosition({ positionMs: 120_000, played: false, listenedAt: 2000 });
  assert.deepEqual(moved, { seconds: 120 });
  assert.equal(audio.currentTime, 120);

  // While playing, never interrupt local playback.
  await controller.play();
  assert.equal(controller.syncRemotePosition({ positionMs: 300_000, played: false, listenedAt: 5000 }), null);
  assert.equal(audio.currentTime, 120);
});

test("a finished episode is marked played", async () => {
  const { audio, controller, seen } = setup({ a: matched("blob:a") });
  await controller.open(A, { autoplay: true });
  audio.ready(100);
  audio.at(100);
  audio.paused = true;
  audio.dispatchEvent(new Event("pause"));
  audio.dispatchEvent(new Event("ended"));
  assert.deepEqual(seen.saved.map((s) => [s.played, s.positionMs]), [[true, 0]]);
  assert.equal(seen.finished, A);
});

test("a cloud link that ran out is replaced, and playback carries on where it was", async () => {
  const { audio, controller, seen } = setup({ a: matched("https://r2.example/old-link", { kind: "signed" }) });
  await controller.open(A, { autoplay: true });
  audio.ready(3600);
  audio.at(1200);
  audio.fail();
  await new Promise((r) => setTimeout(r));
  audio.ready(3600);
  assert.equal(audio.src, "https://r2.example/new-link");
  assert.equal(audio.currentTime, 1200);
  assert.equal(audio.paused, false);
  assert.equal(seen.state, "matched");
});

test("resuming a cloud link after 12 minutes proactively renews it at the current position", async () => {
  const { audio, controller, tick, seen } = setup({ a: matched("https://r2.example/old-link", { kind: "signed" }) });
  await controller.open(A);
  audio.ready(3600);
  audio.at(69);
  tick(13 * 60 * 1000);
  const started = await controller.play();
  audio.ready(3600);
  assert.equal(started, true);
  assert.equal(audio.src, "https://r2.example/new-link");
  assert.equal(audio.currentTime, 69);
  assert.equal(audio.paused, false);
  assert.equal(seen.state, "matched");
});

test("the volume and mute cover the bleeps too, not only the show", async () => {
  const engine = new HushAudioEngine(new FakeAudio());
  engine.setVolume(0.4); // Set before anything has played.
  engine.setEpisode(matched("blob:a"));
  await engine.play();
  const ctx = FakeAudioContext.last;
  assert.equal(engine.outNode.gain.value, 0.4);
  engine.audio.at(0.9);
  const [bleep] = ctx.oscillators;
  assert.equal(bleep.to.to, engine.outNode);
  assert.equal(engine.gainNode.to, engine.outNode);
  assert.equal(engine.outNode.to, ctx.destination);
  engine.setVolume(0.4, true);
  assert.equal(engine.outNode.gain.value, 0);
  engine.resetSchedule(); // Seeking or pausing doesn't bring the sound back.
  assert.equal(engine.outNode.gain.value, 0);
  engine.setVolume(0.4);
  assert.equal(engine.outNode.gain.value, 0.4);
  engine.pause();
});

test("a word the phone cuts out follows the word filter, not the ad filter", async () => {
  const cut = { ...matched("a"), segments: [{ start_ms: 1000, end_ms: 1500, action: "micro_skip", label: "word" }] };
  const at = async (prefs) => {
    const { controller, engine, audio } = setup({ a: cut });
    engine.unlock();
    await controller.open(A, { autoplay: true });
    engine.setFilterPrefs(prefs);
    audio.currentTime = 1.1;
    engine._tick();
    return audio.currentTime;
  };
  assert.equal(await at({ skipAds: false, filterWords: true }), 1.5);
  assert.equal(await at({ skipAds: true, filterWords: false }), 1.1);
  assert.equal(await at({ skipAds: true, filterWords: true, wordMode: "mute" }), 1.1);
});

test("Play right away starts an episode that isn't filtered yet, and only that kind", async () => {
  const { controller, engine, audio } = setup({ a: unscanned("a"), b: unscanned("b") });
  // The phone has filtered B, but it couldn't be lined up here. That stays the listener's choice.
  controller.sync = { findSegments: (e) => (e === B ? {} : null), findPlayback: () => null, savePlayback() {} };
  engine.unlock();
  assert.equal(await controller.open(A, { autoplay: true }), false);
  assert.equal(audio.paused, true);

  controller.playRightAway = true;
  assert.equal(await controller.open(A, { autoplay: true }), true);
  assert.equal(audio.paused, false);
  assert.equal(engine.filterState, "unfiltered"); // The page still says it isn't filtered.

  assert.equal(await controller.open(B, { autoplay: true }), false);
  assert.equal(audio.paused, true);
});

test("an episode whose filters are still coming from the phone turns ready by itself", async () => {
  const file = { bytes: new Uint8Array(3), type: "audio/mpeg" };
  let arrived = false;
  const coming = { ...unscanned("https://a.example/a.mp3", "Still sending"), waiting: { arrived: async () => arrived, download: file } };
  const results = { a: coming };
  const { audio, controller, seen, timers, nextCheck } = setup(results);
  assert.equal(await controller.open(A, { autoplay: true }), false);
  assert.equal(controller.almostReady, true);
  // Pressing play doesn't swap the explanation for a vaguer one, and nothing unfiltered starts.
  assert.equal(await controller.play(), false);
  assert.equal(seen.status, "Still sending");
  await nextCheck();
  assert.equal(controller.hasNewFilters, false);
  assert.equal(seen.filters, 0);

  arrived = true;
  await nextCheck();
  assert.equal(seen.filters, 1);
  assert.equal(controller.hasNewFilters, true);
  assert.equal(timers.length, 0);
  results.a = matched("blob:a");
  assert.equal(await controller.open(A), true);
  assert.equal(seen.downloads.at(-1), file); // not downloaded twice
  assert.equal(controller.almostReady, false);
  assert.equal(audio.paused, true);
});

test("waiting for the phone slows down, says so after two minutes, and ends", async () => {
  const slow = { ...unscanned("https://a.example/a.mp3", "Still sending"), waiting: { arrived: async () => Promise.reject(new Error("offline")), download: null } };
  const { controller, seen, timers, nextCheck } = setup({ a: slow });
  await controller.open(A);
  for (let i = 0; i < 23; i++) await nextCheck();
  assert.equal(controller.almostReady, true);
  await nextCheck();
  assert.equal(controller.almostReady, false);
  assert.match(seen.status, /hasn't sent the filters/);
  assert.equal(timers[0].ms, 30_000);
  let checks = 0;
  while (timers.length) {
    await nextCheck();
    assert.ok(++checks < 100);
  }
});

test("opening another episode stops waiting for the last one", async () => {
  let finish;
  const coming = { ...unscanned("https://a.example/a.mp3"), waiting: { arrived: () => new Promise((resolve) => (finish = resolve)), download: { bytes: new Uint8Array(1) } } };
  const { controller, seen, timers, nextCheck } = setup({ a: coming, b: matched("blob:b") });
  await controller.open(A);
  const checking = nextCheck();
  await controller.open(B);
  finish(true);
  await checking;
  assert.equal(seen.filters, 0);
  assert.equal(timers.length, 0);
  assert.equal(seen.downloads.at(-1), null);
  assert.equal(controller.hasNewFilters, false);
});

test("a link that doesn't work in a browser is swapped for the file's own address, once", async () => {
  const blocked = { ...unscanned("https://count.example/files.example/a.mp3"), plainSrc: "https://files.example/a.mp3" };
  const { audio, controller, engine, seen } = setup({ a: blocked }, { playback: { positionMs: 60_000, listenedAt: 1 } });
  await controller.open(A);
  audio.fail();
  await new Promise((r) => setTimeout(r, 0));
  assert.equal(audio.src, "https://files.example/a.mp3");
  assert.equal(engine.filterState, "unscanned", "it still asks before playing without filters");
  assert.equal(audio.paused, true);
  assert.equal(engine.lastTimeSec, 60, "it stays where the phone left off");
  audio.fail();
  await new Promise((r) => setTimeout(r, 0));
  assert.equal(engine.filterState, "error");
  assert.equal(seen.status, "Audio could not be loaded");
});

test("an episode playing without filters carries on from the file's own address", async () => {
  const blocked = { ...unscanned("https://count.example/files.example/a.mp3"), plainSrc: "https://files.example/a.mp3" };
  const { audio, controller, engine } = setup({ a: blocked });
  await controller.open(A);
  await controller.play({ userChoseUnfiltered: true });
  audio.fail();
  await new Promise((r) => setTimeout(r, 0));
  assert.equal(audio.src, "https://files.example/a.mp3");
  assert.equal(engine.filterState, "unfiltered");
  assert.equal(audio.paused, false);
});
