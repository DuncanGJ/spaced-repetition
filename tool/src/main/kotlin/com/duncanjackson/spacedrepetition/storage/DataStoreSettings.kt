package com.duncanjackson.spacedrepetition.storage

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.duncanjackson.spacedrepetition.domain.SettingsStore
import com.duncanjackson.spacedrepetition.domain.UserSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class DataStoreSettings(private val store: DataStore<Preferences>) : SettingsStore {

    // shortcut: one blocking read of a small file at start-up, so the scheduler never sees defaults by mistake.
    @Volatile
    override var current: UserSettings = runBlocking { read(store.data.first()) }
        private set

    override suspend fun save(settings: UserSettings) {
        store.edit {
            it[NEW_CARDS] = settings.newCardsPerDay
            it[REVIEWS] = settings.reviewsPerDay
            it[STEPS] = settings.learningStepsMinutes.joinToString(" ")
            it[EASE] = settings.startingEasePercent
            it[DARK] = settings.darkTheme
        }
        current = settings
    }

    private fun read(p: Preferences): UserSettings {
        val d = UserSettings()
        return UserSettings(
            newCardsPerDay = p[NEW_CARDS] ?: d.newCardsPerDay,
            reviewsPerDay = p[REVIEWS] ?: d.reviewsPerDay,
            learningStepsMinutes = p[STEPS]?.split(' ')?.mapNotNull(String::toIntOrNull)?.takeIf { it.isNotEmpty() } ?: d.learningStepsMinutes,
            startingEasePercent = p[EASE] ?: d.startingEasePercent,
            darkTheme = p[DARK] ?: d.darkTheme,
        )
    }

    private companion object {
        val NEW_CARDS = intPreferencesKey("new_cards_per_day")
        val REVIEWS = intPreferencesKey("reviews_per_day")
        val STEPS = stringPreferencesKey("learning_steps_minutes")
        val EASE = intPreferencesKey("starting_ease_percent")
        val DARK = booleanPreferencesKey("dark_theme")
    }
}
