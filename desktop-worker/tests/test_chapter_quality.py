import numpy as np

from hushpod_worker import chapters as ch
from hushpod_worker.models import SegmentDto


def _seg(i, text, speaker=None):
    return SegmentDto(start=i * 5.0, end=i * 5.0 + 4.8, text=text, speaker=speaker)


def test_a_two_part_quote_needs_every_part_in_the_transcript():
    segs = [_seg(0, "Inside the house they find books about serial killers."), _seg(9, "They seize firearms from the car, two of them illegal.")]
    assert ch._verify_quote_in_transcript("they find books about serial killers... They seize firearms from the car", segs)[0]
    assert not ch._verify_quote_in_transcript("they find books about serial killers... he confessed to the whole thing", segs)[0]


def test_titles_see_speaker_turns_without_numbers():
    segs = [_seg(0, "Hi.", 1), _seg(1, "Hello.", 2), _seg(2, "Yes.", 2)]
    assert ch._format_v2_segment_texts(segs, turn_marks_only=True) == ["- Hi.", "- Hello.", "Yes."]
    assert ch._format_v2_segment_texts(segs)[1] == "[Speaker 2] Hello."


def test_no_chapter_swallows_a_quarter_of_the_episode():
    rng = np.random.default_rng(1)
    segs = [_seg(i, f"talk about subject number {i} here") for i in range(1200)]  # 100 minutes
    vecs = []
    for i in range(1200):
        # Sharp topic changes every 4 minutes in the first hour, faint ones every 10 minutes after it.
        topic = i // 48 if i < 720 else 100 + (i - 720) // 120
        v = np.zeros(64)
        v[topic % 64] = 1.0
        v[63] = 0.0 if i < 720 else 3.0
        vecs.append(v + rng.normal(0, 0.02, 64))
    _, chapters = ch.generate_chapters_and_summary(segments=segs, embeddings=np.array(vecs, dtype=np.float32), ad_segments=[])
    starts = [c.startMs / 1000 for c in chapters] + [6000.0]
    assert max(b - a for a, b in zip(starts, starts[1:])) <= 800
    assert min(b - a for a, b in zip(starts[:-1], starts[1:-1])) >= 119


def test_guessed_people_are_noticed_and_dropped():
    bland, drop = ch._is_bland_title_opener, ch._drop_unnamed_person
    assert all(map(bland, ["An actress discusses creative independence", "Speakers discuss sobriety", "A cook discusses writing a cookbook"]))
    assert not any(map(bland, ["Nick Frost discusses rugby", "The US Army camel program failed", "A dog becomes a support animal", "The Beatles recall their first tour"]))
    assert drop("An actress discusses creative independence") == "Creative independence"
    assert drop("Nick Frost discusses rugby") == "Nick Frost discusses rugby"
    assert drop("A man recalls losing his family") == "A man recalls losing his family"
