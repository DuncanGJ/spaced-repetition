package com.duncanjackson.spacedrepetition.domain.importing

/** The parts of an Anki collection the import uses, as read from the package. Field values are HTML. */
data class AnkiCollection(
    val models: Map<Long, AnkiModel>,
    /** Deck id to its `::`-separated name. */
    val decks: Map<Long, String>,
    val notes: List<AnkiNote>,
    val cards: List<AnkiCard>,
)

data class AnkiModel(val name: String, val isCloze: Boolean, val fields: List<String>, val templates: List<AnkiTemplate>)

data class AnkiTemplate(val name: String, val question: String, val answer: String)

data class AnkiNote(val id: Long, val guid: String, val modelId: Long, val fields: List<String>, val tags: String)

/** [ord] is the template index, or the cloze number minus one. */
data class AnkiCard(val noteId: Long, val deckId: Long, val ord: Int)
