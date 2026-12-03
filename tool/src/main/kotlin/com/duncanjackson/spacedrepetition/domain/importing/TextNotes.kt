package com.duncanjackson.spacedrepetition.domain.importing

import com.duncanjackson.spacedrepetition.domain.Basic
import com.duncanjackson.spacedrepetition.domain.Cloze
import com.duncanjackson.spacedrepetition.domain.MultipleChoice
import com.duncanjackson.spacedrepetition.domain.NoteType
import com.duncanjackson.spacedrepetition.domain.Reversed
import com.duncanjackson.spacedrepetition.domain.Typed
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/**
 * Reads notes from a text file. Three layouts, told apart by how the file starts:
 * - `#` header lines: Anki's "Notes in Plain Text" export.
 * - a `deck`, `type` header row: this tool's own tab-separated format, whose remaining columns are
 *   the type's fields in order. A blank type means Basic. Text is taken as written.
 * - anything else: tab-separated front and back, one Basic note per row.
 * Rows without a deck go into a deck named after the file.
 */
object TextNotesReader : PackageReader {
    private const val MAX_BYTES = 50 * 1024 * 1024

    private val ownTypes: Map<String, NoteType> =
        listOf(Basic, Reversed, Cloze, Typed, MultipleChoice).associateBy { it.id } + mapOf("multiple choice" to MultipleChoice)

    private val ankiTypes = mapOf(
        "basic" to Basic,
        "basic (and reversed card)" to Reversed,
        "basic (type in the answer)" to Typed,
        "cloze" to Cloze,
    )

    override fun read(name: String, input: InputStream): PackageRead {
        val bytes = input.readNBytes(MAX_BYTES + 1)
        if (bytes.size > MAX_BYTES) throw IOException("Text file is larger than $MAX_BYTES bytes")
        val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        val fallbackDeck = name.substringBeforeLast('.').ifBlank { "Imported" }
        val drafts = when {
            text.startsWith("#") -> ankiExport(text, fallbackDeck)
            else -> {
                val rows = rows(text, '\t')
                val header = rows.firstOrNull()?.map { it.trim().lowercase() }
                if (header?.take(2) == listOf("deck", "type")) own(rows.drop(1), fallbackDeck) else plainPairs(rows, fallbackDeck)
            }
        }
        return if (drafts.isEmpty()) PackageRead.NotAPackage else PackageRead.Readable(drafts)
    }

    private fun own(rows: List<List<String>>, fallbackDeck: String) = rows.map { row ->
        val type = ownTypes[row.getOrElse(1) { "" }.trim().lowercase().ifEmpty { Basic.id }]
            ?: throw IOException("Unknown card type \"${row[1].trim()}\"")
        val fields = type.tidy(List(type.fieldNames.size) { row.getOrElse(it + 2) { "" }.trim() })
        draft(deckPath(row[0], fallbackDeck), type, fields, html = "", flattened = false)
    }

    private fun plainPairs(rows: List<List<String>>, fallbackDeck: String) = rows.map { row ->
        draft(fallbackDeck, Basic, listOf(row[0].trim(), row.drop(1).joinToString("\n") { it.trim() }.trim()), html = "", flattened = false)
    }

    private fun ankiExport(text: String, fallbackDeck: String): List<ImportDraft> {
        val headers = text.lineSequence().takeWhile { it.startsWith("#") }
            .associate { it.drop(1).substringBefore(':').trim().lowercase() to it.substringAfter(':', "").trim() }
        val body = text.lineSequence().dropWhile { it.startsWith("#") }.joinToString("\n")
        val separator = when (val s = headers["separator"]?.lowercase()) {
            null, "tab" -> '\t'
            "comma" -> ','
            "semicolon" -> ';'
            "pipe" -> '|'
            "space" -> ' '
            "colon" -> ':'
            else -> s.singleOrNull() ?: throw IOException("Unknown separator \"$s\"")
        }
        val isHtml = headers["html"] != "false"
        fun column(key: String) = headers["$key column"]?.toIntOrNull()?.minus(1)
        val guidAt = column("guid")
        val typeAt = column("notetype")
        val deckAt = column("deck")
        val special = setOfNotNull(guidAt, typeAt, deckAt, column("tags"))
        return rows(body, separator).map { row ->
            val raw = row.filterIndexed { i, _ -> i !in special }
            val values = raw.map { if (isHtml) AnkiText.plain(it) else it.trim() }
            val known = typeAt?.let { ankiTypes[row.getOrElse(it) { "" }.trim().lowercase()] }
            val (type, fields) = when {
                known == Cloze || (typeAt == null && values.firstOrNull()?.contains("{{c") == true) ->
                    Cloze to listOf(values.getOrElse(0) { "" }, values.drop(1).filter { it.isNotEmpty() }.joinToString("\n"))
                known == Typed -> Typed to listOf(values.getOrElse(0) { "" }, values.getOrElse(1) { "" }, values.drop(2).joinToString("\n"))
                known == Reversed -> Reversed to listOf(values.getOrElse(0) { "" }, values.getOrElse(1) { "" })
                else -> Basic to listOf(values.getOrElse(0) { "" }, values.drop(1).filter { it.isNotEmpty() }.joinToString("\n"))
            }
            // A named type that is not one of Anki's own keeps only its field text, first field as the front.
            val flattened = typeAt != null && known == null
            val guid = guidAt?.let { row.getOrElse(it) { "" }.trim() }?.takeIf { it.isNotEmpty() }
            draft(deckPath(deckAt?.let { row.getOrElse(it) { "" } }, fallbackDeck), type, fields, raw.joinToString(" "), flattened, guid)
        }
    }

    private fun draft(deck: String, type: NoteType, fields: List<String>, html: String, flattened: Boolean, guid: String? = null) =
        ImportDraft(PlannedNote(deck, type.id, fields, guid ?: contentGuid(deck, type.id, fields), 1), html, flattened)

    /** Files without guids get one from the note's content, so importing the file again adds nothing. */
    private fun contentGuid(deck: String, typeId: String, fields: List<String>): String {
        val digest = MessageDigest.getInstance("SHA-1").digest((listOf(deck, typeId) + fields).joinToString("\u001f").toByteArray())
        return "text:" + digest.take(10).joinToString("") { "%02x".format(it) }
    }

    /** Splits delimited text. A field in double quotes may hold separators, line breaks and `""` for a quote. */
    fun rows(text: String, separator: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        fun endRow() {
            row += field.toString()
            field.clear()
            if (row.any { it.isNotBlank() }) rows += row
            row = mutableListOf()
        }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { field.append('"'); i++ }
                quoted && c == '"' -> quoted = false
                quoted -> field.append(c)
                c == '"' && field.isEmpty() -> quoted = true
                c == separator -> { row += field.toString(); field.clear() }
                c == '\n' -> endRow()
                c != '\r' -> field.append(c)
            }
            i++
        }
        endRow()
        return rows
    }
}
