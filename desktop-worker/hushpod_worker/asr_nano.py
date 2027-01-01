from __future__ import annotations

import logging
import os
import threading
from typing import Any, Callable, Optional

import numpy as np

from .models import SegmentDto, WordDto
from .text_join import is_unspaced, join_words

logger = logging.getLogger("hushpod_worker.asr_nano")

NANO_MODEL_ID = "CohereLabs/cohere-transcribe-2.0-nano"
NANO_MODEL_REVISION = "d99838e261282b5198596c33d7a106ca66230ff0"
NANO_TRANSFORMERS_VERSION = "5.27.1"

# 14 languages supported by Cohere Transcribe 2 Nano (Apache 2.0)
NANO_LANGUAGES: frozenset[str] = frozenset({
    "ar", "de", "el", "en", "es", "fr", "it", "ja", "ko", "nl", "pl", "pt", "vi", "zh",
})
# If Nano fails, Whisper takes over for all 14: it can be told the language. Parakeet cannot, and it
# turned a French episode into broken English in testing.


def normalize_lang_code(lang: Optional[str]) -> str:
    raw = (lang or "").strip().lower()
    if not raw or raw in ("auto", "unknown", "und"):
        return ""
    return raw.split("-", 1)[0].split("_", 1)[0].strip()


def select_asr_engine_for_language(
    feed_language: Optional[str],
    detected_language: Optional[str] = None,
) -> tuple[str, str, str]:
    """Selects (primary_engine, fallback_engine, chosen_lang) for an episode.

    Never silently assumes English when both feed_language and detected_language are unknown.
    Logs when the feed's language tag disagrees with the detected language, recording both
    and which one was used.
    """
    feed_norm = normalize_lang_code(feed_language)
    det_norm = normalize_lang_code(detected_language)

    if not feed_norm and not det_norm:
        return "detect", "whisper", ""

    if feed_norm and det_norm and feed_norm != det_norm:
        chosen = det_norm
        logger.warning(
            "Language tag mismatch: feed=%r detected=%r used=%r",
            feed_norm,
            det_norm,
            chosen,
        )
    else:
        chosen = feed_norm or det_norm

    if chosen in NANO_LANGUAGES:
        return "nano", "whisper", chosen
    return "parakeet", "whisper", chosen


def detect_language_from_audio(
    pcm_16k: np.ndarray,
    faster_whisper_model: Optional[Any] = None,
    window_sec: float = 30.0,
    min_confidence: float = 0.6,
    feed_language: Optional[str] = None,
    override_confidence: float = 0.8,
) -> str:
    """Detects the spoken language from up to three 30 s windows spread over 16 kHz mono PCM.

    Three windows keep intro music or one foreign-language clip from deciding alone. Returns a
    normalized ISO code (e.g. 'en', 'fr', 'ja'), or '' if unavailable or not confident enough.
    Disagreeing with the feed's own tag needs `override_confidence`, because close pairs such as
    Ukrainian and Russian are easily confused.
    """
    if pcm_16k is None or len(pcm_16k) < 16000 or faster_whisper_model is None:
        return ""
    if not hasattr(faster_whisper_model, "detect_language"):
        return ""
    n = int(window_sec * 16000)
    total = len(pcm_16k)
    if total <= n * 3:
        starts = [0]
    else:
        starts = [int(total * f) for f in (0.15, 0.5, 0.8)]
    votes: dict[str, float] = {}
    try:
        for s0 in starts:
            sample = np.asarray(pcm_16k[s0 : s0 + n], dtype=np.float32)
            lang, prob, _all_probs = faster_whisper_model.detect_language(sample)
            norm = normalize_lang_code(lang)
            if norm:
                votes[norm] = votes.get(norm, 0.0) + float(prob)
    except Exception:
        logger.warning("Audio language detection failed", exc_info=True)
        return ""
    if not votes:
        return ""
    best = max(votes, key=lambda k: votes[k])
    confidence = votes[best] / len(starts)
    logger.info("Detected language from audio: %s (confidence=%.3f, windows=%d)", best, confidence, len(starts))
    feed_norm = normalize_lang_code(feed_language)
    if feed_norm and best != feed_norm and confidence < override_confidence:
        logger.warning(
            "Language tag kept: feed=%r detected=%r at only %.3f confidence", feed_norm, best, confidence
        )
        return ""
    return best if confidence >= min_confidence else ""


def _group_words_to_segments(words: list[WordDto]) -> list[SegmentDto]:
    """Groups word-timed outputs into natural sentence segments."""
    if not words:
        return []
    segs: list[SegmentDto] = []
    cur: list[WordDto] = []
    for i, w in enumerate(words):
        cur.append(w)
        txt = w.text.strip()
        # Nano writes Japanese and Chinese without full stops, so a short pause ends the sentence there.
        pause = i + 1 < len(words) and len(cur) >= 6 and words[i + 1].start - w.end >= 0.3 and is_unspaced(txt)
        if txt.endswith((".", "!", "?", "。", "！", "？")) or pause or len(cur) >= 35:
            joined = join_words(x.text for x in cur)
            if joined:
                segs.append(
                    SegmentDto(
                        start=round(cur[0].start, 3),
                        end=round(cur[-1].end, 3),
                        text=joined,
                        nWords=len(cur),
                        speaker=None,
                    )
                )
            cur = []
    if cur:
        joined = join_words(x.text for x in cur)
        if joined:
            segs.append(
                SegmentDto(
                    start=round(cur[0].start, 3),
                    end=round(cur[-1].end, 3),
                    text=joined,
                    nWords=len(cur),
                    speaker=None,
                )
            )
    return segs


class NanoTranscriber:
    """Lazy-loading wrapper around CohereLabs/cohere-transcribe-2.0-nano (Apache 2.0)."""

    def __init__(
        self,
        model_id: Optional[str] = None,
        revision: Optional[str] = None,
        models_dir: Optional[str] = None,
        device: Optional[str] = None,
    ) -> None:
        self._model_id = (model_id or os.environ.get("HUSHPOD_NANO_MODEL") or NANO_MODEL_ID).strip()
        self._revision = (revision or os.environ.get("HUSHPOD_NANO_REVISION") or NANO_MODEL_REVISION).strip()
        self._models_dir = models_dir
        self._device = device
        self._lock = threading.Lock()
        self._processor: Any = None
        self._model: Any = None

    @property
    def model_name(self) -> str:
        rev_short = self._revision[:8] if self._revision else "main"
        return f"{self._model_id}@{rev_short}"

    def is_available(self) -> bool:
        try:
            import torch  # noqa: F401
            from transformers import AutoModelForSpeechSeq2Seq, AutoProcessor  # noqa: F401

            return True
        except ImportError:
            return False

    def _ensure_loaded(self) -> tuple[Any, Any]:
        if self._model is not None and self._processor is not None:
            return self._processor, self._model
        with self._lock:
            if self._model is not None and self._processor is not None:
                return self._processor, self._model
            import torch
            from transformers import AutoModelForSpeechSeq2Seq, AutoProcessor

            dev = self._device or ("cuda" if torch.cuda.is_available() else "cpu")
            dtype = torch.bfloat16 if dev.startswith("cuda") else torch.float32
            cache_dir = os.path.join(self._models_dir, "hf") if self._models_dir else None

            kwargs: dict[str, Any] = {"revision": self._revision}
            if cache_dir:
                kwargs["cache_dir"] = cache_dir

            logger.info("Loading Nano ASR %s (device=%s, dtype=%s)", self.model_name, dev, dtype)
            processor = AutoProcessor.from_pretrained(self._model_id, **kwargs)
            model = (
                AutoModelForSpeechSeq2Seq.from_pretrained(self._model_id, dtype=dtype, **kwargs)
                .to(dev)
                .eval()
            )
            self._processor = processor
            self._model = model
            return processor, model

    def transcribe(
        self,
        pcm_16k: np.ndarray,
        language: str,
        cancel_event: Optional[threading.Event] = None,
        batch_size: int = 8,
        on_chunk: Optional[Callable[[float], None]] = None,
    ) -> tuple[list[WordDto], list[SegmentDto]]:
        norm_lang = normalize_lang_code(language)
        if not norm_lang:
            raise ValueError("NanoTranscriber requires a known ISO language code (cannot be empty)")
        if norm_lang not in NANO_LANGUAGES:
            raise ValueError(f"Language {norm_lang!r} is not supported by {self._model_id}")

        audio = np.asarray(pcm_16k, dtype=np.float32)
        if audio.ndim > 1:
            audio = np.mean(audio, axis=-1)
        if len(audio) == 0:
            return [], []

        import torch

        processor, model = self._ensure_loaded()
        inp = processor.apply_transcription_request(audio, language=norm_lang)
        n_chunks = int(inp["input_features"].shape[0])
        lengths = inp["attention_mask"].sum(-1).tolist()
        hop = 0.01
        offsets: list[float] = []
        cum = 0.0
        for length in lengths:
            offsets.append(cum * hop)
            cum += float(length)

        dev = next(model.parameters()).device
        model_dtype = next(model.parameters()).dtype

        words: list[WordDto] = []
        for i in range(0, n_chunks, max(1, batch_size)):
            if cancel_event is not None and cancel_event.is_set():
                raise InterruptedError("Cancelled during Nano transcription")
            batch = {
                k: (
                    v[i : i + batch_size].to(dev, dtype=model_dtype)
                    if v.is_floating_point()
                    else v[i : i + batch_size].to(dev)
                )
                for k, v in inp.items()
                if torch.is_tensor(v) and v.shape[:1] == (n_chunks,)
            }
            with torch.inference_mode():
                out = model.generate(**batch, return_alignment_logits=True)
            seqs = processor.decode(out.sequences, skip_special_tokens=True)
            ts = processor.align_word_timestamps(
                seqs,
                out.alignment_logits,
                batch["attention_mask"],
                language=norm_lang,
            )
            for j, rec in enumerate(ts):
                offset_s = offsets[i + j]
                for chunk in rec.get("chunks") or []:
                    text = str(chunk.get("text") or "").strip()
                    if not text:
                        continue
                    t0, t1 = chunk["timestamp"]
                    start_s = round(max(0.0, float(t0) + offset_s), 3)
                    end_s = round(max(start_s, float(t1) + offset_s), 3)
                    words.append(WordDto(start=start_s, end=end_s, text=text))
            if on_chunk is not None:
                on_chunk(min(1.0, float(i + batch_size) / max(1, n_chunks)))

        words.sort(key=lambda w: (w.start, w.end))
        segments = _group_words_to_segments(words)
        return words, segments
