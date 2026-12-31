import assert from "node:assert/strict";
import test from "node:test";
import { comingUp, folderColor, folderOf, inProgress, libraryCards, moveShow, findEpisodes, newFolder, nextInQueue, nextInStation, playedElsewhere, safeColor, showsIn, stationEpisodes, withNext } from "../src/library.js";
import { SyncLoop } from "../src/syncLoop.js";

const subscriptions = ["The Zebra", "Apple", "Mango"].map((title) => ({ title, author: `By ${title}`, feedUrl: title }));
const folders = [
  { id: "f1", name: "Fruit", feedUrls: ["Mango", "Gone"], sortOrder: 0 },
  { id: "f2", name: "Empty", feedUrls: [], sortOrder: 4 },
];

test("shows in a folder aren't repeated outside it, and searching still finds them", () => {
  const all = libraryCards({ folders, subscriptions });
  assert.deepEqual(all.folders.map((f) => [f.folder.id, f.shows.map((s) => s.title)]), [["f1", ["Mango"]], ["f2", []]]);
  assert.deepEqual(all.shows.map((s) => s.title), ["Apple", "The Zebra"]);
  const found = libraryCards({ folders, subscriptions }, " mango ");
  assert.deepEqual([found.folders.length, found.shows.map((s) => s.title)], [0, ["Mango"]]);
});

test("a show moves out of its old folder when it goes into another", () => {
  const changed = moveShow(folders, "Mango", "f2");
  assert.deepEqual(changed.map((f) => [f.id, f.feedUrls]), [["f1", ["Gone"]], ["f2", ["Mango"]]]);
  assert.deepEqual(moveShow(folders, "Mango", null).map((f) => f.id), ["f1"]);
  assert.deepEqual(moveShow(folders, "Mango", "f1"), []);
});

test("a show filed twice at once is only in the first folder", () => {
  const twice = [folders[0], { ...folders[1], feedUrls: ["Mango"] }];
  assert.equal(folderOf(twice, "Mango").id, "f1");
  assert.deepEqual(showsIn(twice[1], { folders: twice, subscriptions }), []);
});

test("a new folder goes last, and colors from synced data can't carry styles", () => {
  assert.equal(newFolder(folders, "New", 2, "x").sortOrder, 5);
  assert.equal(newFolder([], "New", 0, "x").sortOrder, 0);
  assert.equal(folderColor({ colorIndex: 7 }), "#7A4E48");
  assert.equal(folderColor({ colorIndex: "url(x)" }), "#4A6572");
  assert.equal(safeColor("red;background:url(https://x)"), "#5EEAD4");
});

const ep = (guid) => ({ guid, feedUrl: "f", title: guid });
const station = { id: "s", episodes: [ep("1"), ep("2"), ep("3")] };

test("a station goes on to its next unplayed episode and stops at the end", () => {
  const played = (e) => e.guid === "2";
  assert.deepEqual(stationEpisodes(station, played).map((e) => [e.guid, e.stationId]), [["1", "s"], ["3", "s"]]);
  assert.equal(nextInStation(station, ep("1"), played).guid, "3");
  assert.equal(nextInStation(station, ep("3"), played), null);
  assert.equal(nextInStation(station, ep("not there"), played).guid, "1");
});

test("In Progress has started episodes only, the latest first, with a name for each", () => {
  const at = (guid, positionMs, listenedAt, more = {}) => ({ guid, feedUrl: "Apple", positionMs, durationMs: 600_000, listenedAt, ...more });
  const list = inProgress({
    playback: [at("old", 60_000, 1, { title: "Old one" }), at("new", 60_000, 2), at("barely", 5_000, 3), at("done", 60_000, 4, { played: true }), at("end", 590_000, 5)],
    queue: [{ guid: "new", feedUrl: "Apple", title: "From Up Next" }],
    stations: [],
    subscriptions,
  });
  assert.deepEqual(list.map((e) => [e.title, e.showTitle]), [["From Up Next", "Apple"], ["Old one", "Apple"]]);
});

test("an episode in a station with its own filters never falls back to the normal ones", () => {
  const loop = new SyncLoop({}, {});
  const sha = "a".repeat(64);
  loop._applyRecord("segments", "k", { file_sha256: sha, original_feed_url: "f", episode_guid: "1", segments: ["normal"] });
  loop._applyRecord("station", "s", { id: "s", ownFilters: true, segments: { [sha]: ["station"] } });
  loop._applyRecord("station", "t", { id: "t", ownFilters: true, segments: {} });
  loop._applyRecord("station", "u", { id: "u", ownFilters: false });
  const find = (stationId) => loop.findSegments({ guid: "1", feedUrl: "f", stationId })?.segments ?? null;
  assert.deepEqual([find(undefined), find("s"), find("t"), find("u")], [["normal"], ["station"], null, ["normal"]]);
});

test("folders and stations are kept in the phone's order and can be deleted", () => {
  const loop = new SyncLoop({}, {});
  loop._applyRecord("folder", "a", { id: "a", sortOrder: 2 });
  loop._applyRecord("folder", "b", { id: "b", sortOrder: 1 });
  assert.deepEqual(loop.snapshot().folders.map((f) => f.id), ["b", "a"]);
  loop._deleteRecord("folder", "b");
  assert.deepEqual(loop.snapshot().folders.map((f) => f.id), ["a"]);
});

test("the list beside the player shows what comes next, never what's playing", () => {
  const list = ["a", "b", "c"];
  const next = (playing) => comingUp(list, (x) => x === playing);
  assert.deepEqual([next("a"), next("b"), next("c"), next("z")], [["b", "c"], ["c"], ["a", "b"], list]);
});

test("Up Next goes on after an episode that's in the list, and with the first one after any other", () => {
  const [a, b, c] = ["a", "b", "c"].map((guid) => ({ guid, feedUrl: "f" }));
  assert.deepEqual([nextInQueue([a, b, c], b), nextInQueue([a, b, c], c), nextInQueue([], a)], [c, null, null]);
  assert.equal(nextInQueue([b, c], a), b, "the phone takes what's playing out of the list");
  assert.equal(nextInQueue([{ guid: "a", feedUrl: "other" }, b], a).feedUrl, "other", "the same number in another show");
});

test("a paused page follows another device only for a different episode that was played later", () => {
  const a = { guid: "a", feedUrl: "f" };
  const b = { guid: "b", feedUrl: "f" };
  assert.equal(playedElsewhere(a, 1000, { currentEpisode: b, currentAt: 2000 }), true);
  assert.equal(playedElsewhere(a, 3000, { currentEpisode: b, currentAt: 2000 }), false, "used here since");
  assert.equal(playedElsewhere(a, 1000, { currentEpisode: { ...a }, currentAt: 2000 }), false, "the same one");
  assert.equal(playedElsewhere(a, 1000, { currentEpisode: null, currentAt: 2000 }), false, "finished elsewhere");
  assert.equal(playedElsewhere(a, 0, { currentEpisode: b, currentAt: 0 }), false, "an older app that doesn't say when");
});

test("Play next goes after the playing episode, or first when that isn't in the list", () => {
  const [a, b, c, d] = ["a", "b", "c", "d"].map((guid) => ({ guid, feedUrl: "f", episodeId: guid.charCodeAt(0) }));
  const names = (list) => list.map((e) => e.guid).join("");
  assert.equal(names(withNext([a, b, c], d, a)), "adbc");
  assert.equal(names(withNext([b, c], d, a)), "dbc", "the phone takes what's playing out of the list");
  assert.equal(names(withNext([b, c], d, null)), "dbc", "nothing is open");
  assert.equal(names(withNext([a, b, c], c, a)), "acb", "moved, not added twice");
  assert.equal(names(withNext([b, a, c], b, a)), "abc", "from before the playing one");
  assert.equal(names(withNext([a, b], a, a)), "ab", "the playing one can't be next");
  assert.equal(withNext([a, b, c], { ...c, episodeId: 0 }, a)[1].episodeId, c.episodeId, "keeps what the phone saved with it");
});

test("a show's episodes are found by the words in their titles, in either order", () => {
  const all = ["The Café, Part 2", "Rockets", "The café, part 1"].map((title, i) => ({ title, guid: String(i) }));
  const found = (options) => findEpisodes(all, options).map((e) => e.guid).join("");
  assert.deepEqual([found(), found({ oldestFirst: true })], ["012", "210"]);
  assert.equal(found({ typed: " part CAFE " }), "02", "any order, without accents or capitals");
  assert.equal(found({ typed: "cafe", oldestFirst: true }), "20");
  assert.equal(found({ typed: "moon" }), "");
  assert.equal(all[0].guid, "0", "the feed itself stays in order");
});
