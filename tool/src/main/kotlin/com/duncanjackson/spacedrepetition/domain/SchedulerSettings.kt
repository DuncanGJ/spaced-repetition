package com.duncanjackson.spacedrepetition.domain

data class SchedulerSettings(
    val learningStepsMinutes: List<Int> = listOf(1, 10),
    val relearningStepsMinutes: List<Int> = listOf(10),
    val graduatingIntervalDays: Int = 1,
    val easyIntervalDays: Int = 4,
    val startingEase: Int = 2500,
    val easyBonus: Double = 1.3,
    val hardIntervalFactor: Double = 1.2,
    val intervalModifier: Double = 1.0,
    val lapseNewIntervalMultiplier: Double = 0.0,
    val minimumLapseIntervalDays: Int = 1,
    val maximumIntervalDays: Int = 36500,
    val newCardsPerDay: Int = 20,
    val maxReviewsPerDay: Int = 200,
    val learnAheadMinutes: Int = 20,
    val dayRolloverHour: Int = 4,
)

fun interface SettingsSource {
    fun settingsFor(deckId: Long): SchedulerSettings
}

/** Per-deck settings are a future extension; every deck gets the defaults today. */
val DefaultSettings = SettingsSource { SchedulerSettings() }
