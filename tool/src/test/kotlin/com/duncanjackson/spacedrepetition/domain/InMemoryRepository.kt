package com.duncanjackson.spacedrepetition.domain

import com.duncanjackson.spacedrepetition.domain.importing.ImportStore
import com.duncanjackson.spacedrepetition.domain.importing.PlannedNote

class InMemoryRepository(private val types: NoteTypeRegistry = DefaultNoteTypes) : DeckStore, NoteStore, ReviewStore, ImportStore {
    private var nextId = 1L
    private val deckRows = mutableMapOf<Long, Deck>()
    private val noteRows = mutableMapOf<Long, Note>()
    private val cardRows = mutableMapOf<Long, Card>()
    private val logRows = mutableListOf<ReviewLog>()

    override suspend fun decks() = deckRows.values.toList()

    override suspend fun addDeck(name: String): Long {
        require(deckRows.values.none { it.name == name }) { "duplicate deck $name" }
        return nextId++.also { deckRows[it] = Deck(it, name) }
    }

    override suspend fun updateDecks(decks: List<Deck>) = decks.forEach { deckRows[it.id] = it }

    override suspend fun deleteDecks(ids: Collection<Long>) {
        val noteIds = noteRows.values.filter { it.deckId in ids }.map { it.id }
        noteIds.forEach { deleteNote(it) }
        ids.forEach { deckRows.remove(it) }
    }

    override suspend fun notes(deckId: Long) = noteRows.values.filter { it.deckId == deckId }.sortedBy { it.id }
    override suspend fun note(id: Long) = noteRows[id]
    override suspend fun cardCount(deckIds: Collection<Long>) = cards(deckIds).size

    override suspend fun saveNote(note: Note): Long {
        val id = if (note.id == 0L) nextId++ else note.id
        noteRows[id] = note.copy(id = id)
        val wanted = types.get(note.typeId).cards(note.fields).map { it.ord }
        val mine = cardRows.values.filter { it.noteId == id }
        val plan = CardSync.plan(mine.map { it.ord }, wanted)
        mine.filter { it.ord in plan.remove }.forEach { removeCard(it.id) }
        plan.add.forEach { ord -> nextId++.also { cardRows[it] = Card(it, id, ord, CardState.New) } }
        return id
    }

    override suspend fun deleteNote(id: Long) {
        cardRows.values.filter { it.noteId == id }.forEach { removeCard(it.id) }
        noteRows.remove(id)
    }

    private fun removeCard(id: Long) {
        cardRows.remove(id)
        logRows.removeAll { it.cardId == id }
    }

    override suspend fun cards(deckIds: Collection<Long>): List<Card> {
        val noteIds = noteRows.values.filter { it.deckId in deckIds }.map { it.id }.toSet()
        return cardRows.values.filter { it.noteId in noteIds }.sortedBy { it.id }
    }

    override suspend fun saveCard(card: Card) {
        cardRows[card.id] = card
    }

    override suspend fun addLog(log: ReviewLog) {
        logRows += log.copy(id = nextId++)
    }

    override suspend fun logsSince(deckIds: Collection<Long>, sinceMillis: Long): List<ReviewLog> {
        val ids = cards(deckIds).map { it.id }.toSet()
        return logRows.filter { it.cardId in ids && it.atMillis >= sinceMillis }
    }

    override suspend fun guids() = noteRows.values.mapNotNull { it.guid }.toSet()

    override suspend fun importNotes(notes: List<PlannedNote>, onProgress: (Int) -> Unit) {
        notes.forEachIndexed { index, n ->
            var deckId = 0L
            for (path in DeckPaths.withAncestors(n.deckPath)) {
                deckId = deckRows.values.firstOrNull { it.name == path }?.id ?: addDeck(path)
            }
            saveNote(Note(0, deckId, n.typeId, n.fields, n.guid))
            onProgress(index)
        }
    }

    fun allLogs(): List<ReviewLog> = logRows.toList()
}
