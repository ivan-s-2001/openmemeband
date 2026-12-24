package club.touchtech.openmemeband.ui.nutrition

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import club.touchtech.openmemeband.protocol.nutrition.CatalogFoodDraft
import club.touchtech.openmemeband.protocol.nutrition.foodLookupDraft
import club.touchtech.openmemeband.protocol.nutrition.isFoodLookupBarcode
import club.touchtech.openmemeband.protocol.nutrition.isPartialFoodLookupBarcode
import club.touchtech.openmemeband.protocol.nutrition.lookupBarcodeKey
import club.touchtech.openmemeband.protocol.nutrition.mergeFoodCatalogs
import club.touchtech.openmemeband.protocol.nutrition.shortFoodTypoAlternatives
import java.io.File
import java.io.FileOutputStream
import java.io.SequenceInputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.GZIPInputStream
import org.json.JSONObject

/** The independent ODbL snapshot is never imported into the user's editable/synced food DB.
 * Lazy extraction happens on the first offline lookup, not on application startup. */
internal class OfflinePackagedFoods(context: Context) {
    private val app = context.applicationContext

    @Volatile private var opened: SQLiteDatabase? = null
    private val openLock = Any()

    private fun database(): SQLiteDatabase = opened ?: synchronized(openLock) {
        opened ?: run {
            val assets = app.assets
            val manifest = JSONObject(assets.open("food_catalog/manifest.json").bufferedReader().use { it.readText() })
            val sha = manifest.getString("sha256")
            require(sha.matches(Regex("[a-f0-9]{64}")))
            val bytes = manifest.getLong("databaseBytes")
            require(bytes in 1..100_000_000L)
            val directory = File(app.noBackupFilesDir, "off_catalog").apply { mkdirs() }
            val file = File(directory, "$sha.sqlite")
            // Only once when this process opens a catalog. Detect same-size corruption too.
            val intact = file.isFile && file.length() == bytes && runCatching {
                val digest = MessageDigest.getInstance("SHA-256")
                DigestInputStream(file.inputStream().buffered(), digest).use { input ->
                    val buffer = ByteArray(32 * 1024)
                    while (input.read(buffer) != -1) Unit
                }
                digest.digest().joinToString("") { "%02x".format(it) } == sha
            }.getOrDefault(false)
            if (!intact) {
                val temporary = File(directory, "$sha.tmp")
                try {
                    val parts = manifest.getJSONArray("parts")
                    require(parts.length() in 1..100)
                    // SequenceInputStream opens at most one compressed segment at a time.
                    val streams = object : java.util.Enumeration<java.io.InputStream> {
                        private var index = 0
                        override fun hasMoreElements() = index < parts.length()
                        override fun nextElement(): java.io.InputStream {
                            val name = parts.getString(index++)
                            require(name.matches(Regex("part-[0-9]{2}\\.bin")))
                            return assets.open("food_catalog/$name")
                        }
                    }
                    val digest = MessageDigest.getInstance("SHA-256")
                    GZIPInputStream(SequenceInputStream(streams)).use { zip ->
                        DigestInputStream(zip, digest).use { input ->
                            FileOutputStream(temporary).use { output ->
                                val buffer = ByteArray(64 * 1024)
                                var copied = 0L
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    copied += count
                                    check(copied <= bytes)
                                    output.write(buffer, 0, count)
                                }
                                check(copied == bytes)
                                output.fd.sync()
                            }
                        }
                    }
                    check(digest.digest().joinToString("") { "%02x".format(it) } == sha)
                    java.nio.file.Files.move(temporary.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                } finally {
                    temporary.delete()
                }
            }
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS).also { db ->
                // Keep only this app version's independent snapshot. User data is elsewhere.
                directory.listFiles()?.filter { it != file && it.name.matches(Regex("[a-f0-9]{64}\\.sqlite")) }?.forEach { it.delete() }
                opened = db
            }
        }
    }

    fun warmUp() { runCatching { database() } }

    /** FTS prefix candidate query, backed by an indexed trigram fallback for typos/interior
     * fragments. The existing common ranker is the only authority for final label/barcode matches. */
    fun search(term: String, language: String): List<CatalogFoodDraft> {
        val query = term.trim()
        if (query.length !in 3..120) return emptyList()
        return runCatching {
            val db = database()
            val found = LinkedHashMap<String, CatalogFoodDraft>()
            fun read(sql: String, args: Array<String>) {
                db.rawQuery(sql, args).use { cursor ->
                    while (cursor.moveToNext()) cursor.draft(language)?.let { draft -> found.putIfAbsent(lookupBarcodeKey(requireNotNull(draft.barcode)), draft) }
                }
            }
            if (isFoodLookupBarcode(query)) {
                read("SELECT p.* FROM products p WHERE gtin = ?", arrayOf(lookupBarcodeKey(query)))
            } else if (query.all(Char::isDigit)) {
                if (isPartialFoodLookupBarcode(query)) read("SELECT p.* FROM products p WHERE code >= ? AND code < ? ORDER BY code LIMIT 100",
                    arrayOf(query, query + ":"))
            } else {
                val words = Regex("[\\p{L}\\p{N}]+").findAll(query.lowercase(Locale.ROOT).replace('ё', 'е'))
                    .map { it.value }.take(12).toList()
                if (words.isEmpty()) return emptyList()
                val prefix = words.joinToString(" ") { "$it*" }
                read("SELECT p.* FROM search s JOIN products p ON p.id=s.docid WHERE s.label MATCH ? ORDER BY (p.kcal IS NOT NULL AND p.protein IS NOT NULL AND p.fat IS NOT NULL AND p.carbs IS NOT NULL) DESC, p.market_ru DESC, length(p.name), p.id LIMIT 160", arrayOf(prefix))
                // Exactly three letters can be misspelt by swapping adjacent letters, leaving
                // no shared trigram. Use bounded exact FTS alternatives; final ranking is unchanged.
                if (found.size < 60) {
                    for ((index, word) in words.withIndex().filter { it.value.length == 3 }.take(3)) {
                        for (alternative in shortFoodTypoAlternatives(word)) {
                            val corrected = words.mapIndexed { i, token -> if (i == index) alternative else "$token*" }.joinToString(" ")
                            read("SELECT p.* FROM search s JOIN products p ON p.id=s.docid WHERE s.label MATCH ? ORDER BY (p.kcal IS NOT NULL AND p.protein IS NOT NULL AND p.fat IS NOT NULL AND p.carbs IS NOT NULL) DESC, p.market_ru DESC, length(p.name), p.id LIMIT 40", arrayOf(corrected))
                        }
                    }
                }
                // Include candidates even when the exact prefix returns a few unrelated labels.
                if (found.size < 60) {
                    val grams = words.filter { it.length >= 3 && it.all(Char::isLetter) }.flatMap { it.windowed(3) }.distinct().take(40)
                    if (grams.isNotEmpty()) {
                        val placeholders = List(grams.size) { "?" }.joinToString(",")
                        read("SELECT p.* FROM (SELECT id, count(*) hits FROM gram WHERE token IN ($placeholders) GROUP BY id ORDER BY hits DESC, id LIMIT 200) g JOIN products p ON p.id=g.id", grams.toTypedArray())
                    }
                }
            }
            mergeFoodCatalogs(query, language, found.values.toList())
        }.getOrDefault(emptyList())
    }

    private fun Cursor.draft(language: String): CatalogFoodDraft? {
        fun text(column: String): String? = getColumnIndexOrThrow(column).let { if (isNull(it)) null else getString(it) }
        fun number(column: String): Double? = getColumnIndexOrThrow(column).let { if (isNull(it)) null else getDouble(it) }
        val fields = mapOf("code" to text("code"), "product_name" to text("name"), "brands" to text("brand"),
            "quantity" to text("quantity"), "serving_size" to text("serving_size"),
            "product_quantity_unit" to text("product_unit"), "serving_quantity_unit" to text("serving_unit"),
            "no_nutrition_data" to (number("no_nutrition") == 1.0))
        val nutrients = mapOf("energy-kcal_100g" to number("kcal"), "energy-kj_100g" to number("kj"),
            "proteins_100g" to number("protein"), "fat_100g" to number("fat"), "carbohydrates_100g" to number("carbs"),
            "fiber_100g" to number("fiber"), "polyols_100g" to number("polyols"), "alcohol_100g" to number("alcohol"),
            "sugars_100g" to number("sugars"), "salt_100g" to number("salt"), "saturated-fat_100g" to number("saturated_fat"))
        val markets = if (number("market_ru") == 1.0) listOf("en:russia") else emptyList()
        return foodLookupDraft(fields, nutrients, text("categories").orEmpty().split(","), language, markets)
            ?.takeIf { it.barcode != null }
    }
}
