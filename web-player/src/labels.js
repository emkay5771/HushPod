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
  const name = segment.unchecked ? "a part your phone hasn't checked" : (PART_NAMES[segment.label] ?? "a sponsor");
  return `Skipped ${name} (${formatTime((segment.end_ms - segment.start_ms) / 1000)})`;
}

/** Named when you point at a mark on the timeline. */
export function segmentName(segment) {
  const kind = segmentKind(segment);
  if (kind === "word") return "Filtered word";
  if (kind === "mark") return "Possible ad";
  if (segment.unchecked) return "Not checked by your phone, skipped";
  const name = PART_NAMES[segment.label]?.replace(/^an? /, "") ?? "sponsor";
  return `${name[0].toUpperCase()}${name.slice(1)}, skipped`;
}

export function segmentKind(segment) {
  if (segment.action === "skip") return "skip";
  if (segment.action === "mark") return "mark";
  return WORD_ACTIONS.has(segment.action) ? "word" : null;
}

const ACTION_NAMES = { skip: "Skipped", bleep: "Bleeped", mute: "Muted", micro_skip: "Cut", volume_duck: "Lowered", mark: "Not skipped" };

/** One line in the list of what was filtered. */
export function segmentLine(segment) {
  return {
    kind: segmentKind(segment),
    time: `${formatTime(segment.start_ms / 1000)}${segment.end_ms - segment.start_ms < 2000 ? "" : ` – ${formatTime(segment.end_ms / 1000)}`}`,
    action: ACTION_NAMES[segment.action] ?? "Filtered",
    name: segmentName(segment).replace(/, skipped$/, ""),
  };
}

/** What the filters do in this episode, as [{ kind, text }]. */
export function filterSummary(segments) {
  const of = (kind) => segments.filter((s) => segmentKind(s) === kind);
  const skips = of("skip");
  const words = of("word").length;
  const marks = of("mark").length;
  const out = [];
  if (skips.length) {
    const total = skips.reduce((sum, s) => sum + s.end_ms - s.start_ms, 0);
    out.push({ kind: "skip", text: `${skips.length} ${skips.length === 1 ? "part" : "parts"} skipped (${formatTime(total / 1000)})` });
  }
  if (words) out.push({ kind: "word", text: `Words filtered in ${words} ${words === 1 ? "place" : "places"}` });
  if (marks) out.push({ kind: "mark", text: `${marks} possible ${marks === 1 ? "ad" : "ads"}, not skipped` });
  return out;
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
