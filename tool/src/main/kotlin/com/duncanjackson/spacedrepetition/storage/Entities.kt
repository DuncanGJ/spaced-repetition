package com.duncanjackson.spacedrepetition.storage

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.duncanjackson.spacedrepetition.domain.Card
import com.duncanjackson.spacedrepetition.domain.CardKind
import com.duncanjackson.spacedrepetition.domain.CardState
import com.duncanjackson.spacedrepetition.domain.Deck
import com.duncanjackson.spacedrepetition.domain.FIELD_SEPARATOR
import com.duncanjackson.spacedrepetition.domain.Note
import com.duncanjackson.spacedrepetition.domain.Rating
import com.duncanjackson.spacedrepetition.domain.ReviewLog

@Entity(tableName = "decks", indices = [Index(value = ["name"], unique = true)])
data class DeckEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String)

@Entity(tableName = "notes", indices = [Index("deckId")])
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deckId: Long,
    val typeId: String,
    val fields: String,
    val guid: String?,
)

/** Scheduling state as columns: [kind] is a [CardKind] ordinal, unused columns are 0. */
@Entity(tableName = "cards", indices = [Index("noteId")])
data class CardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val noteId: Long,
    val ord: Int,
    val kind: Int,
    val step: Int,
    val dueAt: Long,
    val intervalDays: Int,
    val ease: Int,
    val dueDay: Int,
)

@Entity(tableName = "review_log", indices = [Index("cardId")])
data class ReviewLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardId: Long,
    val atMillis: Long,
    val rating: Int,
    val kindBefore: Int,
)

fun DeckEntity.toDomain() = Deck(id, name)
fun Deck.toEntity() = DeckEntity(id, name)

fun NoteEntity.toDomain() = Note(id, deckId, typeId, fields.split(FIELD_SEPARATOR), guid)
fun Note.toEntity() = NoteEntity(id, deckId, typeId, fields.joinToString(FIELD_SEPARATOR.toString()), guid)

fun CardEntity.toDomain() = Card(
    id, noteId, ord,
    when (CardKind.entries[kind]) {
        CardKind.NEW -> CardState.New
        CardKind.LEARNING -> CardState.Learning(step, dueAt)
        CardKind.REVIEW -> CardState.Review(intervalDays, ease, dueDay)
        CardKind.RELEARNING -> CardState.Relearning(step, dueAt, intervalDays, ease)
    },
)

fun Card.toEntity(): CardEntity {
    val base = CardEntity(id, noteId, ord, state.kind.ordinal, 0, 0, 0, 0, 0)
    return when (val s = state) {
        CardState.New -> base
        is CardState.Learning -> base.copy(step = s.step, dueAt = s.dueAt)
        is CardState.Review -> base.copy(intervalDays = s.intervalDays, ease = s.ease, dueDay = s.dueDay)
        is CardState.Relearning -> base.copy(step = s.step, dueAt = s.dueAt, intervalDays = s.intervalDays, ease = s.ease)
    }
}

fun ReviewLogEntity.toDomain() = ReviewLog(id, cardId, atMillis, Rating.entries[rating], CardKind.entries[kindBefore])
fun ReviewLog.toEntity() = ReviewLogEntity(id, cardId, atMillis, rating.ordinal, kindBefore.ordinal)
