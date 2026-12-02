package com.duncanjackson.spacedrepetition.domain

enum class Rating { AGAIN, HARD, GOOD, EASY }

enum class CardKind { NEW, LEARNING, REVIEW, RELEARNING }

sealed interface CardState {
    val kind: CardKind

    data object New : CardState {
        override val kind get() = CardKind.NEW
    }

    data class Learning(val step: Int, val dueAt: Long) : CardState {
        override val kind get() = CardKind.LEARNING
    }

    /** [ease] is permille: 2500 is 250%. */
    data class Review(val intervalDays: Int, val ease: Int, val dueDay: Int) : CardState {
        override val kind get() = CardKind.REVIEW
    }

    /** [intervalDays] is the interval the card returns to when it graduates. */
    data class Relearning(val step: Int, val dueAt: Long, val intervalDays: Int, val ease: Int) : CardState {
        override val kind get() = CardKind.RELEARNING
    }
}

data class Card(val id: Long, val noteId: Long, val ord: Int, val state: CardState)

data class ReviewLog(val id: Long, val cardId: Long, val atMillis: Long, val rating: Rating, val kindBefore: CardKind)
