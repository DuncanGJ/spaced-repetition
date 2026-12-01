package com.duncanjackson.spacedrepetition.domain

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class StudyTest {
    private val min = 60_000L
    private val now = 10 * 86_400_000L + 12 * 3_600_000L
    private val today = dayNumber(now, 0, 4)
    private val s = SchedulerSettings()

    private fun card(id: Long, state: CardState) = Card(id, id, 0, state)
    private fun due(id: Long, minutes: Long) = card(id, CardState.Learning(0, now + minutes * min))
    private fun review(id: Long, dueDay: Int) = card(id, CardState.Review(5, 2500, dueDay))
    private fun log(kind: CardKind, id: Long = 0) = ReviewLog(id, 1, now, Rating.GOOD, kind)
    private fun next(cards: List<Card>, logs: List<ReviewLog> = emptyList(), settings: SchedulerSettings = s) =
        StudyQueue.next(cards, logs, now, today, settings)

    @Test fun learningDueNowBeatsReviewsAndNew() {
        val cards = listOf(card(1, CardState.New), review(2, today), due(3, -1))
        assertEquals(StudyNext.Show(cards[2]), next(cards))
    }

    @Test fun reviewsBeforeNewOldestDueFirst() {
        val cards = listOf(card(1, CardState.New), review(2, today), review(3, today - 3), review(4, today + 1))
        assertEquals(StudyNext.Show(cards[2]), next(cards))
        assertEquals(StudyNext.Show(cards[1]), next(cards - cards[2]))
        assertEquals(StudyNext.Show(cards[0]), next(listOf(cards[0], cards[3])))
    }

    @Test fun newCardsComeOldestFirst() {
        val cards = listOf(card(7, CardState.New), card(5, CardState.New))
        assertEquals(StudyNext.Show(cards[1]), next(cards))
    }

    @Test fun reviewLimitHidesReviewsButNotNew() {
        val cards = listOf(review(1, today), card(2, CardState.New))
        val limited = s.copy(maxReviewsPerDay = 1)
        assertEquals(StudyNext.Show(cards[1]), next(cards, listOf(log(CardKind.REVIEW)), limited))
    }

    @Test fun newLimitHidesNewCards() {
        val cards = listOf(card(1, CardState.New))
        val limited = s.copy(newCardsPerDay = 2)
        assertEquals(StudyNext.Show(cards[0]), next(cards, listOf(log(CardKind.NEW)), limited))
        assertEquals(StudyNext.Done, next(cards, listOf(log(CardKind.NEW), log(CardKind.NEW)), limited))
        assertEquals(StudyNext.Show(cards[0]), next(cards, listOf(log(CardKind.LEARNING), log(CardKind.REVIEW)), limited))
    }

    @Test fun learnAheadOnlyWhenNothingElse() {
        val soon = due(1, 15)
        val later = due(2, 25)
        assertEquals(StudyNext.Show(soon), next(listOf(soon, later)))
        assertEquals(StudyNext.Wait(now + 25 * min), next(listOf(later)))
        assertEquals(StudyNext.Show(card(3, CardState.New)), next(listOf(later, card(3, CardState.New))))
        assertEquals(StudyNext.Done, next(emptyList()))
    }

    @Test fun countsRespectLimits() {
        val cards = listOf(card(1, CardState.New), card(2, CardState.New), card(3, CardState.New),
            due(4, 5), review(5, today), review(6, today - 1), review(7, today + 2))
        assertEquals(DeckCounts(3, 1, 2), StudyQueue.counts(cards, emptyList(), today, s))
        val limited = s.copy(newCardsPerDay = 2, maxReviewsPerDay = 1)
        assertEquals(DeckCounts(1, 1, 1), StudyQueue.counts(cards, listOf(log(CardKind.NEW)), today, limited))
        assertEquals(DeckCounts(0, 1, 0), StudyQueue.counts(cards, List(2) { log(CardKind.NEW) } + log(CardKind.REVIEW), today, limited))
    }

    private class FixedTime(var now: Long) : TimeSource {
        override fun nowMillis() = now
        override fun offsetMillis(atMillis: Long) = 0L
    }

    private val repo = InMemoryRepository()

    private fun service(time: FixedTime = FixedTime(now), settings: SettingsSource = DefaultSettings) =
        StudyService(repo, repo, settings, time) { lo, hi -> (lo + hi) / 2 }

    @Test fun serviceStudiesWholeDeckTreeAndLogsAnswers() = runBlocking {
        val parent = repo.addDeck("A")
        val child = repo.addDeck("A::B")
        repo.addDeck("Other").also { repo.saveNote(Note(0, it, Basic.id, listOf("x", "y"))) }
        repo.saveNote(Note(0, child, Basic.id, listOf("q", "a")))
        val svc = service(settings = SettingsSource { SchedulerSettings(learnAheadMinutes = 5) })

        assertEquals(DeckCounts(1, 0, 0), svc.counts(parent))
        val shown = (svc.next(parent) as StudyNext.Show).card
        svc.answer(parent, shown, Rating.GOOD)

        assertEquals(DeckCounts(0, 1, 0), svc.counts(parent))
        assertEquals(listOf(Rating.GOOD to CardKind.NEW), repo.allLogs().map { it.rating to it.kindBefore })
        assertEquals(StudyNext.Wait(now + 10 * min), svc.next(parent))
        assertEquals(DeckCounts(1, 0, 0), svc.counts(repo.decks().first { it.name == "Other" }.id))
    }

    @Test fun serviceNewLimitCountsOnlyTodaysLogs() = runBlocking {
        val deck = repo.addDeck("D")
        repeat(3) { repo.saveNote(Note(0, deck, Basic.id, listOf("f$it", "b"))) }
        val time = FixedTime(now)
        val svc = service(time, SettingsSource { SchedulerSettings(newCardsPerDay = 1) })
        svc.answer(deck, (svc.next(deck) as StudyNext.Show).card, Rating.EASY)
        assertEquals(StudyNext.Done, svc.next(deck))

        time.now += 86_400_000L
        assertEquals(DeckCounts(1, 0, 0), svc.counts(deck))
    }

    @Test fun formatsIntervals() {
        assertEquals(listOf("<1m", "1m", "10m", "5h", "1d", "25d"),
            listOf(30_000L, min, 10 * min, 300 * min, 86_400_000L, 25 * 86_400_000L).map(::formatInterval))
    }
}
