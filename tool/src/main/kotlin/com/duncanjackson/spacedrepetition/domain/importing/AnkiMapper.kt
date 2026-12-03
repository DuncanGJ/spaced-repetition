package com.duncanjackson.spacedrepetition.domain.importing

import com.duncanjackson.spacedrepetition.domain.Basic
import com.duncanjackson.spacedrepetition.domain.Cloze
import com.duncanjackson.spacedrepetition.domain.DeckPaths
import com.duncanjackson.spacedrepetition.domain.NoteTypeRegistry
import com.duncanjackson.spacedrepetition.domain.Reversed
import com.duncanjackson.spacedrepetition.domain.Typed

/** A note ready to save. [cards] is how many cards it will make. */
data class PlannedNote(val deckPath: String, val typeId: String, val fields: List<String>, val guid: String, val cards: Int)

/** What an import would save and what it would lose. Counts are cards. */
data class ImportPlan(
    val notes: List<PlannedNote>,
    val lostImages: Int,
    val lostAudio: Int,
    /** Cards of note types with no equivalent here, saved as Basic with their layout flattened to text. */
    val lostLayout: Int,
    /** Cards left out because a side has no text once media is removed. */
    val empty: Int,
    val alreadyHere: Int,
) {
    val cards get() = notes.sumOf { it.cards }
    val decks get() = notes.mapTo(HashSet()) { it.deckPath }.size
}

/** A note a reader produced, before it is checked against what is stored. [html] is its source, searched for media. */
class ImportDraft(val note: PlannedNote, val html: String, val flattened: Boolean)

class ImportPlanner(private val types: NoteTypeRegistry) {
    /** Drops drafts that are empty or whose guid is in [existingGuids] or repeated, and counts what is lost. */
    fun plan(drafts: List<ImportDraft>, existingGuids: Set<String>): ImportPlan {
        var lostImages = 0
        var lostAudio = 0
        var lostLayout = 0
        var empty = 0
        var alreadyHere = 0
        val seen = existingGuids.toHashSet()
        val notes = mutableListOf<PlannedNote>()
        for (d in drafts) {
            val n = d.note
            val type = types.get(n.typeId)
            val made = if (type.problem(n.fields) == null) type.cards(n.fields).size else 0
            when {
                made == 0 -> empty += n.cards
                !seen.add(n.guid) -> alreadyHere += made
                else -> {
                    notes += n.copy(cards = made)
                    if (AnkiText.hasImage(d.html)) lostImages += made
                    if (AnkiText.hasSound(d.html)) lostAudio += made
                    if (d.flattened) lostLayout += made
                }
            }
        }
        return ImportPlan(notes, lostImages, lostAudio, lostLayout, empty, alreadyHere)
    }
}

/** Maps an Anki collection onto this tool's note types. Text only; see ADR 0003. */
class AnkiMapper {

    private sealed interface Shape {
        data class Standard(val typeId: String, val front: Int, val back: Int) : Shape
        data class ClozeModel(val textField: Int, val extraFields: List<Int>) : Shape
        data object Other : Shape
    }

    fun drafts(collection: AnkiCollection): List<ImportDraft> {
        val cardsByNote = collection.cards.groupBy { it.noteId }
        val shapes = collection.models.mapValues { shape(it.value) }
        val templates = collection.models.mapValues { (_, m) ->
            m.templates.map { it.copy(question = AnkiText.withoutComments(it.question), answer = AnkiText.withoutComments(it.answer)) }
        }
        return collection.notes.flatMap { note ->
            val model = collection.models[note.modelId]
            val cards = cardsByNote[note.id].orEmpty().sortedBy { it.ord }
            if (model == null || cards.isEmpty()) emptyList()
            else drafts(note, model, templates.getValue(note.modelId), shapes.getValue(note.modelId), cards, collection.decks)
        }
    }

    private fun drafts(
        note: AnkiNote,
        model: AnkiModel,
        templates: List<AnkiTemplate>,
        shape: Shape,
        cards: List<AnkiCard>,
        decks: Map<Long, String>,
    ): List<ImportDraft> {
        val values = List(model.fields.size) { note.fields.getOrElse(it) { "" } }
        fun deck(card: AnkiCard) = deckPath(decks[card.deckId])
        return when (shape) {
            is Shape.Standard -> {
                val front = values[shape.front]
                val back = values[shape.back]
                val fields = listOf(AnkiText.plain(front), AnkiText.plain(back))
                listOf(ImportDraft(PlannedNote(deck(cards[0]), shape.typeId, fields, note.guid, cards.size), front + back, flattened = false))
            }
            is Shape.ClozeModel -> {
                val text = values[shape.textField]
                val extra = shape.extraFields.map { values[it] }.filterNot(AnkiText::isEmptyField).joinToString("<br>")
                val fields = listOf(AnkiText.plain(text), AnkiText.plain(extra))
                listOf(ImportDraft(PlannedNote(deck(cards[0]), Cloze.id, fields, note.guid, cards.size), text + extra, flattened = false))
            }
            Shape.Other -> {
                val deckName = decks[cards[0].deckId].orEmpty()
                val named = model.fields.zip(values).toMap() + mapOf(
                    "Tags" to note.tags.trim(),
                    "Type" to model.name,
                    "Deck" to deckName,
                    "Subdeck" to DeckPaths.leaf(deckName),
                )
                cards.mapNotNull { card ->
                    val template = templates.getOrNull(card.ord) ?: return@mapNotNull null
                    val all = named + ("Card" to template.name)
                    val typed = typeBox.find(template.question)?.let { all[it.groupValues[1].substringAfterLast(':').trim()] }
                    val front = AnkiText.render(template.question, all, showTyped = false)
                    val answer = AnkiText.afterAnswerRule(AnkiText.render(template.answer, all, showTyped = typed == null))
                    val frontText = AnkiText.plain(front)
                    // A template without an answer rule often repeats the question fields at the top of the answer.
                    val backText = AnkiText.plain(answer).removePrefix(frontText).trim()
                    val guid = if (cards.size == 1) note.guid else "${note.guid}#${card.ord}"
                    val planned = if (typed == null) PlannedNote(deck(card), Basic.id, listOf(frontText, backText), guid, 1)
                    else PlannedNote(deck(card), Typed.id, listOf(frontText, AnkiText.plain(typed), backText), guid, 1)
                    ImportDraft(planned, front + answer + typed.orEmpty(), flattened = true)
                }
            }
        }
    }

    private fun shape(model: AnkiModel): Shape {
        if (model.isCloze) {
            val question = model.templates.firstOrNull()?.question.orEmpty()
            val answer = model.templates.firstOrNull()?.answer.orEmpty()
            val text = clozeReference.find(question)?.let { model.fields.indexOf(it.groupValues[1].trim()) }?.takeIf { it >= 0 } ?: 0
            val onBack = reference.findAll(answer).map { it.groupValues[1].substringAfterLast(':').trim() }.toSet()
            return Shape.ClozeModel(text, model.fields.indices.filter { it != text && model.fields[it] in onBack })
        }
        val names = model.fields.map { it.filterNot(Char::isWhitespace) }
        val t = model.templates
        fun isFrontBack(template: AnkiTemplate, a: Int, b: Int) =
            AnkiText.shape(template.question) == "{{${names[a]}}}" && AnkiText.shape(template.answer) == "{{FrontSide}}{{${names[b]}}}"
        if (names.size == 2 && t.size in 1..2) {
            for ((a, b) in listOf(0 to 1, 1 to 0)) {
                if (isFrontBack(t[0], a, b) && (t.size == 1 || isFrontBack(t[1], b, a))) {
                    return Shape.Standard(if (t.size == 1) Basic.id else Reversed.id, a, b)
                }
            }
        }
        return Shape.Other
    }

    private companion object {
        val typeBox = Regex("\\{\\{\\s*type:([^}]+?)\\s*\\}\\}")
        val clozeReference = Regex("\\{\\{[^}]*?cloze:([^}]+?)\\}\\}")
        val reference = Regex("\\{\\{\\s*([^#^/}][^}]*?)\\s*\\}\\}")

    }
}

/** A deck name this tool accepts: trimmed segments, none blank. */
fun deckPath(name: String?, fallback: String = "Imported"): String =
    name.orEmpty().split("::").map { it.trim() }.filter { it.isNotEmpty() }.joinToString("::").ifEmpty { fallback }
