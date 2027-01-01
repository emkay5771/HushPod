from hushpod_worker.asr_nano import _group_words_to_segments
from hushpod_worker.forced_align import ForcedAligner
from hushpod_worker.models import WordDto
from hushpod_worker.text_join import count_words, join_words


def _words(*texts):
    return [WordDto(start=i * 0.2, end=i * 0.2 + 0.1, text=t) for i, t in enumerate(texts)]


def test_japanese_has_no_spaces_but_other_scripts_keep_them():
    assert join_words(["チ", "ョ", "ム", "スキー", "と", "。"]) == "チョムスキーと。"
    assert join_words(["今日", "は", "Open", "AI", "の", "話"]) == "今日は Open AI の話"
    assert join_words([" the", "cat ", "", "sat."]) == "the cat sat."
    assert join_words(["안녕하세요", "여러분"]) == "안녕하세요 여러분"


def test_word_count_does_not_depend_on_spaces():
    assert count_words("the cat sat on 3 mats") == 6
    assert count_words("チョムスキーとアポを取る") == 6
    assert count_words("今日は OpenAI の話。") == 4
    assert count_words("") == 0


def test_japanese_segments_end_at_japanese_full_stops_and_keep_the_word_total():
    words = _words("大", "変", "です", "。", "次", "へ")
    segs = _group_words_to_segments(words)
    assert [s.text for s in segs] == ["大変です。", "次へ"]
    assert sum(s.nWords for s in segs) == len(words)


def test_forced_align_can_be_switched_off(monkeypatch):
    aligner = ForcedAligner()
    aligner._available = True
    assert aligner.is_available()
    monkeypatch.setenv("HUSHCAST_FORCED_ALIGN", "0")
    assert not aligner.is_available()
    assert aligner._ensure_loaded() is False


def test_titles_with_speaker_labels_are_rejected():
    from hushpod_worker.chapters import _is_generic_title_opener as bad

    assert bad("[Speaker 0] критикує фінал")
    assert bad("返信する理由をSpeaker 1が語る")
    assert bad("Why speaker 2 left the show")
    assert not bad("House Speaker Johnson delays the vote")
    assert not bad("New loudspeaker laws in Texas")


def test_title_copied_as_its_own_quote_is_noticed():
    from hushpod_worker.chapters import _quote_copies_title as copies

    title = "Спикер обсуждает причины ожирения и риски диет"
    assert copies(title, title)
    assert not copies("Вот поэтому люди и переедают вечером, это доказано", title)
    assert not copies("", title)


def test_speaker_loader_never_loads_nvblas():
    import inspect

    from hushpod_worker import diarizer

    assert 'startswith("libnvblas")' in inspect.getsource(diarizer.SpeakerEmbedder._ensure_loaded)


def test_a_pause_ends_a_japanese_segment_but_not_an_english_one():
    def spoken(texts):
        words = _words(*texts)
        for w in words[7:]:
            w.start += 0.5
            w.end += 0.5
        return _group_words_to_segments(words)

    assert [s.text for s in spoken("これはペンですかはいそう")] == ["これはペンです", "かはいそう"]
    assert len(spoken("one two three four five six seven eight nine".split())) == 1
