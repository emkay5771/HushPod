package app.hushpod

import android.content.Context
import app.hushpod.manager.DatabaseManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
data class PodcastFolder(
    val id: String,
    val name: String,
    val colorIndex: Int = 0,
    val origins: List<String> = emptyList()
)

@Serializable
data class PodcastGridState(
    val folders: List<PodcastFolder> = emptyList(),
    val customOrder: List<String> = emptyList()
)

/**
 * This grid with [folder] as another device saved it, at [position] among the folders. A show can be in
 * one folder only, so its shows leave any other folder.
 */
fun PodcastGridState.withFolder(folder: PodcastFolder, position: Int): PodcastGridState {
    val before = folders.firstOrNull { it.id == folder.id }
    val others = folders.filter { it.id != folder.id }.map { it.copy(origins = it.origins - folder.origins.toSet()) }
    val at = position.coerceIn(0, others.size)
    val next = others.take(at) + folder.copy(origins = folder.origins.distinct()) + others.drop(at)
    val inFolders = next.flatMapTo(HashSet()) { it.origins }
    val takenOut = before?.origins.orEmpty().filter { it !in inFolders }
    val order = customOrder.filterNot { it.removePrefix("podcast:") in folder.origins && it.startsWith("podcast:") }
    return copy(
        folders = next,
        customOrder = (order + takenOut.map(PodcastGridOrganization::podcastKey) + PodcastGridOrganization.folderKey(folder.id)).distinct(),
    )
}

/**
 * Persists Pocket Casts-style podcast folders and custom drag-and-drop grid order.
 * Also performs one-way sync to any Scanner stations linked via `source_folder_id`.
 */
object PodcastGridOrganization {
    private const val LEGACY_PREFS_NAME = "hushcast_podcast_grid"
    private const val LEGACY_KEY_STATE = "grid_state_json"

    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(PodcastGridState())
    val state: StateFlow<PodcastGridState> = _state.asStateFlow()
    private val ioScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    private val writeMutex = Mutex()

    @Volatile
    private var initialized = false

    suspend fun init(context: Context) {
        if (initialized) return
        val appContext = context.applicationContext
        val repo = SettingsRepository(appContext)
        val dsRaw = repo.appearance.podcastGridStateRaw.firstOrNull()?.takeIf { it.isNotBlank() }
        if (dsRaw != null) {
            runCatching { json.decodeFromString<PodcastGridState>(dsRaw) }
                .getOrNull()
                ?.let { _state.value = it }
        } else {
            // Migrate legacy SharedPreferences if present
            val legacyPrefs = appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
            val legacyRaw = legacyPrefs.getString(LEGACY_KEY_STATE, null)
            if (legacyRaw != null) {
                runCatching { json.decodeFromString<PodcastGridState>(legacyRaw) }
                    .getOrNull()
                    ?.let {
                        _state.value = it
                        repo.appearance.setPodcastGridStateRaw(legacyRaw)
                    }
                legacyPrefs.edit().clear().apply()
            }
        }
        initialized = true
    }

    private fun ensureInitSync(context: Context) {
        if (!initialized) {
            val legacyRaw = context.applicationContext
                .getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
                .getString(LEGACY_KEY_STATE, null)
            if (legacyRaw != null && _state.value == PodcastGridState()) {
                runCatching { json.decodeFromString<PodcastGridState>(legacyRaw) }
                    .getOrNull()
                    ?.let { _state.value = it }
            }
        }
    }

    @Synchronized
    private fun save(
        context: Context,
        next: PodcastGridState,
        changedFolderIds: Set<String> = emptySet(),
        deletedFolderIds: Set<String> = emptySet()
    ) {
        _state.value = next
        val encoded = json.encodeToString(next)
        val appContext = context.applicationContext
        ioScope.launch {
            writeMutex.withLock {
            SettingsRepository(appContext).appearance.setPodcastGridStateRaw(encoded)
            if (changedFolderIds.isNotEmpty() || deletedFolderIds.isNotEmpty()) {
                runCatching {
                    val stationDao = DatabaseManager.build(appContext).stations()
                    for (deletedId in deletedFolderIds) {
                        stationDao.unlinkAllForDeletedFolder(deletedId)
                    }
                    for (changedId in changedFolderIds) {
                        val folder = next.folders.firstOrNull { it.id == changedId } ?: continue
                        stationDao.syncFolderShowsOneWay(changedId, folder.origins)
                    }
                }
            }
            }
        }
    }

    /** Saves a folder that was made or changed in a linked browser. */
    @Synchronized
    fun saveSyncedFolder(context: Context, folder: PodcastFolder, position: Int) {
        val before = _state.value
        val next = before.withFolder(folder, position)
        val changed = next.folders.filter { f -> before.folders.firstOrNull { it.id == f.id }?.origins != f.origins }
        save(context, next, changedFolderIds = changed.mapTo(HashSet()) { it.id })
    }

    /** A show turned out to live at another address than the one a folder knows it by. */
    @Synchronized
    fun replaceOrigin(context: Context, old: String, new: String) {
        val folder = _state.value.folders.firstOrNull { old in it.origins } ?: return
        val origins = folder.origins.map { if (it == old) new else it }.distinct()
        save(
            context,
            _state.value.copy(folders = _state.value.folders.map { if (it.id == folder.id) it.copy(origins = origins) else it }),
            changedFolderIds = setOf(folder.id),
        )
    }

    fun folderKey(folderId: String) = "folder:$folderId"
    fun podcastKey(origin: String) = "podcast:$origin"

    @Synchronized
    fun createFolder(
        context: Context,
        name: String,
        colorIndex: Int = 0,
        initialOrigins: List<String> = emptyList()
    ): PodcastFolder {
        ensureInitSync(context)
        val cur = _state.value
        val id = UUID.randomUUID().toString().take(8)
        val affectedFolderIds = cur.folders
            .filter { f -> f.origins.any { it in initialOrigins } }
            .mapTo(HashSet()) { it.id }
        val cleanedFolders = cur.folders.map { f ->
            f.copy(origins = f.origins.filterNot { it in initialOrigins })
        }
        val newFolder = PodcastFolder(id = id, name = name.trim().ifEmpty { "Folder" }, colorIndex = colorIndex, origins = initialOrigins.distinct())
        val newOrder = (listOf(folderKey(id)) + cur.customOrder.filterNot { k ->
            initialOrigins.any { k == podcastKey(it) }
        }).distinct()
        save(
            context = context,
            next = cur.copy(folders = cleanedFolders + newFolder, customOrder = newOrder),
            changedFolderIds = affectedFolderIds
        )
        return newFolder
    }

    @Synchronized
    fun renameFolder(context: Context, folderId: String, newName: String) {
        ensureInitSync(context)
        val cur = _state.value
        val updated = cur.folders.map {
            if (it.id == folderId) it.copy(name = newName.trim().ifEmpty { it.name }) else it
        }
        save(context, cur.copy(folders = updated))
    }

    @Synchronized
    fun deleteFolder(context: Context, folderId: String) {
        ensureInitSync(context)
        val cur = _state.value
        val target = cur.folders.find { it.id == folderId } ?: return
        val restoredKeys = target.origins.map { podcastKey(it) }
        val newOrder = cur.customOrder.flatMap { k ->
            if (k == folderKey(folderId)) restoredKeys else listOf(k)
        }.distinct()
        save(
            context = context,
            next = cur.copy(folders = cur.folders.filterNot { it.id == folderId }, customOrder = newOrder),
            deletedFolderIds = setOf(folderId)
        )
    }

    @Synchronized
    fun addPodcastToFolder(context: Context, origin: String, folderId: String) {
        ensureInitSync(context)
        val cur = _state.value
        val affected = HashSet<String>().apply { add(folderId) }
        val updatedFolders = cur.folders.map { f ->
            when {
                f.id == folderId -> f.copy(origins = (f.origins + origin).distinct())
                origin in f.origins -> {
                    affected += f.id
                    f.copy(origins = f.origins - origin)
                }
                else -> f
            }
        }
        val newOrder = cur.customOrder.filterNot { it == podcastKey(origin) }
        save(
            context = context,
            next = cur.copy(folders = updatedFolders, customOrder = newOrder),
            changedFolderIds = affected
        )
    }

    @Synchronized
    fun removePodcastFromFolder(context: Context, origin: String, folderId: String) {
        ensureInitSync(context)
        val cur = _state.value
        val updatedFolders = cur.folders.map { f ->
            if (f.id == folderId) f.copy(origins = f.origins - origin) else f
        }
        val newOrder = (cur.customOrder + podcastKey(origin)).distinct()
        save(
            context = context,
            next = cur.copy(folders = updatedFolders, customOrder = newOrder),
            changedFolderIds = setOf(folderId)
        )
    }

    @Synchronized
    fun reorderVisibleKeys(context: Context, visibleKeys: List<String>, fromIndex: Int, toIndex: Int) {
        ensureInitSync(context)
        if (fromIndex !in visibleKeys.indices || toIndex !in visibleKeys.indices || fromIndex == toIndex) return
        val mutable = visibleKeys.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        val cur = _state.value
        val remaining = cur.customOrder.filterNot { it in mutable }
        save(context, cur.copy(customOrder = mutable + remaining))
    }

    @Synchronized
    fun moveFolderPodcast(context: Context, folderId: String, origin: String, delta: Int) {
        ensureInitSync(context)
        val cur = _state.value
        var didMove = false
        val updatedFolders = cur.folders.map { f ->
            if (f.id != folderId) f
            else {
                val idx = f.origins.indexOf(origin)
                val target = (idx + delta).coerceIn(0, (f.origins.size - 1).coerceAtLeast(0))
                if (idx < 0 || idx == target) f
                else {
                    didMove = true
                    val mutable = f.origins.toMutableList()
                    val moved = mutable.removeAt(idx)
                    mutable.add(target, moved)
                    f.copy(origins = mutable)
                }
            }
        }
        save(
            context = context,
            next = cur.copy(folders = updatedFolders),
            changedFolderIds = if (didMove) setOf(folderId) else emptySet()
        )
    }

    @Synchronized
    fun moveFolder(context: Context, folderId: String, delta: Int) {
        ensureInitSync(context)
        val cur = _state.value
        val idx = cur.folders.indexOfFirst { it.id == folderId }
        if (idx < 0) return
        val target = (idx + delta).coerceIn(0, (cur.folders.size - 1).coerceAtLeast(0))
        if (idx == target) return

        val mutableFolders = cur.folders.toMutableList()
        val movedFolder = mutableFolders.removeAt(idx)
        mutableFolders.add(target, movedFolder)

        val key = folderKey(folderId)
        val targetKey = folderKey(mutableFolders[if (delta > 0) target - 1 else target + 1].id)
        val order = cur.customOrder.toMutableList()
        if (key !in order) order.add(key)
        if (targetKey !in order) order.add(targetKey)
        val orderFrom = order.indexOf(key)
        val orderTo = order.indexOf(targetKey)
        if (orderFrom >= 0 && orderTo >= 0 && orderFrom != orderTo) {
            val movedKey = order.removeAt(orderFrom)
            order.add(orderTo, movedKey)
        }

        save(context, cur.copy(folders = mutableFolders, customOrder = order))
    }
}
