package com.duncanjackson.spacedrepetition.domain.importing

/** Turns Anki's HTML fields and card templates into plain text. Nothing is rendered or executed. */
object AnkiText {
    private val sound = Regex("""\[sound:[^\]]*]""")
    private val image = Regex("<img\\b", RegexOption.IGNORE_CASE)
    private val hidden = Regex("(?is)<!--.*?-->|<(style|script)\\b.*?</\\1\\s*>")
    private val ruby = Regex("(?is)<rt\\b.*?</rt\\s*>|<rp\\b.*?</rp\\s*>")
    private val cell = Regex("(?i)</t[dh]\\s*>")
    private val lineBreak = Regex("(?i)<br\\s*/?>|<hr\\b[^>]*>|</?(?:div|p|li|tr|h[1-6]|ul|ol|table|blockquote)\\b[^>]*>")
    private val tag = Regex("<[^>]+>")
    private val space = Regex("\\s+")
    private val inlineSpace = Regex("[^\\S\\n]+")
    private val entity = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]{2,8});")
    private val emptyField = Regex("(?i)^(?:\\s|</?(?:br|div)\\s*/?>)*$")
    private val comment = Regex("(?s)<!--.*?-->")
    private val section =
        Regex("(?s)\\{\\{([#^])\\s*([^}]+?)\\s*\\}\\}((?:(?!\\{\\{[#^]).)*?)\\{\\{/\\s*\\2\\s*\\}\\}")
    private val reference = Regex("\\{\\{\\s*([^#^/}][^}]*?)\\s*\\}\\}")
    private val answerRule = Regex("(?i)<hr\\b[^>]*\\bid\\s*=\\s*[\"']?answer\\b[^>]*>")
    private val furiganaKanji = Regex(" ?([^ >\\[]+?)\\[[^\\]]*]")
    private val furiganaKana = Regex(" ?[^ >\\[]+?\\[([^\\]]*)]")

    // shortcut: only the entities common in shared decks; add more if imports show raw &name; text.
    private val entities = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "hellip" to "…", "mdash" to "—", "ndash" to "–", "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”",
        "deg" to "°", "times" to "×", "divide" to "÷", "plusmn" to "±", "micro" to "µ", "middot" to "·",
        "rarr" to "→", "larr" to "←", "harr" to "↔", "le" to "≤", "ge" to "≥", "ne" to "≠", "copy" to "©",
        "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ", "pi" to "π", "mu" to "μ",
    )

    fun hasImage(html: String) = image.containsMatchIn(html)
    fun hasSound(html: String) = sound.containsMatchIn(html)

    /** Anki's own test for a field that counts as empty in `{{#Field}}` sections. */
    fun isEmptyField(html: String) = emptyField.matches(html)

    /** Text with one line per block element. Images, sounds, scripts, styles and comments are dropped. */
    fun plain(html: String): String {
        var s = sound.replace(html, "")
        s = hidden.replace(s, "")
        s = ruby.replace(s, "")
        s = cell.replace(s, " ")
        s = space.replace(s, " ")
        s = lineBreak.replace(s, "\n")
        s = unescape(tag.replace(s, ""))
        return s.split('\n').map { inlineSpace.replace(it, " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }

    private fun unescape(s: String) = entity.replace(s) { m ->
        val name = m.groupValues[1]
        when {
            name.startsWith("#x") || name.startsWith("#X") -> codePoint(name.drop(2).toInt(16))
            name.startsWith("#") -> codePoint(name.drop(1).toInt())
            else -> entities[name]
        } ?: m.value
    }

    private fun codePoint(n: Int): String? = if (Character.isValidCodePoint(n) && n != 0) String(Character.toChars(n)) else null

    fun withoutComments(template: String) = comment.replace(template, "")

    /**
     * Fills [template] from [fields] (name to HTML) and returns HTML. `{{FrontSide}}` renders as nothing.
     * A `{{type:Field}}` box renders as nothing, or as the field when [showTyped].
     */
    fun render(template: String, fields: Map<String, String>, showTyped: Boolean): String {
        var t = template
        while (true) {
            val next = section.replace(t) { m ->
                val shown = (m.groupValues[1] == "#") != isEmptyField(fields[m.groupValues[2]].orEmpty())
                if (shown) m.groupValues[3] else ""
            }
            if (next == t) break
            t = next
        }
        return reference.replace(t) { m ->
            val parts = m.groupValues[1].split(":").map { it.trim() }
            val filters = parts.dropLast(1)
            val value = fields[parts.last()]
            when {
                value == null -> ""
                filters.any { it.startsWith("type") } && !showTyped -> ""
                filters.any { it == "furigana" || it == "kanji" } -> furiganaKanji.replace(value, "$1")
                filters.any { it == "kana" } -> furiganaKana.replace(value, "$1")
                else -> value
            }
        }
    }

    /** The answer part of a rendered answer side: what follows `<hr id=answer>`, or all of it. */
    fun afterAnswerRule(html: String): String = answerRule.find(html)?.let { html.substring(it.range.last + 1) } ?: html

    /** Template text with tags and whitespace removed, to compare against a known shape. */
    fun shape(template: String) = space.replace(tag.replace(template, ""), "")
}
