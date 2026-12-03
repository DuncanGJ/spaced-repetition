package com.duncanjackson.spacedrepetition.domain.importing

import com.duncanjackson.spacedrepetition.domain.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream

data class ImportFile(val name: String, val modifiedMillis: Long)

/** Where importable files come from. The Tool Manager's shared folder is the only source today. */
interface ImportSource {
    fun files(): List<ImportFile>

    /** Runs [block] on the file's bytes, or returns null when the file is gone. */
    fun <T> open(name: String, block: (InputStream) -> T): T?
    fun delete(name: String)
}

sealed interface PackageRead {
    data class Readable(val drafts: List<ImportDraft>) : PackageRead

    /** The package only carries Anki's zstd-compressed collection. */
    data object NeedsZstd : PackageRead
    data object NotAPackage : PackageRead
}

fun interface PackageReader {
    /** [name] is the file name. Throws [java.io.IOException] on a damaged file. */
    fun read(name: String, input: InputStream): PackageRead
}

interface ImportStore {
    suspend fun guids(): Set<String>

    /**
     * Saves every note with its cards and any missing decks in one transaction: all of it or none.
     * [onProgress] gets the number of notes saved so far.
     */
    suspend fun importNotes(notes: List<PlannedNote>, onProgress: (Int) -> Unit)
}

data class ImportRecord(val file: String, val atMillis: Long, val cards: Int)

interface ImportJournal {
    /** Newest first. */
    suspend fun history(): List<ImportRecord>
    suspend fun record(record: ImportRecord)

    /** The file of an import that started and was never seen to end, or null. */
    suspend fun unfinished(): String?
    suspend fun setUnfinished(file: String?)
}

sealed interface Planned {
    data class Ready(val plan: ImportPlan) : Planned
    data object NeedsZstd : Planned
    data object Unreadable : Planned
}

class ImportService(
    private val source: ImportSource,
    /** Lower-case file extension to the reader for it. */
    private val readers: Map<String, PackageReader>,
    private val store: ImportStore,
    private val journal: ImportJournal,
    private val planner: ImportPlanner,
    private val time: TimeSource,
) {
    private fun reader(file: String) = readers[file.substringAfterLast('.', "").lowercase()]

    fun files(): List<ImportFile> = source.files().filter { reader(it.name) != null }.sortedBy { it.name.lowercase() }

    suspend fun history() = journal.history()

    /** Reads [file] and works out what importing it would do. Saves nothing. */
    suspend fun plan(file: String): Planned {
        val reader = reader(file) ?: return Planned.Unreadable
        val read = withContext(Dispatchers.IO) { source.open(file) { reader.read(file, it) } }
        return when (read) {
            is PackageRead.Readable -> {
                val existing = store.guids()
                Planned.Ready(withContext(Dispatchers.Default) { planner.plan(read.drafts, existing) })
            }
            PackageRead.NeedsZstd -> Planned.NeedsZstd
            PackageRead.NotAPackage, null -> Planned.Unreadable
        }
    }

    /**
     * Saves [plan]. A failure saves nothing and is rethrown. If the caller is cancelled or the tool is
     * closed part-way, nothing is saved and [unfinished] names the file until [clearUnfinished].
     */
    suspend fun run(file: String, plan: ImportPlan, onProgress: (Int) -> Unit) {
        journal.setUnfinished(file)
        try {
            store.importNotes(plan.notes, onProgress)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            journal.setUnfinished(null)
            throw e
        }
        journal.record(ImportRecord(file, time.nowMillis(), plan.cards))
        journal.setUnfinished(null)
    }

    suspend fun unfinished() = journal.unfinished()
    suspend fun clearUnfinished() = journal.setUnfinished(null)
    fun delete(file: String) = source.delete(file)
}
