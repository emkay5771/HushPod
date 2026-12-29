import { FakeAudio, FakeAudioContext } from "./helpers.mjs";
import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { test } from "node:test";
import { HushAudioEngine } from "../src/audioEngine.js";
import { knownSound, RECORDED, soundName, soundUrl, TONES } from "../src/muteSounds.js";

const WORD = [{ start_ms: 1000, end_ms: 2500, action: "bleep", label: "" }];

/** Plays up to just before a filtered word, with [sound] picked on the phone. */
async function playWord({ sound, wordMode = "match", loadSound = async (id) => ({ id }) }) {
  const engine = new HushAudioEngine(new FakeAudio(), { loadSound });
  engine.setFilterPrefs({ wordMode });
  await engine.setMuteSound(sound);
  engine.setEpisode({ src: "blob:a", segments: WORD, state: "matched" });
  await engine.play();
  engine.audio.at(0.9);
  engine._stopScheduler();
  return { engine, ctx: FakeAudioContext.last };
}

test("the phone's recorded sound covers the word and repeats until it ends", async () => {
  const { engine, ctx } = await playWord({ sound: "quack" });
  assert.equal(ctx.oscillators.length, 0);
  const [clip] = ctx.clips;
  assert.equal(clip.buffer.id, "quack");
  assert.equal(clip.loop, true);
  assert.ok(Math.abs(clip.startedAt - 0.1) < 1e-9);
  assert.ok(Math.abs(clip.stoppedAt - 1.62) < 1e-9);
  assert.equal(clip.to.to, engine.outNode); // So the volume and mute buttons cover it.
  engine.pause();
  assert.equal(clip.stoppedAt, "now");
});

test("the three free tones match the phone's", async () => {
  for (const [sound, hz, levels] of [["soft", 620, [0.11]], ["warm", 440, [0.0923, 0.0258, 0.0092]], ["classic", 1000, [0.34]]]) {
    const { ctx } = await playWord({ sound });
    const [osc] = ctx.oscillators;
    assert.equal(osc.frequency.value, hz);
    assert.deepEqual([...osc.wave.sines].slice(1).map((x) => x.toFixed(4)), levels.map((x) => x.toFixed(4)), sound);
    assert.equal(osc.wave.options.disableNormalization, true);
  }
});

test("an older app, a newer sound or the person's own sound plays the soft tone", async () => {
  for (const sound of [undefined, null, "", "kazoo", "constructor", 7]) {
    assert.equal(knownSound(sound), "soft");
    assert.equal(soundName(sound), null);
    const { ctx } = await playWord({ sound });
    assert.equal(ctx.clips.length, 0);
    assert.equal(ctx.oscillators[0].frequency.value, 620);
  }
});

test("Bleep picked in the browser is the soft tone, whatever the phone plays", async () => {
  const { ctx } = await playWord({ sound: "quack", wordMode: "bleep" });
  assert.equal(ctx.clips.length, 0);
  assert.equal(ctx.oscillators.length, 1);
});

test("a sound that can't be read leaves the tone, and is tried again", async () => {
  let tries = 0;
  const loadSound = async (id) => {
    tries += 1;
    if (tries === 1) throw new Error("offline");
    return { id };
  };
  const { engine, ctx } = await playWord({ sound: "glass", loadSound });
  assert.equal(ctx.oscillators.length, 1);
  await engine.setMuteSound("glass");
  await engine.setMuteSound("glass");
  assert.equal(tries, 2);
  engine.resetSchedule();
  engine.audio.at(0.9);
  assert.equal(ctx.clips[0].buffer.id, "glass");
  engine._stopScheduler();
});

test("a sound picked on the phone while an episode plays is used for the next word", async () => {
  const { engine, ctx } = await playWord({ sound: "soft" });
  await engine.setMuteSound("drum");
  engine.resetSchedule();
  engine.audio.at(0.95);
  assert.equal(ctx.clips.at(-1).buffer.id, "drum");
  engine._stopScheduler();
});

test("every recorded sound has a small mono file, and the names match the phone's list", () => {
  for (const id of Object.keys(RECORDED)) {
    assert.ok(existsSync(soundUrl(id)), id);
    const wav = readFileSync(soundUrl(id));
    assert.equal(wav.toString("latin1", 0, 4) + wav.toString("latin1", 8, 12), "RIFFWAVE");
    assert.equal(wav.readUInt16LE(22), 1);
    assert.ok(wav.length < 40_000, id);
  }
  const app = new URL("../../app/src/main/java/app/hushpod/SoundChoice.kt", import.meta.url);
  const phone = [...readFileSync(app, "utf8").matchAll(/^ {4}[A-Z_]+\("([a-z]+)", R\.string/gm)].map((m) => m[1]);
  assert.deepEqual(phone.sort(), Object.keys(RECORDED).sort());
  const tones = new URL("../../core/automute-engine/src/main/java/app/hushpod/automute/dsp/BleepTone.kt", import.meta.url);
  const [, styles] = readFileSync(tones, "utf8").match(/enum class BleepStyle \{\s+([A-Z, ]+);/);
  assert.deepEqual(styles.toLowerCase().split(", "), Object.keys(TONES));
});
