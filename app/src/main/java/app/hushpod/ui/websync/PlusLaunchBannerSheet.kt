package app.hushpod.ui.websync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * One-time, dismissible launch announcement sheet shown to existing users
 * when paid plans (Lite / Standard / Pro) and Web Sync go live.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlusLaunchBannerSheet(
    onSeePlans: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "NEW IN HUSHPOD",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Cloud scans, better chapters & Web Sync are here",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Free on-device filtering isn't going anywhere. If you want faster cloud scans, better chapters, and an encrypted web player, paid plans are now live.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "• Cloud scans & better chapters — filter episodes fast without draining your battery (Lite · Standard · Pro).",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "• Encrypted Web Sync — scan a QR code to listen on your computer with the same ad skips, bleeps, and follow-along transcripts.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "• Free stays free — on-device filtering and gpodder/Nextcloud sync remain free.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Button(
                onClick = onSeePlans,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("See plans")
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Not now")
            }
        }
    }
}
