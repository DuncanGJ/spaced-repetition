package com.duncanjackson.spacedrepetition.domain

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Anki's legacy SM-2 scheduler (v3 behaviour). Pure: time, day and randomness come in as arguments. */
object Scheduler {
    private const val MINUTE = 60_000L
    private const val DAY = 24 * 60 * MINUTE
    private const val EASE_FLOOR = 1300

    fun answer(
        state: CardState,
        rating: Rating,
        now: Long,
        today: Int,
        settings: SchedulerSettings,
        fuzz: (minDays: Int, maxDays: Int) -> Int,
    ): CardState = next(state, rating, now, today, settings, fuzz)

    /** Time from [now] until the card is next due for each rating, in millis, without fuzz. */
    fun preview(state: CardState, now: Long, today: Int, settings: SchedulerSettings): Map<Rating, Long> =
        Rating.entries.associateWith { rating ->
            when (val s = next(state, rating, now, today, settings, null)) {
                CardState.New -> 0L
                is CardState.Learning -> s.dueAt - now
                is CardState.Relearning -> s.dueAt - now
                is CardState.Review -> (s.dueDay - today) * DAY
            }
        }

    fun fuzzRange(interval: Int, maxInterval: Int): IntRange {
        val i = interval.toDouble()
        val delta = 1.0 + 0.15 * (min(i, 7.0) - 2.5) + 0.10 * max(0.0, min(i, 20.0) - 7.0) + 0.05 * max(0.0, i - 20.0)
        val low = max(2, (i - delta).roundToInt())
        val high = min(maxInterval, (i + delta).roundToInt())
        return low..max(low, high)
    }

    private fun next(
        state: CardState,
        rating: Rating,
        now: Long,
        today: Int,
        s: SchedulerSettings,
        fuzz: ((Int, Int) -> Int)?,
    ): CardState = when (state) {
        CardState.New -> learn(s.learningStepsMinutes, 0, rating, now, { step, due -> CardState.Learning(step, due) }) {
            graduate(if (it == Rating.EASY) s.easyIntervalDays else s.graduatingIntervalDays, s.startingEase, today, s)
        }
        is CardState.Learning -> learn(s.learningStepsMinutes, state.step, rating, now, { step, due -> CardState.Learning(step, due) }) {
            graduate(if (it == Rating.EASY) s.easyIntervalDays else s.graduatingIntervalDays, s.startingEase, today, s)
        }
        is CardState.Relearning -> learn(
            s.relearningStepsMinutes, state.step, rating, now,
            { step, due -> CardState.Relearning(step, due, state.intervalDays, state.ease) },
        ) {
            graduate(state.intervalDays + if (it == Rating.EASY) 1 else 0, state.ease, today, s)
        }
        is CardState.Review -> review(state, rating, now, today, s, fuzz)
    }

    private fun graduate(interval: Int, ease: Int, today: Int, s: SchedulerSettings): CardState.Review {
        val days = interval.coerceIn(1, s.maximumIntervalDays)
        return CardState.Review(days, ease, today + days)
    }

    private fun learn(
        steps: List<Int>,
        step: Int,
        rating: Rating,
        now: Long,
        stay: (step: Int, dueAt: Long) -> CardState,
        graduate: (Rating) -> CardState,
    ): CardState {
        if (steps.isEmpty()) return graduate(rating)
        val current = step.coerceIn(0, steps.lastIndex)
        return when (rating) {
            Rating.AGAIN -> stay(0, now + steps[0] * MINUTE)
            Rating.HARD -> stay(current, now + hardDelay(steps, current))
            Rating.GOOD ->
                if (current + 1 < steps.size) stay(current + 1, now + steps[current + 1] * MINUTE) else graduate(rating)
            Rating.EASY -> graduate(rating)
        }
    }

    private fun hardDelay(steps: List<Int>, step: Int): Long = when {
        step == 0 && steps.size >= 2 -> (steps[0] + steps[1]) * MINUTE / 2
        step == 0 -> min(steps[0] * MINUTE * 3 / 2, steps[0] * MINUTE + DAY)
        else -> steps[step] * MINUTE
    }

    private fun review(
        c: CardState.Review,
        rating: Rating,
        now: Long,
        today: Int,
        s: SchedulerSettings,
        fuzz: ((Int, Int) -> Int)?,
    ): CardState {
        val ivl = c.intervalDays
        val delay = max(0, today - c.dueDay)
        val e = c.ease / 1000.0
        val cap = { days: Int -> days.coerceIn(1, s.maximumIntervalDays) }
        if (rating == Rating.AGAIN) {
            val ease = max(EASE_FLOOR, c.ease - 200)
            val lapse = cap(max(s.minimumLapseIntervalDays, (ivl * s.lapseNewIntervalMultiplier).roundToInt()))
            val first = s.relearningStepsMinutes.firstOrNull() ?: return CardState.Review(lapse, ease, today + lapse)
            return CardState.Relearning(0, now + first * MINUTE, lapse, ease)
        }
        val hard = cap(max((ivl * s.hardIntervalFactor * s.intervalModifier).roundToInt(), ivl + 1))
        val good = cap(max(((ivl + delay / 2.0) * e * s.intervalModifier).roundToInt(), hard + 1))
        val easy = cap(max(((ivl + delay) * e * s.easyBonus * s.intervalModifier).roundToInt(), good + 1))
        val (interval, ease) = when (rating) {
            Rating.HARD -> hard to max(EASE_FLOOR, c.ease - 150)
            Rating.GOOD -> good to c.ease
            else -> easy to c.ease + 150
        }
        val fuzzed = if (fuzz != null && interval >= 3) {
            val range = fuzzRange(interval, s.maximumIntervalDays)
            fuzz(range.first, range.last).coerceIn(range)
        } else {
            interval
        }
        return CardState.Review(fuzzed, ease, today + fuzzed)
    }
}

/** Day number from local time, with the day starting at [rolloverHour] instead of midnight. */
fun dayNumber(nowMillis: Long, offsetMillis: Long, rolloverHour: Int): Int =
    Math.floorDiv(nowMillis + offsetMillis - rolloverHour * 3_600_000L, 86_400_000L).toInt()

/** UTC millis at which [day] begins; inverse of [dayNumber]. */
fun dayStartMillis(day: Int, offsetMillis: Long, rolloverHour: Int): Long =
    day * 86_400_000L + rolloverHour * 3_600_000L - offsetMillis
