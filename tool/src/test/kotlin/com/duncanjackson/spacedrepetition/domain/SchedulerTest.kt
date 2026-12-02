package com.duncanjackson.spacedrepetition.domain

import kotlin.test.Test
import kotlin.test.assertEquals

class SchedulerTest {
    private val s = SchedulerSettings()
    private val now = 1_000_000L
    private val today = 100
    private val min = 60_000L
    private val day = 86_400_000L
    private val identity: (Int, Int) -> Int = { lo, hi -> (lo + hi) / 2 }
    private val noFuzzExpected: (Int, Int) -> Int = { _, _ -> error("fuzz must not run") }

    private fun answer(state: CardState, rating: Rating, at: Int = today, settings: SchedulerSettings = s,
                       fuzz: (Int, Int) -> Int = identity) =
        Scheduler.answer(state, rating, now, at, settings, fuzz)

    private fun review(ivl: Int, ease: Int = 2500, due: Int = today) = CardState.Review(ivl, ease, due)

    @Test fun newAgainStaysOnFirstStep() =
        assertEquals(CardState.Learning(0, now + min), answer(CardState.New, Rating.AGAIN))

    @Test fun newHardWaitsAverageOfFirstTwoSteps() =
        assertEquals(CardState.Learning(0, now + 330_000), answer(CardState.New, Rating.HARD))

    @Test fun newGoodMovesToSecondStep() =
        assertEquals(CardState.Learning(1, now + 10 * min), answer(CardState.New, Rating.GOOD))

    @Test fun goodGoodGraduatesAtOneDay() {
        val second = answer(CardState.New, Rating.GOOD)
        assertEquals(CardState.Review(1, 2500, today + 1), answer(second, Rating.GOOD))
    }

    @Test fun newEasyGraduatesAtFourDays() =
        assertEquals(CardState.Review(4, 2500, today + 4), answer(CardState.New, Rating.EASY))

    @Test fun hardOnLaterStepRepeatsThatStep() =
        assertEquals(CardState.Learning(1, now + 10 * min), answer(CardState.Learning(1, 0), Rating.HARD))

    @Test fun againOnLaterStepRestarts() =
        assertEquals(CardState.Learning(0, now + min), answer(CardState.Learning(1, 0), Rating.AGAIN))

    @Test fun singleStepHardIsOneAndHalfTimesCappedAtStepPlusDay() {
        val one = s.copy(learningStepsMinutes = listOf(10))
        assertEquals(CardState.Learning(0, now + 15 * min), answer(CardState.New, Rating.HARD, settings = one))
        val long = s.copy(learningStepsMinutes = listOf(14 * 24 * 60))
        assertEquals(CardState.Learning(0, now + 15 * 24 * 60 * min), answer(CardState.New, Rating.HARD, settings = long))
    }

    @Test fun reviewOnTimeIntervals() {
        assertEquals(review(12, 2350, today + 12), answer(review(10), Rating.HARD))
        assertEquals(review(25, 2500, today + 25), answer(review(10), Rating.GOOD))
        assertEquals(review(33, 2650, today + 33), answer(review(10), Rating.EASY))
    }

    @Test fun reviewAgainLapsesIntoRelearning() =
        assertEquals(CardState.Relearning(0, now + 10 * min, 1, 2300), answer(review(10), Rating.AGAIN))

    @Test fun lapseWithoutRelearningStepsGoesStraightToReview() {
        val none = s.copy(relearningStepsMinutes = emptyList())
        assertEquals(review(1, 2300, today + 1), answer(review(10), Rating.AGAIN, settings = none))
    }

    @Test fun overdueEarnsBonus() {
        val late = review(10, 2500, today - 4)
        assertEquals(review(12, 2350, today + 12), answer(late, Rating.HARD))
        assertEquals(review(30, 2500, today + 30), answer(late, Rating.GOOD))
        assertEquals(review(46, 2650, today + 46), answer(late, Rating.EASY))
    }

    @Test fun earlyAnswerGetsNoNegativeDelay() =
        assertEquals(review(25, 2500, today + 25), answer(review(10, 2500, today + 5), Rating.GOOD))

    @Test fun easeNeverDropsBelowFloor() {
        assertEquals(1300, (answer(review(10, 1350), Rating.AGAIN) as CardState.Relearning).ease)
        assertEquals(1300, (answer(review(10, 1300), Rating.HARD) as CardState.Review).ease)
        assertEquals(1300, (answer(review(10, 1400), Rating.HARD) as CardState.Review).ease)
    }

    @Test fun intervalsStayStrictlyOrderedAtOneDay() {
        val low = review(1, 1300)
        val hard = (answer(low, Rating.HARD) as CardState.Review).intervalDays
        val good = (answer(low, Rating.GOOD) as CardState.Review).intervalDays
        val easy = (answer(low, Rating.EASY) as CardState.Review).intervalDays
        assertEquals(listOf(2, 3, 4), listOf(hard, good, easy))
    }

    @Test fun intervalIsCappedAtMaximum() {
        val capped = s.copy(maximumIntervalDays = 30)
        assertEquals(30, (answer(review(28), Rating.EASY, settings = capped, fuzz = { _, hi -> hi }) as CardState.Review).intervalDays)
    }

    @Test fun relearningGraduatesToStoredInterval() {
        val relearning = CardState.Relearning(0, 0, 3, 2300)
        assertEquals(review(3, 2300, today + 3), answer(relearning, Rating.GOOD))
        assertEquals(review(4, 2300, today + 4), answer(relearning, Rating.EASY))
        assertEquals(CardState.Relearning(0, now + 15 * min, 3, 2300), answer(relearning, Rating.HARD))
        assertEquals(CardState.Relearning(0, now + 10 * min, 3, 2300), answer(relearning, Rating.AGAIN))
    }

    @Test fun fuzzRanges() {
        assertEquals(8..12, Scheduler.fuzzRange(10, 36500))
        assertEquals(27..33, Scheduler.fuzzRange(30, 36500))
        assertEquals(2..4, Scheduler.fuzzRange(3, 36500))
        assertEquals(27..30, Scheduler.fuzzRange(30, 30))
    }

    @Test fun fuzzPicksInsideRange() {
        var seen: Pair<Int, Int>? = null
        val pickHigh = { lo: Int, hi: Int -> seen = lo to hi; hi }
        assertEquals(review(33, 2500, today + 33), answer(review(12), Rating.GOOD, fuzz = pickHigh))
        assertEquals(27 to 33, seen)
        assertEquals(review(27, 2500, today + 27), answer(review(12), Rating.GOOD, fuzz = { lo, _ -> lo }))
    }

    @Test fun learningStepsAreNeverFuzzed() {
        answer(CardState.New, Rating.GOOD, fuzz = noFuzzExpected)
        answer(review(1), Rating.HARD, fuzz = noFuzzExpected)
    }

    @Test fun previewMatchesAnswersWithoutFuzz() {
        val p = Scheduler.preview(CardState.New, now, today, s)
        assertEquals(mapOf(Rating.AGAIN to min, Rating.HARD to 330_000L, Rating.GOOD to 10 * min, Rating.EASY to 4 * day), p)
        val r = Scheduler.preview(review(10), now, today, s)
        assertEquals(10 * min, r[Rating.AGAIN])
        assertEquals(listOf(12 * day, 25 * day, 33 * day), listOf(r[Rating.HARD], r[Rating.GOOD], r[Rating.EASY]))
    }

    @Test fun dayRollsOverAtFourLocal() {
        assertEquals(-1, dayNumber(3 * 3_600_000L + 59 * min, 0, 4))
        assertEquals(0, dayNumber(4 * 3_600_000L, 0, 4))
        // UTC+2: 01:59 local is still the previous day, 02:00 UTC is 04:00 local
        val offset = 2 * 3_600_000L
        assertEquals(-1, dayNumber(1 * 3_600_000L + 59 * min, offset, 4))
        assertEquals(0, dayNumber(2 * 3_600_000L, offset, 4))
        assertEquals(2 * 3_600_000L, dayStartMillis(0, offset, 4))
    }
}
