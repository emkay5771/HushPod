from __future__ import annotations

import contextlib
import logging
import tempfile
import unittest
from pathlib import Path
from unittest.mock import MagicMock, patch

import numpy as np

from hushpod_worker.asr_nano import (
    NANO_LANGUAGES,
    NANO_MODEL_ID,
    NANO_MODEL_REVISION,
    NanoTranscriber,
    detect_language_from_audio,
    select_asr_engine_for_language,
)
from hushpod_worker.models import AdSegmentDto, DesktopAnalysisBundle, SegmentDto, WordDto, WordIndexBlobDto
from hushpod_worker.pipeline import LocalMlBackend


class AsrNanoRoutingTest(unittest.TestCase):
    def test_unknown_language_never_assumes_english(self) -> None:
        primary, fallback, chosen = select_asr_engine_for_language(None, None)
        self.assertEqual(primary, "detect")
        self.assertEqual(fallback, "whisper")
        self.assertEqual(chosen, "")

        primary2, _, chosen2 = select_asr_engine_for_language("auto", "")
        self.assertEqual(primary2, "detect")
        self.assertEqual(chosen2, "")

    def test_all_14_nano_languages_route_correctly(self) -> None:
        self.assertEqual(len(NANO_LANGUAGES), 14)
        for lang in NANO_LANGUAGES:
            primary, fallback, chosen = select_asr_engine_for_language(lang)
            self.assertEqual(primary, "nano")
            self.assertEqual(chosen, lang)
            expected_fb = "whisper"
            self.assertEqual(fallback, expected_fb)

    def test_parakeet_only_language_routes_to_parakeet(self) -> None:
        primary, fallback, chosen = select_asr_engine_for_language("ru")
        self.assertEqual(primary, "parakeet")
        self.assertEqual(fallback, "whisper")
        self.assertEqual(chosen, "ru")

    def test_language_mismatch_logs_both_and_chosen(self) -> None:
        with self.assertLogs("hushpod_worker.asr_nano", level=logging.WARNING) as cm:
            primary, fallback, chosen = select_asr_engine_for_language("en-US", "fr-FR")
        self.assertEqual(primary, "nano")
        self.assertEqual(fallback, "whisper")
        self.assertEqual(chosen, "fr")
        joined = " ".join(cm.output)
        self.assertIn("feed='en'", joined)
        self.assertIn("detected='fr'", joined)
        self.assertIn("used='fr'", joined)

    def test_detect_language_helper_with_mock_whisper(self) -> None:
        fake_wm = MagicMock()
        fake_wm.detect_language.return_value = ("de", 0.97, {})
        pcm = np.zeros(32000, dtype=np.float32)
        self.assertEqual(detect_language_from_audio(pcm, faster_whisper_model=fake_wm), "de")

    def test_nano_transcriber_model_name_is_pinned(self) -> None:
        tr = NanoTranscriber()
        self.assertEqual(tr.model_name, f"{NANO_MODEL_ID}@{NANO_MODEL_REVISION[:8]}")

    def test_nano_transcriber_requires_known_supported_language(self) -> None:
        tr = NanoTranscriber()
        pcm = np.zeros(16000, dtype=np.float32)
        with self.assertRaises(ValueError):
            tr.transcribe(pcm, language="")
        with self.assertRaises(ValueError):
            tr.transcribe(pcm, language="ru")

    def test_engine_guard_accepts_same_engine_and_rejects_mismatch(self) -> None:
        with tempfile.TemporaryDirectory() as tmpdir:
            pipe = LocalMlBackend(models_dir=Path(tmpdir))
            nano_name = pipe._nano.model_name
            pk_name = pipe._parakeet.model_name

            def _make_bundle(model_name: str) -> DesktopAnalysisBundle:
                return DesktopAnalysisBundle(
                    fileSha256="abc",
                    episodeId="ep1",
                    durationSec=10.0,
                    wordIndexBlob=WordIndexBlobDto(
                        words=[WordDto(start=0.0, end=0.5, text="hello")],
                        segments=[SegmentDto(start=0.0, end=0.5, text="hello", nWords=1)],
                    ),
                    adSegments=[AdSegmentDto(startMs=0, endMs=0, confidence=0.0, isHighConfidence=False, label="none")],
                    whisperModel=model_name,
                )

            with patch.object(pipe, "_should_use_nano", return_value=True):
                self.assertEqual(pipe._active_asr_model_name("en"), nano_name)
                # Same Nano engine -> matches
                self.assertEqual(_make_bundle(nano_name).whisperModel, pipe._active_asr_model_name("en"))
                # Parakeet bundle vs Nano active -> mismatch
                self.assertNotEqual(_make_bundle(pk_name).whisperModel, pipe._active_asr_model_name("en"))

            with patch.object(pipe, "_should_use_nano", return_value=False), patch.object(
                pipe, "_should_use_parakeet", return_value=True
            ):
                self.assertEqual(pipe._active_asr_model_name("en"), pk_name)
                # Same Parakeet engine -> matches
                self.assertEqual(_make_bundle(pk_name).whisperModel, pipe._active_asr_model_name("en"))
                # Nano bundle vs Parakeet active -> mismatch
                self.assertNotEqual(_make_bundle(nano_name).whisperModel, pipe._active_asr_model_name("en"))


class PipelineEngineRoutingTest(unittest.TestCase):
    """Runs analyze_with_embeddings with fake engines to prove which one is really used and recorded."""

    def _run(self, *, language, detected, nano_fails=False, parakeet_fails=False, engine="auto"):
        words = [WordDto(start=i * 1.0, end=i * 1.0 + 0.5, text=f" w{i}") for i in range(6)]
        segs = [SegmentDto(start=0.0, end=5.5, text="w0 w1 w2 w3 w4 w5", nWords=6)]
        calls: list[tuple[str, object]] = []

        def _engine(name, fails=False):
            def _f(*args, **kwargs):
                calls.append((name, kwargs.get("language", kwargs.get("lang", "n/a"))))
                if fails:
                    raise RuntimeError(f"{name} failed")
                return [w.model_copy() for w in words], [s.model_copy() for s in segs]
            return _f

        with tempfile.TemporaryDirectory() as tmp:
            be = LocalMlBackend(models_dir=Path(tmp))
            for f in ("w.bin", "q.gguf", "a.onnx"):
                (Path(tmp) / f).write_bytes(b"x")
            be.qwen_model, be.ad_tagger_onnx = Path(tmp) / "q.gguf", Path(tmp) / "a.onnx"
            fw = MagicMock()
            fw.model.detect_language.return_value = (detected or "en", 0.95 if detected else 0.2, [])
            sess = MagicMock()
            sess.run.return_value = [np.zeros((1, 1, 1), dtype=np.float32)]
            aligner = MagicMock()
            aligner.is_available.return_value = True
            aligner.align_words.return_value = 0
            be._forced_aligner = aligner
            m = "hushpod_worker.pipeline."
            patches = [
                patch.dict("os.environ", {"HUSHCAST_ASR_ENGINE": engine}),
                patch.object(be, "_resolve_whisper_model", return_value=Path(tmp) / "w.bin"),
                patch.object(be, "ml_imports_ready", return_value=True),
                patch.object(be, "_should_use_faster_whisper", return_value=True),
                patch.object(be, "_get_faster_whisper_pipeline", return_value=fw),
                patch.object(be._nano, "is_available", return_value=True),
                patch.object(be._parakeet, "is_available", return_value=True),
                patch.object(be._nano, "transcribe", side_effect=_engine("nano", nano_fails)),
                patch.object(be._parakeet, "transcribe", side_effect=_engine("parakeet", parakeet_fails)),
                patch.object(be, "_get_speaker_embedder", return_value=None),
                patch.object(be, "_embed_segments", return_value=np.zeros((1, 4), dtype=np.float32)),
                patch.object(be, "_get_ort_session", return_value=sess),
                patch.object(be, "chat_model_path", return_value=None),
                patch(m + "_transcribe_faster_whisper", side_effect=_engine("whisper")),
                patch(m + "decode_audio_16k_mono", return_value=(np.zeros(16000 * 6, dtype=np.float32), 6.0)),
                patch(m + "decode_audio_24k_mid_side", return_value=(np.zeros(0), np.zeros(0))),
                patch(m + "assign_speakers", return_value=1),
                patch(m + "compute_segment_features", return_value=np.zeros((1, 4), dtype=np.float32)),
                patch(m + "decode_ad_segments", return_value=[]),
                patch(m + "postprocess_ad_segments", return_value=[]),
                patch(m + "generate_chapters_and_summary", return_value=(None, [])),
            ]
            with contextlib.ExitStack() as stack:
                for p in patches:
                    stack.enter_context(p)
                bundle, _ = be.analyze_with_embeddings(
                    audio_path=Path(tmp) / "x.mp3", file_sha256="s", episode_id="e",
                    feed_transcript_raw=None, feed_transcript_mime="",
                    on_progress=lambda *a: None, language=language,
                )
            return bundle, calls, aligner, be

    def test_nano_runs_is_recorded_and_keeps_its_own_timings(self) -> None:
        bundle, calls, aligner, be = self._run(language="en-us", detected="en")
        self.assertEqual(calls, [("nano", "en")])
        self.assertEqual(bundle.whisperModel, be._nano.model_name)
        aligner.align_words.assert_not_called()

    def test_unknown_language_uses_detection(self) -> None:
        _, calls, _, _ = self._run(language=None, detected="de")
        self.assertEqual(calls, [("nano", "de")])

    def test_failed_detection_never_becomes_english(self) -> None:
        bundle, calls, _, _ = self._run(language=None, detected=None)
        self.assertEqual(calls, [("whisper", None)])
        self.assertIn("faster-whisper", bundle.whisperModel)

    def test_wrong_feed_tag_is_logged_and_overridden(self) -> None:
        with self.assertLogs("hushpod_worker.asr_nano", level=logging.WARNING) as cm:
            _, calls, _, _ = self._run(language="en", detected="fr")
        self.assertEqual(calls, [("nano", "fr")])
        self.assertIn("feed='en'", " ".join(cm.output))

    def test_unsure_detection_does_not_override_the_feed_tag(self) -> None:
        fw = MagicMock()
        fw.detect_language.return_value = ("ru", 0.65, [])
        pcm = np.zeros(16000 * 20, dtype=np.float32)
        self.assertEqual(detect_language_from_audio(pcm, fw, feed_language="uk"), "")
        self.assertEqual(detect_language_from_audio(pcm, fw), "ru")
        fw.detect_language.return_value = ("fr", 0.95, [])
        self.assertEqual(detect_language_from_audio(pcm, fw, feed_language="en"), "fr")

    def test_nano_failure_falls_back_to_whisper_with_the_language_set(self) -> None:
        for lang in ("de", "fr"):
            bundle, calls, _, _ = self._run(language=lang, detected=lang, nano_fails=True)
            self.assertEqual(calls, [("nano", lang), ("whisper", lang)])
            self.assertIn("faster-whisper", bundle.whisperModel)

    def test_nano_failure_in_japanese_falls_back_to_whisper(self) -> None:
        bundle, calls, _, _ = self._run(language="ja", detected="ja", nano_fails=True)
        self.assertEqual(calls, [("nano", "ja"), ("whisper", "ja")])
        self.assertIn("faster-whisper", bundle.whisperModel)

    def test_parakeet_only_language_then_whisper(self) -> None:
        bundle, calls, _, be = self._run(language="ru", detected="ru")
        self.assertEqual([c[0] for c in calls], ["parakeet"])
        self.assertEqual(bundle.whisperModel, be._parakeet.model_name)

    def test_single_engine_mode_does_not_run_detection(self) -> None:
        _, calls, _, be = self._run(language=None, detected="fr", engine="parakeet")
        self.assertEqual([c[0] for c in calls], ["parakeet"])


if __name__ == "__main__":
    unittest.main()
