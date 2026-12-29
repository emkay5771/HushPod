package app.hushpod.ui.websync

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.hushpod.api.sync.websync.WebSyncManager

/** The code from a link opened outside the app, until the listening screen shows it. Never saved to disk. */
object PendingBrowserLink {
    var code by mutableStateOf<WebSyncManager.QrPayload?>(null)
}
