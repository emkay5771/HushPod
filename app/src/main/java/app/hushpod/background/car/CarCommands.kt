package app.hushpod.background.car

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import app.hushpod.CarSkipButtonMode
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.R
import app.hushpod.background.HushCastEngineBridge
import app.hushpod.ui.dialog.bottomsheet.media.formatAdDisplayLabel

/**
 * Android Auto's Now Playing extras: Skip sponsor / Undo, Skip episode / Undo, Next chapter, the live
 * subtitle, and plain-language errors.
 *
 * Android Auto shows the platform session's buttons, which the phone's notification shares, so all
 * of this is on only while the phone is connected to a car ("car mode"). Main thread only.
 */
@UnstableApi
class CarCommands(
    private val context: Context,
    private val strings: CarStrings,
    private val sessionPlayer: HushCastSessionPlayer,
    private val session: () -> MediaSession?,
    /** Rebuilds the session's buttons (PlaybackService.buildMediaButtons). */
    private val onButtonsChanged: () -> Unit,
    private val jumpToNextChapter: () -> Boolean,
    /** Asks the car to reload its lists (Up Next, New, Downloads). */
    private val onListsChanged: () -> Unit,
    /** Whether the playing episode can be skipped: a station's, or a playlist's with one after it. */
    private val canSkipEpisode: () -> Boolean = { false },
    /** Skips the playing episode (PlaybackService.skipCurrentEpisode), which calls [onEpisodeSkipped]. */
    private val skipEpisode: () -> Unit = {},
    /** Undoes a skip by its token (PlaybackService.undoSkip). */
    private val undoEpisodeSkip: (String) -> Unit = {},
    /** Whether the single skip slot jumps to the next episode (default) or the next chapter. */
    private val skipButtonMode: () -> CarSkipButtonMode = { CarSkipButtonMode.EPISODE }
) {
    private var carConnected = false
    private var skipAvailable = false
    /** The last episode skip, offered as "Undo episode skip" for [EPISODE_UNDO_MS]. */
    private var episodeUndoToken: String? = null
    private val handler = Handler(Looper.getMainLooper())

    val isCarMode: Boolean get() = carConnected

    var state: CarNowPlaying = CarNowPlaying.NONE
        private set

    // ---- car mode (see CarConnectionWatcher) ----

    fun setCarConnected(connected: Boolean) {
        if (connected == carConnected) return
        carConnected = connected
        if (connected) {
            state = CarNowPlaying.NONE
            refresh(forceButtons = true)
            scheduleTick()
        } else {
            handler.removeCallbacks(tick)
            handler.removeCallbacks(expireEpisodeUndo)
            episodeUndoToken = null
            state = CarNowPlaying.NONE
            sessionPlayer.subtitle = null
            clearError()
            onButtonsChanged()
        }
    }

    // ---- state ----

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            scheduleTick()
        }
    }

    private fun scheduleTick() {
        handler.removeCallbacks(tick)
        if (isCarMode && sessionPlayer.isPlaying) handler.postDelayed(tick, TICK_MS)
    }

    /** Recomputes the buttons and subtitle; buttons are rebuilt only when one appears or goes. */
    fun refresh(forceButtons: Boolean = false) {
        if (!isCarMode) return
        val next = compute()
        sessionPlayer.subtitle = next.subtitle
        val skippable = canSkipEpisode()
        val changed = (next.skipAdToMs != null) != (state.skipAdToMs != null) ||
            next.showUndo != state.showUndo ||
            next.hasNextChapter != state.hasNextChapter ||
            skippable != skipAvailable
        state = next
        skipAvailable = skippable
        if (changed || forceButtons) onButtonsChanged()
    }

    private fun compute(): CarNowPlaying {
        if (sessionPlayer.currentMediaItem == null) return CarNowPlaying.NONE
        val pos = sessionPlayer.currentPosition
        val observer = HushCastEngineBridge.adSkipObserver
        val ads = observer.getAdWindows().map {
            CarAd(it.startMs, it.endMs, formatAdDisplayLabel(it, context), observer.willAutoSkip(it))
        }
        val pending = HushCastEngineBridge.pendingUndoEvent.value
        val undoValid = pending != null &&
            HushCastEngineBridge.isUndoValid(pending, HushCastEngineBridge.currentEpisodeId, pos)
        return CarNowPlayingRules.compute(
            s = strings,
            positionMs = pos,
            sponsorSkippingOn = observer.policyMode != AdPolicyMode.OFF,
            ads = ads,
            undoValid = undoValid,
            undoAdLabel = pending?.event?.adWindow?.let { formatAdDisplayLabel(it, context) },
            undoSkippedMs = pending?.event?.let { (it.jumpedToMs - it.jumpedFromMs).coerceAtLeast(0L) } ?: 0L,
            chapters = HushCastEngineBridge.currentResolvedChapters.map { CarChapter(it.startMs, it.title) },
            skippedChapterStarts = HushCastEngineBridge.getSkippedChapterRanges().mapTo(HashSet()) { it.startMs }
        )
    }

    /** Player events that can change what Now Playing shows. */
    val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (!isCarMode) return
            if (events.containsAny(
                    Player.EVENT_POSITION_DISCONTINUITY,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED
                )
            ) {
                refresh()
                scheduleTick()
            }
            if (player.isPlaying && events.contains(Player.EVENT_IS_PLAYING_CHANGED)) clearError()
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) clearError()
            // The car keeps a list until told it changed: a new episode or queue, or a pause
            // (which saves the position shown as "31m left").
            if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TIMELINE_CHANGED) ||
                (events.contains(Player.EVENT_IS_PLAYING_CHANGED) && !player.isPlaying)
            ) listsChanged()
        }
    }

    /** Debounced, so a burst of player events reloads the car's lists once. */
    fun listsChanged() {
        if (!isCarMode) return
        handler.removeCallbacks(reloadLists)
        handler.postDelayed(reloadLists, LISTS_DELAY_MS)
    }

    private val reloadLists = Runnable { onListsChanged() }

    // ---- episode skips ----

    /**
     * An episode was skipped (this button, the steering wheel's Next, Assistant or the phone): offer Undo for a
     * while. Any thread.
     */
    fun onEpisodeSkipped(tokenId: String) {
        handler.post {
            if (!isCarMode) return@post
            episodeUndoToken = tokenId
            handler.removeCallbacks(expireEpisodeUndo)
            handler.postDelayed(expireEpisodeUndo, EPISODE_UNDO_MS)
            refresh(forceButtons = true)
        }
    }

    /** A skip was undone (here or on the phone): its Undo goes. Any thread. */
    fun onEpisodeSkipUndone(tokenId: String) {
        handler.post {
            if (episodeUndoToken != tokenId) return@post
            episodeUndoToken = null
            handler.removeCallbacks(expireEpisodeUndo)
            refresh(forceButtons = true)
        }
    }

    private val expireEpisodeUndo = Runnable {
        episodeUndoToken = null
        refresh(forceButtons = true)
    }

    // ---- buttons ----

    /** The car's extra buttons, in priority order, before Speed. Empty outside car mode. */
    fun buttons(): List<CommandButton> {
        if (!isCarMode) return emptyList()
        val list = ArrayList<CommandButton>(3)
        if (state.showUndo) {
            list += CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                .setCustomIconResId(R.drawable.ic_car_undo_ad)
                .setSessionCommand(SessionCommand(CarActions.UNDO_SKIP, Bundle.EMPTY))
                .setDisplayName(context.getString(R.string.car_action_undo_skip))
                .setSlots(CommandButton.SLOT_OVERFLOW)
                .build()
        } else if (state.skipAdToMs != null) {
            // ICON_UNDEFINED so Android Auto renders our AD skip icon instead of swapping in stock fast-forward.
            list += CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                .setCustomIconResId(R.drawable.ic_car_skip_ad)
                .setSessionCommand(SessionCommand(CarActions.SKIP_AD, Bundle.EMPTY))
                .setDisplayName(context.getString(R.string.car_action_skip_sponsor))
                .setSlots(CommandButton.SLOT_OVERFLOW)
                .build()
        }
        if (episodeUndoToken != null) {
            list += CommandButton.Builder(CommandButton.ICON_PREVIOUS)
                .setCustomIconResId(R.drawable.ic_car_undo_episode)
                .setSessionCommand(SessionCommand(CarActions.UNDO_SKIP_EPISODE, Bundle.EMPTY))
                .setDisplayName(context.getString(R.string.car_action_undo_skip_episode))
                .setSlots(CommandButton.SLOT_OVERFLOW)
                .build()
        } else if (skipButtonMode() == CarSkipButtonMode.CHAPTER && state.hasNextChapter) {
            list += CommandButton.Builder(CommandButton.ICON_NEXT)
                .setCustomIconResId(R.drawable.ic_car_skip_episode)
                .setSessionCommand(SessionCommand(CarActions.NEXT_CHAPTER, Bundle.EMPTY))
                .setDisplayName(context.getString(R.string.car_action_next_chapter))
                .setSlots(CommandButton.SLOT_OVERFLOW)
                .build()
        } else if (skipAvailable) {
            // The touchscreen's forward slot seeks, so this is the only way to skip an episode by touch.
            list += CommandButton.Builder(CommandButton.ICON_NEXT)
                .setCustomIconResId(R.drawable.ic_car_skip_episode)
                .setSessionCommand(SessionCommand(CarActions.SKIP_EPISODE, Bundle.EMPTY))
                .setDisplayName(context.getString(R.string.car_action_skip_episode))
                .setSlots(CommandButton.SLOT_OVERFLOW)
                .build()
        }
        return list
    }

    /** Runs a Now Playing button. Returns false for commands this class doesn't own. */
    fun handle(action: String): Boolean {
        when (action) {
            CarActions.SKIP_AD -> {
                // As the phone's sponsor row: seek to the ad's end, nothing else.
                compute().skipAdToMs?.let { sessionPlayer.seekTo(it) }
            }
            CarActions.UNDO_SKIP -> {
                // As the phone's Undo: play this ad once, from its start.
                val pending = HushCastEngineBridge.pendingUndoEvent.value
                if (pending != null &&
                    HushCastEngineBridge.isUndoValid(pending, HushCastEngineBridge.currentEpisodeId, sessionPlayer.currentPosition)
                ) {
                    val start = pending.event.adWindow.startMs
                    HushCastEngineBridge.adSkipObserver.bypassAd(start)
                    HushCastEngineBridge.revertSavingsForAdStart(context, start)
                    sessionPlayer.seekTo(start)
                    HushCastEngineBridge.clearPendingUndo()
                }
            }
            CarActions.NEXT_CHAPTER -> jumpToNextChapter()
            CarActions.SKIP_EPISODE -> if (skipAvailable) skipEpisode()
            CarActions.UNDO_SKIP_EPISODE -> episodeUndoToken?.let { token ->
                // Back to Skip episode now: onEpisodeSkipUndone won't find this token any more.
                episodeUndoToken = null
                handler.removeCallbacks(expireEpisodeUndo)
                undoEpisodeSkip(token)
                refresh(forceButtons = true)
            }
            else -> return false
        }
        refresh()
        return true
    }

    // ---- errors (VI-1: plain words, check the phone only when it's safe) ----

    private var errorShown = false

    fun onPlayerError(error: PlaybackException, isLocalFile: Boolean) {
        if (!isCarMode) return
        val text = when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                context.getString(R.string.car_error_offline)
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION ->
                if (isLocalFile) context.getString(R.string.car_error_file_missing)
                else context.getString(R.string.car_error_generic)
            else -> context.getString(R.string.car_error_generic)
        }
        showError(PlaybackException(text, null, error.errorCode))
    }

    /** A voice request found nothing. A passing message; playback is untouched. */
    fun showNotFound(query: String, controller: MediaSession.ControllerInfo? = null) {
        if (controller == null && !isCarMode) return
        showNotice(context.getString(R.string.car_error_not_found, query), SessionError.ERROR_UNKNOWN, controller)
    }

    /** A book stopped where it isn't filtered yet. The phone asks what to do; the car only says why it's quiet. */
    fun showHeld(text: String) {
        if (isCarMode) showNotice(text, SessionError.ERROR_INVALID_STATE)
    }

    /**
     * A passing message for [controller] (the one that asked), or for the car through the platform session
     * when null. It's a non-fatal error: the car shows it briefly and the player's state is untouched, unlike
     * [showError], which puts the session in an error state until cleared.
     */
    fun showNotice(text: String, code: Int, controller: MediaSession.ControllerInfo? = null) {
        val s = session() ?: return
        val target = controller ?: s.mediaNotificationControllerInfo
        val error = SessionError(code, text)
        if (target != null) s.sendError(target, error) else s.sendError(error)
    }

    private fun showError(e: PlaybackException) {
        val s = session() ?: return
        val target = s.mediaNotificationControllerInfo
        if (target != null) s.setPlaybackException(target, e) else s.setPlaybackException(e)
        errorShown = true
    }

    fun clearError() {
        if (!errorShown) return
        errorShown = false
        val s = session() ?: return
        val target = s.mediaNotificationControllerInfo
        if (target != null) s.setPlaybackException(target, null) else s.setPlaybackException(null)
    }

    fun destroy() {
        handler.removeCallbacksAndMessages(null)
        carConnected = false
    }

    companion object {
        private const val TICK_MS = 1000L
        private const val LISTS_DELAY_MS = 1500L
        /** How long "Undo episode skip" stays: long enough to reach at a glance, short enough not to linger. */
        private const val EPISODE_UNDO_MS = 10_000L
    }
}
