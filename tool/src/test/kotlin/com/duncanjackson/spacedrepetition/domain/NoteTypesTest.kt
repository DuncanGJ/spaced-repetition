package com.duncanjackson.spacedrepetition.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NoteTypesTest {
    @Test fun reversedMakesACardEachWay() {
        assertEquals(listOf(CardFace(0, "chat", "cat"), CardFace(1, "cat", "chat")), Reversed.cards(listOf("chat", "cat")))
    }

    @Test fun clozeMakesOneCardPerNumber() {
        val cards = Cloze.cards(listOf("{{c1::Lima}} is in {{c2::Peru::country}}, {{c1::yes}}", ""))
        assertEquals(
            listOf(
                CardFace(0, "[...] is in Peru, [...]", "Lima is in Peru, yes"),
                CardFace(1, "Lima is in [country], yes", "Lima is in Peru, yes"),
            ),
            cards,
        )
    }

    @Test fun clozeOrdFollowsTheNumberSoStateSurvivesEdits() {
        assertEquals(listOf(2), Cloze.cards(listOf("{{c3::x}}", "")).map { it.ord })
    }

    @Test fun clozeShowsExtraOnTheBackOnly() {
        val card = Cloze.cards(listOf("{{c1::a}} b", "note")).single()
        assertEquals("[...] b", card.front)
        assertEquals("a b\n\nnote", card.back)
    }

    @Test fun clozeHandlesNestingAndBracesInTheAnswer() {
        val text = "{{c1::outer {{c2::inner}} f(x) = {x}}} end"
        val cards = Cloze.cards(listOf(text, ""))
        assertEquals("[...] end", cards[0].front)
        assertEquals("outer [...] f(x) = {x} end", cards[1].front)
        assertEquals("outer inner f(x) = {x} end", cards[1].back)
    }

    @Test fun unclosedMarkStaysAsText() {
        assertEquals(emptyList(), Cloze.cards(listOf("{{c1::never closed", "")))
        assertEquals("a {{c1::b", ClozeText.render(ClozeText.parse("a {{c1::b"), 1, hide = true))
    }

    @Test fun problemsNameTheField() {
        assertEquals("Back is empty.", Basic.problem(listOf("f", " ")))
        assertNull(Basic.problem(listOf("f", "b")))
        assertEquals("Text is empty.", Cloze.problem(listOf("", "")))
        assertEquals("Text needs a mark such as {{c1::word}}.", Cloze.problem(listOf("no marks", "")))
        assertNull(Cloze.problem(listOf("{{c1::a}}", "")))
    }
}
