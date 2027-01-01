"""Whole-transcript episode summaries: splitting, trimming, checking and dropping."""
from hushpod_worker import episode_summary as es


def _ask(drafts, bad=()):
    calls = []
    drafts = list(drafts)

    def ask(prompt, max_tokens, temperature):
        calls.append(prompt)
        if "\nSentence: " in prompt:
            sentence = prompt.split("\nSentence: ")[1].split("\n")[0]
            return "no | not in the transcript" if any(b in sentence for b in bad) else "Yes"
        return drafts.pop(0)

    ask.calls = calls
    return ask


CH = [("One", "Alpha text."), ("Two", "Beta text.")]


def test_off_by_default(monkeypatch):
    monkeypatch.delenv("HUSHPOD_SUMMARY_METHOD", raising=False)
    assert not es.full_summary_enabled()


def test_split_rejoins_a_sentence_cited_in_the_middle():
    got = es.split_sentences("They look at cotton [5,6] and how a scam in St. Louis cost lives [11]. They also sold pennies. [13]")
    assert got == ["They look at cotton and how a scam in St. Louis cost lives.", "They also sold pennies."]


def test_split_japanese_uses_japanese_full_stops():
    assert es.split_sentences("研究者の日常に迫ります [1]。苦悩が語られます。[2]") == ["研究者の日常に迫ります。", "苦悩が語られます。"]


def test_only_long_chapters_are_shortened_and_the_limit_holds():
    text = es.build_transcript([("Short", "keep me whole"), ("Long", "word " * 5000)], 4000)
    assert "keep me whole" in text and "[...]" in text and len(text) < 4200


def test_all_supported_sentences_are_returned_in_one_pass():
    ask = _ask(["First thing happened. [1]\nSecond thing followed. [2]"])
    assert es.write_summary(ask, CH) == "First thing happened. Second thing followed."
    assert len(ask.calls) == 3
    assert all(c.startswith("[Chapter 1] One") for c in ask.calls)


def test_a_wrong_sentence_is_rewritten_once():
    ask = _ask(["First thing happened. [1] Wrong claim here. [2]", "First thing happened. [1] Better claim here. [2]"], bad=["Wrong"])
    assert es.write_summary(ask, CH) == "First thing happened. Better claim here."


def test_unsupported_opening_means_no_summary():
    bad = "Wrong opening here. [1] Second thing followed. [2] Third thing too. [2]"
    assert es.write_summary(_ask([bad, bad], bad=["Wrong"]), CH) is None


def test_one_surviving_sentence_is_not_enough():
    bad = "First thing happened. [1] Wrong claim here. [2]"
    assert es.write_summary(_ask([bad, bad], bad=["Wrong"]), CH) is None


def test_no_transcript_means_no_summary():
    assert es.write_summary(_ask([]), [("Empty", "  ")]) is None
