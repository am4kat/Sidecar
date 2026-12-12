package com.aistudio.pantrycards.fixture.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class PantryCard(
    val id: String,
    val title: String,
    val quantity: String,
    val category: String,
    val updatedAtMillis: Long,
    val aisleNote: String? = null,
    val extraFields: Map<String, String> = emptyMap(),
)

data class PantryPreferences(
    val compactLayout: Boolean = false,
    val sortAscending: Boolean = true,
    val extraPrefs: Map<String, String> = emptyMap(),
)

data class PantryStoreData(
    val schemaVersion: Int,
    val hasSeededBaseline: Boolean,
    val cards: List<PantryCard>,
    val preferences: PantryPreferences,
    val extraRootFields: Map<String, String> = emptyMap(),
)

sealed interface StoreLoadResult {
    data class Ready(val data: PantryStoreData) : StoreLoadResult
    data class Corrupted(val rawPreview: String, val reason: String) : StoreLoadResult
}

/**
 * Atomic, corruption-safe app-private JSON store shared across v10 -> v11 -> v12 upgrades.
 *
 * Guarantees:
 * - Writes via `.tmp` + `FileDescriptor.sync()` + atomic move so interrupted writes never corrupt the primary file.
 * - Preserves unknown JSON fields (`extraFields`, `extraPrefs`, `extraRootFields`) and `v11` `aisleNote` across `v12` edits/saves.
 * - Never reseeds an intentionally emptied collection once `hasSeededBaseline = true`.
 * - Never silently overwrites malformed JSON; surfaces [StoreLoadResult.Corrupted] until explicit recovery.
 */
class AtomicPantryStore(
    private val directory: File,
    private val fileName: String = "pantry_cards_store.json",
) {
    private val primaryFile: File get() = File(directory, fileName)
    private val tempFile: File get() = File(directory, "$fileName.tmp")
    private val corruptBackupFile: File get() = File(directory, "$fileName.corrupt")

    fun loadOrInitialize(nowMillis: Long = System.currentTimeMillis()): StoreLoadResult {
        if (!directory.exists()) {
            directory.mkdirs()
        }

        if (!primaryFile.exists()) {
            val initial = PantryStoreData(
                schemaVersion = 1,
                hasSeededBaseline = true,
                cards = defaultSeedCards(nowMillis),
                preferences = PantryPreferences(),
            )
            saveAtomically(initial)
            return StoreLoadResult.Ready(initial)
        }

        val raw = primaryFile.readText(StandardCharsets.UTF_8)
        return parseStoreJson(raw)
    }

    fun saveAtomically(data: PantryStoreData) {
        if (!directory.exists()) {
            directory.mkdirs()
        }
        val payload = encodeStoreJson(data).toString(2).toByteArray(StandardCharsets.UTF_8)
        FileOutputStream(tempFile).use { fos ->
            fos.write(payload)
            fos.flush()
            fos.fd.sync()
        }
        try {
            Files.move(
                tempFile.toPath(),
                primaryFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                tempFile.toPath(),
                primaryFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    fun archiveCorruptAndReset(nowMillis: Long = System.currentTimeMillis()): PantryStoreData {
        if (primaryFile.exists()) {
            primaryFile.copyTo(corruptBackupFile, overwrite = true)
            primaryFile.delete()
        }
        val fresh = PantryStoreData(
            schemaVersion = 1,
            hasSeededBaseline = true,
            cards = defaultSeedCards(nowMillis),
            preferences = PantryPreferences(),
        )
        saveAtomically(fresh)
        return fresh
    }

    fun readRawFileText(): String? = if (primaryFile.exists()) primaryFile.readText(StandardCharsets.UTF_8) else null

    fun corruptBackupExists(): Boolean = corruptBackupFile.exists()

    private fun parseStoreJson(raw: String): StoreLoadResult {
        if (raw.isBlank()) {
            return StoreLoadResult.Corrupted("", "Store file is empty (0 bytes or whitespace).")
        }
        return try {
            val root = JSONObject(raw)
            if (!root.has("cards") || !root.has("hasSeededBaseline")) {
                return StoreLoadResult.Corrupted(
                    rawPreview = raw.take(240),
                    reason = "Missing required 'cards' or 'hasSeededBaseline' keys.",
                )
            }
            val schemaVersion = root.optInt("schemaVersion", 1)
            val hasSeeded = root.getBoolean("hasSeededBaseline")
            val cardsArr = root.getJSONArray("cards")
            val parsedCards = buildList {
                for (i in 0 until cardsArr.length()) {
                    val obj = cardsArr.getJSONObject(i)
                    val extra = linkedMapOf<String, String>()
                    val knownCardKeys = setOf("id", "title", "quantity", "category", "updatedAtMillis", "aisleNote")
                    obj.keys().forEach { key ->
                        if (key !in knownCardKeys && !obj.isNull(key)) {
                            extra[key] = obj.get(key).toString()
                        }
                    }
                    add(
                        PantryCard(
                            id = obj.getString("id"),
                            title = obj.getString("title"),
                            quantity = obj.getString("quantity"),
                            category = obj.getString("category"),
                            updatedAtMillis = obj.optLong("updatedAtMillis", 0L),
                            aisleNote = if (obj.has("aisleNote") && !obj.isNull("aisleNote")) {
                                obj.getString("aisleNote")
                            } else {
                                null
                            },
                            extraFields = extra,
                        )
                    )
                }
            }

            val prefsObj = root.optJSONObject("preferences") ?: JSONObject()
            val extraPrefs = linkedMapOf<String, String>()
            val knownPrefKeys = setOf("compactLayout", "sortAscending")
            prefsObj.keys().forEach { key ->
                if (key !in knownPrefKeys && !prefsObj.isNull(key)) {
                    extraPrefs[key] = prefsObj.get(key).toString()
                }
            }
            val prefs = PantryPreferences(
                compactLayout = prefsObj.optBoolean("compactLayout", false),
                sortAscending = prefsObj.optBoolean("sortAscending", true),
                extraPrefs = extraPrefs,
            )

            val extraRoot = linkedMapOf<String, String>()
            val knownRootKeys = setOf("schemaVersion", "hasSeededBaseline", "cards", "preferences")
            root.keys().forEach { key ->
                if (key !in knownRootKeys && !root.isNull(key)) {
                    extraRoot[key] = root.get(key).toString()
                }
            }

            StoreLoadResult.Ready(
                PantryStoreData(
                    schemaVersion = schemaVersion,
                    hasSeededBaseline = hasSeeded,
                    cards = parsedCards,
                    preferences = prefs,
                    extraRootFields = extraRoot,
                )
            )
        } catch (t: Throwable) {
            StoreLoadResult.Corrupted(
                rawPreview = raw.take(240),
                reason = t.message ?: "Malformed JSON syntax.",
            )
        }
    }

    private fun encodeStoreJson(data: PantryStoreData): JSONObject {
        val root = JSONObject()
        root.put("schemaVersion", data.schemaVersion)
        root.put("hasSeededBaseline", data.hasSeededBaseline)
        data.extraRootFields.forEach { (k, v) -> root.put(k, v) }

        val cardsArr = JSONArray()
        data.cards.forEach { card ->
            val obj = JSONObject()
            obj.put("id", card.id)
            obj.put("title", card.title)
            obj.put("quantity", card.quantity)
            obj.put("category", card.category)
            obj.put("updatedAtMillis", card.updatedAtMillis)
            if (card.aisleNote != null) {
                obj.put("aisleNote", card.aisleNote)
            }
            card.extraFields.forEach { (k, v) -> obj.put(k, v) }
            cardsArr.put(obj)
        }
        root.put("cards", cardsArr)

        val prefsObj = JSONObject()
        prefsObj.put("compactLayout", data.preferences.compactLayout)
        prefsObj.put("sortAscending", data.preferences.sortAscending)
        data.preferences.extraPrefs.forEach { (k, v) -> prefsObj.put(k, v) }
        root.put("preferences", prefsObj)

        return root
    }

    companion object {
        fun defaultSeedCards(nowMillis: Long): List<PantryCard> = listOf(
            PantryCard(
                id = "card-1",
                title = "Rolled Oats",
                quantity = "2 jars",
                category = "Dry Goods",
                updatedAtMillis = nowMillis,
            ),
            PantryCard(
                id = "card-2",
                title = "San Marzano Tomatoes",
                quantity = "4 tins",
                category = "Canned",
                updatedAtMillis = nowMillis,
            ),
            PantryCard(
                id = "card-3",
                title = "Olive Oil (Cold Press)",
                quantity = "1 bottle",
                category = "Oils",
                updatedAtMillis = nowMillis,
            ),
        )
    }
}
