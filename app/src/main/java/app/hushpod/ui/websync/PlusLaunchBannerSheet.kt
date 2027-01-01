package app.hushpod.ui.websync

import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hushpod.LISTEN_ADDRESS
import app.hushpod.R
import app.hushpod.api.sync.websync.WebSyncKeyStore
import app.hushpod.billing.HushCastBillingGraph
import app.hushpod.billing.HushCastCloudFeature
import app.hushpod.billing.PaywallSheet
import app.hushpod.billing.useCloudAfterPurchase
import app.hushpod.ui.helper.LocalSettingsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class PlusSheet { LAUNCH, PLANS, LISTEN }

/**
 * Shows each of these once: what Plus is, to people without a plan, and after buying it, how to listen
 * on the computer. [quiet] is false while something else has the screen, such as the setup wizard.
 */
@Composable
fun PlusAnnouncements(quiet: Boolean, onOpenListen: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = LocalSettingsRepository.current.hushCast
    val entitlements = remember(context) { HushCastBillingGraph.entitlementRepository(context) }
    val launchPending by settings.plusLaunchPending.collectAsState(initial = false)
    val listenPending by settings.listenOfferPending.collectAsState(initial = false)
    val planWaiting by settings.planWaiting.collectAsState(initial = false)
    val entitlement by entitlements.entitlementState.collectAsState()

    // A payment that cleared later turns the plan on without the plans sheet being open.
    LaunchedEffect(planWaiting, entitlement.hasPlan) {
        if (planWaiting && entitlement.hasPlan) {
            useCloudAfterPurchase(context)
            settings.offerListening()
        }
    }

    // Another sheet, a dialog or a permission question takes the focus away from this window.
    val nothingOpen = quiet && LocalWindowInfo.current.isWindowFocused
    var open by remember { mutableStateOf<PlusSheet?>(null) }

    LaunchedEffect(launchPending, listenPending, nothingOpen) {
        if (open != null || !nothingOpen) return@LaunchedEffect
        delay(SETTLE_MS)
        when {
            listenPending -> if (WebSyncKeyStore(context).isOn) settings.finishListenOffer() else open = PlusSheet.LISTEN
            launchPending -> {
                val plan = entitlements.refreshEntitlement().getOrNull() ?: return@LaunchedEffect
                if (plan.hasPlan) settings.finishPlusLaunch() else open = PlusSheet.LAUNCH
            }
        }
    }

    when (open) {
        PlusSheet.LAUNCH -> PlusLaunchBannerSheet(
            onSeePlans = {
                scope.launch { settings.finishPlusLaunch() }
                open = PlusSheet.PLANS
            },
            onDismiss = {
                scope.launch { settings.finishPlusLaunch() }
                open = null
            },
        )
        PlusSheet.PLANS -> PaywallSheet(visible = true, onDismiss = { open = null })
        PlusSheet.LISTEN -> ListenOfferSheet(
            onStart = {
                scope.launch { settings.finishListenOffer() }
                open = null
                onOpenListen()
            },
            onDismiss = {
                scope.launch { settings.finishListenOffer() }
                open = null
            },
        )
        null -> Unit
    }
}

private const val SETTLE_MS = 1_500L

@Composable
fun PlusLaunchBannerSheet(
    onSeePlans: () -> Unit,
    onDismiss: () -> Unit,
    title: String = stringResource(R.string.plus_launch_title),
) {
    AnnouncementSheet(
        title = title,
        message = stringResource(R.string.plus_launch_message),
        action = stringResource(R.string.plus_launch_cta),
        onAction = onSeePlans,
        onDismiss = onDismiss,
    ) {
        PlusPoints()
    }
}

@Composable
private fun PlusPoints() {
    AnnouncementPoint(Icons.Rounded.Subtitles, stringResource(R.string.plus_launch_read))
    AnnouncementPoint(Icons.Rounded.Computer, stringResource(R.string.plus_launch_listen))
    AnnouncementPoint(Icons.Rounded.Bolt, stringResource(R.string.plus_launch_cloud))
    AnnouncementPoint(Icons.Rounded.Palette, stringResource(R.string.plus_launch_looks))
    AnnouncementPoint(Icons.Rounded.MusicNote, stringResource(R.string.plus_launch_sounds))
}

/** For a version without plans of its own: what Plus adds, and that it's in the Google Play version. */
@Composable
fun PlusOnPlaySheet(onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    AnnouncementSheet(
        title = "HushPod Plus",
        message = stringResource(R.string.plus_on_play_message),
        action = stringResource(R.string.plus_on_play_open),
        onAction = {
            // A phone without a browser or the Play Store has nothing to open it with.
            runCatching { uriHandler.openUri(PLAY_LISTING) }
            onDismiss()
        },
        onDismiss = onDismiss,
    ) {
        PlusPoints()
        Text(
            stringResource(R.string.plus_on_play_move, stringResource(R.string.route_settings_database_and_backup)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private const val PLAY_LISTING = "https://play.google.com/store/apps/details?id=app.hushpod"

/** What Plus adds, and then the plans. For someone who tapped something that comes with Plus. */
@Composable
fun PlusOfferSheet(onDismiss: () -> Unit) {
    var showPlans by remember { mutableStateOf(HushCastCloudFeature.plusOnlyOnPlay) }
    if (showPlans) {
        PaywallSheet(visible = true, onDismiss = onDismiss)
    } else {
        PlusLaunchBannerSheet(
            onSeePlans = { showPlans = true },
            onDismiss = onDismiss,
            title = "HushPod Plus",
        )
    }
}

@Composable
private fun ListenOfferSheet(onStart: () -> Unit, onDismiss: () -> Unit) {
    AnnouncementSheet(
        title = stringResource(R.string.web_sync_title),
        message = stringResource(R.string.listen_offer_message, LISTEN_ADDRESS),
        action = stringResource(R.string.listen_offer_action),
        onAction = onStart,
        onDismiss = onDismiss,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AnnouncementSheet(
    title: String,
    message: String,
    action: String,
    onAction: () -> Unit,
    onDismiss: () -> Unit,
    points: @Composable () -> Unit = {},
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            points()
            Button(onClick = onAction, modifier = Modifier.fillMaxWidth()) { Text(action) }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.plus_launch_dismiss))
            }
        }
    }
}

@Composable
private fun AnnouncementPoint(icon: ImageVector, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}
