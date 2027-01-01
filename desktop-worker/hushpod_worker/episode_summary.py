"""Episode description written from the whole transcript, with every sentence fact-checked against it.

The transcript is sent once and stays in the model's prompt cache, so each check only costs its own few words.
"""
from __future__ import annotations

import logging
import os
import re
from typing import Any, Callable, Optional

logger = logging.getLogger("hushpod_worker.episode_summary")

SYSTEM = (
    "You are a neutral, factual podcast editor. Follow the requested format exactly, "
    "with no markdown or extra commentary."
)
WRITE_RULES = (
    "- Open with what ties the episode together, or with its biggest story if nothing does.\n"
    "- Then the two or three most interesting specifics, linked so it reads as one paragraph and not a list of topics.\n"
    "- Leave out side remarks, ads and minor chapters.\n"
    "- If it tells a crime or mystery story, set up the case but do not reveal who did it or how it ends.\n"
    "- Plain, natural wording. Never write 'this episode', 'the discussion', 'the speaker', 'the program', "
    "'the podcast covers', 'explores' or 'delves'.\n"
    "- Use only facts in the transcript. Keep roles as roles and do not guess names. Keep 'allegedly' or 'claims' "
    "where the transcript does. When someone argues, quotes or criticises, say whose view it is.\n"
    "- Watch for sarcasm. Mocking someone for hypocrisy or a change of mind is not the same as opposing what they did.\n"
)
CHECK_RULES = (
    "Is EVERY part of this sentence supported by the transcript above? Check who did what, whose opinion it is, "
    "what exactly they object to or support (watch for sarcasm), names, numbers, causes, and whether something was "
    "done or only alleged or proposed. Rounded numbers and different wording are fine if the meaning is right. "
)
_CJK = r"\u3040-\u30ff\u3400-\u9fff"
_END = ".?!。！？"


def full_summary_enabled() -> bool:
    return os.environ.get("HUSHPOD_SUMMARY_METHOD", "").strip().lower() == "full"


def max_transcript_chars() -> int:
    """Only the model's context should limit this. Cutting to save time let false details through in tests."""
    try:
        return max(4000, int(os.environ.get("HUSHPOD_SUMMARY_MAX_CHARS", "") or 400000))
    except ValueError:
        return 400000


def _tidy(text: str) -> str:
    text = re.sub(r"\s+", " ", text).strip()
    return re.sub(rf"(?<=[{_CJK}]) (?=[{_CJK}])", "", text)


def _shorten(text: str, limit: int) -> str:
    """Keeps the start and the end of a chapter, where its story is usually set up and concluded."""
    if len(text) <= limit:
        return text
    head = int(limit * 0.65)
    return f"{text[:head].rsplit(' ', 1)[0]} [...] {text[-(limit - head):].split(' ', 1)[-1]}"


def build_transcript(chapters: list[tuple[str, str]], max_chars: int) -> str:
    """Joins (title, text) chapters. When they are too long, only the longest chapters are shortened."""
    items = [(title, _tidy(text)) for title, text in chapters]
    items = [(title, text) for title, text in items if text]
    limit = max((len(t) for _, t in items), default=0)
    if sum(len(t) for _, t in items) > max_chars:
        low, high = 0, limit
        while low < high:
            mid = (low + high + 1) // 2
            if sum(min(len(t), mid) for _, t in items) <= max_chars:
                low = mid
            else:
                high = mid - 1
        limit = max(200, low)
    return "\n\n".join(f"[Chapter {i + 1}] {title}\n{_shorten(text, limit)}" for i, (title, text) in enumerate(items))


def split_sentences(draft: str) -> list[str]:
    """Splits at the bracketed chapter numbers the prompt asks for, rejoining a sentence cited in the middle."""
    text = _tidy(re.split(r"\n\s*Description:", draft)[0])
    stop = "。" if re.search(f"[{_CJK}]", text) else "."
    out: list[str] = []
    pos = 0
    for m in re.finditer(r"[\[［【][\d,、，\s-]+[\]］】]\s*[.。]?", text):
        part = text[pos:m.start()].strip()
        pos = m.end()
        if part:
            if out and (part[0].islower() or part[0] in ",;、，" or out[-1][-1] not in _END):
                out[-1] += ("" if part[0] in ",;、，" else " ") + part
            else:
                out.append(part)
        rest = text[pos:].lstrip()
        if out and out[-1][-1] not in _END and (
            m.group(0).rstrip()[-1] in ".。" or not rest or rest[0].isupper() or stop == "。"
        ):
            out[-1] += stop
    if not out:
        out = [s.strip() for s in re.split(r"(?<=[.?!])\s+(?=[^a-z])|(?<=[。！？])", text)]
    return [s for s in out if len(s) > 8]


def write_summary(
    ask: Callable[[str, int, float], str],
    chapters: list[tuple[str, str]],
    *,
    show_line: str = "",
    language_name: Optional[str] = None,
    max_chars: Optional[int] = None,
    debug: Optional[dict[str, Any]] = None,
) -> Optional[str]:
    """Writes 2-4 checked sentences, or returns None so the caller can keep the feed's own description.

    `ask(prompt, max_tokens, temperature)` returns the model's text.
    """
    transcript = build_transcript(chapters, max_chars or max_transcript_chars())
    if not transcript:
        return None
    head = f"{show_line.strip()}\n{transcript}\n\n".lstrip()
    language = language_name or "the language of the transcript"
    size = "2 to 4 sentences, 45 to 90 words in total"
    log: list[list[dict[str, Any]]] = []
    best: list[str] = []
    avoid = ""
    for attempt in range(2):
        draft = ask(
            f"{head}{avoid}Write the episode description a listener reads before pressing play, in {language}: {size}.\n"
            f"{WRITE_RULES}After each sentence put the chapter numbers it comes from in square brackets, like [3] or [2,5].\n\n"
            "Description:",
            330,
            0.2 if attempt == 0 else 0.3,
        )
        rows: list[dict[str, Any]] = []
        for sentence in split_sentences(draft)[:5]:
            verdict = ask(
                f"{head}Sentence: {sentence}\n\n{CHECK_RULES}"
                "Answer on one line: yes, or: no | what is wrong, in at most 15 words\n\nAnswer:",
                45,
                0.0,
            )
            rows.append({"sentence": sentence, "check": verdict, "ok": bool(re.match(r"\W*yes\b", verdict, re.I))})
        log.append(rows)
        good = [r["sentence"] for r in rows if r["ok"]]
        # The opening sentence carries the paragraph; without it the rest starts mid-thought.
        if rows and rows[0]["ok"] and len(good) > len(best):
            best = good
        if rows and len(good) == len(rows):
            break
        avoid = (
            "An earlier draft had these mistakes, so do not repeat them:\n"
            + "\n".join(f"- {r['sentence']} ({r['check'].split('|')[-1].strip()[:120]})" for r in rows if not r["ok"])
            + "\n\n"
        )
    joiner = "" if best and re.search(f"[{_CJK}]", best[0]) else " "
    summary = joiner.join(best) if len(best) >= 2 else None
    if debug is not None:
        debug["summary_attempts"] = log
        debug["summary_transcript_chars"] = len(transcript)
        debug["final_summary"] = summary
    return summary
