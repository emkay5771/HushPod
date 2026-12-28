package app.hushpod.ui.websync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.hushpod.R

/**
 * Material 3 bottom sheet shown on the primary Android phone after scanning a browser's QR code.
 * Displays the browser's friendly name (e.g., "Chrome on Mac") and the 6-digit code to type into the browser.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebSyncPairingApprovalSheet(
    browserName: String,
    pairingCode: String?,
    busy: Boolean,
    onApprove: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = if (pairingCode == null) {
                    stringResource(R.string.web_sync_link_title, browserName)
                } else {
                    stringResource(R.string.web_sync_pairing_code_label)
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            if (pairingCode == null) {
                Text(
                    text = stringResource(R.string.web_sync_link_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.web_sync_cancel))
                    }
                    Button(onClick = onApprove, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.web_sync_link_action))
                    }
                }
            } else {
                val formatted = if (pairingCode.length == 6) {
                    "${pairingCode.substring(0, 3)} ${pairingCode.substring(3, 6)}"
                } else {
                    pairingCode
                }
                Text(
                    text = formatted,
                    style = MaterialTheme.typography.displaySmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(R.string.web_sync_code_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.web_sync_done))
                }
            }
        }
    }
}
