package com.duncanjackson.spacedrepetition.domain

const val PATH_SEPARATOR = "::"

data class Deck(val id: Long, val name: String)

/** Hierarchy is derived from `::`-separated names; there is no parent id. */
object DeckPaths {
    fun leaf(name: String): String = name.substringAfterLast(PATH_SEPARATOR)

    fun parent(name: String): String? =
        if (PATH_SEPARATOR in name) name.substringBeforeLast(PATH_SEPARATOR) else null

    /** Path as shown to the user: "Languages / French". */
    fun display(name: String): String = name.replace(PATH_SEPARATOR, " / ")

    /** Every deck with each parent directly before its descendants. */
    fun inTreeOrder(decks: List<Deck>): List<Deck> = decks.sortedBy { it.name.replace(PATH_SEPARATOR, "\u0000") }

    /** "A::B::C" gives A, A::B, A::B::C. */
    fun withAncestors(name: String): List<String> =
        name.split(PATH_SEPARATOR).runningReduce { path, leaf -> path + PATH_SEPARATOR + leaf }

    /** Direct children of [path]; null path means top-level decks. */
    fun children(decks: List<Deck>, path: String?): List<Deck> =
        decks.filter { parent(it.name) == path }.sortedBy { it.name }

    fun descendants(decks: List<Deck>, deck: Deck): List<Deck> =
        decks.filter { it.name.startsWith(deck.name + PATH_SEPARATOR) }

    fun tree(decks: List<Deck>, deck: Deck): List<Deck> = listOf(deck) + descendants(decks, deck)

    /** The decks whose names change when [deck] becomes [newName]; descendants keep their suffix. */
    fun rename(decks: List<Deck>, deck: Deck, newName: String): List<Deck> =
        tree(decks, deck).map { it.copy(name = newName + it.name.removePrefix(deck.name)) }

    fun fullName(parentPath: String?, leafName: String): String =
        if (parentPath == null) leafName.trim() else parentPath + PATH_SEPARATOR + leafName.trim()

    /** Reason [leafName] cannot be a leaf under [parentPath], or null when it is fine. */
    fun validateLeaf(decks: List<Deck>, parentPath: String?, leafName: String, renaming: Deck? = null): String? {
        val trimmed = leafName.trim()
        if (trimmed.isEmpty()) return "Name can't be blank."
        if (PATH_SEPARATOR in trimmed) return "Name can't contain \"::\". Use New subdeck instead."
        val full = fullName(parentPath, trimmed)
        if (decks.any { it.name == full && it.id != renaming?.id }) return "That deck already exists."
        return null
    }
}
