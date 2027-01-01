// HushPod Web Player: the words shown for filters, times and problems.

export function formatTime(seconds) {
  if (!Number.isFinite(seconds) || seconds < 0) return "–:––";
  const s = Math.floor(seconds % 60);
  const m = Math.floor(seconds / 60) % 60;
  const h = Math.floor(seconds / 3600);
  return `${h ? `${h}:${String(m).padStart(2, "0")}` : m}:${String(s).padStart(2, "0")}`;
}

export function formatLength(ms) {
  if (!(ms > 0)) return "";
  const minutes = Math.max(1, Math.round(ms / 60000));
  if (minutes < 60) return `${minutes} min`;
  return `${Math.floor(minutes / 60)} hr${minutes % 60 ? ` ${minutes % 60} min` : ""}`;
}

export function formatDay(time, now = new Date()) {
  if (!time) return "";
  const day = new Date(time);
  const midnight = (d) => new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
  const ago = Math.round((midnight(now) - midnight(day)) / 86_400_000);
  if (ago === 0) return "Today";
  if (ago === 1) return "Yesterday";
  if (ago > 1 && ago < 7) return `${ago} days ago`;
  return formatDate(time, now);
}

function formatDate(time, now) {
  const day = new Date(time);
  return day.toLocaleDateString(undefined, { month: "short", day: "numeric", ...(day.getFullYear() === now.getFullYear() ? {} : { year: "numeric" }) });
}

export function escapeHtml(text) {
  return String(text ?? "")
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
}

const WORD_ACTIONS = new Set(["bleep", "mute", "volume_duck", "micro_skip"]);
const PART_NAMES = {
  "House Promo": "a show promo",
  "Membership Pitch": "a membership pitch",
  "Intro / Outro": "an intro or outro",
};

/** The scan's own names, such as "DAI Ad Break", mean nothing to a listener, so only known ones are used. */
export function skippedText(segment) {
  const name = segment.unchecked ? "a part your phone hasn't filtered" : (PART_NAMES[segment.label] ?? "a sponsor");
  return `Skipped ${name} (${formatTime((segment.end_ms - segment.start_ms) / 1000)})`;
}

/** Stands in the transcript for a part that isn't played. */
export function skippedLine(segment) {
  const seconds = (segment.end_ms - segment.start_ms) / 1000;
  const length = seconds < 60 ? `${Math.max(1, Math.round(seconds))} sec` : formatLength(seconds * 1000);
  const name = segment.unchecked ? null : PART_NAMES[segment.label]?.replace(/^an? /, "");
  if (name) return `${name[0].toUpperCase()}${name.slice(1)} skipped (${length})`;
  return segment.unchecked ? `${length} skipped, not filtered by your phone` : `${length} of ads skipped`;
}

/** Beside the title: whether what you hear is filtered. Turning a filter off here counts too. */
export function filterBadge(state, { skipAds = true, filterWords = true, almostReady = false } = {}) {
  if (state === "error") return { text: "Couldn't load", ok: false };
  if (state === "unscanned" && almostReady) return { text: "Almost ready", ok: false };
  if (state !== "matched") return { text: "Not filtered", ok: false };
  if (skipAds && filterWords) return { text: "Filtered", ok: true };
  if (!skipAds && !filterWords) return { text: "Filters off", ok: false };
  return { text: skipAds ? "Words not filtered" : "Ads not skipped", ok: false };
}

/** The box that asks before an episode is filtered here. `phoneIsFree` is when the phone filters without cloud hours. */
export function filterOffer({ durationMs, remainingSeconds = 0, phoneIsFree = false, queued = false, brokenWords = 0 }) {
  const needed = Math.ceil((durationMs || 0) / 60000) * 60;
  const short = remainingSeconds <= 0 ? "none" : needed > remainingSeconds ? "some" : null;
  const text = [];
  if (short) text.push(short === "none" ? "You've used all your cloud hours." : "This episode may be too long for the hours you have left.", "You can add more in HushPod on your phone.");
  else text.push(needed ? "This uses cloud hours, up to the length of the episode." : "This uses cloud hours, up to the length of the episode, which this show doesn't list.", "You can listen without filters until it's ready.");
  if (brokenWords) text.push(brokenWords === 1 ? "One of the words you added yourself can't be filtered in a browser." : `${brokenWords} of the words you added yourself can't be filtered in a browser.`);
  return {
    title: short ? "Not enough cloud hours" : "Filter this episode now?",
    needed: needed ? formatLength(needed * 1000) : "Length not listed",
    have: remainingSeconds > 0 ? formatLength(remainingSeconds * 1000) : "None",
    text: text.join(" "),
    phone: !phoneIsFree ? "" : queued ? "It's in Up Next, so your phone can filter it without using cloud hours." : "Your phone can filter it without using cloud hours. Add it to Up Next, and it'll be ready here once your phone is done.",
    canAdd: phoneIsFree && !queued,
    canFilter: short !== "none",
    action: short ? "Try anyway" : "Filter now",
  };
}

const PLAN_NAMES = { lite: "Lite", plus: "Standard", standard: "Standard", pro: "Pro" };

export function hoursLeft(entitlement) {
  const seconds = entitlement?.remainingSeconds || 0;
  return seconds > 0 ? `${formatLength(seconds * 1000)} of cloud filtering left` : "No cloud hours left";
}

/** The membership, for Settings. `active` is what shows the plus beside the name. */
export function planInfo(entitlement, now = new Date()) {
  const { planId, status, isTrial, autoRenewing, periodEndEpochSec, remainingSeconds } = entitlement ?? {};
  const active = planId in PLAN_NAMES && (status === "ACTIVE" || status === "GRACE");
  const left = hoursLeft(entitlement);
  if (!active) return { active, name: "Free", details: remainingSeconds >= 180 ? [left] : [] };
  const day = periodEndEpochSec && formatDate(periodEndEpochSec * 1000, now);
  const until = !day ? "" : autoRenewing ? `${isTrial ? "First payment" : "Renews"} ${day}` : `Ends ${day}`;
  return { active, name: `HushPod Plus ${PLAN_NAMES[planId]}${isTrial ? ", free trial" : ""}`, details: [until, left].filter(Boolean) };
}

/** Named when you point at a mark on the timeline. */
export function segmentName(segment) {
  const kind = segmentKind(segment);
  if (kind === "word") return "Filtered word";
  if (kind === "mark") return "Possible ad";
  if (segment.unchecked) return "Not filtered by your phone, skipped";
  const name = PART_NAMES[segment.label]?.replace(/^an? /, "") ?? "sponsor";
  return `${name[0].toUpperCase()}${name.slice(1)}, skipped`;
}

export function segmentKind(segment) {
  if (segment.action === "skip") return "skip";
  if (segment.action === "mark") return "mark";
  return WORD_ACTIONS.has(segment.action) ? "word" : null;
}

const ACTION_NAMES = { skip: "Skipped", bleep: "Bleeped", mute: "Muted", micro_skip: "Cut", volume_duck: "Lowered", mark: "Not skipped" };

/** What this browser does with a filtered word, as "Bleeped". The phone chose, unless something else was picked here. */
export function wordActionName(segment, wordMode = "match") {
  return ACTION_NAMES[wordMode === "match" ? segment.action : wordMode] ?? "Filtered";
}

/** One line in the list of what was filtered, as it plays with the filters set like this. */
export function segmentLine(segment, { skipAds = true, filterWords = true, wordMode = "match" } = {}) {
  const kind = segmentKind(segment);
  const off = (kind === "skip" && !skipAds) || (kind === "word" && !filterWords);
  return {
    kind: off ? "off" : kind,
    time: `${formatTime(segment.start_ms / 1000)}${segment.end_ms - segment.start_ms < 2000 ? "" : ` – ${formatTime(segment.end_ms / 1000)}`}`,
    action: off ? "Plays" : kind === "word" ? wordActionName(segment, wordMode) : ACTION_NAMES[segment.action],
    name: segmentName(segment).replace(/, skipped$/, ""),
  };
}

/** What went wrong while linking, and whether a new QR code is needed. */
export function linkProblem(err) {
  const left = err?.data?.attemptsRemaining;
  if (err?.code === "EXPIRED") return { text: "", needsNewCode: true };
  if (err?.code === "TOO_MANY_ATTEMPTS") return { text: "Too many wrong codes. Get a new QR code and scan it.", needsNewCode: true };
  if (err?.code === "RATE_LIMITED") return { text: "Too many tries. Wait a while, then try again.", needsNewCode: false };
  if (typeof left === "number") {
    return { text: `That code isn't right. You have ${left} ${left === 1 ? "try" : "tries"} left.`, needsNewCode: false };
  }
  return { text: "Couldn't link this browser. Check your connection and try again.", needsNewCode: false };
}
