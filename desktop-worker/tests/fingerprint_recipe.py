"""Builds the test sound for shared/fingerprint-test-cases.json.

Whole-number steps only, so Python, Kotlin and JavaScript make exactly the same samples.
"""

from __future__ import annotations

import numpy as np


def build_pcm(recipe: list) -> np.ndarray:
    out: list[float] = []
    for kind, count, seed in recipe:
        if kind == "silence":
            out.extend([0.0] * count)
            continue
        s = seed
        for i in range(count):
            s = (s * 1664525 + 1013904223) & 0xFFFFFFFF
            noise = (s >> 16) - 32768
            # A square tone that changes pitch four times a second, over noise.
            half_period = 8 + ((i // 4000) * 5 + seed) % 29
            tone = 9000 if (i // half_period) % 2 == 0 else -9000
            out.append((tone + noise // 16) / 32768.0)
    return np.array(out, dtype=np.float32)
