package com.duncanjackson.spacedrepetition.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class SettingsAndStatisticsTest {
    private val defaults = UserSettings()

    private fun accepted(setting: Setting, text: String, from: UserSettings = defaults) =
        assertIs<SettingEdit.Accepted>(setting.parse(from, text)).settings

    private fun rejected(setting: Setting, text: String) = assertIs<SettingEdit.Rejected>(setting.parse(defaults, text)).reason

    @Test fun defaultsAreAnkis() {
        assertEquals(SchedulerSettings(), defaults.scheduler())
        assertEquals(listOf("20", "200", "1m 10m", "250%", "Dark"), Setting.entries.map { it.show(defaults) })
    }

    @Test fun editsAreParsedFromWhatTheUserTypes() {
        assertEquals(30, accepted(Setting.NEW_CARDS, " 30 ").newCardsPerDay)
        assertEquals(0, accepted(Setting.REVIEWS, "0").reviewsPerDay)
        assertEquals(listOf(1, 10, 60), accepted(Setting.LEARNING_STEPS, "1m, 10 60m").learningStepsMinutes)
        assertEquals(2300, accepted(Setting.STARTING_EASE, "230%").scheduler().startingEase)
        assertEquals(false, accepted(Setting.THEME, "").darkTheme)
    }

    @Test fun badEditsSayWhatIsAllowed() {
        assertEquals("New cards per day must be a number from 0 to 9999.", rejected(Setting.NEW_CARDS, "many"))
        assertEquals("New cards per day must be a number from 0 to 9999.", rejected(Setting.NEW_CARDS, "-1"))
        assertEquals("Starting ease must be a number from 130 to 500.", rejected(Setting.STARTING_EASE, "100"))
        assertEquals("Learning steps must be 1 to 10 times in minutes, such as 1 10.", rejected(Setting.LEARNING_STEPS, ""))
        assertEquals("Learning steps must be 1 to 10 times in minutes, such as 1 10.", rejected(Setting.LEARNING_STEPS, "1 x"))
        assertEquals("Learning steps must be 1 to 10 times in minutes, such as 1 10.", rejected(Setting.LEARNING_STEPS, "0"))
    }

    @Test fun changesListOnlyWhatDiffers() {
        val edited = defaults.copy(newCardsPerDay = 30, darkTheme = false)
        assertEquals(
            listOf(SettingChange("New cards per day", "20", "30"), SettingChange("Theme", "Dark", "Light")),
            Setting.changes(defaults, edited),
        )
        assertEquals(emptyList(), Setting.changes(edited, edited))
    }

    private val day = 86_400_000L
    private val now = 100 * day + 12 * 3_600_000L

    private fun log(daysAgo: Int, rating: Rating = Rating.GOOD) = ReviewLog(0, 1, now - daysAgo * day, rating, CardKind.REVIEW)

    @Test fun statisticsCountStatesAnswersAndStreak() {
        val today = dayNumber(now, 0, 4)
        val cards = listOf(
            Card(1, 1, 0, CardState.New),
            Card(2, 1, 0, CardState.Learning(0, now)),
            Card(3, 1, 0, CardState.Relearning(0, now, 3, 2500)),
            Card(4, 1, 0, CardState.Review(5, 2500, today)),
            Card(5, 1, 0, CardState.Review(5, 2500, today + 3)),
        )
        val logs = listOf(log(0), log(0, Rating.AGAIN), log(1), log(2, Rating.HARD), log(4), log(40, Rating.AGAIN))
        val s = Statistics.of(cards, logs, now, 0, 4)
        assertEquals(Statistics(dueToday = 3, reviewedToday = 2, newCards = 1, learning = 2, inReview = 2, correctPercent = 80, streakDays = 3), s)
    }

    @Test fun streakSurvivesUntilTodayIsOverAndIsZeroAfterAGap() {
        assertEquals(2, Statistics.of(emptyList(), listOf(log(1), log(2)), now, 0, 4).streakDays)
        assertEquals(0, Statistics.of(emptyList(), listOf(log(2), log(3)), now, 0, 4).streakDays)
        assertNull(Statistics.of(emptyList(), emptyList(), now, 0, 4).correctPercent)
    }
}
