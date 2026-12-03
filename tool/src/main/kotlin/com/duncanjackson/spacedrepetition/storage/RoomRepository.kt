package com.duncanjackson.spacedrepetition.storage

import com.duncanjackson.spacedrepetition.domain.Card
import com.duncanjackson.spacedrepetition.domain.DeckStore
import com.duncanjackson.spacedrepetition.domain.Deck
import com.duncanjackson.spacedrepetition.domain.Note
import com.duncanjackson.spacedrepetition.domain.NoteStore
import com.duncanjackson.spacedrepetition.domain.NoteTypeRegistry
import com.duncanjackson.spacedrepetition.domain.ReviewLog
import com.duncanjackson.spacedrepetition.domain.ReviewStore
import com.duncanjackson.spacedrepetition.domain.FIELD_SEPARATOR
import com.duncanjackson.spacedrepetition.domain.importing.ImportStore
import com.duncanjackson.spacedrepetition.domain.importing.PlannedNote

class RoomRepository(
    private val dao: SpacedRepetitionDao,
    private val types: NoteTypeRegistry,
) : DeckStore, NoteStore, ReviewStore, ImportStore {

    override suspend fun decks() = dao.decks().map { it.toDomain() }
    override suspend fun addDeck(name: String) = dao.insertDeck(DeckEntity(name = name))
    override suspend fun updateDecks(decks: List<Deck>) = dao.updateDecks(decks.map { it.toEntity() })
    override suspend fun deleteDecks(ids: Collection<Long>) = dao.deleteDecks(ids)

    override suspend fun notes(deckId: Long) = dao.notes(deckId).map { it.toDomain() }
    override suspend fun note(id: Long) = dao.note(id)?.toDomain()
    override suspend fun cardCount(deckIds: Collection<Long>) = dao.cardCount(deckIds)
    override suspend fun deleteNote(id: Long) = dao.deleteNote(id)

    override suspend fun saveNote(note: Note): Long =
        dao.saveNote(note.toEntity(), types.get(note.typeId).cards(note.fields).map { it.ord })

    override suspend fun cards(deckIds: Collection<Long>) = dao.cards(deckIds).map { it.toDomain() }
    override suspend fun saveCard(card: Card) = dao.updateCard(card.toEntity())
    override suspend fun addLog(log: ReviewLog) = dao.insertLog(log.toEntity())
    override suspend fun logsSince(deckIds: Collection<Long>, sinceMillis: Long) =
        dao.logsSince(deckIds, sinceMillis).map { it.toDomain() }

    override suspend fun guids() = dao.guids().toHashSet()

    override suspend fun importNotes(notes: List<PlannedNote>, onProgress: (Int) -> Unit) = dao.importNotes(
        notes.map { n ->
            ImportRow(n.deckPath, n.typeId, n.fields.joinToString(FIELD_SEPARATOR.toString()), n.guid, types.get(n.typeId).cards(n.fields).map { it.ord })
        },
        onProgress,
    )
}
