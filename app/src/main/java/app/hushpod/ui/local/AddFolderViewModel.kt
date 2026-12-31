package app.hushpod.ui.local

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.LocalKind
import app.hushpod.local.LocalAudioManager
import app.hushpod.local.LocalDraft
import app.hushpod.local.LocalFilter
import app.hushpod.local.WordsUse
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface AddFolderState {
    data object Reading : AddFolderState
    data object Unreadable : AddFolderState
    data object Empty : AddFolderState

    /** The folder is a show already, and nothing else is in it. */
    data class Already(val origin: String) : AddFolderState
    data class Ready(val drafts: List<LocalDraft>, val picked: Set<String>) : AddFolderState {
        val several: Boolean get() = drafts.size > 1
        val toAdd: List<LocalDraft> get() = drafts.filter { it.existingOrigin == null && it.key in picked }
    }
}

internal val LocalDraft.key: String get() = folder.documentId

internal class AddFolderViewModel(private val context: Context, db: AppDatabase, private val treeUri: Uri) : ViewModel() {
    private val manager = LocalAudioManager(context, db)

    var state by mutableStateOf<AddFolderState>(AddFolderState.Reading)
        private set
    var isAdding by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)

    /** Bleep words, for everything that's added. */
    var bleep by mutableStateOf(false)

    init {
        viewModelScope.launch {
            val drafts = try {
                withContext(Dispatchers.IO) { manager.open(treeUri) }
            } catch (e: IOException) {
                Log.w("AddFolder", "Couldn't read the folder", e)
                state = AddFolderState.Unreadable
                return@launch
            } catch (e: SecurityException) {
                Log.w("AddFolder", "No access to the folder", e)
                state = AddFolderState.Unreadable
                return@launch
            }
            val only = drafts.singleOrNull()
            when {
                drafts.isEmpty() -> state = AddFolderState.Empty
                only?.existingOrigin != null -> state = AddFolderState.Already(only.existingOrigin)
                only != null -> {
                    val filled = withContext(Dispatchers.IO) { manager.fill(only) }
                    state = AddFolderState.Ready(listOf(filled), setOf(filled.key))
                }
                else -> {
                    state = AddFolderState.Ready(
                        drafts,
                        drafts.filter { it.existingOrigin == null }.mapTo(HashSet()) { it.key }
                    )
                    // One after the other, so the list is there at once and fills in from the top.
                    for (draft in drafts) {
                        if (draft.existingOrigin != null) continue
                        val filled = withContext(Dispatchers.IO) { manager.fill(draft) }
                        change { ready -> ready.copy(drafts = ready.drafts.map { if (it.key == draft.key) filled else it }) }
                    }
                }
            }
        }
    }

    private inline fun change(block: (AddFolderState.Ready) -> AddFolderState.Ready) {
        (state as? AddFolderState.Ready)?.let { state = block(it) }
    }

    fun toggle(draft: LocalDraft) = change {
        it.copy(picked = if (draft.key in it.picked) it.picked - draft.key else it.picked + draft.key)
    }

    fun setKind(draft: LocalDraft, kind: LocalKind) = change { ready ->
        ready.copy(drafts = ready.drafts.map { if (it.key == draft.key) it.copy(kind = kind) else it })
    }

    /** Adds what's picked, then says which shows those are. */
    fun add(onAdded: (origins: List<String>) -> Unit) {
        val drafts = (state as? AddFolderState.Ready)?.toAdd.orEmpty()
        if (isAdding || drafts.isEmpty()) return
        isAdding = true
        viewModelScope.launch {
            val added = ArrayList<String>()
            try {
                withContext(Dispatchers.IO) { for (draft in drafts) added += manager.add(draft) }
                if (bleep) LocalFilter.turnOn(context, added, WordsUse.BLEEP)
                onAdded(added)
            } catch (e: IOException) {
                Log.w("AddFolder", "Couldn't add the folder", e)
                failed = true
            } catch (e: SecurityException) {
                Log.w("AddFolder", "Couldn't add the folder", e)
                failed = true
            } finally {
                isAdding = false
            }
        }
    }
}
