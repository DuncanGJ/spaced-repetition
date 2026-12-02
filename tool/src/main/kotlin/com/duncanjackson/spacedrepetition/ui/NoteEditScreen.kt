package com.duncanjackson.spacedrepetition.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.duncanjackson.spacedrepetition.SpacedRepetitionGraph
import com.duncanjackson.spacedrepetition.domain.Basic
import com.duncanjackson.spacedrepetition.domain.DefaultNoteTypes
import com.duncanjackson.spacedrepetition.domain.Note
import com.duncanjackson.spacedrepetition.domain.NoteStore
import com.duncanjackson.spacedrepetition.domain.NoteTypeRegistry
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.textentry.LightTextEditResult
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class NoteEditViewModel(
    private val deckId: Long,
    private val noteId: Long?,
    private val notes: NoteStore,
    private val types: NoteTypeRegistry,
) : LightViewModel<Unit>() {

    data class State(
        val typeId: String = Basic.id,
        val fields: List<String> = Basic.fieldNames.map { "" },
        val confirmDelete: Boolean = false,
    ) {
        val canSave get() = fields.all { it.isNotBlank() }
    }

    private var guid: String? = null
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    // Loaded once so edits survive the text editor taking this screen out of composition.
    init {
        if (noteId != null) {
            viewModelScope.launch {
                notes.note(noteId)?.let { n ->
                    guid = n.guid
                    _state.update { it.copy(typeId = n.typeId, fields = n.fields) }
                }
            }
        }
    }

    fun fieldNames() = types.get(_state.value.typeId).fieldNames

    fun setField(index: Int, text: String) =
        _state.update { s -> s.copy(fields = s.fields.mapIndexed { i, f -> if (i == index) text.trim() else f }) }

    fun save(onDone: () -> Unit) {
        val s = _state.value
        if (!s.canSave) return
        viewModelScope.launch {
            notes.saveNote(Note(noteId ?: 0, deckId, s.typeId, s.fields, guid))
            onDone()
        }
    }

    fun askDelete() = _state.update { it.copy(confirmDelete = true) }
    fun cancelDelete() = _state.update { it.copy(confirmDelete = false) }

    fun delete(onDone: () -> Unit) {
        val id = noteId ?: return
        viewModelScope.launch {
            notes.deleteNote(id)
            onDone()
        }
    }
}

class NoteEditScreen(sealedActivity: SealedLightActivity, private val deckId: Long, private val noteId: Long?) :
    LightScreen<Unit, NoteEditViewModel>(sealedActivity) {

    override val viewModelClass: Class<NoteEditViewModel>
        get() = NoteEditViewModel::class.java

    override fun createViewModel() =
        NoteEditViewModel(deckId, noteId, SpacedRepetitionGraph.get(lightContext).notes, DefaultNoteTypes)

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        val title = if (noteId == null) "Add card" else "Edit card"

        if (state.confirmDelete) {
            Scaffold(
                title = title,
                onBack = { viewModel.cancelDelete() },
                bottomBar = listOf(
                    LightBarButton.Text("CANCEL", onClick = { viewModel.cancelDelete() }),
                    LightBarButton.Text("DELETE", onClick = { viewModel.delete { goBack() } }),
                ),
            ) { Notice("Delete this card? This can't be undone.") }
            return
        }

        val save = LightBarButton.Text("SAVE", enabled = state.canSave, onClick = { viewModel.save { goBack() } })
        Scaffold(
            title = title,
            onBack = { goBack() },
            bottomBar = if (noteId == null) listOf(save) else listOf(LightBarButton.Text("DELETE", onClick = { viewModel.askDelete() }), save),
        ) {
            viewModel.fieldNames().forEachIndexed { index, name ->
                val text = state.fields.getOrElse(index) { "" }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .lightClickable {
                            editText(title = name, text = text) {
                                if (it is LightTextEditResult.Submitted) viewModel.setField(index, it.text)
                            }
                        }
                        .padding(vertical = 12.dp),
                ) {
                    LightText(text = name, variant = LightTextVariant.Detail, lighten = true)
                    LightText(
                        text = text.ifBlank { "Tap to edit" },
                        variant = LightTextVariant.Copy,
                        lighten = text.isBlank(),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
