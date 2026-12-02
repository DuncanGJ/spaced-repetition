package com.duncanjackson.spacedrepetition.domain

interface DeckStore {
    suspend fun decks(): List<Deck>
    suspend fun addDeck(name: String): Long
    suspend fun updateDecks(decks: List<Deck>)

    /** Removes the decks and, in the same transaction, their notes, cards and review logs. */
    suspend fun deleteDecks(ids: Collection<Long>)
}

interface NoteStore {
    suspend fun notes(deckId: Long): List<Note>
    suspend fun note(id: Long): Note?
    suspend fun cardCount(deckIds: Collection<Long>): Int

    /** Inserts (id 0) or updates the note and reconciles its cards with its note type. Returns the note id. */
    suspend fun saveNote(note: Note): Long
    suspend fun deleteNote(id: Long)
}

interface ReviewStore {
    suspend fun cards(deckIds: Collection<Long>): List<Card>
    suspend fun saveCard(card: Card)
    suspend fun addLog(log: ReviewLog)
    suspend fun logsSince(deckIds: Collection<Long>, sinceMillis: Long): List<ReviewLog>
}
