import { RECORDED } from "../src/muteSounds.js";
import assert from "node:assert/strict";
import { readdirSync, readFileSync, existsSync } from "node:fs";
import { test } from "node:test";
import { popoutView } from "../src/popout.js";

const episode = { title: "LEGO", showTitle: "Acquired" };
const view = (state, extra = {}) => popoutView({ episode, state, hasAudio: true, paused: true, ...extra });

test("the small player offers to play an unfiltered episode, like the page does", () => {
  const v = view("unscanned");
  assert.equal(v.play, "Play without filtering");
  assert.equal(v.action, "unfiltered");
  assert.equal(v.show, "Acquired · Not filtered yet");
  assert.equal(view("unscanned", { hasAudio: false }).action, null);
});

test("the small player plays and pauses, and waits while an episode gets ready", () => {
  assert.equal(view("matched").play, "Play");
  assert.equal(view("matched", { paused: false }).play, "Pause");
  assert.equal(view("matched").show, "Acquired");
  assert.equal(view("unfiltered").show, "Acquired · Not filtered");
  assert.equal(view("preparing").action, null);
  assert.equal(view("error").action, null);
  assert.equal(popoutView({ episode: null, state: "unscanned", hasAudio: false, paused: true }).action, null);
});

test("everything the page needs is saved for offline use", () => {
  const root = new URL("../", import.meta.url);
  const saved = [...readFileSync(new URL("sw.js", root), "utf8").matchAll(/^ {2}"(\.\/[^"]+)"/gm)].map((m) => m[1]);
  for (const path of saved) assert.ok(existsSync(new URL(path, root)), path);
  const used = new Set();
  const follow = (path) => {
    if (used.has(path)) return;
    used.add(path);
    const code = readFileSync(new URL(path, root), "utf8");
    for (const [, file] of code.matchAll(/(?:from |import\(|new URL\()"(\.[^"]+\.js)"/g)) follow(`./src/${file.replace("./", "")}`);
  };
  follow("./src/app.js");
  for (const [, file] of readFileSync(new URL("index.html", root), "utf8").matchAll(/url\("(\.\/fonts\/[^"]+)"\)/g)) used.add(file);
  for (const id of Object.keys(RECORDED)) used.add(`./sounds/${id}.wav`);
  assert.ok(used.size > 15);
  for (const path of used) assert.ok(saved.includes(path), `${path} isn't in sw.js`);
});
