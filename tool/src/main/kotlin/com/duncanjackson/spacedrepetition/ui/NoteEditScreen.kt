package com.duncanjackson.spacedrepetition.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.duncanjackson.spacedrepetition.SpacedRepetitionGraph
import com.duncanjackson.spacedrepetition.domain.Basic
import com.duncanjackson.spacedrepetition.domain.DeckPaths
import com.duncanjackson.spacedrepetition.domain.DeckStore
import com.duncanjackson.spacedrepetition.domain.DefaultNoteTypes
import com.duncanjackson.spacedrepetition.domain.Note
import com.duncanjackson.spacedrepetition.domain.NoteStore
import com.duncanjackson.spacedrepetition.domain.NoteTypeRegistry
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.textentry.LightTextEditResult
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class NoteEditViewModel(
    initialDeckId: Long,
    private val noteId: Long?,
    typeId: String,
    private val notes: NoteStore,
    private val decks: DeckStore,
    private val types: NoteTypeRegistry,
) : LightViewModel<Unit>() {

    data class Draft(val deckId: Long, val fields: List<String>)

    enum class Asking { NOTHING, DELETE, DISCARD }

    data class State(
        val typeId: String,
        val draft: Draft,
        val deckPath: String = "",
        val asking: Asking = Asking.NOTHING,
        val notSaved: String? = null,
    )

    private var guid: String? = null
    private var stored = Draft(initialDeckId, types.get(typeId).fieldNames.map { "" })
    private var leaving = false
    private val _state = MutableStateFlow(State(typeId, stored))
    val state: StateFlow<State> = _state.asStateFlow()

    // Loaded once so edits survive the text editor taking this screen out of composition.
    init {
        viewModelScope.launch {
            noteId?.let { notes.note(it) }?.let { n ->
                guid = n.guid
                stored = Draft(n.deckId, n.fields)
                _state.update { it.copy(typeId = n.typeId, draft = stored) }
            }
            showDeckPath()
        }
    }

    private suspend fun showDeckPath() {
        val id = _state.value.draft.deckId
        val path = decks.decks().firstOrNull { it.id == id }?.name.orEmpty()
        _state.update { it.copy(deckPath = DeckPaths.display(path)) }
    }

    fun fieldNames() = types.get(_state.value.typeId).fieldNames

    fun setField(index: Int, text: String) = _state.update { s ->
        s.copy(draft = s.draft.copy(fields = s.draft.fields.mapIndexed { i, f -> if (i == index) text.trim() else f }), notSaved = null)
    }

    fun setDeck(deckId: Long) {
        _state.update { it.copy(draft = it.draft.copy(deckId = deckId), notSaved = null) }
        viewModelScope.launch { showDeckPath() }
    }

    fun save(onDone: () -> Unit) {
        val s = _state.value
        types.get(s.typeId).problem(s.draft.fields)?.let { problem ->
            _state.update { it.copy(notSaved = problem) }
            return
        }
        viewModelScope.launch {
            notes.saveNote(Note(noteId ?: 0, s.draft.deckId, s.typeId, s.draft.fields, guid))
            leaving = true
            onDone()
        }
    }

    /** Back with unsaved edits asks before discarding them. */
    override fun onBackPressed(): Boolean {
        val s = _state.value
        if (leaving || s.asking == Asking.DISCARD || s.draft == stored) return false
        _state.update { it.copy(asking = Asking.DISCARD) }
        return true
    }

    fun askDelete() = _state.update { it.copy(asking = Asking.DELETE) }
    fun stopAsking() = _state.update { it.copy(asking = Asking.NOTHING) }

    fun discard(onDone: () -> Unit) {
        leaving = true
        onDone()
    }

    fun delete(onDone: () -> Unit) {
        val id = noteId ?: return
        viewModelScope.launch {
            notes.deleteNote(id)
            leaving = true
            onDone()
        }
    }
}

class NoteEditScreen(
    sealedActivity: SealedLightActivity,
    private val deckId: Long,
    private val noteId: Long?,
    private val typeId: String = Basic.id,
) :
    LightScreen<Unit, NoteEditViewModel>(sealedActivity) {

    override val viewModelClass: Class<NoteEditViewModel>
        get() = NoteEditViewModel::class.java

    override fun createViewModel(): NoteEditViewModel {
        val graph = SpacedRepetitionGraph.get(lightContext)
        return NoteEditViewModel(deckId, noteId, typeId, graph.notes, graph.decks, DefaultNoteTypes)
    }

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        val title = if (noteId == null) "Add card" else "Edit card"

        when (state.asking) {
            NoteEditViewModel.Asking.DELETE -> return Confirm(
                title, "Delete this card? This can't be undone.", "CANCEL", "DELETE",
                no = { viewModel.stopAsking() }, yes = { viewModel.delete { goBack() } },
            )
            NoteEditViewModel.Asking.DISCARD -> return Confirm(
                title, "Discard changes to this card?", "KEEP", "DISCARD",
                no = { viewModel.stopAsking() }, yes = { viewModel.discard { goBack() } },
            )
            NoteEditViewModel.Asking.NOTHING -> Unit
        }

        Scaffold(
            title = title,
            onBack = { goBack() },
            minor = if (noteId == null) null else Action("DELETE") { viewModel.askDelete() },
            main = Action("SAVE") { viewModel.save { goBack() } },
        ) {
            Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Field("Deck", state.deckPath, maxLines = 1) {
                    navigateTo({ DeckPickScreen(it, state.draft.deckId) }) { viewModel.setDeck(it) }
                }
                viewModel.fieldNames().forEachIndexed { index, name ->
                    val text = state.draft.fields.getOrElse(index) { "" }
                    Field(name, text, maxLines = 4) {
                        editText(title = name, text = text) {
                            if (it is LightTextEditResult.Submitted) viewModel.setField(index, it.text)
                        }
                    }
                }
            }
            state.notSaved?.let { NotSaved(it) }
        }
    }

    @Composable
    private fun Field(name: String, text: String, maxLines: Int, onClick: () -> Unit) {
        Column(modifier = Modifier.fillMaxWidth().lightClickable(onClick = onClick).padding(vertical = 12.dp)) {
            LightText(text = name, variant = LightTextVariant.Detail, lighten = true)
            LightText(
                text = text.ifBlank { "Tap to edit" },
                variant = LightTextVariant.Copy,
                lighten = text.isBlank(),
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
