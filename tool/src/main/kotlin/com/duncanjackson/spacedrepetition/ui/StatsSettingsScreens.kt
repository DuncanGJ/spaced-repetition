package com.duncanjackson.spacedrepetition.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.duncanjackson.spacedrepetition.SpacedRepetitionGraph
import com.duncanjackson.spacedrepetition.domain.Setting
import com.duncanjackson.spacedrepetition.domain.SettingChange
import com.duncanjackson.spacedrepetition.domain.SettingEdit
import com.duncanjackson.spacedrepetition.domain.SettingsStore
import com.duncanjackson.spacedrepetition.domain.Statistics
import com.duncanjackson.spacedrepetition.domain.UserSettings
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.textentry.LightTextEditResult
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

fun applyTheme(settings: UserSettings) =
    if (settings.darkTheme) LightThemeController.setDarkTheme() else LightThemeController.setLightTheme()

@Composable
private fun ValueRow(label: String, value: String, changed: Boolean = false, onClick: (() -> Unit)? = null) {
    val modifier = Modifier.fillMaxWidth().let { if (onClick == null) it else it.lightClickable(onClick = onClick) }
    Row(modifier = modifier.padding(vertical = 10.dp)) {
        LightText(text = label, variant = LightTextVariant.Paragraph, modifier = Modifier.weight(1f).padding(end = 12.dp))
        LightText(text = value, variant = LightTextVariant.Paragraph, lighten = !changed)
    }
}

/** Text only. [deckId] null covers every deck. */
class StatisticsScreen(sealedActivity: SealedLightActivity, private val deckId: Long? = null) :
    SimpleLightScreen<Unit>(sealedActivity) {

    @Composable
    override fun Content() {
        val stats by produceState<Statistics?>(null) {
            value = SpacedRepetitionGraph.get(lightContext).statistics.statistics(deckId)
        }
        Scaffold(title = "Statistics", onBack = { goBack() }) {
            stats?.let { s ->
                ValueRow("Due today", count(s.dueToday))
                ValueRow("Reviewed today", count(s.reviewedToday))
                ValueRow("New cards", count(s.newCards))
                ValueRow("Learning", count(s.learning))
                ValueRow("In review", count(s.inReview))
                ValueRow("Correct, last 30 days", s.correctPercent?.let { "$it%" } ?: "–")
                ValueRow("Streak", if (s.streakDays == 1) "1 day" else "${count(s.streakDays)} days")
            }
        }
    }
}

class SettingsViewModel(private val store: SettingsStore) : LightViewModel<Unit>() {

    data class State(
        val saved: UserSettings,
        val draft: UserSettings,
        /** True while the "Save changes?" screen is up. */
        val reviewing: Boolean = false,
        val refused: String? = null,
    ) {
        val changes: List<SettingChange> get() = Setting.changes(saved, draft)
    }

    private val _state = MutableStateFlow(State(store.current, store.current))
    val state: StateFlow<State> = _state.asStateFlow()
    private var leaving = false

    fun edit(setting: Setting, text: String) = _state.update {
        when (val edit = setting.parse(it.draft, text)) {
            is SettingEdit.Accepted -> it.copy(draft = edit.settings, refused = null)
            is SettingEdit.Rejected -> it.copy(refused = edit.reason)
        }
    }

    fun review() = _state.update { it.copy(reviewing = it.changes.isNotEmpty(), refused = null) }

    fun resetToDefaults() = _state.update { it.copy(draft = UserSettings()) }.also { review() }

    fun undo() = _state.update { it.copy(draft = it.saved, reviewing = false) }

    fun confirm() {
        val draft = _state.value.draft
        viewModelScope.launch {
            store.save(draft)
            applyTheme(draft)
            _state.value = State(draft, draft)
        }
    }

    /** Back with unsaved edits opens the review, so they are neither saved nor dropped by accident. */
    override fun onBackPressed(): Boolean {
        val s = _state.value
        if (s.reviewing) return true
        if (s.changes.isEmpty()) return false
        review()
        return true
    }
}

class SettingsScreen(sealedActivity: SealedLightActivity) : LightScreen<Unit, SettingsViewModel>(sealedActivity) {

    override val viewModelClass: Class<SettingsViewModel>
        get() = SettingsViewModel::class.java

    override fun createViewModel() = SettingsViewModel(SpacedRepetitionGraph.get(lightContext).settings)

    @Composable
    override fun Content() {
        val state by viewModel.state.collectAsState()
        if (state.reviewing) {
            Scaffold(
                title = "Save changes?",
                onBack = null,
                bottomBar = listOf(
                    LightBarButton.Text("UNDO", onClick = { viewModel.undo() }),
                    LightBarButton.Text("CONFIRM", onClick = { viewModel.confirm() }),
                ),
            ) {
                state.changes.forEach { ValueRow(it.label, "${it.from} → ${it.to}", changed = true) }
            }
            return
        }
        Scaffold(
            title = "Settings",
            onBack = { goBack() },
            main = if (state.changes.isEmpty()) null else Action("SAVE") { viewModel.review() },
        ) {
            Setting.entries.forEach { setting ->
                val shown = setting.show(state.draft)
                ValueRow(setting.label, shown, changed = shown != setting.show(state.saved)) {
                    if (setting == Setting.THEME) viewModel.edit(setting, "")
                    else editText(title = setting.label, text = shown.removeSuffix("%").replace("m", ""), singleLine = true, submitLabel = "SET") {
                        if (it is LightTextEditResult.Submitted) viewModel.edit(setting, it.text)
                    }
                }
            }
            MenuRow("Reset to defaults", tier = Tier.ACTION) { viewModel.resetToDefaults() }
            state.refused?.let { Notice(it) }
        }
    }
}
