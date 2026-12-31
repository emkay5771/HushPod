package app.hushpod.background

import android.os.Bundle
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import app.hushpod.HeadsetNextAction
import app.hushpod.HeadsetPrevAction
import app.hushpod.R
import app.hushpod.api.db.model.MediaMetadataExtra
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.background.car.CarActions
import app.hushpod.background.car.CarIds
import app.hushpod.background.car.CarKeys
import app.hushpod.background.car.CarResume
import app.hushpod.background.car.CarSections
import app.hushpod.manager.DownloadManager
import app.hushpod.utils.getEpisodeId
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.withContext

@UnstableApi
class MediaLibrarySessionCallback(
    val service: PlaybackService
) : MediaLibrarySession.Callback {

    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.Main + job)

    /** The last search, so the car's result request doesn't run it twice. */
    @Volatile
    private var lastSearch: Pair<String, List<MediaItem>>? = null

    fun destroy() {
        job.cancel()
    }

    override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo
    ): MediaSession.ConnectionResult {
        val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
            .add(SessionCommand(COMMAND_SLEEP_TIMER_SET, Bundle.EMPTY))
            .add(SessionCommand(COMMAND_SLEEP_TIMER_GET, Bundle.EMPTY))
            .add(SessionCommand(COMMAND_CYCLE_SPEED, Bundle.EMPTY))
            .add(SessionCommand(COMMAND_SET_SEEK_BACK_INCREMENT, Bundle.EMPTY))
            .add(SessionCommand(COMMAND_SET_SEEK_FORWARD_INCREMENT, Bundle.EMPTY))
            .add(SessionCommand(app.hushpod.scanner.PlaybackOrchestrator.COMMAND_TUNE_SOURCE, Bundle.EMPTY))
            .add(SessionCommand(app.hushpod.scanner.PlaybackOrchestrator.COMMAND_TUNE_ADJACENT, Bundle.EMPTY))
            .add(SessionCommand(app.hushpod.scanner.PlaybackOrchestrator.COMMAND_STATION_DISMISS_CURRENT, Bundle.EMPTY))
            .add(SessionCommand(app.hushpod.scanner.PlaybackOrchestrator.COMMAND_SKIP_EPISODE, Bundle.EMPTY))
            .add(SessionCommand(app.hushpod.scanner.PlaybackOrchestrator.COMMAND_UNDO_SKIP, Bundle.EMPTY))
            .add(SessionCommand(app.hushpod.scanner.PlaybackOrchestrator.COMMAND_MARK_PLAYED_AND_NEXT, Bundle.EMPTY))
            .apply {
                (CarActions.ROW + CarActions.NOW_PLAYING).forEach { add(SessionCommand(it, Bundle.EMPTY)) }
            }
            .build()

        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailableSessionCommands(sessionCommands)
            .setAvailablePlayerCommands(MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
            .build()
    }

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle
    ): ListenableFuture<SessionResult> {
        when (customCommand.customAction) {

            COMMAND_SLEEP_TIMER_SET -> {
                val mode = customCommand.customExtras.getString("mode")
                when (mode) {
                    "END_OF_EPISODE" -> {
                        service.startSleepTimerEndOfEpisode(
                            approxTrigger = customCommand.customExtras.getLong("approxTrigger", 0L)
                        )
                    }
                    "END_OF_CHAPTER" -> {
                        val posMs = customCommand.customExtras.getLong("positionMs", -1L)
                        if (posMs >= 0L) {
                            service.startSleepTimerAtPosition(
                                positionMs = posMs,
                                approxTrigger = customCommand.customExtras.getLong("approxTrigger", 0L)
                            )
                        }
                    }
                    else -> {
                        val trigger = customCommand.customExtras.getLong("trigger")
                        if (trigger != 0L) {
                            service.startSleepTimer(trigger = trigger)
                        } else {
                            service.stopSleepTimer()
                        }
                    }
                }

                return Futures.immediateFuture(
                    SessionResult(SessionResult.RESULT_SUCCESS)
                )
            }

            COMMAND_SLEEP_TIMER_GET -> {
                val extras = Bundle().apply {
                    putLong("trigger", service.sleepTimerTrigger ?: 0L)
                }

                return Futures.immediateFuture(
                    SessionResult(SessionResult.RESULT_SUCCESS, extras)
                )
            }

            COMMAND_CYCLE_SPEED -> {
                val currentSpeed = session.player.playbackParameters.speed
                val presets = service.speedPresets.sorted()
                val nextSpeed = presets.firstOrNull { it > currentSpeed + 0.01f } ?: presets.firstOrNull() ?: 1.0f
                // Saves to the podcast's own speed or the global one, whichever is in effect.
                service.applyUserSpeed(nextSpeed)

                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }

            COMMAND_SET_SEEK_BACK_INCREMENT -> {
                val increment = customCommand.customExtras.getLong("increment")
                service.updateSeekBackIncrement(increment)

                return Futures.immediateFuture(
                    SessionResult(SessionResult.RESULT_SUCCESS)
                )
            }

            COMMAND_SET_SEEK_FORWARD_INCREMENT -> {
                val increment = customCommand.customExtras.getLong("increment")
                service.updateSeekForwardIncrement(increment)

                return Futures.immediateFuture(
                    SessionResult(SessionResult.RESULT_SUCCESS)
                )
            }

            app.hushpod.scanner.PlaybackOrchestrator.COMMAND_TUNE_SOURCE -> {
                val target = customCommand.customExtras.getString(app.hushpod.scanner.PlaybackOrchestrator.EXTRA_SOURCE_RAW)
                    ?: args.getString(app.hushpod.scanner.PlaybackOrchestrator.EXTRA_SOURCE_RAW)
                    ?: PlaybackStatePrefs.SOURCE_UP_NEXT
                val autoPlay = if (customCommand.customExtras.containsKey(app.hushpod.scanner.PlaybackOrchestrator.EXTRA_AUTO_PLAY)) {
                    customCommand.customExtras.getBoolean(app.hushpod.scanner.PlaybackOrchestrator.EXTRA_AUTO_PLAY, true)
                } else {
                    args.getBoolean(app.hushpod.scanner.PlaybackOrchestrator.EXTRA_AUTO_PLAY, true)
                }
                return scope.future {
                    val ok = service.tuneToSource(target, autoPlay = autoPlay)
                    SessionResult(if (ok) SessionResult.RESULT_SUCCESS else SessionError.ERROR_INVALID_STATE)
                }
            }

            app.hushpod.scanner.PlaybackOrchestrator.COMMAND_TUNE_ADJACENT -> {
                val dir = if (customCommand.customExtras.containsKey(app.hushpod.scanner.PlaybackOrchestrator.EXTRA_DIRECTION)) {
                    customCommand.customExtras.getInt(app.hushpod.scanner.PlaybackOrchestrator.EXTRA_DIRECTION, 1)
                } else {
                    args.getInt(app.hushpod.scanner.PlaybackOrchestrator.EXTRA_DIRECTION, 1)
                }
                val defaultPlay = session.player.playWhenReady
                val autoPlay = if (customCommand.customExtras.containsKey(app.hushpod.scanner.PlaybackOrchestrator.EXTRA_AUTO_PLAY)) {
                    customCommand.customExtras.getBoolean(app.hushpod.scanner.PlaybackOrchestrator.EXTRA_AUTO_PLAY, defaultPlay)
                } else {
                    args.getBoolean(app.hushpod.scanner.PlaybackOrchestrator.EXTRA_AUTO_PLAY, defaultPlay)
                }
                return scope.future {
                    val ok = service.tuneAdjacentChannel(dir, autoPlay = autoPlay)
                    SessionResult(if (ok) SessionResult.RESULT_SUCCESS else SessionError.ERROR_INVALID_STATE)
                }
            }

            app.hushpod.scanner.PlaybackOrchestrator.COMMAND_STATION_DISMISS_CURRENT -> {
                return scope.future {
                    val ok = service.dismissCurrentStationEpisode()
                    SessionResult(if (ok) SessionResult.RESULT_SUCCESS else SessionError.ERROR_INVALID_STATE)
                }
            }

            app.hushpod.scanner.PlaybackOrchestrator.COMMAND_SKIP_EPISODE -> {
                return scope.future {
                    val result = service.skipCurrentEpisode()
                    if (result != null) SessionResult(SessionResult.RESULT_SUCCESS, result.toBundle())
                    else SessionResult(SessionError.ERROR_INVALID_STATE)
                }
            }

            app.hushpod.scanner.PlaybackOrchestrator.COMMAND_MARK_PLAYED_AND_NEXT -> {
                return scope.future {
                    val result = service.markCurrentPlayedAndNext()
                    if (result != null) SessionResult(SessionResult.RESULT_SUCCESS, result.toBundle())
                    else SessionResult(SessionError.ERROR_INVALID_STATE)
                }
            }

            app.hushpod.scanner.PlaybackOrchestrator.COMMAND_UNDO_SKIP -> {
                val tokenId = customCommand.customExtras.getString(app.hushpod.scanner.PlaybackOrchestrator.EXTRA_TOKEN_ID)
                    ?: args.getString(app.hushpod.scanner.PlaybackOrchestrator.EXTRA_TOKEN_ID)
                    ?: return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
                return scope.future {
                    val ok = service.undoSkip(tokenId)
                    SessionResult(if (ok) SessionResult.RESULT_SUCCESS else SessionError.ERROR_INVALID_STATE)
                }
            }

            in CarActions.NOW_PLAYING -> {
                val handled = service.carCommands?.handle(customCommand.customAction) == true
                return Futures.immediateFuture(
                    SessionResult(if (handled) SessionResult.RESULT_SUCCESS else SessionError.ERROR_NOT_SUPPORTED)
                )
            }

            in CarActions.ROW -> return onRowAction(session, customCommand.customAction, args)

            else -> return super.onCustomCommand(session, controller, customCommand, args)
        }
    }

    // ---- Android Auto row actions: Add to Up Next, Download, Mark played ----

    private fun onRowAction(
        session: MediaSession,
        action: String,
        args: Bundle
    ): ListenableFuture<SessionResult> = scope.future {
        // Rows inside a station or playlist carry the channel in their id ("station:<id>/episode:<id>").
        val episodeId = args.getString(MediaConstants.EXTRA_KEY_MEDIA_ID)?.let { CarIds.episodeIdOf(it) }
        val bundle = episodeId?.let { withContext(Dispatchers.IO) { service.db.podcastEpisodes().getSyncNullable(it) } }
            ?: return@future SessionResult(SessionError.ERROR_BAD_VALUE)

        val message = when (action) {
            CarActions.ADD_UP_NEXT -> {
                service.addToUpNextFromCar(bundle)
                R.string.car_result_added_up_next
            }
            CarActions.DOWNLOAD -> {
                withContext(Dispatchers.IO) {
                    DownloadManager.downloadEpisode(service, service.db, bundle.episode.id)
                }
                R.string.car_result_downloading
            }
            CarActions.MARK_PLAYED -> {
                withContext(Dispatchers.IO) {
                    service.db.podcastEpisodePlayStates().upsertPlayed(bundle.episode.id, true)
                    service.db.podcastEpisodes().unnewAndUpdateNewEpisodesCount(bundle.episode.origin, bundle.episode.id)
                    app.hushpod.scanner.PlaybackOrchestrator.onEpisodeCompletedGlobally(service.db, bundle.episode.id)
                }
                R.string.car_result_marked_played
            }
            else -> return@future SessionResult(SessionError.ERROR_NOT_SUPPORTED)
        }
        notifyCarListsChanged(session, bundle.episode.origin)
        SessionResult(
            SessionResult.RESULT_SUCCESS,
            Bundle().apply {
                putString(CarKeys.ACTION_RESULT_MESSAGE, service.getString(message))
                putBoolean(CarKeys.ACTION_RESULT_REFRESH_ITEM, true)
            }
        )
    }

    /**
     * Asks the car to reload the lists an episode change can show up in: the tabs, the Up Next channel, the
     * playing station or playlist and any the car has open. Main thread.
     */
    fun notifyCarListsChanged(session: MediaSession, origin: String? = null) {
        val library = session as? MediaLibrarySession ?: return
        val parents = linkedSetOf(
            CarIds.TAB_STATIONS, CarIds.TAB_UP_NEXT, CarIds.TAB_NEW, CarIds.TAB_DOWNLOADS, CarIds.LEGACY_CONTINUE,
            CarIds.CHANNEL_UP_NEXT
        )
        val active = PlaybackStatePrefs.loadParsedActiveSource(service)
        if (active !is ActivePlaybackSource.UpNext) parents += CarIds.channel(active)
        parents += service.carLibrary.openedChannelLists()
        if (origin != null) parents += CarIds.podcast(origin)
        for (id in parents) library.notifyChildrenChanged(id, 1, null)
    }

    override fun onPlayerCommandRequest(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        playerCommand: Int
    ): Int {
        if (playerCommand == Player.COMMAND_SEEK_TO_PREVIOUS && service.headsetPrevAction == HeadsetPrevAction.SKIP_BACK) {
            session.player.seekBack()
            return SessionResult.RESULT_INFO_SKIPPED
        } else if (playerCommand == Player.COMMAND_SEEK_TO_NEXT || playerCommand == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM) {
            // The app's own UI never sends a bare next-item seek for station content (Mark played removes the
            // item instead), so a next-item seek here is a car/headset Next.
            val isCar = controller.packageName == "com.google.android.projection.gearhead" ||
                controller.packageName == "com.google.android.gms" ||
                playerCommand == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
            val activeSource = PlaybackStatePrefs.loadParsedActiveSource(service)
            if (isCar && (activeSource is ActivePlaybackSource.Station || activeSource is ActivePlaybackSource.Playlist)) {
                scope.future { service.dismissCurrentStationEpisode() }
                return SessionResult.RESULT_INFO_SKIPPED
            }
            when (service.headsetNextAction) {
                HeadsetNextAction.SKIP_FORWARD -> {
                    session.player.seekForward()
                    return SessionResult.RESULT_INFO_SKIPPED
                }
                HeadsetNextAction.NEXT_CHAPTER -> {
                    if (!service.jumpToNextChapter()) {
                        session.player.seekForward()
                    }
                    return SessionResult.RESULT_INFO_SKIPPED
                }
                HeadsetNextAction.NEXT_EPISODE -> {
                    if (activeSource is ActivePlaybackSource.Station || activeSource is ActivePlaybackSource.Playlist) {
                        scope.future { service.dismissCurrentStationEpisode() }
                        return SessionResult.RESULT_INFO_SKIPPED
                    }
                }
            }
        }

        return super.onPlayerCommandRequest(session, controller, playerCommand)
    }

    override fun onPlaybackResumption(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        isForPlayback: Boolean
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        return scope.future(Dispatchers.IO) {
            val items = if (isForPlayback) resumptionItems() else resumptionPreview()
            items ?: throw UnsupportedOperationException("No episode to resume")
        }
    }

    /**
     * What Play resumes: the active station or playlist (tuned the same way as from the phone), else Up Next
     * from the last episode played, unless it was finished.
     */
    private suspend fun resumptionItems(): MediaSession.MediaItemsWithStartPosition? {
        val activeSource = PlaybackStatePrefs.loadParsedActiveSource(service)
        if (activeSource !is ActivePlaybackSource.UpNext) {
            val resolved = withContext(Dispatchers.Main) { service.tuneForRequest(activeSource) }
            if (resolved != null) {
                return MediaSession.MediaItemsWithStartPosition(
                    resolved.mediaItems,
                    resolved.startIndex,
                    resolved.startPositionMs
                )
            }
        }
        val upNext = upNextResumption(limit = Int.MAX_VALUE) ?: return null
        if (activeSource !is ActivePlaybackSource.UpNext) {
            PlaybackStatePrefs.saveActiveSource(service, PlaybackStatePrefs.SOURCE_UP_NEXT)
        }
        return upNext
    }

    /**
     * The episode a resume would start with, for the system's media controls (Media3 asks before anything
     * plays). Cheap and without side effects: no lineup is built and nothing is saved.
     */
    private suspend fun resumptionPreview(): MediaSession.MediaItemsWithStartPosition? {
        val activeRaw = PlaybackStatePrefs.loadActiveSource(service)
        val resumeId = when (val source = PlaybackStatePrefs.parseSource(activeRaw)) {
            is ActivePlaybackSource.Station -> service.db.stations().getStationSync(source.stationId)?.station?.resumeEpisodeId
            is ActivePlaybackSource.Playlist -> service.db.lists().getSync(source.listId)?.resumeEpisodeId
            is ActivePlaybackSource.UpNext -> null
        }
        val resume = resumeId?.takeIf { it.isNotBlank() }
            ?.let { service.db.podcastEpisodes().getSyncNullable(it) }
            ?.takeIf { it.playState?.played != true }
        if (resume != null) {
            return MediaSession.MediaItemsWithStartPosition(
                listOf(resume.createMediaItem(service, activeSource = activeRaw)),
                0,
                CarResume.startPositionMs(resume.playState?.state, played = false)
            )
        }
        return upNextResumption(limit = 1)
    }

    /** Up Next from the last episode played (skipped when finished), then the saved queue; [limit] items at most. */
    private suspend fun upNextResumption(limit: Int): MediaSession.MediaItemsWithStartPosition? {
        val queuedIds = service.db.playbackQueue().getQueueSync().map { it.episodeId }
        val lastId = service.db.podcastHistory().getLast().first()?.episode?.id
        val lastBundle = lastId?.let { service.db.podcastEpisodes().getSyncNullable(it) }
        val order = CarResume.upNextOrder(
            lastBundle?.let { CarResume.LastPlayed(it.episode.id, it.playState?.played == true) },
            queuedIds
        ).take(limit)
        if (order.isEmpty()) return null
        val byId = order.chunked(250).flatMap { service.db.podcastEpisodes().getByIds(it) }.associateBy { it.episode.id }
        val bundles = order.mapNotNull { byId[it] }
        val first = bundles.firstOrNull() ?: return null
        val upNextSrc = PlaybackStatePrefs.SOURCE_UP_NEXT
        return MediaSession.MediaItemsWithStartPosition(
            bundles.map { it.createMediaItem(service, activeSource = upNextSrc) },
            0,
            CarResume.startPositionMs(first.playState?.state, first.playState?.played == true)
        )
    }

    // ---- browse tree (Android Auto and other media browsers) ----

    override fun onGetLibraryRoot(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<MediaItem>> {
        params?.extras?.let { hints ->
            if (app.hushpod.BuildConfig.DEV_TOOLS) {
                Log.i("HushCastCar", "Root hints from ${browser.packageName}: " +
                    hints.keySet().joinToString { "$it=${hints.get(it)}" })
            }
            if (hints.containsKey(MediaConstants.EXTRAS_KEY_ROOT_CHILDREN_LIMIT)) {
                service.carLibrary.rootLimit = hints.getInt(MediaConstants.EXTRAS_KEY_ROOT_CHILDREN_LIMIT, 4)
            }
        }
        val extras = Bundle().apply {
            // Podcasts as tiles, episodes as rows.
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
        }

        return Futures.immediateFuture(
            LibraryResult.ofItem(
                service.carItems.root(),
                MediaLibraryService.LibraryParams.Builder()
                    .setExtras(extras)
                    .build()
            )
        )
    }

    override fun onGetChildren(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        return scope.future(Dispatchers.IO) {
            val items = service.carLibrary.children(parentId)
            app.hushpod.background.car.StationMosaicProvider.grantReadPermission(service, browser.packageName, items)
            LibraryResult.ofItemList(ImmutableList.copyOf(CarSections.page(items, page, pageSize)), params)
        }
    }

    override fun onGetItem(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        mediaId: String
    ): ListenableFuture<LibraryResult<MediaItem>> {
        return scope.future(Dispatchers.IO) {
            service.carLibrary.item(mediaId)?.let { item ->
                app.hushpod.background.car.StationMosaicProvider.grantReadPermission(service, browser.packageName, listOf(item))
                LibraryResult.ofItem(item, null)
            } ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }
    }

    // ---- search (F13) ----

    override fun onSearch(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<Void>> {
        return scope.future {
            val results = withContext(Dispatchers.IO) { service.carLibrary.search(query) }
            lastSearch = query to results
            session.notifySearchResultChanged(browser, query, results.size, params)
            LibraryResult.ofVoid()
        }
    }

    override fun onGetSearchResult(
        session: MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        page: Int,
        pageSize: Int,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        return scope.future(Dispatchers.IO) {
            val results = lastSearch?.takeIf { it.first == query }?.second
                ?: service.carLibrary.search(query)
            val pageItems = CarSections.page(results, page, pageSize)
            app.hushpod.background.car.StationMosaicProvider.grantReadPermission(service, browser.packageName, pageItems)
            LibraryResult.ofItemList(ImmutableList.copyOf(pageItems), params)
        }
    }

    // ---- playing from the car: rows, voice (F14) ----

    /** A request with no id and no URI: a voice search ("play Serial"), possibly empty ("play HushCast"). */
    private fun isVoiceRequest(items: List<MediaItem>): Boolean {
        val item = items.singleOrNull() ?: return false
        return item.localConfiguration == null &&
            item.mediaId.isEmpty() &&
            item.requestMetadata.mediaUri == null
    }

    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>
    ): ListenableFuture<List<MediaItem>> {
        return scope.future(Dispatchers.IO) {
            if (isVoiceRequest(mediaItems)) {
                val query = mediaItems.single().requestMetadata.searchQuery.orEmpty()
                val matchedChannel = service.carLibrary.resolveVoiceChannel(query)
                if (matchedChannel != null) {
                    return@future tuneCarChannel(mediaSession, controller, matchedChannel).mediaItems
                }
                val bundle = resolveVoiceOrNotify(query, controller) ?: throw NoSuchElementException(query)
                return@future listOf(bundle.createMediaItem(service))
            }
            val single = mediaItems.singleOrNull()
            if (single != null && single.localConfiguration == null) {
                // A station or playlist tile tunes to it. (An episode row inside one is added as the episode.)
                channelOf(single.mediaId)?.let { channel ->
                    return@future tuneCarChannel(mediaSession, controller, channel).mediaItems
                }
                if (single.mediaId.startsWith(CarIds.PODCAST_PREFIX)) {
                    val bundle = service.carLibrary.pickPodcastEpisode(single.mediaId)
                        ?: nothingToPlay(mediaSession, controller, "Nothing left in ${single.mediaId}")
                    return@future listOf(bundle.createMediaItem(service))
                }
            }
            mediaItems.mapNotNull { item ->
                if (item.localConfiguration != null) return@mapNotNull item
                val episodeId = CarIds.episodeIdOf(item.mediaId) ?: return@mapNotNull item
                service.db.podcastEpisodes().getNullable(episodeId).first()?.createMediaItem(service)
            }
        }
    }

    /** The channel a station, playlist or Up Next tile tunes to; null for anything else. */
    private fun channelOf(mediaId: String): ActivePlaybackSource? =
        if (mediaId == CarIds.CHANNEL_UP_NEXT) ActivePlaybackSource.UpNext else CarIds.channelSource(mediaId)

    override fun onSetMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        return scope.future(Dispatchers.IO) {
            if (isVoiceRequest(mediaItems)) {
                val query = mediaItems.single().requestMetadata.searchQuery.orEmpty()
                if (query.isBlank()) {
                    return@future resumptionItems() ?: nothingToPlay(mediaSession, controller, "Nothing to resume")
                }
                val matchedChannel = service.carLibrary.resolveVoiceChannel(query)
                if (matchedChannel != null) {
                    return@future tuneCarChannel(mediaSession, controller, matchedChannel)
                }
                val bundle = resolveVoiceOrNotify(query, controller) ?: throw NoSuchElementException(query)
                return@future playKeepingQueue(mediaSession, bundle)
            }

            val single = mediaItems.singleOrNull()
            if (single != null && single.localConfiguration == null) {
                val episode = CarIds.parseEpisode(single.mediaId)
                val channel = channelOf(single.mediaId)
                    ?: episode?.channelId?.let { CarIds.channelSource(it) }
                when {
                    // A tile tunes to its channel; an episode row inside a station or playlist plays that
                    // episode there, keeping the channel's order after it.
                    channel != null -> return@future tuneCarChannel(mediaSession, controller, channel, episode?.episodeId)
                    episode != null -> {
                        val bundle = service.db.podcastEpisodes().getSyncNullable(episode.episodeId)
                        if (bundle != null) return@future playKeepingQueue(mediaSession, bundle)
                    }
                    // A podcast tile played whole: its episode in progress, else the next unplayed.
                    single.mediaId.startsWith(CarIds.PODCAST_PREFIX) -> {
                        val bundle = service.carLibrary.pickPodcastEpisode(single.mediaId)
                            ?: nothingToPlay(mediaSession, controller, "Nothing left in ${single.mediaId}")
                        return@future playKeepingQueue(mediaSession, bundle)
                    }
                }
            }

            val resolved = mediaItems.mapNotNull { item ->
                if (item.localConfiguration != null) return@mapNotNull item
                val episodeId = CarIds.episodeIdOf(item.mediaId) ?: return@mapNotNull item
                service.db.podcastEpisodes().getNullable(episodeId).first()?.createMediaItem(service)
            }
            MediaSession.MediaItemsWithStartPosition(
                resolved,
                startIndex.coerceIn(0, (resolved.size - 1).coerceAtLeast(0)),
                startPositionMs
            )
        }
    }

    /**
     * Tunes to [target] for a car request, the way the phone tunes ([PlaybackService.tuneForRequest]), starting
     * with [specificEpisodeId] when given. With nothing to play, the car gets a passing "All caught up" message
     * and the request fails, so what was playing carries on.
     */
    private suspend fun tuneCarChannel(
        session: MediaSession,
        controller: MediaSession.ControllerInfo?,
        target: ActivePlaybackSource,
        specificEpisodeId: String? = null
    ): MediaSession.MediaItemsWithStartPosition {
        val (playing, tuned) = withContext(Dispatchers.Main) {
            val p = session.player
            val playing = p.currentMediaItem?.getEpisodeId() to p.currentPosition
            playing to service.tuneForRequest(target, specificEpisodeId)
        }
        val resolved = tuned ?: nothingToPlay(session, controller, "Nothing to play on ${target.raw}")
        val first = resolved.mediaItems.getOrNull(resolved.startIndex)
        val firstId = first?.getEpisodeId()
        if (first != null && firstId != null && playing.first == firstId &&
            (specificEpisodeId == null || specificEpisodeId == firstId)
        ) {
            // The car tapped what's already playing (the episode, or the station on air with it): carry on
            // from here, not from the last save, which can be a minute behind.
            val items = resolved.mediaItems.toMutableList()
            items[resolved.startIndex] = first.withResumeAt(playing.second)
            return MediaSession.MediaItemsWithStartPosition(items, resolved.startIndex, playing.second)
        }
        return MediaSession.MediaItemsWithStartPosition(
            resolved.mediaItems,
            resolved.startIndex,
            resolved.startPositionMs
        )
    }

    /**
     * Tells the car there's nothing to play (a passing message, not an error state) and fails the request.
     * [controller] is the one that asked; null sends it to the car through the platform session.
     */
    private suspend fun nothingToPlay(
        session: MediaSession,
        controller: MediaSession.ControllerInfo?,
        reason: String
    ): Nothing {
        Log.i("HushCastCar", reason)
        withContext(Dispatchers.Main) {
            val error = SessionError(SessionError.ERROR_SESSION_END_OF_PLAYLIST, service.getString(R.string.scanner_card_all_caught_up))
            val target = controller ?: session.mediaNotificationControllerInfo
            if (target != null) session.sendError(target, error) else session.sendError(error)
        }
        throw NoSuchElementException(reason)
    }

    /** Debug builds: the voice path without Assistant (CarDebugReceiver). */
    suspend fun voiceItems(session: MediaSession, query: String): MediaSession.MediaItemsWithStartPosition? =
        withContext(Dispatchers.IO) {
            runCatching {
                if (query.isBlank()) resumptionItems()
                else service.carLibrary.resolveVoiceChannel(query)?.let { tuneCarChannel(session, null, it) }
                    ?: resolveVoiceOrNotify(query, null)?.let { playKeepingQueue(session, it) }
            }.getOrNull()
        }

    private suspend fun resolveVoiceOrNotify(query: String, controller: MediaSession.ControllerInfo?): PodcastEpisodeBundle? {
        val bundle = service.carLibrary.resolveVoice(query)
        if (bundle == null) {
            Log.i("HushCastCar", "Voice: nothing matches \"$query\"")
            withContext(Dispatchers.Main) { service.carCommands?.showNotFound(query, controller) }
        }
        return bundle
    }

    /**
     * The new playlist when the car starts [bundle]: the episode first, then the episode that was
     * playing (unless finished, kept at its position), then the rest of Up Next. Matches the
     * phone's play(); the car can only replace the whole playlist, so it's rebuilt here.
     */
    private suspend fun playKeepingQueue(
        session: MediaSession,
        bundle: PodcastEpisodeBundle
    ): MediaSession.MediaItemsWithStartPosition {
        data class Snapshot(val currentId: String?, val positionMs: Long, val finished: Boolean, val upNext: List<String>)

        val snap = withContext(Dispatchers.Main) {
            val p = session.player
            val idx = p.currentMediaItemIndex
            val upNext = if (p.mediaItemCount > 0 && idx >= 0) {
                (idx + 1 until p.mediaItemCount).mapNotNull { p.getMediaItemAt(it).getEpisodeId() }
            } else emptyList()
            val dur = p.duration
            val pos = p.currentPosition
            Snapshot(
                currentId = p.currentMediaItem?.getEpisodeId(),
                positionMs = pos,
                finished = p.playbackState == Player.STATE_ENDED || (dur > 1000L && dur - pos < app.hushpod.local.LocalAudio.nearEndMs(p.currentMediaItem?.getEpisodeId())),
                upNext = upNext
            )
        }
        PlaybackStatePrefs.saveBookPlace(service, bundle.episode.id.takeIf(app.hushpod.local.LocalAudio::isLocal))
        val outgoingSource = PlaybackStatePrefs.loadParsedActiveSource(service)
        val wasNonUpNext = outgoingSource !is ActivePlaybackSource.UpNext
        if (wasNonUpNext) {
            app.hushpod.scanner.PlaybackOrchestrator.saveOutgoingPlayerState(
                context = service,
                db = service.db,
                outgoingSource = outgoingSource,
                currentEpisodeId = snap.currentId,
                currentPositionMs = snap.positionMs,
                durationMs = if (snap.finished) snap.positionMs else Long.MAX_VALUE,
                playbackState = if (snap.finished) Player.STATE_ENDED else Player.STATE_READY
            )
        }
        // When switching from a station/playlist or fresh start, load the saved Up Next rather than copying station items into Up Next!
        val upNext = if (snap.currentId == null || wasNonUpNext) {
            service.db.playbackQueue().getQueueSync().map { it.episodeId }
        } else snap.upNext

        val id = bundle.episode.id
        if (bundle.episode.new) {
            service.db.podcastEpisodes().unnewAndUpdateNewEpisodesCount(bundle.episode.origin, id)
        }

        val upNextSrc = PlaybackStatePrefs.SOURCE_UP_NEXT
        val items = ArrayList<MediaItem>()
        var startPositionMs = ((bundle.playState?.state ?: 0) * 1000L).coerceAtLeast(0L)
        val keepOld = !wasNonUpNext && snap.currentId != null && snap.currentId != id && !snap.finished
        if (snap.currentId == id) {
            // The car tapped what's already playing: carry on from here, not from the last save.
            startPositionMs = snap.positionMs
            items += bundle.createMediaItem(service, activeSource = upNextSrc).withResumeAt(snap.positionMs)
        } else {
            items += bundle.createMediaItem(service, activeSource = upNextSrc)
        }

        if (keepOld) {
            val oldId = snap.currentId!!
            if (snap.positionMs > 0L) {
                service.db.podcastEpisodePlayStates().saveState(oldId, (snap.positionMs / 1000L).toInt().coerceAtLeast(1))
            }
            service.db.podcastEpisodes().getSyncNullable(oldId)?.createMediaItem(service, activeSource = upNextSrc)?.let { old ->
                items += old.withResumeAt(snap.positionMs)
            }
        }

        val skip = setOfNotNull(id, if (keepOld) snap.currentId else null)
        val rest = upNext.filter { it !in skip }.distinct()
        if (rest.isNotEmpty()) {
            val byId = service.db.podcastEpisodes().getByIds(rest).associateBy { it.episode.id }
            rest.mapNotNullTo(items) { byId[it]?.createMediaItem(service, activeSource = upNextSrc) }
        }

        service.db.playbackQueue().replaceQueue(items.drop(1).mapNotNull { it.getEpisodeId() })
        PlaybackStatePrefs.saveActiveSource(service, upNextSrc)
        return MediaSession.MediaItemsWithStartPosition(items, 0, startPositionMs)
    }

    private fun MediaItem.withResumeAt(positionMs: Long): MediaItem {
        val extras = Bundle(mediaMetadata.extras ?: Bundle()).apply {
            putLong(MediaMetadataExtra.RESUME_AT.name, positionMs)
        }
        return buildUpon()
            .setMediaMetadata(mediaMetadata.buildUpon().setExtras(extras).build())
            .build()
    }
}
