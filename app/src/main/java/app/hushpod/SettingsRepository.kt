package app.hushpod

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.hushpod.ui.theme.AppLook
import app.hushpod.ui.theme.LookSettings
import app.hushpod.ui.theme.LookState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

enum class AppThemeMode {
    AUTO,
    LIGHT,
    DARK
}

/** Background used in dark mode. */
enum class AppDarkThemeStyle {
    DEFAULT,
    DIM,
    AMOLED,
    MIDNIGHT,
    WARM_DARK,
    FOREST
}

/** Background used in light mode. */
enum class AppLightThemeStyle {
    DEFAULT,
    PAPER,
    MIST,
    SAGE
}

enum class AppColorPalette(val seedColorHex: Long) {
    /** Purple. */
    DEFAULT(0xFF6750A4),
    INDIGO(0xFF3F51B5),
    OCEAN(0xFF0277BD),
    TEAL(0xFF00796B),
    EMERALD(0xFF2E7D32),
    AMBER(0xFFEF6C00),
    CORAL(0xFFD84315),
    ROSE(0xFFC2185B),

    // The colors of the ready-made themes; see ui/theme/AppLook.kt.
    GOLD(0xFF7A5200),
    BRICK(0xFFA3341F),
    COPPER(0xFF8A4A22),
    AMBER_GLOW(0xFF805600),

    /** Uses the seed color saved in [SettingsKeys.APPEARANCE_CUSTOM_SEED_COLOR]. */
    CUSTOM(0xFF6750A4)
}

/** How MaterialKolor spreads the seed color across the scheme. */
enum class AppPaletteStyle {
    TONAL,
    VIBRANT,
    EXPRESSIVE,
    NEUTRAL
}

/** Contrast level passed to MaterialKolor (0 = standard). */
enum class AppContrast(val level: Double) {
    STANDARD(0.0),
    MEDIUM(0.5),
    HIGH(1.0)
}

/** Built-in sounds played when an ad is skipped. [WHOOSH] is the default. */
enum class SkipSound { WHOOSH, TWO_NOTE }

enum class SubscriptionsLayout {
    LARGE_GRID,
    SMALL_GRID,
    LIST
}

enum class SubscriptionsSort {
    A_Z,
    RECENTLY_ADDED,
    CUSTOM
}

enum class SubscriptionsBadgeMode {
    UNPLAYED_COUNT,
    LATEST_ONLY,
    OFF
}

enum class AutoAddUpNextMode {
    OFF,
    PLAY_NEXT,
    PLAY_LAST
}

enum class EpisodeSwipeAction(@param:StringRes val labelRes: Int) {
    PLAY_NEXT(R.string.settings_text_swipe_play_next),
    PLAY_LAST(R.string.settings_text_swipe_play_last),
    MARK_PLAYED(R.string.settings_text_swipe_mark_played),
    DOWNLOAD(R.string.settings_text_swipe_download),
    NONE(R.string.settings_text_swipe_none)
}

enum class HeadsetNextAction(@param:StringRes val labelRes: Int) {
    SKIP_FORWARD(R.string.settings_text_headset_skip_forward),
    NEXT_EPISODE(R.string.settings_text_headset_next_episode),
    NEXT_CHAPTER(R.string.settings_text_headset_next_chapter)
}

enum class HeadsetPrevAction(@param:StringRes val labelRes: Int) {
    SKIP_BACK(R.string.settings_text_headset_skip_back),
    PREV_EPISODE(R.string.settings_text_headset_previous_episode)
}

enum class RemainingTimeDisplayMode(@param:StringRes val labelRes: Int) {
    BOTH(R.string.settings_text_playback_remaining_both),
    ADJUSTED(R.string.settings_text_playback_remaining_adjusted),
    RAW(R.string.settings_text_playback_remaining_raw)
}

enum class CarSkipButtonMode {
    EPISODE,
    CHAPTER;

    companion object {
        fun fromRaw(raw: String?): CarSkipButtonMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: EPISODE
    }
}

enum class ScannerLayout(val label: String, val description: String) {
    THUMB_ARC("Thumb-Arc Flywheel", "Weighted corner dial, VFD display & preset bank"),
    JOG("Band & Jog-Wheel", "Horizontal frequency band with rotary jog dial"),
    MODERN("Modern Dock", "Clean Material 3 Expressive card & pill switcher")
}

enum class SwipeQueuePreference(val label: String) {
    ASK("Ask when a station is playing"),
    STATION_NEXT("Play next in current station"),
    UP_NEXT_TOP("Play next in Up Next"),
    UP_NEXT_BOTTOM("Play last in Up Next")
}

enum class PlayerToolbarAction(val label: String) {
    HUSHCAST("HushPod"),
    SPEED("Speed"),
    SLEEP("Sleep timer"),
    TRANSCRIPT("Transcript"),
    FAVORITE("Favorite"),
    DOWNLOAD("Download"),
    GO_TO_PODCAST("Go to podcast"),
    EPISODE_DETAILS("Episode details & notes"),
    MARK_PLAYED("Mark played"),
    ANALYZE("Filter with HushPod")
}

@kotlinx.serialization.Serializable
data class CustomSoundPreset(
    val id: String,
    val name: String,
    val uri: String
)

/**
 * Custom sounds saved before 1.0.26 live only in the single-URI keys
 * [SettingsKeys.HUSHCAST_MUTE_CUSTOM_SOUND_URI] and [SettingsKeys.HUSHCAST_SPONSOR_SKIP_SOUND_URI],
 * which also mean "the selected sound".  These pure helpers put them into the sound list, so the
 * selection keys can later be cleared without losing the sound.
 */
object LegacyCustomSounds {
    const val MUTE_NAME = "Custom Mute Sound"
    const val SKIP_NAME = "Custom Skip Chime"

    fun muteId(uri: String): String = "legacy_mute_${uri.hashCode()}"
    fun skipId(uri: String): String = "legacy_skip_${uri.hashCode()}"

    /** The saved sound list; empty when nothing is saved, null when it can't be read. */
    fun parse(rawJson: String?): List<CustomSoundPreset>? =
        if (rawJson.isNullOrBlank()) {
            emptyList()
        } else {
            runCatching {
                kotlinx.serialization.json.Json.decodeFromString<List<CustomSoundPreset>>(rawJson)
            }.getOrNull()
        }

    fun encode(sounds: List<CustomSoundPreset>): String =
        kotlinx.serialization.json.Json.encodeToString(sounds)

    /** [stored] plus an entry for each legacy URI that isn't in it yet (same ids as before 1.0.31). */
    fun withLegacy(
        stored: List<CustomSoundPreset>,
        legacyMuteUri: String?,
        legacySkipUri: String?
    ): List<CustomSoundPreset> {
        val result = stored.toMutableList()
        val mute = legacyMuteUri?.takeIf { it.isNotBlank() }
        if (mute != null && result.none { it.uri == mute }) {
            result += CustomSoundPreset(id = muteId(mute), name = MUTE_NAME, uri = mute)
        }
        val skip = legacySkipUri?.takeIf { it.isNotBlank() }
        if (skip != null && result.none { it.uri == skip }) {
            result += CustomSoundPreset(id = skipId(skip), name = SKIP_NAME, uri = skip)
        }
        return result
    }

    sealed interface Migration {
        /** Write [sounds] as the new list. */
        data class Write(val sounds: List<CustomSoundPreset>) : Migration

        /** Every legacy sound is already in the list. */
        data object UpToDate : Migration

        /** The saved list can't be read; leave it alone rather than overwrite it. */
        data object Unreadable : Migration
    }

    fun migrate(rawJson: String?, legacyMuteUri: String?, legacySkipUri: String?): Migration {
        val stored = parse(rawJson) ?: return Migration.Unreadable
        val merged = withLegacy(stored, legacyMuteUri, legacySkipUri)
        return if (merged.size == stored.size) Migration.UpToDate else Migration.Write(merged)
    }

    /**
     * Before 1.0.31, picking a built-in tone left the custom mute URI behind.  While the tone is
     * in use (saved mode BEEP) that URI is a leftover, not a selection; clearing it once keeps
     * "Sound" on the tone the user hears today.  The sound itself stays in the list.
     */
    fun isLeftoverMuteSelection(savedMuteActionMode: String?): Boolean =
        savedMuteActionMode == app.hushpod.automute.dsp.MuteActionMode.BEEP.name
}

@kotlinx.serialization.Serializable
data class PlayerTabConfig(
    val id: String,
    val visible: Boolean = true
)

data class EpisodeListDefaults(
    val order: app.hushpod.api.db.dao.PodcastEpisodesOrder =
        app.hushpod.api.db.dao.PodcastEpisodesOrder.DESCENDING,
    val groupBySeason: Boolean = false,
    val seasonOrder: app.hushpod.api.db.dao.SeasonOrder =
        app.hushpod.api.db.dao.SeasonOrder.MATCH_EPISODE,
    val serialDefaults: Boolean = true
)

object SettingsKeys {
    val APPEARANCE_THEME_MODE = stringPreferencesKey("appearance_theme_mode")
    val APPEARANCE_DARK_THEME_STYLE = stringPreferencesKey("appearance_dark_theme_style")
    val APPEARANCE_COLOR_PALETTE = stringPreferencesKey("appearance_color_palette")
    val APPEARANCE_ENABLE_ARTWORK_COLORS = booleanPreferencesKey("appearance_enable_artwork_colors")
    val APPEARANCE_ENABLE_DYNAMIC_COLORS = booleanPreferencesKey("appearance_enable_dynamic_colors")
    val APPEARANCE_USE_ALTERNATIVE_BRANDING =
        booleanPreferencesKey("appearance_use_alternative_branding")
    val APPEARANCE_SUBSCRIPTIONS_LAYOUT = stringPreferencesKey("appearance_subscriptions_layout")
    val APPEARANCE_SUBSCRIPTIONS_SORT = stringPreferencesKey("appearance_subscriptions_sort")
    val APPEARANCE_SUBSCRIPTIONS_BADGE_MODE = stringPreferencesKey("appearance_subscriptions_badge_mode")
    val APPEARANCE_SHOW_GRID_TITLES = booleanPreferencesKey("appearance_show_grid_titles")
    val APPEARANCE_BOTTOM_BAR_ITEMS = stringPreferencesKey("appearance_bottom_bar_items")
    val CAR_TAB_ORDER = stringPreferencesKey("car_tab_order")
    val CAR_HIDE_PLAYED_IN_PODCASTS = booleanPreferencesKey("car_hide_played_in_podcasts")
    val CAR_SKIP_BUTTON_MODE = stringPreferencesKey("car_skip_button_mode")
    val APPEARANCE_STARTUP_DESTINATION = stringPreferencesKey("appearance_startup_destination")
    val APPEARANCE_PODCAST_GRID_STATE = stringPreferencesKey("appearance_podcast_grid_state")
    val APPEARANCE_EPISODES_DEFAULT_ORDER = stringPreferencesKey("appearance_episodes_default_order")
    val APPEARANCE_EPISODES_GROUP_BY_SEASON = booleanPreferencesKey("appearance_episodes_group_by_season")
    val APPEARANCE_EPISODES_SEASON_ORDER = stringPreferencesKey("appearance_episodes_season_order")
    val APPEARANCE_EPISODES_SERIAL_DEFAULTS = booleanPreferencesKey("appearance_episodes_serial_defaults")

    val BEHAVIOR_PLAYER_PLAYBACK_SPEED =
        floatPreferencesKey("behavior_player_playback_speed")
    val BEHAVIOR_TRIM_SILENCE =
        booleanPreferencesKey("behavior_trim_silence")
    val BEHAVIOR_VOLUME_BOOST =
        booleanPreferencesKey("behavior_volume_boost")
    val BEHAVIOR_REMAINING_TIME_DISPLAY =
        stringPreferencesKey("behavior_remaining_time_display")
    val BEHAVIOR_TAP_UP_NEXT_TO_PLAY =
        booleanPreferencesKey("behavior_tap_up_next_to_play")
    val BEHAVIOR_INTELLIGENT_PLAYBACK_RESUMPTION =
        booleanPreferencesKey("behavior_intelligent_playback_resumption")
    val BEHAVIOR_EPISODE_SWIPE_RIGHT_ACTION =
        stringPreferencesKey("behavior_episode_swipe_right_action")
    val BEHAVIOR_EPISODE_SWIPE_RIGHT_SECONDARY_ACTION =
        stringPreferencesKey("behavior_episode_swipe_right_secondary_action")
    val BEHAVIOR_EPISODE_SWIPE_LEFT_ACTION =
        stringPreferencesKey("behavior_episode_swipe_left_action")
    val BEHAVIOR_EPISODE_SWIPE_LEFT_SECONDARY_ACTION =
        stringPreferencesKey("behavior_episode_swipe_left_secondary_action")
    val BEHAVIOR_DISCOVER_COUNTRY_CODE =
        stringPreferencesKey("behavior_discover_country_code")
    val BEHAVIOR_PLAYER_SEEK_BACK_INCREMENT =
        longPreferencesKey("behavior_player_seek_back_increment")
    val BEHAVIOR_PLAYER_SEEK_FORWARD_INCREMENT =
        longPreferencesKey("behavior_player_seek_forward_increment")
    val BEHAVIOR_HEADSET_NEXT_ACTION =
        stringPreferencesKey("behavior_headset_next_action")
    val BEHAVIOR_HEADSET_PREV_ACTION =
        stringPreferencesKey("behavior_headset_prev_action")
    val BEHAVIOR_SPEED_PRESETS =
        stringPreferencesKey("behavior_speed_presets")
    val BEHAVIOR_PLAYER_TOOLBAR_ACTIONS =
        stringPreferencesKey("behavior_player_toolbar_actions")
    val BEHAVIOR_PLAYER_TABS_CONFIG =
        stringPreferencesKey("behavior_player_tabs_config")
    val BEHAVIOR_UPDATE_PODCASTS_IN_ROAMING =
        booleanPreferencesKey("behavior_update_podcasts_in_roaming")
    val BEHAVIOR_UPDATE_PODCASTS_INTERVAL_MINUTES =
        intPreferencesKey("behavior_update_podcasts_interval_minutes")
    val BEHAVIOR_ENABLE_NEW_EPISODE_NOTIFICATIONS =
        booleanPreferencesKey("behavior_enable_new_episode_notifications")
    val BEHAVIOR_DOWNLOAD_METERED = booleanPreferencesKey("behavior_download_metered")
    val BEHAVIOR_DOWNLOAD_IN_ROAMING = booleanPreferencesKey("behavior_download_in_roaming")
    val BEHAVIOR_AUTO_DOWNLOADS_APPLY_SETTINGS =
        booleanPreferencesKey("behavior_auto_downloads_apply_settings")
    val BEHAVIOR_AUTO_DOWNLOAD_QUEUE =
        booleanPreferencesKey("behavior_auto_download_queue")
    val BEHAVIOR_DELETE_PLAYED_DOWNLOADS = booleanPreferencesKey("behavior_delete_played_downloads")
    val BEHAVIOR_STATION_STORAGE_GB =
        intPreferencesKey("behavior_station_storage_gb")

    val BEHAVIOR_DELETE_DOWNLOADS_AFTER_SECONDS =
        intPreferencesKey("behavior_delete_downloads_after_seconds")

    val HUSHCAST_WORD_MUTING_ENABLED = booleanPreferencesKey("hushcast_word_muting_enabled")
    val HUSHCAST_PREVIEW_MUTING = booleanPreferencesKey("hushcast_preview_muting")
    val HUSHCAST_MUTE_ACTION_MODE = stringPreferencesKey("hushcast_mute_action_mode")
    val HUSHCAST_MUTE_CUSTOM_SOUND_URI = stringPreferencesKey("hushcast_mute_custom_sound_uri")
    val HUSHCAST_SPONSOR_SKIP_SOUND_ENABLED = booleanPreferencesKey("hushcast_sponsor_skip_sound_enabled")
    val HUSHCAST_SPONSOR_SKIP_SOUND_URI = stringPreferencesKey("hushcast_sponsor_skip_sound_uri")

    /** [PackSound] ids. Kept apart from the two keys above, where anything saved becomes one of the person's own sounds. */
    val HUSHCAST_MUTE_PACK_SOUND = stringPreferencesKey("hushcast_mute_pack_sound")
    val HUSHCAST_SKIP_PACK_SOUND = stringPreferencesKey("hushcast_skip_pack_sound")
    val HUSHCAST_AD_POLICY_MODE = stringPreferencesKey("hushcast_ad_policy_mode")
    val HUSHCAST_AD_AUTO_SKIP_SCOPE = stringPreferencesKey("hushcast_ad_auto_skip_scope")
    val HUSHCAST_SETUP_COMPLETED = booleanPreferencesKey("hushcast_setup_completed")
    val OOBE_COMPLETED = booleanPreferencesKey("oobe_completed")
    val OOBE_UPGRADE_CHECKED = booleanPreferencesKey("oobe_upgrade_checked")
    val HUSHCAST_SHIELD_HINT_SEEN = booleanPreferencesKey("hushcast_shield_hint_seen")
    val HUSHCAST_AUTO_DOWNLOAD_UP_NEXT = booleanPreferencesKey("hushcast_auto_download_up_next")
    val HUSHCAST_FAST_MODEL = booleanPreferencesKey("hushcast_fast_model")
    val HUSHCAST_FAST_ATTENTION = booleanPreferencesKey("hushcast_fast_attention")
    val HUSHCAST_ANALYZE_CHARGING_ONLY = booleanPreferencesKey("hushcast_analyze_charging_only")
    val HUSHCAST_CUSTOM_SOUNDS_JSON = stringPreferencesKey("hushcast_custom_sounds_json")
    /** Set once the pre-1.0.26 single-URI custom sounds have been written into the sound list. */
    val HUSHCAST_LEGACY_SOUNDS_MIGRATED = booleanPreferencesKey("hushcast_legacy_sounds_migrated_v1")
    val HUSHCAST_DEV_MODE = booleanPreferencesKey("hushcast_dev_mode")
    val HUSHCAST_PLUS_LAUNCH_DONE = booleanPreferencesKey("hushcast_plus_launch_done")
    /** Missing until a plan is bought, then true until the offer was answered. */
    val HUSHCAST_LISTEN_OFFER = booleanPreferencesKey("hushcast_listen_offer")

    /** A plan was bought, but its payment hasn't cleared yet. */
    val HUSHCAST_PLAN_WAITING = booleanPreferencesKey("hushcast_plan_waiting")
    val HUSHCAST_BLEEP_STYLE = stringPreferencesKey("hushcast_bleep_style")
    val HUSHCAST_SKIP_SOUND = stringPreferencesKey("hushcast_skip_sound")
    val APPEARANCE_CUSTOM_SEED_COLOR = longPreferencesKey("appearance_custom_seed_color")
    val APPEARANCE_PALETTE_STYLE = stringPreferencesKey("appearance_palette_style")
    val APPEARANCE_LIGHT_THEME_STYLE = stringPreferencesKey("appearance_light_theme_style")
    val APPEARANCE_ICON_COLORS = booleanPreferencesKey("appearance_icon_colors")
    val APPEARANCE_SAVED_THEMES = stringPreferencesKey("appearance_saved_themes")
    val APPEARANCE_CUSTOM_MIX = stringPreferencesKey("appearance_custom_mix")
    val APPEARANCE_LOOK_MIGRATED = booleanPreferencesKey("appearance_look_migrated")
    val APPEARANCE_CONTRAST = stringPreferencesKey("appearance_contrast")
    val APPEARANCE_PLAYER_BLUR_BACKGROUND = booleanPreferencesKey("appearance_player_blur_background")
    val APPEARANCE_PLAYER_BLUR_SHEETS = booleanPreferencesKey("appearance_player_blur_sheets")
    val BEHAVIOR_PLAYER_TOOLBAR_VISIBLE_COUNT = intPreferencesKey("behavior_player_toolbar_visible_count")

    val SYNC_ENABLE = booleanPreferencesKey("sync_enable")
    val SYNC_INTERVAL_MINUTES = intPreferencesKey("sync_interval_minutes")
    val SYNC_TYPE = stringPreferencesKey("sync_type")
    val SYNC_BASE_URL = stringPreferencesKey("sync_base_url")
    val SYNC_DEVICE_CAPTION = stringPreferencesKey("sync_device_caption")
    val SYNC_DEVICE_ID = stringPreferencesKey("sync_device_id")
    val SYNC_USERNAME = stringPreferencesKey("sync_username")
    val SYNC_PASSWORD = stringPreferencesKey("sync_password")
    val SYNC_AUTH = stringPreferencesKey("sync_auth")
    val SYNC_TIMESTAMP_SUBSCRIPTIONS = longPreferencesKey("sync_timestamp_subscriptions")
    val SYNC_TIMESTAMP_EPISODE_ACTIONS = longPreferencesKey("sync_timestamp_episode_actions")

    val PRIVACY_DISABLE_APPLE_PODCASTS_API =
        booleanPreferencesKey("privacy_disable_apple_podcasts_api")

    val DEBUG_ENABLE_UPDATE_NOTIFICATION = booleanPreferencesKey("debug_enable_update_notification")
    val DEBUG_ENABLE_NIGHTLY_NOTIFICATION =
        booleanPreferencesKey("debug_enable_nightly_notification")

    val SCANNER_ENABLED = booleanPreferencesKey("scanner_enabled")
    val SCANNER_LAYOUT = stringPreferencesKey("scanner_layout")
    val SCANNER_SHOW_PLAYLISTS = booleanPreferencesKey("scanner_show_playlists")
    val SCANNER_SFX_ENABLED = booleanPreferencesKey("scanner_sfx_enabled")
    val SCANNER_HAPTICS_ENABLED = booleanPreferencesKey("scanner_haptics_enabled")
    val SCANNER_TUNE_MOTION_ENABLED = booleanPreferencesKey("scanner_tune_motion_enabled")
    val SCANNER_LOOP_AROUND_ENABLED = booleanPreferencesKey("scanner_loop_around_enabled")
    val SCANNER_SWIPE_QUEUE_PREF = stringPreferencesKey("scanner_swipe_queue_pref")
    val SCANNER_CHANNEL_SEEN_JSON = stringPreferencesKey("scanner_channel_seen_json")
    val SCANNER_BOTTOM_BAR_MIGRATED = booleanPreferencesKey("scanner_bottom_bar_migrated_v1")
    val SCANNER_FIVE_TAB_HINT_PENDING = booleanPreferencesKey("scanner_five_tab_hint_pending")
    val SCANNER_FIVE_TAB_HINT_DISMISSED = booleanPreferencesKey("scanner_five_tab_hint_dismissed")
    val SCANNER_UP_NEXT_LAST_ADDED_AT = longPreferencesKey("scanner_up_next_last_added_at")
}

class SettingsRepository(val context: Context) {

    val dataStore = context.dataStore

    val appearance = Appearance()
    val behavior = Behavior()
    val hushCast = HushPod()
    val scanner = Scanner()
    val car = Car()
    val sync = Sync()
    val privacy = Privacy()
    val debug = Debug()

    inner class Appearance {
        val themeMode: Flow<AppThemeMode> = dataStore.data
            .map { preferences ->
                val raw = preferences[SettingsKeys.APPEARANCE_THEME_MODE]
                runCatching { raw?.let { AppThemeMode.valueOf(it) } }.getOrNull() ?: AppThemeMode.AUTO
            }

        suspend fun setThemeMode(mode: AppThemeMode) = dataStore.edit { preferences ->
            preferences[SettingsKeys.APPEARANCE_THEME_MODE] = mode.name
        }

        /** Color, style and backgrounds, plus the user's saved themes. */
        val lookState: Flow<LookState> = dataStore.data
            .map { preferences -> LookSettings.read(preferences) }
            .distinctUntilChanged()

        val look: Flow<AppLook> = dataStore.data
            .map { preferences -> LookSettings.readLook(preferences) }
            .distinctUntilChanged()

        /**
         * Changes the look or the saved themes in one step.  [change] returns null when it can't
         * be done; nothing is written then.  Returns whether it was written.
         */
        suspend fun changeLook(change: (LookState) -> LookState?): Boolean {
            var changed = false
            dataStore.edit { preferences ->
                val next = change(LookSettings.read(preferences))
                changed = next != null
                if (next != null) LookSettings.write(preferences, next)
            }
            return changed
        }

        /** See [LookSettings.migrateOnce]. */
        suspend fun migrateLookOnce(isExistingUser: Boolean, iconSeed: () -> Long) =
            dataStore.edit { preferences -> LookSettings.migrateOnce(preferences, isExistingUser, iconSeed) }

        val enableArtworkColors: Flow<Boolean> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.APPEARANCE_ENABLE_ARTWORK_COLORS] ?: true
            }

        suspend fun setEnableArtworkColors(enable: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.APPEARANCE_ENABLE_ARTWORK_COLORS] = enable
        }

        /** The user's last own color (ARGB), where the color picker starts. */
        val customSeedColor: Flow<Long> = dataStore.data
            .map { preferences -> LookSettings.readCustomSeed(preferences) }

        val contrast: Flow<AppContrast> = dataStore.data
            .map { preferences ->
                runCatching { preferences[SettingsKeys.APPEARANCE_CONTRAST]?.let { AppContrast.valueOf(it) } }
                    .getOrNull() ?: AppContrast.STANDARD
            }

        suspend fun setContrast(contrast: AppContrast) = dataStore.edit { preferences ->
            preferences[SettingsKeys.APPEARANCE_CONTRAST] = contrast.name
        }

        /** Blurred artwork behind the full player. */
        val playerBlurBackground: Flow<Boolean> = dataStore.data
            .map { preferences -> preferences[SettingsKeys.APPEARANCE_PLAYER_BLUR_BACKGROUND] ?: false }

        suspend fun setPlayerBlurBackground(enable: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.APPEARANCE_PLAYER_BLUR_BACKGROUND] = enable
        }

        /** Blur the player behind its sheets, where the device supports window blur. */
        val playerBlurSheets: Flow<Boolean> = dataStore.data
            .map { preferences -> preferences[SettingsKeys.APPEARANCE_PLAYER_BLUR_SHEETS] ?: true }

        suspend fun setPlayerBlurSheets(enable: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.APPEARANCE_PLAYER_BLUR_SHEETS] = enable
        }

        val useAlternativeBranding: Flow<Boolean> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.APPEARANCE_USE_ALTERNATIVE_BRANDING] ?: false
            }

        suspend fun setUseAlternativeBranding(context: Context, enable: Boolean): Preferences {
            val default = ComponentName(context.packageName, "app.hushpod.Default")
            val alias = ComponentName(context.packageName, "app.hushpod.Alias")

            runCatching {
                context.packageManager.setComponentEnabledSetting(
                    if(enable) alias else default,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )

                context.packageManager.setComponentEnabledSetting(
                    if(enable) default else alias,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }

            return dataStore.edit { preferences ->
                preferences[SettingsKeys.APPEARANCE_USE_ALTERNATIVE_BRANDING] = enable
            }
        }

        val subscriptionsLayout: Flow<SubscriptionsLayout> = dataStore.data
            .map { preferences ->
                val raw = preferences[SettingsKeys.APPEARANCE_SUBSCRIPTIONS_LAYOUT]
                runCatching { raw?.let { SubscriptionsLayout.valueOf(it) } }.getOrNull()
                    ?: SubscriptionsLayout.LARGE_GRID
            }

        suspend fun setSubscriptionsLayout(layout: SubscriptionsLayout) = dataStore.edit { preferences ->
            preferences[SettingsKeys.APPEARANCE_SUBSCRIPTIONS_LAYOUT] = layout.name
        }

        val subscriptionsSort: Flow<SubscriptionsSort> = dataStore.data
            .map { preferences ->
                val raw = preferences[SettingsKeys.APPEARANCE_SUBSCRIPTIONS_SORT]
                runCatching { raw?.let { SubscriptionsSort.valueOf(it) } }.getOrNull()
                    ?: SubscriptionsSort.RECENTLY_ADDED
            }

        suspend fun setSubscriptionsSort(sort: SubscriptionsSort) = dataStore.edit { preferences ->
            preferences[SettingsKeys.APPEARANCE_SUBSCRIPTIONS_SORT] = sort.name
        }

        val subscriptionsBadgeMode: Flow<SubscriptionsBadgeMode> = dataStore.data
            .map { preferences ->
                val raw = preferences[SettingsKeys.APPEARANCE_SUBSCRIPTIONS_BADGE_MODE]
                runCatching { raw?.let { SubscriptionsBadgeMode.valueOf(it) } }.getOrNull()
                    ?: SubscriptionsBadgeMode.UNPLAYED_COUNT
            }

        suspend fun setSubscriptionsBadgeMode(mode: SubscriptionsBadgeMode) = dataStore.edit { preferences ->
            preferences[SettingsKeys.APPEARANCE_SUBSCRIPTIONS_BADGE_MODE] = mode.name
        }

        val showGridTitles: Flow<Boolean> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.APPEARANCE_SHOW_GRID_TITLES] ?: true
            }

        suspend fun setShowGridTitles(show: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.APPEARANCE_SHOW_GRID_TITLES] = show
        }

        val bottomBarItemsRaw: Flow<String> = dataStore.data
            .map { preferences ->
                val scannerOn = preferences[SettingsKeys.SCANNER_ENABLED] ?: true
                val raw = preferences[SettingsKeys.APPEARANCE_BOTTOM_BAR_ITEMS]
                when {
                    raw == null -> if (scannerOn) "HOME,SCANNER,DISCOVER,LIBRARY" else "HOME,DISCOVER,LIBRARY"
                    !scannerOn -> raw.split(",")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() && it != "SCANNER" }
                        .joinToString(",")
                        .ifBlank { "HOME,DISCOVER,LIBRARY" }
                    else -> raw
                }
            }

        suspend fun setBottomBarItemsRaw(raw: String) = dataStore.edit { preferences ->
            preferences[SettingsKeys.APPEARANCE_BOTTOM_BAR_ITEMS] = raw
        }

        val startupDestination: Flow<String> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.APPEARANCE_STARTUP_DESTINATION] ?: "HOME"
            }

        suspend fun setStartupDestination(destination: String) = dataStore.edit { preferences ->
            preferences[SettingsKeys.APPEARANCE_STARTUP_DESTINATION] = destination
        }

        val podcastGridStateRaw: Flow<String?> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.APPEARANCE_PODCAST_GRID_STATE]
            }

        suspend fun setPodcastGridStateRaw(raw: String) = dataStore.edit { preferences ->
            preferences[SettingsKeys.APPEARANCE_PODCAST_GRID_STATE] = raw
        }

        val episodesDefaultOrder: Flow<app.hushpod.api.db.dao.PodcastEpisodesOrder> = dataStore.data
            .map { preferences ->
                val raw = preferences[SettingsKeys.APPEARANCE_EPISODES_DEFAULT_ORDER]
                runCatching {
                    raw?.let { app.hushpod.api.db.dao.PodcastEpisodesOrder.valueOf(it) }
                }.getOrNull() ?: app.hushpod.api.db.dao.PodcastEpisodesOrder.DESCENDING
            }

        suspend fun setEpisodesDefaultOrder(order: app.hushpod.api.db.dao.PodcastEpisodesOrder) =
            dataStore.edit { preferences ->
                preferences[SettingsKeys.APPEARANCE_EPISODES_DEFAULT_ORDER] = order.name
            }

        val episodesGroupBySeason: Flow<Boolean> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.APPEARANCE_EPISODES_GROUP_BY_SEASON] ?: false
            }

        suspend fun setEpisodesGroupBySeason(enabled: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.APPEARANCE_EPISODES_GROUP_BY_SEASON] = enabled
        }

        val episodesSeasonOrder: Flow<app.hushpod.api.db.dao.SeasonOrder> = dataStore.data
            .map { preferences ->
                val raw = preferences[SettingsKeys.APPEARANCE_EPISODES_SEASON_ORDER]
                runCatching {
                    raw?.let { app.hushpod.api.db.dao.SeasonOrder.valueOf(it) }
                }.getOrNull() ?: app.hushpod.api.db.dao.SeasonOrder.MATCH_EPISODE
            }

        suspend fun setEpisodesSeasonOrder(order: app.hushpod.api.db.dao.SeasonOrder) =
            dataStore.edit { preferences ->
                preferences[SettingsKeys.APPEARANCE_EPISODES_SEASON_ORDER] = order.name
            }

        val episodesSerialDefaults: Flow<Boolean> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.APPEARANCE_EPISODES_SERIAL_DEFAULTS] ?: true
            }

        suspend fun setEpisodesSerialDefaults(enabled: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.APPEARANCE_EPISODES_SERIAL_DEFAULTS] = enabled
        }

        val episodeListDefaults: Flow<EpisodeListDefaults> = dataStore.data
            .map { preferences ->
                val order = preferences[SettingsKeys.APPEARANCE_EPISODES_DEFAULT_ORDER]?.let { raw ->
                    runCatching { app.hushpod.api.db.dao.PodcastEpisodesOrder.valueOf(raw) }.getOrNull()
                } ?: app.hushpod.api.db.dao.PodcastEpisodesOrder.DESCENDING
                val groupBySeason = preferences[SettingsKeys.APPEARANCE_EPISODES_GROUP_BY_SEASON] ?: false
                val seasonOrder = preferences[SettingsKeys.APPEARANCE_EPISODES_SEASON_ORDER]?.let { raw ->
                    runCatching { app.hushpod.api.db.dao.SeasonOrder.valueOf(raw) }.getOrNull()
                } ?: app.hushpod.api.db.dao.SeasonOrder.MATCH_EPISODE
                val serialDefaults = preferences[SettingsKeys.APPEARANCE_EPISODES_SERIAL_DEFAULTS] ?: true
                EpisodeListDefaults(
                    order = order,
                    groupBySeason = groupBySeason,
                    seasonOrder = seasonOrder,
                    serialDefaults = serialDefaults
                )
            }
    }

    inner class Behavior {
        val playerPlaybackSpeed: Flow<Float> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.BEHAVIOR_PLAYER_PLAYBACK_SPEED] ?: 1f
            }

        suspend fun setPlayerPlaybackSpeed(speed: Float) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_PLAYER_PLAYBACK_SPEED] = speed
        }

        val tapUpNextToPlay: Flow<Boolean> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.BEHAVIOR_TAP_UP_NEXT_TO_PLAY] ?: true
            }

        suspend fun setTapUpNextToPlay(enable: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_TAP_UP_NEXT_TO_PLAY] = enable
        }

        val intelligentPlaybackResumption: Flow<Boolean> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.BEHAVIOR_INTELLIGENT_PLAYBACK_RESUMPTION] ?: false
            }

        suspend fun setIntelligentPlaybackResumption(enable: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_INTELLIGENT_PLAYBACK_RESUMPTION] = enable
        }

        val episodeSwipeRightAction: Flow<EpisodeSwipeAction> = dataStore.data
            .map { preferences ->
                val raw = preferences[SettingsKeys.BEHAVIOR_EPISODE_SWIPE_RIGHT_ACTION]
                runCatching { raw?.let { EpisodeSwipeAction.valueOf(it) } }.getOrNull()
                    ?: EpisodeSwipeAction.PLAY_NEXT
            }

        suspend fun setEpisodeSwipeRightAction(action: EpisodeSwipeAction) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_EPISODE_SWIPE_RIGHT_ACTION] = action.name
        }

        val episodeSwipeRightSecondaryAction: Flow<EpisodeSwipeAction> = dataStore.data
            .map { preferences ->
                val raw = preferences[SettingsKeys.BEHAVIOR_EPISODE_SWIPE_RIGHT_SECONDARY_ACTION]
                runCatching { raw?.let { EpisodeSwipeAction.valueOf(it) } }.getOrNull()
                    ?: EpisodeSwipeAction.PLAY_LAST
            }

        suspend fun setEpisodeSwipeRightSecondaryAction(action: EpisodeSwipeAction) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_EPISODE_SWIPE_RIGHT_SECONDARY_ACTION] = action.name
        }

        val episodeSwipeLeftAction: Flow<EpisodeSwipeAction> = dataStore.data
            .map { preferences ->
                val raw = preferences[SettingsKeys.BEHAVIOR_EPISODE_SWIPE_LEFT_ACTION]
                runCatching { raw?.let { EpisodeSwipeAction.valueOf(it) } }.getOrNull()
                    ?: EpisodeSwipeAction.MARK_PLAYED
            }

        suspend fun setEpisodeSwipeLeftAction(action: EpisodeSwipeAction) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_EPISODE_SWIPE_LEFT_ACTION] = action.name
        }

        val episodeSwipeLeftSecondaryAction: Flow<EpisodeSwipeAction> = dataStore.data
            .map { preferences ->
                val raw = preferences[SettingsKeys.BEHAVIOR_EPISODE_SWIPE_LEFT_SECONDARY_ACTION]
                runCatching { raw?.let { EpisodeSwipeAction.valueOf(it) } }.getOrNull()
                    ?: EpisodeSwipeAction.DOWNLOAD
            }

        suspend fun setEpisodeSwipeLeftSecondaryAction(action: EpisodeSwipeAction) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_EPISODE_SWIPE_LEFT_SECONDARY_ACTION] = action.name
        }

        fun podcastAutoAddToUpNext(origin: String): Flow<AutoAddUpNextMode> {
            val key = stringPreferencesKey("podcast_auto_upnext_${origin.hashCode()}")
            return dataStore.data.map { preferences ->
                val raw = preferences[key]
                runCatching { raw?.let { AutoAddUpNextMode.valueOf(it) } }.getOrNull()
                    ?: AutoAddUpNextMode.OFF
            }
        }

        suspend fun setPodcastAutoAddToUpNext(origin: String, mode: AutoAddUpNextMode) {
            val key = stringPreferencesKey("podcast_auto_upnext_${origin.hashCode()}")
            dataStore.edit { preferences ->
                preferences[key] = mode.name
            }
        }

        fun podcastPlaybackSpeed(origin: String): Flow<Float> {
            val key = floatPreferencesKey("podcast_speed_${origin.hashCode()}")
            return dataStore.data.map { preferences ->
                preferences[key] ?: 0f
            }
        }

        suspend fun setPodcastPlaybackSpeed(origin: String, speed: Float) {
            val key = floatPreferencesKey("podcast_speed_${origin.hashCode()}")
            dataStore.edit { preferences ->
                preferences[key] = speed
            }
        }

        fun getDiscoverCountryCode(default: String): Flow<String> {
            return dataStore.data.map { preferences ->
                preferences[SettingsKeys.BEHAVIOR_DISCOVER_COUNTRY_CODE]
                    ?: default
            }
        }

        suspend fun setDiscoverCountryCode(cc: String) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_DISCOVER_COUNTRY_CODE] = cc
        }

        val playerSeekBackIncrement: Flow<Long> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.BEHAVIOR_PLAYER_SEEK_BACK_INCREMENT] ?: 10000
            }

        suspend fun setPlayerSeekBackIncrement(increment: Long) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_PLAYER_SEEK_BACK_INCREMENT] = increment
        }

        val playerSeekForwardIncrement: Flow<Long> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.BEHAVIOR_PLAYER_SEEK_FORWARD_INCREMENT] ?: 10000
            }

        suspend fun setPlayerSeekForwardIncrement(increment: Long) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_PLAYER_SEEK_FORWARD_INCREMENT] = increment
        }

        val updatePodcastsInRoaming: Flow<Boolean> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.BEHAVIOR_UPDATE_PODCASTS_IN_ROAMING] ?: false
            }

        suspend fun setUpdatePodcastsInRoaming(enable: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_UPDATE_PODCASTS_IN_ROAMING] = enable
        }

        val updatePodcastsIntervalMinutes: Flow<Int> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.BEHAVIOR_UPDATE_PODCASTS_INTERVAL_MINUTES] ?: 60
            }

        suspend fun setUpdatePodcastsIntervalMinutes(minutes: Int) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_UPDATE_PODCASTS_INTERVAL_MINUTES] = minutes
        }

        val downloadMetered: Flow<Boolean> = dataStore.data
            .map { preferences -> preferences[SettingsKeys.BEHAVIOR_DOWNLOAD_METERED] ?: false }

        suspend fun setDownloadMetered(enable: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_DOWNLOAD_METERED] = enable
        }

        val downloadInRoaming: Flow<Boolean> = dataStore.data
            .map { preferences -> preferences[SettingsKeys.BEHAVIOR_DOWNLOAD_IN_ROAMING] ?: false }

        suspend fun setDownloadInRoaming(enable: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_DOWNLOAD_IN_ROAMING] = enable
        }

        val applySettingsForAutoDownloads: Flow<Boolean> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.BEHAVIOR_AUTO_DOWNLOADS_APPLY_SETTINGS] ?: false
            }

        suspend fun setApplySettingsForAutoDownloads(enable: Boolean) =
            dataStore.edit { preferences ->
                preferences[SettingsKeys.BEHAVIOR_AUTO_DOWNLOADS_APPLY_SETTINGS] = enable
            }

        val autoDownloadQueue: Flow<Boolean> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.BEHAVIOR_AUTO_DOWNLOAD_QUEUE] ?: false
            }

        suspend fun setAutoDownloadQueue(enable: Boolean) =
            dataStore.edit { preferences ->
                preferences[SettingsKeys.BEHAVIOR_AUTO_DOWNLOAD_QUEUE] = enable
            }

        /** What stations may use together, in GB. [app.hushpod.scanner.StationDownloads.NO_LIMIT] is no limit. */
        val stationStorageGb: Flow<Int> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.BEHAVIOR_STATION_STORAGE_GB]
                    ?: app.hushpod.scanner.StationDownloads.DEFAULT_LIMIT_GB
            }

        suspend fun setStationStorageGb(gb: Int) =
            dataStore.edit { preferences ->
                preferences[SettingsKeys.BEHAVIOR_STATION_STORAGE_GB] = gb
            }

        val deletePlayedDownloads: Flow<Boolean> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.BEHAVIOR_DELETE_PLAYED_DOWNLOADS] ?: false
            }

        suspend fun setDeletePlayedDownloads(enabled: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_DELETE_PLAYED_DOWNLOADS] = enabled
        }

        val deleteDownloadsAfterSeconds: Flow<Int> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.BEHAVIOR_DELETE_DOWNLOADS_AFTER_SECONDS] ?: -1
            }

        suspend fun setDeleteDownloadsAfterSeconds(seconds: Int) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_DELETE_DOWNLOADS_AFTER_SECONDS] = seconds
        }

        val enableNewEpisodeNotifications: Flow<Boolean> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.BEHAVIOR_ENABLE_NEW_EPISODE_NOTIFICATIONS] ?: false
            }

        suspend fun setEnableNewEpisodeNotifications(enable: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_ENABLE_NEW_EPISODE_NOTIFICATIONS] = enable
        }

        val headsetNextAction: Flow<HeadsetNextAction> = dataStore.data
            .map { preferences ->
                val raw = preferences[SettingsKeys.BEHAVIOR_HEADSET_NEXT_ACTION]
                runCatching { raw?.let { HeadsetNextAction.valueOf(it) } }.getOrNull()
                    ?: HeadsetNextAction.SKIP_FORWARD
            }

        suspend fun setHeadsetNextAction(action: HeadsetNextAction) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_HEADSET_NEXT_ACTION] = action.name
        }

        val headsetPrevAction: Flow<HeadsetPrevAction> = dataStore.data
            .map { preferences ->
                val raw = preferences[SettingsKeys.BEHAVIOR_HEADSET_PREV_ACTION]
                runCatching { raw?.let { HeadsetPrevAction.valueOf(it) } }.getOrNull()
                    ?: HeadsetPrevAction.SKIP_BACK
            }

        suspend fun setHeadsetPrevAction(action: HeadsetPrevAction) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_HEADSET_PREV_ACTION] = action.name
        }

        val speedPresets: Flow<List<Float>> = dataStore.data
            .map { preferences ->
                val raw = preferences[SettingsKeys.BEHAVIOR_SPEED_PRESETS]
                    ?: "0.8,1.0,1.2,1.5,1.8,2.0"
                raw.split(",").mapNotNull { it.trim().toFloatOrNull() }.ifEmpty {
                    listOf(0.8f, 1.0f, 1.2f, 1.5f, 1.8f, 2.0f)
                }
            }

        suspend fun setSpeedPresets(presets: List<Float>) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_SPEED_PRESETS] = presets.distinct().sorted().joinToString(",")
        }

        val playerToolbarActions: Flow<List<PlayerToolbarAction>> = dataStore.data
            .map { preferences ->
                val raw = preferences[SettingsKeys.BEHAVIOR_PLAYER_TOOLBAR_ACTIONS]
                    ?: "HUSHCAST,SPEED,SLEEP,TRANSCRIPT"
                raw.split(",").mapNotNull { token ->
                    runCatching { PlayerToolbarAction.valueOf(token.trim()) }.getOrNull()
                }.ifEmpty {
                    listOf(
                        PlayerToolbarAction.HUSHCAST,
                        PlayerToolbarAction.SPEED,
                        PlayerToolbarAction.SLEEP,
                        PlayerToolbarAction.TRANSCRIPT
                    )
                }
            }

        suspend fun setPlayerToolbarActions(actions: List<PlayerToolbarAction>) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_PLAYER_TOOLBAR_ACTIONS] = actions.distinct().joinToString(",") { it.name }
        }

        /** How many actions show in the player's toolbar before the ⋯ menu (3–5). */
        val playerToolbarVisibleCount: Flow<Int> = dataStore.data
            .map { preferences ->
                (preferences[SettingsKeys.BEHAVIOR_PLAYER_TOOLBAR_VISIBLE_COUNT] ?: 4).coerceIn(3, 5)
            }

        suspend fun setPlayerToolbarVisibleCount(count: Int) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_PLAYER_TOOLBAR_VISIBLE_COUNT] = count.coerceIn(3, 5)
        }

        val playerTabsConfig: Flow<List<PlayerTabConfig>> = dataStore.data
            .map { preferences ->
                val defaults = listOf(
                    PlayerTabConfig("PLAYER", visible = true),
                    PlayerTabConfig("NOTES", visible = true),
                    PlayerTabConfig("CHAPTERS", visible = true)
                )
                val raw = preferences[SettingsKeys.BEHAVIOR_PLAYER_TABS_CONFIG]
                val parsed = if (raw.isNullOrBlank()) {
                    defaults
                } else {
                    runCatching {
                        kotlinx.serialization.json.Json.decodeFromString<List<PlayerTabConfig>>(raw)
                    }.getOrNull().orEmpty()
                }
                val validIds = setOf("PLAYER", "NOTES", "CHAPTERS")
                val deduped = parsed.filter { it.id in validIds }.distinctBy { it.id }.toMutableList()
                defaults.forEach { def ->
                    if (deduped.none { it.id == def.id }) {
                        deduped.add(def)
                    }
                }
                val playerIdx = deduped.indexOfFirst { it.id == "PLAYER" }
                if (playerIdx > 0) {
                    val playerCfg = deduped.removeAt(playerIdx)
                    deduped.add(0, playerCfg.copy(visible = true))
                } else if (playerIdx == 0) {
                    deduped[0] = deduped[0].copy(visible = true)
                }
                deduped
            }

        suspend fun setPlayerTabsConfig(tabs: List<PlayerTabConfig>) = dataStore.edit { preferences ->
            val sanitized = tabs.distinctBy { it.id }.toMutableList()
            if (sanitized.none { it.visible }) {
                val idx = sanitized.indexOfFirst { it.id == "PLAYER" }.takeIf { it >= 0 } ?: 0
                if (idx in sanitized.indices) {
                    sanitized[idx] = sanitized[idx].copy(visible = true)
                }
            }
            preferences[SettingsKeys.BEHAVIOR_PLAYER_TABS_CONFIG] =
                kotlinx.serialization.json.Json.encodeToString(sanitized)
        }

        val trimSilence: Flow<Boolean> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.BEHAVIOR_TRIM_SILENCE] ?: false
            }

        suspend fun setTrimSilence(enabled: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_TRIM_SILENCE] = enabled
        }

        val volumeBoost: Flow<Boolean> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.BEHAVIOR_VOLUME_BOOST] ?: false
            }

        suspend fun setVolumeBoost(enabled: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_VOLUME_BOOST] = enabled
        }

        val remainingTimeDisplay: Flow<RemainingTimeDisplayMode> = dataStore.data
            .map { preferences ->
                val raw = preferences[SettingsKeys.BEHAVIOR_REMAINING_TIME_DISPLAY]
                runCatching { raw?.let { RemainingTimeDisplayMode.valueOf(it) } }.getOrNull()
                    ?: RemainingTimeDisplayMode.BOTH
            }

        suspend fun setRemainingTimeDisplay(mode: RemainingTimeDisplayMode) = dataStore.edit { preferences ->
            preferences[SettingsKeys.BEHAVIOR_REMAINING_TIME_DISPLAY] = mode.name
        }
    }

    inner class HushPod {
        val wordMutingEnabled: Flow<Boolean> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.HUSHCAST_WORD_MUTING_ENABLED] ?: true
        }

        suspend fun setWordMutingEnabled(enabled: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.HUSHCAST_WORD_MUTING_ENABLED] = enabled
        }

        /**
         * Apply word muting to soundbite previews of episodes HushPod has already processed.
         * Off by default: previews play as published, and never download or process anything.
         */
        val previewMuting: Flow<Boolean> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.HUSHCAST_PREVIEW_MUTING] ?: false
        }

        suspend fun setPreviewMuting(enabled: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.HUSHCAST_PREVIEW_MUTING] = enabled
        }

        val muteActionMode: Flow<app.hushpod.automute.dsp.MuteActionMode> = dataStore.data.map { preferences ->
            val raw = preferences[SettingsKeys.HUSHCAST_MUTE_ACTION_MODE]
            runCatching { raw?.let { app.hushpod.automute.dsp.MuteActionMode.valueOf(it) } }.getOrNull()
                ?: app.hushpod.automute.dsp.MuteActionMode.HARD_SILENCE
        }

        suspend fun setMuteActionMode(mode: app.hushpod.automute.dsp.MuteActionMode) = dataStore.edit { preferences ->
            preferences[SettingsKeys.HUSHCAST_MUTE_ACTION_MODE] = mode.name
        }

        /** What "Sound" plays over a muted word. */
        val wordSound: Flow<SoundChoice> = dataStore.data.map { it.wordSound() }.distinctUntilChanged()

        suspend fun setWordSound(choice: SoundChoice) = dataStore.edit { preferences ->
            // A pre-1.0.26 sound lives only in the selection keys: keep it in the list before replacing it.
            persistLegacySounds(preferences)
            preferences.putWordSound(choice)
        }

        val sponsorSkipSoundEnabled: Flow<Boolean> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.HUSHCAST_SPONSOR_SKIP_SOUND_ENABLED] ?: false
        }

        suspend fun setSponsorSkipSoundEnabled(enabled: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.HUSHCAST_SPONSOR_SKIP_SOUND_ENABLED] = enabled
        }

        /** What plays when an ad is skipped. */
        val adSound: Flow<SoundChoice> = dataStore.data.map { it.adSound() }.distinctUntilChanged()

        suspend fun setAdSound(choice: SoundChoice) = dataStore.edit { preferences ->
            persistLegacySounds(preferences)
            preferences.putAdSound(choice)
        }

        val adPolicyMode: Flow<app.hushpod.automute.dsp.AdPolicyMode> = dataStore.data.map { preferences ->
            val raw = preferences[SettingsKeys.HUSHCAST_AD_POLICY_MODE]
            runCatching { raw?.let { app.hushpod.automute.dsp.AdPolicyMode.valueOf(it) } }.getOrNull()
                ?: app.hushpod.automute.dsp.AdPolicyMode.AUTO_SKIP
        }

        suspend fun setAdPolicyMode(mode: app.hushpod.automute.dsp.AdPolicyMode) = dataStore.edit { preferences ->
            preferences[SettingsKeys.HUSHCAST_AD_POLICY_MODE] = mode.name
        }

        val adAutoSkipScope: Flow<app.hushpod.automute.dsp.AdAutoSkipScope> = dataStore.data.map { preferences ->
            val raw = preferences[SettingsKeys.HUSHCAST_AD_AUTO_SKIP_SCOPE]
            runCatching { raw?.let { app.hushpod.automute.dsp.AdAutoSkipScope.valueOf(it) } }.getOrNull()
                ?: app.hushpod.automute.dsp.AdAutoSkipScope.HIGH_CONFIDENCE_ONLY
        }

        suspend fun setAdAutoSkipScope(scope: app.hushpod.automute.dsp.AdAutoSkipScope) = dataStore.edit { preferences ->
            preferences[SettingsKeys.HUSHCAST_AD_AUTO_SKIP_SCOPE] = scope.name
        }

        private val HUSHCAST_AUTO_SKIP_CLASSES_KEY = androidx.datastore.preferences.core.stringSetPreferencesKey("hushcast_auto_skip_classes")

        val adAutoSkipClasses: Flow<Set<String>> = dataStore.data.map { preferences ->
            preferences[HUSHCAST_AUTO_SKIP_CLASSES_KEY] ?: setOf("sponsor_ad")
        }

        suspend fun setAdAutoSkipClasses(classes: Set<String>) = dataStore.edit { preferences ->
            preferences[HUSHCAST_AUTO_SKIP_CLASSES_KEY] = classes
        }

        val setupCompleted: Flow<Boolean> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.HUSHCAST_SETUP_COMPLETED] ?: false
        }

        suspend fun setSetupCompleted(completed: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.HUSHCAST_SETUP_COMPLETED] = completed
        }

        val oobeCompleted: Flow<Boolean> = dataStore.data.map { preferences ->
            resolveOobeCompleted(
                oobeCompleted = preferences[SettingsKeys.OOBE_COMPLETED],
                legacySetupCompleted = preferences[SettingsKeys.HUSHCAST_SETUP_COMPLETED]
            )
        }

        /**
         * Runs once, on the first start of a version that has the setup wizard.  An existing
         * user (the app was updated, not freshly installed, and was really used) already has
         * their settings, so the app is marked as set up and never shows them the wizard.  The
         * old "setup completed" flag can't tell: no code has written it since 1.0.28.
         */
        suspend fun markOobeDoneForUpdatedInstallOnce(isExistingUser: Boolean) =
            dataStore.edit { preferences ->
                if (preferences[SettingsKeys.OOBE_UPGRADE_CHECKED] == true) return@edit
                preferences[SettingsKeys.OOBE_UPGRADE_CHECKED] = true
                if (shouldSkipOobeForUpdatedInstall(preferences[SettingsKeys.OOBE_COMPLETED], isExistingUser)) {
                    preferences[SettingsKeys.OOBE_COMPLETED] = true
                }
            }

        suspend fun setOobeCompleted(completed: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.OOBE_COMPLETED] = completed
            if (completed) {
                preferences[SettingsKeys.HUSHCAST_SETUP_COMPLETED] = true
            }
        }

        val shieldHintSeen: Flow<Boolean> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.HUSHCAST_SHIELD_HINT_SEEN] ?: false
        }

        suspend fun setShieldHintSeen(seen: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.HUSHCAST_SHIELD_HINT_SEEN] = seen
        }

        val autoDownloadUpNext: Flow<Boolean> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.HUSHCAST_AUTO_DOWNLOAD_UP_NEXT] ?: true
        }

        suspend fun setAutoDownloadUpNext(enabled: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.HUSHCAST_AUTO_DOWNLOAD_UP_NEXT] = enabled
        }

        fun podcastWordMuting(origin: String): Flow<Boolean?> {
            val key = booleanPreferencesKey("podcast_word_muting_${origin.hashCode()}")
            return dataStore.data.map { preferences ->
                preferences[key]
            }
        }

        suspend fun setPodcastWordMuting(origin: String, enabled: Boolean?) {
            val key = booleanPreferencesKey("podcast_word_muting_${origin.hashCode()}")
            dataStore.edit { preferences ->
                if (enabled == null) preferences.remove(key)
                else preferences[key] = enabled
            }
        }

        fun podcastAutoSkipClasses(origin: String): Flow<Set<String>?> {
            val key = androidx.datastore.preferences.core.stringSetPreferencesKey("podcast_auto_skip_classes_${origin.hashCode()}")
            return dataStore.data.map { preferences ->
                preferences[key]
            }
        }

        suspend fun setPodcastAutoSkipClasses(origin: String, classes: Set<String>?) {
            val key = androidx.datastore.preferences.core.stringSetPreferencesKey("podcast_auto_skip_classes_${origin.hashCode()}")
            dataStore.edit { preferences ->
                if (classes == null) preferences.remove(key)
                else preferences[key] = classes
            }
        }

        /** [podcastWordMuting] and [podcastAutoSkipClasses] for many shows in one read. Shows with neither are left out. */
        suspend fun showFilterChoices(origins: List<String>): Map<String, ShowFilterChoice> {
            val preferences = dataStore.data.first()
            return origins.associateWith { origin ->
                ShowFilterChoice(
                    wordMuting = preferences[booleanPreferencesKey("podcast_word_muting_${origin.hashCode()}")],
                    autoSkipClasses = preferences[
                        androidx.datastore.preferences.core.stringSetPreferencesKey("podcast_auto_skip_classes_${origin.hashCode()}"),
                    ],
                )
            }.filterValues { it.wordMuting != null || it.autoSkipClasses != null }
        }

        fun podcastDisableAutoProcess(origin: String): Flow<Boolean> {
            val key = booleanPreferencesKey("podcast_disable_auto_process_${origin.hashCode()}")
            return dataStore.data.map { preferences ->
                preferences[key] ?: false
            }
        }

        suspend fun isPodcastDisableAutoProcess(origin: String): Boolean {
            return podcastDisableAutoProcess(origin).first()
        }

        suspend fun setPodcastDisableAutoProcess(origin: String, disabled: Boolean) {
            val key = booleanPreferencesKey("podcast_disable_auto_process_${origin.hashCode()}")
            dataStore.edit { preferences ->
                if (!disabled) preferences.remove(key)
                else preferences[key] = true
            }
        }

        val devMode: Flow<Boolean> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.HUSHCAST_DEV_MODE] ?: BuildConfig.DEV_TOOLS
        }

        suspend fun setDevMode(enabled: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.HUSHCAST_DEV_MODE] = enabled
        }

        val plusLaunchPending: Flow<Boolean> = dataStore.data.map { it[SettingsKeys.HUSHCAST_PLUS_LAUNCH_DONE] != true }

        suspend fun finishPlusLaunch() = dataStore.edit { it[SettingsKeys.HUSHCAST_PLUS_LAUNCH_DONE] = true }

        val listenOfferPending: Flow<Boolean> = dataStore.data.map { it[SettingsKeys.HUSHCAST_LISTEN_OFFER] == true }

        /** After buying a plan. Does nothing when the offer was made before. */
        suspend fun offerListening() = dataStore.edit {
            it.remove(SettingsKeys.HUSHCAST_PLAN_WAITING)
            if (it[SettingsKeys.HUSHCAST_LISTEN_OFFER] == null) it[SettingsKeys.HUSHCAST_LISTEN_OFFER] = true
        }

        val planWaiting: Flow<Boolean> = dataStore.data.map { it[SettingsKeys.HUSHCAST_PLAN_WAITING] == true }

        /** The payment for a new plan is still clearing. [offerListening] ends the wait. */
        suspend fun waitForPlan() = dataStore.edit { it[SettingsKeys.HUSHCAST_PLAN_WAITING] = true }

        suspend fun finishListenOffer() = dataStore.edit { it[SettingsKeys.HUSHCAST_LISTEN_OFFER] = false }

        /**
         * The saved sound list.  Sounds saved before 1.0.26 are moved into it once at startup
         * ([migrateLegacyCustomSoundsOnce]); until then they're added here, so they never vanish.
         */
        val customSounds: Flow<List<CustomSoundPreset>> = dataStore.data.map { preferences ->
            storedSoundsWithLegacy(preferences)
        }

        suspend fun addCustomSound(name: String, uri: String): CustomSoundPreset {
            val preset = CustomSoundPreset(
                id = java.util.UUID.randomUUID().toString(),
                name = name.trim().ifEmpty { "Custom Sound" },
                uri = uri
            )
            dataStore.edit { preferences ->
                val current = storedSoundsWithLegacy(preferences).toMutableList()
                current.add(preset)
                preferences[SettingsKeys.HUSHCAST_CUSTOM_SOUNDS_JSON] = LegacyCustomSounds.encode(current)
            }
            return preset
        }

        /**
         * The saved sound list plus the entries for sounds saved before 1.0.26 (one URI per slot)
         * that aren't in it yet.  Rename, delete and add write this list back, so those entries
         * are kept too.
         */
        private fun storedSoundsWithLegacy(preferences: Preferences): List<CustomSoundPreset> =
            LegacyCustomSounds.withLegacy(
                stored = LegacyCustomSounds.parse(preferences[SettingsKeys.HUSHCAST_CUSTOM_SOUNDS_JSON]).orEmpty(),
                legacyMuteUri = preferences[SettingsKeys.HUSHCAST_MUTE_CUSTOM_SOUND_URI],
                legacySkipUri = preferences[SettingsKeys.HUSHCAST_SPONSOR_SKIP_SOUND_URI]
            )

        /**
         * Writes legacy sounds that are only in the selection keys into the list.  Returns false
         * when the saved list can't be read (it's left untouched then).
         */
        private fun persistLegacySounds(preferences: androidx.datastore.preferences.core.MutablePreferences): Boolean =
            when (
                val migration = LegacyCustomSounds.migrate(
                    rawJson = preferences[SettingsKeys.HUSHCAST_CUSTOM_SOUNDS_JSON],
                    legacyMuteUri = preferences[SettingsKeys.HUSHCAST_MUTE_CUSTOM_SOUND_URI],
                    legacySkipUri = preferences[SettingsKeys.HUSHCAST_SPONSOR_SKIP_SOUND_URI]
                )
            ) {
                is LegacyCustomSounds.Migration.Write -> {
                    preferences[SettingsKeys.HUSHCAST_CUSTOM_SOUNDS_JSON] = LegacyCustomSounds.encode(migration.sounds)
                    true
                }
                LegacyCustomSounds.Migration.UpToDate -> true
                LegacyCustomSounds.Migration.Unreadable -> false
            }

        /**
         * One-time startup migration: custom sounds saved before 1.0.26 are written into the sound
         * list, so the mute/skip selection keys only mean "the selected sound" from then on.
         */
        suspend fun migrateLegacyCustomSoundsOnce() {
            dataStore.edit { preferences ->
                if (preferences[SettingsKeys.HUSHCAST_LEGACY_SOUNDS_MIGRATED] == true) return@edit
                // An unreadable list is left alone and retried next start; the read path still
                // shows the legacy sounds meanwhile.
                if (persistLegacySounds(preferences)) {
                    if (LegacyCustomSounds.isLeftoverMuteSelection(preferences[SettingsKeys.HUSHCAST_MUTE_ACTION_MODE])) {
                        preferences.remove(SettingsKeys.HUSHCAST_MUTE_CUSTOM_SOUND_URI)
                    }
                    preferences[SettingsKeys.HUSHCAST_LEGACY_SOUNDS_MIGRATED] = true
                }
            }
        }

        suspend fun renameCustomSound(id: String, newName: String) {
            val trimmed = newName.trim()
            if (trimmed.isEmpty()) return
            dataStore.edit { preferences ->
                val current = storedSoundsWithLegacy(preferences)
                val updated = current.map { if (it.id == id) it.copy(name = trimmed) else it }
                preferences[SettingsKeys.HUSHCAST_CUSTOM_SOUNDS_JSON] = LegacyCustomSounds.encode(updated)
            }
        }

        suspend fun removeCustomSound(id: String) {
            dataStore.edit { preferences ->
                val current = storedSoundsWithLegacy(preferences)
                val removed = current.firstOrNull { it.id == id }
                val updated = current.filterNot { it.id == id }
                preferences[SettingsKeys.HUSHCAST_CUSTOM_SOUNDS_JSON] = LegacyCustomSounds.encode(updated)
                if (removed != null) {
                    if (preferences[SettingsKeys.HUSHCAST_MUTE_CUSTOM_SOUND_URI] == removed.uri) {
                        preferences.remove(SettingsKeys.HUSHCAST_MUTE_CUSTOM_SOUND_URI)
                        // Without its sound, this mode has nothing to play: go back to the free tone.
                        if (preferences[SettingsKeys.HUSHCAST_MUTE_ACTION_MODE] == app.hushpod.automute.dsp.MuteActionMode.CUSTOM_SOUND.name) {
                            preferences[SettingsKeys.HUSHCAST_MUTE_ACTION_MODE] = app.hushpod.automute.dsp.MuteActionMode.BEEP.name
                        }
                    }
                    if (preferences[SettingsKeys.HUSHCAST_SPONSOR_SKIP_SOUND_URI] == removed.uri) {
                        preferences.remove(SettingsKeys.HUSHCAST_SPONSOR_SKIP_SOUND_URI)
                    }
                }
            }
        }
    }

    inner class Sync {
        val enable: Flow<Boolean> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.SYNC_ENABLE] ?: false
        }

        suspend fun setEnable(enable: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SYNC_ENABLE] = enable
        }

        val intervalMinutes: Flow<Int> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.SYNC_INTERVAL_MINUTES] ?: 60
        }

        suspend fun setIntervalMinutes(minutes: Int) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SYNC_INTERVAL_MINUTES] = minutes
        }

        val type: Flow<String> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.SYNC_TYPE] ?: "gpodder"
        }

        suspend fun setType(type: String) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SYNC_TYPE] = type
        }

        val baseUrl: Flow<String> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.SYNC_BASE_URL] ?: "https://gpodder.net"
        }

        suspend fun setBaseUrl(baseUrl: String) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SYNC_BASE_URL] = baseUrl
        }

        val deviceId: Flow<String> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.SYNC_DEVICE_ID] ?: ""
        }

        suspend fun setDeviceId(deviceId: String) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SYNC_DEVICE_ID] = deviceId
        }

        val deviceCaption: Flow<String> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.SYNC_DEVICE_CAPTION] ?: ""
        }

        suspend fun setDeviceCaption(deviceCaption: String) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SYNC_DEVICE_CAPTION] = deviceCaption
        }

        val username: Flow<String> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.SYNC_USERNAME] ?: ""
        }

        suspend fun setUsername(username: String) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SYNC_USERNAME] = username
        }

        val password: Flow<String> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.SYNC_PASSWORD] ?: ""
        }

        suspend fun setPassword(password: String) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SYNC_PASSWORD] = password
        }

        val auth: Flow<String> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.SYNC_AUTH] ?: ""
        }

        suspend fun setAuth(auth: String) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SYNC_AUTH] = auth
        }

        val timestampSubscriptions: Flow<Long> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.SYNC_TIMESTAMP_SUBSCRIPTIONS] ?: 0L
        }

        suspend fun setTimestampSubscriptions(timestamp: Long) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SYNC_TIMESTAMP_SUBSCRIPTIONS] = timestamp
        }

        val timestampEpisodeActions: Flow<Long> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.SYNC_TIMESTAMP_EPISODE_ACTIONS] ?: 0L
        }

        suspend fun setTimestampEpisodeActions(timestamp: Long) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SYNC_TIMESTAMP_EPISODE_ACTIONS] = timestamp
        }
    }

    inner class Privacy {
        val disableApplePodcastsApi: Flow<Boolean> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.PRIVACY_DISABLE_APPLE_PODCASTS_API] ?: false
            }

        suspend fun setDisableApplePodcastsApi(disable: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.PRIVACY_DISABLE_APPLE_PODCASTS_API] = disable
        }
    }

    /** Android Auto. */
    inner class Car {
        /** The car's tabs by key ([CarTabKeys]), first to last; the default order when never set. */
        val tabOrder: Flow<List<String>> = dataStore.data
            .map { preferences ->
                CarTabKeys.parse(preferences[SettingsKeys.CAR_TAB_ORDER].orEmpty())
            }

        suspend fun setTabOrder(order: List<String>) = dataStore.edit { preferences ->
            preferences[SettingsKeys.CAR_TAB_ORDER] = CarTabKeys.parse(order.joinToString(",")).joinToString(",")
        }

        /** A podcast's episode list in the car leaves out played episodes (all of them when every one is played). */
        val hidePlayedInPodcasts: Flow<Boolean> = dataStore.data
            .map { preferences -> preferences[SettingsKeys.CAR_HIDE_PLAYED_IN_PODCASTS] ?: false }

        suspend fun setHidePlayedInPodcasts(hide: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.CAR_HIDE_PLAYED_IN_PODCASTS] = hide
        }

        /** Whether the car's skip slot jumps to the next episode (default) or the next chapter. */
        val skipButtonMode: Flow<CarSkipButtonMode> = dataStore.data
            .map { preferences ->
                CarSkipButtonMode.fromRaw(preferences[SettingsKeys.CAR_SKIP_BUTTON_MODE])
            }

        suspend fun setSkipButtonMode(mode: CarSkipButtonMode) = dataStore.edit { preferences ->
            preferences[SettingsKeys.CAR_SKIP_BUTTON_MODE] = mode.name
        }
    }

    inner class Scanner {
        private val seenJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

        val scannerEnabled: Flow<Boolean> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.SCANNER_ENABLED] ?: true
        }

        suspend fun setScannerEnabled(enabled: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SCANNER_ENABLED] = enabled
            if (enabled) {
                val customRaw = preferences[SettingsKeys.APPEARANCE_BOTTOM_BAR_ITEMS]
                if (!customRaw.isNullOrBlank()) {
                    val tokens = customRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                    if ("SCANNER" !in tokens && tokens.size < 5) {
                        val mutable = tokens.toMutableList()
                        mutable.add(1.coerceAtMost(mutable.size), "SCANNER")
                        preferences[SettingsKeys.APPEARANCE_BOTTOM_BAR_ITEMS] = mutable.take(5).joinToString(",")
                    }
                }
            }
        }

        val scannerLayout: Flow<ScannerLayout> = dataStore.data.map { preferences ->
            val raw = preferences[SettingsKeys.SCANNER_LAYOUT]
            runCatching { raw?.let { ScannerLayout.valueOf(it) } }.getOrNull()
                ?: ScannerLayout.THUMB_ARC
        }

        suspend fun setScannerLayout(layout: ScannerLayout) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SCANNER_LAYOUT] = layout.name
        }

        val showPlaylistsOnScanner: Flow<Boolean> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.SCANNER_SHOW_PLAYLISTS] ?: true
        }

        suspend fun setShowPlaylistsOnScanner(show: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SCANNER_SHOW_PLAYLISTS] = show
        }

        val sfxEnabled: Flow<Boolean> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.SCANNER_SFX_ENABLED] ?: true
        }

        suspend fun setSfxEnabled(enabled: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SCANNER_SFX_ENABLED] = enabled
        }

        val hapticsEnabled: Flow<Boolean> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.SCANNER_HAPTICS_ENABLED] ?: true
        }

        suspend fun setHapticsEnabled(enabled: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SCANNER_HAPTICS_ENABLED] = enabled
        }

        val tuneMotionEnabled: Flow<Boolean> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.SCANNER_TUNE_MOTION_ENABLED] ?: true
        }

        suspend fun setTuneMotionEnabled(enabled: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SCANNER_TUNE_MOTION_ENABLED] = enabled
        }

        val loopAroundEnabled: Flow<Boolean> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.SCANNER_LOOP_AROUND_ENABLED] ?: true
        }

        suspend fun setLoopAroundEnabled(enabled: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SCANNER_LOOP_AROUND_ENABLED] = enabled
        }

        val swipeQueuePreference: Flow<SwipeQueuePreference> = dataStore.data.map { preferences ->
            val raw = preferences[SettingsKeys.SCANNER_SWIPE_QUEUE_PREF]
            runCatching { raw?.let { SwipeQueuePreference.valueOf(it) } }.getOrNull()
                ?: SwipeQueuePreference.ASK
        }

        suspend fun setSwipeQueuePreference(pref: SwipeQueuePreference) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SCANNER_SWIPE_QUEUE_PREF] = pref.name
        }

        val channelSeenTimestamps: Flow<Map<String, Long>> = dataStore.data.map { preferences ->
            val raw = preferences[SettingsKeys.SCANNER_CHANNEL_SEEN_JSON]
            if (raw.isNullOrBlank()) {
                emptyMap()
            } else {
                runCatching {
                    seenJson.decodeFromString<Map<String, Long>>(raw)
                }.getOrDefault(emptyMap())
            }
        }

        suspend fun markChannelSeen(sourceKey: String, epochMs: Long = System.currentTimeMillis()) =
            dataStore.edit { preferences ->
                val raw = preferences[SettingsKeys.SCANNER_CHANNEL_SEEN_JSON]
                val current = if (raw.isNullOrBlank()) {
                    emptyMap()
                } else {
                    runCatching { seenJson.decodeFromString<Map<String, Long>>(raw) }.getOrDefault(emptyMap())
                }
                val updated = current + (sourceKey to epochMs)
                preferences[SettingsKeys.SCANNER_CHANNEL_SEEN_JSON] =
                    kotlinx.serialization.json.Json.encodeToString(updated)
            }

        val fiveTabHintPending: Flow<Boolean> = dataStore.data.map { preferences ->
            val pending = preferences[SettingsKeys.SCANNER_FIVE_TAB_HINT_PENDING] ?: false
            val dismissed = preferences[SettingsKeys.SCANNER_FIVE_TAB_HINT_DISMISSED] ?: false
            pending && !dismissed
        }

        val upNextLastAddedAt: Flow<Long> = dataStore.data.map { preferences ->
            preferences[SettingsKeys.SCANNER_UP_NEXT_LAST_ADDED_AT] ?: 0L
        }

        suspend fun recordUpNextAdded(epochMs: Long = System.currentTimeMillis()) = dataStore.edit { preferences ->
            preferences[SettingsKeys.SCANNER_UP_NEXT_LAST_ADDED_AT] = epochMs
        }

        suspend fun dismissFiveTabHint() = dataStore.edit { preferences ->
            preferences[SettingsKeys.SCANNER_FIVE_TAB_HINT_DISMISSED] = true
            preferences[SettingsKeys.SCANNER_FIVE_TAB_HINT_PENDING] = false
        }

        /**
         * One-time bottom-bar migration for existing users who customized their bottom bar:
         * - If custom bottom bar has < 5 tabs and doesn't already include SCANNER, insert SCANNER at slot 2.
         * - If custom bottom bar already has 5 tabs without SCANNER, flag a one-time hint pointing to
         *   Settings -> Appearance -> Navigation.
         */
        suspend fun migrateCustomBottomBarOnce() = dataStore.edit { preferences ->
            if (preferences[SettingsKeys.SCANNER_BOTTOM_BAR_MIGRATED] == true) return@edit
            preferences[SettingsKeys.SCANNER_BOTTOM_BAR_MIGRATED] = true
            val scannerOn = preferences[SettingsKeys.SCANNER_ENABLED] ?: true
            if (!scannerOn) return@edit
            val customRaw = preferences[SettingsKeys.APPEARANCE_BOTTOM_BAR_ITEMS] ?: return@edit
            val tokens = customRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if ("SCANNER" in tokens) return@edit
            if (tokens.size < 5) {
                val mutable = tokens.toMutableList()
                val insertAt = 1.coerceAtMost(mutable.size)
                mutable.add(insertAt, "SCANNER")
                preferences[SettingsKeys.APPEARANCE_BOTTOM_BAR_ITEMS] = mutable.take(5).joinToString(",")
            } else {
                preferences[SettingsKeys.SCANNER_FIVE_TAB_HINT_PENDING] = true
            }
        }
    }

    inner class Debug {
        val enableUpdateNotification: Flow<Boolean> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.DEBUG_ENABLE_UPDATE_NOTIFICATION] ?: false
            }

        suspend fun setEnableUpdateNotification(enable: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.DEBUG_ENABLE_UPDATE_NOTIFICATION] = enable
        }

        val enableNightlyNotification: Flow<Boolean> = dataStore.data
            .map { preferences ->
                preferences[SettingsKeys.DEBUG_ENABLE_NIGHTLY_NOTIFICATION] ?: false
            }

        suspend fun setEnableNightlyNotification(enable: Boolean) = dataStore.edit { preferences ->
            preferences[SettingsKeys.DEBUG_ENABLE_NIGHTLY_NOTIFICATION] = enable
        }
    }
}

/** True when an existing user's install has never recorded the wizard either way: skip it. */
internal fun shouldSkipOobeForUpdatedInstall(
    oobeCompleted: Boolean?,
    isExistingUser: Boolean
): Boolean = oobeCompleted == null && isExistingUser

internal fun resolveOobeCompleted(
    oobeCompleted: Boolean?,
    legacySetupCompleted: Boolean?
): Boolean = oobeCompleted ?: legacySetupCompleted ?: false

/** Keys for the car's tabs. [PRIMARY] is Stations, or Up Next when stations are off. */
object CarTabKeys {
    const val PRIMARY = "primary"
    const val NEW = "new"
    const val PODCASTS = "podcasts"
    const val DOWNLOADS = "downloads"
    val DEFAULT = listOf(PRIMARY, NEW, PODCASTS, DOWNLOADS)

    /** The saved order: known keys once each, any missing ones added at the end in default order. */
    fun parse(raw: String): List<String> {
        val saved = raw.split(",").map { it.trim() }.filter { it in DEFAULT }.distinct()
        return saved + DEFAULT.filter { it !in saved }
    }
}

/** What one show does differently: word filtering on or off, and which kinds of ads to skip. Null follows the general setting. */
data class ShowFilterChoice(val wordMuting: Boolean?, val autoSkipClasses: Set<String>?)
