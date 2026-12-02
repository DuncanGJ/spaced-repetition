package com.duncanjackson.spacedrepetition.storage

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import com.duncanjackson.spacedrepetition.domain.CardKind
import com.duncanjackson.spacedrepetition.domain.CardState
import com.duncanjackson.spacedrepetition.domain.CardSync
import com.duncanjackson.spacedrepetition.domain.DeckPaths
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

@Dao
abstract class SpacedRepetitionDao {

    @Query("SELECT * FROM decks")
    abstract suspend fun decks(): List<DeckEntity>

    @Insert
    abstract suspend fun insertDeck(deck: DeckEntity): Long

    @Update
    abstract suspend fun updateDecks(decks: List<DeckEntity>)

    @Query("SELECT * FROM notes WHERE deckId = :deckId ORDER BY id")
    abstract suspend fun notes(deckId: Long): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE id = :id")
    abstract suspend fun note(id: Long): NoteEntity?

    @Query("SELECT COUNT(*) FROM cards c JOIN notes n ON n.id = c.noteId WHERE n.deckId IN (:deckIds)")
    abstract suspend fun cardCount(deckIds: Collection<Long>): Int

    @Query("SELECT c.* FROM cards c JOIN notes n ON n.id = c.noteId WHERE n.deckId IN (:deckIds) ORDER BY c.id")
    abstract suspend fun cards(deckIds: Collection<Long>): List<CardEntity>

    @Update
    abstract suspend fun updateCard(card: CardEntity)

    @Insert
    abstract suspend fun insertLog(log: ReviewLogEntity)

    @Query(
        "SELECT l.* FROM review_log l JOIN cards c ON c.id = l.cardId JOIN notes n ON n.id = c.noteId " +
            "WHERE n.deckId IN (:deckIds) AND l.atMillis >= :sinceMillis",
    )
    abstract suspend fun logsSince(deckIds: Collection<Long>, sinceMillis: Long): List<ReviewLogEntity>

    @Insert
    abstract suspend fun insertNote(note: NoteEntity): Long

    @Update
    abstract suspend fun updateNote(note: NoteEntity)

    @Insert
    abstract suspend fun insertCard(card: CardEntity): Long

    @Query("SELECT * FROM cards WHERE noteId = :noteId")
    abstract suspend fun cardsOfNote(noteId: Long): List<CardEntity>

    @Query("DELETE FROM review_log WHERE cardId IN (:cardIds)")
    abstract suspend fun deleteLogsOfCards(cardIds: Collection<Long>)

    @Query("DELETE FROM cards WHERE id IN (:cardIds)")
    abstract suspend fun deleteCards(cardIds: Collection<Long>)

    @Query("DELETE FROM notes WHERE id = :noteId")
    abstract suspend fun deleteNoteRow(noteId: Long)

    @Query("DELETE FROM review_log WHERE cardId IN (SELECT c.id FROM cards c JOIN notes n ON n.id = c.noteId WHERE n.deckId IN (:deckIds))")
    abstract suspend fun deleteLogsOfDecks(deckIds: Collection<Long>)

    @Query("DELETE FROM cards WHERE noteId IN (SELECT id FROM notes WHERE deckId IN (:deckIds))")
    abstract suspend fun deleteCardsOfDecks(deckIds: Collection<Long>)

    @Query("DELETE FROM notes WHERE deckId IN (:deckIds)")
    abstract suspend fun deleteNotesOfDecks(deckIds: Collection<Long>)

    @Query("DELETE FROM decks WHERE id IN (:deckIds)")
    abstract suspend fun deleteDeckRows(deckIds: Collection<Long>)

    @Transaction
    open suspend fun deleteDecks(deckIds: Collection<Long>) {
        deleteLogsOfDecks(deckIds)
        deleteCardsOfDecks(deckIds)
        deleteNotesOfDecks(deckIds)
        deleteDeckRows(deckIds)
    }

    @Transaction
    open suspend fun deleteNote(noteId: Long) {
        val ids = cardsOfNote(noteId).map { it.id }
        deleteLogsOfCards(ids)
        deleteCards(ids)
        deleteNoteRow(noteId)
    }

    /** Saves the note and reconciles its cards with [wantedOrds]: kept ords keep their state. */
    @Transaction
    open suspend fun saveNote(note: NoteEntity, wantedOrds: List<Int>): Long {
        val id = if (note.id == 0L) insertNote(note) else note.id.also { updateNote(note) }
        val existing = cardsOfNote(id)
        val plan = CardSync.plan(existing.map { it.ord }, wantedOrds)
        val gone = existing.filter { it.ord in plan.remove }.map { it.id }
        deleteLogsOfCards(gone)
        deleteCards(gone)
        plan.add.forEach {
            insertCard(CardEntity(noteId = id, ord = it, kind = CardKind.NEW.ordinal, step = 0, dueAt = 0, intervalDays = 0, ease = 0, dueDay = 0))
        }
        return id
    }
    @Query("SELECT guid FROM notes WHERE guid IS NOT NULL")
    abstract suspend fun guids(): List<String>

    /** Saves [rows] with their cards, creating missing decks and their ancestors. All or nothing. */
    @Transaction
    open suspend fun importNotes(rows: List<ImportRow>, onProgress: (Int) -> Unit) {
        val deckIds = decks().associateTo(HashMap()) { it.name to it.id }
        rows.forEachIndexed { index, row ->
            currentCoroutineContext().ensureActive()
            var deckId = 0L
            for (path in DeckPaths.withAncestors(row.deckPath)) {
                deckId = deckIds[path] ?: insertDeck(DeckEntity(name = path)).also { deckIds[path] = it }
            }
            val noteId = insertNote(NoteEntity(deckId = deckId, typeId = row.typeId, fields = row.fields, guid = row.guid))
            row.ords.forEach {
                insertCard(CardEntity(noteId = noteId, ord = it, kind = CardKind.NEW.ordinal, step = 0, dueAt = 0, intervalDays = 0, ease = 0, dueDay = 0))
            }
            if (index % 50 == 0) onProgress(index)
        }
    }
}

class ImportRow(val deckPath: String, val typeId: String, val fields: String, val guid: String, val ords: List<Int>)

@Database(
    entities = [DeckEntity::class, NoteEntity::class, CardEntity::class, ReviewLogEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class SpacedRepetitionDatabase : RoomDatabase() {
    abstract fun dao(): SpacedRepetitionDao
}
