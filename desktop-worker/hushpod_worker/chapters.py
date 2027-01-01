from __future__ import annotations

import json
import logging
import math
import os
import re
import shutil
import subprocess
import threading
from collections import Counter
from pathlib import Path
from typing import Any, Optional

import numpy as np

from . import episode_summary
from .models import AdSegmentDto, DesktopChapterDto, SegmentDto
from .text_join import count_words

logger = logging.getLogger("hushpod_worker.chapters")

_CHAT_LLM_LOCK = threading.Lock()
_CACHED_CHAT_LLM: Optional[tuple[str, int, Any]] = None


def _use_chapter_prompt_v2() -> bool:
    return os.environ.get("HUSHPOD_CHAPTER_PROMPT_V2", "").strip().lower() in ("1", "true", "yes")


def _use_ai_summary_v2() -> bool:
    return os.environ.get("HUSHPOD_AI_SUMMARY_ENABLED", "").strip().lower() in ("1", "true", "yes")


def _use_json_grammar_v2() -> bool:
    val = os.environ.get("HUSHPOD_CHAT_JSON_GRAMMAR", "1").strip().lower()
    return val in ("1", "true", "yes")


def _get_chat_n_ctx() -> int:
    raw = os.environ.get("HUSHPOD_CHAT_N_CTX", "").strip()
    if raw:
        try:
            return max(1024, int(raw))
        except ValueError:
            pass
    return 8192 if _use_chapter_prompt_v2() else 4096


def _chat_memory_options() -> dict[str, Any]:
    """HUSHPOD_CHAT_SWA_FULL=0 uses Gemma's small attention cache (about 1.3 GB less GPU memory on 26B)."""
    if os.environ.get("HUSHPOD_CHAT_SWA_FULL", "").strip().lower() in ("0", "false", "off"):
        return {"swa_full": False}
    return {}


def _get_chat_llm(chat_model_path: Path):
    global _CACHED_CHAT_LLM
    import llama_cpp
    from llama_cpp import Llama

    key_path = str(chat_model_path)
    key_cls = id(Llama)
    n_ctx = _get_chat_n_ctx()
    cpu_count = os.cpu_count() or 4
    cpu_threads = min(cpu_count, min(8, max(4, cpu_count // 2)))
    supports_gpu = bool(getattr(llama_cpp, "llama_supports_gpu_offload", lambda: True)())
    n_threads = min(4, cpu_count) if supports_gpu else cpu_threads
    with _CHAT_LLM_LOCK:
        if (
            _CACHED_CHAT_LLM is not None
            and _CACHED_CHAT_LLM[0] == key_path
            and _CACHED_CHAT_LLM[1] == key_cls
            and getattr(_CACHED_CHAT_LLM[2], "_hushpod_n_ctx", n_ctx) == n_ctx
        ):
            return _CACHED_CHAT_LLM[2]
        try:
            try:
                llm = Llama(
                    model_path=key_path,
                    n_ctx=n_ctx,
                    n_gpu_layers=-1,
                    n_threads=n_threads,
                    flash_attn=True,
                    verbose=False,
                    **_chat_memory_options(),
                )
            except TypeError:
                llm = Llama(
                    model_path=key_path,
                    n_ctx=n_ctx,
                    n_gpu_layers=-1,
                    n_threads=n_threads,
                    verbose=False,
                )
        except Exception:
            logger.warning("Chat LLM GPU init failed; retrying with CPU layers", exc_info=True)
            llm = Llama(
                model_path=key_path,
                n_ctx=n_ctx,
                n_gpu_layers=0,
                n_threads=cpu_threads,
                verbose=False,
            )
        try:
            setattr(llm, "_hushpod_n_ctx", n_ctx)
        except Exception:
            pass
        _CACHED_CHAT_LLM = (key_path, key_cls, llm)
        return llm


def release_chat_llm() -> bool:
    """
    Drops the cached chat model and frees its weights (V18, low-memory machines).
    Returns True if a model was released. The next `_get_chat_llm` call reloads it.
    """
    global _CACHED_CHAT_LLM
    with _CHAT_LLM_LOCK:
        cached = _CACHED_CHAT_LLM
        _CACHED_CHAT_LLM = None
    if cached is None:
        return False
    close = getattr(cached[2], "close", None)
    if callable(close):
        try:
            close()
        except Exception:
            logger.debug("Chat LLM close() failed", exc_info=True)
    return True

_STOPWORDS = {
    "a", "about", "above", "across", "actually", "after", "again", "against", "all",
    "almost", "already", "also", "always", "am", "an", "and", "any", "are", "aren't",
    "around", "as", "at", "basically", "be", "became", "because", "become", "been",
    "before", "behind", "being", "between", "beyond", "but", "by", "can", "can't",
    "certainly", "comes", "coming", "could", "definitely", "did", "didn't", "do",
    "does", "doesn't", "doing", "don't", "down", "during", "each", "either", "enough",
    "especially", "essentially", "even", "ever", "every", "feel", "for", "from",
    "get", "getting", "go", "goes", "going", "good", "got", "great", "had", "has",
    "have", "having", "he", "her", "here", "hers", "him", "his", "how", "however",
    "i", "i'd", "i'll", "i'm", "i've", "if", "in", "inside", "instead", "into", "is",
    "isn't", "it", "it's", "its", "just", "kind", "know", "like", "literally",
    "little", "looking", "looks", "lot", "made", "make", "many", "maybe", "me",
    "mean", "meanwhile", "more", "most", "much", "my", "need", "neither", "no",
    "not", "now", "obviously", "of", "off", "oh", "ok", "okay", "on", "one",
    "only", "or", "other", "our", "out", "outside", "over", "own", "people",
    "personally", "pretty", "probably", "put", "rather", "really", "right", "said",
    "same", "say", "saying", "see", "seemed", "seems", "she", "should", "so",
    "some", "something", "sort", "still", "stuff", "such", "sure", "take",
    "talking", "tell", "than", "that", "that's", "the", "their", "them", "then",
    "there", "there's", "therefore", "these", "they", "they're", "thing", "things",
    "think", "this", "those", "though", "through", "time", "to", "too", "totally",
    "toward", "towards", "try", "trying", "uh", "um", "under", "up", "us", "use",
    "used", "using", "very", "wait", "want", "was", "wasn't", "way", "we", "we're",
    "well", "were", "what", "what's", "when", "where", "whether", "which", "while",
    "who", "why", "will", "with", "within", "without", "would", "yeah", "yes",
    "you", "you're", "your", "yours",
}


def _is_inside_ad(start_s: float, end_s: float, ad_segments: list[AdSegmentDto]) -> bool:
    s_ms = int(start_s * 1000)
    e_ms = int(end_s * 1000)
    for ad in ad_segments:
        if s_ms < ad.endMs and e_ms > ad.startMs:
            return True
    return False


def _extract_chapter_tokens(text: str) -> list[tuple[str, bool]]:
    out: list[tuple[str, bool]] = []
    for raw in re.findall(r"[A-Za-z0-9][A-Za-z0-9'-]*", text):
        low = raw.lower().strip("'-")
        if len(low) < 3 or low in _STOPWORDS or low.isdigit():
            continue
        is_cap = raw[0].isupper() and not raw.isupper()
        out.append((low, is_cap))
    return out


def _name_chapter_from_tfidf(
    chunk_texts: list[str],
    all_chunk_token_sets: list[set[str]],
    chapter_idx: int,
) -> str:
    tf: Counter[str] = Counter()
    proper_forms: dict[str, str] = {}
    for txt in chunk_texts:
        toks = _extract_chapter_tokens(txt)
        for idx, (low, is_cap) in enumerate(toks):
            tf[low] += 1
            if is_cap and low not in proper_forms:
                proper_forms[low] = low.capitalize()
            if idx + 1 < len(toks):
                bi = f"{low} {toks[idx + 1][0]}"
                tf[bi] += 1

    if not tf:
        return f"Part {chapter_idx + 1}"

    n_chapters = max(1, len(all_chunk_token_sets))
    scored: list[tuple[float, str]] = []
    for term, count in tf.items():
        if count < 2 and " " not in term:
            continue
        df = sum(1 for s in all_chunk_token_sets if term in s)
        idf = math.log((n_chapters + 1.0) / (df + 0.5)) + 0.5
        boost = 1.65 if " " in term else 1.0
        if term in proper_forms:
            boost *= 1.25
        scored.append((count * idf * boost, term))

    scored.sort(key=lambda x: x[0], reverse=True)
    picked: list[str] = []
    used_words: set[str] = set()
    for _, term in scored:
        parts = term.split()
        if any(p in used_words for p in parts):
            continue
        used_words.update(parts)
        pretty = " ".join(proper_forms.get(p, p.capitalize()) for p in parts)
        picked.append(pretty)
        if len(picked) >= 2:
            break

    if not picked:
        return f"Part {chapter_idx + 1}"
    return " • ".join(picked)


def extract_embedded_chapters(audio_path: Optional[Path]) -> list[DesktopChapterDto]:
    if audio_path is None or not audio_path.exists():
        return []
    # Fast in-process path via PyAV (avoids spawning ffprobe subprocess per episode).
    try:
        import av

        container = av.open(str(audio_path))
        try:
            raw_av_chapters = getattr(container, "chapters", None) or []
            if raw_av_chapters:
                out: list[DesktopChapterDto] = []
                for idx, ch in enumerate(raw_av_chapters):
                    tb = getattr(ch, "time_base", None)
                    start_raw = getattr(ch, "start", 0) or 0
                    start_sec = float(start_raw * tb) if tb is not None else float(start_raw) / 1000.0
                    meta = getattr(ch, "metadata", None) or {}
                    title = str(meta.get("title") or meta.get("TITLE") or f"Chapter {idx + 1}").strip()[:80]
                    if not title:
                        title = f"Chapter {idx + 1}"
                    out.append(
                        DesktopChapterDto(
                            startMs=max(0, int(round(start_sec * 1000.0))),
                            title=title,
                            source="podcast",
                        )
                    )
                return out
            return []
        finally:
            container.close()
    except Exception:
        pass

    ffprobe = shutil.which("ffprobe")
    if not ffprobe:
        return []
    try:
        proc = subprocess.run(
            [ffprobe, "-v", "quiet", "-print_format", "json", "-show_chapters", str(audio_path)],
            capture_output=True,
            text=True,
            timeout=10,
            check=False,
        )
        if proc.returncode != 0 or not proc.stdout.strip():
            return []
        data = json.loads(proc.stdout)
        raw_chapters = data.get("chapters") or []
        out = []
        for idx, ch in enumerate(raw_chapters):
            start_sec = float(ch.get("start_time", 0.0) or 0.0)
            tags = ch.get("tags") or {}
            title = str(tags.get("title") or tags.get("TITLE") or f"Chapter {idx + 1}").strip()[:80]
            if not title:
                title = f"Chapter {idx + 1}"
            out.append(
                DesktopChapterDto(
                    startMs=max(0, int(round(start_sec * 1000.0))),
                    title=title,
                    source="podcast",
                )
            )
        return out
    except Exception:
        logger.exception("Failed to extract embedded chapters from %s", audio_path)
        return []



_NUMBER_WORDS: dict[str, int] = {
    "zero": 0, "one": 1, "two": 2, "three": 3, "four": 4, "five": 5,
    "six": 6, "seven": 7, "eight": 8, "nine": 9, "ten": 10,
    "eleven": 11, "twelve": 12, "thirteen": 13, "fourteen": 14, "fifteen": 15,
    "sixteen": 16, "seventeen": 17, "eighteen": 18, "nineteen": 19,
    "twenty": 20, "thirty": 30, "forty": 40, "fifty": 50,
    "sixty": 60, "seventy": 70, "eighty": 80, "ninety": 90,
}

_MAGNITUDE_WORDS: dict[str, float] = {
    "hundred": 1e2,
    "thousand": 1e3,
    "k": 1e3,
    "million": 1e6,
    "m": 1e6,
    "billion": 1e9,
    "b": 1e9,
    "trillion": 1e12,
    "t": 1e12,
}

_NON_NAME_CAPS = {
    "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
    "january", "february", "march", "april", "may", "june", "july", "august",
    "september", "october", "november", "december",
    "american", "americans", "british", "chinese", "russian", "french", "german",
    "european", "congress", "senate", "house", "court", "federal", "national",
    "state", "states", "city", "county", "department", "president", "vice",
    "senator", "governor", "mayor", "minister", "speaker", "host", "guest",
    "allegedly", "reportedly", "according", "meanwhile", "however", "despite",
    "during", "after", "before", "while", "when", "where", "although", "because",
    "since", "until", "both", "many", "some", "several", "most", "more", "less",
    "new", "old", "big", "high", "low", "former", "current", "recent", "early",
    "late", "first", "second", "third", "last", "next", "other", "another",
}


def _strip_trailing_period(title: str) -> str:
    cleaned = title.strip().strip('"').strip("'").strip()
    cleaned = re.sub(r"\.+$", "", cleaned).strip()
    return cleaned


def _format_v2_segment_texts(
    chapter_segs: list[SegmentDto],
    turn_marks_only: bool = False,
) -> list[str]:
    """Marks speaker turns. Titles get a plain dash: numbered labels leak in as "Speaker 2 criticizes ..."."""
    out: list[str] = []
    last_spk: Optional[Any] = object()
    for seg in chapter_segs:
        txt = seg.text.strip()
        if not txt:
            continue
        if seg.speaker is not None:
            if seg.speaker != last_spk:
                out.append(f"- {txt}" if turn_marks_only else f"[Speaker {seg.speaker}] {txt}")
                last_spk = seg.speaker
            else:
                out.append(txt)
        else:
            out.append(txt)
            last_spk = None
    return out


def _trim_to_sentence_budget(text: str, budget: int) -> str:
    text = text.strip()
    if len(text) <= budget:
        return text
    sentences = re.split(r"(?<=[.!?])\s+", text)
    kept: list[str] = []
    cur = 0
    for s in sentences:
        add = (1 if kept else 0) + len(s)
        if cur + add <= budget:
            kept.append(s)
            cur += add
        else:
            break
    return " ".join(kept)


def _build_v2_chapter_excerpt(txts: list[str], max_chars: int = 1200) -> str:
    """Samples 6 evenly spaced windows spanning 0%-100% of the chapter, cutting strictly at sentence ends."""
    non_empty = [t.strip() for t in txts if t.strip()]
    if not non_empty:
        return ""
    joined_all = " ".join(non_empty)
    if len(joined_all) <= max_chars:
        return joined_all

    n = len(non_empty)
    n_windows = min(6, n)
    if n_windows == 1:
        return _trim_to_sentence_budget(non_empty[0], max_chars)

    sep = " ... "
    sep_total = len(sep) * (n_windows - 1)
    per_window = max(80, (max_chars - sep_total) // n_windows)

    if n <= n_windows * 3:
        # Partition all segments evenly across n_windows buckets so 0%-100% is represented.
        windows: list[str] = []
        for i in range(n_windows):
            lo = (i * n) // n_windows
            hi = ((i + 1) * n) // n_windows
            if hi <= lo:
                hi = min(n, lo + 1)
            windows.append(" ".join(non_empty[lo:hi]))
    else:
        max_start = n - 3
        starts: list[int] = []
        for i in range(n_windows):
            pos = int(round(i * max_start / (n_windows - 1)))
            if not starts or pos != starts[-1]:
                starts.append(pos)
        windows = [" ".join(non_empty[s : s + 3]) for s in starts]

    parts: list[str] = []
    remaining_chars = max_chars - len(sep) * (len(windows) - 1)
    for i, win_text in enumerate(windows):
        slots_left = len(windows) - i
        budget = max(60, min(per_window + 40, remaining_chars // slots_left))
        trimmed = _trim_to_sentence_budget(win_text, budget)
        if not trimmed and remaining_chars >= 20:
            # Keep the first sentence only if it fits what remains, else skip this window cleanly.
            first_sent = re.split(r"(?<=[.!?])\s+", win_text)[0]
            if len(first_sent) <= remaining_chars:
                trimmed = first_sent
        if trimmed:
            parts.append(trimmed)
            remaining_chars -= len(trimmed)
    return sep.join(parts)


def _extract_numeric_tokens(text: str) -> list[tuple[str, Optional[float]]]:
    """Extracts digit and spelled-out numbers with optional magnitudes (e.g. '650 million')."""
    out: list[tuple[str, Optional[float]]] = []
    low = text.lower()
    # Digit-based numbers with optional magnitude
    for m in re.finditer(
        r"\$?\s*(\d{1,3}(?:,\d{3})+|\d+(?:\.\d+)?)\s*%?\s*(hundred|thousand|million|billion|trillion)?\b",
        low,
    ):
        raw_num = m.group(1).replace(",", "")
        mag = m.group(2)
        try:
            val = float(raw_num)
        except ValueError:
            continue
        if mag and mag in _MAGNITUDE_WORDS:
            val *= _MAGNITUDE_WORDS[mag]
        display = m.group(0).strip()
        out.append((display, val))

    # Spelled-out numbers adjacent to a magnitude (e.g., "five billion", "twenty million")
    for m in re.finditer(
        r"\b(" + "|".join(_NUMBER_WORDS.keys()) + r")\s+(hundred|thousand|million|billion|trillion)\b",
        low,
    ):
        base = _NUMBER_WORDS[m.group(1)]
        mag = _MAGNITUDE_WORDS[m.group(2)]
        out.append((m.group(0).strip(), float(base) * mag))
    return out


def _verify_numbers_in_transcript(sentence: str, transcript: str) -> tuple[bool, list[str]]:
    sent_nums = _extract_numeric_tokens(sentence)
    if not sent_nums:
        return True, []
    tr_nums = _extract_numeric_tokens(transcript)
    tr_vals = [v for _, v in tr_nums if v is not None]
    tr_low = transcript.lower()
    missing: list[str] = []
    for display, val in sent_nums:
        found = False
        if val is not None:
            for tv in tr_vals:
                if val == 0 and tv == 0:
                    found = True
                    break
                if abs(val - tv) <= max(1e-6, 1e-3 * abs(val)):
                    found = True
                    break
        if not found:
            # Also check literal normalized string match (e.g. "650", "2024")
            digits_only = re.sub(r"[^\d.]", "", display)
            if digits_only and re.search(r"\b" + re.escape(digits_only) + r"\b", tr_low.replace(",", "")):
                # Only treat bare digits as a match when no magnitude mismatch occurred
                if not any(mag in display.lower() for mag in ("thousand", "million", "billion", "trillion")):
                    found = True
        if not found:
            missing.append(display)
    return (len(missing) == 0), missing


def _extract_proper_names(sentence: str) -> list[str]:
    names: list[str] = []
    seen: set[str] = set()
    # Split on whitespace keeping punctuation stripped
    tokens = re.findall(r"[A-Za-z][A-Za-z0-9'\u2019-]*", sentence)
    for idx, tok in enumerate(tokens):
        clean = tok.strip("'\u2019-")
        if len(clean) < 2:
            continue
        low = clean.lower()
        if low in _STOPWORDS or low in _NON_NAME_CAPS:
            continue
        # Skip sentence-initial common capitalized words unless they're ALLCAPS acronyms >= 2 chars
        if idx == 0 and not clean.isupper():
            continue
        if clean[0].isupper():
            if low not in seen:
                seen.add(low)
                names.append(clean)
    return names


def _verify_names_in_transcript(sentence: str, transcript: str) -> tuple[bool, list[str]]:
    names = _extract_proper_names(sentence)
    if not names:
        return True, []
    tr_low = re.sub(r"[^a-z0-9'\u2019\s-]", " ", transcript.lower())
    tr_words = set(re.findall(r"[a-z0-9'\u2019-]+", tr_low))
    missing: list[str] = []
    for name in names:
        nl = name.lower()
        if nl in tr_words or nl in tr_low:
            continue
        missing.append(name)
    return (len(missing) == 0), missing


def _normalize_quote_tokens(text: str) -> list[str]:
    # Words in any script. Japanese and Chinese have no reliable spaces, so they compare per character.
    return re.findall(r"[\u3040-\u30ff\u3400-\u9fff]|(?:(?![\u3040-\u30ff\u3400-\u9fff_])[\w'])+", text.lower())


def _verify_quote_in_transcript(
    quote: str,
    chapter_segs: list[SegmentDto],
    min_overlap: float = 0.70,
) -> tuple[bool, float, Optional[float]]:
    # "first part ... second part": every part must be in the transcript on its own.
    parts = [p for p in re.split(r"\.{3,}|\u2026", quote) if _normalize_quote_tokens(p)]
    if len(parts) > 1:
        checks = [_verify_quote_in_transcript(p, chapter_segs, min_overlap) for p in parts]
        return all(c[0] for c in checks), min(c[1] for c in checks), checks[0][2]
    q_toks = _normalize_quote_tokens(quote)
    if len(q_toks) < 4:
        return False, 0.0, None
    q_set = set(q_toks)

    # Flatten transcript into token stream with segment start timestamps.
    tr_toks: list[str] = []
    tr_times: list[float] = []
    for seg in chapter_segs:
        stoks = _normalize_quote_tokens(seg.text)
        for t in stoks:
            tr_toks.append(t)
            tr_times.append(float(seg.start))

    if not tr_toks:
        return False, 0.0, None

    win = len(q_toks)
    if len(tr_toks) <= win:
        overlap = len(q_set & set(tr_toks)) / len(q_set)
        return (overlap >= min_overlap), round(overlap, 4), tr_times[0]

    best_overlap = 0.0
    best_time: Optional[float] = None
    # Slide a slightly padded window so minor ASR punctuation/fillers don't miss real quotes.
    padded = min(len(tr_toks), win + max(3, win // 4))
    stride = 1 if len(tr_toks) < 2500 else 2
    for start in range(0, len(tr_toks) - win + 1, stride):
        w_set = set(tr_toks[start : start + padded])
        overlap = len(q_set & w_set) / len(q_set)
        if overlap > best_overlap:
            best_overlap = overlap
            best_time = tr_times[start]
            if best_overlap >= 0.99:
                break

    return (best_overlap >= min_overlap), round(best_overlap, 4), best_time


_GENERIC_TITLE_OPENER_RE = re.compile(
    r"^(?:discussion|analysis|speaker|report\s+on)\b",
    re.IGNORECASE,
)


# Diarization labels ("[Speaker 0]"). No \b: Japanese letters may touch the label.
_SPEAKER_LABEL_RE = re.compile(r"\[\s*speaker|speaker[\s_]*\d", re.IGNORECASE)


def _quote_copies_title(quote: str, title: str) -> bool:
    """The checker sometimes hands back the title as its own evidence, mostly outside English."""
    q, t = _normalize_quote_tokens(quote), _normalize_quote_tokens(title)
    return bool(q) and bool(t) and sum(tok in t for tok in q) >= 0.8 * len(q)


def _is_generic_title_opener(title: str) -> bool:
    t = title.strip()
    return bool(_GENERIC_TITLE_OPENER_RE.match(t) or _SPEAKER_LABEL_RE.search(t))


_TALK_VERBS = (
    r"(?:discuss(?:es)?|talks?\s+about|reflects?\s+on|explains?|recalls?|recounts?|shares?|describes?|reveals?|"
    r"explores?|advises?|argues?|claims?|criticizes?|highlights?|remembers?|experiences?)"
)
# "Speakers discuss ...", "An actress discusses ...": nobody is named, and the job or gender is a guess.
_UNNAMED_PERSON_RE = re.compile(
    rf"^(?:(?:the\s+)?(?:speakers|hosts)|an?\s+(?:[\w-]+\s+){{1,2}}?(?=(?:{_TALK_VERBS})\b))\s*", re.IGNORECASE
)


def _is_bland_title_opener(title: str) -> bool:
    """English titles only. Worth one more try before `_drop_unnamed_person`."""
    return bool(_UNNAMED_PERSON_RE.match(title.strip()))


def _drop_unnamed_person(title: str) -> str:
    """"An actress discusses creative independence" -> "Creative independence"."""
    t = title.strip()
    m = re.match(_UNNAMED_PERSON_RE.pattern + r"(?:discuss(?:es)?|talks?\s+about|reflects?\s+on)\s+(?=\S+\s+\S)", t, re.IGNORECASE)
    if not m:
        return t
    rest = re.sub(r"^(?:his|her|their)\s+", "", t[m.end():], flags=re.IGNORECASE)
    return rest[:1].upper() + rest[1:]


def _title_tokens_for_dedup(title: str) -> set[str]:
    low = re.sub(r"[^a-z0-9\s]", " ", title.lower())
    return {t for t in low.split() if len(t) >= 2 and t not in _STOPWORDS}


def _is_near_duplicate_title(candidate: str, prior_titles: list[str], threshold: float = 0.65) -> Optional[str]:
    """Returns the matched earlier title if candidate is an exact or near duplicate."""
    norm_cand = re.sub(r"\s+", " ", re.sub(r"[^a-z0-9\s]", " ", candidate.lower())).strip()
    if not norm_cand:
        return None
    cand_toks = _title_tokens_for_dedup(candidate)
    for prev in prior_titles:
        norm_prev = re.sub(r"\s+", " ", re.sub(r"[^a-z0-9\s]", " ", prev.lower())).strip()
        if norm_cand == norm_prev:
            return prev
        if cand_toks:
            prev_toks = _title_tokens_for_dedup(prev)
            if prev_toks:
                inter = len(cand_toks & prev_toks)
                union = len(cand_toks | prev_toks)
                if union > 0 and (inter / union) >= threshold:
                    return prev
    return None


def _collect_known_names(*texts: Optional[str], limit: int = 20) -> list[str]:
    """Extracts a short deduplicated list of proper names for spelling consistency."""
    names: list[str] = []
    seen: set[str] = set()
    for text in texts:
        if not text:
            continue
        for name in _extract_proper_names(text):
            low = name.lower()
            if low in seen or len(name) < 3:
                continue
            seen.add(low)
            names.append(name)
            if len(names) >= limit:
                return names
    return names


def _clear_chat_cache_enabled() -> bool:
    return os.environ.get("HUSHPOD_CHAT_CLEAR_CACHE", "").strip().lower() in ("1", "true", "yes")


def _split_text_into_chunks(text: str, chunk_chars: int = 12000) -> list[str]:
    """Splits a long chapter transcript on sentence boundaries into <= chunk_chars chunks."""
    text = text.strip()
    if len(text) <= chunk_chars:
        return [text] if text else []
    sentences = re.split(r"(?<=[.!?])\s+|(?<=[。！？])", text)
    chunks: list[str] = []
    cur: list[str] = []
    cur_len = 0
    for s in sentences:
        add = len(s) + (1 if cur else 0)
        if cur and cur_len + add > chunk_chars:
            chunks.append(" ".join(cur))
            cur = [s]
            cur_len = len(s)
        else:
            cur.append(s)
            cur_len += add
    if cur:
        chunks.append(" ".join(cur))
    return chunks


TITLE_CHECK_FORMATS = ("quote", "line", "reason_line")

TITLE_CHECK_RULES = (
    "Does the transcript support EVERY part of this title? Check strictly:\n"
    "- Action certainty: 'tried', 'planned', 'about to', 'alleged', and 'accused' must NOT be turned into completed actions ('done').\n"
    "- Who holds the view: when the speaker quotes, plays, or criticises someone, the speaker's own argument must NOT be credited to that person, or the other way round.\n"
    "- No invented interaction: people featured in separate clips did NOT debate or respond to each other unless the transcript shows them directly interacting.\n"
    "- Who did what to whom must match the transcript exactly, including direction and outcome.\n"
    "- Why it was done: any stated purpose, cause, or result must be the one the transcript gives.\n"
    "- The title must reflect the main story rather than a side remark.\n"
)


def title_check_format() -> str:
    """How the title checker answers: copied quote (JSON), line number, or short reason + line number."""
    raw = os.environ.get("HUSHPOD_TITLE_CHECK_FORMAT", "").strip().lower()
    return raw if raw in TITLE_CHECK_FORMATS else "quote"


TITLE_LANGUAGE_NAMES = {
    "ar": "Arabic", "bg": "Bulgarian", "cs": "Czech", "da": "Danish", "de": "German", "el": "Greek",
    "es": "Spanish", "et": "Estonian", "fi": "Finnish", "fr": "French", "hr": "Croatian", "hu": "Hungarian",
    "it": "Italian", "ja": "Japanese", "ko": "Korean", "lt": "Lithuanian", "lv": "Latvian", "mt": "Maltese",
    "nl": "Dutch", "pl": "Polish", "pt": "Portuguese", "ro": "Romanian", "ru": "Russian", "sk": "Slovak",
    "sl": "Slovenian", "sv": "Swedish", "uk": "Ukrainian", "vi": "Vietnamese", "zh": "Chinese",
}


def title_language_line(language: Optional[str]) -> str:
    """Asks for titles in the episode's own language. Empty for English or an unknown language."""
    name = TITLE_LANGUAGE_NAMES.get((language or "").strip().lower().split("-")[0])
    return f"Write the title in {name}, the language of the transcript.\n" if name else ""


def trim_title(title: str, limit: int = 80) -> str:
    """Shortens a long title at a word boundary, never in the middle of a word."""
    if len(title) <= limit:
        return title
    head = title[: limit + 1]
    return (head.rsplit(" ", 1)[0] if " " in head else title[:limit]).rstrip(" ,;:-")


def number_transcript_lines(texts: list[str], min_words: int = 15) -> list[str]:
    """Joins short segments into lines of at least `min_words` words, so line numbers stay cheap."""
    lines: list[str] = []
    cur: list[str] = []
    count = 0
    for text in texts:
        t = text.strip()
        if not t:
            continue
        cur.append(t)
        count += count_words(t)
        if count >= min_words:
            lines.append(" ".join(cur))
            cur, count = [], 0
    if cur:
        lines.append(" ".join(cur))
    return lines


def chapter_prefix_block(context_text: str, is_notes: bool, check_format: str, lines: Optional[list[str]] = None) -> str:
    """Shared start of every title/check request for a chapter (identical text = reusable KV cache)."""
    label = "Chapter notes" if is_notes else "Full chapter transcript"
    if check_format != "quote" and lines:
        return f"{label} (numbered lines):\n" + "\n".join(f"[{i + 1}] {t}" for i, t in enumerate(lines)) + "\n\n"
    return f"{label}:\n{context_text}\n\n"


def build_title_check_prompt(prefix: str, title: str, check_format: str) -> str:
    head = f"{prefix}Title: {title}\n\n{TITLE_CHECK_RULES}"
    if check_format == "line":
        return (
            f"{head}Find the numbered line that best proves or disproves the title, then judge the title.\n"
            "Answer with ONLY the line number and then yes or no, for example: 7 yes\n\nAnswer:"
        )
    if check_format == "reason_line":
        return (
            f"{head}Answer in exactly this form: a reason of at most 12 words | line number | yes or no\n"
            "The line number is the numbered line that best proves or disproves the title.\n\nAnswer:"
        )
    return (
        f"{head}Provide a verbatim supporting 'sentence' copied directly from the transcript (at most 25 words), never the title itself.\n"
        "If supported is true, omit 'reason' or leave it empty. Only explain 'reason' when supported is false.\n"
        'Return ONLY valid JSON: {"supported": true, "sentence": "..."} or {"supported": false, "sentence": "", "reason": "..."}\n\nJSON:'
    )


def title_check_max_tokens(check_format: str) -> int:
    return {"line": 16, "reason_line": 64}.get(check_format, 256)


def parse_line_check(raw: str, n_lines: int) -> Optional[dict[str, Any]]:
    """Parses 'reason | 7 | yes' or '7 yes'. Returns None when the answer is unreadable."""
    text = re.sub(r"```\w*|[*_`\[\]]", " ", raw or "").strip()
    verdicts = re.findall(r"\b(yes|no)\b", text, flags=re.IGNORECASE)
    if not verdicts:
        return None
    verdict = verdicts[-1].lower()
    head = text[: text.lower().rfind(verdict)]
    nums = [int(x) for x in re.findall(r"\b\d{1,4}\b", head.split("|")[-2] if head.count("|") >= 2 else head)]
    line_no = nums[-1] if nums else None
    if line_no is not None and not 1 <= line_no <= n_lines:
        line_no = None
    return {
        "supported": verdict == "yes",
        "line": line_no,
        "reason": text.split("|")[0].strip() if "|" in text else "",
    }


# A chapter with more talk than this (ads left out) is split at its best topic change.
MAX_CHAPTER_TALK_SEC = 720.0


def generate_chapters_and_summary(
    *,
    segments: list[SegmentDto],
    embeddings: np.ndarray,
    ad_segments: list[AdSegmentDto],
    chat_model_path: Optional[Path] = None,
    audio_path: Optional[Path] = None,
    has_feed_chapters: bool = False,
    on_token: Optional[Any] = None,
    debug_out: Optional[dict[str, Any]] = None,
    episode_title: Optional[str] = None,
    episode_description: Optional[str] = None,
    language: Optional[str] = None,
) -> tuple[Optional[str], list[DesktopChapterDto]]:
    embedded_chapters = [] if has_feed_chapters else extract_embedded_chapters(audio_path)
    use_existing_chapters = has_feed_chapters or len(embedded_chapters) >= 2

    non_ad_indices = [
        i for i, s in enumerate(segments)
        if not _is_inside_ad(s.start, s.end, ad_segments) and count_words(s.text) >= 3
    ]
    if len(non_ad_indices) < 4:
        return None, embedded_chapters

    sub_emb = embeddings[non_ad_indices]
    m = len(non_ad_indices)
    total_dur_sec = max(
        0.0,
        float(segments[non_ad_indices[-1]].end) - float(segments[non_ad_indices[0]].start),
    )

    boundaries: list[int] = [non_ad_indices[0]]
    if not use_existing_chapters:
        win = min(6, max(2, m // 12))
        if m > win * 2 + 2:
            ks = list(range(win, m - win))
            sim_vals: list[float] = []
            for k in ks:
                left = np.mean(sub_emb[k - win : k], axis=0)
                right = np.mean(sub_emb[k : k + win], axis=0)
                ln = float(np.linalg.norm(left))
                rn = float(np.linalg.norm(right))
                sim_vals.append(float(np.dot(left / (ln + 1e-12), right / (rn + 1e-12))))

            # TextTiling depth score: how deep each similarity valley is vs. its left/right peaks.
            n_s = len(sim_vals)
            depths: list[tuple[int, float]] = []
            for i in range(n_s):
                l_idx = i
                while l_idx > 0 and sim_vals[l_idx - 1] >= sim_vals[l_idx]:
                    l_idx -= 1
                r_idx = i
                while r_idx + 1 < n_s and sim_vals[r_idx + 1] >= sim_vals[r_idx]:
                    r_idx += 1
                depth = (sim_vals[l_idx] - sim_vals[i]) + (sim_vals[r_idx] - sim_vals[i])
                depths.append((ks[i], depth))

            depths.sort(key=lambda x: x[1], reverse=True)
            max_chapters = min(20, max(4, int(round(total_dur_sec / 420.0)) + 1))
            min_gap_sec = max(120.0, min(240.0, total_dur_sec / max(1, max_chapters + 2)))
            selected_times: list[float] = [segments[non_ad_indices[0]].start]

            def _snap_to_natural_cut(k_pos: int) -> int:
                """Snap a candidate boundary within ±2 non-ad segments to a pause or speaker turn."""
                best_seg = non_ad_indices[k_pos]
                best_bonus = -1.0
                lo = max(1, k_pos - 2)
                hi = min(m - 1, k_pos + 2)
                for cand_k in range(lo, hi + 1):
                    seg_i = non_ad_indices[cand_k]
                    prev_i = non_ad_indices[cand_k - 1]
                    gap = max(0.0, segments[seg_i].start - segments[prev_i].end)
                    spk_change = (
                        segments[seg_i].speaker is not None
                        and segments[prev_i].speaker is not None
                        and segments[seg_i].speaker != segments[prev_i].speaker
                    )
                    bonus = min(gap, 3.0) + (0.6 if spk_change else 0.0) - 0.15 * abs(cand_k - k_pos)
                    if bonus > best_bonus:
                        best_bonus = bonus
                        best_seg = seg_i
                return best_seg

            for k, _ in depths:
                seg_idx = _snap_to_natural_cut(k)
                t = segments[seg_idx].start
                if all(abs(t - st) >= min_gap_sec for st in selected_times):
                    boundaries.append(seg_idx)
                    selected_times.append(t)
                    if len(boundaries) >= max_chapters:
                        break

            # The strongest breaks can bunch together and use up the limit, leaving one very long
            # chapter that hides several topics. Split any such chapter at its own best break.
            too_long_sec = max(MAX_CHAPTER_TALK_SEC, 1.8 * total_dur_sec / max_chapters)
            checked: set[int] = set()
            while True:
                boundaries.sort()
                long_spans = []
                for b_pos, start_idx in enumerate(boundaries):
                    end_idx = boundaries[b_pos + 1] if b_pos + 1 < len(boundaries) else len(segments)
                    talk = [i for i in non_ad_indices if start_idx <= i < end_idx]
                    talk_sec = sum(max(0.0, segments[i].end - segments[i].start) for i in talk)
                    if start_idx not in checked and talk_sec > too_long_sec:
                        long_spans.append((start_idx, talk[0], talk[-1]))
                if not long_spans:
                    break
                start_idx, first_i, last_i = long_spans[0]
                lo_t = segments[first_i].start + min_gap_sec
                hi_t = segments[last_i].end - min_gap_sec
                split = next(
                    (i for i in (_snap_to_natural_cut(k) for k, _ in depths) if lo_t <= segments[i].start <= hi_t),
                    None,
                )
                if split is None:
                    checked.add(start_idx)
                else:
                    boundaries.append(split)

    chapter_texts_list: list[list[str]] = []
    chapter_segs_list: list[list[SegmentDto]] = []
    all_chunk_token_sets: list[set[str]] = []
    if not use_existing_chapters:
        for b_pos, start_idx in enumerate(boundaries):
            end_idx = boundaries[b_pos + 1] if b_pos + 1 < len(boundaries) else len(segments)
            ch_segs = [
                segments[idx]
                for idx in range(start_idx, end_idx)
                if not _is_inside_ad(segments[idx].start, segments[idx].end, ad_segments)
            ]
            txts = [s.text for s in ch_segs]
            chapter_segs_list.append(ch_segs)
            chapter_texts_list.append(txts)
            tset: set[str] = set()
            for txt in txts:
                toks = _extract_chapter_tokens(txt)
                for ti, (low, _) in enumerate(toks):
                    tset.add(low)
                    if ti + 1 < len(toks):
                        tset.add(f"{low} {toks[ti + 1][0]}")
            all_chunk_token_sets.append(tset)

    chapter_starts_ms: list[int] = []
    for b_pos, start_idx in enumerate(boundaries):
        raw_start = float(segments[start_idx].start)
        if b_pos == 0 and raw_start < 15.0:
            raw_start = 0.0
        chapter_starts_ms.append(max(0, int(round(raw_start * 1000.0))))

    if chat_model_path is not None and chat_model_path.exists():
        if _use_chapter_prompt_v2():
            try:
                chat_llm = _get_chat_llm(chat_model_path)
                req_stats = {"requests": 0, "prompt_tokens": 0, "completion_tokens": 0}
                has_speaker_labels = any(s.speaker is not None for s in segments)
                ai_summary_enabled = _use_ai_summary_v2()
                use_json_grammar = _use_json_grammar_v2()
                clear_cache_each_req = _clear_chat_cache_enabled()
                check_format = title_check_format()
                if debug_out is not None:
                    debug_out["prompt_version"] = "v4"
                    debug_out["n_ctx"] = _get_chat_n_ctx()
                    debug_out["json_grammar"] = use_json_grammar
                    debug_out["title_check_format"] = check_format
                    debug_out["clear_cache_each_req"] = clear_cache_each_req
                    debug_out["ai_summary_enabled"] = ai_summary_enabled
                    debug_out["speaker_labels_present"] = has_speaker_labels
                    debug_out["chapters"] = []
                    debug_out["skipped_teasers"] = []
                    debug_out["summary_claims"] = []
                    debug_out["first_draft_summary"] = None
                    debug_out["final_summary"] = None
                    debug_out["summary_fallback_used"] = False
                    debug_out["verify_invalid_json_count"] = 0
                    debug_out["verify_finish_reasons"] = []

                def _record_usage(out_obj: Any) -> None:
                    req_stats["requests"] += 1
                    if isinstance(out_obj, dict):
                        usage = out_obj.get("usage") or {}
                        req_stats["prompt_tokens"] += int(usage.get("prompt_tokens") or 0)
                        req_stats["completion_tokens"] += int(usage.get("completion_tokens") or 0)

                last_finish_reason: dict[str, Optional[str]] = {"value": None}

                def _run_chat_v2(
                    user_prompt: str,
                    max_toks: int,
                    stream_cb: Optional[Any] = None,
                    temperature: float = 0.2,
                ) -> str:
                    with _CHAT_LLM_LOCK:
                        last_finish_reason["value"] = None
                        if clear_cache_each_req and hasattr(chat_llm, "reset"):
                            try:
                                chat_llm.reset()
                            except Exception:
                                pass
                        if hasattr(chat_llm, "create_chat_completion"):
                            messages = [
                                {
                                    "role": "system",
                                    "content": (
                                        "You are a neutral, factual podcast editor. Return ONLY valid JSON with no "
                                        "markdown fences or extra commentary."
                                        if check_format == "quote"
                                        else "You are a neutral, factual podcast editor. Answer in exactly the "
                                        "requested format with no markdown fences or extra commentary."
                                    ),
                                },
                                {"role": "user", "content": user_prompt},
                            ]
                            extra_kwargs: dict[str, Any] = {}
                            if use_json_grammar:
                                extra_kwargs["response_format"] = {"type": "json_object"}
                            try:
                                out = chat_llm.create_chat_completion(
                                    messages=messages,
                                    max_tokens=max_toks,
                                    temperature=temperature,
                                    repeat_penalty=1.1,
                                    stream=stream_cb is not None,
                                    **extra_kwargs,
                                )
                            except TypeError:
                                try:
                                    out = chat_llm.create_chat_completion(
                                        messages=messages,
                                        max_tokens=max_toks,
                                        temperature=temperature,
                                        **extra_kwargs,
                                    )
                                except TypeError:
                                    out = chat_llm.create_chat_completion(
                                        messages=messages,
                                        max_tokens=max_toks,
                                        temperature=temperature,
                                    )
                            if isinstance(out, dict):
                                _record_usage(out)
                                ch0 = (out.get("choices") or [{}])[0]
                                last_finish_reason["value"] = ch0.get("finish_reason")
                                return ch0["message"]["content"].strip()
                            req_stats["requests"] += 1
                            parts_stream: list[str] = []
                            tok_count = 0
                            for chunk in out:
                                ch0 = (chunk.get("choices") or [{}])[0]
                                if ch0.get("finish_reason"):
                                    last_finish_reason["value"] = ch0.get("finish_reason")
                                delta = ch0.get("delta", {}).get("content", "")
                                if delta:
                                    parts_stream.append(delta)
                                    tok_count += 1
                                    if stream_cb is not None:
                                        stream_cb(tok_count)
                            req_stats["completion_tokens"] += tok_count
                            return "".join(parts_stream).strip()
                        out = chat_llm.create_completion(user_prompt, max_tokens=max_toks, temperature=0.2)
                        _record_usage(out)
                        ch0 = (out.get("choices") or [{}])[0]
                        last_finish_reason["value"] = ch0.get("finish_reason")
                        return ch0["text"].strip()

                def _write_full_summary(chs: list[tuple[str, str]]) -> Optional[str]:
                    """Whole-transcript summary. A failure never costs the chapter titles."""

                    def _ask(prompt: str, max_toks: int, temperature: float) -> str:
                        with _CHAT_LLM_LOCK:
                            out = chat_llm.create_chat_completion(
                                messages=[
                                    {"role": "system", "content": episode_summary.SYSTEM},
                                    {"role": "user", "content": prompt},
                                ],
                                max_tokens=max_toks,
                                temperature=temperature,
                                repeat_penalty=1.05,
                            )
                        _record_usage(out)
                        return (out["choices"][0]["message"]["content"] or "").strip()

                    limit = episode_summary.max_transcript_chars()
                    try:
                        if hasattr(chat_llm, "tokenize"):
                            sample = " ".join(t for _, t in chs)
                            tokens = len(chat_llm.tokenize(sample.encode("utf-8"), add_bos=False))
                            room = _get_chat_n_ctx() - 1400
                            limit = min(limit, int(room * len(sample) / max(1, tokens) * 0.95))
                        return episode_summary.write_summary(
                            _ask,
                            chs,
                            show_line=f"Episode: {episode_title.strip()[:240]}" if episode_title else "",
                            language_name=TITLE_LANGUAGE_NAMES.get((language or "").strip().lower().split("-")[0])
                            or ("English" if (language or "").lower().startswith("en") else None),
                            max_chars=limit,
                            debug=debug_out,
                        )
                    except Exception:
                        logger.warning("Episode summary failed; keeping the chapters without one", exc_info=True)
                        return None

                def _parse_json_v2(text: str) -> Optional[dict[str, Any]]:
                    cleaned = re.sub(r"^```(?:json)?\s*|\s*```$", "", text.strip(), flags=re.IGNORECASE)
                    match = re.search(r"\{.*\}", cleaned, flags=re.DOTALL)
                    if not match:
                        return None
                    candidate = re.sub(r",\s*([}\]])", r"\1", match.group(0))
                    parsed_obj = json.loads(candidate)
                    return parsed_obj if isinstance(parsed_obj, dict) else None

                factual_rule = (
                    "Use only names, numbers, and facts explicitly supported by the text. "
                    "If someone is only called by a role, such as 'the vice president', keep the role and do not guess the name. "
                    "Preserve hedging words such as 'allegedly', 'accused of', 'reportedly', or 'claims' — "
                    "never state an accused person's guilt or unproven allegations as fact. "
                    "Attribute opinions to the speaker label shown in brackets when present; "
                    "if speaker labels are absent or uncertain, do not guess who is speaking and omit the attribution."
                )
                banned_phrases = ("this episode", "covers", "explores", "discusses")

                def _sync_debug_stats() -> None:
                    if debug_out is not None:
                        debug_out["requests"] = req_stats["requests"]
                        debug_out["prompt_tokens"] = req_stats["prompt_tokens"]
                        debug_out["completion_tokens"] = req_stats["completion_tokens"]

                # Optional spelling reference from feed title & description for consistent names.
                meta_lines: list[str] = []
                if episode_title and episode_title.strip():
                    meta_lines.append(f"Episode title: {episode_title.strip()[:240]}")
                if episode_description and episode_description.strip():
                    meta_lines.append(f"Episode description: {episode_description.strip()[:600]}")
                spelling_ref_block = (
                    "Spelling reference from the podcast feed (use these spellings for matching names):\n"
                    + "\n".join(meta_lines)
                    + "\n\n"
                    if meta_lines
                    else ""
                )

                if use_existing_chapters:
                    if not ai_summary_enabled:
                        _sync_debug_stats()
                        return None, embedded_chapters
                    if episode_summary.full_summary_enabled():
                        full_summary = _write_full_summary(
                            [
                                (
                                    c.title,
                                    " ".join(
                                        segments[i].text.strip()
                                        for i in non_ad_indices
                                        if c.startMs <= segments[i].start * 1000.0 + 50
                                        and (
                                            ci + 1 >= len(embedded_chapters)
                                            or segments[i].start * 1000.0 + 50 < embedded_chapters[ci + 1].startMs
                                        )
                                    ),
                                )
                                for ci, c in enumerate(embedded_chapters)
                            ]
                        )
                        _sync_debug_stats()
                        return full_summary, embedded_chapters
                    non_ad_segs = [segments[i] for i in non_ad_indices if segments[i].text.strip()]
                    non_ad_texts = _format_v2_segment_texts(non_ad_segs)
                    excerpt_text = _build_v2_chapter_excerpt(non_ad_texts, max_chars=6400)
                    sum_prompt = (
                        "Write 2-3 factual sentences highlighting 2-3 specific stories and concrete details "
                        "from this podcast. Do NOT use the phrases 'this episode', 'covers', 'explores', or 'discusses'. "
                        f"{factual_rule}\n"
                        'Return ONLY valid JSON: {"summary": "..."}\n\n'
                        f"Excerpts:\n{excerpt_text}\n\nJSON:"
                    )
                    raw_text = _run_chat_v2(sum_prompt, max_toks=256, stream_cb=on_token, temperature=0.1)
                    _sync_debug_stats()
                    parsed = _parse_json_v2(raw_text)
                    if parsed is not None:
                        llm_summary = str(parsed.get("summary") or "").strip() or None
                        if llm_summary:
                            if debug_out is not None:
                                debug_out["first_draft_summary"] = llm_summary
                                debug_out["final_summary"] = llm_summary
                            return llm_summary, embedded_chapters
                else:
                    # Skip short teaser/ad chapters (< 90s and < 150 words) while keeping at least one chapter.
                    kept_indices: list[int] = []
                    skipped_teasers: list[dict[str, Any]] = []
                    for b_pos in range(len(boundaries)):
                        ch_segs = chapter_segs_list[b_pos]
                        dur_sec = (
                            max(0.0, float(ch_segs[-1].end) - float(ch_segs[0].start))
                            if ch_segs
                            else 0.0
                        )
                        word_count = sum(count_words(s.text) for s in ch_segs)
                        if dur_sec < 90.0 and word_count < 150:
                            skipped_teasers.append(
                                {
                                    "startMs": chapter_starts_ms[b_pos],
                                    "durationSec": round(dur_sec, 1),
                                    "wordCount": word_count,
                                }
                            )
                        else:
                            kept_indices.append(b_pos)
                    if not kept_indices:
                        kept_indices = list(range(len(boundaries)))
                        skipped_teasers = []
                    if debug_out is not None:
                        debug_out["skipped_teasers"] = skipped_teasers

                    v2_chapter_starts_ms = [chapter_starts_ms[i] for i in kept_indices]
                    v2_chapter_segs = [chapter_segs_list[i] for i in kept_indices]
                    v2_chapter_texts = [chapter_texts_list[i] for i in kept_indices]
                    n_ch = len(kept_indices)

                    MAX_FULL_CHAPTER_CHARS = 22000
                    CHUNK_CHARS = 12000
                    chapter_excerpts: list[str] = []
                    chapter_durations: list[float] = []
                    chapter_word_counts: list[int] = []
                    raw_titles: list[str] = []
                    prior_titles: list[str] = []
                    known_names: list[str] = _collect_known_names(episode_title, episode_description, limit=20)
                    llm_chapters: list[DesktopChapterDto] = []

                    context_lines: list[str] = []

                    def _prefix_block(context_text: str, is_notes: bool) -> str:
                        return chapter_prefix_block(context_text, is_notes, check_format, context_lines)

                    def _names_ref_suffix() -> str:
                        if not known_names:
                            return ""
                        return (
                            "Known names for spelling consistency (use only if the person/entity appears in this chapter): "
                            + ", ".join(known_names[:20])
                            + ".\n"
                        )

                    def _build_title_prompt(
                        context_text: str,
                        is_notes: bool,
                        feedback: str = "",
                    ) -> str:
                        # KV-cache friendly: identical chapter prefix FIRST, all instructions/names/feedback AFTER.
                        retry_line = (
                            f"Previous draft was rejected ({feedback}). Write a new title that fixes this.\n"
                            if feedback
                            else ""
                        )
                        return (
                            f"{_prefix_block(context_text, is_notes)}"
                            f"{_names_ref_suffix()}"
                            "Write a direct, neutral 4-10 word news headline for the MAIN story in this podcast chapter: "
                            "state who did what, or what was argued. "
                            "Ignore jokes, side remarks, and leftovers from the previous topic. "
                            "When the speaker quotes or criticises someone, make clear whose view the title describes. "
                            "Do NOT start the title with 'Discussion', 'Analysis', 'Speaker', or 'Report on'. "
                            "Never write a speaker label such as 'Speaker 0'; use a name from the transcript or leave the person out. "
                            "No comma-separated keyword lists, no trailing period, and never use a host's insult or name-calling. "
                            f"{factual_rule}\n"
                            f"{title_language_line(language)}"
                            f"{retry_line}"
                            'Return ONLY valid JSON: {"title": "..."}\n\nJSON:'
                        )

                    def _build_simple_topic_prompt(context_text: str, is_notes: bool) -> str:
                        return (
                            f"{_prefix_block(context_text, is_notes)}"
                            f"{_names_ref_suffix()}"
                            "Write a simple, plain 2-5 word topic title naming the main subject of this chapter. "
                            "Make NO claim about what anyone did, tried, alleged, or decided. "
                            "Do NOT start with 'Discussion', 'Analysis', 'Speaker', or 'Report on', and no trailing period.\n"
                            f"{title_language_line(language)}"
                            'Return ONLY valid JSON: {"title": "..."}\n\nJSON:'
                        )

                    def _verify_title_with_llm(
                        title: str,
                        context_text: str,
                        is_notes: bool,
                        ch_segs: list[SegmentDto],
                    ) -> dict[str, Any]:
                        # KV-cache friendly: identical chapter prefix FIRST, title & strict check instructions AFTER.
                        verify_prompt = build_title_check_prompt(
                            _prefix_block(context_text, is_notes), title, check_format
                        )
                        last_res: dict[str, Any] = {}
                        for v_try in range(2):
                            v_raw = _run_chat_v2(
                                verify_prompt, max_toks=title_check_max_tokens(check_format), temperature=0.0
                            )
                            fin = last_finish_reason["value"]
                            if debug_out is not None:
                                debug_out["verify_finish_reasons"].append(fin)
                            if check_format == "quote":
                                try:
                                    v_parsed = _parse_json_v2(v_raw)
                                except ValueError:
                                    v_parsed = None
                            else:
                                v_parsed = parse_line_check(v_raw, len(context_lines))
                            if v_parsed and check_format != "quote":
                                line_no = v_parsed["line"]
                                if v_parsed["supported"] and line_no is None:
                                    v_parsed = None  # approved without pointing at a line: ask again
                                else:
                                    sent = context_lines[line_no - 1] if line_no else ""
                                    _ok, _ov, q_time = (
                                        _verify_quote_in_transcript(sent, ch_segs)
                                        if sent and not is_notes
                                        else (bool(sent), 1.0 if sent else 0.0, None)
                                    )
                                    return {
                                        "supported": v_parsed["supported"],
                                        "sentence": sent,
                                        "line": line_no,
                                        "reason": v_parsed["reason"],
                                        "finish_reason": fin,
                                        "verify_attempts": v_try + 1,
                                        "quote_verified_in_code": bool(sent),
                                        "quote_overlap": 1.0 if sent else 0.0,
                                        "quote_start_sec": round(q_time, 2) if q_time is not None else None,
                                    }
                            if not v_parsed:
                                if debug_out is not None:
                                    debug_out["verify_invalid_json_count"] += 1
                                last_res = {
                                    "supported": False,
                                    "sentence": "",
                                    "reason": "verify_invalid_json",
                                    "finish_reason": fin,
                                    "verify_attempts": v_try + 1,
                                    "quote_verified_in_code": False,
                                    "quote_overlap": 0.0,
                                    "quote_start_sec": None,
                                    "raw": v_raw[:300],
                                }
                                # Retry an unreadable check once before rejecting the title.
                                continue
                            llm_supported = bool(v_parsed.get("supported", False))
                            sent = str(v_parsed.get("sentence") or "").strip()
                            reason = str(v_parsed.get("reason") or "").strip()
                            q_ok, q_ov, q_time = (
                                _verify_quote_in_transcript(sent, ch_segs) if sent else (False, 0.0, None)
                            )
                            if v_try == 0 and llm_supported and not q_ok and _quote_copies_title(sent, title):
                                verify_prompt = build_title_check_prompt(
                                    _prefix_block(context_text, is_notes), title, check_format
                                ).removesuffix("JSON:") + (
                                    "Your last answer repeated the title, which is not evidence. Find the place in the transcript where "
                                    "this is talked about and copy one sentence spoken there, word for word. "
                                    "If the title joins two things, one sentence about either is enough, "
                                    "as long as the transcript supports both.\n\nJSON:"
                                )
                                continue
                            return {
                                "supported": llm_supported,
                                "sentence": sent,
                                "reason": reason,
                                "finish_reason": fin,
                                "verify_attempts": v_try + 1,
                                "quote_verified_in_code": q_ok,
                                "quote_overlap": q_ov,
                                "quote_start_sec": round(q_time, 2) if q_time is not None else None,
                            }
                        return last_res

                    for b_pos in range(n_ch):
                        ch_segs = v2_chapter_segs[b_pos]
                        dur_sec = (
                            max(0.0, float(ch_segs[-1].end) - float(ch_segs[0].start))
                            if ch_segs
                            else 0.0
                        )
                        word_count = sum(count_words(s.text) for s in ch_segs)
                        chapter_durations.append(dur_sec)
                        chapter_word_counts.append(word_count)
                        labeled_texts = _format_v2_segment_texts(ch_segs)
                        title_texts = _format_v2_segment_texts(ch_segs, turn_marks_only=True)
                        full_ch_text = " ".join(title_texts).strip()
                        chapter_excerpts.append(_build_v2_chapter_excerpt(labeled_texts, max_chars=1200))

                        # If full chapter exceeds context safety limit, split & summarize notes first.
                        is_notes = False
                        title_context = full_ch_text
                        split_chunks_count = 1
                        if len(full_ch_text) > MAX_FULL_CHAPTER_CHARS:
                            chunks = _split_text_into_chunks(full_ch_text, chunk_chars=CHUNK_CHARS)
                            split_chunks_count = len(chunks)
                            notes_list: list[str] = []
                            for ci, chunk in enumerate(chunks):
                                note_prompt = (
                                    f"Transcript part {ci + 1}/{len(chunks)}:\n{chunk}\n\n"
                                    f"{_names_ref_suffix()}"
                                    "Write 3-5 concise, factual bullet notes covering the main story, names, and numbers "
                                    f"in this part. {factual_rule}\n"
                                    'Return ONLY valid JSON: {"notes": "..."}\n\nJSON:'
                                )
                                try:
                                    n_raw = _run_chat_v2(note_prompt, max_toks=200, temperature=0.1)
                                    n_parsed = _parse_json_v2(n_raw)
                                    note_txt = str(n_parsed.get("notes") or "").strip() if n_parsed else n_raw.strip()
                                    if note_txt:
                                        notes_list.append(f"[Part {ci + 1}] {note_txt}")
                                except Exception:
                                    logger.warning("Chapter %d split-notes chunk %d failed", b_pos + 1, ci + 1, exc_info=True)
                            if notes_list:
                                title_context = "\n".join(notes_list)
                                is_notes = True
                            else:
                                title_context = full_ch_text[:MAX_FULL_CHAPTER_CHARS]
                        # Numbered lines are shared by the title and check requests of this chapter.
                        context_lines = []
                        if check_format != "quote":
                            context_lines = number_transcript_lines(
                                title_context.split("\n") if is_notes or split_chunks_count > 1 else title_texts,
                                min_words=1 if is_notes else 15,
                            )

                        attempts_log: list[dict[str, Any]] = []
                        first_draft_title = ""
                        accepted_title: Optional[str] = None
                        accepted_verify: Optional[dict[str, Any]] = None
                        feedback = ""
                        used_fallback = False
                        fallback_kind = None

                        for attempt in range(2):
                            t_prompt = _build_title_prompt(title_context, is_notes, feedback=feedback)
                            try:
                                t_raw = _run_chat_v2(t_prompt, max_toks=64, temperature=0.2 if attempt == 0 else 0.1)
                                t_parsed = _parse_json_v2(t_raw)
                                cand = _strip_trailing_period(str(t_parsed.get("title") or "")) if t_parsed else ""
                            except Exception as exc:
                                logger.warning("Chapter %d title attempt %d failed", b_pos + 1, attempt + 1, exc_info=True)
                                attempts_log.append({"attempt": attempt + 1, "error": str(exc)})
                                feedback = "request_error"
                                continue

                            if attempt == 0:
                                first_draft_title = cand

                            if not cand:
                                attempts_log.append({"attempt": attempt + 1, "title": "", "rejected_reason": "empty_title"})
                                feedback = "empty title"
                                continue

                            if attempt > 0:
                                cand = _drop_unnamed_person(cand)
                            if _is_generic_title_opener(cand) or (attempt == 0 and _is_bland_title_opener(cand)):
                                attempts_log.append({
                                    "attempt": attempt + 1,
                                    "title": cand,
                                    "rejected_reason": "generic_opener",
                                })
                                feedback = (
                                    f"title did not name who it is about ('{cand}'). "
                                    "Keep the same facts, but name the person if the transcript or episode title does, "
                                    "and never guess a job or gender ('An actress ...'); "
                                    "otherwise put what was criticized, argued, or explained first, "
                                    "like 'City budget plan criticized as wasteful'"
                                )
                                continue

                            dup_match = _is_near_duplicate_title(cand, prior_titles)
                            if dup_match is not None:
                                attempts_log.append({
                                    "attempt": attempt + 1,
                                    "title": cand,
                                    "rejected_reason": "near_duplicate",
                                    "matched_prior_title": dup_match,
                                })
                                feedback = (
                                    f"this title repeats an earlier chapter ('{dup_match}'). "
                                    "Write a title about what is NEW in this chapter."
                                )
                                continue

                            # Separate verification request with the full chapter (or notes if split).
                            try:
                                v_res = _verify_title_with_llm(cand, title_context, is_notes, ch_segs)
                            except Exception as exc:
                                logger.warning("Chapter %d verify attempt %d failed", b_pos + 1, attempt + 1, exc_info=True)
                                v_res = {
                                    "supported": False,
                                    "sentence": "",
                                    "reason": f"verify_error:{exc}",
                                    "quote_verified_in_code": False,
                                    "quote_overlap": 0.0,
                                    "quote_start_sec": None,
                                }

                            v_ok = bool(v_res["supported"]) and bool(v_res["quote_verified_in_code"])
                            attempts_log.append({
                                "attempt": attempt + 1,
                                "title": cand,
                                "generic_opener": False,
                                "verify": v_res,
                                "accepted": v_ok,
                            })
                            if v_ok:
                                accepted_title = cand
                                accepted_verify = v_res
                                break
                            if not v_res["supported"]:
                                feedback = f"transcript verification failed ({v_res.get('reason') or 'not supported'})"
                            else:
                                feedback = f"supporting quote not found verbatim in chapter (overlap={v_res.get('quote_overlap')})"

                        # If both headline attempts failed, ask for a simple 2-5 word topic title with no claim, and check it too.
                        if accepted_title is None:
                            try:
                                st_prompt = _build_simple_topic_prompt(title_context, is_notes)
                                st_raw = _run_chat_v2(st_prompt, max_toks=48, temperature=0.1)
                                st_parsed = _parse_json_v2(st_raw)
                                st_cand = _strip_trailing_period(str(st_parsed.get("title") or "")) if st_parsed else ""
                                if st_cand and not _is_generic_title_opener(st_cand) and _is_near_duplicate_title(st_cand, prior_titles) is None:
                                    st_verify = _verify_title_with_llm(st_cand, title_context, is_notes, ch_segs)
                                    st_ok = bool(st_verify["supported"]) and bool(st_verify["quote_verified_in_code"])
                                    attempts_log.append({
                                        "attempt": "simple_topic",
                                        "title": st_cand,
                                        "verify": st_verify,
                                        "accepted": st_ok,
                                    })
                                    if st_ok:
                                        accepted_title = st_cand
                                        accepted_verify = st_verify
                                        used_fallback = True
                                        fallback_kind = "simple_topic"
                                else:
                                    attempts_log.append({
                                        "attempt": "simple_topic",
                                        "title": st_cand,
                                        "accepted": False,
                                        "rejected_reason": "empty_or_generic_or_dup",
                                    })
                            except Exception as exc:
                                attempts_log.append({"attempt": "simple_topic", "error": str(exc), "accepted": False})

                        if accepted_title is None:
                            # A plain topic the checker approved without a usable quote still beats "Part 4".
                            topic = attempts_log[-1] if attempts_log else {}
                            if topic.get("attempt") == "simple_topic" and (topic.get("verify") or {}).get("supported"):
                                accepted_title = topic["title"]
                                accepted_verify = topic["verify"]
                                used_fallback = True
                                fallback_kind = "simple_topic_unquoted"

                        raw_titles.append(first_draft_title)
                        if accepted_title is None:
                            used_fallback = True
                            fallback_kind = "tfidf"
                            orig_idx = kept_indices[b_pos]
                            candidate = _strip_trailing_period(
                                _name_chapter_from_tfidf(
                                    v2_chapter_texts[b_pos], all_chunk_token_sets, orig_idx
                                )
                            )
                        else:
                            candidate = trim_title(_strip_trailing_period(accepted_title))

                        prior_titles.append(candidate)
                        for nm in _extract_proper_names(candidate):
                            if nm.lower() not in {k.lower() for k in known_names} and len(known_names) < 20:
                                known_names.append(nm)
                        llm_chapters.append(
                            DesktopChapterDto(
                                startMs=v2_chapter_starts_ms[b_pos],
                                title=candidate,
                                source="auto",
                            )
                        )
                        if debug_out is not None:
                            debug_out["chapters"].append(
                                {
                                    "startMs": v2_chapter_starts_ms[b_pos],
                                    "title": candidate,
                                    "first_draft_title": first_draft_title,
                                    "used_fallback": used_fallback,
                                    "fallback_kind": fallback_kind,
                                    "is_notes_split": is_notes,
                                    "split_chunks": split_chunks_count,
                                    "full_chapter_chars": len(full_ch_text),
                                    "durationSec": round(chapter_durations[b_pos], 1),
                                    "wordCount": chapter_word_counts[b_pos],
                                    "verify": accepted_verify,
                                    "attempts": attempts_log,
                                }
                            )

                    # AI summary is behind HUSHPOD_AI_SUMMARY_ENABLED (off by default).
                    # Cloud uses the podcast feed's own description; no summary if feed has none.
                    if not ai_summary_enabled:
                        _sync_debug_stats()
                        return None, llm_chapters

                    if episode_summary.full_summary_enabled():
                        full_summary = _write_full_summary(
                            [
                                (c.title, " ".join(s.text.strip() for s in segs))
                                for c, segs in zip(llm_chapters, v2_chapter_segs)
                            ]
                        )
                        _sync_debug_stats()
                        return full_summary, llm_chapters

                    # Pick up to 3 distinct substantive chapters for single-chapter summary sentences.
                    ranked_chs = sorted(
                        range(n_ch),
                        key=lambda i: chapter_word_counts[i],
                        reverse=True,
                    )
                    summary_ch_indices = sorted(ranked_chs[: min(3, n_ch)])

                    verified_sentences: list[str] = []
                    first_draft_sentences: list[str] = []
                    claim_records: list[dict[str, Any]] = []
                    speaker_note = (
                        "Report the speaker label shown in brackets (e.g. 'Speaker 0'), or 'uncertain' if unclear."
                        if has_speaker_labels
                        else "No speaker labels are provided in this transcript; set 'speaker' to 'uncertain' and do not guess who is speaking."
                    )

                    def _check_claim(
                        sentence: str,
                        quote: str,
                        ch_segs: list[SegmentDto],
                        full_text: str,
                    ) -> tuple[bool, list[str], dict[str, Any]]:
                        reasons: list[str] = []
                        low_s = sentence.lower()
                        banned_hit = [p for p in banned_phrases if p in low_s]
                        if banned_hit:
                            reasons.append(f"banned_phrase:{','.join(banned_hit)}")
                        nums_ok, missing_nums = _verify_numbers_in_transcript(sentence, full_text)
                        if not nums_ok:
                            reasons.append(f"unverified_numbers:{','.join(missing_nums)}")
                        names_ok, missing_names = _verify_names_in_transcript(sentence, full_text)
                        if not names_ok:
                            reasons.append(f"unverified_names:{','.join(missing_names)}")
                        quote_ok, quote_overlap, quote_time = _verify_quote_in_transcript(quote, ch_segs)
                        if not quote_ok:
                            reasons.append(f"quote_not_found(overlap={quote_overlap})")
                        details = {
                            "banned_hit": banned_hit,
                            "numbers_ok": nums_ok,
                            "missing_numbers": missing_nums,
                            "names_ok": names_ok,
                            "missing_names": missing_names,
                            "quote_ok": quote_ok,
                            "quote_overlap": quote_overlap,
                            "quote_start_sec": round(quote_time, 2) if quote_time is not None else None,
                        }
                        return (len(reasons) == 0), reasons, details

                    for ch_idx in summary_ch_indices:
                        ch_segs = v2_chapter_segs[ch_idx]
                        full_text = " ".join(s.text.strip() for s in ch_segs if s.text.strip())
                        excerpt = chapter_excerpts[ch_idx]
                        ch_title = llm_chapters[ch_idx].title
                        base_prompt = (
                            "Write exactly ONE neutral, factual sentence summarizing the main story or event in "
                            "ONLY the single chapter excerpt below. Do NOT mention any other topic outside this chapter, "
                            "and do NOT use the phrases 'this episode', 'covers', 'explores', or 'discusses'. "
                            f"{factual_rule} {speaker_note}\n"
                            "Also include a verbatim supporting 'quote' (6-25 words) copied directly from the excerpt.\n"
                            'Return ONLY valid JSON: {"sentence": "...", "quote": "...", "speaker": "..."}\n\n'
                            f"Chapter title: {ch_title}\n"
                            f"Chapter excerpt:\n{excerpt}\n\nJSON:"
                        )
                        rec: dict[str, Any] = {
                            "chapterIndex": ch_idx,
                            "chapterStartMs": v2_chapter_starts_ms[ch_idx],
                            "chapterTitle": ch_title,
                            "first_draft": None,
                            "attempts": [],
                            "final_sentence": None,
                            "quote": None,
                            "speaker": "uncertain",
                            "verified": False,
                            "check_details": None,
                            "dropped_reason": None,
                        }
                        accepted = False
                        feedback = ""
                        for attempt in range(2):
                            prompt_to_send = base_prompt if attempt == 0 else (
                                f"{base_prompt}\n\n"
                                f"Your previous draft failed automated verification ({feedback}). "
                                "Rewrite using ONLY exact numbers, names, and a verbatim quote from the chapter excerpt."
                            )
                            try:
                                raw_c = _run_chat_v2(
                                    prompt_to_send,
                                    max_toks=180,
                                    stream_cb=on_token if attempt == 0 else None,
                                    temperature=0.1,
                                )
                                parsed_c = _parse_json_v2(raw_c)
                            except Exception as exc:
                                logger.warning("V2 summary claim request failed for chapter %d attempt %d", ch_idx + 1, attempt + 1, exc_info=True)
                                rec["attempts"].append({"attempt": attempt + 1, "error": str(exc)})
                                rec["dropped_reason"] = f"request_error:{exc}"
                                break
                            if not parsed_c:
                                feedback = "invalid_json"
                                rec["attempts"].append({"attempt": attempt + 1, "raw": raw_c[:300], "reasons": [feedback]})
                                continue
                            sent = str(parsed_c.get("sentence") or "").strip()
                            quote = str(parsed_c.get("quote") or "").strip()
                            speaker = str(parsed_c.get("speaker") or "uncertain").strip() or "uncertain"
                            if not has_speaker_labels:
                                speaker = "uncertain"
                            if attempt == 0:
                                rec["first_draft"] = {"sentence": sent, "quote": quote, "speaker": speaker}
                                if sent:
                                    first_draft_sentences.append(sent)
                            if not sent:
                                feedback = "empty_sentence"
                                rec["attempts"].append({"attempt": attempt + 1, "sentence": sent, "quote": quote, "speaker": speaker, "reasons": [feedback]})
                                continue
                            ok, reasons, details = _check_claim(sent, quote, ch_segs, full_text)
                            rec["attempts"].append({
                                "attempt": attempt + 1,
                                "sentence": sent,
                                "quote": quote,
                                "speaker": speaker,
                                "ok": ok,
                                "reasons": reasons,
                                "check_details": details,
                            })
                            if ok:
                                rec["final_sentence"] = sent
                                rec["quote"] = quote
                                rec["speaker"] = speaker
                                rec["verified"] = True
                                rec["check_details"] = details
                                verified_sentences.append(sent)
                                accepted = True
                                break
                            feedback = "; ".join(reasons)
                            rec["dropped_reason"] = feedback
                        if not accepted and not rec["dropped_reason"]:
                            rec["dropped_reason"] = feedback or "unverified"
                        claim_records.append(rec)

                    _sync_debug_stats()
                    if debug_out is not None:
                        debug_out["summary_claims"] = claim_records
                        debug_out["first_draft_summary"] = (
                            " ".join(first_draft_sentences) if first_draft_sentences else None
                        )

                    if verified_sentences and llm_chapters:
                        final_summary = " ".join(verified_sentences)
                        if debug_out is not None:
                            debug_out["final_summary"] = final_summary
                        return final_summary, llm_chapters

                    # If ONLY the summary failed/dropped, keep the good LLM chapter titles and fall back just the summary.
                    if llm_chapters and any(raw_titles):
                        logger.warning(
                            "V2 summary empty/unverified; keeping %d LLM chapter titles with extractive summary",
                            len(llm_chapters),
                        )
                        ep_kw: Counter[str] = Counter()
                        for idx in non_ad_indices:
                            for low, _is_prop in _extract_chapter_tokens(segments[idx].text):
                                ep_kw[str(low)] += 1
                        top_kw = [k for k, _ in ep_kw.most_common(4)]
                        fallback_sum = f"Topics include {', '.join(top_kw)}." if top_kw else None
                        if debug_out is not None:
                            debug_out["summary_fallback_used"] = True
                            debug_out["final_summary"] = fallback_sum
                        return fallback_sum, llm_chapters
            except Exception:
                logger.exception("Chat model V2 summary/chapters failed; falling back to extractive")
        else:
            try:
                if use_existing_chapters:
                    # Chapters already provided by feed or embedded tags; ask LLM only for summary (R1)
                    non_ad_texts = [segments[i].text.strip() for i in non_ad_indices if segments[i].text.strip()]
                    step_s = max(1, len(non_ad_texts) // 36)
                    excerpt_text = " ".join(non_ad_texts[::step_s][:36])[:6400]
                    prompt = (
                        "Summarize this podcast episode in 2-3 concise sentences based on the excerpts below.\n"
                        'Return ONLY valid JSON: {"summary": "..."}\n\n'
                        f"Excerpts:\n{excerpt_text}\n\nJSON:"
                    )
                else:
                    chapter_blocks: list[str] = []
                    for b_pos, txts in enumerate(chapter_texts_list):
                        non_empty = [t.strip() for t in txts if t.strip()]
                        if non_empty:
                            step_c = max(1, len(non_empty) // 14)
                            excerpt = " ".join(non_empty[::step_c][:14])[:1200]
                        else:
                            excerpt = ""
                        start_sec = chapter_starts_ms[b_pos] // 1000
                        chapter_blocks.append(
                            f"Chapter {b_pos + 1} [{start_sec // 60:02d}:{start_sec % 60:02d}]: {excerpt}"
                        )
                    n_ch = len(boundaries)
                    batch_size = 8
                    first_n = min(batch_size, n_ch)
                    first_blocks_text = "\n".join(chapter_blocks[:first_n])
                    example_titles = json.dumps([f"Title {i + 1}" for i in range(first_n)])
                    prompt = (
                        "Summarize this podcast episode in 2-3 concise sentences, and write a specific, "
                        f"descriptive 3-7 word chapter title for EVERY ONE of the {first_n} chapters below.\n"
                        "Name the concrete person, company, event, or topic discussed in each chapter "
                        '(e.g. "NVIDIA Senate Hearing Fallout", "Texas Municipal Budget Debate"). '
                        'Avoid generic two-noun "X and Y" pairings.\n'
                        f'The "titles" array MUST contain exactly {first_n} strings (one per chapter, in order).\n'
                        "Return ONLY valid JSON: "
                        f'{{"summary": "...", "titles": {example_titles}}}\n\n'
                        f"Chapters:\n{first_blocks_text}\n\nJSON:"
                    )

                chat_llm = _get_chat_llm(chat_model_path)

                def _run_chat_completion(
                    user_prompt: str,
                    max_toks: int,
                    stream_cb: Optional[Any] = None,
                    temperature: float = 0.35,
                ) -> str:
                    with _CHAT_LLM_LOCK:
                        if hasattr(chat_llm, "create_chat_completion"):
                            messages = [
                                {
                                    "role": "system",
                                    "content": (
                                        "You are a concise podcast editor. Return ONLY valid JSON with no "
                                        "markdown fences or extra commentary."
                                    ),
                                },
                                {"role": "user", "content": user_prompt},
                            ]
                            try:
                                out = chat_llm.create_chat_completion(
                                    messages=messages,
                                    max_tokens=max_toks,
                                    temperature=temperature,
                                    repeat_penalty=1.1,
                                    response_format={"type": "json_object"},
                                    stream=stream_cb is not None,
                                )
                            except TypeError:
                                try:
                                    out = chat_llm.create_chat_completion(
                                        messages=messages,
                                        max_tokens=max_toks,
                                        temperature=temperature,
                                        response_format={"type": "json_object"},
                                    )
                                except TypeError:
                                    out = chat_llm.create_chat_completion(
                                        messages=messages,
                                        max_tokens=max_toks,
                                        temperature=temperature,
                                    )
                            if isinstance(out, dict):
                                return out["choices"][0]["message"]["content"].strip()
                            parts_stream: list[str] = []
                            tok_count = 0
                            for chunk in out:
                                delta = chunk.get("choices", [{}])[0].get("delta", {}).get("content", "")
                                if delta:
                                    parts_stream.append(delta)
                                    tok_count += 1
                                    if stream_cb is not None:
                                        stream_cb(tok_count)
                            return "".join(parts_stream).strip()
                        out = chat_llm.create_completion(user_prompt, max_tokens=max_toks, temperature=0.2)
                        return out["choices"][0]["text"].strip()

                def _parse_json_object(text: str) -> Optional[dict[str, Any]]:
                    cleaned = re.sub(r"^```(?:json)?\s*|\s*```$", "", text.strip(), flags=re.IGNORECASE)
                    match = re.search(r"\{.*\}", cleaned, flags=re.DOTALL)
                    if not match:
                        return None
                    candidate = re.sub(r",\s*([}\]])", r"\1", match.group(0))
                    parsed_obj = json.loads(candidate)
                    return parsed_obj if isinstance(parsed_obj, dict) else None

                def _name_chapter_batch(start_idx: int, end_idx: int) -> list[str]:
                    count = end_idx - start_idx
                    blocks_text = "\n".join(chapter_blocks[start_idx:end_idx])
                    ex = json.dumps([f"Title {i + 1}" for i in range(start_idx, end_idx)])
                    batch_prompt = (
                        "Write a specific, descriptive 3-7 word chapter title for EVERY ONE of the "
                        f"{count} podcast chapters below.\n"
                        "Name the concrete person, company, event, or topic discussed in each chapter "
                        '(e.g. "NVIDIA Senate Hearing Fallout", "Texas Municipal Budget Debate"). '
                        'Avoid generic two-noun "X and Y" pairings.\n'
                        f'The "titles" array MUST contain exactly {count} strings (one per chapter, in order).\n'
                        f'Return ONLY valid JSON: {{"titles": {ex}}}\n\n'
                        f"Chapters:\n{blocks_text}\n\nJSON:"
                    )
                    batch_raw = _run_chat_completion(batch_prompt, max_toks=512)
                    batch_parsed = _parse_json_object(batch_raw)
                    if batch_parsed and isinstance(batch_parsed.get("titles"), list):
                        return [str(t) for t in batch_parsed["titles"][:count]]
                    return []

                max_toks = 256 if use_existing_chapters else 768
                raw_text = _run_chat_completion(prompt, max_toks=max_toks, stream_cb=on_token)
                parsed = _parse_json_object(raw_text)
                if parsed is not None:
                    llm_summary = str(parsed.get("summary") or "").strip() or None
                    if use_existing_chapters:
                        if llm_summary:
                            return llm_summary, embedded_chapters
                    else:
                        n_ch = len(boundaries)
                        raw_titles = [str(t) for t in (parsed.get("titles") or [])[:first_n]]
                        if len(raw_titles) < first_n:
                            missing_start = len(raw_titles)
                            logger.warning(
                                "Chat model returned %d/%d chapter titles in batch 1; retrying for remaining %d",
                                missing_start,
                                first_n,
                                first_n - missing_start,
                            )
                            try:
                                raw_titles.extend(_name_chapter_batch(missing_start, first_n))
                            except Exception:
                                logger.warning("Retry for missing chapter titles failed", exc_info=True)
                        for batch_start in range(first_n, n_ch, batch_size):
                            batch_end = min(batch_start + batch_size, n_ch)
                            try:
                                batch_titles = _name_chapter_batch(batch_start, batch_end)
                                if len(batch_titles) < (batch_end - batch_start):
                                    logger.warning(
                                        "Chat model returned %d/%d chapter titles in batch %d-%d",
                                        len(batch_titles),
                                        batch_end - batch_start,
                                        batch_start + 1,
                                        batch_end,
                                    )
                                raw_titles.extend(batch_titles)
                            except Exception:
                                logger.warning(
                                    "Chapter batch %d-%d failed", batch_start + 1, batch_end, exc_info=True
                                )
                        # When chapters were batched (>8), batch 1 only saw the first 8 chapters.
                        # Generate a full-episode summary covering all chapters.
                        if n_ch > first_n:
                            try:
                                overview_lines: list[str] = []
                                for b_pos in range(n_ch):
                                    ch_title = (
                                        str(raw_titles[b_pos]).strip()
                                        if b_pos < len(raw_titles) and str(raw_titles[b_pos]).strip()
                                        else f"Chapter {b_pos + 1}"
                                    )
                                    non_empty = [t.strip() for t in chapter_texts_list[b_pos] if t.strip()]
                                    snippet = " ".join(non_empty[:3])[:220] if non_empty else ""
                                    overview_lines.append(f"- {ch_title}: {snippet}")
                                full_sum_prompt = (
                                    "Write a neutral, factual 2-3 sentence overview of the topics covered across "
                                    "this entire podcast episode based on ALL of its chapters below.\n"
                                    "Only mention people, events, and topics explicitly named below; do not invent "
                                    "causal links, motives, or allegations.\n"
                                    'Return ONLY valid JSON: {"summary": "..."}\n\n'
                                    "Chapters:\n" + "\n".join(overview_lines) + "\n\nJSON:"
                                )
                                sum_raw = _run_chat_completion(full_sum_prompt, max_toks=256, temperature=0.1)
                                sum_parsed = _parse_json_object(sum_raw)
                                if sum_parsed and str(sum_parsed.get("summary") or "").strip():
                                    llm_summary = str(sum_parsed["summary"]).strip()
                            except Exception:
                                logger.warning("Full-episode summary pass failed; keeping batch-1 summary", exc_info=True)
                        seen_titles: set[str] = set()
                        llm_chapters: list[DesktopChapterDto] = []
                        for b_pos in range(n_ch):
                            candidate = (
                                str(raw_titles[b_pos]).strip()[:80]
                                if b_pos < len(raw_titles)
                                else ""
                            )
                            norm_cand = candidate.lower()
                            if not candidate or norm_cand in seen_titles:
                                candidate = _name_chapter_from_tfidf(
                                    chapter_texts_list[b_pos], all_chunk_token_sets, b_pos
                                )
                            if candidate.lower() in seen_titles:
                                candidate = f"{candidate[:72]} ({b_pos + 1})"
                            seen_titles.add(candidate.lower())
                            llm_chapters.append(
                                DesktopChapterDto(
                                    startMs=chapter_starts_ms[b_pos],
                                    title=candidate,
                                    source="auto",
                                )
                            )
                        if llm_summary and llm_chapters:
                            return llm_summary, llm_chapters
                    logger.warning("Chat model JSON missing summary/chapters; raw=%r", raw_text[:240])
                else:
                    logger.warning("Chat model returned non-JSON output; raw=%r", raw_text[:240])
            except Exception:
                logger.exception("Chat model summary/chapters failed; falling back to extractive")
    else:
        logger.info("No chat model found at %s; using extractive summary & TF-IDF chapters", chat_model_path)

    if embedded_chapters:
        chapters = embedded_chapters
    elif use_existing_chapters:
        chapters = []
    else:
        chapters = []
        for b_pos in range(len(boundaries)):
            title = _name_chapter_from_tfidf(chapter_texts_list[b_pos], all_chunk_token_sets, b_pos)
            chapters.append(
                DesktopChapterDto(
                    startMs=chapter_starts_ms[b_pos],
                    title=title,
                    source="auto",
                )
            )

    ep_keywords: Counter[str] = Counter()
    for idx in non_ad_indices:
        for low, _ in _extract_chapter_tokens(segments[idx].text):
            ep_keywords[low] += 1
    top_kw = {w for w, _ in ep_keywords.most_common(15)}

    centroid = np.mean(sub_emb, axis=0)
    centroid /= float(np.linalg.norm(centroid)) + 1e-12

    filler_starts = re.compile(
        r"^(?:yeah|yes|no|well|okay|ok|right|totally|exactly|i mean|you know|so it is|i guess|so,|but,|and,|uh\b|um\b|like,|wait,)\b",
        re.IGNORECASE,
    )
    promo_cues = re.compile(
        r"\b(?:promo code|dot com|slash|subscribe|patreon|sponsor|sponsored by)\b",
        re.IGNORECASE,
    )
    banter_cues = re.compile(
        r"(?:\s-\s|\?|good guess|we'll explain|you said|my question|two acceptable)",
        re.IGNORECASE,
    )
    intro_cues = re.compile(
        r"\b(?:talking about|today on the show|welcome to|going to talk about|this week we)\b",
        re.IGNORECASE,
    )

    runs: list[list[int]] = []
    for k, idx in enumerate(non_ad_indices):
        if not runs:
            runs.append([k])
        else:
            prev_idx = non_ad_indices[runs[-1][-1]]
            gap = segments[idx].start - segments[prev_idx].end
            if idx == prev_idx + 1 and gap < 2.5:
                runs[-1].append(k)
            else:
                runs.append([k])

    sentence_candidates: list[tuple[float, float, str]] = []
    for run in runs:
        spans: list[tuple[int, int, int]] = []
        parts: list[str] = []
        cursor = 0
        for k in run:
            t = re.sub(r"\s+", " ", segments[non_ad_indices[k]].text).strip()
            if not t:
                continue
            if parts:
                parts.append(" ")
                cursor += 1
            start_c = cursor
            parts.append(t)
            cursor += len(t)
            spans.append((start_c, cursor, k))
        run_text = "".join(parts)
        if not run_text:
            continue

        sent_start = 0
        for m_split in re.finditer(r'(?<=[.!?])\s+(?=[A-Z"\'(\-])', run_text):
            sent_end = m_split.start()
            _score_sentence = run_text[sent_start:sent_end].strip().lstrip("- ")
            _s_start, _s_end = sent_start, sent_end
            sent_start = m_split.end()
            if _score_sentence:
                k_list = [k for cs, ce, k in spans if ce > _s_start and cs < _s_end]
                if not k_list:
                    continue
                wc = len(_score_sentence.split())
                if wc < 10 or wc > 45:
                    continue
                if not (_score_sentence[0].isupper() or _score_sentence[0] in '"\''):
                    continue
                if not _score_sentence.endswith((".", "!")) or _score_sentence.endswith("?"):
                    continue
                if (
                    filler_starts.search(_score_sentence)
                    or promo_cues.search(_score_sentence)
                    or banter_cues.search(_score_sentence)
                ):
                    continue
                sent_vec = np.mean(sub_emb[k_list], axis=0)
                sent_vec /= float(np.linalg.norm(sent_vec)) + 1e-12
                emb_sc = float(np.dot(sent_vec, centroid))
                kw_hits = sum(1 for low, _ in _extract_chapter_tokens(_score_sentence) if low in top_kw)
                score = emb_sc + 0.08 * min(kw_hits, 5) + (0.05 if 14 <= wc <= 32 else 0.0)
                if k_list[0] < max(12, m // 6) and intro_cues.search(_score_sentence):
                    score += 0.55
                sentence_candidates.append((score, segments[non_ad_indices[k_list[0]]].start, _score_sentence))

        tail = run_text[sent_start:].strip().lstrip("- ")
        if tail and tail.endswith((".", "!")) and not tail.endswith("?"):
            k_list = [k for cs, ce, k in spans if ce > sent_start]
            wc = len(tail.split())
            if (
                k_list
                and 10 <= wc <= 45
                and (tail[0].isupper() or tail[0] in '"\'')
                and not filler_starts.search(tail)
                and not promo_cues.search(tail)
                and not banter_cues.search(tail)
            ):
                sent_vec = np.mean(sub_emb[k_list], axis=0)
                sent_vec /= float(np.linalg.norm(sent_vec)) + 1e-12
                emb_sc = float(np.dot(sent_vec, centroid))
                kw_hits = sum(1 for low, _ in _extract_chapter_tokens(tail) if low in top_kw)
                score = emb_sc + 0.08 * min(kw_hits, 5) + (0.05 if 14 <= wc <= 32 else 0.0)
                if k_list[0] < max(12, m // 6) and intro_cues.search(tail):
                    score += 0.55
                sentence_candidates.append((score, segments[non_ad_indices[k_list[0]]].start, tail))

    if not sentence_candidates:
        emb_scores = sub_emb @ centroid
        for k, idx in enumerate(non_ad_indices):
            seg = segments[idx]
            txt = re.sub(r"\s+", " ", seg.text).strip()
            wc = len(txt.split())
            if (
                wc < 10
                or wc > 42
                or txt.endswith("?")
                or filler_starts.search(txt)
                or banter_cues.search(txt)
            ):
                continue
            kw_hits = sum(1 for low, _ in _extract_chapter_tokens(txt) if low in top_kw)
            score = float(emb_scores[k]) + 0.08 * min(kw_hits, 5)
            if k < max(12, m // 6) and intro_cues.search(txt):
                score += 0.55
            cleaned = txt.rstrip(",;:- ")
            if cleaned and cleaned[0].islower():
                cleaned = cleaned[0].upper() + cleaned[1:]
            if cleaned and cleaned[-1] not in ".!?":
                cleaned += "."
            sentence_candidates.append((score, seg.start, cleaned))

    sentence_candidates.sort(key=lambda x: x[0], reverse=True)
    chosen_sents: list[tuple[float, str]] = []
    for _, start_s, sent_txt in sentence_candidates:
        if all(abs(start_s - c_start) >= 90.0 for c_start, _ in chosen_sents):
            chosen_sents.append((start_s, sent_txt))
            if len(chosen_sents) >= 2:
                break
    chosen_sents.sort(key=lambda x: x[0])
    summary = " ".join(sent_txt for _, sent_txt in chosen_sents) if chosen_sents else None

    return summary, chapters
