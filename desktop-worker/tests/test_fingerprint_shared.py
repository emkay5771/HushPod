"""The phone, the browser and this worker must make the same fingerprint from the same sound.

shared/fingerprint-test-cases.json is also read by SharedFingerprintTest.kt and
web-player/test/fingerprint.test.mjs.
"""

from __future__ import annotations

import base64
import json
import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parent))

from fingerprint_recipe import build_pcm  # noqa: E402
from hushpod_worker.fingerprint import EpisodeFingerprint, compute_fingerprint  # noqa: E402

CASES = json.loads(
    (Path(__file__).resolve().parents[2] / "shared" / "fingerprint-test-cases.json").read_text(encoding="utf-8")
)["cases"]


@pytest.mark.parametrize("case", CASES, ids=lambda c: c["name"])
def test_same_fingerprint_as_the_shared_file(case: dict) -> None:
    pcm = build_pcm(case["recipe"])
    assert len(pcm) == case["samples"]
    fp = compute_fingerprint(pcm, file_sha256="0" * 64, podcast_key="k")
    assert int(fp.duration_ms) == case["durationMs"]
    assert [int(h) for h in fp.hashes] == case["hashes"]
    assert "".join("1" if a else "0" for a in fp.active) == case["active"]


@pytest.mark.parametrize("case", CASES, ids=lambda c: c["name"])
def test_reads_the_shared_bytes(case: dict) -> None:
    fp = EpisodeFingerprint.from_bytes(base64.b64decode(case["bytesBase64"]), file_sha256="0" * 64, podcast_key="k")
    assert int(fp.duration_ms) == case["durationMs"]
    assert [int(h) for h in fp.hashes] == case["hashes"]
    assert "".join("1" if a else "0" for a in fp.active) == case["active"]
