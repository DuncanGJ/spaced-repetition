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
import com.duncanjackson.spacedrepetition.domain.Check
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
import com.thelightphone.sdk.textentry.LightTextEditResult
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
            val check: Check = Check.SelfRated,
            /** Answers of a [Check.Choice] in the order shown. */
            val options: List<String> = emptyList(),
            /** What the user typed or picked; non-null once a checked card is answered. */
            val given: String? = null,
            val wasCorrect: Boolean = false,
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
                when {
                    updated == null -> loadNext()
                    // An answered card was already graded, so an edit to it must not reopen the question.
                    current.given != null -> _view.value = updated.copy(given = current.given, wasCorrect = current.wasCorrect, options = current.options)
                    else -> _view.value = updated
                }
            } else {
                loadNext()
            }
        }
    }

    private suspend fun show(card: Card, revealed: Boolean): View.Showing? {
        val note = notes.note(card.noteId) ?: return null
        val face = types.get(note.typeId).cards(note.fields).firstOrNull { it.ord == card.ord } ?: return null
        val labels = study.preview(deckId, card).mapValues { formatInterval(it.value) }
        val options = (face.check as? Check.Choice)?.let { (it.wrong + it.correct).shuffled() }.orEmpty()
        return View.Showing(card, note.deckId, face.front, face.back, revealed, labels, face.check, options)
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
        if (showing.check != Check.SelfRated || !showing.revealed) return
        grade(showing, rating) { loadNext() }
    }

    /** Grades a typed or picked answer at once: right is Good, wrong is Again. The result stays up until [next]. */
    fun answerWith(input: String) {
        val showing = _view.value as? View.Showing ?: return
        if (showing.given != null) return
        val correct = when (val check = showing.check) {
            Check.SelfRated -> return
            is Check.Typed -> check.accepts(input)
            is Check.Choice -> input == check.correct
        }
        grade(showing, if (correct) Rating.GOOD else Rating.AGAIN) {
            _view.value = showing.copy(revealed = true, given = input, wasCorrect = correct)
        }
    }

    fun next() {
        if ((_view.value as? View.Showing)?.given == null || busy) return
        viewModelScope.launch { loadNext() }
    }

    private fun grade(showing: View.Showing, rating: Rating, then: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                study.answer(deckId, showing.card, rating)
                then()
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
        val edit = Action("EDIT") { navigateTo({ NoteEditScreen(it, v.noteDeckId, v.card.noteId) }) }
        when (val check = v.check) {
            Check.SelfRated -> SelfRated(v, edit)
            is Check.Typed -> if (v.given == null) {
                val type = Action("TYPE") {
                    editText(title = "Answer", text = "", singleLine = true) {
                        if (it is LightTextEditResult.Submitted) viewModel.answerWith(it.text)
                    }
                }
                Scaffold("Study", { goBack() }, minor = edit, main = type) { CardText(v.front) }
            } else {
                Scaffold("Study", { goBack() }, minor = edit, main = Action("NEXT") { viewModel.next() }) {
                    Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        CardText(v.front)
                        Labelled("You typed", v.given.ifBlank { "(nothing)" }, struck = !v.wasCorrect, lighten = !v.wasCorrect)
                        Labelled("Answer", v.back, struck = false, lighten = false)
                    }
                }
            }
            is Check.Choice -> Scaffold(
                title = "Study",
                onBack = { goBack() },
                minor = edit,
                main = if (v.given == null) null else Action("NEXT") { viewModel.next() },
            ) {
                Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    CardText(v.front)
                    v.options.forEach { option ->
                        if (v.given == null) MenuRow(option) { viewModel.answerWith(option) } else Answered(option, check.correct, v.given)
                    }
                }
            }
        }
    }

    @Composable
    private fun SelfRated(v: StudyViewModel.View.Showing, edit: Action) {
        Scaffold(
            title = "Study",
            onBack = { goBack() },
            minor = edit,
            // Once revealed, the rating grid above the bar replaces the main action.
            main = if (v.revealed) null else Action("SHOW") { viewModel.reveal() },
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
    private fun CardText(text: String) =
        LightText(text = text, variant = LightTextVariant.Paragraph, modifier = Modifier.padding(vertical = 16.dp))

    @Composable
    private fun Labelled(label: String, text: String, struck: Boolean, lighten: Boolean) {
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            LightText(text = label, variant = LightTextVariant.Detail, lighten = true)
            LightText(text = text, variant = LightTextVariant.Copy, strikethrough = struck, lighten = lighten)
        }
    }

    /** One option after answering: the correct one in full weight, a wrong pick struck through. */
    @Composable
    private fun Answered(option: String, correct: String, given: String) {
        val wrongPick = option == given && option != correct
        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
            LightText(
                text = option,
                variant = LightTextVariant.Copy,
                lighten = option != correct,
                strikethrough = wrongPick,
                modifier = Modifier.weight(1f),
            )
            when {
                option == correct -> LightText("correct", LightTextVariant.Detail, lighten = true)
                wrongPick -> LightText("your answer", LightTextVariant.Detail, lighten = true)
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
