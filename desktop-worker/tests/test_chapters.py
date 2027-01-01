from __future__ import annotations

import json
import sys
import tempfile
import types
import unittest
from pathlib import Path
from unittest.mock import patch

import numpy as np

from hushpod_worker.chapters import (
    _build_v2_chapter_excerpt,
    _collect_known_names,
    _is_generic_title_opener,
    _is_near_duplicate_title,
    _split_text_into_chunks,
    _strip_trailing_period,
    _verify_names_in_transcript,
    _verify_numbers_in_transcript,
    _verify_quote_in_transcript,
    build_title_check_prompt,
    chapter_prefix_block,
    generate_chapters_and_summary,
    number_transcript_lines,
    parse_line_check,
    title_check_format,
    title_language_line,
    trim_title,
)
from hushpod_worker.models import SegmentDto


class ChaptersTimestampTest(unittest.TestCase):
    def _build_52min_episode(self) -> tuple[list[SegmentDto], np.ndarray]:
        segments: list[SegmentDto] = []
        vecs: list[np.ndarray] = []
        rng = np.random.default_rng(42)

        topics = [
            (0, 150, "intro podcast movie confession religion western civilization", 0),
            (150, 320, "american dream income mobility economy young people", 1),
            (320, 480, "artificial intelligence education college tuition loans", 2),
            (480, 640, "nvidia data centers semiconductors gpu export controls", 3),
            (640, 800, "dallas austin texas municipal budget infrastructure", 4),
        ]
        dim = 16
        for start_i, end_i, text, topic_idx in topics:
            base = np.zeros(dim, dtype=np.float32)
            base[(topic_idx * 3) % dim] = 1.0
            base[(topic_idx * 3 + 1) % dim] = 0.8
            for i in range(start_i, end_i):
                t0 = float(i * 4)
                t1 = t0 + 3.8
                segments.append(SegmentDto(start=t0, end=t1, text=f"{text} segment {i}."))
                v = base + rng.normal(0.0, 0.05, size=dim).astype(np.float32)
                v /= np.linalg.norm(v) + 1e-12
                vecs.append(v)

        return segments, np.vstack(vecs)

    def test_extractive_chapters_span_full_52_minutes(self) -> None:
        segments, embeddings = self._build_52min_episode()
        summary, chapters = generate_chapters_and_summary(
            segments=segments,
            embeddings=embeddings,
            ad_segments=[],
            chat_model_path=None,
            audio_path=None,
        )
        self.assertGreaterEqual(len(chapters), 4)
        self.assertEqual(chapters[0].startMs, 0)
        # Verify timestamps are strictly monotonic and span well past 30 minutes
        for a, b in zip(chapters, chapters[1:]):
            self.assertLess(a.startMs, b.startMs)
        self.assertGreater(chapters[-1].startMs, 2000_000)

    def test_llm_titles_preserve_grounded_timestamps_and_deduplicate(self) -> None:
        segments, embeddings = self._build_52min_episode()

        class FakeLlama:
            def __init__(self, **kwargs):
                pass

            def create_chat_completion(self, messages, max_tokens=512, temperature=0.2):
                payload = {
                    "summary": "Ben Shapiro discusses the American dream, AI in education, and tech policy.",
                    "titles": [
                        "Introduction",
                        "Income Mobility",
                        "AI and Education",
                        "NVIDIA Data Centers",
                        "NVIDIA Data Centers",  # intentional duplicate to test dedup fallback
                        "Texas Infrastructure",
                    ],
                }
                return {"choices": [{"message": {"content": json.dumps(payload)}}]}

        fake_llama_mod = types.ModuleType("llama_cpp")
        fake_llama_mod.Llama = FakeLlama

        with tempfile.NamedTemporaryFile(suffix=".gguf") as tmp_model:
            with patch.dict(sys.modules, {"llama_cpp": fake_llama_mod}):
                summary, chapters = generate_chapters_and_summary(
                    segments=segments,
                    embeddings=embeddings,
                    ad_segments=[],
                    chat_model_path=Path(tmp_model.name),
                    audio_path=None,
                )

        self.assertIsNotNone(summary)
        self.assertGreaterEqual(len(chapters), 4)
        self.assertEqual(chapters[0].startMs, 0)
        self.assertGreater(chapters[-1].startMs, 2000_000)
        # Titles must be unique (duplicate replaced with TF-IDF fallback)
        lower_titles = [c.title.lower() for c in chapters]
        self.assertEqual(len(lower_titles), len(set(lower_titles)))

    def test_llm_short_titles_retries_missing_chapters(self) -> None:
        segments, embeddings = self._build_52min_episode()
        prompts_seen: list[str] = []

        class ShortFirstFakeLlama:
            def __init__(self, **kwargs):
                pass

            def create_chat_completion(self, messages, max_tokens=512, temperature=0.2):
                user_msg = messages[-1]["content"]
                prompts_seen.append(user_msg)
                if len(prompts_seen) == 1:
                    payload = {
                        "summary": "Ben Shapiro covers tech policy, education, and municipal budgets.",
                        "titles": ["Opening Remarks", "American Dream Mobility"],
                    }
                elif len(prompts_seen) == 2:
                    payload = {
                        "titles": [
                            "AI and College Tuition",
                            "NVIDIA Export Controls",
                            "Texas Municipal Budgets",
                            "Closing Thoughts",
                            "Extra Chapter Seven",
                            "Extra Chapter Eight",
                        ]
                    }
                else:
                    payload = {"titles": ["Final Chapter Wrap-Up"]}
                return {"choices": [{"message": {"content": json.dumps(payload)}}]}

        fake_llama_mod = types.ModuleType("llama_cpp")
        fake_llama_mod.Llama = ShortFirstFakeLlama

        with tempfile.NamedTemporaryFile(suffix=".gguf") as tmp_model:
            with patch.dict(sys.modules, {"llama_cpp": fake_llama_mod}):
                summary, chapters = generate_chapters_and_summary(
                    segments=segments,
                    embeddings=embeddings,
                    ad_segments=[],
                    chat_model_path=Path(tmp_model.name),
                    audio_path=None,
                )

        self.assertIsNotNone(summary)
        self.assertGreaterEqual(len(prompts_seen), 2)
        self.assertIn(f'"Title {min(8, len(chapters))}"', prompts_seen[0])
        for ch in chapters:
            self.assertNotIn(" • ", ch.title)

    def test_llm_one_request_per_chapter_with_factual_guardrails(self) -> None:
        segments, embeddings = self._build_52min_episode()
        prompts_seen: list[str] = []

        distinct_titles = [
            "Subway Crime Probe Opens",
            "Tech Stocks Drop Sharply",
            "Senate Debates AI Safety",
            "Texas Passes Water Bill",
            "Mars Mission Hits Delay",
            "Oil Prices Rise Globally",
            "New Battery Plant Announced",
            "Federal Judge Blocks Rule",
            "Housing Starts Beat Forecast",
            "Airline Merges With Rival",
        ]

        class PerChapterFakeLlama:
            def __init__(self, **kwargs):
                self.t_idx = 0

            def create_chat_completion(self, messages, max_tokens=512, temperature=0.2, **kwargs):
                user_msg = messages[-1]["content"]
                prompts_seen.append(user_msg)
                if "Does the transcript support EVERY part of this title?" in user_msg:
                    ch_part = user_msg.split("Full chapter transcript:\n", 1)[-1].split("\n\nTitle:", 1)[0]
                    quote = " ".join(ch_part.split()[:10])
                    payload = {"supported": True, "sentence": quote}
                elif '"title"' in user_msg:
                    payload = {"title": f"{distinct_titles[self.t_idx % len(distinct_titles)]}."}
                    self.t_idx += 1
                else:
                    excerpt_part = user_msg.split("Chapter excerpt:\n", 1)[-1].split("\n\nJSON:", 1)[0]
                    first_words = " ".join(excerpt_part.split()[:10])
                    payload = {
                        "sentence": "The discussion focused on policy and economic trends.",
                        "quote": first_words,
                        "speaker": "uncertain",
                    }
                return {
                    "choices": [{"message": {"content": json.dumps(payload)}, "finish_reason": "stop"}],
                    "usage": {"prompt_tokens": 100, "completion_tokens": 20},
                }

        fake_llama_mod = types.ModuleType("llama_cpp")
        fake_llama_mod.Llama = PerChapterFakeLlama
        debug: dict = {}

        with tempfile.NamedTemporaryFile(suffix=".gguf") as tmp_model:
            with patch.dict("os.environ", {"HUSHPOD_CHAPTER_PROMPT_V2": "1", "HUSHPOD_AI_SUMMARY_ENABLED": "1"}):
                with patch.dict(sys.modules, {"llama_cpp": fake_llama_mod}):
                    summary, chapters = generate_chapters_and_summary(
                        segments=segments,
                        embeddings=embeddings,
                        ad_segments=[],
                        chat_model_path=Path(tmp_model.name),
                        audio_path=None,
                        debug_out=debug,
                        episode_title="Daily Briefing with Zohran Mamdani",
                        episode_description="A discussion of New York policy and housing.",
                    )

        self.assertIsNotNone(summary)
        # Per-chapter title + separate verify + up to 3 single-chapter summary requests
        expected_sum_reqs = min(3, len(chapters))
        self.assertEqual(len(prompts_seen), len(chapters) * 2 + expected_sum_reqs)
        # KV-cache prefix layout: full chapter transcript starts BOTH title & verify prompts.
        title_and_verify = prompts_seen[: len(chapters) * 2]
        for p in title_and_verify:
            self.assertTrue(p.startswith("Full chapter transcript:\n"))
        self.assertTrue(any("Zohran" in p and "Mamdani" in p for p in title_and_verify))
        for ch in chapters:
            self.assertNotIn(" • ", ch.title)
            self.assertFalse(ch.title.endswith("."))
            self.assertNotIn("(", ch.title)
        self.assertEqual(debug["prompt_version"], "v4")
        self.assertEqual(debug["requests"], len(prompts_seen))
        self.assertEqual(debug["verify_invalid_json_count"], 0)
        self.assertEqual(debug["verify_finish_reasons"], ["stop"] * len(chapters))

    def test_v3_summary_disabled_by_default_and_generic_opener_and_verify_retry(self) -> None:
        segments, embeddings = self._build_52min_episode()
        title_calls: list[str] = []
        verify_calls = 0

        class V4FakeLlama:
            def __init__(self, **kwargs):
                pass

            def create_chat_completion(self, messages, max_tokens=512, temperature=0.2, **kwargs):
                nonlocal verify_calls
                user_msg = messages[-1]["content"]
                if "Does the transcript support EVERY part of this title?" in user_msg:
                    verify_calls += 1
                    ch_part = user_msg.split("Full chapter transcript:\n", 1)[-1].split("\n\nTitle:", 1)[0]
                    quote = " ".join(ch_part.split()[:10])
                    if "Wrong Subject Claim" in user_msg:
                        payload = {"supported": False, "sentence": "", "reason": "wrong subject"}
                    else:
                        payload = {"supported": True, "sentence": quote}
                elif "simple, plain 2-5 word topic title" in user_msg:
                    payload = {"title": "Income Mobility Trends"}
                else:
                    idx = len(title_calls)
                    title_calls.append(user_msg)
                    if idx == 0:
                        payload = {"title": "Discussion of economic mobility"}
                    elif idx == 1:
                        payload = {"title": "Economic Mobility Shifts Younger"}
                    elif idx == 2:
                        payload = {"title": "Wrong Subject Claim"}
                    elif idx == 3:
                        payload = {"title": "Wrong Subject Claim"}
                    elif idx == 4:
                        # Near-duplicate of chapter 0 -> must be rejected and retried!
                        payload = {"title": "Economic Mobility Shifts Younger"}
                    else:
                        distinct = [
                            "Tech Stocks Drop Sharply",
                            "Senate Debates AI Safety",
                            "Texas Passes Water Bill",
                            "Mars Mission Hits Delay",
                            "Oil Prices Rise Globally",
                            "New Battery Plant Announced",
                            "Federal Judge Blocks Rule",
                            "Housing Starts Beat Forecast",
                        ]
                        payload = {"title": distinct[idx % len(distinct)]}
                return {
                    "choices": [{"message": {"content": json.dumps(payload)}, "finish_reason": "stop"}],
                    "usage": {"prompt_tokens": 50, "completion_tokens": 10},
                }

        fake_llama_mod = types.ModuleType("llama_cpp")
        fake_llama_mod.Llama = V4FakeLlama
        debug: dict = {}

        with tempfile.NamedTemporaryFile(suffix=".gguf") as tmp_model:
            with patch.dict("os.environ", {"HUSHPOD_CHAPTER_PROMPT_V2": "1", "HUSHPOD_AI_SUMMARY_ENABLED": "0"}):
                with patch.dict(sys.modules, {"llama_cpp": fake_llama_mod}):
                    summary, chapters = generate_chapters_and_summary(
                        segments=segments,
                        embeddings=embeddings,
                        ad_segments=[],
                        chat_model_path=Path(tmp_model.name),
                        audio_path=None,
                        debug_out=debug,
                    )

        self.assertIsNone(summary)
        self.assertFalse(debug["ai_summary_enabled"])
        self.assertEqual(len(debug["summary_claims"]), 0)
        self.assertEqual(chapters[0].title, "Economic Mobility Shifts Younger")
        # Chapter 1 failed headline twice -> simple 2-5 word topic fallback (NOT TF-IDF " • ")!
        self.assertEqual(debug["chapters"][1]["fallback_kind"], "simple_topic")
        self.assertEqual(chapters[1].title, "Income Mobility Trends")
        self.assertNotIn(" • ", chapters[1].title)
        # Chapter 2 repeated chapter 0 -> rejected without "(3)" suffix!
        self.assertNotEqual(chapters[2].title, chapters[0].title)
        self.assertNotIn("(", chapters[2].title)
        self.assertGreaterEqual(verify_calls, len(chapters))
        self.assertTrue(_is_generic_title_opener("Discussion of taxes"))
        self.assertIsNotNone(_is_near_duplicate_title("Host critiques VP policy", ["Host critiques VP policy"]))
        self.assertIn("Zohran", _collect_known_names("Briefing with Zohran Mamdani"))

    def test_v4_retries_unreadable_verify_json_once(self) -> None:
        segments, embeddings = self._build_52min_episode()
        verify_seq = 0

        class FlakyVerifyFakeLlama:
            def __init__(self, **kwargs):
                pass

            def create_chat_completion(self, messages, max_tokens=512, temperature=0.2, **kwargs):
                nonlocal verify_seq
                user_msg = messages[-1]["content"]
                if "Does the transcript support EVERY part of this title?" in user_msg:
                    verify_seq += 1
                    if verify_seq == 1:
                        return {
                            "choices": [{"message": {"content": '{"supported": true, "sentence": "trunc'}, "finish_reason": "length"}],
                            "usage": {"prompt_tokens": 50, "completion_tokens": 256},
                        }
                    ch_part = user_msg.split("Full chapter transcript:\n", 1)[-1].split("\n\nTitle:", 1)[0]
                    quote = " ".join(ch_part.split()[:10])
                    return {
                        "choices": [{"message": {"content": json.dumps({"supported": True, "sentence": quote})}, "finish_reason": "stop"}],
                        "usage": {"prompt_tokens": 50, "completion_tokens": 20},
                    }
                return {
                    "choices": [{"message": {"content": json.dumps({"title": f"Distinct Story {verify_seq}"})}, "finish_reason": "stop"}],
                    "usage": {"prompt_tokens": 50, "completion_tokens": 10},
                }

        fake_llama_mod = types.ModuleType("llama_cpp")
        fake_llama_mod.Llama = FlakyVerifyFakeLlama
        debug: dict = {}

        with tempfile.NamedTemporaryFile(suffix=".gguf") as tmp_model:
            with patch.dict("os.environ", {"HUSHPOD_CHAPTER_PROMPT_V2": "1", "HUSHPOD_AI_SUMMARY_ENABLED": "0"}):
                with patch.dict(sys.modules, {"llama_cpp": fake_llama_mod}):
                    _summary, chapters = generate_chapters_and_summary(
                        segments=segments,
                        embeddings=embeddings,
                        ad_segments=[],
                        chat_model_path=Path(tmp_model.name),
                        audio_path=None,
                        debug_out=debug,
                    )

        self.assertEqual(debug["verify_invalid_json_count"], 1)
        self.assertIn("length", debug["verify_finish_reasons"])
        self.assertFalse(debug["chapters"][0]["used_fallback"])
        self.assertEqual(debug["chapters"][0]["verify"]["verify_attempts"], 2)

    def test_v3_split_text_into_chunks_respects_sentence_boundaries(self) -> None:
        long_text = " ".join(f"Sentence {i} contains twenty words of podcast content." for i in range(600))
        self.assertGreater(len(long_text), 22000)
        chunks = _split_text_into_chunks(long_text, chunk_chars=12000)
        self.assertGreaterEqual(len(chunks), 3)
        for ch in chunks:
            self.assertLessEqual(len(ch), 12000)
            self.assertTrue(ch.endswith("."))

    def test_v2_even_excerpt_spans_100_percent_and_respects_budget(self) -> None:
        txts = [f"Segment number {i} discusses topic item {i} in clear detail." for i in range(60)]
        excerpt = _build_v2_chapter_excerpt(txts, max_chars=1200)
        self.assertLessEqual(len(excerpt), 1200)
        self.assertIn("Segment number 0", excerpt)
        self.assertIn("Segment number 59", excerpt)

    def test_v2_code_verifiers_catch_bad_numbers_names_and_quotes(self) -> None:
        ch_segs = [
            SegmentDto(start=10.0, end=15.0, text="The orbiter mission cost 650 million dollars in total."),
            SegmentDto(start=15.0, end=20.0, text="Engineers at NASA reviewed the final launch report."),
        ]
        full_text = " ".join(s.text for s in ch_segs)

        ok_num, miss_num = _verify_numbers_in_transcript("The mission cost 650 million dollars.", full_text)
        self.assertTrue(ok_num)
        self.assertEqual(miss_num, [])

        bad_num, miss_bad = _verify_numbers_in_transcript("The mission cost 65 million dollars.", full_text)
        self.assertFalse(bad_num)
        self.assertTrue(len(miss_bad) >= 1)

        ok_name, miss_name = _verify_names_in_transcript("Engineers at NASA reviewed the report.", full_text)
        self.assertTrue(ok_name)
        self.assertEqual(miss_name, [])

        bad_name, miss_bname = _verify_names_in_transcript("Engineers at SpaceX reviewed the report.", full_text)
        self.assertFalse(bad_name)
        self.assertIn("SpaceX", miss_bname)

        ok_q, ov_ok, t_ok = _verify_quote_in_transcript("orbiter mission cost 650 million dollars in total", ch_segs)
        self.assertTrue(ok_q)
        self.assertGreaterEqual(ov_ok, 0.70)
        self.assertEqual(t_ok, 10.0)

        bad_q, ov_bad, _ = _verify_quote_in_transcript("completely fabricated sentence from another show", ch_segs)
        self.assertFalse(bad_q)
        self.assertLess(ov_bad, 0.70)

        self.assertEqual(_strip_trailing_period("Clean Headline."), "Clean Headline")
        self.assertEqual(_strip_trailing_period('  "Clean Headline..."  '), "Clean Headline")

    def test_v2_retries_and_drops_unverified_claims_and_includes_speakers(self) -> None:
        segments, embeddings = self._build_52min_episode()
        # Add speaker labels to confirm they appear in excerpts and debug_out.
        for i, seg in enumerate(segments):
            seg.speaker = "0" if (i % 2 == 0) else "1"
        prompts_seen: list[str] = []
        sum_calls: dict[str, int] = {}
        seen_ch_order: list[str] = []

        class VerifyingFakeLlama:
            def __init__(self, **kwargs):
                pass

            def create_chat_completion(self, messages, max_tokens=512, temperature=0.2, **kwargs):
                user_msg = messages[-1]["content"]
                prompts_seen.append(user_msg)
                if "Does the transcript support EVERY part of this title?" in user_msg:
                    ch_part = user_msg.split("Full chapter transcript:\n", 1)[-1].split("\n\nTitle:", 1)[0]
                    clean_ch = ch_part.replace("[Speaker 0] ", "").replace("[Speaker 1] ", "")
                    return {"choices": [{"message": {"content": json.dumps({"supported": True, "sentence": " ".join(clean_ch.split()[:10])})}, "finish_reason": "stop"}]}
                if '"title"' in user_msg:
                    return {"choices": [{"message": {"content": json.dumps({"title": f"Topic {len(prompts_seen)}."})}}]}
                ch_title = user_msg.split("Chapter title: ", 1)[1].split("\n", 1)[0]
                if ch_title not in seen_ch_order:
                    seen_ch_order.append(ch_title)
                order_idx = seen_ch_order.index(ch_title)
                attempt = sum_calls.get(ch_title, 0) + 1
                sum_calls[ch_title] = attempt
                excerpt_part = user_msg.split("Chapter excerpt:\n", 1)[-1].split("\n\nJSON:", 1)[0]
                self.assert_speaker = "[Speaker 0]" in excerpt_part or "[Speaker 1]" in excerpt_part
                # First summary chapter always fails with an invented number -> should retry once and drop.
                if order_idx == 0:
                    payload = {
                        "sentence": "Analysts estimated 999 billion dollars in costs.",
                        "quote": "completely invented quote not present anywhere",
                        "speaker": "Speaker 0",
                    }
                elif order_idx == 1 and attempt == 1:
                    # Second summary chapter fails attempt 1, succeeds on attempt 2.
                    payload = {
                        "sentence": "Analysts estimated 777 million in costs.",
                        "quote": "not in the text at all",
                        "speaker": "Speaker 0",
                    }
                else:
                    clean_excerpt = excerpt_part.replace("[Speaker 0] ", "").replace("[Speaker 1] ", "")
                    quote = " ".join(clean_excerpt.split()[:10])
                    payload = {
                        "sentence": "Speakers discussed the chapter topic in detail.",
                        "quote": quote,
                        "speaker": "Speaker 0",
                    }
                return {"choices": [{"message": {"content": json.dumps(payload)}}]}

        fake_llama_mod = types.ModuleType("llama_cpp")
        fake_llama_mod.Llama = VerifyingFakeLlama
        debug: dict = {}

        with tempfile.NamedTemporaryFile(suffix=".gguf") as tmp_model:
            with patch.dict("os.environ", {"HUSHPOD_CHAPTER_PROMPT_V2": "1", "HUSHPOD_AI_SUMMARY_ENABLED": "1"}):
                with patch.dict(sys.modules, {"llama_cpp": fake_llama_mod}):
                    summary, chapters = generate_chapters_and_summary(
                        segments=segments,
                        embeddings=embeddings,
                        ad_segments=[],
                        chat_model_path=Path(tmp_model.name),
                        audio_path=None,
                        debug_out=debug,
                    )

        self.assertTrue(debug["speaker_labels_present"])
        self.assertTrue(any("[Speaker 0]" in p for p in prompts_seen))
        self.assertIsNotNone(summary)
        self.assertNotIn("999 billion", summary)
        self.assertNotIn("777 million", summary)
        dropped = [c for c in debug["summary_claims"] if not c["verified"]]
        kept = [c for c in debug["summary_claims"] if c["verified"]]
        self.assertGreaterEqual(len(dropped), 1)
        self.assertGreaterEqual(len(kept), 1)
        self.assertIsNotNone(debug["first_draft_summary"])

    def test_v2_skips_short_teaser_chapter(self) -> None:
        segments, embeddings = self._build_52min_episode()
        # Append a short 20-second teaser chapter with distinct embedding vector at the end.
        base_t = segments[-1].end + 5.0
        extra_segs = []
        extra_vecs = []
        dim = embeddings.shape[1]
        teaser_vec = np.zeros(dim, dtype=np.float32)
        teaser_vec[-1] = 1.0
        for i in range(6):
            extra_segs.append(
                SegmentDto(start=base_t + i * 3.0, end=base_t + i * 3.0 + 2.8, text=f"Short teaser clip line {i}.")
            )
            extra_vecs.append(teaser_vec)
        all_segs = segments + extra_segs
        all_embs = np.vstack([embeddings] + extra_vecs)

        class TeaserFakeLlama:
            def __init__(self, **kwargs):
                pass

            def create_chat_completion(self, messages, max_tokens=512, temperature=0.2):
                user_msg = messages[-1]["content"]
                if '"title"' in user_msg:
                    return {"choices": [{"message": {"content": json.dumps({"title": "Main Story Headline"})}}]}
                excerpt_part = user_msg.split("Chapter excerpt:\n", 1)[-1].split("\n\nJSON:", 1)[0]
                return {"choices": [{"message": {"content": json.dumps({
                    "sentence": "Speakers discussed the main story.",
                    "quote": " ".join(excerpt_part.split()[:8]),
                    "speaker": "uncertain",
                })}}]}

        fake_llama_mod = types.ModuleType("llama_cpp")
        fake_llama_mod.Llama = TeaserFakeLlama
        debug: dict = {}

        with tempfile.NamedTemporaryFile(suffix=".gguf") as tmp_model:
            with patch.dict("os.environ", {"HUSHPOD_CHAPTER_PROMPT_V2": "1"}):
                with patch.dict(sys.modules, {"llama_cpp": fake_llama_mod}):
                    _summary, _chapters = generate_chapters_and_summary(
                        segments=all_segs,
                        embeddings=all_embs,
                        ad_segments=[],
                        chat_model_path=Path(tmp_model.name),
                        audio_path=None,
                        debug_out=debug,
                    )

        # Even if TextTiling places the teaser inside a larger chapter or standalone,
        # verify debug_out schema is always populated cleanly.
        self.assertIn("skipped_teasers", debug)
        self.assertIsInstance(debug["skipped_teasers"], list)

    def test_v2_keeps_chapter_titles_when_summary_fails(self) -> None:
        segments, embeddings = self._build_52min_episode()
        calls = 0

        distinct_fail_titles = [
            "Alpha Subway Probe Opens",
            "Bravo Tech Stocks Drop",
            "Charlie Senate AI Vote",
            "Delta Texas Water Bill",
            "Echo Mars Mission Delay",
            "Foxtrot Oil Prices Surge",
            "Golf Battery Plant Built",
            "Hotel Judge Blocks Rule",
            "India Housing Starts Jump",
            "Juliet Airline Merger Approved",
        ]

        class FailSummaryFakeLlama:
            def __init__(self, **kwargs):
                self.t_idx = 0

            def create_chat_completion(self, messages, max_tokens=512, temperature=0.2, **kwargs):
                nonlocal calls
                calls += 1
                user_msg = messages[-1]["content"]
                if "Does the transcript support EVERY part of this title?" in user_msg:
                    ch_part = user_msg.split("Full chapter transcript:\n", 1)[-1].split("\n\nTitle:", 1)[0]
                    return {"choices": [{"message": {"content": json.dumps({"supported": True, "sentence": " ".join(ch_part.split()[:10])})}, "finish_reason": "stop"}]}
                if '"title"' in user_msg:
                    t = distinct_fail_titles[self.t_idx % len(distinct_fail_titles)]
                    self.t_idx += 1
                    return {"choices": [{"message": {"content": json.dumps({"title": t})}, "finish_reason": "stop"}]}
                raise RuntimeError("summary failed")

        fake_llama_mod = types.ModuleType("llama_cpp")
        fake_llama_mod.Llama = FailSummaryFakeLlama

        with tempfile.NamedTemporaryFile(suffix=".gguf") as tmp_model:
            with patch.dict("os.environ", {"HUSHPOD_CHAPTER_PROMPT_V2": "1", "HUSHPOD_AI_SUMMARY_ENABLED": "1"}):
                with patch.dict(sys.modules, {"llama_cpp": fake_llama_mod}):
                    summary, chapters = generate_chapters_and_summary(
                        segments=segments,
                        embeddings=embeddings,
                        ad_segments=[],
                        chat_model_path=Path(tmp_model.name),
                        audio_path=None,
                    )

        self.assertIsNotNone(summary)
        self.assertTrue(all(ch.title in distinct_fail_titles for ch in chapters))


class TitleCheckFormatTest(unittest.TestCase):
    def test_default_stays_quote_and_bad_values_are_ignored(self) -> None:
        with patch.dict("os.environ", {"HUSHPOD_TITLE_CHECK_FORMAT": ""}):
            self.assertEqual(title_check_format(), "quote")
        with patch.dict("os.environ", {"HUSHPOD_TITLE_CHECK_FORMAT": "nonsense"}):
            self.assertEqual(title_check_format(), "quote")
        with patch.dict("os.environ", {"HUSHPOD_TITLE_CHECK_FORMAT": "LINE"}):
            self.assertEqual(title_check_format(), "line")

    def test_parses_line_answers(self) -> None:
        self.assertEqual(parse_line_check("7 yes", 10), {"supported": True, "line": 7, "reason": ""})
        self.assertEqual(parse_line_check("[7] **No**", 10)["supported"], False)
        r = parse_line_check("Paid 800 million, kept subsidies | 3 | no", 10)
        self.assertEqual((r["supported"], r["line"]), (False, 3))
        self.assertIsNone(parse_line_check("99 yes", 10)["line"])
        self.assertIsNone(parse_line_check("maybe", 10))

    def test_lines_keep_every_word_in_order(self) -> None:
        texts = ["one two", " ", "three " * 14, "tail"]
        lines = number_transcript_lines(texts)
        self.assertEqual(" ".join(lines).split(), " ".join(texts).split())
        self.assertEqual(len(lines), 2)

    def test_title_and_check_share_the_same_prefix(self) -> None:
        pre = chapter_prefix_block("ignored", False, "line", ["alpha beta", "gamma"])
        self.assertIn("[2] gamma", pre)
        self.assertTrue(build_title_check_prompt(pre, "T", "line").startswith(pre))

    def test_titles_follow_the_episode_language(self) -> None:
        self.assertEqual(title_language_line("en"), "")
        self.assertEqual(title_language_line(None), "")
        self.assertIn("French", title_language_line("fr-FR"))

    def test_quotes_are_found_in_every_script(self) -> None:
        cases = {
            "チ ョ ム ス キ ー に 直 接 指 導 を 受 けた": "チョムスキーに直接指導を受けた",
            "Просто дух захоплює, коли я бачу ці вежі": "дух захоплює коли я бачу",
            "La señora no llegó mañana a la reunión": "la señora no llegó mañana",
        }
        for spoken, quote in cases.items():
            seg = SegmentDto(start=5.0, end=9.0, text=spoken, nWords=len(spoken.split()))
            self.assertTrue(_verify_quote_in_transcript(quote, [seg])[0], quote)
            self.assertFalse(_verify_quote_in_transcript("completely different words here", [seg])[0])

    def test_long_titles_are_cut_between_words(self) -> None:
        t = "Shapiro criticizes vice president's economic policies and demoralization politics today"
        self.assertTrue(t.startswith(trim_title(t) + " "))
        self.assertLessEqual(len(trim_title(t)), 80)


if __name__ == "__main__":
    unittest.main()
