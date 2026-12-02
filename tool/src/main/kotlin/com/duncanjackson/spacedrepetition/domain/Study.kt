package com.duncanjackson.spacedrepetition.domain

interface TimeSource {
    fun nowMillis(): Long
    fun offsetMillis(atMillis: Long): Long
}

object SystemTime : TimeSource {
    override fun nowMillis() = System.currentTimeMillis()
    override fun offsetMillis(atMillis: Long) = java.util.TimeZone.getDefault().getOffset(atMillis).toLong()
}

sealed interface StudyNext {
    data class Show(val card: Card) : StudyNext

    /** Only learning cards remain, none within the learn-ahead window. */
    data class Wait(val dueAt: Long) : StudyNext
    data object Done : StudyNext
}

data class DeckCounts(val new: Int, val learning: Int, val review: Int) {
    val total get() = new + learning + review
}

object StudyQueue {
    private fun CardState.learningDueAt(): Long? = when (this) {
        is CardState.Learning -> dueAt
        is CardState.Relearning -> dueAt
        else -> null
    }

    /** [logsToday] are the review logs since the start of [today] for the deck tree. */
    fun next(cards: List<Card>, logsToday: List<ReviewLog>, now: Long, today: Int, s: SchedulerSettings): StudyNext {
        val learning = cards.filter { it.state.learningDueAt() != null }.sortedBy { it.state.learningDueAt() }
        learning.firstOrNull { it.state.learningDueAt()!! <= now }?.let { return StudyNext.Show(it) }

        if (logsToday.count { it.kindBefore == CardKind.REVIEW } < s.maxReviewsPerDay) {
            cards.filter { (it.state as? CardState.Review)?.let { r -> r.dueDay <= today } == true }
                .minWithOrNull(compareBy({ (it.state as CardState.Review).dueDay }, { it.id }))
                ?.let { return StudyNext.Show(it) }
        }
        if (logsToday.count { it.kindBefore == CardKind.NEW } < s.newCardsPerDay) {
            cards.filter { it.state == CardState.New }.minByOrNull { it.id }?.let { return StudyNext.Show(it) }
        }
        val ahead = now + s.learnAheadMinutes * 60_000L
        learning.firstOrNull()?.let {
            val due = it.state.learningDueAt()!!
            return if (due <= ahead) StudyNext.Show(it) else StudyNext.Wait(due)
        }
        return StudyNext.Done
    }

    fun counts(cards: List<Card>, logsToday: List<ReviewLog>, today: Int, s: SchedulerSettings): DeckCounts {
        val newLeft = (s.newCardsPerDay - logsToday.count { it.kindBefore == CardKind.NEW }).coerceAtLeast(0)
        val reviewLeft = (s.maxReviewsPerDay - logsToday.count { it.kindBefore == CardKind.REVIEW }).coerceAtLeast(0)
        return DeckCounts(
            new = minOf(newLeft, cards.count { it.state == CardState.New }),
            learning = cards.count { it.state.learningDueAt() != null },
            review = minOf(reviewLeft, cards.count { (it.state as? CardState.Review)?.let { r -> r.dueDay <= today } == true }),
        )
    }
}

/** Studies a deck and all its descendants, using the settings of the deck that was opened. */
class StudyService(
    private val decks: DeckStore,
    private val reviews: ReviewStore,
    private val settings: SettingsSource,
    private val time: TimeSource,
    private val fuzz: (Int, Int) -> Int,
) {
    private class Snapshot(val cards: List<Card>, val logs: List<ReviewLog>, val now: Long, val today: Int, val s: SchedulerSettings)

    private suspend fun snapshot(deckId: Long): Snapshot {
        val all = decks.decks()
        val ids = all.firstOrNull { it.id == deckId }?.let { DeckPaths.tree(all, it).map(Deck::id) } ?: emptyList()
        val s = settings.settingsFor(deckId)
        val now = time.nowMillis()
        val offset = time.offsetMillis(now)
        val today = dayNumber(now, offset, s.dayRolloverHour)
        val logs = reviews.logsSince(ids, dayStartMillis(today, offset, s.dayRolloverHour))
        return Snapshot(reviews.cards(ids), logs, now, today, s)
    }

    suspend fun next(deckId: Long): StudyNext =
        snapshot(deckId).let { StudyQueue.next(it.cards, it.logs, it.now, it.today, it.s) }

    suspend fun counts(deckId: Long): DeckCounts =
        snapshot(deckId).let { StudyQueue.counts(it.cards, it.logs, it.today, it.s) }

    suspend fun answer(deckId: Long, card: Card, rating: Rating) {
        val s = settings.settingsFor(deckId)
        val now = time.nowMillis()
        val today = dayNumber(now, time.offsetMillis(now), s.dayRolloverHour)
        reviews.saveCard(card.copy(state = Scheduler.answer(card.state, rating, now, today, s, fuzz)))
        reviews.addLog(ReviewLog(0, card.id, now, rating, card.state.kind))
    }

    fun preview(deckId: Long, card: Card): Map<Rating, Long> {
        val s = settings.settingsFor(deckId)
        val now = time.nowMillis()
        return Scheduler.preview(card.state, now, dayNumber(now, time.offsetMillis(now), s.dayRolloverHour), s)
    }
}

/** Label for a button: "<1m", "10m", "3h", "25d". */
fun formatInterval(millis: Long): String = when {
    millis < 60_000L -> "<1m"
    millis < 3_600_000L -> "${(millis + 30_000L) / 60_000L}m"
    millis < 86_400_000L -> "${millis / 3_600_000L}h"
    else -> "${millis / 86_400_000L}d"
}
