from __future__ import annotations

import numpy as np

from hushpod_worker.canonical_stitch import shift_chapters_for_runs, stitch_episode_transcript
from hushpod_worker.fingerprint import (
    SAMPLE_RATE,
    SameEpisodeAlignment,
    SameEpisodeMatchRun,
    align_same_episode_dai,
    compute_episode_fingerprint_from_path,
    compute_fingerprint,
)
from hushpod_worker.models import DesktopChapterDto, WordDto


def _make_speech_like_signal(duration_s: float, seed: int = 42) -> np.ndarray:
    """Generates a non-periodic, modulated broadband signal suitable for spectral fingerprinting."""
    rng = np.random.default_rng(seed)
    n = int(duration_s * SAMPLE_RATE)
    t = np.arange(n, dtype=np.float32) / SAMPLE_RATE
    # Slowly varying bandpass-like bursts mimicking speech syllables
    noise = rng.standard_normal(n).astype(np.float32)
    env = (0.5 + 0.5 * np.sin(2 * np.pi * 3.1 * t)) * (0.6 + 0.4 * np.sin(2 * np.pi * 0.7 * t))
    sig = noise * env * 0.35
    # Add low-frequency tone modulation so consecutive FFT bands have crisp contrast
    sig += 0.25 * np.sin(2 * np.pi * (400.0 + 300.0 * np.sin(2 * np.pi * 1.9 * t)) * t)
    return sig.astype(np.float32)


def test_align_same_episode_dai_handles_non_100ms_ad_splice():
    base = _make_speech_like_signal(30.0, seed=7)
    ref_fp = compute_fingerprint(base, file_sha256="ref", podcast_key="show", episode_id="ep1")

    # Insert a 4.34-second DAI ad at 12.0s (40 ms phase shift — NOT a multiple of 100 ms!)
    splice_sample = int(12.0 * SAMPLE_RATE)
    ad = _make_speech_like_signal(4.34, seed=999)
    user_b = np.concatenate([base[:splice_sample], ad, base[splice_sample:]])

    alignment = align_same_episode_dai(user_b, ref_fp)
    assert alignment.coverage_ratio >= 0.70
    assert len(alignment.matched_runs) >= 2
    assert len(alignment.unmatched_gaps) >= 1

    # Post-ad run should discover offset close to +4340 ms (within ~20 ms)
    last_run = alignment.matched_runs[-1]
    assert abs(last_run.offset_ms - 4340) <= 20


def test_stitch_episode_transcript_shifts_and_dedupes_join_boundaries():
    cached_words = [
        WordDto(start=1.0, end=1.4, text="hello"),
        WordDto(start=1.5, end=1.9, text="world"),
        WordDto(start=12.5, end=12.9, text="back"),
        WordDto(start=20.0, end=20.4, text="again"),
    ]
    alignment = SameEpisodeAlignment(
        matched_runs=[
            SameEpisodeMatchRun(0, 12000, 0, 12000, offset_ms=0, phase_ms=0, match_ratio=0.98),
            SameEpisodeMatchRun(16340, 34340, 12000, 30000, offset_ms=4340, phase_ms=40, match_ratio=0.97),
        ],
        unmatched_gaps=[(12000, 16340)],
        coverage_ratio=0.87,
        query_duration_ms=34340,
        ref_duration_ms=30000,
    )

    seen_ranges: list[tuple[int, int]] = []

    def _fake_transcribe(lo_ms: int, hi_ms: int) -> list[WordDto]:
        seen_ranges.append((lo_ms, hi_ms))
        return [
            WordDto(start=13.0, end=13.5, text="buy"),
            WordDto(start=13.6, end=14.0, text="now"),
            WordDto(start=16.84, end=17.24, text="back"),
        ]

    words, segments, merged_ranges = stitch_episode_transcript(
        cached_words, alignment, _fake_transcribe, margin_ms=4000
    )
    # Gap expanded by 4s margin on both sides; transcribe_range_fn gets +1s extra context on each side
    assert merged_ranges == [(8000, 20340)]
    assert seen_ranges == [(7000, 21340)]
    texts = [w.text for w in words]
    assert "hello" in texts
    assert "buy" in texts
    assert "back" in texts
    assert "again" in texts
    assert len(segments) >= 1


def test_shift_chapters_and_compute_fingerprint_from_wav(tmp_path, monkeypatch):
    import hushpod_worker.audio as audio_mod

    wav_path = tmp_path / "sample.wav"
    wav_path.write_bytes(b"RIFF")
    sig = _make_speech_like_signal(2.0, seed=11)
    monkeypatch.setattr(audio_mod, "decode_audio_16k_mono", lambda _path: (sig, 2.0))

    fp = compute_episode_fingerprint_from_path(wav_path, file_sha256="abc", podcast_key="show", episode_id="ep1")
    assert fp.file_sha256 == "abc"
    assert len(fp.hashes) > 0

    runs = [
        SameEpisodeMatchRun(0, 12000, 0, 12000, offset_ms=0, phase_ms=0, match_ratio=0.98),
        SameEpisodeMatchRun(16340, 34340, 12000, 30000, offset_ms=4340, phase_ms=40, match_ratio=0.97),
    ]
    chapters = [
        DesktopChapterDto(startMs=1000, title="Intro", source="auto"),
        DesktopChapterDto(startMs=15000, title="Main Topic", source="auto"),
    ]
    shifted = shift_chapters_for_runs(chapters, runs, duration_ms=34340)
    assert shifted[0].startMs == 1000
    assert shifted[1].startMs == 19340


def _make_stub_backend(tmp_path, *, words=None, force_low_match=False):
    from types import SimpleNamespace
    from hushpod_worker.pipeline import LocalMlBackend

    backend = object.__new__(LocalMlBackend)
    align_calls = []
    fallback_calls = []

    backend._should_use_parakeet = lambda _lang: True
    backend._parakeet = SimpleNamespace(
        model_name="parakeet-stub",
        transcribe=lambda _pcm, cancel_event=None: (
            list(words) if words is not None else [],
            [],
        ),
    )

    class _AlignerStub:
        def is_available(self):
            return True

        def align_words(self, pcm, segs, w_list, cancel_event=None):
            align_calls.append((len(pcm), len(w_list)))
            return len(w_list)

    backend._forced_aligner = _AlignerStub()
    backend._get_speaker_embedder = lambda: None
    backend._embed_segments = lambda texts, cancel_event=None: np.zeros((len(texts), 4), dtype=np.float32)
    backend._get_ort_session = lambda: SimpleNamespace(
        run=lambda _out, inp: [np.zeros((1, inp["emb"].shape[1], 1), dtype=np.float32)]
    )
    backend.whisper_model = SimpleNamespace(name="stub-whisper")

    def _fake_fallback(**kwargs):
        fallback_calls.append(kwargs)
        from hushpod_worker.models import DesktopAnalysisBundle, WordIndexBlobDto

        return (
            DesktopAnalysisBundle(
                fileSha256=kwargs["file_sha256"],
                episodeId=kwargs["episode_id"],
                durationSec=30.0,
                wordIndexBlob=WordIndexBlobDto(words=[], segments=[]),
                adSegments=[],
            ),
            np.zeros((0, 4), dtype=np.float32),
        )

    backend.analyze_with_embeddings = _fake_fallback
    return backend, align_calls, fallback_calls


def test_analyze_with_canonical_cache_match_fallback_and_empty(tmp_path, monkeypatch):
    import hushpod_worker.audio as audio_mod
    import hushpod_worker.pipeline as pipe_mod
    from hushpod_worker.models import DesktopAnalysisBundle, DesktopChapterDto, WordIndexBlobDto

    base = _make_speech_like_signal(30.0, seed=7)
    ref_fp = compute_fingerprint(base, file_sha256="ref", podcast_key="show", episode_id="ep1")
    splice = int(12.0 * SAMPLE_RATE)
    ad = _make_speech_like_signal(4.34, seed=999)
    user_b = np.concatenate([base[:splice], ad, base[splice:]])

    canon_bundle = DesktopAnalysisBundle(
        fileSha256="ref",
        episodeId="ep1",
        durationSec=30.0,
        wordIndexBlob=WordIndexBlobDto(
            words=[
                WordDto(start=1.0, end=1.4, text="hello"),
                WordDto(start=2.0, end=2.4, text="world"),
                WordDto(start=20.0, end=20.4, text="back"),
            ],
            segments=[],
        ),
        adSegments=[],
        chapters=[DesktopChapterDto(startMs=20000, title="After Ad", source="auto")],
    )
    bundle_path = tmp_path / "canon.json"
    fp_path = tmp_path / "canon.fp"
    audio_path = tmp_path / "b.bin"
    bundle_path.write_text(canon_bundle.model_dump_json(), encoding="utf-8")
    fp_path.write_bytes(ref_fp.to_bytes())
    audio_path.write_bytes(b"audio")

    monkeypatch.setattr(
        pipe_mod,
        "decode_audio_16k_mono",
        lambda _p: (user_b, len(user_b) / SAMPLE_RATE),
    )
    monkeypatch.setattr(pipe_mod, "decode_audio_24k_mid_side", lambda _p: (np.zeros(0, dtype=np.float32), None))
    monkeypatch.setattr(pipe_mod, "assign_speakers", lambda _pcm, _segs: None)
    monkeypatch.setattr(
        pipe_mod,
        "compute_segment_features",
        lambda _frames, segs, duration_sec=0.0: np.zeros((len(segs), 1), dtype=np.float32),
    )
    monkeypatch.setattr(pipe_mod, "decode_ad_segments", lambda _probs, _segs: [])
    monkeypatch.setattr(pipe_mod, "postprocess_ad_segments", lambda ads, **kw: ads)

    # 1. Matching download -> calls align_words and shifts chapter
    gap_words = [WordDto(start=1.0, end=1.3, text="sponsor")]
    backend, align_calls, fallback_calls = _make_stub_backend(tmp_path, words=gap_words)
    bundle, emb = backend.analyze_with_canonical_cache(
        audio_path=audio_path,
        file_sha256="userb",
        episode_id="ep1",
        canonical_bundle_path=bundle_path,
        canonical_fp_path=fp_path,
        on_progress=lambda *_a: None,
        language="en",
    )
    assert len(fallback_calls) == 0
    assert len(align_calls) >= 1
    assert bundle.fileSha256 == "userb"
    assert bundle.chapters[0].startMs > 23000
    assert backend._last_dai_stats["used"] is True
    assert backend._last_dai_stats["fallbackReason"] is None
    assert backend._last_dai_stats["coverage"] >= 0.70

    # 2. Low-match download -> falls back to analyze_with_embeddings
    unrelated = _make_speech_like_signal(30.0, seed=12345)
    monkeypatch.setattr(
        pipe_mod,
        "decode_audio_16k_mono",
        lambda _p: (unrelated, 30.0),
    )
    backend2, _, fallback_calls2 = _make_stub_backend(tmp_path, words=[])
    backend2.analyze_with_canonical_cache(
        audio_path=audio_path,
        file_sha256="unrelated",
        episode_id="ep1",
        canonical_bundle_path=bundle_path,
        canonical_fp_path=fp_path,
        on_progress=lambda *_a: None,
        language="en",
    )
    assert len(fallback_calls2) == 1
    assert backend2._last_dai_stats["used"] is False
    assert backend2._last_dai_stats["fallbackReason"] == "low_coverage"

    # 3. No words -> returns valid empty bundle
    empty_bundle = canon_bundle.model_copy(
        update={"wordIndexBlob": WordIndexBlobDto(words=[], segments=[]), "chapters": []}
    )
    empty_path = tmp_path / "empty.json"
    empty_path.write_text(empty_bundle.model_dump_json(), encoding="utf-8")
    monkeypatch.setattr(
        pipe_mod,
        "decode_audio_16k_mono",
        lambda _p: (user_b, len(user_b) / SAMPLE_RATE),
    )
    backend3, _, fallback_calls3 = _make_stub_backend(tmp_path, words=[])
    res_empty, emb_empty = backend3.analyze_with_canonical_cache(
        audio_path=audio_path,
        file_sha256="emptyb",
        episode_id="ep1",
        canonical_bundle_path=empty_path,
        canonical_fp_path=fp_path,
        on_progress=lambda *_a: None,
        language="en",
    )
    assert len(fallback_calls3) == 0
    assert res_empty.wordIndexBlob.words == []
    assert emb_empty.shape[0] == 0
    _ = audio_mod


def test_stitch_edge_anchors_with_80ms_jitter_no_lost_or_doubled_words():
    cached_words = [
        WordDto(start=1.0, end=1.4, text="intro"),
        WordDto(start=7.90, end=8.25, text="anchorLeft"),
        WordDto(start=8.40, end=8.80, text="oldMid"),
        # Post-ad shifted by +4.34s: 15.80 -> 20.14
        WordDto(start=15.80, end=16.15, text="anchorRight"),
        WordDto(start=16.30, end=16.70, text="outro"),
    ]
    alignment = SameEpisodeAlignment(
        matched_runs=[
            SameEpisodeMatchRun(0, 12000, 0, 12000, offset_ms=0, phase_ms=0, match_ratio=0.98),
            SameEpisodeMatchRun(16340, 34340, 12000, 30000, offset_ms=4340, phase_ms=40, match_ratio=0.97),
        ],
        unmatched_gaps=[(12000, 16340)],
        coverage_ratio=0.87,
        query_duration_ms=34340,
        ref_duration_ms=30000,
    )

    # New transcript includes +1s context words on each side and +/-80ms jitter on anchors
    def _fake_transcribe(lo_ms: int, hi_ms: int) -> list[WordDto]:
        assert lo_ms == 7000
        assert hi_ms == 21340
        return [
            WordDto(start=7.05, end=7.30, text="extraBefore"),
            WordDto(start=7.98, end=8.32, text="anchorLeft"),   # +80ms jitter
            WordDto(start=12.50, end=12.90, text="adWord"),
            WordDto(start=20.06, end=20.42, text="anchorRight"), # -80ms jitter
            WordDto(start=20.65, end=21.05, text="extraAfter"),
        ]

    words, _segs, _ranges = stitch_episode_transcript(
        cached_words, alignment, _fake_transcribe, margin_ms=4000, context_ms=1000
    )
    texts = [w.text for w in words]
    assert texts == ["intro", "anchorLeft", "adWord", "anchorRight", "outro"]


def test_stitch_uses_split_sentences_with_leading_spaces_matching_normal_pipeline():
    from hushpod_worker.ad_tagger import split_sentences

    # Stripped cached words simulating canonical stitched output
    cached_words = [
        WordDto(start=0.1, end=0.4, text="Hello"),
        WordDto(start=0.45, end=0.8, text="everyone."),
        WordDto(start=1.2, end=1.5, text="Welcome"),
        WordDto(start=1.55, end=1.8, text="back"),
        WordDto(start=1.85, end=2.1, text="today."),
    ]
    # Normal pipeline words carry leading spaces
    spaced_words = [WordDto(start=w.start, end=w.end, text=" " + w.text) for w in cached_words]
    expected_segs = split_sentences(spaced_words)

    alignment = SameEpisodeAlignment(
        matched_runs=[SameEpisodeMatchRun(0, 3000, 0, 3000, offset_ms=0, phase_ms=0, match_ratio=1.0)],
        unmatched_gaps=[],
        coverage_ratio=1.0,
        query_duration_ms=3000,
        ref_duration_ms=3000,
    )
    out_words, out_segs, _ = stitch_episode_transcript(
        cached_words, alignment, lambda _a, _b: [], margin_ms=0, context_ms=0
    )
    # Returned words remain stripped
    assert all(not w.text.startswith(" ") for w in out_words)
    # Segment text AND boundaries match normal pipeline's split_sentences output exactly
    assert [(s.start, s.end, s.text) for s in out_segs] == [
        (s.start, s.end, s.text) for s in expected_segs
    ]
    assert all(" " in s.text for s in out_segs)


def _runs(*rows):
    return [SameEpisodeMatchRun(q0, q1, r0, r1, offset_ms=q0 - r0, phase_ms=0, match_ratio=1.0) for q0, q1, r0, r1 in rows]


def test_overlapping_word_times_survive_a_join_unchanged():
    # Real word timings overlap slightly; sorting and clamping them left zero-length filter words.
    cached = [
        WordDto(start=1.00, end=1.50, text="what"),
        WordDto(start=1.45, end=1.46, text="the"),
        WordDto(start=1.44, end=1.90, text="hell"),
        WordDto(start=30.0, end=30.4, text="later"),
    ]
    al = SameEpisodeAlignment(_runs((0, 20000, 0, 20000), (25000, 60000, 20000, 55000)), [(20000, 25000)], 0.9, 60000, 55000)
    words, _segs, _ = stitch_episode_transcript(cached, al, lambda _a, _b: [])
    assert [(w.start, w.end, w.text) for w in words[:3]] == [(1.0, 1.5, "what"), (1.45, 1.46, "the"), (1.44, 1.9, "hell")]
    assert words[-1].start == 35.0


def test_sentence_skipped_by_the_reread_is_restored_but_not_inside_an_edit():
    cached = [WordDto(start=17.0 + i * 0.4, end=17.3 + i * 0.4, text=f"w{i}") for i in range(5)]
    runs = _runs((0, 20000, 0, 20000), (25000, 60000, 20000, 55000))
    al = SameEpisodeAlignment(runs, [(20000, 25000)], 0.9, 60000, 55000)
    words, _segs, _ = stitch_episode_transcript(cached, al, lambda _a, _b: [])
    assert [w.text for w in words] == ["w0", "w1", "w2", "w3", "w4"]

    edited = SameEpisodeAlignment(runs, [(20000, 25000)], 0.9, 60000, 55000, edited_ranges=((16900, 19200),))
    words, _segs, _ = stitch_episode_transcript(cached, edited, lambda _a, _b: [])
    assert words == []


def test_word_bleeped_in_one_copy_is_read_again():
    base = _make_speech_like_signal(60.0, seed=7)
    bleeped = base.copy()
    lo, hi = int(30.02 * SAMPLE_RATE), int(30.37 * SAMPLE_RATE)
    bleeped[lo:hi] = 0.4 * np.sin(2 * np.pi * 1000.0 * np.arange(hi - lo) / SAMPLE_RATE)
    al = align_same_episode_dai(base, compute_fingerprint(bleeped, file_sha256="r", podcast_key="p", episode_id="e"))
    assert al.coverage_ratio > 0.95
    assert any(lo_ms <= 30200 <= hi_ms for lo_ms, hi_ms in al.edited_ranges)

    cached = [WordDto(start=10.0, end=10.4, text="hello"), WordDto(start=50.0, end=50.4, text="bye")]
    words, _segs, ranges = stitch_episode_transcript(
        cached, al, lambda a, b: [WordDto(start=30.05, end=30.35, text="damn")] if a <= 30000 <= b else []
    )
    assert "damn" in [w.text for w in words]
    assert any(a <= 30050 <= b for a, b in ranges)
    same = align_same_episode_dai(base, compute_fingerprint(base, file_sha256="r", podcast_key="p", episode_id="e"))
    assert same.edited_ranges == ()


def test_chapters_ignore_an_ad_that_moved_and_leave_removed_ads():
    # The ad at 1392-1454 s in the old file plays near the start of the new one, and another ad took its slot.
    runs = _runs((42910, 104310, 1392400, 1453800), (104390, 1406990, 89400, 1392000), (1434720, 2688820, 1454100, 2708200))
    chapters = [DesktopChapterDto(startMs=t, title=n, source="auto") for t, n in ((0, "Start"), (100000, "A"), (1400000, "B"), (1500000, "C"))]
    got = {c.title: c.startMs for c in shift_chapters_for_runs(chapters, runs, 5146749)}
    assert got == {"Start": 0, "A": 114990, "B": 1434720, "C": 1480620}


def _nano_backend(tmp_path, monkeypatch, *, canon_model, detected="es", version=None):
    """Cloud mode (engine picked per language) with stub models. Returns (run, seen, backend, fallbacks)."""
    from types import SimpleNamespace

    import hushpod_worker.pipeline as pipe_mod
    from hushpod_worker.models import PIPELINE_VERSION, DesktopAnalysisBundle, WordIndexBlobDto

    monkeypatch.setenv("HUSHCAST_ASR_ENGINE", "auto")
    base = _make_speech_like_signal(60.0, seed=7)
    cut = int(30.0 * SAMPLE_RATE)
    user_b = np.concatenate([base[:cut], _make_speech_like_signal(4.34, seed=999), base[cut:]])
    bundle = DesktopAnalysisBundle(
        fileSha256="ref", episodeId="e", durationSec=60.0, adSegments=[], whisperModel=canon_model,
        summary="Resumen guardado.", chapters=[DesktopChapterDto(startMs=40000, title="Tema", source="ai")],
        pipelineVersion=PIPELINE_VERSION if version is None else version,
        wordIndexBlob=WordIndexBlobDto(words=[WordDto(start=5.0, end=5.3, text="hola.")], segments=[]),
    )
    (tmp_path / "c.json").write_text(bundle.model_dump_json(), encoding="utf-8")
    (tmp_path / "c.fp").write_bytes(compute_fingerprint(base, file_sha256="ref", podcast_key="p", episode_id="e").to_bytes())
    monkeypatch.setattr(pipe_mod, "decode_audio_16k_mono", lambda _p: (user_b, len(user_b) / SAMPLE_RATE))
    monkeypatch.setattr(pipe_mod, "decode_audio_24k_mid_side", lambda _p: (np.zeros(0, dtype=np.float32), None))
    monkeypatch.setattr(pipe_mod, "assign_speakers", lambda *_a: None)
    monkeypatch.setattr(pipe_mod, "compute_segment_features", lambda _f, segs, duration_sec=0.0: np.zeros((len(segs), 1)))
    monkeypatch.setattr(pipe_mod, "decode_ad_segments", lambda *_a: [])
    monkeypatch.setattr(pipe_mod, "postprocess_ad_segments", lambda ads, **_k: ads)
    monkeypatch.setattr(pipe_mod, "detect_language_from_audio", lambda *_a, **_k: detected)
    backend, aligned, fallbacks = _make_stub_backend(tmp_path)
    seen: list[str] = []

    def _transcribe(_pcm, language, cancel_event=None):
        seen.append(language)
        return [WordDto(start=6.0, end=6.3, text="anuncio.")], []

    backend._nano = SimpleNamespace(model_name="nano@1", is_available=lambda: True, transcribe=_transcribe)
    backend._should_use_parakeet = lambda _lang: False
    backend._should_use_faster_whisper = lambda: True
    backend._get_faster_whisper_pipeline = lambda: SimpleNamespace(model=object())

    def run(language=None, on_progress=lambda *_a: None):
        return backend.analyze_with_canonical_cache(
            audio_path=tmp_path / "x", file_sha256="b", episode_id="e", canonical_bundle_path=tmp_path / "c.json",
            canonical_fp_path=tmp_path / "c.fp", on_progress=on_progress, language=language,
        )[0]

    return run, seen, backend, fallbacks, aligned


def test_nano_fills_new_audio_in_the_spoken_language_without_mms(tmp_path, monkeypatch):
    run, seen, backend, fallbacks, aligned = _nano_backend(tmp_path, monkeypatch, canon_model="nano@1")
    bundle = run(language=None)  # untagged feed, Spanish audio: must not be read as English
    assert backend._last_dai_stats["used"] is True and not fallbacks
    assert seen and set(seen) == {"es"}
    assert aligned == []
    texts = [w.text for w in bundle.wordIndexBlob.words]
    assert texts[0] == "hola." and set(texts[1:]) == {"anuncio."}  # one stub word per re-read range
    assert bundle.whisperModel == "nano@1"
    # The saved summary and chapter name are reused; only the time moves, by the 4.34 s ad.
    assert bundle.summary == "Resumen guardado."
    assert [c.title for c in bundle.chapters] == ["Tema"]
    assert abs(bundle.chapters[0].startMs - 44340) <= 20
    assert [s.text for s in bundle.wordIndexBlob.segments] == texts


def test_nano_never_mixes_engines_versions_or_unknown_languages(tmp_path, monkeypatch):
    for kwargs, reason in (
        ({"canon_model": "parakeet"}, "engine_mismatch"),
        ({"canon_model": "nano@1", "detected": ""}, "unknown_language"),
        ({"canon_model": "nano@1", "version": 1}, "version_mismatch"),
        ({"canon_model": "nano@1", "detected": "uk"}, "unsupported_language"),
    ):
        run, seen, backend, fallbacks, _ = _nano_backend(tmp_path, monkeypatch, **kwargs)
        run()
        assert backend._last_dai_stats["fallbackReason"] == reason
        assert len(fallbacks) == 1 and seen == []


def test_copy_with_many_bleeps_is_processed_in_full(tmp_path, monkeypatch):
    run, seen, backend, fallbacks, _ = _nano_backend(tmp_path, monkeypatch, canon_model="nano@1")
    clean = _make_speech_like_signal(60.0, seed=7)
    tone = 0.4 * np.sin(2 * np.pi * 1000.0 * np.arange(int(0.35 * SAMPLE_RATE)) / SAMPLE_RATE)
    for i in range(12):
        lo = int((3.0 + i * 4.5) * SAMPLE_RATE)
        clean[lo : lo + len(tone)] = tone
    (tmp_path / "c.fp").write_bytes(compute_fingerprint(clean, file_sha256="ref", podcast_key="p", episode_id="e").to_bytes())
    run()
    assert backend._last_dai_stats["fallbackReason"] == "different_version"
    assert len(fallbacks) == 1 and seen == []


def test_joined_result_never_reports_ready_itself(tmp_path, monkeypatch):
    # The caller still has to save the result: an early READY makes the gateway bill an estimate or miss the file.
    from hushpod_worker.models import JobState

    run, _seen, backend, _fallbacks, _aligned = _nano_backend(tmp_path, monkeypatch, canon_model="nano@1")
    states = []
    run(on_progress=lambda state, *_a: states.append(state))
    assert backend._last_dai_stats["used"] is True and states
    assert JobState.READY not in states
