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

    @Test fun typedIgnoresCaseAndOuterSpacesOnly() {
        val card = Typed.cards(listOf("le chat", "The cat", "masculine")).single()
        val check = card.check as Check.Typed
        assertEquals("The cat\n\nmasculine", card.back)
        assertEquals(true, check.accepts("  the CAT "))
        assertEquals(false, check.accepts("the  cat"))
        assertEquals(false, check.accepts("cat"))
        assertNull(Typed.problem(listOf("q", "a", "")))
        assertEquals("Answer is empty.", Typed.problem(listOf("q", "", "x")))
    }

    @Test fun multipleChoiceKeepsOneToFiveWrongAnswers() {
        val fields = MultipleChoice.tidy(listOf("Capital of Peru?", "Lima", "", "Quito", "", "La Paz", ""))
        assertEquals(listOf("Capital of Peru?", "Lima", "Quito", "La Paz", "", "", ""), fields)
        assertEquals(Check.Choice("Lima", listOf("Quito", "La Paz")), MultipleChoice.cards(fields).single().check)
        assertNull(MultipleChoice.problem(fields))
        assertEquals("Add at least one wrong answer.", MultipleChoice.problem(listOf("q", "a", "", "", "", "", "")))
        assertEquals("A wrong answer matches the correct answer.", MultipleChoice.problem(listOf("q", "Lima", " lima", "", "", "", "")))
        assertEquals("Correct answer is empty.", MultipleChoice.problem(listOf("q", "", "x", "", "", "", "")))
    }
}
