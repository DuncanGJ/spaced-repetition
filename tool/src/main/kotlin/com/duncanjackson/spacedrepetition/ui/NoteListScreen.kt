package com.duncanjackson.spacedrepetition.ui

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewModelScope
import com.duncanjackson.spacedrepetition.SpacedRepetitionGraph
import com.duncanjackson.spacedrepetition.domain.Note
import com.duncanjackson.spacedrepetition.domain.NoteStore
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class NoteListViewModel(private val deckId: Long, private val notes: NoteStore) : LightViewModel<Unit>() {
    private val _notes = MutableStateFlow<List<Note>?>(null)
    val notesList: StateFlow<List<Note>?> = _notes.asStateFlow()

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        viewModelScope.launch { _notes.value = notes.notes(deckId) }
    }
}

class NoteListScreen(sealedActivity: SealedLightActivity, private val deckId: Long) :
    LightScreen<Unit, NoteListViewModel>(sealedActivity) {

    override val viewModelClass: Class<NoteListViewModel>
        get() = NoteListViewModel::class.java

    override fun createViewModel() = NoteListViewModel(deckId, SpacedRepetitionGraph.get(lightContext).notes)

    @Composable
    override fun Content() {
        val list by viewModel.notesList.collectAsState()
        Scaffold(title = "Cards", onBack = { goBack() }) {
            if (list?.isEmpty() == true) Notice("No cards yet.")
            LazyColumn {
                items(list.orEmpty(), key = { it.id }) { note ->
                    MenuRow(note.fields.firstOrNull().orEmpty().lineSequence().first()) {
                        navigateTo({ NoteEditScreen(it, deckId, note.id) })
                    }
                }
            }
        }
    }
}
