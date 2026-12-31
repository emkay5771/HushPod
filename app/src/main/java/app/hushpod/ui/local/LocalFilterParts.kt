package app.hushpod.ui.local

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.RemoveModerator
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hushpod.R
import app.hushpod.api.db.model.LocalKind
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.pipeline.AutoMuteAnalyzer
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.background.HushCastEngineBridge
import app.hushpod.local.BookFilter
import app.hushpod.local.BookFilterState
import app.hushpod.local.HeldQuestion
import app.hushpod.local.HeldWhy
import app.hushpod.local.LocalAudio
import app.hushpod.local.LocalFilter
import app.hushpod.local.PartFilter
import app.hushpod.local.StartQuestion
import app.hushpod.local.WordsUse
import app.hushpod.local.failedTitle
import app.hushpod.local.heldTitle
import app.hushpod.local.heldWhy
import app.hushpod.scanner.isWordListOff
import app.hushpod.ui.component.settings.SettingsGroupColumn
import app.hushpod.ui.component.settings.SettingsGroupPosition
import app.hushpod.ui.component.settings.SettingsSwitchListItem
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.route.settings.pane.rememberPlusAccess
import app.hushpod.ui.vm.MediaPlayerViewModel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** A folder show's words, or null for a podcast (and until the first read). Podcasts cost nothing. */
@Composable
internal fun rememberBookFilter(origin: String?): BookFilter? {
    val context = LocalContext.current
    val filter by remember(origin) {
        if (origin != null && LocalAudio.isLocal(origin)) LocalFilter.observe(context, origin) else flowOf(null)
    }.collectAsStateWithLifecycle(initialValue = null)
    return filter
}

/** The folder shows with Bleep words on. */
@Composable
internal fun rememberBleepedOrigins(): Set<String> {
    val db = LocalDatabase.current
    val origins by remember(db) { db.localAudio().observeBleepedOrigins().map { it.toSet() } }
        .collectAsStateWithLifecycle(initialValue = emptySet())
    return origins
}

@Composable
internal fun TurnOnBleepingButton(origin: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    FilledTonalButton(
        onClick = { LocalFilter.turnOn(context, listOf(origin), WordsUse.BLEEP) },
        modifier = modifier,
        contentPadding = ButtonDefaults.TextButtonContentPadding
    ) {
        Text(stringResource(R.string.local_filter_station_turn_on))
    }
}

// ---- What's happening ----

@Composable
internal fun BookFilter.stateText(): String {
    val book = show.kindEnum == LocalKind.AUDIOBOOK
    val files = parts.size
    return when (val now = state) {
        is BookFilterState.Downloading ->
            stringResource(R.string.local_filter_state_downloading, now.megabytes, LocalFilter.WORD_FILES_MB)
        BookFilterState.WaitingForWifi -> stringResource(R.string.local_filter_state_wifi)
        BookFilterState.FilesMissing -> stringResource(R.string.local_filter_state_files)
        BookFilterState.WaitingForCharger -> stringResource(R.string.filter_step_charger)
        is BookFilterState.Working -> when {
            files <= 1 -> stringResource(
                if (readingOnly) R.string.local_filter_state_words_one else R.string.local_filter_state_one, now.percent
            )
            readingOnly -> stringResource(
                if (book) R.string.local_filter_state_words_part else R.string.local_filter_state_words_file,
                now.part, now.percent
            )
            else -> stringResource(
                if (book) R.string.local_filter_state_part else R.string.local_filter_state_file,
                now.part, files, now.percent
            )
        }
        BookFilterState.NextReady -> stringResource(
            if (book) R.string.local_filter_state_next_part else R.string.local_filter_state_next_file
        )
        BookFilterState.AllReady -> stringResource(R.string.local_filter_state_all)
        is BookFilterState.Failed -> when {
            files > 1 -> stringResource(
                if (book) R.string.local_filter_state_failed_part else R.string.local_filter_state_failed_file, now.part
            )
            book -> stringResource(R.string.local_filter_held_failed_book)
            else -> stringResource(R.string.local_filter_held_failed_file)
        }
        BookFilterState.Stopped -> stringResource(R.string.local_filter_state_stopped)
        BookFilterState.OtherShow -> stringResource(R.string.local_filter_state_other)
    }
}

/** What there is to do about the state, or null when it only takes time. */
@Composable
private fun BookFilter.action(): Pair<String, () -> Unit>? {
    val context = LocalContext.current
    val origin = show.origin
    return when (val now = state) {
        BookFilterState.WaitingForCharger, BookFilterState.Stopped -> stringResource(
            if (readingOnly) R.string.local_filter_start_now else R.string.local_filter_now
        ) to { LocalFilter.filterNow(context, origin) }
        BookFilterState.FilesMissing ->
            stringResource(R.string.local_filter_files_download) to { LocalFilter.downloadFiles(context) }
        is BookFilterState.Failed ->
            stringResource(R.string.local_filter_try_again) to { LocalFilter.tryAgain(context, now.id) }
        else -> null
    }
}

/** On a show's page, above its parts. */
@Composable
internal fun BookFilterCard(filter: BookFilter, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (filter.readingOnly) Icons.Rounded.Subtitles else Icons.Rounded.Shield,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            val action = filter.action()
            TextWithButton(
                modifier = Modifier.weight(1f),
                text = {
                    Text(
                        stringResource(if (filter.readingOnly) R.string.local_filter_reading else R.string.local_filter_on),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        filter.stateText(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                button = {
                    if (action != null) {
                        FilledTonalButton(onClick = action.second) { Text(action.first) }
                    } else if (filter.readingOnly) {
                        TextButton(onClick = { LocalFilter.turnOff(context, filter.show.origin, WordsUse.READ_ALONG) }) {
                            Text(stringResource(R.string.local_filter_stop))
                        }
                    }
                }
            )
        }
    }
}

/** The button sits beside the text, or under it where a long label or large text would squeeze it. */
@Composable
private fun TextWithButton(text: @Composable () -> Unit, button: @Composable () -> Unit, modifier: Modifier = Modifier) {
    Layout(
        contents = listOf({ Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { text() } }, button),
        modifier = modifier
    ) { (texts, buttons), constraints ->
        val gap = 12.dp.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val pressable = buttons.firstOrNull()?.measure(loose)
        val beside = constraints.maxWidth - if (pressable == null) 0 else pressable.width + gap
        val under = pressable != null && beside < minOf(texts.first().maxIntrinsicWidth(Constraints.Infinity), 150.sp.roundToPx())
        val words = texts.first().measure(loose.copy(maxWidth = if (under) constraints.maxWidth else beside.coerceAtLeast(0)))
        val height = when {
            pressable == null -> words.height
            under -> words.height + 8.dp.roundToPx() + pressable.height
            else -> maxOf(words.height, pressable.height)
        }
        layout(constraints.maxWidth, height) {
            words.placeRelative(0, if (under) 0 else (height - words.height) / 2)
            pressable?.placeRelative(
                if (under) 0 else constraints.maxWidth - pressable.width,
                if (under) height - pressable.height else (height - pressable.height) / 2
            )
        }
    }
}

/** Bleeping is always worth a mention; reading along only until there's nothing left to do for it. */
internal fun BookFilter.showsCard(): Boolean =
    on && !show.missing && !(readingOnly && state == BookFilterState.AllReady)

/** "· Filtered" after a part's length. */
@Composable
internal fun PartFilterLabel(filter: BookFilter?, episodeId: String, played: Boolean) {
    if (filter == null || !filter.on || played) return
    val done = filter.parts[episodeId] == PartFilter.DONE
    val text = when {
        done -> stringResource(if (filter.readingOnly) R.string.local_filter_files_ready else R.string.local_filter_row_filtered)
        filter.runningId == episodeId -> stringResource(
            if (filter.readingOnly) R.string.local_filter_row_words else R.string.local_filter_state_one, filter.percent
        )
        else -> return
    }
    Text(
        "· $text",
        style = MaterialTheme.typography.labelMedium,
        color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        maxLines = 1
    )
}

/** A line of its own under a part that couldn't be filtered. */
@Composable
internal fun PartFilterFailed(filter: BookFilter?, episodeId: String, played: Boolean) {
    val context = LocalContext.current
    if (filter == null || !filter.on || played || filter.parts[episodeId] != PartFilter.FAILED) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.local_filter_row_failed),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f, fill = false)
        )
        TextButton(onClick = { LocalFilter.tryAgain(context, episodeId) }) {
            Text(stringResource(R.string.local_filter_try_again))
        }
    }
}

/** The show page's menu item for the rest of a book, or null when there's nothing it would add. */
@Composable
internal fun BookFilter.allPartsLabel(): String? {
    val everything = show.allParts && state != BookFilterState.WaitingForCharger
    val nothingLeft = parts.values.none { it == PartFilter.NOT_YET || it == PartFilter.RUNNING }
    if (!on || show.missing || parts.size < 2 || everything || nothingLeft || state == BookFilterState.FilesMissing) return null
    val book = show.kindEnum == LocalKind.AUDIOBOOK
    return stringResource(
        when {
            readingOnly -> if (book) R.string.local_filter_all_parts_words else R.string.local_filter_all_files_words
            else -> if (book) R.string.local_filter_all_parts else R.string.local_filter_all_files
        }
    )
}

// ---- Switches ----

/** Whether nothing is on the word list, so the usual swear words are bleeped in its place. */
@Composable
private fun rememberWordListOff(): Boolean {
    val context = LocalContext.current.applicationContext
    val off by remember(context) {
        combine(
            HushCastPrefs.filterSettingsFlow(context),
            AutoMuteDatabase.getInstance(context).dao().observeRules()
        ) { filters, rules -> filters.isWordListOff(hasOwnWords = rules.any { it.enabled }) }
    }.collectAsStateWithLifecycle(initialValue = false)
    return off
}

@Composable
internal fun BleepWordsRow(
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    position: SettingsGroupPosition = SettingsGroupPosition.Single,
    enabled: Boolean = true,
    hasPlus: Boolean = rememberPlusAccess().hasPlus,
    listOff: Boolean = rememberWordListOff()
) {
    SettingsSwitchListItem(
        checked = checked,
        onCheckedChange = onChange,
        icon = { Icon(Icons.Rounded.Shield, contentDescription = null) },
        label = stringResource(R.string.local_filter_bleep_words),
        description = stringResource(
            when {
                listOff && hasPlus -> R.string.local_filter_bleep_hint_off_plus
                listOff -> R.string.local_filter_bleep_hint_off
                hasPlus -> R.string.local_filter_bleep_hint_plus
                else -> R.string.local_filter_bleep_hint
            }
        ),
        enabled = enabled,
        index = position.index,
        count = position.count
    )
}

/** Bleep words for a show that's been added. On while its question is open, so Cancel visibly turns it back off. */
@Composable
internal fun ShowBleepRow(filter: BookFilter, position: SettingsGroupPosition = SettingsGroupPosition.Single) {
    val context = LocalContext.current
    val origin = filter.show.origin
    val asking by LocalFilter.starting.collectAsStateWithLifecycle()
    val turningOn = asking?.let { it.use == WordsUse.BLEEP && origin in it.origins } == true
    BleepWordsRow(
        checked = filter.show.bleep || turningOn,
        onChange = { on ->
            if (on) LocalFilter.turnOn(context, listOf(origin), WordsUse.BLEEP)
            else LocalFilter.turnOff(context, origin, WordsUse.BLEEP)
        },
        position = position
    )
}

@Composable
internal fun ChargingOnlyRow(filter: BookFilter, position: SettingsGroupPosition) {
    val context = LocalContext.current
    val everywhere by remember(context) { HushCastPrefs.analyzeOnlyWhileChargingFlow(context) }
        .collectAsStateWithLifecycle(initialValue = remember(context) { HushCastPrefs.isAnalyzeOnlyWhileCharging(context) })
    ChargingOnlyRow(filter, everywhere, position) { LocalFilter.setChargingOnly(context, filter.show.origin, it) }
}

/** @param everywhere HushPod filters nothing without the charger, whatever a book says. */
@Composable
internal fun ChargingOnlyRow(
    filter: BookFilter,
    everywhere: Boolean,
    position: SettingsGroupPosition,
    onChange: (Boolean) -> Unit
) {
    SettingsSwitchListItem(
        checked = everywhere || filter.show.chargingOnly,
        onCheckedChange = onChange,
        icon = { Icon(Icons.Rounded.Power, contentDescription = null) },
        label = stringResource(
            if (filter.readingOnly) R.string.local_filter_charging_words else R.string.local_filter_charging_filter
        ),
        description = stringResource(
            when {
                everywhere -> R.string.local_filter_charging_everywhere
                filter.show.kindEnum == LocalKind.AUDIOBOOK -> R.string.local_filter_charging_book
                else -> R.string.local_filter_charging_show
            }
        ),
        enabled = !everywhere,
        index = position.index,
        count = position.count
    )
}

// ---- Questions ----

/** The questions about filtering a book. At the root of the app, since they come up from several screens. */
@Composable
internal fun LocalFilterQuestions(playerVm: MediaPlayerViewModel) {
    val context = LocalContext.current
    val starting by LocalFilter.starting.collectAsStateWithLifecycle()
    val held by LocalFilter.held.collectAsStateWithLifecycle()
    val waitingFor by HushCastEngineBridge.waitingForFilteringEpisodeId.collectAsStateWithLifecycle()

    starting?.let { question ->
        StartQuestionDialog(
            question = question,
            onAnswer = { wait -> LocalFilter.answerStart(context, question, waitForCharger = wait) },
            onCancel = LocalFilter::cancelStart
        )
        return
    }
    held?.takeIf { it.episodeId == waitingFor }?.let { question ->
        HeldQuestionDialog(
            question = question,
            onFilterNow = { LocalFilter.filterNow(context, question.origin) },
            onDownload = { LocalFilter.downloadFiles(context) },
            onTryAgain = { LocalFilter.tryAgain(context, question.episodeId) },
            onPlayWithout = {
                LocalFilter.setOriginal(question.episodeId, true)
                playerVm.play()
            },
            onWait = LocalFilter::dismissHeld
        )
    }
}

@Composable
internal fun StartQuestionDialog(question: StartQuestion, onAnswer: (wait: Boolean) -> Unit, onCancel: () -> Unit) {
    val words = question.use == WordsUse.READ_ALONG
    val many = question.origins.size > 1
    val book = question.kind == LocalKind.AUDIOBOOK
    val size = LocalFilter.WORD_FILES_MB
    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            Text(
                stringResource(
                    when {
                        !question.onBattery -> R.string.local_filter_files_title
                        words -> if (book) R.string.local_filter_words_title_book else R.string.local_filter_words_title_files
                        many -> R.string.local_filter_start_title_many
                        book -> R.string.local_filter_start_title_book
                        else -> R.string.local_filter_start_title_files
                    }
                )
            )
        },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!question.onBattery) {
                    Text(stringResource(R.string.local_filter_files_text, size))
                } else {
                    Text(
                        stringResource(
                            when {
                                words -> if (book) R.string.local_filter_words_text_book else R.string.local_filter_words_text_files
                                many -> R.string.local_filter_start_text_many
                                book -> R.string.local_filter_start_text_book
                                else -> R.string.local_filter_start_text_files
                            }
                        )
                    )
                    if (question.filesMissing) Text(stringResource(R.string.local_filter_start_files, size))
                    if (question.playing) Text(stringResource(R.string.local_filter_start_until_then))
                    Text(
                        stringResource(
                            when {
                                many -> R.string.local_filter_start_only_many
                                book -> R.string.local_filter_start_only_book
                                else -> R.string.local_filter_start_only_files
                            }
                        ),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            StackedButtons {
                if (question.onBattery) {
                    Button(onClick = { onAnswer(true) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.local_filter_start_wait))
                    }
                    FilledTonalButton(onClick = { onAnswer(false) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.local_filter_start_now))
                    }
                } else {
                    Button(onClick = { onAnswer(false) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.local_filter_files_download))
                    }
                }
                TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.common_action_cancel))
                }
            }
        }
    )
}

@Composable
internal fun HeldQuestionDialog(
    question: HeldQuestion,
    onFilterNow: () -> Unit,
    onDownload: () -> Unit,
    onTryAgain: () -> Unit,
    onPlayWithout: () -> Unit,
    onWait: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onWait,
        title = { Text(stringResource(heldTitle(question))) },
        text = {
            Text(
                heldWhy(LocalResources.current, question),
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        },
        confirmButton = {
            StackedButtons {
                val (label, action) = when (question.why) {
                    HeldWhy.ShowWaits, HeldWhy.AppWaits, HeldWhy.Stopped -> R.string.local_filter_now to onFilterNow
                    HeldWhy.FilesMissing -> R.string.local_filter_files_download to onDownload
                    HeldWhy.Failed -> R.string.local_filter_try_again to onTryAgain
                    else -> R.string.local_filter_wait to onWait
                }
                Button(onClick = action, modifier = Modifier.fillMaxWidth()) { Text(stringResource(label)) }
                FilledTonalButton(onClick = onPlayWithout, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.local_filter_play_without))
                }
            }
        }
    )
}

@Composable
private fun StackedButtons(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
}

// ---- Player ----

/** The part in the player plays as it was recorded, although its show is bleeped. */
@Composable
internal fun rememberPlaysOriginal(episodeId: String): Boolean {
    val override by HushCastEngineBridge.episodeAudioOverrideFlow.collectAsStateWithLifecycle()
    return override?.episodeId == episodeId && override?.wordMutingEnabled == false
}

/** Under the seek bar: how far the words are, while that matters for what can be heard. */
@Composable
internal fun PlayerFilterLine(filter: BookFilter?, episodeId: String, modifier: Modifier = Modifier) {
    val original = rememberPlaysOriginal(episodeId)
    val filteredMs by remember(episodeId) {
        AutoMuteAnalyzer.processedUpToMsByEpisode.map { it[episodeId] ?: 0L }
    }.collectAsStateWithLifecycle(initialValue = 0L)
    val text = filter?.takeIf { it.show.bleep }?.playerLine(episodeId, original, filteredMs)
    AnimatedVisibility(visible = text != null, modifier = modifier.fillMaxWidth()) {
        Text(
            text.orEmpty(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun BookFilter.playerLine(episodeId: String, original: Boolean, filteredMs: Long): String? {
    val part = parts[episodeId]
    return when {
        original -> stringResource(R.string.local_filter_playing_without)
        part == PartFilter.DONE -> null
        part == PartFilter.FAILED -> stringResource(failedTitle(show.kindEnum, parts.size == 1))
        state is BookFilterState.Downloading || state == BookFilterState.WaitingForWifi ||
            state == BookFilterState.FilesMissing -> stateText()
        filteredMs in 60_000L until Long.MAX_VALUE ->
            stringResource(R.string.local_filter_up_to, DateUtils.formatElapsedTime(filteredMs / 1000L))
        state == BookFilterState.WaitingForCharger -> stateText()
        part == PartFilter.STOPPED -> stringResource(R.string.local_filter_state_stopped)
        else -> stringResource(R.string.local_filter_filtering)
    }
}

/** Opened by the shield in the player, in place of the filtering sheet podcasts have. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BleepingSheet(filter: BookFilter, episodeId: String, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(sheetState = sheetState, onDismissRequest = onDismiss) {
        BleepingContent(
            filter = filter,
            episodeId = episodeId,
            original = rememberPlaysOriginal(episodeId),
            onOriginal = { LocalFilter.setOriginal(episodeId, it) },
            onDone = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } }
        )
    }
}

@Composable
internal fun BleepingContent(
    filter: BookFilter,
    episodeId: String,
    original: Boolean,
    onOriginal: (Boolean) -> Unit,
    onDone: () -> Unit
) {
    val on = filter.show.bleep
    val book = filter.show.kindEnum == LocalKind.AUDIOBOOK
    val severalFiles = filter.parts.size > 1
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp)
    ) {
        Text(
            stringResource(
                when {
                    !on -> R.string.local_filter_off
                    original -> R.string.local_filter_playing_without
                    else -> R.string.local_filter_on
                }
            ),
            style = MaterialTheme.typography.headlineSmall
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(
                when {
                    !on || original -> R.string.local_filter_sheet_original
                    filter.parts[episodeId] == PartFilter.DONE ->
                        if (book) R.string.local_filter_sheet_book else R.string.local_filter_sheet_files
                    filter.runningId == episodeId -> R.string.local_filter_sheet_working
                    else -> R.string.local_filter_sheet_waiting
                }
            ),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(20.dp))
        SettingsGroupColumn {
            row { pos -> ShowBleepRow(filter, pos) }
            if (on && (severalFiles || original)) row { pos ->
                SettingsSwitchListItem(
                    checked = original,
                    onCheckedChange = onOriginal,
                    icon = { Icon(Icons.Rounded.RemoveModerator, contentDescription = null) },
                    label = stringResource(
                        when {
                            !severalFiles -> R.string.local_filter_original_now
                            book -> R.string.local_filter_original_part
                            else -> R.string.local_filter_original_file
                        }
                    ),
                    description = stringResource(
                        when {
                            !severalFiles -> R.string.local_filter_original_now_hint
                            book -> R.string.local_filter_original_part_hint
                            else -> R.string.local_filter_original_file_hint
                        }
                    ),
                    index = pos.index,
                    count = pos.count
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.common_done))
        }
    }
}

/** In the transcript's place while a part has no words to show. */
@Composable
internal fun BookWordsPanel(filter: BookFilter, episodeId: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val book = filter.show.kindEnum == LocalKind.AUDIOBOOK
    val oneFile = filter.parts.size == 1
    val part = filter.parts[episodeId]
    val noWords = stringResource(
        when {
            !book -> R.string.local_filter_read_none_file
            oneFile -> R.string.local_filter_read_none_book
            else -> R.string.local_filter_read_none_part
        }
    )
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Rounded.Subtitles,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(40.dp)
        )
        Spacer(Modifier.height(16.dp))
        when {
            !filter.on -> PanelText(
                stringResource(R.string.local_filter_read_title),
                stringResource(if (book) R.string.local_filter_read_text_book else R.string.local_filter_read_text_files)
            ) {
                Button(onClick = { LocalFilter.turnOn(context, listOf(filter.show.origin), WordsUse.READ_ALONG) }) {
                    Text(stringResource(R.string.local_filter_read_get))
                }
            }
            part == PartFilter.FAILED -> PanelText(noWords, stringResource(R.string.local_filter_read_failed)) {
                FilledTonalButton(onClick = { LocalFilter.tryAgain(context, episodeId) }) {
                    Text(stringResource(R.string.local_filter_try_again))
                }
            }
            part == PartFilter.DONE -> PanelText(noWords, stringResource(R.string.local_filter_read_empty))
            else -> PanelText(stringResource(R.string.local_filter_read_not_yet), filter.stateText()) {
                filter.action()?.takeIf { filter.state !is BookFilterState.Failed }?.let { (label, act) ->
                    FilledTonalButton(onClick = act) { Text(label) }
                }
            }
        }
    }
}

@Composable
private fun PanelText(title: String, text: String, button: @Composable () -> Unit = {}) {
    Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    Spacer(Modifier.height(8.dp))
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
    Spacer(Modifier.height(20.dp))
    button()
}
