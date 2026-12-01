package com.duncanjackson.spacedrepetition.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.duncanjackson.spacedrepetition.SpacedRepetitionGraph
import com.duncanjackson.spacedrepetition.domain.Card
import com.duncanjackson.spacedrepetition.domain.NoteStore
import com.duncanjackson.spacedrepetition.domain.NoteTypeRegistry
import com.duncanjackson.spacedrepetition.domain.DefaultNoteTypes
import com.duncanjackson.spacedrepetition.domain.Rating
import com.duncanjackson.spacedrepetition.domain.StudyNext
import com.duncanjackson.spacedrepetition.domain.StudyService
import com.duncanjackson.spacedrepetition.domain.TimeSource
import com.duncanjackson.spacedrepetition.domain.formatInterval
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class StudyViewModel(
    private val deckId: Long,
    private val study: StudyService,
    private val notes: NoteStore,
    private val types: NoteTypeRegistry,
    private val time: TimeSource,
) : LightViewModel<Unit>() {

    sealed interface View {
        data object Loading : View
        data object Done : View
        data class Waiting(val nextIn: String) : View
        data class Showing(
            val card: Card,
            val noteDeckId: Long,
            val front: String,
            val back: String,
            val revealed: Boolean,
            val labels: Map<Rating, String>,
        ) : View
    }

    private val _view = MutableStateFlow<View>(View.Loading)
    val view: StateFlow<View> = _view.asStateFlow()
    private var busy = false

    // The caller screen is disposed while the note editor is open, so reload here to show edits.
    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        viewModelScope.launch {
            val current = _view.value
            if (current is View.Showing) {
                val updated = show(current.card, current.revealed)
                if (updated != null) _view.value = updated else loadNext()
            } else {
                loadNext()
            }
        }
    }

    private suspend fun show(card: Card, revealed: Boolean): View.Showing? {
        val note = notes.note(card.noteId) ?: return null
        val face = types.get(note.typeId).cards(note.fields).firstOrNull { it.ord == card.ord } ?: return null
        val labels = study.preview(deckId, card).mapValues { formatInterval(it.value) }
        return View.Showing(card, note.deckId, face.front, face.back, revealed, labels)
    }

    private suspend fun loadNext() {
        _view.value = when (val next = study.next(deckId)) {
            is StudyNext.Show -> show(next.card, revealed = false) ?: View.Done
            is StudyNext.Wait -> View.Waiting("Next card in ${formatInterval(next.dueAt - time.nowMillis())}.")
            StudyNext.Done -> View.Done
        }
    }

    fun reveal() {
        (_view.value as? View.Showing)?.let { _view.value = it.copy(revealed = true) }
    }

    fun answer(rating: Rating) {
        val showing = _view.value as? View.Showing ?: return
        if (busy || !showing.revealed) return
        busy = true
        viewModelScope.launch {
            try {
                study.answer(deckId, showing.card, rating)
                loadNext()
            } finally {
                busy = false
            }
        }
    }
}

class StudyScreen(sealedActivity: SealedLightActivity, private val deckId: Long) :
    LightScreen<Unit, StudyViewModel>(sealedActivity) {

    override val viewModelClass: Class<StudyViewModel>
        get() = StudyViewModel::class.java

    override fun createViewModel(): StudyViewModel {
        val graph = SpacedRepetitionGraph.get(lightContext)
        return StudyViewModel(deckId, graph.study, graph.notes, DefaultNoteTypes, graph.time)
    }

    @Composable
    override fun Content() {
        val view by viewModel.view.collectAsState()
        when (val v = view) {
            StudyViewModel.View.Loading -> Scaffold("Study", { goBack() }) {}
            StudyViewModel.View.Done -> Scaffold("Study", { goBack() }) { Message("Done for now.") }
            is StudyViewModel.View.Waiting -> Scaffold("Study", { goBack() }) { Message("Done for now. ${v.nextIn}") }
            is StudyViewModel.View.Showing -> Showing(v)
        }
    }

    @Composable
    private fun Message(text: String) =
        LightText(text = text, variant = LightTextVariant.Copy, lighten = true, modifier = Modifier.padding(vertical = 16.dp))

    @Composable
    private fun Showing(v: StudyViewModel.View.Showing) {
        val edit = LightBarButton.Text("EDIT", onClick = {
            navigateTo({ NoteEditScreen(it, v.noteDeckId, v.card.noteId) })
        })
        Scaffold(
            title = "Study",
            onBack = { goBack() },
            // LightBottomBar holds at most three text items, so the four ratings sit in a 2x2 grid above it.
            bottomBar = if (v.revealed) listOf(edit) else listOf(edit, LightBarButton.Text("SHOW ANSWER", onClick = { viewModel.reveal() })),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .lightClickable { viewModel.reveal() }
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 16.dp),
            ) {
                LightText(text = v.front, variant = LightTextVariant.Paragraph)
                if (v.revealed) {
                    LightText(text = v.back, variant = LightTextVariant.Paragraph, lighten = true, modifier = Modifier.padding(top = 24.dp))
                }
            }
            if (v.revealed) {
                Row { RatingCell("Again", v.labels[Rating.AGAIN], Rating.AGAIN); RatingCell("Hard", v.labels[Rating.HARD], Rating.HARD) }
                Row { RatingCell("Good", v.labels[Rating.GOOD], Rating.GOOD); RatingCell("Easy", v.labels[Rating.EASY], Rating.EASY) }
            }
        }
    }

    @Composable
    private fun RowScope.RatingCell(name: String, interval: String?, rating: Rating) {
        Column(
            modifier = Modifier.weight(1f).lightClickable { viewModel.answer(rating) }.padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LightText(text = name, variant = LightTextVariant.Button)
            LightText(text = interval.orEmpty(), variant = LightTextVariant.Detail, lighten = true, align = TextAlign.Center)
        }
    }
}
