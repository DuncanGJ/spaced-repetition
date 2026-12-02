package com.duncanjackson.spacedrepetition.ui

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewModelScope
import com.duncanjackson.spacedrepetition.SpacedRepetitionGraph
import com.duncanjackson.spacedrepetition.domain.Deck
import com.duncanjackson.spacedrepetition.domain.DeckCounts
import com.duncanjackson.spacedrepetition.domain.DeckPaths
import com.duncanjackson.spacedrepetition.domain.DeckService
import com.duncanjackson.spacedrepetition.domain.DeckStore
import com.duncanjackson.spacedrepetition.domain.StudyService
import com.thelightphone.sdk.InitialScreen
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.textentry.LightTextEditResult
import com.thelightphone.sdk.ui.LightBarButton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class DeckViewModel(
    private val path: String?,
    private val decks: DeckStore,
    private val service: DeckService,
    private val study: StudyService,
) : LightViewModel<Unit>() {

    data class Child(val deck: Deck, val due: Int)

    data class State(
        val deck: Deck? = null,
        val counts: DeckCounts? = null,
        val children: List<Child> = emptyList(),
        /** Cards that deleting this deck would remove; non-null while asking for confirmation. */
        val confirmDeleteCards: Int? = null,
        val error: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        viewModelScope.launch { refresh() }
    }

    private suspend fun refresh() {
        val all = decks.decks()
        val deck = path?.let { p -> all.firstOrNull { it.name == p } }
        val children = DeckPaths.children(all, path).map { Child(it, study.counts(it.id).total) }
        _state.update { it.copy(deck = deck, counts = deck?.let { d -> study.counts(d.id) }, children = children) }
    }

    fun createChild(leaf: String) {
        viewModelScope.launch {
            val error = service.create(path, leaf)
            _state.update { it.copy(error = error) }
            refresh()
        }
    }

    fun rename(leaf: String, onDone: () -> Unit) {
        val deck = _state.value.deck ?: return
        viewModelScope.launch {
            val error = service.rename(deck, leaf)
            _state.update { it.copy(error = error) }
            if (error == null) onDone()
        }
    }

    fun askDelete() {
        val deck = _state.value.deck ?: return
        viewModelScope.launch { _state.update { it.copy(confirmDeleteCards = service.cardsToDelete(deck), error = null) } }
    }

    fun cancelDelete() = _state.update { it.copy(confirmDeleteCards = null) }

    fun delete(onDone: () -> Unit) {
        val deck = _state.value.deck ?: return
        viewModelScope.launch {
            service.delete(deck)
            onDone()
        }
    }
}

@InitialScreen
class DeckScreen(sealedActivity: SealedLightActivity, private val path: String? = null) :
    LightScreen<Unit, DeckViewModel>(sealedActivity) {

    override val viewModelClass: Class<DeckViewModel>
        get() = DeckViewModel::class.java

    override fun createViewModel(): DeckViewModel {
        val graph = SpacedRepetitionGraph.get(lightContext)
        return DeckViewModel(path, graph.decks, graph.deckService, graph.study)
    }

    private fun askName(title: String, initial: String, onName: (String) -> Unit) =
        editText(title = title, text = initial, singleLine = true, submitLabel = "SAVE") {
            if (it is LightTextEditResult.Submitted) onName(it.text)
        }

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        val deck = state.deck
        val confirm = state.confirmDeleteCards

        if (deck != null && confirm != null) {
            Scaffold(
                title = DeckPaths.leaf(deck.name),
                onBack = { viewModel.cancelDelete() },
                bottomBar = listOf(
                    LightBarButton.Text("CANCEL", onClick = { viewModel.cancelDelete() }),
                    LightBarButton.Text("DELETE", onClick = { viewModel.delete { goBack() } }),
                ),
            ) {
                Notice(
                    "Delete \"${DeckPaths.leaf(deck.name)}\", its subdecks and $confirm " +
                        (if (confirm == 1) "card" else "cards") + "? This can't be undone.",
                )
            }
            return
        }

        Scaffold(title = deck?.let { DeckPaths.leaf(it.name) } ?: "Spaced Repetition", onBack = if (path == null) null else ({ goBack() })) {
            state.error?.let { Notice(it) }
            LazyColumn {
                if (deck != null) {
                    item {
                        val c = state.counts
                        MenuRow("Study", c?.let { "${it.new} · ${it.learning} · ${it.review}" }) {
                            navigateTo({ StudyScreen(it, deck.id) })
                        }
                    }
                }
                items(state.children, key = { it.deck.id }) { child ->
                    MenuRow(DeckPaths.leaf(child.deck.name), child.due.takeIf { it > 0 }?.toString()) {
                        navigateTo({ DeckScreen(it, child.deck.name) })
                    }
                }
                if (deck == null) {
                    item { MenuRow("New deck") { askName("New deck", "") { viewModel.createChild(it) } } }
                } else {
                    item { MenuRow("Add card") { navigateTo({ NoteEditScreen(it, deck.id, null) }) } }
                    item { MenuRow("Cards") { navigateTo({ NoteListScreen(it, deck.id) }) } }
                    item { MenuRow("New subdeck") { askName("New subdeck", "") { viewModel.createChild(it) } } }
                    item {
                        MenuRow("Rename") {
                            askName("Rename deck", DeckPaths.leaf(deck.name)) { viewModel.rename(it) { goBack() } }
                        }
                    }
                    item { MenuRow("Delete") { viewModel.askDelete() } }
                }
            }
        }
    }
}
