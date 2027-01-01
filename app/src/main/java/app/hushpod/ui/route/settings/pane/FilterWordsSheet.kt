package app.hushpod.ui.route.settings.pane

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.automute.matcher.BuiltInFilters
import app.hushpod.automute.matcher.FilterSettings
import app.hushpod.automute.matcher.ProfanityLevel
import app.hushpod.automute.matcher.Severity
import app.hushpod.ui.component.common.SheetOverscroll

enum class FilterWordsSheetKind { PROFANITY, OTHER }

/** Labels for the built-in filters (Settings, the word sheets and the player's HushCast sheet). */
internal object FilterLabels {
    val levels = listOf(ProfanityLevel.LIGHT, ProfanityLevel.STANDARD, ProfanityLevel.STRICT)

    @Composable
    fun level(level: ProfanityLevel): String = when (level) {
        ProfanityLevel.OFF -> stringResource(R.string.oobe_level_off)
        ProfanityLevel.LIGHT -> stringResource(R.string.oobe_level_light)
        ProfanityLevel.STANDARD -> stringResource(R.string.oobe_level_standard)
        ProfanityLevel.STRICT -> stringResource(R.string.oobe_level_strict)
    }

    @Composable
    fun levelDescription(level: ProfanityLevel): String = when (level) {
        ProfanityLevel.OFF -> stringResource(R.string.oobe_level_off_body)
        ProfanityLevel.LIGHT -> stringResource(R.string.oobe_level_light_body)
        ProfanityLevel.STANDARD -> stringResource(R.string.oobe_level_standard_body)
        ProfanityLevel.STRICT -> stringResource(R.string.oobe_level_strict_body)
    }

    @Composable
    fun severity(severity: Severity): String = when (severity) {
        Severity.STRONG -> stringResource(R.string.settings_text_sheet_strong)
        Severity.MODERATE -> stringResource(R.string.settings_text_sheet_moderate)
        Severity.MILD -> stringResource(R.string.settings_text_sheet_mild)
    }

    @Composable
    fun mutedAt(severity: Severity): String = when (severity) {
        Severity.STRONG -> stringResource(R.string.settings_text_sheet_strong_desc)
        Severity.MODERATE -> stringResource(R.string.settings_text_sheet_moderate_desc)
        Severity.MILD -> stringResource(R.string.settings_text_sheet_mild_desc)
    }
}

/**
 * First and last letter with stars between ("f**k"): a clean-listening app doesn't print the
 * words unasked, and keeping the last letter tells similar words apart (c**t, c**k, c**p).
 */
internal fun maskWord(word: String): String =
    if (word.length <= 2) word
    else word.mapIndexed { i, c -> if (i == 0 || i == word.lastIndex || !c.isLetter()) c else '*' }.joinToString("")

/** "oh my god" -> "oh my God"; words of more than a phrase stay as written. */
private fun displayPhrase(phrase: String): String = phrase.split(' ').joinToString(" ") { word ->
    when (word) {
        "god", "god's" -> word.replaceFirstChar { it.uppercase() }
        "jesus", "christ" -> word.replaceFirstChar { it.uppercase() }
        else -> word
    }
}

/**
 * What the built-in filters mute, read-only.  Words are masked until "Show words"; variations
 * (plurals, compounds, masked spellings) aren't listed, only noted.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterWordsSheet(
    kind: FilterWordsSheetKind,
    filters: FilterSettings,
    onDismiss: () -> Unit
) {
    var showWords by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        SheetOverscroll {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 32.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = when (kind) {
                        FilterWordsSheetKind.PROFANITY ->
                            if (filters.profanity == ProfanityLevel.OFF) stringResource(R.string.oobe_filter_profanity)
                            else stringResource(R.string.settings_text_sheet_muted_at, FilterLabels.level(filters.profanity))
                        FilterWordsSheetKind.OTHER -> stringResource(R.string.settings_text_words_other_filters)
                    },
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() }
                )
                TextButton(onClick = { showWords = !showWords }) {
                    Icon(
                        if (showWords) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (showWords) stringResource(R.string.settings_text_sheet_hide_words) else stringResource(R.string.settings_text_sheet_show_words))
                }
            }
            Text(
                text = stringResource(R.string.settings_text_sheet_variations),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            when (kind) {
                FilterWordsSheetKind.PROFANITY -> Severity.entries.forEach { severity ->
                    val active = filters.profanity.mutes(severity)
                    FilterWordsSection(
                        title = when {
                            active -> stringResource(R.string.settings_text_sheet_title_muted, FilterLabels.severity(severity))
                            filters.profanity == ProfanityLevel.OFF -> FilterLabels.severity(severity)
                            else -> stringResource(
                                R.string.settings_text_sheet_title_not_muted,
                                FilterLabels.severity(severity),
                                FilterLabels.level(filters.profanity)
                            )
                        },
                        subtitle = FilterLabels.mutedAt(severity),
                        words = BuiltInFilters.shownProfanity(severity).map { if (showWords) it else maskWord(it) },
                        active = active
                    )
                }
                FilterWordsSheetKind.OTHER -> {
                    FilterWordsSection(
                        title = if (filters.explicit) stringResource(R.string.settings_text_sheet_explicit_on) else stringResource(R.string.settings_text_sheet_explicit_off),
                        subtitle = stringResource(R.string.settings_text_words_explicit_desc),
                        words = BuiltInFilters.EXPLICIT.filter { it.shown }.map { if (showWords) it.pattern else maskWord(it.pattern) },
                        active = filters.explicit
                    )
                    FilterWordsSection(
                        title = if (filters.religious) stringResource(R.string.settings_text_sheet_religious_on) else stringResource(R.string.settings_text_sheet_religious_off),
                        subtitle = stringResource(R.string.settings_text_sheet_religious_desc),
                        words = BuiltInFilters.RELIGIOUS.filter { it.shown }.map { entry ->
                            val phrase = entry.pattern
                            if (' ' in phrase) displayPhrase(phrase) else if (showWords) phrase else maskWord(phrase)
                        },
                        active = filters.religious
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun FilterWordsSection(
    title: String,
    subtitle: String,
    words: List<String>,
    active: Boolean
) {
    Spacer(Modifier.height(20.dp))
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.semantics { heading() }
    )
    Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(6.dp))
    Text(
        text = words.joinToString("  ·  "),
        style = MaterialTheme.typography.bodyLarge,
        color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline
    )
}
