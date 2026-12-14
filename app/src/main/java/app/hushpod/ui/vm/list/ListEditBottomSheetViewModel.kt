package app.hushpod.ui.vm.list

import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.hushpod.api.db.AppDatabase
import kotlinx.coroutines.launch

interface ListEditBottomSheetUIState {
    object Idle : ListEditBottomSheetUIState
    data class Error(val reason: String) : ListEditBottomSheetUIState
}

class ListEditBottomSheetViewModel : ViewModel() {

    val state = mutableStateOf<ListEditBottomSheetUIState>(ListEditBottomSheetUIState.Idle)

    val done = mutableStateOf(false)

    val name = mutableStateOf("")
    val description = mutableStateOf("")
    val iconId = mutableStateOf("Headphones")
    val accentColor = mutableStateOf("#D0BCFF")
    val showOnScanner = mutableStateOf(false)
    val removePlayed = mutableStateOf(false)

    fun edit(db: AppDatabase, listId: Int, isSystemList: Boolean = false) {
        viewModelScope.launch {
            state.value = try {
                db.lists().editFull(
                    id = listId,
                    name = name.value,
                    description = description.value,
                    iconId = iconId.value,
                    accentColor = accentColor.value,
                    showOnScanner = showOnScanner.value,
                    removePlayed = if (isSystemList) false else removePlayed.value
                )

                done.value = true
                ListEditBottomSheetUIState.Idle
            } catch (e: Exception) {
                e.printStackTrace()
                ListEditBottomSheetUIState.Error(e.toString())
            }
        }
    }
}