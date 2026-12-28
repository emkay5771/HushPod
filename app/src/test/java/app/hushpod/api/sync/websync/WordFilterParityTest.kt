package app.hushpod.api.sync.websync

import app.hushpod.automute.engine.Word
import app.hushpod.automute.matcher.BuiltInFilters
import app.hushpod.automute.matcher.FilterSettings
import app.hushpod.automute.matcher.MuteRule
import app.hushpod.automute.matcher.ProfanityLevel
import app.hushpod.automute.matcher.WordMatcher
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Runs every case in shared/filter-test-cases.json through the phone's real filter.
 * web-player/test/wordFilter.test.mjs runs the same file, so both give the same words and times.
 */
class WordFilterParityTest {

    private val shared = JSONObject(
        (File("../shared/filter-test-cases.json").takeIf { it.exists() } ?: File("shared/filter-test-cases.json")).readText(),
    )

    private fun settings(obj: JSONObject) = FilterSettings(
        profanity = ProfanityLevel.valueOf(obj.getString("profanity")),
        explicit = obj.getBoolean("explicit"),
        religious = obj.getBoolean("religious"),
    )

    @Test
    fun wordsAndTimes_matchTheSharedCases() {
        val cases = shared.getJSONArray("cases").objects()
        assertTrue("the shared file should have cases", cases.size >= 17)
        for (case in cases) {
            val name = case.getString("name")
            val custom = case.optJSONArray("customRules")?.objects().orEmpty().map { r ->
                MuteRule(
                    id = r.getLong("id"),
                    pattern = r.getString("pattern"),
                    isRegex = r.optBoolean("isRegex", false),
                    matchPlurals = r.optBoolean("matchPlurals", true),
                    category = r.optString("category", "Custom"),
                )
            }
            val words = case.getJSONArray("words").objects().map { w ->
                Word(w.getLong("startMs") / 1000.0, w.getLong("endMs") / 1000.0, w.getString("text"))
            }
            val found = WordMatcher.matchWords(
                words,
                custom + BuiltInFilters.rulesFor(settings(case.getJSONObject("settings"))),
                mergeAcrossRules = false,
            )
            assertEquals(name, case.getJSONArray("expectedTexts").strings(), found.map { it.word })
            assertEquals(
                "$name: times",
                case.getJSONArray("expectedWindows").objects().map { it.getLong("startMs") to it.getLong("endMs") },
                found.map { it.startMs to it.endMs },
            )
        }
    }

    @Test
    fun whichRulesAreOn_matchesTheSharedCases() {
        for (case in shared.getJSONArray("ruleActiveCases").objects()) {
            assertEquals(
                case.getString("name"),
                case.getBoolean("expected"),
                BuiltInFilters.isRuleActiveFor(case.getLong("ruleId"), settings(case.getJSONObject("settings"))),
            )
        }
    }
}
