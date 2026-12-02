package com.duncanjackson.spacedrepetition.domain

const val FIELD_SEPARATOR = '\u001f'

data class Note(val id: Long, val deckId: Long, val typeId: String, val fields: List<String>, val guid: String? = null)

data class CardFace(val ord: Int, val front: String, val back: String)

interface NoteType {
    val id: String
    val name: String
    val fieldNames: List<String>
    fun cards(fields: List<String>): List<CardFace>

    /** Why [fields] cannot be saved, or null when they can. */
    fun problem(fields: List<String>): String? =
        fieldNames.indices.firstOrNull { fields[it].isBlank() }?.let { "${fieldNames[it]} is empty." }
}

object Basic : NoteType {
    override val id = "basic"
    override val name = "Basic"
    override val fieldNames = listOf("Front", "Back")
    override fun cards(fields: List<String>) = listOf(CardFace(0, fields[0], fields[1]))
}

/** One note, two cards: front to back and back to front. */
object Reversed : NoteType {
    override val id = "reversed"
    override val name = "Reversed"
    override val fieldNames = listOf("Front", "Back")
    override fun cards(fields: List<String>) = listOf(CardFace(0, fields[0], fields[1]), CardFace(1, fields[1], fields[0]))
}

/** One card per cloze number in Text. Extra is optional and shown on the back. */
object Cloze : NoteType {
    override val id = "cloze"
    override val name = "Cloze"
    override val fieldNames = listOf("Text", "Extra")

    override fun cards(fields: List<String>): List<CardFace> {
        val nodes = ClozeText.parse(fields[0])
        val extra = fields.getOrElse(1) { "" }
        return ClozeText.numbers(nodes).map { n ->
            val back = ClozeText.render(nodes, n, hide = false)
            CardFace(n - 1, ClozeText.render(nodes, n, hide = true), if (extra.isBlank()) back else "$back\n\n$extra")
        }
    }

    override fun problem(fields: List<String>): String? = when {
        fields[0].isBlank() -> "Text is empty."
        cards(fields).isEmpty() -> "Text needs a mark such as {{c1::word}}."
        else -> null
    }
}

class NoteTypeRegistry(vararg types: NoteType) {
    val all: List<NoteType> = types.toList()
    private val byId = all.associateBy { it.id }
    fun get(id: String): NoteType = byId[id] ?: error("Unknown note type: $id")
}

val DefaultNoteTypes = NoteTypeRegistry(Basic, Reversed, Cloze)

/** Which card ords to create and which to drop when a note is saved; ords that stay keep their state. */
data class CardSync(val add: Set<Int>, val remove: Set<Int>) {
    companion object {
        fun plan(existing: Collection<Int>, wanted: Collection<Int>) =
            CardSync(wanted.toSet() - existing.toSet(), existing.toSet() - wanted.toSet())
    }
}
