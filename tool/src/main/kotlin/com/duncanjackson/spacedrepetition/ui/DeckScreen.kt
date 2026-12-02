package com.duncanjackson.spacedrepetition.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.duncanjackson.spacedrepetition.SpacedRepetitionGraph
import com.duncanjackson.spacedrepetition.domain.Deck
import com.duncanjackson.spacedrepetition.domain.DeckCounts
import com.duncanjackson.spacedrepetition.domain.DeckPaths
import com.duncanjackson.spacedrepetition.domain.DeckService
import com.duncanjackson.spacedrepetition.domain.DeckStore
import com.duncanjackson.spacedrepetition.domain.StudyService
import com.duncanjackson.spacedrepetition.domain.importing.ImportService
import com.thelightphone.sdk.InitialScreen
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.textentry.LightTextEditResult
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
    private val imports: ImportService,
) : LightViewModel<Unit>() {

    data class Child(val deck: Deck, val due: Int)

    data class State(
        val deck: Deck? = null,
        val counts: DeckCounts? = null,
        val children: List<Child> = emptyList(),
        /** Cards that deleting this deck would remove; non-null while asking for confirmation. */
        val confirmDeleteCards: Int? = null,
        val error: String? = null,
        /** File of an import that was cut off; non-null while telling the user. */
        val unfinishedImport: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        if (path == null) viewModelScope.launch { _state.update { it.copy(unfinishedImport = imports.unfinished()) } }
    }

    fun dismissUnfinishedImport() {
        _state.update { it.copy(unfinishedImport = null) }
        viewModelScope.launch { imports.clearUnfinished() }
    }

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
        return DeckViewModel(path, graph.decks, graph.deckService, graph.study, graph.imports)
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

        state.unfinishedImport?.let { file ->
            Confirm(
                title = file,
                question = "Import did not finish. Nothing was saved.",
                noLabel = "CLOSE",
                yesLabel = "RETRY",
                no = { viewModel.dismissUnfinishedImport() },
                yes = {
                    viewModel.dismissUnfinishedImport()
                    navigateTo({ ImportScreen(it, file) })
                },
            )
            return
        }

        if (deck != null && confirm != null) {
            Confirm(
                title = DeckPaths.leaf(deck.name),
                question = "Delete \"${DeckPaths.leaf(deck.name)}\", its subdecks and $confirm " +
                    (if (confirm == 1) "card" else "cards") + "? This can't be undone.",
                noLabel = "CANCEL",
                yesLabel = "DELETE",
                no = { viewModel.cancelDelete() },
                yes = { viewModel.delete { goBack() } },
            )
            return
        }

        Scaffold(title = deck?.let { DeckPaths.leaf(it.name) } ?: "Spaced Repetition", onBack = if (path == null) null else ({ goBack() })) {
            state.error?.let { Notice(it) }
            LazyColumn {
                if (deck != null) {
                    item {
                        val c = state.counts
                        MenuRow(if (state.children.isEmpty()) "Study" else "Study all", c?.let { "${it.new} · ${it.learning} · ${it.review}" }) {
                            navigateTo({ StudyScreen(it, deck.id) })
                        }
                    }
                }
                items(state.children, key = { it.deck.id }) { child ->
                    MenuRow(DeckPaths.leaf(child.deck.name), child.due.takeIf { it > 0 }?.toString(), if (deck == null) Tier.MAIN else Tier.SUB) {
                        navigateTo({ DeckScreen(it, child.deck.name) })
                    }
                }
                item { Spacer(Modifier.height(12.dp)) }
                if (deck == null) {
                    item { MenuRow("Statistics", tier = Tier.ACTION) { navigateTo({ StatisticsScreen(it) }) } }
                    item { MenuRow("New deck", tier = Tier.ACTION) { askName("New deck", "") { viewModel.createChild(it) } } }
                    item { MenuRow("Import", tier = Tier.ACTION) { navigateTo({ ImportListScreen(it) }) } }
                    item { MenuRow("Settings", tier = Tier.ACTION) { navigateTo({ SettingsScreen(it) }) } }
                } else {
                    item { MenuRow("Add card", tier = Tier.ACTION) {
                            navigateTo({ NoteTypeScreen(it) }) { type -> navigateTo({ NoteEditScreen(it, deck.id, null, type) }) }
                        } }
                    item { MenuRow("Cards", tier = Tier.ACTION) { navigateTo({ NoteListScreen(it, deck.id) }) } }
                    item { MenuRow("Statistics", tier = Tier.ACTION) { navigateTo({ StatisticsScreen(it, deck.id) }) } }
                    item { MenuRow("New subdeck", tier = Tier.ACTION) { askName("New subdeck", "") { viewModel.createChild(it) } } }
                    item {
                        MenuRow("Rename", tier = Tier.ACTION) {
                            askName("Rename deck", DeckPaths.leaf(deck.name)) { viewModel.rename(it) { goBack() } }
                        }
                    }
                    item { MenuRow("Delete", tier = Tier.ACTION) { viewModel.askDelete() } }
                }
            }
        }
    }
}
