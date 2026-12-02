package com.duncanjackson.spacedrepetition.domain

/** Deck create / rename / delete rules over the stores. */
class DeckService(private val decks: DeckStore, private val notes: NoteStore) {

    /** Creates a deck under [parentPath]. Returns the rejection reason, or null on success. */
    suspend fun create(parentPath: String?, leafName: String): String? {
        val all = decks.decks()
        DeckPaths.validateLeaf(all, parentPath, leafName)?.let { return it }
        decks.addDeck(DeckPaths.fullName(parentPath, leafName))
        return null
    }

    suspend fun rename(deck: Deck, leafName: String): String? {
        val all = decks.decks()
        val parent = DeckPaths.parent(deck.name)
        DeckPaths.validateLeaf(all, parent, leafName, renaming = deck)?.let { return it }
        decks.updateDecks(DeckPaths.rename(all, deck, DeckPaths.fullName(parent, leafName)))
        return null
    }

    suspend fun cardsToDelete(deck: Deck): Int {
        val all = decks.decks()
        return notes.cardCount(DeckPaths.tree(all, deck).map(Deck::id))
    }

    suspend fun delete(deck: Deck) {
        val all = decks.decks()
        decks.deleteDecks(DeckPaths.tree(all, deck).map(Deck::id))
    }
}
