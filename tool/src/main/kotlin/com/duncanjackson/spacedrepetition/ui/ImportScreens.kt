package com.duncanjackson.spacedrepetition.ui

import android.database.sqlite.SQLiteFullException
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.duncanjackson.spacedrepetition.SpacedRepetitionGraph
import com.duncanjackson.spacedrepetition.domain.importing.ImportFile
import com.duncanjackson.spacedrepetition.domain.importing.ImportPlan
import com.duncanjackson.spacedrepetition.domain.importing.ImportRecord
import com.duncanjackson.spacedrepetition.domain.importing.ImportService
import com.duncanjackson.spacedrepetition.domain.importing.Planned
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun count(n: Int): String = String.format(Locale.US, "%,d", n)

fun cards(n: Int): String = if (n == 1) "1 card" else "${count(n)} cards"

class ImportListViewModel(private val service: ImportService) : LightViewModel<Unit>() {
    data class State(val files: List<ImportFile>? = null, val history: List<ImportRecord> = emptyList())

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        viewModelScope.launch { _state.value = State(service.files(), service.history()) }
    }
}

class ImportListScreen(sealedActivity: SealedLightActivity) : LightScreen<Unit, ImportListViewModel>(sealedActivity) {

    override val viewModelClass: Class<ImportListViewModel>
        get() = ImportListViewModel::class.java

    override fun createViewModel() = ImportListViewModel(SpacedRepetitionGraph.get(lightContext).imports)

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        val day = SimpleDateFormat("MMM d", Locale.getDefault())
        Scaffold(title = "Import", onBack = { goBack() }) {
            LazyColumn {
                if (state.files?.isEmpty() == true) item { Notice("No files. Add them with the Tool Manager.") }
                items(state.files.orEmpty(), key = { it.name }) { file ->
                    MenuRow(file.name) { navigateTo({ ImportScreen(it, file.name) }) }
                }
                if (state.history.isNotEmpty()) {
                    item { LightText("Imported", LightTextVariant.Detail, lighten = true, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp)) }
                    items(state.history) { record ->
                        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            LightText(
                                text = record.file,
                                variant = LightTextVariant.Detail,
                                lighten = true,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 12.dp),
                            )
                            LightText("${day.format(Date(record.atMillis))} · ${cards(record.cards)}", LightTextVariant.Detail, lighten = true)
                        }
                    }
                }
            }
        }
    }
}

class ImportViewModel(private val file: String, private val service: ImportService) : LightViewModel<Unit>() {

    sealed interface View {
        data object Reading : View
        data class Summary(val plan: ImportPlan) : View
        data class Saving(val done: Int, val total: Int) : View
        data class Done(val cards: Int) : View

        /** The file cannot be imported; trying again would not help. */
        data class Refused(val reason: String, val advice: String?) : View
        data class Failed(val reason: String, val advice: String) : View
    }

    private val _view = MutableStateFlow<View>(View.Reading)
    val view: StateFlow<View> = _view.asStateFlow()
    private var saving: Job? = null
    private var stopped = false

    init {
        read()
    }

    fun read() {
        _view.value = View.Reading
        viewModelScope.launch {
            _view.value = try {
                when (val planned = service.plan(file)) {
                    is Planned.Ready -> View.Summary(planned.plan)
                    Planned.NeedsZstd -> View.Refused(
                        "Import unavailable. This tool can't read Anki's newest format yet.",
                        "In Anki, select export with 'Support older Anki versions' ticked.",
                    )
                    Planned.Unreadable -> View.Refused("This file can't be read.", null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (outOfStorage(e)) failed(e) else View.Refused("This file can't be read.", null)
            }
        }
    }

    fun start() {
        val plan = (_view.value as? View.Summary)?.plan ?: return
        _view.value = View.Saving(0, plan.notes.size)
        saving = viewModelScope.launch {
            _view.value = try {
                service.run(file, plan) { done -> _view.value = View.Saving(done, plan.notes.size) }
                View.Done(plan.cards)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(e)
            }
        }
    }

    /** Stops the save, which undoes it. If it finished first, the result stays on screen and [onStopped] is not called. */
    fun cancel(onStopped: () -> Unit) {
        val job = saving ?: return
        viewModelScope.launch {
            job.cancelAndJoin()
            if (_view.value is View.Saving) {
                service.clearUnfinished()
                stopped = true
                onStopped()
            }
        }
    }

    fun deleteFile(onDone: () -> Unit) {
        service.delete(file)
        onDone()
    }

    /** Back does nothing while saving; CANCEL is the way out. */
    override fun onBackPressed() = _view.value is View.Saving && !stopped

    private fun outOfStorage(e: Throwable): Boolean =
        generateSequence(e) { it.cause }.any { it is SQLiteFullException || it.message?.contains("ENOSPC") == true }

    private fun failed(e: Exception) =
        if (outOfStorage(e)) View.Failed("The phone ran out of storage.", "Nothing was saved. Free up space and try again.")
        else View.Failed(e.message?.let { "Something went wrong: ${it.take(120)}" } ?: "Something went wrong.", "Nothing was saved.")
}

class ImportScreen(sealedActivity: SealedLightActivity, private val file: String) :
    LightScreen<Unit, ImportViewModel>(sealedActivity) {

    override val viewModelClass: Class<ImportViewModel>
        get() = ImportViewModel::class.java

    override fun createViewModel() = ImportViewModel(file, SpacedRepetitionGraph.get(lightContext).imports)

    @Composable
    override fun Content() {
        val view by viewModel.view.collectAsState()
        when (val v = view) {
            ImportViewModel.View.Reading -> Scaffold(file, { goBack() }) { Line("Reading…", lighten = true) }
            is ImportViewModel.View.Summary -> Summary(v.plan)
            is ImportViewModel.View.Saving -> Scaffold(file, onBack = null, main = Action("CANCEL") { viewModel.cancel { goBack() } }) {
                Line("Importing ${count(v.done)} of ${count(v.total)}", lighten = true)
            }
            is ImportViewModel.View.Done -> Scaffold(
                title = file,
                onBack = { goBack() },
                minor = Action("DELETE FILE") { viewModel.deleteFile { goBack() } },
                main = Action("DONE") { goBack() },
            ) {
                Line("Imported ${cards(v.cards)}.")
                Small("The file is still on the phone. Delete it to free space.", lighten = true)
            }
            is ImportViewModel.View.Refused -> Scaffold(file, { goBack() }) {
                Small(v.reason)
                v.advice?.let { Small(it, lighten = true) }
            }
            is ImportViewModel.View.Failed -> Scaffold(
                title = file,
                onBack = { goBack() },
                bottomBar = listOf(LightBarButton.Text("CLOSE", onClick = { goBack() }), LightBarButton.Text("RETRY", onClick = { viewModel.read() })),
            ) {
                Line("Import failed")
                Small(v.reason)
                Small(v.advice, lighten = true)
            }
        }
    }

    @Composable
    private fun Summary(plan: ImportPlan) {
        val buttons = if (plan.cards == 0) emptyList() else listOf(
            LightBarButton.Text("CANCEL", onClick = { goBack() }),
            LightBarButton.Text("IMPORT", onClick = { viewModel.start() }),
        )
        Scaffold(title = file, onBack = { goBack() }, bottomBar = buttons) {
            Line(cards(plan.cards))
            if (plan.cards > 0) Small(if (plan.decks == 1) "Into 1 deck." else "Into ${count(plan.decks)} decks.")
            Loss(plan.lostImages, "lose images.", "loses images.")
            Loss(plan.lostAudio, "lose audio.", "loses audio.")
            Loss(plan.lostLayout, "lose their custom layout.", "loses its custom layout.")
            Loss(plan.empty, "left out, empty without media.", "left out, empty without media.")
            if (plan.alreadyHere > 0) Small("${count(plan.alreadyHere)} already here, skipped.", lighten = true)
        }
    }

    @Composable
    private fun Loss(n: Int, many: String, one: String) {
        if (n > 0) Small("${cards(n)} ${if (n == 1) one else many}", lighten = true)
    }

    @Composable
    private fun Line(text: String, lighten: Boolean = false) =
        LightText(text, LightTextVariant.Copy, lighten = lighten, modifier = Modifier.padding(vertical = 12.dp))

    @Composable
    private fun Small(text: String, lighten: Boolean = false) =
        LightText(text, LightTextVariant.Paragraph, lighten = lighten, modifier = Modifier.padding(vertical = 5.dp))
}
