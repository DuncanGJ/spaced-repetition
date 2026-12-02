package com.duncanjackson.spacedrepetition.domain

/** The settings a user can change. One set for every deck; defaults are Anki's. */
data class UserSettings(
    val newCardsPerDay: Int = 20,
    val reviewsPerDay: Int = 200,
    val learningStepsMinutes: List<Int> = listOf(1, 10),
    val startingEasePercent: Int = 250,
    val darkTheme: Boolean = true,
) {
    fun scheduler() = SchedulerSettings(
        learningStepsMinutes = learningStepsMinutes,
        startingEase = startingEasePercent * 10,
        newCardsPerDay = newCardsPerDay,
        maxReviewsPerDay = reviewsPerDay,
    )
}

/** Holds the saved settings. [settingsFor] takes a deck so per-deck settings can be added behind it. */
interface SettingsStore : SettingsSource {
    val current: UserSettings
    suspend fun save(settings: UserSettings)
    override fun settingsFor(deckId: Long) = current.scheduler()
}

sealed interface SettingEdit {
    data class Accepted(val settings: UserSettings) : SettingEdit
    data class Rejected(val reason: String) : SettingEdit
}

data class SettingChange(val label: String, val from: String, val to: String)

enum class Setting(val label: String) {
    NEW_CARDS("New cards per day"),
    REVIEWS("Reviews per day"),
    LEARNING_STEPS("Learning steps"),
    STARTING_EASE("Starting ease"),
    THEME("Theme");

    fun show(s: UserSettings): String = when (this) {
        NEW_CARDS -> s.newCardsPerDay.toString()
        REVIEWS -> s.reviewsPerDay.toString()
        LEARNING_STEPS -> s.learningStepsMinutes.joinToString(" ") { "${it}m" }
        STARTING_EASE -> "${s.startingEasePercent}%"
        THEME -> if (s.darkTheme) "Dark" else "Light"
    }

    /** [s] with this setting read from what the user typed, or why the text was refused. */
    fun parse(s: UserSettings, text: String): SettingEdit {
        fun number(range: IntRange, then: (Int) -> UserSettings): SettingEdit {
            val n = text.trim().removeSuffix("%").trim().toIntOrNull()
            return if (n != null && n in range) SettingEdit.Accepted(then(n))
            else SettingEdit.Rejected("$label must be a number from ${range.first} to ${range.last}.")
        }
        return when (this) {
            NEW_CARDS -> number(0..9999) { s.copy(newCardsPerDay = it) }
            REVIEWS -> number(0..9999) { s.copy(reviewsPerDay = it) }
            STARTING_EASE -> number(130..500) { s.copy(startingEasePercent = it) }
            LEARNING_STEPS -> {
                val steps = text.trim().split(Regex("[\\s,]+")).filter { it.isNotEmpty() }.map { it.removeSuffix("m").toIntOrNull() }
                if (steps.isNotEmpty() && steps.size <= 10 && steps.all { it != null && it in 1..1440 }) {
                    SettingEdit.Accepted(s.copy(learningStepsMinutes = steps.filterNotNull()))
                } else {
                    SettingEdit.Rejected("$label must be 1 to 10 times in minutes, such as 1 10.")
                }
            }
            THEME -> SettingEdit.Accepted(s.copy(darkTheme = !s.darkTheme))
        }
    }

    companion object {
        fun changes(from: UserSettings, to: UserSettings): List<SettingChange> =
            entries.filter { it.show(from) != it.show(to) }.map { SettingChange(it.label, it.show(from), it.show(to)) }
    }
}
