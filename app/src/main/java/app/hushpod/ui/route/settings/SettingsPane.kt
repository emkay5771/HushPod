package app.hushpod.ui.route.settings

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import app.hushpod.ui.component.common.BackButton
import app.hushpod.ui.navigation.OpmlImporting
import app.hushpod.ui.navigation.Restore
import app.hushpod.ui.route.settings.pane.SettingsAndroidAutoKey
import app.hushpod.ui.route.settings.pane.SettingsAndroidAutoPane
import app.hushpod.ui.route.settings.pane.SettingsAppearanceKey
import app.hushpod.ui.route.settings.pane.SettingsAppearancePane
import app.hushpod.ui.route.settings.pane.SettingsBackgroundActivityKey
import app.hushpod.ui.route.settings.pane.SettingsBackgroundActivityPane
import app.hushpod.ui.route.settings.pane.SettingsDatabaseKey
import app.hushpod.ui.route.settings.pane.SettingsDatabasePane
import app.hushpod.ui.route.settings.pane.SettingsDebugKey
import app.hushpod.ui.route.settings.pane.SettingsDebugPane
import app.hushpod.ui.route.settings.pane.SettingsDownloadsAndStorageKey
import app.hushpod.ui.route.settings.pane.SettingsDownloadsAndStoragePane
import app.hushpod.ui.route.settings.pane.SettingsHushCastKey
import app.hushpod.ui.route.settings.pane.SettingsHushCastPane
import app.hushpod.ui.route.settings.pane.SettingsPlaybackKey
import app.hushpod.ui.route.settings.pane.SettingsPlaybackPane
import app.hushpod.ui.route.settings.pane.SettingsPrivacyKey
import app.hushpod.ui.route.settings.pane.SettingsPrivacyPane
import app.hushpod.ui.route.settings.pane.SettingsScannerKey
import app.hushpod.ui.route.settings.pane.SettingsScannerPane
import app.hushpod.ui.route.settings.pane.SettingsLayoutKey
import app.hushpod.ui.route.settings.pane.SettingsLayoutPane
import app.hushpod.ui.route.settings.pane.SettingsListenKey
import app.hushpod.ui.route.settings.pane.SettingsListenPane
import app.hushpod.ui.route.settings.pane.SettingsSynchronizationKey
import app.hushpod.ui.route.settings.pane.SettingsSynchronizationPane
import kotlinx.serialization.Serializable

@Serializable
abstract class SettingsPaneKey : android.os.Parcelable

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun SettingsPane(
    showBackButton: Boolean,

    contentKey: SettingsPaneKey,
    backStack: NavBackStack<NavKey>,

    onClose: () -> Unit,
    /** Opens another settings pane on top of this one (Back returns here). */
    onOpenPane: (SettingsPaneKey) -> Unit = {},
    /** Back to the previous settings pane (the toolbar's back arrow on a sub-pane). */
    onBack: () -> Unit = onClose
) {
    @Composable
    fun NavigationIcon() {
        if(showBackButton) BackButton {
            onClose()
        }
    }

    when(contentKey) {
        is SettingsDatabaseKey -> {
            SettingsDatabasePane(
                navigationIcon = {
                    NavigationIcon()
                },

                onRestore = {
                    onClose()
                    backStack.add(Restore)
                },
                onOpmlImport = {
                    onClose()
                    backStack.add(OpmlImporting())
                }
            )
        }

        is SettingsAppearanceKey -> {
            val isHub = contentKey.section == app.hushpod.ui.route.settings.pane.AppearanceSettingsSection.HUB
            SettingsAppearancePane(
                section = contentKey.section,
                navigationIcon = {
                    if (!isHub) {
                        BackButton { onBack() }
                    } else {
                        NavigationIcon()
                    }
                },
                onNavigate = { onOpenPane(it) }
            )
        }

        is SettingsLayoutKey -> {
            SettingsLayoutPane(
                navigationIcon = {
                    NavigationIcon()
                }
            )
        }

        is SettingsHushCastKey -> {
            val isHub = contentKey.section == app.hushpod.ui.route.settings.pane.HushCastSettingsSection.HUB
            SettingsHushCastPane(
                section = contentKey.section,
                navigationIcon = {
                    if (!isHub) {
                        BackButton { onBack() }
                    } else {
                        NavigationIcon()
                    }
                },
                onNavigate = { key -> onOpenPane(key) }
            )
        }

        is SettingsScannerKey -> {
            SettingsScannerPane(
                navigationIcon = {
                    NavigationIcon()
                }
            )
        }

        is SettingsPlaybackKey -> {
            SettingsPlaybackPane(
                navigationIcon = {
                    NavigationIcon()
                }
            )
        }

        is SettingsAndroidAutoKey -> {
            SettingsAndroidAutoPane(
                navigationIcon = {
                    NavigationIcon()
                }
            )
        }

        is SettingsBackgroundActivityKey -> {
            SettingsBackgroundActivityPane(
                navigationIcon = {
                    NavigationIcon()
                }
            )
        }

        is SettingsDownloadsAndStorageKey -> {
            SettingsDownloadsAndStoragePane(
                navigationIcon = {
                    NavigationIcon()
                }
            )
        }

        is SettingsListenKey -> {
            SettingsListenPane(
                navigationIcon = {
                    NavigationIcon()
                }
            )
        }

        is SettingsSynchronizationKey -> {
            SettingsSynchronizationPane(
                navigationIcon = {
                    NavigationIcon()
                }
            )
        }

        is SettingsPrivacyKey -> {
            SettingsPrivacyPane(
                navigationIcon = {
                    NavigationIcon()
                }
            )
        }

        is SettingsDebugKey -> {
            SettingsDebugPane(
                navigationIcon = {
                    NavigationIcon()
                }
            )
        }

        else -> throw Exception("Unknown instance of SettingsPaneKey")
    }
}