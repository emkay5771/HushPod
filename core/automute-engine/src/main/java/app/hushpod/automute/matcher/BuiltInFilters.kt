package app.hushpod.automute.matcher

import app.hushpod.automute.dsp.MuteActionMode

/** How strong a built-in profanity word is; the profanity level decides which ones are muted. */
enum class Severity { STRONG, MODERATE, MILD }

/** The profanity filter: off, or which severities to mute. */
enum class ProfanityLevel {
    OFF, LIGHT, STANDARD, STRICT;

    fun mutes(severity: Severity): Boolean = when (this) {
        OFF -> false
        LIGHT -> severity == Severity.STRONG
        STANDARD -> severity != Severity.MILD
        STRICT -> true
    }
}

/** What the built-in filters mute (the global settings, or one podcast's / station's profile). */
data class FilterSettings(
    val profanity: ProfanityLevel = ProfanityLevel.OFF,
    val explicit: Boolean = false,
    val religious: Boolean = false
)

/**
 * The built-in word filters (1.0.45+): profanity in three severities chosen by a level, explicit
 * content, and religious exclamations. They replace the presets older versions copied into the
 * word list; the user's own words stay in the database as before.
 *
 * Since 1.2.0 (Scanner Stage 1), episodes are matched ONCE against [ALL_STRICT_SETTINGS] plus
 * custom user rules, and [isRuleActiveFor] filters the stored `mute_segments` in memory at playback
 * time according to the active 4-tier audio policy (zero DB writes on station switch).
 */
object BuiltInFilters {
    const val CATEGORY_PROFANITY = "Profanity"
    const val CATEGORY_EXPLICIT = "Explicit Content"
    const val CATEGORY_RELIGIOUS = "Religious"

    /** Union of all built-in word categories used for match-once segment generation. */
    val ALL_STRICT_SETTINGS = FilterSettings(
        profanity = ProfanityLevel.STRICT,
        explicit = true,
        religious = true
    )

    class Entry(
        val pattern: String,
        val severity: Severity? = null,
        /** Shown in the "what's muted" lists (inflections and masked spellings aren't). */
        val shown: Boolean = true,
        val matchPlurals: Boolean = true
    )

    private const val BUILT_IN_MIN_ID = 9_000_000_000L
    private const val PROFANITY_BASE_ID = 9_100_000_000L
    private const val EXPLICIT_BASE_ID = 9_200_000_000L
    private const val RELIGIOUS_BASE_ID = 9_300_000_000L

    fun isBuiltInId(id: Long): Boolean = id >= BUILT_IN_MIN_ID

    private fun strong(p: String, shown: Boolean = true) = Entry(p, Severity.STRONG, shown)
    private fun moderate(p: String, shown: Boolean = true) = Entry(p, Severity.MODERATE, shown)
    private fun mild(p: String, shown: Boolean = true, plurals: Boolean = true) = Entry(p, Severity.MILD, shown, plurals)

    /** Append only (rule ids follow positions). Strong words first: masked words fall back to the first. */
    val PROFANITY: List<Entry> = listOf(
        strong("fuck"), strong("fucking", false), strong("fucked", false), strong("fucker", false),
        strong("f***", false), strong("f**k", false), strong("motherfucker"),
        strong("cunt"), strong("c***", false), strong("cock"), strong("pussy"), strong("p****", false),
        moderate("shit"), moderate("shitting", false), moderate("shitty", false), moderate("s***", false),
        moderate("s**t", false), moderate("bullshit"),
        moderate("bitch"), moderate("bitching", false), moderate("b****", false),
        moderate("asshole"), moderate("a**hole", false), moderate("dick"), moderate("d***", false),
        moderate("bastard"),
        mild("ass"), mild("a**", false), mild("damn"), mild("damned", false),
        // "craps" is also the dice game.
        mild("crap", plurals = false), mild("hell"), mild("piss")
    )

    val EXPLICIT: List<Entry> = PresetDictionaries.EXPLICIT_CONTENT_PRESET.map { Entry(it) }

    /** Phrases only, never "God" on its own: it's said with respect far more often. Append only. */
    val RELIGIOUS: List<Entry> = listOf(
        Entry("oh my god"), Entry("oh god"), Entry("for god's sake"), Entry("swear to god"),
        Entry("jesus christ"), Entry("goddamn"),
        // Spellings of goddamn: muted, not listed separately.
        Entry("goddamned", shown = false), Entry("goddamnit", shown = false), Entry("goddammit", shown = false)
    )

    private fun rule(id: Long, entry: Entry, category: String) = MuteRule(
        id = id,
        pattern = entry.pattern,
        matchPlurals = entry.matchPlurals,
        actionMode = MuteActionMode.HARD_SILENCE,
        category = category,
        useDefaultMode = true
    )

    /** All built-in rules across Strict profanity, Explicit content, and Religious exclamations. */
    val ALL_BUILT_IN_RULES: List<MuteRule> by lazy { rulesFor(ALL_STRICT_SETTINGS) }

    /** The built-in rules [settings] turn on. */
    fun rulesFor(settings: FilterSettings): List<MuteRule> = buildList {
        if (settings.religious) {
            RELIGIOUS.forEachIndexed { i, e -> add(rule(RELIGIOUS_BASE_ID + i, e, CATEGORY_RELIGIOUS)) }
        }
        PROFANITY.forEachIndexed { i, e ->
            if (settings.profanity.mutes(e.severity!!)) add(rule(PROFANITY_BASE_ID + i, e, CATEGORY_PROFANITY))
        }
        if (settings.explicit) {
            EXPLICIT.forEachIndexed { i, e -> add(rule(EXPLICIT_BASE_ID + i, e, CATEGORY_EXPLICIT)) }
        }
    }

    /**
     * Returns whether a stored `MuteSegmentEntity.ruleId` should be muted under [settings].
     * User custom rules (`!isBuiltInId(ruleId)`) are always active whenever word muting is enabled.
     */
    fun isRuleActiveFor(ruleId: Long, settings: FilterSettings): Boolean {
        if (!isBuiltInId(ruleId)) return true
        return when {
            ruleId in PROFANITY_BASE_ID until (PROFANITY_BASE_ID + PROFANITY.size) -> {
                val entry = PROFANITY[(ruleId - PROFANITY_BASE_ID).toInt()]
                val sev = entry.severity ?: return false
                settings.profanity.mutes(sev)
            }
            ruleId in EXPLICIT_BASE_ID until (EXPLICIT_BASE_ID + EXPLICIT.size) -> settings.explicit
            ruleId in RELIGIOUS_BASE_ID until (RELIGIOUS_BASE_ID + RELIGIOUS.size) -> settings.religious
            else -> false
        }
    }

    /** The built-in rule id for a word, or null if it isn't one. */
    fun idFor(pattern: String, category: String): Long? {
        val p = pattern.trim().lowercase()
        return when (category) {
            CATEGORY_PROFANITY -> PROFANITY.indexOfFirst { it.pattern == p }.takeIf { it >= 0 }?.let { PROFANITY_BASE_ID + it }
            CATEGORY_EXPLICIT -> EXPLICIT.indexOfFirst { it.pattern == p }.takeIf { it >= 0 }?.let { EXPLICIT_BASE_ID + it }
            CATEGORY_RELIGIOUS -> RELIGIOUS.indexOfFirst { it.pattern == p }.takeIf { it >= 0 }?.let { RELIGIOUS_BASE_ID + it }
            else -> null
        }
    }

    /** The profanity words shown for one severity (no inflections or masked spellings). */
    fun shownProfanity(severity: Severity): List<String> =
        PROFANITY.filter { it.severity == severity && it.shown }.map { it.pattern }

    /** The global settings with a podcast's own level, if the episode's podcast has one (ids are "feed:guid"). */
    fun effective(
        global: FilterSettings,
        podcastLevels: Map<String, ProfanityLevel>,
        episodeId: String
    ): FilterSettings {
        val own = podcastLevels.entries
            .filter { episodeId.startsWith("${it.key}:") }
            .maxByOrNull { it.key.length }
            ?.value
        return if (own == null) global else global.copy(profanity = own)
    }

    /** What the one-time move from copied presets to built-in filters does with a stored list. */
    data class PresetMigration(
        val level: ProfanityLevel,
        val explicit: Boolean,
        /** Patterns of stored rows the built-in filters now cover (their rows are removed). */
        val absorbedProfanity: Set<String>,
        val absorbedExplicit: Set<String>
    )

    fun presetMigrationFor(enabledPatterns: Set<String>): PresetMigration {
        val severityOf = PROFANITY.associate { it.pattern to it.severity!! }
        val earlier = PresetDictionaries.PROFANITY_PRESET.toSet()
        val level = listOf(ProfanityLevel.STRICT, ProfanityLevel.STANDARD, ProfanityLevel.LIGHT).firstOrNull { level ->
            earlier.filter { level.mutes(severityOf.getValue(it)) }.all { it in enabledPatterns }
        } ?: ProfanityLevel.OFF
        val absorbedProfanity = earlier.filter { level.mutes(severityOf.getValue(it)) }.toSet()

        val explicitWords = PresetDictionaries.EXPLICIT_CONTENT_PRESET.toSet()
        val explicit = explicitWords.all { it in enabledPatterns }
        return PresetMigration(
            level = level,
            explicit = explicit,
            absorbedProfanity = absorbedProfanity,
            absorbedExplicit = if (explicit) explicitWords else emptySet()
        )
    }
}
