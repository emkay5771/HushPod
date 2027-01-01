import assert from "node:assert/strict";
import { test } from "node:test";
import { filterBadge, filterOffer, formatDay, formatLength, formatTime, linkProblem, planInfo, segmentKind, segmentLine, segmentName, skippedLine, skippedText } from "../src/labels.js";
import { chaptersIn, readChapters, splitTimes } from "../src/showNotes.js";

const skip = (label, seconds = 60, extra = {}) => ({ start_ms: 0, end_ms: seconds * 1000, action: "skip", label, ...extra });

test("the scan's internal names never reach the listener", () => {
  for (const label of ["DAI Ad Break", "Suggested Ad", "sponsor read", "", undefined]) {
    assert.equal(skippedText(skip(label)), "Skipped a sponsor (1:00)");
  }
  assert.equal(skippedText(skip("Membership Pitch", 95)), "Skipped a membership pitch (1:35)");
  assert.equal(skippedText(skip("DAI Ad Break", 30, { unchecked: true })), "Skipped a part your phone hasn't filtered (0:30)");
  assert.equal(segmentName(skip("House Promo")), "Show promo, skipped");
});

test("times, lengths and days read naturally", () => {
  assert.equal(formatTime(5), "0:05");
  assert.equal(formatTime(3723), "1:02:03");
  assert.equal(formatTime(NaN), "–:––");
  assert.equal(formatLength(20_000), "1 min");
  assert.equal(formatLength(60 * 60_000), "1 hr");
  assert.equal(formatLength(95 * 60_000), "1 hr 35 min");
  assert.equal(formatLength(0), "");
  const now = new Date(2026, 11, 28, 9);
  assert.equal(formatDay(new Date(2026, 11, 28, 1).getTime(), now), "Today");
  assert.equal(formatDay(new Date(2026, 11, 27, 23).getTime(), now), "Yesterday");
  assert.equal(formatDay(new Date(2026, 11, 24, 23).getTime(), now), "4 days ago");
  assert.match(formatDay(new Date(2025, 5, 3).getTime(), now), /2025/);
  assert.equal(formatDay(0, now), "");
});

test("a wrong code says how many tries are left, and an expired one asks for a new QR code", () => {
  assert.deepEqual(linkProblem({ code: "INVALID_CODE", data: { attemptsRemaining: 1 } }), { text: "That code isn't right. You have 1 try left.", needsNewCode: false });
  assert.equal(linkProblem({ code: "EXPIRED" }).needsNewCode, true);
  assert.equal(linkProblem({ code: "TOO_MANY_ATTEMPTS" }).needsNewCode, true);
  assert.match(linkProblem(new TypeError("Failed to fetch")).text, /Check your connection/);
});

test("times in episode notes are found, and other numbers are left alone", () => {
  assert.deepEqual(splitTimes("Start 1:30 then 1:02:03."), ["Start ", { label: "1:30", seconds: 90 }, " then ", { label: "1:02:03", seconds: 3723 }, "."]);
  assert.deepEqual(splitTimes("Psalm 12:75, 3:1 odds"), ["Psalm 12:75, 3:1 odds"]);
});

test("each filtered part has a line with its time, what happened and why", () => {
  assert.deepEqual(segmentLine({ start_ms: 62_000, end_ms: 125_000, action: "skip", label: "House Promo" }), { kind: "skip", time: "1:02 – 2:05", action: "Skipped", name: "Show promo" });
  assert.deepEqual(segmentLine({ start_ms: 62_000, end_ms: 62_500, action: "bleep" }), { kind: "word", time: "1:02", action: "Bleeped", name: "Filtered word" });
});

test("chapters are read from notes only when the lines really are a list of times", () => {
  const lines = ["In this episode:", "0:00 Cold open", "(5:45) - The shed", "• 1:02:03 “Letters”", "Thanks for listening"];
  assert.deepEqual(chaptersIn(lines).map((c) => [c.seconds, c.title, c.line]), [[0, "Cold open", 1], [345, "The shed", 2], [3723, "“Letters”", 3]]);
  assert.deepEqual(chaptersIn(["5:45 Only one"]), []);
  assert.deepEqual(chaptersIn(["9:00 Morning show", "5:30 Evening show"]), []);
  assert.deepEqual(chaptersIn(["We met at 5:45 that day", "It was 6:10 by then"]), []);
});

test("a chapters file that isn't one gives no chapters", () => {
  assert.deepEqual(readChapters({ chapters: [{ startTime: 0, title: "A" }, { startTime: 9.5, title: "B" }, { startTime: 20, title: "Hidden", toc: false }] }), [{ seconds: 0, title: "A" }, { seconds: 9.5, title: "B" }]);
  for (const bad of [null, {}, { chapters: "x" }, { chapters: [null, { startTime: "1", title: "A" }] }]) assert.deepEqual(readChapters(bad), []);
});

test("the badge says which filter is off", () => {
  const badge = (skipAds, filterWords) => filterBadge("matched", { skipAds, filterWords }).text;
  assert.deepEqual([badge(true, true), badge(true, false), badge(false, true), badge(false, false)], ["Filtered", "Words not filtered", "Ads not skipped", "Filters off"]);
  assert.deepEqual([filterBadge("unscanned").text, filterBadge("error").text], ["Not filtered", "Couldn't load"]);
  // While the phone is still sending the filters, unless the listener plays it without them.
  assert.deepEqual(["unscanned", "unfiltered"].map((state) => filterBadge(state, { almostReady: true }).text), ["Almost ready", "Not filtered"]);
});

test("the list says what plays when a filter is off or changed here", () => {
  const word = { start_ms: 0, end_ms: 500, action: "bleep" };
  assert.equal(segmentLine(word, { wordMode: "mute" }).action, "Muted");
  assert.deepEqual([segmentLine(word, { filterWords: false }).action, segmentLine(word, { filterWords: false }).kind], ["Plays", "off"]);
  assert.equal(segmentLine({ start_ms: 0, end_ms: 9000, action: "mark" }, { skipAds: false }).action, "Not skipped");
});

test("the transcript names what was skipped", () => {
  const line = (seconds, label, extra) => skippedLine({ start_ms: 0, end_ms: seconds * 1000, label, ...extra });
  assert.equal(line(60, "DAI Ad Break"), "1 min of ads skipped");
  assert.equal(line(45), "45 sec of ads skipped");
  assert.equal(line(40, "Intro / Outro"), "Intro or outro skipped (40 sec)");
});

test("the plan is named the way the app names it", () => {
  const now = new Date(2026, 11, 29);
  const base = { planId: "plus", status: "ACTIVE", isTrial: false, autoRenewing: true, periodEndEpochSec: new Date(2026, 11, 31, 12).getTime() / 1000, remainingSeconds: 3600 };
  const day = new Date(2026, 11, 31, 12).toLocaleDateString(undefined, { month: "short", day: "numeric" });
  assert.deepEqual(planInfo(base, now), { active: true, name: "HushPod Plus Standard", details: [`Renews ${day}`, "1 hr of cloud filtering left"] });
  assert.deepEqual(planInfo({ ...base, isTrial: true, autoRenewing: false, planId: "pro" }, now).name, "HushPod Plus Pro, free trial");
  assert.equal(planInfo({ ...base, autoRenewing: false }, now).details[0], `Ends ${day}`);
  assert.deepEqual(planInfo({ planId: "free", status: "EXPIRED", remainingSeconds: 0 }), { active: false, name: "Free", details: [] });
  assert.equal(planInfo({ planId: "topup", status: "ACTIVE", remainingSeconds: 7200 }).active, false);
  assert.equal(planInfo(undefined).active, false);
});

test("an action from a newer app isn't shown as something it isn't", () => {
  assert.equal(segmentKind({ action: "something new" }), null);
});

test("asking to filter an episode shows the hours, and offers the phone when that costs none", () => {
  const offer = filterOffer({ durationMs: 72 * 60_000, remainingSeconds: 38.5 * 3600 });
  assert.deepEqual([offer.title, offer.needed, offer.have, offer.action, offer.phone], ["Filter this episode now?", "1 hr 12 min", "38 hr 30 min", "Filter now", ""]);
  assert.match(offer.text, /up to the length/);
  const free = filterOffer({ durationMs: 60_000, remainingSeconds: 3600, phoneIsFree: true });
  assert.ok(free.canAdd && /without using cloud hours/.test(free.phone));
  assert.equal(filterOffer({ durationMs: 60_000, remainingSeconds: 3600, phoneIsFree: true, queued: true }).canAdd, false);
  const short = filterOffer({ durationMs: 7_200_000, remainingSeconds: 1200 });
  assert.ok(short.canFilter && short.title === "Not enough cloud hours" && short.action === "Try anyway");
  assert.equal(filterOffer({ durationMs: 7_200_000, remainingSeconds: 0 }).canFilter, false);
  assert.match(filterOffer({ durationMs: 0, remainingSeconds: 3600 }).needed, /not listed/);
});
