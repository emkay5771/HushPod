package app.hushpod.background.car

import android.os.Bundle
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import app.hushpod.automute.dsp.SkipAwareSeekCalculator
import app.hushpod.background.HushCastEngineBridge
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * The player the media session sees. It wraps ExoPlayer for three things:
 * - **Ad-aware ±seek:** the back and forward buttons step over skipped ads and chapters.
 * - **`hold_until_clean` seek clamping:** when strict hold is active on an episode still being checked,
 *   forward seeks cannot jump past the checked audio ceiling.
 * - **Live subtitle:** while [subtitle] is set (car mode only), it replaces the line under the episode
 *   title: the ad, the skipped ad, or the chapter. The episode itself is unchanged.
 */
@UnstableApi
class HushCastSessionPlayer(
    private val player: Player,
    private val seekBackIncrementMs: () -> Long,
    private val seekForwardIncrementMs: () -> Long
) : ForwardingSimpleBasePlayer(player) {

    /** Main thread only. Null shows the podcast's name. */
    var subtitle: String? = null
        set(value) {
            if (field == value) return
            field = value
            invalidateState()
        }

    override fun getState(): State {
        val state = super.getState()
        val text = subtitle ?: return state
        if (state.timeline.isEmpty) return state
        val metadata = state.currentMetadata.buildUpon().setSubtitle(text)
        // The podcast link belongs to the podcast's name, not to this line.
        state.currentMetadata.extras?.takeIf { it.containsKey(CarKeys.SUBTITLE_LINK_MEDIA_ID) }?.let { extras ->
            metadata.setExtras(Bundle(extras).apply { remove(CarKeys.SUBTITLE_LINK_MEDIA_ID) })
        }
        return state.buildUpon()
            .setPlaylist(
                state.timeline,
                state.currentTracks,
                metadata.build()
            )
            .build()
    }

    private fun clampToCheckedCeiling(targetMs: Long): Long {
        // In a book the player asks what to do past there (PlaybackService.onSeekInBook).
        if (app.hushpod.local.LocalAudio.isLocal(HushCastEngineBridge.currentEpisodeId)) return targetMs
        val ceiling = HushCastEngineBridge.checkedAudioCeilingMs
        if (ceiling < 0L || ceiling == Long.MAX_VALUE) return targetMs
        val safeMax = (ceiling - 2_000L).coerceAtLeast(player.currentPosition.coerceAtLeast(0L))
        return targetMs.coerceAtMost(safeMax)
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when (seekCommand) {
            Player.COMMAND_SEEK_FORWARD -> {
                val ranges = HushCastEngineBridge.getActiveSkipRanges()
                val rawTarget = if (ranges.isNotEmpty()) {
                    SkipAwareSeekCalculator.computeForwardTargetMs(
                        fromMs = player.currentPosition,
                        incrementMs = seekForwardIncrementMs(),
                        durationMs = player.duration,
                        skipRanges = ranges
                    )
                } else {
                    val dur = player.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                    (player.currentPosition + seekForwardIncrementMs()).coerceAtMost(dur)
                }
                val clamped = clampToCheckedCeiling(rawTarget)
                if (ranges.isNotEmpty() || clamped != rawTarget) {
                    player.seekTo(clamped)
                    return Futures.immediateVoidFuture()
                }
            }
            Player.COMMAND_SEEK_BACK -> {
                val ranges = HushCastEngineBridge.getActiveSkipRanges()
                if (ranges.isNotEmpty()) {
                    player.seekTo(
                        SkipAwareSeekCalculator.computeBackTargetMs(
                            fromMs = player.currentPosition,
                            incrementMs = seekBackIncrementMs(),
                            skipRanges = ranges
                        )
                    )
                    return Futures.immediateVoidFuture()
                }
            }
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM -> {
                if (positionMs > player.currentPosition) {
                    val clamped = clampToCheckedCeiling(positionMs)
                    if (clamped != positionMs) {
                        return super.handleSeek(mediaItemIndex, clamped, seekCommand)
                    }
                }
            }
            Player.COMMAND_SEEK_TO_MEDIA_ITEM -> {
                if (mediaItemIndex == player.currentMediaItemIndex && positionMs > player.currentPosition) {
                    val clamped = clampToCheckedCeiling(positionMs)
                    if (clamped != positionMs) {
                        return super.handleSeek(mediaItemIndex, clamped, seekCommand)
                    }
                }
            }
            else -> Unit
        }
        return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
    }
}
