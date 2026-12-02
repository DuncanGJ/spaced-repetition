package com.duncanjackson.spacedrepetition.domain

/** Anki cloze syntax: `{{c1::answer}}` or `{{c1::answer::hint}}`. Marks may nest. */
object ClozeText {
    sealed interface Node
    data class Plain(val text: String) : Node
    data class Mark(val number: Int, val answer: List<Node>, val hint: String?) : Node

    private val open = Regex("""\{\{c(\d{1,3})::""")

    fun parse(text: String): List<Node> = Parser(text).nodes(inMark = false)

    fun numbers(nodes: List<Node>): List<Int> {
        fun collect(n: Node): List<Int> = if (n is Mark) n.answer.flatMap(::collect) + n.number else emptyList()
        return nodes.flatMap(::collect).distinct().sorted()
    }

    /** With [hide], marks numbered [active] become `[...]` or `[hint]`; every other mark shows its answer. */
    fun render(nodes: List<Node>, active: Int, hide: Boolean): String = nodes.joinToString("") { n ->
        when (n) {
            is Plain -> n.text
            is Mark -> if (hide && n.number == active) "[${n.hint ?: "..."}]" else render(n.answer, active, hide)
        }
    }

    private class Parser(private val s: String) {
        private var i = 0

        /** Reads up to the end of the text or, inside a mark, up to its `::hint` or closing braces. */
        fun nodes(inMark: Boolean): List<Node> {
            val out = mutableListOf<Node>()
            val plain = StringBuilder()
            fun flush() {
                if (plain.isNotEmpty()) out += Plain(plain.toString()).also { plain.clear() }
            }
            // Single braces opened inside the text, as in `{x}`, so their closers are not read as the mark's.
            var braces = 0
            while (i < s.length) {
                if (s[i] == '}' && braces > 0) {
                    braces--
                    plain.append(s[i++])
                    continue
                }
                if (inMark && (s.startsWith("}}", i) || s.startsWith("::", i))) break
                val mark = open.matchAt(s, i)?.let { mark(it) }
                if (mark != null) {
                    flush()
                    out += mark
                } else {
                    if (s[i] == '{') braces++
                    plain.append(s[i++])
                }
            }
            flush()
            return out
        }

        /** An unclosed mark is left as plain text. */
        private fun mark(m: MatchResult): Mark? {
            val start = i
            i = m.range.last + 1
            val answer = nodes(inMark = true)
            var hint: String? = null
            if (s.startsWith("::", i)) {
                val end = s.indexOf("}}", i)
                if (end >= 0) {
                    hint = s.substring(i + 2, end)
                    i = end
                }
            }
            if (!s.startsWith("}}", i)) {
                i = start
                return null
            }
            i += 2
            return Mark(m.groupValues[1].toInt(), answer, hint)
        }
    }
}
