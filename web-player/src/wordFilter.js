// Faithful JS port of core/automute-engine/src/main/java/app/hushpod/automute/matcher/
// (BuiltInFilters.kt, WordForms.kt, WordMatcher.kt).
// Verified against shared/filter-test-cases.json alongside WordFilterParityTest.kt.

export const BUILT_IN_MIN_ID = 9_000_000_000;
export const PROFANITY_BASE_ID = 9_100_000_000;
export const EXPLICIT_BASE_ID = 9_200_000_000;
export const RELIGIOUS_BASE_ID = 9_300_000_000;

export const CATEGORY_PROFANITY = "Profanity";
export const CATEGORY_EXPLICIT = "Explicit Content";
export const CATEGORY_RELIGIOUS = "Religious";

const PROFANITY_LEVELS = new Set(["OFF", "LIGHT", "STANDARD", "STRICT"]);

export function profanityMutes(level, severity) {
  const norm = String(level || "").toUpperCase();
  if (norm === "OFF") return false;
  if (norm === "LIGHT") return severity === "STRONG";
  if (norm === "STANDARD") return severity !== "MILD";
  if (norm === "STRICT") return true;
  return null; // Unknown level -> fail closed
}

// Order matches BuiltInFilters.PROFANITY exactly (IDs follow indices).
export const PROFANITY = [
  { pattern: "fuck", severity: "STRONG", shown: true, matchPlurals: true },
  { pattern: "fucking", severity: "STRONG", shown: false, matchPlurals: true },
  { pattern: "fucked", severity: "STRONG", shown: false, matchPlurals: true },
  { pattern: "fucker", severity: "STRONG", shown: false, matchPlurals: true },
  { pattern: "f***", severity: "STRONG", shown: false, matchPlurals: true },
  { pattern: "f**k", severity: "STRONG", shown: false, matchPlurals: true },
  { pattern: "motherfucker", severity: "STRONG", shown: true, matchPlurals: true },
  { pattern: "cunt", severity: "STRONG", shown: true, matchPlurals: true },
  { pattern: "c***", severity: "STRONG", shown: false, matchPlurals: true },
  { pattern: "cock", severity: "STRONG", shown: true, matchPlurals: true },
  { pattern: "pussy", severity: "STRONG", shown: true, matchPlurals: true },
  { pattern: "p****", severity: "STRONG", shown: false, matchPlurals: true },
  { pattern: "shit", severity: "MODERATE", shown: true, matchPlurals: true },
  { pattern: "shitting", severity: "MODERATE", shown: false, matchPlurals: true },
  { pattern: "shitty", severity: "MODERATE", shown: false, matchPlurals: true },
  { pattern: "s***", severity: "MODERATE", shown: false, matchPlurals: true },
  { pattern: "s**t", severity: "MODERATE", shown: false, matchPlurals: true },
  { pattern: "bullshit", severity: "MODERATE", shown: true, matchPlurals: true },
  { pattern: "bitch", severity: "MODERATE", shown: true, matchPlurals: true },
  { pattern: "bitching", severity: "MODERATE", shown: false, matchPlurals: true },
  { pattern: "b****", severity: "MODERATE", shown: false, matchPlurals: true },
  { pattern: "asshole", severity: "MODERATE", shown: true, matchPlurals: true },
  { pattern: "a**hole", severity: "MODERATE", shown: false, matchPlurals: true },
  { pattern: "dick", severity: "MODERATE", shown: true, matchPlurals: true },
  { pattern: "d***", severity: "MODERATE", shown: false, matchPlurals: true },
  { pattern: "bastard", severity: "MODERATE", shown: true, matchPlurals: true },
  { pattern: "ass", severity: "MILD", shown: true, matchPlurals: true },
  { pattern: "a**", severity: "MILD", shown: false, matchPlurals: true },
  { pattern: "damn", severity: "MILD", shown: true, matchPlurals: true },
  { pattern: "damned", severity: "MILD", shown: false, matchPlurals: true },
  { pattern: "crap", severity: "MILD", shown: true, matchPlurals: false },
  { pattern: "hell", severity: "MILD", shown: true, matchPlurals: true },
  { pattern: "piss", severity: "MILD", shown: true, matchPlurals: true },
];

// Order matches PresetDictionaries.EXPLICIT_CONTENT_PRESET / BuiltInFilters.EXPLICIT exactly.
export const EXPLICIT = [
  "sex", "sexual", "sexually", "porn", "pornography",
  "orgasm", "masturbate", "masturbation", "erotic",
  "genitals", "penis", "vagina", "clitoris", "intercourse",
  "nsfw", "blowjob", "handjob",
].map((pattern) => ({ pattern, matchPlurals: true }));

// Order matches BuiltInFilters.RELIGIOUS exactly.
export const RELIGIOUS = [
  { pattern: "oh my god", shown: true, matchPlurals: true },
  { pattern: "oh god", shown: true, matchPlurals: true },
  { pattern: "for god's sake", shown: true, matchPlurals: true },
  { pattern: "swear to god", shown: true, matchPlurals: true },
  { pattern: "jesus christ", shown: true, matchPlurals: true },
  { pattern: "goddamn", shown: true, matchPlurals: true },
  { pattern: "goddamned", shown: false, matchPlurals: true },
  { pattern: "goddamnit", shown: false, matchPlurals: true },
  { pattern: "goddammit", shown: false, matchPlurals: true },
];

const EMBEDDED_STEMS = [
  { stem: "fuck", activatedBy: ["fuck"], exceptions: null },
  {
    stem: "shit",
    activatedBy: ["shit"],
    exceptions: /rei?shit|shitah?s?(?![a-z])|shito[ts]|shitt(im|ah)|shituf|girgashit|elkoshit|[ck]ushit|mishit|washit|shitak|shitzu|shital|shitij|shitepoke|brushit|marshit|kaneshit|koreishit|mackintoshit/i,
  },
  { stem: "bitch", activatedBy: ["bitch"], exceptions: null },
  { stem: "cunt", activatedBy: ["cunt"], exceptions: /scunthorp|placunt/i },
  { stem: "porn", activatedBy: ["porn", "pornography"], exceptions: /agaporn|eporn/i },
  { stem: "masturbat", activatedBy: ["masturbate", "masturbation"], exceptions: null },
  { stem: "orgasm", activatedBy: ["orgasm"], exceptions: null },
  { stem: "blowjob", activatedBy: ["blowjob"], exceptions: null },
  { stem: "handjob", activatedBy: ["handjob"], exceptions: null },
];

const DERIVED_FORMS = {
  ass: ["assed", "dumbass", "jackass", "smartass", "badass", "asshat", "asswipe", "kickass", "hardass", "fatass", "lardass"],
  damn: ["goddamn", "goddamned", "goddamnit", "goddammit", "dammit", "damnit", "damnedest", "damndest"],
  dick: ["dickhead", "dickish", "dickwad", "dicking"],
  cock: ["cocksucker", "cocksucking"],
  crap: ["crappy", "crappier", "crappiest", "crapped", "crapping", "crapper", "crapload", "crapshoot", "bullcrap"],
  piss: ["pissed", "pissing", "pissy"],
  genitals: ["genitalia"],
  vagina: ["vaginal"],
  clitoris: ["clitoral"],
  erotic: ["erotica", "eroticism"],
};

const SAFE_CONTRACTIONS = new Set(["he'll", "he\u2019ll"]);
const MASKED_PROFANITY_MAP = {
  "f***": "fuck",
  "f**k": "fuck",
  "f***ing": "fucking",
  "s***": "shit",
  "s**t": "shit",
  "b****": "bitch",
  "a**": "ass",
  "a**hole": "asshole",
  "c***": "cunt",
  "d***": "dick",
  "p****": "pussy",
};

const MASKED_RE = /^[a-z]+(\*{2,}[a-z]*|\*+[a-z][a-z*]*)$/;
const NAME_GUARDED = new Set(["dick", "dicks"]);
const SENTENCE_END = new Set([".", "!", "?", ",", ";", ":"]);
const INITIAL_RE = /^[A-Z]\.$/;
const PRONOUN_I = new Set(["I", "I'm", "I've", "I'll", "I'd"]);

export function hasValidFilterSettings(settings) {
  if (!settings || typeof settings !== "object") return false;
  const level = String(settings.profanity || "").toUpperCase();
  if (!PROFANITY_LEVELS.has(level)) return false;
  return typeof settings.explicit === "boolean" && typeof settings.religious === "boolean";
}

export function isBuiltInId(id) {
  return Number(id) >= BUILT_IN_MIN_ID;
}

/**
 * Returns whether a stored MuteSegment ruleId should be muted under `settings`.
 * Fails closed (returns null) if `settings` is missing or unknown.
 */
export function isRuleActiveFor(ruleId, settings) {
  if (!hasValidFilterSettings(settings)) return null;
  const id = Number(ruleId);
  if (!isBuiltInId(id)) return true;
  if (id >= PROFANITY_BASE_ID && id < PROFANITY_BASE_ID + PROFANITY.length) {
    const entry = PROFANITY[id - PROFANITY_BASE_ID];
    return Boolean(profanityMutes(settings.profanity, entry.severity));
  }
  if (id >= EXPLICIT_BASE_ID && id < EXPLICIT_BASE_ID + EXPLICIT.length) {
    return settings.explicit;
  }
  if (id >= RELIGIOUS_BASE_ID && id < RELIGIOUS_BASE_ID + RELIGIOUS.length) {
    return settings.religious;
  }
  return false;
}

export function normalizeToken(raw) {
  let trimmed = String(raw || "").trim().toLowerCase();
  // Fix #9: Preserve Unicode letters & digits (matches Kotlin isLetterOrDigit for Hebrew, accents, etc.).
  trimmed = trimmed.replace(/^[^\p{L}\p{N}*]+|[^\p{L}\p{N}*]+$/gu, "");
  if (Object.prototype.hasOwnProperty.call(MASKED_PROFANITY_MAP, trimmed)) {
    return MASKED_PROFANITY_MAP[trimmed];
  }
  if (SAFE_CONTRACTIONS.has(trimmed)) return "he'll";
  return trimmed.replace(/['\u2019]/g, "");
}

function isMasked(norm) {
  return MASKED_RE.test(norm);
}

function escapeRegExp(s) {
  return s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

function maskPattern(norm) {
  return new RegExp("^" + norm.split("*").map((p) => (p ? escapeRegExp(p) : "")).join("[a-z]") + "$");
}

function isCapitalized(text) {
  if (!text) return false;
  const stripped = String(text).trim().replace(/^[^a-zA-Z]+/, "");
  return stripped.length > 0 && stripped[0] >= "A" && stripped[0] <= "Z";
}

function isNameUse(norm, words, i) {
  if (!NAME_GUARDED.has(norm)) return false;
  const raw = String(words[i].text || "").trim().replace(/^[^a-zA-Z]+/, "");
  if (!raw || raw[0] < "A" || raw[0] > "Z") return false;

  const next = words[i + 1] ? String(words[i + 1].text || "").trim() : null;
  const lastChar = raw[raw.length - 1];
  const nameByNext = !SENTENCE_END.has(lastChar) && isCapitalized(next) && !PRONOUN_I.has(next);

  const prev = words[i - 1] ? String(words[i - 1].text || "").trim() : null;
  const prevEndsSentence = prev !== null && SENTENCE_END.has(prev[prev.length - 1]) && !INITIAL_RE.test(prev);
  const nameByPrev = isCapitalized(prev) && !prevEndsSentence;

  return nameByNext || nameByPrev;
}

function putWithPlurals(exactMap, base, rule, plurals = true, iesPlural = true) {
  if (!exactMap.has(base)) exactMap.set(base, rule);
  if (!plurals) return;
  if (
    base.endsWith("s") ||
    base.endsWith("x") ||
    base.endsWith("z") ||
    base.endsWith("ch") ||
    base.endsWith("sh")
  ) {
    if (!exactMap.has(`${base}es`)) exactMap.set(`${base}es`, rule);
  } else {
    if (!exactMap.has(`${base}s`)) exactMap.set(`${base}s`, rule);
    if (!exactMap.has(`${base}es`)) exactMap.set(`${base}es`, rule);
    if (iesPlural && base.length > 2 && base.endsWith("y") && !"aeiou".includes(base[base.length - 2])) {
      const ies = `${base.slice(0, -1)}ies`;
      if (!exactMap.has(ies)) exactMap.set(ies, rule);
    }
  }
}

export function buildRulesForSettings(settings, customRules = []) {
  if (!hasValidFilterSettings(settings)) return null;
  const rules = [];
  if (settings.religious) {
    RELIGIOUS.forEach((e, i) => {
      rules.push({
        id: RELIGIOUS_BASE_ID + i,
        pattern: e.pattern,
        matchPlurals: e.matchPlurals !== false,
        enabled: true,
        category: CATEGORY_RELIGIOUS,
        action: "bleep",
      });
    });
  }
  PROFANITY.forEach((e, i) => {
    if (profanityMutes(settings.profanity, e.severity)) {
      rules.push({
        id: PROFANITY_BASE_ID + i,
        pattern: e.pattern,
        matchPlurals: e.matchPlurals !== false,
        enabled: true,
        category: CATEGORY_PROFANITY,
        action: "bleep",
      });
    }
  });
  if (settings.explicit) {
    EXPLICIT.forEach((e, i) => {
      rules.push({
        id: EXPLICIT_BASE_ID + i,
        pattern: e.pattern,
        matchPlurals: e.matchPlurals !== false,
        enabled: true,
        category: CATEGORY_EXPLICIT,
        action: "bleep",
      });
    });
  }
  for (const r of customRules || []) {
    if (r && r.pattern && r.enabled !== false) {
      rules.push({
        id: r.id ?? 1,
        pattern: r.pattern,
        isRegex: Boolean(r.isRegex),
        matchPlurals: r.matchPlurals !== false,
        enabled: true,
        category: r.category || "Custom",
        action: r.action || "bleep",
      });
    }
  }
  return rules;
}

/**
 * Compiles a custom pattern written for the phone (Java regex rules) for the browser.
 *
 * JavaScript's `u` flag is needed for Hebrew and accented letters, but it rejects harmless escapes
 * that Java allows, such as `\\-`, `\\'` and `\\@`. Those are unescaped here. Dropping the flag
 * instead would silently change what `\\p{L}` or `\\A` mean. Returns null if the browser can't run it.
 */
export function compileCustomPattern(rawPattern) {
  const pattern = String(rawPattern).replace(/^\(\?i\)/, "");
  let out = "";
  let inClass = false;
  for (let i = 0; i < pattern.length; i++) {
    const ch = pattern[i];
    if (ch === "\\" && i + 1 < pattern.length) {
      const next = String.fromCodePoint(pattern.codePointAt(i + 1));
      const needsEscape = /[A-Za-z0-9^$\\.*+?()[\]{}|/]/.test(next) || (inClass && next === "-");
      out += needsEscape ? `\\${next}` : next;
      i += next.length;
      continue;
    }
    if (inClass && ch === "]") inClass = false;
    else if (!inClass && ch === "[") inClass = true;
    else if (!inClass && ch === "]") {
      out += "\\]"; // Java reads a lone ] as itself.
      continue;
    }
    out += ch;
  }
  try {
    return new RegExp(out, "iu");
  } catch {
    return null;
  }
}

/** Custom rules this browser can't run. Show them to the user: a skipped rule means unfiltered words. */
export function findUnusableRules(customRules = []) {
  return (customRules || []).filter(
    (r) =>
      r && r.isRegex && r.enabled !== false && String(r.pattern || "").trim() && !compileCustomPattern(r.pattern)
  );
}

export function compileRules(rules) {
  const exactMap = new Map();
  const compoundByFirst = new Map();
  const regexRules = [];
  const activeRules = (rules || []).filter((r) => r && r.enabled !== false && String(r.pattern || "").trim());

  for (const rule of activeRules) {
    if (rule.isRegex) {
      const rx = compileCustomPattern(rule.pattern);
      if (rx) regexRules.push({ rx, rule });
      continue;
    }
    const tokens = String(rule.pattern).trim().split(/\s+/).map(normalizeToken).filter(Boolean);
    if (tokens.length === 1) {
      putWithPlurals(exactMap, tokens[0], rule, rule.matchPlurals !== false);
    } else if (tokens.length > 1) {
      const first = tokens[0];
      if (!compoundByFirst.has(first)) compoundByFirst.set(first, []);
      compoundByFirst.get(first).push({ tokens, rule });
    }
  }

  for (const [base, forms] of Object.entries(DERIVED_FORMS)) {
    const rule = exactMap.get(base);
    if (!rule) continue;
    for (const form of forms) putWithPlurals(exactMap, form, rule, true, false);
  }

  const embeddedStems = [];
  for (const stem of EMBEDDED_STEMS) {
    for (const key of stem.activatedBy) {
      const rule = exactMap.get(key);
      if (rule) {
        embeddedStems.push({ stem, rule });
        break;
      }
    }
  }

  const maskFallback = activeRules.find((r) => !r.isRegex && r.category === CATEGORY_PROFANITY) || null;
  return { exactMap, compoundByFirst, regexRules, embeddedStems, maskFallback };
}

function extraFormRule(compiled, norm) {
  if (norm.includes("-")) {
    for (const part of norm.split("-")) {
      if (part && compiled.exactMap.has(part)) return compiled.exactMap.get(part);
    }
  }
  if (norm.includes("*")) {
    if (!isMasked(norm)) return null;
    const rx = maskPattern(norm);
    for (const [k, v] of compiled.exactMap.entries()) {
      if (rx.test(k)) return v;
    }
    return compiled.maskFallback;
  }
  for (const { stem, rule } of compiled.embeddedStems) {
    if (norm.includes(stem.stem) && !(stem.exceptions && stem.exceptions.test(norm))) {
      return rule;
    }
  }
  return null;
}

/** Longest extension into a pause before a matched word (WordMatcher.MAX_PRE_GAP_EXTENSION_MS). */
const MAX_PRE_GAP_EXTENSION_MS = 300;
/** Windows closer than this become one (WordMatcher.mergeOverlappingWindows). */
const MERGE_GAP_MS = 40;

/**
 * Port of WordMatcher.neighborBoundedWindow: less padding when another word is close, and up to
 * 300 ms before a word that follows a pause.
 */
function neighborBoundedWindow(words, firstIdx, lastIdx, prePadMs, postPadMs) {
  const duration = (w) => Math.max(0, Math.round(w.endMs - w.startMs));
  const rawStart = Math.round(words[firstIdx].startMs);
  const rawEnd = Math.round(words[lastIdx].endMs);
  const minOverlap = Math.max(0, rawEnd - rawStart) < 120 ? 35 : 15;

  let pre = prePadMs;
  if (firstIdx > 0) {
    const prev = words[firstIdx - 1];
    const gap = Math.max(0, rawStart - Math.round(prev.endMs));
    pre =
      prePadMs > 0 && gap > prePadMs
        ? Math.min(gap, MAX_PRE_GAP_EXTENSION_MS)
        : Math.min(prePadMs, gap + Math.max(minOverlap, Math.floor(duration(prev) / 4)));
  }
  let post = postPadMs;
  if (lastIdx + 1 < words.length) {
    const next = words[lastIdx + 1];
    const gap = Math.max(0, Math.round(next.startMs) - rawEnd);
    post = Math.min(postPadMs, gap + Math.max(minOverlap, Math.floor(duration(next) / 4)));
  }
  return {
    startMs: Math.max(0, rawStart - pre),
    endMs: Math.max(rawStart + 1, rawEnd + post),
  };
}

/** Every match with the index of its first and last word, before any merging. */
function findMatches(settings, words, customRules, prePadMs, postPadMs) {
  const rules = buildRulesForSettings(settings, customRules);
  if (!rules) return null;
  const list = words || [];
  const compiled = compileRules(rules);
  const normWords = list.map((w) => normalizeToken(w.text));
  const matches = [];
  const add = (rule, firstIdx, lastIdx) =>
    matches.push({
      text: list
        .slice(firstIdx, lastIdx + 1)
        .map((x) => String(x.text || "").trim())
        .join(" "),
      ruleId: rule.id,
      category: rule.category,
      firstIdx,
      lastIdx,
      ...neighborBoundedWindow(list, firstIdx, lastIdx, prePadMs, postPadMs),
    });

  for (let i = 0; i < list.length; i++) {
    const norm = normWords[i];
    if (!norm) continue;

    let wordRule = null;
    if (!isNameUse(norm, list, i)) {
      wordRule = compiled.exactMap.get(norm) || extraFormRule(compiled, norm);
    }
    if (!wordRule && compiled.regexRules.length > 0) {
      const trimmedRaw = String(list[i].text || "").trim();
      wordRule = compiled.regexRules.find(({ rx }) => rx.test(trimmedRaw) || rx.test(norm))?.rule ?? null;
    }
    if (wordRule) add(wordRule, i, i);

    for (const { tokens, rule } of compiled.compoundByFirst.get(norm) || []) {
      if (i + tokens.length > list.length) continue;
      if (tokens.every((token, j) => normWords[i + j] === token)) add(rule, i, i + tokens.length - 1);
    }
  }
  return matches;
}

function mergeMatches(matches, mergeAcrossRules) {
  const sorted = [...matches].sort((a, b) => a.startMs - b.startMs || a.ruleId - b.ruleId);
  const merged = [];
  for (const m of sorted) {
    const current = merged[merged.length - 1];
    if (current && (mergeAcrossRules || m.ruleId === current.ruleId) && m.startMs <= current.endMs + MERGE_GAP_MS) {
      current.endMs = Math.max(current.endMs, m.endMs);
      current.text = `${current.text} ${m.text}`;
    } else {
      merged.push({ ...m });
    }
  }
  return merged;
}

/**
 * Matches transcript words with the phone's BuiltInFilters + WordForms + WordMatcher rules, and
 * returns the same words with the same times (checked by shared/filter-test-cases.json).
 * Returns null if `settings` is missing or unknown (never label an episode as filtered without valid settings).
 */
export function matchWords(
  settings,
  words,
  customRules = [],
  { prePadMs = 80, postPadMs = 100, mergeAcrossRules = true } = {}
) {
  const matches = findMatches(settings, words, customRules, prePadMs, postPadMs);
  if (matches === null) return null;
  return mergeMatches(matches, mergeAcrossRules).map(({ text, ruleId, category, startMs, endMs }) => ({
    text,
    ruleId,
    category,
    startMs,
    endMs,
  }));
}

export function resolveAdAction(perShowAdAction, showKey, defaultAction = "skip") {
  const map = perShowAdAction || {};
  return Object.prototype.hasOwnProperty.call(map, showKey) ? map[showKey] : defaultAction;
}

export function redactTranscriptText(settings, words, customRules = []) {
  const matches = findMatches(settings, words, customRules, 0, 0);
  if (matches === null) return null;
  // By word, not by time: bleep padding would also hide short words next to a match.
  const hidden = new Set();
  for (const m of matches) {
    for (let i = m.firstIdx; i <= m.lastIdx; i++) hidden.add(i);
  }
  return (words || []).map((w, i) => (hidden.has(i) ? "[filtered]" : w.text)).join(" ");
}
