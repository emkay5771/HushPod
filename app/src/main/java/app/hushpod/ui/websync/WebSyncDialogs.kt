package app.hushpod.ui.websync

import android.app.Activity
import android.app.KeyguardManager
import android.content.ClipData
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import app.hushpod.R
import app.hushpod.api.sync.websync.WebSyncCrypto
import app.hushpod.api.sync.websync.WebSyncKeyStore
import app.hushpod.api.sync.websync.WebSyncManager
import app.hushpod.api.sync.websync.WebSyncRecovery
import app.hushpod.api.sync.websync.mayRemindAboutRecoveryKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shows the recovery key. It's marked as saved only when the user says so. */
@Composable
fun RecoveryKeyDialog(recoveryKey: String, isNew: Boolean, onSaved: () -> Unit, onLater: () -> Unit) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onLater,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(stringResource(R.string.web_sync_recovery_key_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(
                        if (isNew) R.string.web_sync_recovery_key_new_message else R.string.web_sync_recovery_key_message,
                    ),
                )
                SelectionContainer {
                    Text(recoveryKey, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface)
                }
                TextButton(onClick = {
                    val clip = ClipData.newPlainText("", recoveryKey).apply {
                        // Keeps the key out of the keyboard's and the system's clipboard previews.
                        description.extras = android.os.PersistableBundle().apply {
                            putBoolean("android.content.extra.IS_SENSITIVE", true)
                        }
                    }
                    scope.launch { clipboard.setClipEntry(ClipEntry(clip)) }
                }) {
                    Text(stringResource(R.string.web_sync_copy))
                }
            }
        },
        confirmButton = { Button(onClick = onSaved) { Text(stringResource(R.string.web_sync_key_saved)) } },
        dismissButton = { TextButton(onClick = onLater) { Text(stringResource(R.string.web_sync_later)) } },
    )
}

/**
 * Once a browser is linked, asks when the app opens until the recovery key is saved. After "Later",
 * it waits a few days before asking again.
 * The key itself shows only after the phone's screen lock.
 */
@Composable
fun RecoveryKeyReminder() {
    val context = LocalContext.current
    val keyStore = remember(context) { WebSyncKeyStore(context) }
    var asking by remember { mutableStateOf(false) }
    var recoveryKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        asking = withContext(Dispatchers.IO) {
            keyStore.isOn && keyStore.recoveryKeyDue && !keyStore.recoveryKeySaved &&
                mayRemindAboutRecoveryKey(keyStore.recoveryKeyLaterAtMs, System.currentTimeMillis()) &&
                keyStore.loadAccountSecret() != null
        }
    }
    val later = {
        keyStore.recoveryKeyLaterAtMs = System.currentTimeMillis()
        asking = false
        recoveryKey = null
    }
    val showKey = rememberScreenLockCheck {
        recoveryKey = keyStore.loadAccountSecret()?.let(WebSyncCrypto::encodeRecoveryKey)
        asking = false
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = later,
            title = { Text(stringResource(R.string.web_sync_recovery_key_title)) },
            text = { Text(stringResource(R.string.web_sync_recovery_key_message)) },
            confirmButton = { Button(onClick = showKey) { Text(stringResource(R.string.web_sync_show_key)) } },
            dismissButton = { TextButton(onClick = later) { Text(stringResource(R.string.web_sync_later)) } },
        )
    }
    recoveryKey?.let { key ->
        RecoveryKeyDialog(
            recoveryKey = key,
            isNew = false,
            onSaved = {
                keyStore.recoveryKeySaved = true
                recoveryKey = null
            },
            onLater = later,
        )
    }
}

/** Returns a function that asks for the phone's screen lock, if it has one, and then runs [onConfirmed]. */
@Composable
fun rememberScreenLockCheck(onConfirmed: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val title = stringResource(R.string.web_sync_recovery_key)
    val confirmed by rememberUpdatedState(onConfirmed)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) confirmed()
    }
    return {
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        @Suppress("DEPRECATION")
        val ask = if (keyguard.isDeviceSecure) keyguard.createConfirmDeviceCredentialIntent(title, null) else null
        if (ask != null) launcher.launch(ask) else confirmed()
    }
}

/** Moves the account from a lost phone to this one. */
@Composable
fun RecoverAccountDialog(manager: WebSyncManager, onRecovered: (newKey: String) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var typed by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<WebSyncRecovery.Problem?>(null) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(stringResource(R.string.web_sync_recover)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.web_sync_recover_message))
                OutlinedTextField(
                    value = typed,
                    onValueChange = {
                        typed = it
                        problem = null
                    },
                    enabled = !busy,
                    label = { Text(stringResource(R.string.web_sync_recovery_key)) },
                    isError = problem != null,
                    supportingText = problem?.let { { Text(stringResource(it.message)) } },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier,
                )
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && typed.isNotBlank(),
                onClick = {
                    busy = true
                    scope.launch {
                        when (val result = manager.recover(typed.trim())) {
                            is WebSyncRecovery.Outcome.Recovered -> onRecovered(result.recoveryKey)
                            is WebSyncRecovery.Outcome.Failed -> problem = result.problem
                        }
                        busy = false
                    }
                },
            ) { Text(stringResource(R.string.web_sync_recover_action)) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.web_sync_cancel)) }
        },
    )
}

private val WebSyncRecovery.Problem.message: Int
    get() = when (this) {
        WebSyncRecovery.Problem.KEY_FORMAT -> R.string.web_sync_error_key_format
        WebSyncRecovery.Problem.KEY_NOT_FOUND -> R.string.web_sync_error_key_not_found
        WebSyncRecovery.Problem.TWO_PLANS -> R.string.web_sync_error_two_plans
        WebSyncRecovery.Problem.SCAN_RUNNING -> R.string.web_sync_error_scan_running
        WebSyncRecovery.Problem.TOO_MANY_TRIES -> R.string.web_sync_error_too_many
        WebSyncRecovery.Problem.CONNECTION, WebSyncRecovery.Problem.SERVER -> R.string.web_sync_error_connection
    }
