package com.duncanjackson.spacedrepetition.storage

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import com.duncanjackson.spacedrepetition.domain.importing.AnkiCard
import com.duncanjackson.spacedrepetition.domain.importing.AnkiCollection
import com.duncanjackson.spacedrepetition.domain.importing.AnkiMapper
import com.duncanjackson.spacedrepetition.domain.importing.AnkiModel
import com.duncanjackson.spacedrepetition.domain.importing.AnkiNote
import com.duncanjackson.spacedrepetition.domain.importing.AnkiTemplate
import com.duncanjackson.spacedrepetition.domain.importing.PackageRead
import com.duncanjackson.spacedrepetition.domain.importing.PackageReader
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Reads `.apkg` and `.colpkg` files that carry a `collection.anki21` or `collection.anki2` database.
 * Only that one member is unpacked, into [workDir], and it is removed afterwards. Media is never unpacked.
 */
class AnkiPackageReader(private val workDir: File, private val mapper: AnkiMapper) : PackageReader {

    override fun read(name: String, input: InputStream): PackageRead {
        workDir.deleteRecursively()
        workDir.mkdirs()
        try {
            val found = unpack(input)
            // A package with the zstd collection keeps the older names only as a stub that says to update Anki.
            if (ZSTD in found) return PackageRead.NeedsZstd
            val member = LEGACY.firstOrNull { it in found } ?: return PackageRead.NotAPackage
            return PackageRead.Readable(mapper.drafts(readCollection(File(workDir, member))))
        } catch (e: SQLiteException) {
            throw IOException(e)
        } catch (e: IllegalArgumentException) {
            throw IOException(e)
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun unpack(input: InputStream): Set<String> {
        val found = mutableSetOf<String>()
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                when (entry.name) {
                    ZSTD -> found += ZSTD
                    in LEGACY -> {
                        File(workDir, entry.name).outputStream().use { out -> copyCapped(zip, out) }
                        found += entry.name
                    }
                }
            }
        }
        return found
    }

    /** The size in a zip header can lie, so the cap counts the bytes written. */
    private fun copyCapped(from: InputStream, to: java.io.OutputStream) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = from.read(buffer)
            if (n < 0) return
            total += n
            if (total > MAX_COLLECTION_BYTES) throw IOException("Collection is larger than $MAX_COLLECTION_BYTES bytes")
            to.write(buffer, 0, n)
        }
    }

    private fun readCollection(file: File): AnkiCollection {
        val flags = SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        SQLiteDatabase.openDatabase(file.path, null, flags).use { db ->
            val (models, decks) = db.rawQuery("SELECT models, decks FROM col", null).use { c ->
                if (!c.moveToFirst()) throw IOException("Collection has no col row")
                models(c.getString(0)) to decks(c.getString(1))
            }
            val notes = db.rawQuery("SELECT id, guid, mid, flds, tags FROM notes ORDER BY id", null).use { c ->
                buildList {
                    while (c.moveToNext()) {
                        add(AnkiNote(c.getLong(0), c.getString(1).orEmpty(), c.getLong(2), c.getString(3).orEmpty().split('\u001f'), c.getString(4).orEmpty()))
                    }
                }
            }
            val cards = db.rawQuery("SELECT nid, did, odid, ord FROM cards ORDER BY nid, ord", null).use { c ->
                buildList {
                    // A card in a filtered deck belongs to its original deck.
                    while (c.moveToNext()) add(AnkiCard(c.getLong(0), c.getLong(2).takeIf { it != 0L } ?: c.getLong(1), c.getInt(3)))
                }
            }
            return AnkiCollection(models, decks, notes, cards)
        }
    }

    private fun models(json: String): Map<Long, AnkiModel> =
        Json.parseToJsonElement(json).jsonObject.entries.mapNotNull { (id, element) ->
            val m = element.jsonObject
            val key = id.toLongOrNull() ?: return@mapNotNull null
            key to AnkiModel(
                name = m.text("name"),
                isCloze = m["type"]?.jsonPrimitive?.int == 1,
                fields = m.ordered("flds").map { it.text("name") },
                templates = m.ordered("tmpls").map { AnkiTemplate(it.text("name"), it.text("qfmt"), it.text("afmt")) },
            )
        }.toMap()

    private fun decks(json: String): Map<Long, String> =
        Json.parseToJsonElement(json).jsonObject.entries.mapNotNull { (id, element) ->
            id.toLongOrNull()?.let { it to element.jsonObject.text("name") }
        }.toMap()

    private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.content.orEmpty()

    private fun JsonObject.ordered(key: String): List<JsonObject> =
        this[key]?.jsonArray.orEmpty().map { it.jsonObject }.sortedBy { it["ord"]?.jsonPrimitive?.int ?: 0 }

    private companion object {
        const val ZSTD = "collection.anki21b"
        val LEGACY = listOf("collection.anki21", "collection.anki2")
        const val MAX_COLLECTION_BYTES = 1L shl 30
    }
}
