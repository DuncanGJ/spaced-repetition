package com.duncanjackson.spacedrepetition.domain

const val FIELD_SEPARATOR = '\u001f'

data class Note(val id: Long, val deckId: Long, val typeId: String, val fields: List<String>, val guid: String? = null)

data class CardFace(val ord: Int, val front: String, val back: String)

interface NoteType {
    val id: String
    val fieldNames: List<String>
    fun cards(fields: List<String>): List<CardFace>
}

object Basic : NoteType {
    override val id = "basic"
    override val fieldNames = listOf("Front", "Back")
    override fun cards(fields: List<String>) = listOf(CardFace(0, fields[0], fields[1]))
}

class NoteTypeRegistry(vararg types: NoteType) {
    private val byId = types.associateBy { it.id }
    fun get(id: String): NoteType = byId[id] ?: error("Unknown note type: $id")
}

val DefaultNoteTypes = NoteTypeRegistry(Basic)

/** Which card ords to create and which to drop when a note is saved; ords that stay keep their state. */
data class CardSync(val add: Set<Int>, val remove: Set<Int>) {
    companion object {
        fun plan(existing: Collection<Int>, wanted: Collection<Int>) =
            CardSync(wanted.toSet() - existing.toSet(), existing.toSet() - wanted.toSet())
    }
}
