package app.hushpod.ui.share

import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.automute.storage.AutoMuteDao
import app.hushpod.ui.component.common.ConnectedSingleChoiceGroup
import app.hushpod.ui.component.settings.SegmentedButtonLabel
import app.hushpod.ui.component.settings.SettingsSwitchListItem
import app.hushpod.ui.dialog.ShimmerAsyncImage
import app.hushpod.ui.helper.LocalDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId

private val CardShape = RoundedCornerShape(16.dp)
private const val CARD_RATIO = ShareCardCanvas.WIDTH.toFloat() / ShareCardCanvas.HEIGHT

// ---- Time saved ----

/** The button on the Time saved page. */
@Composable
internal fun ShareTimeSavedButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
    ) {
        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.card_saved_share))
    }
}

/** The covers for the podcasts at [origins]. Ones that aren't on the phone anymore are missing. */
@Composable
internal fun rememberPodcastCovers(origins: List<String>): Map<String, String> {
    val db = LocalDatabase.current
    val covers by produceState(emptyMap<String, String>(), db, origins) {
        value = withContext(Dispatchers.IO) {
            origins.mapNotNull { origin ->
                db.podcasts().getSync(origin)?.imageUrl?.takeIf { it.isNotBlank() }?.let { origin to it }
            }.toMap()
        }
    }
    return covers
}

/** The cover at the start of a row in the podcast list. */
@Composable
internal fun TimeSavedCover(imageUrl: String?) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center
    ) {
        if (imageUrl == null) {
            Icon(
                Icons.Rounded.Podcasts,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        } else {
            ShimmerAsyncImage(
                model = imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                targetSizePx = 128,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/** Pick a month or a year, look at the card, and share it. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TimeSavedShareSheet(dao: AutoMuteDao, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val db = LocalDatabase.current
    val locale = LocalConfiguration.current.locales[0]
    val scope = rememberCoroutineScope()

    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val thisMonth = YearMonth.from(today)
    val firstMonth by produceState(thisMonth) {
        dao.firstReclaimedAt()?.let { first ->
            value = minOf(YearMonth.from(Instant.ofEpochMilli(first).atZone(zone)), thisMonth)
        }
    }

    var monthText by rememberSaveable { mutableStateOf(thisMonth.toString()) }
    val month = remember(monthText) { YearMonth.parse(monthText) }
    var wholeYear by rememberSaveable { mutableStateOf(false) }
    var showPodcasts by rememberSaveable { mutableStateOf(false) }
    val period = remember(month, wholeYear) {
        if (wholeYear) TimeSavedPeriod.WholeYear(Year.of(month.year)) else TimeSavedPeriod.Month(month)
    }
    val title = remember(period, locale) { period.title(locale) }

    var content by remember { mutableStateOf<TimeSavedCardContent?>(null) }
    var card by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(period) {
        content = withContext(Dispatchers.Default) { loadTimeSavedCard(context, dao, db, period, zone, today) }
    }
    LaunchedEffect(content, showPodcasts) {
        val ready = content ?: return@LaunchedEffect
        card = if (ready.summary.totalMs <= 0L) null else withContext(Dispatchers.Default) {
            TimeSavedCardRenderer.draw(context, ready, showPodcasts)
        }
    }
    val upToDate = content?.summary?.period == period
    val nothingSaved = upToDate && content?.summary?.totalMs == 0L

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.card_saved_share),
                style = MaterialTheme.typography.titleLargeEmphasized,
                modifier = Modifier.fillMaxWidth()
            )

            CardFrame(Modifier.widthIn(max = 260.dp)) {
                val picture = card
                when {
                    nothingSaved -> Text(
                        text = stringResource(R.string.card_saved_nothing, title),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(24.dp)
                    )
                    picture == null -> LoadingIndicator()
                    else -> CardPicture(picture, stringResource(R.string.card_saved_picture, title))
                }
            }

            val step = if (wholeYear) 12L else 1L
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = { monthText = maxOf(month.minusMonths(step), firstMonth).toString() },
                    enabled = if (wholeYear) month.year > firstMonth.year else month > firstMonth
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.card_saved_earlier)
                    )
                }
                ConnectedSingleChoiceGroup(
                    options = listOf(false, true),
                    selected = wholeYear,
                    onSelect = { wholeYear = it },
                    modifier = Modifier.weight(1f)
                ) { year ->
                    SegmentedButtonLabel(if (year) month.year.toString() else month.monthName(locale))
                }
                IconButton(
                    onClick = { monthText = minOf(month.plusMonths(step), thisMonth).toString() },
                    enabled = if (wholeYear) month.year < thisMonth.year else month < thisMonth
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.card_saved_later)
                    )
                }
            }

            SettingsSwitchListItem(
                label = stringResource(R.string.card_saved_show_podcasts),
                description = stringResource(R.string.card_saved_show_podcasts_desc),
                checked = showPodcasts,
                onCheckedChange = { showPodcasts = it }
            )

            val failed = stringResource(R.string.card_failed)
            val chooserTitle = stringResource(R.string.card_saved_share)
            var sharing by remember { mutableStateOf(false) }
            Button(
                onClick = {
                    val ready = content ?: return@Button
                    if (sharing) return@Button
                    sharing = true
                    val withPodcasts = showPodcasts
                    scope.launch {
                        try {
                            // Drawn again from the choices on screen, so a tap during a change never shares the old card.
                            val picture = withContext(Dispatchers.Default) {
                                TimeSavedCardRenderer.draw(context, ready, withPodcasts)
                            }
                            val uri = ShareCardFiles.save(context, picture, "time-saved-${ready.summary.period.firstDay}")
                            if (uri == null) {
                                Toast.makeText(context, failed, Toast.LENGTH_LONG).show()
                            } else {
                                ShareCardFiles.share(context, uri, text = null, subject = null, title = chooserTitle)
                            }
                        } finally {
                            sharing = false
                        }
                    }
                },
                enabled = upToDate && !nothingSaved,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.card_share))
            }
        }
    }
}

// ---- Station ----

internal sealed interface StationCardState {
    data object Drawing : StationCardState
    data class Ready(val bitmap: Bitmap) : StationCardState

    /** The picture couldn't be drawn. The link is still shared. */
    data object Failed : StationCardState
}

internal suspend fun drawStationCard(context: Context, content: StationCardContent): StationCardState =
    withContext(Dispatchers.Default) {
        try {
            StationCardState.Ready(createStationCard(context, content))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            StationCardState.Failed
        }
    }

/** The picture in the station's share sheet. Takes no room if it couldn't be drawn. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun StationCardPreview(state: StationCardState, modifier: Modifier = Modifier) {
    if (state is StationCardState.Failed) return
    CardFrame(modifier.width(172.dp)) {
        Crossfade(targetState = state, label = "station card") { current ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (current is StationCardState.Ready) {
                    CardPicture(current.bitmap, stringResource(R.string.card_station_picture))
                } else {
                    LoadingIndicator()
                }
            }
        }
    }
}

// ---- Shared ----

/** Room for a card in its own shape, so nothing moves when the picture arrives. */
@Composable
private fun CardFrame(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(CARD_RATIO)
            .clip(CardShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
private fun CardPicture(bitmap: Bitmap, description: String) {
    Image(
        bitmap = remember(bitmap) { bitmap.asImageBitmap() },
        contentDescription = description,
        modifier = Modifier.fillMaxSize()
    )
}
