package app.hushpod.ui.route.settings.pane

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.route.settings.SettingsPaneKey
import app.hushpod.ui.websync.WebSyncSettingsSection
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@kotlinx.parcelize.Parcelize
@Serializable
class SettingsListenKey : SettingsPaneKey()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsListenPane(
    navigationIcon: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    val sync = LocalSettingsRepository.current.sync
    val otherSyncEnabled by sync.enable.collectAsState(false)
    val otherSyncAuth by sync.auth.collectAsState("")

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                navigationIcon = navigationIcon,
                title = { Text(stringResource(R.string.web_sync_title)) }
            )
        }
    ) { padding ->
        WebSyncSettingsSection(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            otherSyncEnabled = otherSyncEnabled,
            otherSyncSignedIn = otherSyncAuth.isNotEmpty(),
            onTurnOffOtherSync = { scope.launch { sync.setEnable(false) } }
        )
    }
}
