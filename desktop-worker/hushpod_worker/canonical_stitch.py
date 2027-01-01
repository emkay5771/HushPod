from __future__ import annotations

from typing import Callable, Iterable

from .fingerprint import SameEpisodeAlignment, SameEpisodeMatchRun
from .models import DesktopChapterDto, SegmentDto, WordDto


def main_sequence_runs(matched_runs: list[SameEpisodeMatchRun]) -> list[SameEpisodeMatchRun]:
    """Longest chain of runs that keeps the same order in both files.

    The same ad can play in a different slot in each file. Its audio matches, but it must not move chapters.
    """
    runs = sorted(matched_runs, key=lambda r: r.query_start_ms)
    if not runs:
        return []
    best = [r.query_end_ms - r.query_start_ms for r in runs]
    prev = [-1] * len(runs)
    for i, r in enumerate(runs):
        own = best[i]
        for j in range(i):
            if runs[j].ref_end_ms <= r.ref_start_ms + 200 and best[j] + own > best[i]:
                best[i], prev[i] = best[j] + own, j
    i = max(range(len(runs)), key=lambda k: best[k])
    chain: list[SameEpisodeMatchRun] = []
    while i >= 0:
        chain.append(runs[i])
        i = prev[i]
    return chain[::-1]


def shift_chapters_for_runs(
    cached_chapters: Iterable[DesktopChapterDto],
    matched_runs: list[SameEpisodeMatchRun],
    duration_ms: int,
) -> list[DesktopChapterDto]:
    """Shifts cached chapter timestamps onto User B's timeline.

    A chapter that starts inside audio User B does not have (an old ad) moves to where the show resumes.
    """
    chain = main_sequence_runs(matched_runs)
    out: list[DesktopChapterDto] = []
    for ch in cached_chapters:
        t = ch.startMs
        if t <= 0 or not chain:
            new_ms = t
        else:
            run = next((r for r in chain if t < r.ref_end_ms), chain[-1])
            new_ms = max(t, run.ref_start_ms) + run.offset_ms
        new_ms = max(0, min(duration_ms, new_ms))
        out.append(DesktopChapterDto(startMs=new_ms, title=ch.title, source=ch.source))
    out.sort(key=lambda c: c.startMs)
    return out


def expand_gap_with_margin(
    gap_start_ms: int,
    gap_end_ms: int,
    duration_ms: int,
    margin_ms: int = 4000,
) -> tuple[int, int]:
    """Expands an unmatched gap by margin_ms on both sides so join-boundary words are re-transcribed."""
    return (max(0, gap_start_ms - margin_ms), min(duration_ms, gap_end_ms + margin_ms))


def shift_cached_words_for_runs(
    cached_words: Iterable[WordDto],
    matched_runs: list[SameEpisodeMatchRun],
    excluded_ranges_ms: list[tuple[int, int]],
) -> list[WordDto]:
    """Shifts cached WordDtos onto User B's timeline per matched run, excluding join/gap margins."""
    out: list[WordDto] = []
    # Keep the spoken order inside each run: real word timings overlap slightly, so never re-sort them.
    for run in sorted(matched_runs, key=lambda r: r.query_start_ms):
        off_s = run.offset_ms / 1000.0
        r_lo_s = run.ref_start_ms / 1000.0
        r_hi_s = run.ref_end_ms / 1000.0
        for w in cached_words:
            mid_s = 0.5 * (w.start + w.end)
            if mid_s < r_lo_s or mid_s >= r_hi_s:
                continue
            new_start = w.start + off_s
            new_end = w.end + off_s
            new_mid_ms = 0.5 * (new_start + new_end) * 1000.0
            if any(lo <= new_mid_ms <= hi for lo, hi in excluded_ranges_ms):
                continue
            out.append(WordDto(start=round(new_start, 3), end=round(new_end, 3), text=w.text))
    return out


def _norm_word(text: str) -> str:
    return "".join(ch for ch in text.lower() if ch.isalnum())


def _find_edge_anchor(
    cached_words: list[WordDto],
    new_words: list[WordDto],
    edge_s: float,
    *,
    search_window_s: float = 1.1,
    max_time_diff_s: float = 0.15,
) -> tuple[int, int] | None:
    """Finds (cached_idx, new_idx) for a matching anchor word near edge_s."""
    best: tuple[float, int, int] | None = None
    for ci, cw in enumerate(cached_words):
        cmid = 0.5 * (cw.start + cw.end)
        if abs(cmid - edge_s) > search_window_s:
            continue
        cnorm = _norm_word(cw.text)
        if not cnorm:
            continue
        for ni, nw in enumerate(new_words):
            nmid = 0.5 * (nw.start + nw.end)
            if abs(nmid - edge_s) > search_window_s:
                continue
            if _norm_word(nw.text) != cnorm:
                continue
            tdiff = abs(nw.start - cw.start)
            if tdiff <= max_time_diff_s:
                score = abs(cmid - edge_s) + tdiff
                if best is None or score < best[0]:
                    best = (score, ci, ni)
    return (best[1], best[2]) if best is not None else None


def _find_silence_split_s(words: list[WordDto], edge_s: float, search_window_s: float = 1.0) -> float:
    """Finds midpoint of the largest silence gap near edge_s, or edge_s if none."""
    best_gap = -1.0
    best_mid = edge_s
    for i in range(len(words) - 1):
        a, b = words[i], words[i + 1]
        mid = 0.5 * (a.end + b.start)
        if abs(mid - edge_s) > search_window_s:
            continue
        gap = b.start - a.end
        if gap > best_gap:
            best_gap = gap
            best_mid = mid
    return best_mid if best_gap >= 0.08 else edge_s


def _join(a: list[WordDto], b: list[WordDto], tol_s: float = 0.15) -> list[WordDto]:
    """Concatenates in spoken order and drops a word repeated at the seam. Never sorts or clamps, which
    used to shrink overlapping words to nothing (a filter word of zero length is not muted)."""
    if a and b and _norm_word(a[-1].text) == _norm_word(b[0].text) and abs(a[-1].start - b[0].start) <= tol_s:
        b = b[1:]
    return a + b


def _keep_cached_where_silent(
    new: list[WordDto],
    cached: list[WordDto],
    lo_s: float,
    hi_s: float,
    edited_ranges_ms: Iterable[tuple[int, int]] = (),
    min_words: int = 3,
) -> list[WordDto]:
    """Restores cached words where the short re-read skipped speech in audio both files share."""
    edited = [(lo / 1000.0, hi / 1000.0) for lo, hi in edited_ranges_ms]
    groups: list[list[WordDto]] = []
    cur: list[WordDto] = []
    for w in cached:
        if not lo_s <= 0.5 * (w.start + w.end) <= hi_s:
            continue
        heard = any(n.start < w.end and n.end > w.start for n in new)
        if heard or any(w.start < hi and w.end > lo for lo, hi in edited):
            if cur:
                groups.append(cur)
                cur = []
        else:
            cur.append(w)
    if cur:
        groups.append(cur)
    out = list(new)
    for g in groups:
        if len(g) >= min_words:
            pos = next((i for i, n in enumerate(out) if n.start >= g[0].start), len(out))
            out[pos:pos] = g
    return out


def reread_ranges(alignment: SameEpisodeAlignment, margin_ms: int = 4000) -> list[tuple[int, int]]:
    """Ranges of User B's audio to transcribe again: new audio and small edits, each with a margin."""
    merged: list[tuple[int, int]] = []
    for lo, hi in sorted(
        expand_gap_with_margin(lo, hi, alignment.query_duration_ms, margin_ms=margin_ms)
        for lo, hi in [*alignment.unmatched_gaps, *alignment.edited_ranges]
    ):
        if merged and lo <= merged[-1][1]:
            merged[-1] = (merged[-1][0], max(merged[-1][1], hi))
        else:
            merged.append((lo, hi))
    return merged


def stitch_episode_transcript(
    cached_words: list[WordDto],
    alignment: SameEpisodeAlignment,
    transcribe_range_fn: Callable[[int, int], list[WordDto]],
    *,
    margin_ms: int = 4000,
    context_ms: int = 1000,
    segment_fn: Callable[[list[WordDto]], list[SegmentDto]] | None = None,
) -> tuple[list[WordDto], list[SegmentDto], list[tuple[int, int]]]:
    """Stitches cached words with re-transcribed gaps + join margins on User B's timeline.

    Requests ~context_ms (default 1 s) of extra audio on each side of every range so ASR has
    context for edge words, then joins cleanly on a matching anchor word near each edge (or
    the largest nearby silence gap), discarding the extra context words. `segment_fn` must group words
    the way the engine does in full processing, because the ad tagger reads those groups.
    """
    merged_ranges = reread_ranges(alignment, margin_ms)

    # Shift ALL cached words across matched runs (no hard drop before anchor/silence splicing)
    current = shift_cached_words_for_runs(cached_words, alignment.matched_runs, [])

    for lo_ms, hi_ms in merged_ranges:
        if hi_ms <= lo_ms:
            continue
        ctx_lo_ms = max(0, lo_ms - context_ms)
        ctx_hi_ms = min(alignment.query_duration_ms, hi_ms + context_ms)
        new_words = _keep_cached_where_silent(
            list(transcribe_range_fn(ctx_lo_ms, ctx_hi_ms)),
            current,
            ctx_lo_ms / 1000.0,
            ctx_hi_ms / 1000.0,
            alignment.edited_ranges,
        )

        lo_s = lo_ms / 1000.0
        hi_s = hi_ms / 1000.0

        # Left join at lo_s
        left_anchor = _find_edge_anchor(current, new_words, lo_s) if lo_ms > 0 else None
        if left_anchor is not None:
            c_left_idx, n_left_idx = left_anchor
            left_cached = current[:c_left_idx]
            new_from = n_left_idx
        elif lo_ms > 0:
            split_s = _find_silence_split_s(new_words, lo_s)
            left_cached = [w for w in current if 0.5 * (w.start + w.end) < split_s]
            new_from = next(
                (i for i, w in enumerate(new_words) if 0.5 * (w.start + w.end) >= split_s),
                len(new_words),
            )
        else:
            left_cached = []
            new_from = 0

        # Right join at hi_s
        right_anchor = _find_edge_anchor(current, new_words, hi_s) if hi_ms < alignment.query_duration_ms else None
        if right_anchor is not None:
            c_right_idx, n_right_idx = right_anchor
            right_cached = current[c_right_idx:]
            new_to = n_right_idx
        elif hi_ms < alignment.query_duration_ms:
            split_s = _find_silence_split_s(new_words, hi_s)
            right_cached = [w for w in current if 0.5 * (w.start + w.end) >= split_s]
            new_to = next(
                (i for i, w in enumerate(new_words) if 0.5 * (w.start + w.end) >= split_s),
                len(new_words),
            )
        else:
            right_cached = []
            new_to = len(new_words)

        kept_new = new_words[new_from:new_to] if new_to >= new_from else []
        current = _join(_join(left_cached, kept_new), right_cached)

    if segment_fn is not None:
        return current, segment_fn(current), merged_ranges

    from .ad_tagger import split_sentences

    # split_sentences() joins words with "".join, so pass copies with a leading space
    # while keeping the returned `current` word texts stripped.
    spaced_words = [
        WordDto(start=w.start, end=w.end, text=" " + w.text.strip())
        if w.text and not w.text.startswith(" ")
        else w
        for w in current
    ]
    segments = split_sentences(spaced_words)
    return current, segments, merged_ranges
