package com.duncanjackson.spacedrepetition.domain

const val FIELD_SEPARATOR = '\u001f'

data class Note(val id: Long, val deckId: Long, val typeId: String, val fields: List<String>, val guid: String? = null)

/** How a card's answer is judged. */
sealed interface Check {
    /** The user reads the back and rates their own recall. */
    data object SelfRated : Check

    /** The user types the answer. Case and surrounding spaces are ignored; nothing else is. */
    data class Typed(val answer: String) : Check {
        fun accepts(input: String) = input.trim().equals(answer.trim(), ignoreCase = true)
    }

    /** The user picks one of [correct] and [wrong], shown in a fresh order each time. */
    data class Choice(val correct: String, val wrong: List<String>) : Check
}

data class CardFace(val ord: Int, val front: String, val back: String, val check: Check = Check.SelfRated)

interface NoteType {
    val id: String
    val name: String
    val fieldNames: List<String>
    fun cards(fields: List<String>): List<CardFace>

    /** Fields from this index on are shown in the editor only once filled, one more at a time. */
    val growsFrom: Int get() = fieldNames.size

    /** Label of the editor row that adds the next hidden field. */
    val growLabel: String? get() = null

    /** [fields] as they should be stored after an edit. */
    fun tidy(fields: List<String>): List<String> = fields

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

/** Answered by typing. Extra is optional and shown with the answer. */
object Typed : NoteType {
    override val id = "typed"
    override val name = "Typed"
    override val fieldNames = listOf("Front", "Answer", "Extra")

    override fun cards(fields: List<String>): List<CardFace> {
        val extra = fields.getOrElse(2) { "" }
        return listOf(CardFace(0, fields[0], if (extra.isBlank()) fields[1] else "${fields[1]}\n\n$extra", Check.Typed(fields[1])))
    }

    override fun problem(fields: List<String>): String? = when {
        fields[0].isBlank() -> "Front is empty."
        fields[1].isBlank() -> "Answer is empty."
        else -> null
    }
}

/** One correct answer and one to five wrong ones. */
object MultipleChoice : NoteType {
    private const val FIRST_WRONG = 2
    private const val MAX_WRONG = 5

    override val id = "choice"
    override val name = "Multiple choice"
    override val fieldNames = listOf("Question", "Correct answer") + List(MAX_WRONG) { "Wrong answer" }
    override val growsFrom = FIRST_WRONG + 1
    override val growLabel = "Add wrong answer"

    private fun wrong(fields: List<String>) = fields.drop(FIRST_WRONG).filter { it.isNotBlank() }

    override fun cards(fields: List<String>) = listOf(CardFace(0, fields[0], fields[1], Check.Choice(fields[1], wrong(fields))))

    /** Clearing a wrong answer removes it: the rest move up. */
    override fun tidy(fields: List<String>): List<String> =
        (fields.take(FIRST_WRONG) + wrong(fields)).let { it + List(fieldNames.size - it.size) { "" } }

    override fun problem(fields: List<String>): String? = when {
        fields[0].isBlank() -> "Question is empty."
        fields[1].isBlank() -> "Correct answer is empty."
        wrong(fields).isEmpty() -> "Add at least one wrong answer."
        wrong(fields).any { it.trim().equals(fields[1].trim(), ignoreCase = true) } -> "A wrong answer matches the correct answer."
        else -> null
    }
}

class NoteTypeRegistry(vararg types: NoteType) {
    val all: List<NoteType> = types.toList()
    private val byId = all.associateBy { it.id }
    fun get(id: String): NoteType = byId[id] ?: error("Unknown note type: $id")
}

val DefaultNoteTypes = NoteTypeRegistry(Basic, Reversed, Cloze, Typed, MultipleChoice)

/** Which card ords to create and which to drop when a note is saved; ords that stay keep their state. */
data class CardSync(val add: Set<Int>, val remove: Set<Int>) {
    companion object {
        fun plan(existing: Collection<Int>, wanted: Collection<Int>) =
            CardSync(wanted.toSet() - existing.toSet(), existing.toSet() - wanted.toSet())
    }
}
