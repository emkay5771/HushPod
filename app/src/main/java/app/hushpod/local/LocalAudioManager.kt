package app.hushpod.local

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.withTransaction
import app.hushpod.api.chapters.ChapterParser
import app.hushpod.api.chapters.EpisodeChapterHelper
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.EpisodeChapterModel
import app.hushpod.api.db.model.LocalFileModel
import app.hushpod.api.db.model.LocalKind
import app.hushpod.api.db.model.LocalOrder
import app.hushpod.api.db.model.LocalShowModel
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.scanner.LineupRefreshBus
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** A folder that can be added, before it is. */
data class LocalDraft(
    val treeUri: Uri,
    val folder: FoundFolder,
    val folderPath: String,
    /** The show made from this folder earlier, if there is one. */
    val existingOrigin: String? = null,
    val title: String = folder.name,
    val author: String = "",
    val kind: LocalKind = LocalKind.AUDIO,
    /** Null until the files' tags are read. */
    val files: List<TaggedFile>? = null,
    val cover: LocalCovers.Cover? = null
) {
    val fileCount: Int get() = folder.allAudio().size
    val totalSeconds: Long get() = files.orEmpty().sumOf { it.tags.durationMs } / 1_000L
}

sealed class LocalRefresh {
    /** The folder can't be read. Everything HushPod knows about it stays as it was. */
    data object Missing : LocalRefresh()
    data class Done(val added: Int, val removed: Int) : LocalRefresh()
}

sealed class LocalRelink {
    data object Found : LocalRelink()
    /** The chosen folder holds other files, so linking it would throw away where the listener stopped. */
    data object OtherFiles : LocalRelink()
    data object Unreadable : LocalRelink()
}

/** Adds, refreshes and removes shows made from folders on the phone. */
class LocalAudioManager(context: Context, private val db: AppDatabase) {
    private val app = context.applicationContext
    private val reader = LocalFolderReader(app)

    /** The shows in the folder the listener picked, by folder name. Empty when there's no audio in it. */
    suspend fun open(treeUri: Uri): List<LocalDraft> {
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        val root = reader.read(treeUri, rootId)
        val known = db.localAudio().allShows()
        LocalCovers.deleteUnused(app, db.podcasts().allSync().mapTo(HashSet()) { it.imageUrl })
        return LocalFolderRules.shows(root).map { folder ->
            LocalDraft(
                treeUri = treeUri,
                folder = folder.asRoot(),
                folderPath = readablePath(folder.documentId, root.name, folder.prefix),
                existingOrigin = known.firstOrNull { it.isFolder(treeUri, folder.documentId) }?.origin
            )
        }.sortedWith { a, b -> LocalFolderRules.comparePaths(a.folder.name, b.folder.name) }
    }

    /** Reads the files' tags and the cover, and fills in the show's name, author and kind from them. */
    suspend fun fill(draft: LocalDraft): LocalDraft {
        if (draft.files != null) return draft
        val files = readTags(draft.folder.allAudio())
        val title = LocalFolderRules.showTitle(draft.folder.name, files)
        return draft.copy(
            title = title,
            author = LocalFolderRules.showAuthor(files),
            kind = LocalFolderRules.guessKind(draft.folder, files, draft.folderPath),
            files = files,
            cover = LocalCovers.save(app, picture(draft.folder), title)
        )
    }

    /** Adds the show and returns its origin. A folder that's already there is not added twice. */
    suspend fun add(draft: LocalDraft): String = lock.withLock {
        db.localAudio().allShows().firstOrNull { it.isFolder(draft.treeUri, draft.folder.documentId) }
            ?.let { return@withLock it.origin }
        val filled = fill(draft)
        val files = filled.files.orEmpty()
        keepAccess(draft.treeUri)

        val origin = LocalAudio.ORIGIN_PREFIX + UUID.randomUUID()
        val cover = filled.cover
        val podcast = PodcastModel(
            origin = origin,
            link = "",
            title = filled.title,
            description = "",
            author = filled.author,
            imageUrl = cover?.address.orEmpty(),
            imageSeedColor = cover?.seedColor ?: 0,
            languageCode = "",
            fileSize = 0L,
            itunesType = "serial",
            // Never in a shared station, an OPML file or a card.
            isPrivateFeed = true
        )
        val show = LocalShowModel(
            origin = origin,
            kind = filled.kind.dbValue,
            sortOrder = LocalOrder.TRACK.dbValue,
            treeUri = draft.treeUri.toString(),
            documentId = draft.folder.documentId,
            folderPath = draft.folderPath,
            addedAt = System.currentTimeMillis() / 1_000L
        )
        val titles = LocalFolderRules.titles(files, filled.title)
        val ordered = LocalFolderRules.inOrder(files, LocalOrder.TRACK)
        val episodes = ordered.mapIndexed { i, f -> episode(show, podcast, f, titles.getValue(f.file.path), i) }
        db.withTransaction {
            db.podcasts().insertAll(podcast)
            db.localAudio().putShow(show)
            db.podcastEpisodes().insertAllAndUpdateNewEpisodesCount(origin, *episodes.toTypedArray())
            db.localAudio().putFiles(ordered.zip(episodes) { f, e -> row(e.id, origin, f) })
            db.podcastSubscriptions().subscribe(origin)
        }
        readChapters(episodes)
        LineupRefreshBus.invalidate()
        origin
    }

    /** Looks in the folder again: new files are added, deleted ones go, renamed ones keep their place. */
    suspend fun refresh(origin: String): LocalRefresh = lock.withLock { refreshNow(origin) }

    private suspend fun refreshNow(origin: String): LocalRefresh {
        val show = db.localAudio().getShow(origin) ?: return LocalRefresh.Missing
        val podcast = db.podcasts().getSync(origin) ?: return LocalRefresh.Missing
        val known = db.localAudio().getFiles(origin)
        val folder = try {
            reader.read(Uri.parse(show.treeUri), show.documentId)
        } catch (_: IOException) {
            null
        }
        val found = folder?.allAudio().orEmpty()
        // An empty folder is far more often a card that isn't ready than a book deleted on purpose. Keeping the
        // listener's place is the safe reading of both.
        if (folder == null || (found.isEmpty() && known.isNotEmpty())) {
            db.localAudio().setMissing(origin, true)
            return LocalRefresh.Missing
        }
        db.localAudio().setMissing(origin, false)

        val byPath = known.associateBy { it.path }
        val changes = LocalFolderDiff.compare(known.associate { it.path to it.size }, found)
        val added = readTags(changes.added)
        val edited = readTags(
            changes.kept.filter { (path, now) ->
                val before = byPath.getValue(path)
                before.size != now.size || (before.modified != now.modified && now.modified > 0L)
            }.values.toList()
        ).associateBy { it.file.path }

        val current = db.localAudio().partsInOrder(origin).associate { it.episode.id to it.episode }
        val taken = current.values.mapTo(HashSet()) { it.title.lowercase() }
        val newEpisodes = ArrayList<PodcastEpisodeModel>()
        db.withTransaction {
            for (path in changes.removed) db.podcastEpisodes().delete(byPath.getValue(path).episodeId)
            val rows = ArrayList<LocalFileModel>()
            for ((path, now) in changes.kept) {
                val before = byPath.getValue(path)
                val tags = edited[now.path]?.tags
                rows += before.copy(
                    path = now.path,
                    size = now.size,
                    modified = now.modified,
                    track = if (tags != null) tags.track else before.track,
                    disc = if (tags != null) tags.disc else before.disc
                )
                val episode = current[before.episodeId] ?: continue
                val updated = episode.copy(
                    guid = now.path,
                    audioUrl = now.uri,
                    title = if (path != now.path && tags == null && episode.title == LocalFolderRules.titleFromName(path.substringAfterLast('/'))) {
                        LocalFolderRules.titleFromName(now.name)
                    } else {
                        episode.title
                    },
                    duration = tags?.durationMs?.takeIf { it > 0L }?.let { (it / 1_000L).toInt() } ?: episode.duration
                )
                if (updated != episode) db.podcastEpisodes().update(updated)
            }
            for (f in added) {
                val tag = f.tags.title.trim()
                val clear = tag.isNotEmpty() && !tag.equals(podcast.title, ignoreCase = true) && taken.add(tag.lowercase())
                newEpisodes += episode(
                    show, podcast, f, if (clear) tag else LocalFolderRules.titleFromName(f.file.name), known.size + newEpisodes.size
                )
            }
            db.podcastEpisodes().insertAllAndUpdateNewEpisodesCount(origin, *newEpisodes.toTypedArray())
            rows += added.zip(newEpisodes) { f, e -> row(e.id, origin, f) }
            db.localAudio().putFiles(rows)
            putInOrder(show)
        }
        if (LocalCovers.fileFor(app, podcast.imageUrl)?.exists() != true) saveCover(podcast, folder)
        if (newEpisodes.isNotEmpty()) readChapters(newEpisodes)
        if (newEpisodes.isNotEmpty() || changes.removed.isNotEmpty()) LineupRefreshBus.invalidate()
        // What was found in a file that's another size now is about other audio. A new date alone isn't enough to throw
        // hours of filtering away: moving a folder can change it on every file.
        val stale = changes.removed + changes.kept.filter { (path, now) -> byPath.getValue(path).size != now.size }.keys
        LocalFilter.forget(app, stale.map { byPath.getValue(it).let { file -> file.episodeId to file.size } })
        LocalFilter.sync(app)
        return LocalRefresh.Done(added = newEpisodes.size, removed = changes.removed.size)
    }

    /** Points a show whose folder moved to where it is now. */
    suspend fun relink(origin: String, treeUri: Uri): LocalRelink = lock.withLock {
        val show = db.localAudio().getShow(origin) ?: return@withLock LocalRelink.Unreadable
        val root = try {
            reader.read(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        } catch (_: IOException) {
            return@withLock LocalRelink.Unreadable
        }
        val known = db.localAudio().getFiles(origin)
        // The folder itself, or the right one inside it when the listener picked the folder above.
        val (folder, matches) = (LocalFolderRules.shows(root) + root).distinctBy { it.documentId }
            .map { it to LocalFolderDiff.compare(known.associate { f -> f.path to f.size }, it.asRoot().allAudio()).kept.size }
            .maxBy { it.second }
        if (known.isNotEmpty() && matches * 2 < known.size) return@withLock LocalRelink.OtherFiles
        keepAccess(treeUri)
        db.localAudio().setFolder(
            origin = origin,
            treeUri = treeUri.toString(),
            documentId = folder.documentId,
            folderPath = readablePath(folder.documentId, root.name, folder.prefix)
        )
        releaseIfUnused(show.treeUri)
        if (refreshNow(origin) is LocalRefresh.Done) LocalRelink.Found else LocalRelink.Unreadable
    }

    suspend fun setOrder(origin: String, order: LocalOrder) = lock.withLock {
        val show = db.localAudio().getShow(origin) ?: return@withLock
        db.withTransaction {
            db.localAudio().setOrder(origin, order.dbValue)
            putInOrder(show.copy(sortOrder = order.dbValue))
        }
        LineupRefreshBus.invalidate()
        LocalFilter.sync(app)
    }

    /** The name shows everywhere the show or one of its files does. An empty name changes nothing. */
    suspend fun rename(origin: String, name: String) = lock.withLock {
        val title = name.trim().ifEmpty { return@withLock }
        db.withTransaction {
            db.localAudio().setTitle(origin, title)
            db.localAudio().setTitleOnFiles(origin, title)
        }
    }

    suspend fun setKind(origin: String, kind: LocalKind) = db.localAudio().setKind(origin, kind.dbValue)

    /** Takes the show out of HushPod. The files on the phone are never touched. */
    suspend fun remove(origin: String) = lock.withLock {
        val show = db.localAudio().getShow(origin)
        val podcast = db.podcasts().getSync(origin) ?: return@withLock
        val files = db.localAudio().getFiles(origin).map { it.episodeId to it.size }
        db.withTransaction {
            // A folder's origin is made up when it's added, so nothing could ever pick these up again.
            db.localAudio().forgetInQueue(origin)
            db.localAudio().forgetInPlaylists(origin)
            db.localAudio().forgetInStations(origin)
            db.podcasts().delete(podcast)
        }
        LocalFilter.forget(app, files)
        LocalFilter.sync(app)
        if (show != null) releaseIfUnused(show.treeUri)
        if (db.podcasts().allSync().none { it.imageUrl == podcast.imageUrl }) {
            LocalCovers.fileFor(app, podcast.imageUrl)?.delete()
        }
        LineupRefreshBus.invalidate()
    }

    /** Dates are play order: each file is a second after the one before it, counted from when the show was added. */
    private suspend fun putInOrder(show: LocalShowModel) {
        val files = db.localAudio().getFiles(show.origin)
        val byPath = files.associateBy { it.path }
        val episodes = db.localAudio().partsInOrder(show.origin).associate { it.episode.id to it.episode }
        val ordered = LocalFolderRules.inOrder(
            files.map { TaggedFile(FoundFile(it.path, "", it.size, it.modified), FileTags(track = it.track, disc = it.disc)) },
            show.orderEnum
        )
        ordered.forEachIndexed { i, f ->
            val episode = episodes[byPath.getValue(f.file.path).episodeId] ?: return@forEachIndexed
            val placed = episode.copy(pubDate = dateFor(show, i), episodeNumber = i + 1)
            if (placed != episode) db.podcastEpisodes().update(placed)
        }
    }

    private fun dateFor(show: LocalShowModel, position: Int): Long =
        show.addedAt - LocalFolderReader.MAX_FILES + position

    private fun episode(show: LocalShowModel, podcast: PodcastModel, f: TaggedFile, title: String, position: Int) =
        PodcastEpisodeModel(
            id = "${show.origin}:${UUID.randomUUID()}",
            guid = f.file.path,
            origin = show.origin,
            link = "",
            title = title,
            description = "",
            imageUrl = podcast.imageUrl,
            author = podcast.author,
            pubDate = dateFor(show, position),
            duration = (f.tags.durationMs / 1_000L).toInt(),
            audioUrl = f.file.uri,
            podcastTitle = podcast.fetchTitle(),
            imageSeedColor = podcast.imageSeedColor,
            new = false,
            episodeNumber = position + 1
        )

    private fun row(episodeId: String, origin: String, f: TaggedFile) = LocalFileModel(
        episodeId = episodeId,
        origin = origin,
        path = f.file.path,
        size = f.file.size,
        modified = f.file.modified,
        track = f.tags.track,
        disc = f.tags.disc
    )

    private suspend fun readTags(files: List<FoundFile>): List<TaggedFile> = coroutineScope {
        val few = Semaphore(4)
        files.map { f -> async { few.withPermit { TaggedFile(f, reader.tags(f.uri)) } } }.awaitAll()
    }

    /** A picture named like a cover, else the one inside the first file, else the only picture in the folder. */
    private suspend fun picture(folder: FoundFolder): ByteArray? {
        LocalFolderRules.coverFile(folder)?.let { image ->
            if (image.size <= LocalCovers.MAX_BYTES) reader.bytes(image.uri, LocalCovers.MAX_BYTES)?.let { return it }
        }
        val first = folder.allAudio().minWithOrNull { a, b -> LocalFolderRules.comparePaths(a.path, b.path) } ?: return null
        return reader.embeddedPicture(first.uri)
    }

    private suspend fun saveCover(podcast: PodcastModel, folder: FoundFolder) {
        val cover = LocalCovers.save(app, picture(folder), podcast.title)
        db.withTransaction {
            db.podcasts().getSync(podcast.origin)?.let {
                db.podcasts().update(it.copy(imageUrl = cover.address, imageSeedColor = cover.seedColor))
            }
            for (part in db.localAudio().partsInOrder(podcast.origin)) {
                db.podcastEpisodes().update(part.episode.copy(imageUrl = cover.address, imageSeedColor = cover.seedColor))
            }
        }
    }

    private fun keepAccess(treeUri: Uri) {
        try {
            app.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            throw IOException("This folder can't be kept", e)
        }
    }

    private suspend fun releaseIfUnused(treeUri: String) {
        if (db.localAudio().allShows().any { it.treeUri == treeUri }) return
        runCatching {
            app.contentResolver.releasePersistableUriPermission(Uri.parse(treeUri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Afterwards and one at a time: a long book's chapters shouldn't hold up adding it. */
    private fun readChapters(episodes: List<PodcastEpisodeModel>) {
        chapterScope.launch {
            for (episode in episodes) {
                try {
                    storeChapters(episode)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("LocalAudio", "Couldn't read the chapters of a file", e)
                }
            }
        }
    }

    private suspend fun storeChapters(episode: PodcastEpisodeModel) = withContext(Dispatchers.IO) {
        val durationMs = episode.duration * 1_000L
        if (episode.guid.substringAfterLast('.').lowercase() in setOf("m4b", "m4a")) {
            val chapters = ChapterParser.toEntities(
                episodeId = episode.id,
                source = EpisodeChapterModel.SOURCE_ID3,
                raw = reader.mp4Chapters(episode.audioUrl),
                durationMs = durationMs
            )
            if (chapters.isNotEmpty() && db.podcastEpisodes().getSyncNullable(episode.id) != null) {
                db.episodeChapters().upsertPublisherChapters(episode.id, EpisodeChapterModel.SOURCE_ID3, chapters)
            }
        } else if (episode.guid.endsWith(".mp3", ignoreCase = true)) {
            EpisodeChapterHelper.extractAndStoreId3FromFile(app, db, episode.id, Uri.parse(episode.audioUrl), durationMs)
        }
    }

    private fun LocalShowModel.isFolder(tree: Uri, id: String) =
        documentId == id && Uri.parse(treeUri).authority == tree.authority

    /** "primary:Audiobooks/Holmes" reads as "Audiobooks › Holmes"; other places give only the names. */
    private fun readablePath(documentId: String, rootName: String, prefix: String): String {
        val onPhone = documentId.substringAfter(':', "").trim('/').takeIf { ':' in documentId && it.isNotEmpty() }
        val parts = onPhone?.split('/') ?: (listOf(rootName) + prefix.trim('/').split('/'))
        return parts.filter { it.isNotBlank() }.joinToString(LocalFolderRules.PATH_SEPARATOR)
    }

    companion object {
        /** One change at a time: a refresh in the background and one from the show's page would add files twice. */
        private val lock = Mutex()
        private val chapterScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
