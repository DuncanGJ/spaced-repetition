package com.duncanjackson.spacedrepetition

import com.duncanjackson.spacedrepetition.domain.DeckService
import com.duncanjackson.spacedrepetition.domain.DeckStore
import com.duncanjackson.spacedrepetition.domain.DefaultNoteTypes
import com.duncanjackson.spacedrepetition.domain.DefaultSettings
import com.duncanjackson.spacedrepetition.domain.NoteStore
import com.duncanjackson.spacedrepetition.domain.StudyService
import com.duncanjackson.spacedrepetition.domain.SystemTime
import com.duncanjackson.spacedrepetition.domain.TimeSource
import com.duncanjackson.spacedrepetition.domain.importing.AnkiMapper
import com.duncanjackson.spacedrepetition.domain.importing.ImportService
import com.duncanjackson.spacedrepetition.storage.AnkiPackageReader
import com.duncanjackson.spacedrepetition.storage.DataStoreJournal
import com.duncanjackson.spacedrepetition.storage.RoomRepository
import com.duncanjackson.spacedrepetition.storage.ToolManagerSource
import com.duncanjackson.spacedrepetition.storage.SpacedRepetitionDatabase
import com.thelightphone.sdk.SealedLightContext
import com.thelightphone.sdk.buildDatabase
import java.io.File
import kotlin.random.Random

/** Composition root, built once from the first screen's context. */
object SpacedRepetitionGraph {

    class Built(context: SealedLightContext) {
        private val repository = RoomRepository(
            context.buildDatabase(SpacedRepetitionDatabase::class.java, "spaced_repetition.db").dao(),
            DefaultNoteTypes,
        )
        val decks: DeckStore = repository
        val notes: NoteStore = repository
        val time: TimeSource = SystemTime
        val deckService = DeckService(repository, repository)
        val imports = ImportService(
            ToolManagerSource(context.fileShare),
            AnkiPackageReader(File(context.filesDir, "import-work")),
            repository,
            DataStoreJournal(context.dataStore),
            AnkiMapper(DefaultNoteTypes),
            time,
        )
        val study = StudyService(repository, repository, DefaultSettings, time) { lo, hi -> Random.nextInt(lo, hi + 1) }
    }

    @Volatile
    private var built: Built? = null

    fun get(context: SealedLightContext): Built =
        built ?: synchronized(this) { built ?: Built(context).also { built = it } }
}
