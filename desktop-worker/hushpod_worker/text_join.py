"""Joining and counting words for scripts written without spaces (Japanese, Chinese)."""

from __future__ import annotations

import re
from typing import Iterable

# Kana, CJK ideographs, CJK punctuation and full/half-width forms. Not Hangul: Korean uses spaces.
_NO_SPACE = "\u3000-\u30ff\u31f0-\u31ff\u3400-\u4dbf\u4e00-\u9fff\uf900-\ufaff\uff01-\uff9f"
_NO_SPACE_RE = re.compile(f"[{_NO_SPACE}]")
_PUNCT_RE = re.compile("[\u3000-\u3004\u3008-\u3020\u30fb\uff01-\uff0f\uff1a-\uff20\uff3b-\uff40\uff5b-\uff65]")


def is_unspaced(text: str) -> bool:
    """True when `text` ends in a script written without spaces."""
    return bool(text) and bool(_NO_SPACE_RE.match(text[-1]))


def join_words(texts: Iterable[str]) -> str:
    """Joins words with spaces, except between two characters of a script that has none."""
    out = ""
    for raw in texts:
        t = raw.strip()
        if not t:
            continue
        if out and not (_NO_SPACE_RE.match(out[-1]) and _NO_SPACE_RE.match(t[0])):
            out += " "
        out += t
    return out


def count_words(text: str) -> int:
    """Words in `text`. Two Japanese or Chinese characters count as about one word."""
    chars = _NO_SPACE_RE.findall(text)
    if not chars:
        return len(text.split())
    letters = sum(1 for c in chars if not _PUNCT_RE.match(c))
    return len(_NO_SPACE_RE.sub(" ", text).split()) + (letters + 1) // 2
