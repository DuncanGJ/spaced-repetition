package com.duncanjackson.spacedrepetition.domain

data class Statistics(
    /** Learning cards plus reviews due, without the daily limits and without new cards. */
    val dueToday: Int,
    val reviewedToday: Int,
    val newCards: Int,
    val learning: Int,
    val inReview: Int,
    /** Percent of answers in the last 30 days that were not Again, or null with no answers. */
    val correctPercent: Int?,
    /** Days in a row with a review, ending today or, if today has none yet, yesterday. */
    val streakDays: Int,
) {
    companion object {
        private const val WINDOW_DAYS = 30

        /** [logs] must cover the whole history of [cards]. */
        fun of(cards: List<Card>, logs: List<ReviewLog>, now: Long, offset: Long, rolloverHour: Int): Statistics {
            val today = dayNumber(now, offset, rolloverHour)
            val days = logs.groupingBy { dayNumber(it.atMillis, offset, rolloverHour) }.eachCount()
            val learning = cards.count { it.state is CardState.Learning || it.state is CardState.Relearning }
            val recent = logs.filter { dayNumber(it.atMillis, offset, rolloverHour) > today - WINDOW_DAYS }
            var streak = 0
            var day = if (today in days) today else today - 1
            while (day in days) {
                streak++
                day--
            }
            return Statistics(
                dueToday = learning + cards.count { (it.state as? CardState.Review)?.let { r -> r.dueDay <= today } == true },
                reviewedToday = days[today] ?: 0,
                newCards = cards.count { it.state == CardState.New },
                learning = learning,
                inReview = cards.count { it.state is CardState.Review },
                correctPercent = if (recent.isEmpty()) null else recent.count { it.rating != Rating.AGAIN } * 100 / recent.size,
                streakDays = streak,
            )
        }
    }
}

class StatisticsService(
    private val decks: DeckStore,
    private val reviews: ReviewStore,
    private val settings: SettingsSource,
    private val time: TimeSource,
) {
    /** Statistics for [deckId] and its subdecks, or for every deck when null. */
    suspend fun statistics(deckId: Long?): Statistics {
        val all = decks.decks()
        val ids = if (deckId == null) all.map(Deck::id)
        else all.firstOrNull { it.id == deckId }?.let { DeckPaths.tree(all, it).map(Deck::id) }.orEmpty()
        val now = time.nowMillis()
        // shortcut: reads the whole review log on each open; aggregate in SQL if this gets slow.
        return Statistics.of(reviews.cards(ids), reviews.logsSince(ids, 0), now, time.offsetMillis(now), settings.settingsFor(deckId ?: 0).dayRolloverHour)
    }
}
