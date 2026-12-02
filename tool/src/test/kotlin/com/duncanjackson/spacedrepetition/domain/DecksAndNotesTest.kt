package com.duncanjackson.spacedrepetition.domain

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DecksAndNotesTest {
    private val repo = InMemoryRepository()
    private val service = DeckService(repo, repo)

    private fun note(deckId: Long, front: String = "f", back: String = "b", id: Long = 0) =
        Note(id, deckId, Basic.id, listOf(front, back))

    private suspend fun names() = repo.decks().map { it.name }.sorted()

    @Test fun childrenAreDirectDescendantsOnly() {
        val decks = listOf("A", "A::B", "A::B::C", "AB", "Z").mapIndexed { i, n -> Deck(i + 1L, n) }
        assertEquals(listOf("A", "AB", "Z"), DeckPaths.children(decks, null).map { it.name })
        assertEquals(listOf("A::B"), DeckPaths.children(decks, "A").map { it.name })
        assertEquals(listOf("A::B", "A::B::C"), DeckPaths.descendants(decks, decks[0]).map { it.name })
        assertEquals("C", DeckPaths.leaf("A::B::C"))
    }

    @Test fun treeOrderKeepsChildrenUnderTheirParent() {
        val decks = listOf("A b", "A::B", "A", "A::B::C", "Z").mapIndexed { i, n -> Deck(i + 1L, n) }
        assertEquals(listOf("A", "A::B", "A::B::C", "A b", "Z"), DeckPaths.inTreeOrder(decks).map { it.name })
        assertEquals("A / B / C", DeckPaths.display("A::B::C"))
    }

    @Test fun savingANoteWithAnotherDeckMovesItsCards() = runBlocking {
        val from = repo.addDeck("From")
        val to = repo.addDeck("To")
        val id = repo.saveNote(note(from))
        val card = repo.cards(listOf(from)).single()
        repo.saveNote(note(to, id = id))
        assertEquals(emptyList(), repo.cards(listOf(from)))
        assertEquals(card, repo.cards(listOf(to)).single())
    }

    @Test fun rejectsBadNames() = runBlocking {
        service.create(null, "Languages")
        assertEquals("Name can't be blank.", service.create(null, "  "))
        assertEquals("Name can't contain \"::\". Use New subdeck instead.", service.create(null, "A::B"))
        assertEquals("That deck already exists.", service.create(null, "Languages"))
        assertNull(service.create("Languages", "French"))
        assertEquals("That deck already exists.", service.create("Languages", "French"))
        assertEquals(listOf("Languages", "Languages::French"), names())
    }

    @Test fun renameMovesDescendantsAndAllowsKeepingOwnName() = runBlocking {
        service.create(null, "Languages")
        service.create("Languages", "French")
        service.create("Languages::French", "Verbs")
        service.create(null, "Other")
        val languages = repo.decks().first { it.name == "Languages" }
        assertEquals("That deck already exists.", service.rename(languages, "Other"))
        assertNull(service.rename(languages, "Languages"))
        assertNull(service.rename(languages, "Tongues"))
        assertEquals(listOf("Other", "Tongues", "Tongues::French", "Tongues::French::Verbs"), names())
        val french = repo.decks().first { it.name == "Tongues::French" }
        assertNull(service.rename(french, "Francais"))
        assertEquals(listOf("Other", "Tongues", "Tongues::Francais", "Tongues::Francais::Verbs"), names())
    }

    @Test fun deleteRemovesTreeNotesCardsAndLogs() = runBlocking {
        service.create(null, "A")
        service.create("A", "B")
        service.create(null, "Keep")
        val (a, b, keep) = listOf("A", "A::B", "Keep").map { n -> repo.decks().first { it.name == n } }
        repo.saveNote(note(a.id))
        repo.saveNote(note(b.id))
        repo.saveNote(note(keep.id))
        val doomed = repo.cards(listOf(a.id, b.id)).first()
        repo.addLog(ReviewLog(0, doomed.id, 1, Rating.GOOD, CardKind.NEW))
        assertEquals(2, service.cardsToDelete(a))

        service.delete(a)

        assertEquals(listOf("Keep"), names())
        assertEquals(1, repo.cards(listOf(keep.id)).size)
        assertEquals(0, repo.cards(listOf(a.id, b.id)).size)
        assertEquals(0, repo.allLogs().size)
        assertEquals(emptyList(), repo.notes(a.id))
    }

    @Test fun savingNewNoteCreatesOneNewCard() = runBlocking {
        val deck = repo.addDeck("D")
        val id = repo.saveNote(note(deck, "hello", "world"))
        assertEquals(listOf(Card(repo.cards(listOf(deck)).single().id, id, 0, CardState.New)), repo.cards(listOf(deck)))
        assertEquals(listOf("hello", "world"), repo.note(id)!!.fields)
    }

    @Test fun editingNoteKeepsCardStateAndRegeneratesByOrd() = runBlocking {
        val types = NoteTypeRegistry(Basic, OneCardPerFilledField)
        val store = InMemoryRepository(types)
        val deck = store.addDeck("D")
        val id = store.saveNote(Note(0, deck, OneCardPerFilledField.id, listOf("a", "b", "c")))
        val cards = store.cards(listOf(deck))
        assertEquals(listOf(0, 1, 2), cards.map { it.ord })
        val learned = CardState.Review(5, 2500, 10)
        store.saveCard(cards[0].copy(state = learned))
        store.saveCard(cards[2].copy(state = learned))
        store.addLog(ReviewLog(0, cards[2].id, 1, Rating.GOOD, CardKind.REVIEW))

        store.saveNote(Note(id, deck, OneCardPerFilledField.id, listOf("a2", "", "c2", "d")))

        val after = store.cards(listOf(deck)).associateBy { it.ord }
        assertEquals(setOf(0, 2, 3), after.keys)
        assertEquals(learned, after.getValue(0).state)
        assertEquals(learned, after.getValue(2).state)
        assertEquals(CardState.New, after.getValue(3).state)
        assertEquals(cards[0].id, after.getValue(0).id)

        store.saveNote(Note(id, deck, OneCardPerFilledField.id, listOf("a2")))
        assertEquals(listOf(0), store.cards(listOf(deck)).map { it.ord })
        assertEquals(0, store.allLogs().size)
    }

    @Test fun deletingNoteRemovesItsCards() = runBlocking {
        val deck = repo.addDeck("D")
        val id = repo.saveNote(note(deck))
        repo.deleteNote(id)
        assertEquals(0, repo.cards(listOf(deck)).size)
        assertNull(repo.note(id))
    }

    private object OneCardPerFilledField : NoteType {
        override val name = "Test"
        override val id = "test-many"
        override val fieldNames = listOf("A")
        override fun cards(fields: List<String>) =
            fields.mapIndexedNotNull { i, f -> if (f.isBlank()) null else CardFace(i, f, f) }
    }
}
