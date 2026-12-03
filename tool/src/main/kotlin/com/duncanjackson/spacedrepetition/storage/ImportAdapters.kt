package com.duncanjackson.spacedrepetition.storage

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.duncanjackson.spacedrepetition.domain.importing.ImportFile
import com.duncanjackson.spacedrepetition.domain.importing.ImportJournal
import com.duncanjackson.spacedrepetition.domain.importing.ImportRecord
import com.duncanjackson.spacedrepetition.domain.importing.ImportSource
import com.thelightphone.sdk.LightFileShare
import kotlinx.coroutines.flow.first
import java.io.InputStream

/** Files the user uploaded through the Tool Manager. */
class ToolManagerSource(private val share: LightFileShare) : ImportSource {
    override fun files(): List<ImportFile> = share.list()
        .filter { it.isFile && !it.name.startsWith(".") && it.name.substringAfterLast('.').lowercase() in EXTENSIONS }
        .map { ImportFile(it.name, it.lastModified.toEpochMilliseconds()) }

    override fun <T> open(name: String, block: (InputStream) -> T): T? = share.readStream(name, block)

    override fun delete(name: String) {
        share.delete(name)
    }

    private companion object {
        val EXTENSIONS = setOf("apkg", "colpkg")
    }
}

class DataStoreJournal(private val store: DataStore<Preferences>) : ImportJournal {
    override suspend fun history(): List<ImportRecord> =
        store.data.first()[HISTORY].orEmpty().lines().mapNotNull { line ->
            val parts = line.split('\t', limit = 3)
            if (parts.size < 3) null else ImportRecord(parts[2], parts[0].toLongOrNull() ?: 0, parts[1].toIntOrNull() ?: 0)
        }

    override suspend fun record(record: ImportRecord) {
        val line = "${record.atMillis}\t${record.cards}\t${record.file.replace('\t', ' ').replace('\n', ' ')}"
        store.edit { it[HISTORY] = (listOf(line) + it[HISTORY].orEmpty().lines()).filter(String::isNotEmpty).take(KEPT).joinToString("\n") }
    }

    override suspend fun unfinished(): String? = store.data.first()[UNFINISHED]

    override suspend fun setUnfinished(file: String?) {
        store.edit { if (file == null) it.remove(UNFINISHED) else it[UNFINISHED] = file }
    }

    private companion object {
        val HISTORY = stringPreferencesKey("import_history")
        val UNFINISHED = stringPreferencesKey("import_unfinished")
        const val KEPT = 20
    }
}
