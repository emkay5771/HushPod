package app.hushpod.ui.websync

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hushpod.BuildConfig
import app.hushpod.LISTEN_ADDRESS
import app.hushpod.R
import app.hushpod.api.sync.websync.WebSyncCrypto
import app.hushpod.api.sync.websync.WebSyncKeyStore
import app.hushpod.api.sync.websync.WebSyncManager
import app.hushpod.api.sync.websync.WebSyncStatus
import app.hushpod.api.sync.websync.WebSyncWorker
import app.hushpod.billing.HushPodPlusBadge
import app.hushpod.ui.qr.QrScanResult
import app.hushpod.ui.qr.rememberQrScanner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class ShownKey(val key: String, val isNew: Boolean)

/** Listening on a computer: linking browsers and keeping them up to date. Only in builds with the cloud enabled. */
@Composable
fun WebSyncSettingsSection(
    modifier: Modifier = Modifier,
    otherSyncEnabled: Boolean = false,
    otherSyncSignedIn: Boolean = false,
    onTurnOffOtherSync: () -> Unit = {},
) {
    if (!BuildConfig.HUSHCAST_CLOUD_ENABLED) return
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        WebSyncCard(
            otherSyncEnabled = otherSyncEnabled,
            otherSyncSignedIn = otherSyncSignedIn,
            onTurnOffOtherSync = onTurnOffOtherSync,
        )
    }
}

@Composable
private fun WebSyncCard(
    otherSyncEnabled: Boolean,
    otherSyncSignedIn: Boolean,
    onTurnOffOtherSync: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyStore = remember(context) { WebSyncKeyStore(context) }
    val manager = remember(context) { WebSyncManager(context, keyStore) }

    var isOn by remember { mutableStateOf(keyStore.isOn) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    var shownKey by remember { mutableStateOf<ShownKey?>(null) }
    var browsers by remember { mutableStateOf<List<WebSyncManager.LinkedBrowser>?>(null) }
    var pasting by remember { mutableStateOf(false) }
    var pendingLink by remember { mutableStateOf<WebSyncManager.QrPayload?>(null) }
    var recovering by remember { mutableStateOf(false) }
    var confirmingOff by remember { mutableStateOf(false) }
    var afterSwitch by remember { mutableStateOf<(() -> Unit)?>(null) }
    var askAboutKey by remember { mutableStateOf(false) }

    /** Runs one action at a time. */
    fun run(after: () -> Unit = {}, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            try {
                action()
            } finally {
                busy = false
            }
            after()
        }
    }

    fun turnOn(next: () -> Unit) {
        run(after = { if (isOn) next() }) {
            when (val result = manager.enable()) {
                is WebSyncManager.EnableResult.On -> isOn = true
                is WebSyncManager.EnableResult.Failed -> {
                    pendingLink = null
                    message = when (result.problem) {
                        WebSyncManager.EnableProblem.UNREADABLE_KEY -> R.string.web_sync_error_key_unreadable
                        WebSyncManager.EnableProblem.NO_PLAN -> R.string.web_sync_error_plan
                        WebSyncManager.EnableProblem.FAILED -> R.string.web_sync_error_connection
                    }
                }
            }
        }
    }

    /** Turns listening on first if it's off, asking about the other sync when that one is in use. */
    fun whenOn(next: () -> Unit) {
        when {
            isOn -> next()
            otherSyncEnabled && otherSyncSignedIn -> afterSwitch = next
            else -> {
                if (otherSyncEnabled) onTurnOffOtherSync()
                turnOn(next)
            }
        }
    }

    val scan = rememberQrScanner { result ->
        when (result) {
            is QrScanResult.Found -> {
                pendingLink = WebSyncManager.parseQrPayload(result.text)
                message = if (pendingLink == null) R.string.web_sync_error_code else null
            }
            is QrScanResult.Unavailable -> {
                message = R.string.web_sync_error_scanner
                pasting = true
            }
            QrScanResult.Cancelled -> Unit
        }
    }

    val showKey = rememberScreenLockCheck {
        val secret = keyStore.loadAccountSecret()
        if (secret != null) shownKey = ShownKey(WebSyncCrypto.encodeRecoveryKey(secret), isNew = false)
        else message = R.string.web_sync_error_key_unreadable
    }

    LaunchedEffect(PendingBrowserLink.code) {
        pendingLink = PendingBrowserLink.code ?: return@LaunchedEffect
        PendingBrowserLink.code = null
    }

    LaunchedEffect(isOn, pendingLink) {
        if (isOn && pendingLink == null) manager.linkedBrowsers()?.let { browsers = it }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Computer,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                HushPodPlusBadge(label = stringResource(R.string.billing_plus_badge))
            }
            Text(
                text = stringResource(R.string.web_sync_subtitle),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = stringResource(R.string.web_sync_scan_message, LISTEN_ADDRESS),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = { whenOn(scan) }) {
                Icon(
                    imageVector = Icons.Rounded.QrCodeScanner,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.web_sync_scan))
            }
            TextButton(enabled = !busy, onClick = { pasting = true }) {
                Text(stringResource(R.string.web_sync_paste_action))
            }

            if (isOn) {
                if (otherSyncEnabled) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.web_sync_status_other),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            FilledTonalButton(
                                enabled = !busy,
                                onClick = {
                                    onTurnOffOtherSync()
                                    keyStore.lastSyncStatus = WebSyncStatus.WAITING
                                    WebSyncWorker.enqueueNow(context)
                                },
                            ) {
                                Text(stringResource(R.string.web_sync_resume_switch))
                            }
                        }
                    }
                } else {
                    SyncStatus(keyStore)
                }
                browsers?.let { list ->
                    Text(stringResource(R.string.web_sync_devices), style = MaterialTheme.typography.titleSmall)
                    if (list.isEmpty()) {
                        Text(
                            stringResource(R.string.web_sync_devices_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    list.forEach { browser ->
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = browser.name.ifBlank { stringResource(R.string.web_sync_browser) },
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                enabled = !busy,
                                onClick = {
                                    run {
                                        if (manager.unlink(browser.id)) browsers = manager.linkedBrowsers() ?: (list - browser)
                                        else message = R.string.web_sync_error_connection
                                    }
                                },
                            ) { Text(stringResource(R.string.web_sync_unlink)) }
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(enabled = !busy && !otherSyncEnabled, onClick = { WebSyncWorker.enqueueNow(context) }) {
                        Text(stringResource(R.string.web_sync_sync_now))
                    }
                    TextButton(enabled = !busy, onClick = showKey) {
                        Text(stringResource(R.string.web_sync_recovery_key))
                    }
                    TextButton(enabled = !busy, onClick = { confirmingOff = true }) {
                        Text(stringResource(R.string.web_sync_turn_off))
                    }
                }
            }

            // Also offered while on, for a phone whose own saved key can't be read any more.
            if (!isOn || message == R.string.web_sync_error_key_unreadable) {
                TextButton(enabled = !busy, onClick = { recovering = true }) {
                    Text(stringResource(R.string.web_sync_recover))
                }
            }
            message?.let {
                Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }

    shownKey?.let { shown ->
        RecoveryKeyDialog(
            recoveryKey = shown.key,
            isNew = shown.isNew,
            onSaved = {
                keyStore.recoveryKeySaved = true
                shownKey = null
            },
            onLater = { shownKey = null },
        )
    }

    if (recovering) {
        RecoverAccountDialog(
            manager = manager,
            onRecovered = { key ->
                recovering = false
                message = null
                isOn = true
                shownKey = ShownKey(key, isNew = true)
            },
            onDismiss = { recovering = false },
        )
    }

    if (askAboutKey) RecoveryKeyReminder()

    afterSwitch?.let { next ->
        AlertDialog(
            onDismissRequest = { afterSwitch = null },
            title = { Text(stringResource(R.string.sync_switch_to_web_title)) },
            text = { Text(stringResource(R.string.sync_switch_to_web_message)) },
            confirmButton = {
                Button(onClick = {
                    afterSwitch = null
                    onTurnOffOtherSync()
                    turnOn(next)
                }) { Text(stringResource(R.string.sync_switch_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { afterSwitch = null }) { Text(stringResource(R.string.web_sync_cancel)) }
            },
        )
    }

    if (confirmingOff) {
        AlertDialog(
            onDismissRequest = { confirmingOff = false },
            title = { Text(stringResource(R.string.web_sync_turn_off)) },
            text = { Text(stringResource(R.string.web_sync_turn_off_message)) },
            confirmButton = {
                Button(onClick = {
                    confirmingOff = false
                    run {
                        if (manager.turnOff()) {
                            isOn = false
                            browsers = null
                        } else {
                            message = R.string.web_sync_turn_off_failed
                        }
                    }
                }) { Text(stringResource(R.string.web_sync_turn_off)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingOff = false }) { Text(stringResource(R.string.web_sync_cancel)) }
            },
        )
    }

    if (pasting) {
        PasteCodeDialog(
            onCode = {
                pasting = false
                message = null
                pendingLink = it
            },
            onDismiss = { pasting = false },
        )
    }

    pendingLink?.let { qr ->
        var browserName by remember(qr) { mutableStateOf("") }
        var pairingCode by remember(qr) { mutableStateOf<String?>(null) }
        LaunchedEffect(qr) { manager.browserName(qr)?.let { browserName = it } }
        WebSyncPairingApprovalSheet(
            browserName = browserName.ifBlank { stringResource(R.string.web_sync_browser) },
            pairingCode = pairingCode,
            busy = busy,
            onApprove = {
                whenOn {
                    run {
                        val result = manager.approveBrowser(qr)
                        pairingCode = result.pairingCode
                        if (result.pairingCode == null) {
                            message = if (result.expired) R.string.web_sync_error_code_expired else R.string.web_sync_error_connection
                            pendingLink = null
                        }
                    }
                }
            },
            onDismiss = {
                pendingLink = null
                if (pairingCode != null) askAboutKey = true
            },
        )
    }
}

@Composable
private fun SyncStatus(keyStore: WebSyncKeyStore) {
    var status by remember { mutableStateOf(keyStore.lastSyncStatus) }
    var lastSyncAt by remember { mutableLongStateOf(keyStore.lastSyncAtMs) }
    LaunchedEffect(keyStore) {
        while (true) {
            status = keyStore.lastSyncStatus
            lastSyncAt = keyStore.lastSyncAtMs
            delay(3_000)
        }
    }
    val text = when (status) {
        WebSyncStatus.WAITING -> stringResource(R.string.web_sync_status_waiting)
        WebSyncStatus.OK -> stringResource(
            R.string.web_sync_status_synced,
            DateUtils.getRelativeTimeSpanString(lastSyncAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
        )
        WebSyncStatus.FAILED -> stringResource(R.string.web_sync_status_failed)
        WebSyncStatus.NO_PLAN -> stringResource(R.string.web_sync_error_plan)
        WebSyncStatus.OTHER_SYNC_ON -> stringResource(R.string.web_sync_status_other)
    }
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun PasteCodeDialog(onCode: (WebSyncManager.QrPayload) -> Unit, onDismiss: () -> Unit) {
    var pasted by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.web_sync_link_browser)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.web_sync_paste_message, LISTEN_ADDRESS))
                OutlinedTextField(
                    value = pasted,
                    onValueChange = {
                        pasted = it
                        wrong = false
                    },
                    label = { Text(stringResource(R.string.web_sync_paste_label)) },
                    singleLine = true,
                    isError = wrong,
                    supportingText = if (wrong) {
                        { Text(stringResource(R.string.web_sync_error_code)) }
                    } else {
                        null
                    },
                )
            }
        },
        confirmButton = {
            Button(enabled = pasted.isNotBlank(), onClick = {
                val code = WebSyncManager.parseQrPayload(pasted)
                if (code != null) onCode(code) else wrong = true
            }) { Text(stringResource(R.string.web_sync_continue)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.web_sync_cancel)) } },
    )
}
