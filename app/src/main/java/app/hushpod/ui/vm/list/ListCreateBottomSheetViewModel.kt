package app.hushpod.ui.vm.list

import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.ListModel
import kotlinx.coroutines.launch

interface ListCreateBottomSheetState {
    object Idle : ListCreateBottomSheetState
    data class Error(val reason: String) : ListCreateBottomSheetState
}

class ListCreateBottomSheetViewModel : ViewModel() {

    val state = mutableStateOf<ListCreateBottomSheetState>(ListCreateBottomSheetState.Idle)

    val done = mutableStateOf(false)

    val name = mutableStateOf("")
    val description = mutableStateOf("")
    val iconId = mutableStateOf("Headphones")
    val accentColor = mutableStateOf("#D0BCFF")
    val showOnScanner = mutableStateOf(false)
    val removePlayed = mutableStateOf(false)

    fun create(db: AppDatabase) {
        viewModelScope.launch {
            state.value = try {
                db.lists().create(
                    ListModel(
                        name = name.value,
                        description = description.value,
                        iconId = iconId.value,
                        accentColor = accentColor.value,
                        showOnScanner = showOnScanner.value,
                        removePlayed = removePlayed.value
                    )
                )

                done.value = true
                ListCreateBottomSheetState.Idle
            } catch (e: Exception) {
                e.printStackTrace()
                ListCreateBottomSheetState.Error(e.toString())
            }
        }
    }
}