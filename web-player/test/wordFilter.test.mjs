// Reads the same examples as the phone's WordFilterParityTest.kt. Run with: node --test
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import {
  compileCustomPattern,
  findUnusableRules,
  isRuleActiveFor,
  matchWords,
  redactTranscriptText,
} from "../src/wordFilter.js";

const shared = JSON.parse(readFileSync(new URL("../../shared/filter-test-cases.json", import.meta.url), "utf8"));

for (const c of shared.cases) {
  test(`shared example: ${c.name}`, () => {
    const found = matchWords(c.settings, c.words, c.customRules, { mergeAcrossRules: false });
    assert.deepEqual(found.map((m) => m.text), c.expectedTexts);
    assert.deepEqual(
      found.map((m) => ({ startMs: m.startMs, endMs: m.endMs })),
      c.expectedWindows
    );
  });
}

for (const c of shared.ruleActiveCases) {
  test(`shared rule check: ${c.name}`, () => {
    assert.equal(isRuleActiveFor(c.ruleId, c.settings), c.expected);
  });
}

test("a pattern keeps its meaning after the harmless escapes are removed", () => {
  assert.ok(compileCustomPattern("dum\\-dum").test("dum-dum"));
  assert.ok(compileCustomPattern("^\\p{L}+\\-x$").test("שלום-x"));
  assert.ok(!compileCustomPattern("^\\p{L}+\\-x$").test("p{L}-x"));
  assert.ok(compileCustomPattern("a\\.b").test("a.b"));
  assert.ok(!compileCustomPattern("a\\.b").test("axb"));
});

test("a pattern the browser can't run is reported, not skipped quietly", () => {
  const rules = [
    { id: 1, pattern: "\\Aword", isRegex: true },
    { id: 2, pattern: "fine", isRegex: true },
    { id: 3, pattern: "(", isRegex: true, enabled: false },
  ];
  assert.deepEqual(findUnusableRules(rules).map((r) => r.id), [1]);
});

test("a transcript hides only the filtered words, not short words next to them", () => {
  const words = [
    { text: "a", startMs: 1000, endMs: 1040 },
    { text: "shit", startMs: 1050, endMs: 1300 },
    { text: "I", startMs: 1310, endMs: 1350 },
  ];
  const settings = { profanity: "STANDARD", explicit: false, religious: false };
  assert.equal(redactTranscriptText(settings, words), "a [filtered] I");
  assert.equal(redactTranscriptText({ profanity: "?" }, words), null);
});
