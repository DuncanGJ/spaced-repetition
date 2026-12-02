package com.duncanjackson.spacedrepetition.domain.importing

import com.duncanjackson.spacedrepetition.domain.Basic
import com.duncanjackson.spacedrepetition.domain.Cloze
import com.duncanjackson.spacedrepetition.domain.DefaultNoteTypes
import com.duncanjackson.spacedrepetition.domain.InMemoryRepository
import com.duncanjackson.spacedrepetition.domain.Reversed
import com.duncanjackson.spacedrepetition.domain.TimeSource
import com.duncanjackson.spacedrepetition.domain.Typed
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.io.InputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AnkiImportTest {
    private val planner = ImportPlanner(DefaultNoteTypes)
    private val mapper = object {
        fun plan(collection: AnkiCollection, existing: Set<String>) = planner.plan(AnkiMapper().drafts(collection), existing)
    }
    private val basicTemplate = AnkiTemplate("Card 1", "{{Front}}", "{{FrontSide}}\n\n<hr id=answer>\n\n{{Back}}")
    private val basic = AnkiModel("Basic", false, listOf("Front", "Back"), listOf(basicTemplate))
    private val reversed = basic.copy(templates = basic.templates + AnkiTemplate("Card 2", "{{Back}}", "{{FrontSide}}<hr id=answer>{{Front}}"))
    private val cloze = AnkiModel("Cloze", true, listOf("Text", "Back Extra"), listOf(AnkiTemplate("Cloze", "{{cloze:Text}}", "{{cloze:Text}}<br>{{Back Extra}}")))
    private val vocab = AnkiModel(
        "Vocab", false, listOf("Word", "Reading", "Meaning", "Audio"),
        listOf(
            AnkiTemplate("Recognise", "<!-- {{Meaning}} --><div class=w>{{furigana:Word}}</div>{{Audio}}", "{{FrontSide}}<hr id=answer>{{Meaning}}{{#Reading}}<br>{{Reading}}{{/Reading}}"),
            AnkiTemplate("Recall", "{{Meaning}}", "{{Meaning}}<br>{{kana:Word}}"),
        ),
    )

    private fun collection(vararg notes: Pair<AnkiNote, List<AnkiCard>>) = AnkiCollection(
        models = mapOf(1L to basic, 2L to reversed, 3L to cloze, 4L to vocab),
        decks = mapOf(1L to "Default", 10L to "Languages::French", 11L to " Odd :: :: Name "),
        notes = notes.map { it.first },
        cards = notes.flatMap { it.second },
    )

    private fun note(id: Long, model: Long, vararg fields: String, deck: Long = 10, cards: Int = 1) =
        AnkiNote(id, "g$id", model, fields.toList(), "") to List(cards) { AnkiCard(id, deck, it) }

    @Test fun plainTextKeepsBlocksAsLinesAndDropsMedia() {
        assertEquals("a\nb\nc\n& d e", AnkiText.plain("a<br>b<div>c</div>&amp;<img src=x>[sound:y.mp3]  d\ne"))
        assertEquals("one\ntwo", AnkiText.plain("<style>.x{color:red}</style><ul><li>one</li><li>two</li></ul><script>alert(1)</script><!-- hidden -->"))
        assertEquals("a b", AnkiText.plain("<table><tr><td>a</td><td>b</td></tr></table>"))
        assertEquals("é … &unknown; <b>", AnkiText.plain("&#233;&nbsp;&hellip; &unknown; &lt;b&gt;"))
        assertEquals("漢字", AnkiText.plain("<ruby>漢字<rt>かんじ</rt></ruby>"))
    }

    @Test fun templatesRenderSectionsFiltersAndTypeBoxes() {
        val fields = mapOf("A" to "x", "B" to "<br>", "C" to "<b>y</b>", "W" to "漢字[かんじ]")
        val template = "{{#A}}1{{^B}}2{{/B}}{{/A}}{{#B}}3{{/B}}{{hint:C}}{{tts en_US:A}}{{type:A}}{{FrontSide}}{{Missing}}"
        assertEquals("12<b>y</b>x", AnkiText.render(template, fields, showTyped = false))
        assertEquals("12<b>y</b>xx", AnkiText.render(template, fields, showTyped = true))
        assertEquals("漢字|かんじ", AnkiText.render("{{furigana:W}}|{{kana:W}}", fields, showTyped = false))
    }

    @Test fun standardTypesMapToOurs() {
        val plan = mapper.plan(
            collection(
                note(1, 1, "chat<img src=c.jpg>", "<b>cat</b>"),
                note(2, 2, "chien", "dog[sound:d.mp3]", cards = 2),
                note(3, 3, "{{c1::Lima}} is in {{c2::Peru}}", "capital", cards = 2),
            ),
            emptySet(),
        )
        assertEquals(
            listOf(
                PlannedNote("Languages::French", Basic.id, listOf("chat", "cat"), "g1", 1),
                PlannedNote("Languages::French", Reversed.id, listOf("chien", "dog"), "g2", 2),
                PlannedNote("Languages::French", Cloze.id, listOf("{{c1::Lima}} is in {{c2::Peru}}", "capital"), "g3", 2),
            ),
            plan.notes,
        )
        assertEquals(5, plan.cards)
        assertEquals(1, plan.decks)
        assertEquals(1, plan.lostImages)
        assertEquals(2, plan.lostAudio)
        assertEquals(0, plan.lostLayout)
    }

    @Test fun otherTypesFlattenToOneBasicNotePerCard() {
        val plan = mapper.plan(collection(note(1, 4, "漢字[かんじ]", "kanji", "Chinese characters", "[sound:k.mp3]", cards = 2)), emptySet())
        assertEquals(
            listOf(
                PlannedNote("Languages::French", Basic.id, listOf("漢字", "Chinese characters\nkanji"), "g1#0", 1),
                PlannedNote("Languages::French", Basic.id, listOf("Chinese characters", "かんじ"), "g1#1", 1),
            ),
            plan.notes,
        )
        assertEquals(2, plan.lostLayout)
        assertEquals(1, plan.lostAudio)
    }

    @Test fun typeAnswerCardsMapToTyped() {
        val spelling = AnkiModel(
            "Spelling", false, listOf("Prompt", "Word", "Note"),
            listOf(AnkiTemplate("Card 1", "{{Prompt}}<br>{{type:Word}}", "{{FrontSide}}<hr id=answer>{{type:Word}}{{Note}}")),
        )
        val collection = AnkiCollection(
            mapOf(5L to spelling), mapOf(10L to "Spelling"),
            listOf(AnkiNote(1, "g1", 5, listOf("to eat", "<b>manger</b>", "regular -er verb"), "")),
            listOf(AnkiCard(1, 10, 0)),
        )
        val plan = mapper.plan(collection, emptySet())
        assertEquals(listOf(PlannedNote("Spelling", Typed.id, listOf("to eat", "manger", "regular -er verb"), "g1", 1)), plan.notes)
        assertEquals(1, plan.lostLayout)
    }

    @Test fun skipsWhatIsAlreadyHereAndWhatIsEmpty() {
        val plan = mapper.plan(
            collection(
                note(1, 1, "a", "b"),
                note(2, 1, "<img src=only.png>", "b"),
                note(3, 3, "no marks", "", cards = 1),
                note(4, 1, "c", "d"),
                note(4, 1, "c", "d"),
            ),
            setOf("g1"),
        )
        assertEquals(listOf("g4"), plan.notes.map { it.guid })
        assertEquals(2, plan.alreadyHere)
        assertEquals(2, plan.empty)
    }

    @Test fun deckNamesAreCleaned() {
        val plan = mapper.plan(collection(note(1, 1, "a", "b", deck = 11), note(2, 1, "c", "d", deck = 99)), emptySet())
        assertEquals(listOf("Odd::Name", "Imported"), plan.notes.map { it.deckPath })
    }

    private class Journal : ImportJournal {
        val records = mutableListOf<ImportRecord>()
        var file: String? = null
        override suspend fun history() = records.toList()
        override suspend fun record(record: ImportRecord) { records.add(0, record) }
        override suspend fun unfinished() = file
        override suspend fun setUnfinished(file: String?) { this.file = file }
    }

    private object Source : ImportSource {
        override fun files() = listOf(ImportFile("b.apkg", 2), ImportFile("A.apkg", 1), ImportFile("notes.pdf", 3))
        override fun <T> open(name: String, block: (InputStream) -> T): T? = if (name == "gone.apkg") null else block(ByteArray(0).inputStream())
        override fun delete(name: String) = Unit
    }

    private object Clock : TimeSource {
        override fun nowMillis() = 1_000L
        override fun offsetMillis(atMillis: Long) = 0L
    }

    private fun service(repo: ImportStore, journal: Journal, read: PackageRead) =
        ImportService(Source, mapOf("apkg" to PackageReader { _, _ -> read }), repo, journal, planner, Clock)

    private fun readable(collection: AnkiCollection) = PackageRead.Readable(AnkiMapper().drafts(collection))

    @Test fun importingTwiceAddsNothingTheSecondTime() = runBlocking {
        val repo = InMemoryRepository()
        val journal = Journal()
        val service = service(repo, journal, readable(collection(note(1, 2, "chien", "dog", cards = 2), note(2, 1, "a", "b"))))

        val first = (service.plan("A.apkg") as Planned.Ready).plan
        service.run("A.apkg", first, {})
        val decks = repo.decks().associate { it.name to it.id }
        assertEquals(setOf("Languages", "Languages::French"), decks.keys)
        assertEquals(3, repo.cards(decks.values).size)
        assertEquals(listOf(ImportRecord("A.apkg", 1_000, 3)), service.history())
        assertNull(service.unfinished())

        val second = (service.plan("A.apkg") as Planned.Ready).plan
        assertEquals(0, second.cards)
        assertEquals(3, second.alreadyHere)
    }

    @Test fun reportsUnreadableFilesAndListsFilesByName() = runBlocking {
        val repo = InMemoryRepository()
        assertEquals(Planned.NeedsZstd, service(repo, Journal(), PackageRead.NeedsZstd).plan("A.apkg"))
        assertEquals(Planned.Unreadable, service(repo, Journal(), PackageRead.NotAPackage).plan("A.apkg"))
        assertEquals(Planned.Unreadable, service(repo, Journal(), PackageRead.NeedsZstd).plan("gone.apkg"))
        assertEquals(listOf("A.apkg", "b.apkg"), service(repo, Journal(), PackageRead.NeedsZstd).files().map { it.name })
    }

    @Test fun aFailedSaveClearsTheUnfinishedMarkAndAnInterruptedOneKeepsIt() = runBlocking {
        val failing = object : ImportStore {
            override suspend fun guids() = emptySet<String>()
            override suspend fun importNotes(notes: List<PlannedNote>, onProgress: (Int) -> Unit) = throw IOException("disk full")
        }
        val journal = Journal()
        val plan = ImportPlan(emptyList(), 0, 0, 0, 0, 0)
        assertFailsWith<IOException> { service(failing, journal, PackageRead.NotAPackage).run("A.apkg", plan, {}) }
        assertNull(journal.file)
        assertEquals(emptyList(), journal.records)

        val interrupted = object : ImportStore {
            override suspend fun guids() = emptySet<String>()
            override suspend fun importNotes(notes: List<PlannedNote>, onProgress: (Int) -> Unit) =
                throw kotlinx.coroutines.CancellationException("closed")
        }
        assertFailsWith<kotlinx.coroutines.CancellationException> { service(interrupted, journal, PackageRead.NotAPackage).run("A.apkg", plan, {}) }
        assertEquals("A.apkg", journal.file)
    }

    private fun text(name: String, content: String) =
        (TextNotesReader.read(name, content.byteInputStream()) as PackageRead.Readable).drafts.map { it.note }

    @Test fun ownFormatNamesDeckAndTypePerRow() {
        val notes = text(
            "mine.tsv",
            "deck\ttype\tfront\tback\n" +
                "Languages::French\t\tchat\tcat\n" +
                "\treversed\tchien\tdog\n" +
                "Geo\tcloze\t{{c1::Lima}} is in Peru\n" +
                "Geo\ttyped\tle chat\tthe cat\tmasculine\n" +
                "Geo\tMultiple choice\tCapital of Peru?\tLima\t\tQuito\tLa Paz\n" +
                "Geo\tbasic\t\"two\nlines, with \"\"quotes\"\"\"\t<b>kept</b>\n",
        )
        assertEquals(
            listOf(
                Triple("Languages::French", Basic.id, listOf("chat", "cat")),
                Triple("mine", Reversed.id, listOf("chien", "dog")),
                Triple("Geo", Cloze.id, listOf("{{c1::Lima}} is in Peru", "")),
                Triple("Geo", Typed.id, listOf("le chat", "the cat", "masculine")),
                Triple("Geo", "choice", listOf("Capital of Peru?", "Lima", "Quito", "La Paz", "", "", "")),
                Triple("Geo", Basic.id, listOf("two\nlines, with \"quotes\"", "<b>kept</b>")),
            ),
            notes.map { Triple(it.deckPath, it.typeId, it.fields) },
        )
        assertEquals(notes[0].guid, text("other.tsv", "deck\ttype\nLanguages::French\t\tchat\tcat\n")[0].guid)
        assertEquals(6, notes.map { it.guid }.toSet().size)
    }

    @Test fun ankiTextExportUsesItsHeaders() {
        val notes = text(
            "export.txt",
            "#separator:tab\n#html:true\n#guid column:1\n#notetype column:2\n#deck column:3\n#tags column:6\n" +
                "g1\tBasic\tLanguages::French\tchat<br>(m)\t<b>cat</b>\ttag1\n" +
                "g2\tBasic (and reversed card)\tLanguages\tchien\tdog\t\n" +
                "g3\tCloze\tGeo\t{{c1::Lima}} is in Peru\tcapital\t\n" +
                "g4\tVocab\tGeo\tword\treading\t\n",
        )
        assertEquals(
            listOf(
                PlannedNote("Languages::French", Basic.id, listOf("chat\n(m)", "cat"), "g1", 1),
                PlannedNote("Languages", Reversed.id, listOf("chien", "dog"), "g2", 1),
                PlannedNote("Geo", Cloze.id, listOf("{{c1::Lima}} is in Peru", "capital"), "g3", 1),
                PlannedNote("Geo", Basic.id, listOf("word", "reading"), "g4", 1),
            ),
            notes,
        )
    }

    @Test fun plainRowsBecomeBasicNotesInADeckNamedAfterTheFile() {
        assertEquals(
            listOf(PlannedNote("verbs", Basic.id, listOf("manger", "to eat"), text("verbs.txt", "manger\tto eat\n")[0].guid, 1)),
            text("verbs.txt", "manger\tto eat\n\n"),
        )
        assertEquals(PackageRead.NotAPackage, TextNotesReader.read("empty.txt", "\n\n".byteInputStream()))
        assertFailsWith<IOException> { TextNotesReader.read("bad.tsv", "deck\ttype\nA\tflash\tq\ta\n".byteInputStream()) }
    }
}
