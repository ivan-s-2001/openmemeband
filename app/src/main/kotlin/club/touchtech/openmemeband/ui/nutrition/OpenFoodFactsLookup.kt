package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.protocol.nutrition.CatalogFoodDraft
import club.touchtech.openmemeband.protocol.nutrition.FoodLookupGate
import club.touchtech.openmemeband.protocol.nutrition.FoodLookupQuery
import club.touchtech.openmemeband.protocol.nutrition.FoodLookupRequestWindow
import club.touchtech.openmemeband.protocol.nutrition.RecipeEstimate
import club.touchtech.openmemeband.protocol.nutrition.exactRecipeReference
import club.touchtech.openmemeband.protocol.nutrition.foodLookupDraft
import club.touchtech.openmemeband.protocol.nutrition.foodLookupQuery
import club.touchtech.openmemeband.protocol.nutrition.isRussianFoodQuery
import club.touchtech.openmemeband.protocol.nutrition.mergeFoodCatalogs
import club.touchtech.openmemeband.protocol.nutrition.searchReferenceFoods
import club.touchtech.openmemeband.protocol.nutrition.stebiFoodDraft
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal sealed interface FoodLookupResult {
    data class Matches(val foods: List<CatalogFoodDraft>) : FoodLookupResult
    data object Busy : FoodLookupResult
    data object Unavailable : FoodLookupResult
}

/** One deliberate search, one merged result. The historical object name keeps existing callers compatible.
 * OFF handles barcode/packaged products. The independent Stebi reference enriches name search with
 * explicitly per-100-g generic foods. No background requests, login, telemetry or catalogue writes. */
internal object OpenFoodFactsLookup {
    private val gate = FoodLookupGate()
    private val offRate = FoodLookupRequestWindow()
    private const val REFERENCE_TTL = 6 * 60 * 60 * 1_000L
    private const val MAX_BYTES = 1_048_576
    private data class ReferenceCache(val until: Long, val rows: List<CatalogFoodDraft>)
    private val referenceMutex = Mutex()
    private val referenceCache = mutableMapOf<String, ReferenceCache>()
    private val referenceRetry = mutableMapOf<String, Long>()
    private fun now(): Long = System.nanoTime() / 1_000_000

    suspend fun search(term: String, language: String = Locale.getDefault().language): FoodLookupResult = withContext(Dispatchers.IO) {
        val global = foodLookupQuery(term, language) ?: return@withContext FoodLookupResult.Matches(emptyList())
        val started = now()
        if (!gate.enter(started)) return@withContext FoodLookupResult.Busy
        try {
            val russian = isRussianFoodQuery(term, language)
            val locale = if (russian) "ru" else "en"
            if (global.barcode) {
                val result = fetchOff(global, locale)
                return@withContext if (result is FoodLookupResult.Matches)
                    FoodLookupResult.Matches(mergeFoodCatalogs(term, locale, result.foods))
                else result
            }
            supervisorScope {
                val reference = async { fetchReference(term, locale) }
                val packaged = async {
                    if (!russian) fetchOff(global, locale)
                    else {
                        val localQuery = requireNotNull(foodLookupQuery(term, locale, russianMarket = true))
                        val local = fetchOff(localQuery, locale)
                        val complete = (local as? FoodLookupResult.Matches)?.foods.orEmpty().count {
                            listOf(it.kcal, it.protein, it.fat, it.carbs).all { v -> v != null }
                        }
                        if (local == FoodLookupResult.Busy || complete >= 8) local
                        else combineResults(local, fetchOff(global, locale))
                    }
                }
                val merged = combineResults(packaged.await(), reference.await())
                if (merged is FoodLookupResult.Matches)
                    FoodLookupResult.Matches(mergeFoodCatalogs(term, locale, merged.foods))
                else merged
            }
        } finally {
            gate.leave(now())
        }
    }

    private fun combineResults(left: FoodLookupResult, right: FoodLookupResult): FoodLookupResult {
        val foods = (left as? FoodLookupResult.Matches)?.foods.orEmpty() + (right as? FoodLookupResult.Matches)?.foods.orEmpty()
        if (foods.isNotEmpty()) return FoodLookupResult.Matches(foods)
        // Do not falsely claim a food wasn't found when a source could not answer.
        if (left == FoodLookupResult.Busy || right == FoodLookupResult.Busy) return FoodLookupResult.Busy
        if (left == FoodLookupResult.Unavailable || right == FoodLookupResult.Unavailable) return FoodLookupResult.Unavailable
        return FoodLookupResult.Matches(emptyList())
    }

    private fun fetchOff(query: FoodLookupQuery, language: String): FoodLookupResult {
        if (!offRate.enter(now())) return FoodLookupResult.Busy
        return try {
            val response = fetchJson(query.url)
            when {
                response.status == 429 || response.status == 503 -> {
                    offRate.coolDown(now(), response.cooldown)
                    FoodLookupResult.Busy
                }
                response.status == 404 && query.barcode -> FoodLookupResult.Matches(emptyList())
                response.json != null -> FoodLookupResult.Matches(decodeFoodLookup(response.json, query.barcode, language))
                else -> FoodLookupResult.Unavailable
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            FoodLookupResult.Unavailable
        }
    }

    /** Template text is matched against the transient generic reference entirely on this phone. */
    suspend fun recipeEstimates(names: List<String>, language: String = Locale.getDefault().language): Map<String, RecipeEstimate> =
        withContext(Dispatchers.IO) {
            if (names.isEmpty()) return@withContext emptyMap()
            val locale = if (names.any { isRussianFoodQuery(it, language) }) "ru" else "en"
            val rows = (referenceRows(locale) as? FoodLookupResult.Matches)?.foods.orEmpty()
            names.distinct().mapNotNull { name -> exactRecipeReference(rows, name)?.let { name to it } }.toMap()
        }

    private suspend fun fetchReference(term: String, language: String): FoodLookupResult =
        when (val result = referenceRows(language)) {
            is FoodLookupResult.Matches -> FoodLookupResult.Matches(searchReferenceFoods(result.foods, term))
            else -> result
        }

    private suspend fun referenceRows(language: String): FoodLookupResult = referenceMutex.withLock {
        val cached = referenceCache[language]
        if (cached != null && now() < cached.until) return@withLock FoodLookupResult.Matches(cached.rows)
        if (referenceRetry[language]?.let { now() < it } == true) return@withLock FoodLookupResult.Busy
        try {
            // Developer-published open JSON distribution, language only. The query stays on the phone.
            val response = fetchJson("https://stebi.me/$language/atviri-duomenys/kalorijos.json")
            if (response.status == 429 || response.status == 503) {
                referenceRetry[language] = now() + response.cooldown
                return@withLock FoodLookupResult.Busy
            }
            val root = response.json ?: throw IOException("Reference unavailable")
            val rows = decodeStebiLookup(root)
            if (rows.isEmpty()) throw IOException("Reference format changed")
            referenceCache[language] = ReferenceCache(now() + REFERENCE_TTL, rows)
            referenceRetry.remove(language)
            FoodLookupResult.Matches(rows)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            referenceRetry[language] = now() + 60_000L
            FoodLookupResult.Unavailable
        }
    }

    private data class Response(val status: Int, val json: JSONObject? = null, val cooldown: Long = 30_000L)

    private fun fetchJson(url: String): Response {
        val started = now()
        val client = URL(url).openConnection() as HttpURLConnection
        try {
            client.connectTimeout = 5_000
            client.readTimeout = 7_000
            client.instanceFollowRedirects = false
            client.useCaches = false
            client.requestMethod = "GET"
            client.setRequestProperty("Accept", "application/json")
            client.setRequestProperty("User-Agent",
                "OpenMemeBand-Nutrition/${BuildConfig.VERSION_NAME} (https://github.com/ivan-s-2001/openmemeband)")
            val status = client.responseCode
            if (status !in 200..299) {
                val cooldown = (client.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(10, 86_400) ?: 30L) * 1_000
                return Response(status, cooldown = cooldown)
            }
            if (client.contentLengthLong > MAX_BYTES) throw IOException("lookup response too large")
            return client.inputStream.use { stream ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8_192)
                while (true) {
                    if (now() - started > 12_000) throw IOException("lookup timeout")
                    val n = stream.read(buffer)
                    if (n < 0) break
                    if (out.size() + n > MAX_BYTES) throw IOException("lookup response too large")
                    out.write(buffer, 0, n)
                }
                Response(status, JSONObject(out.toString(Charsets.UTF_8.name())))
            }
        } finally {
            client.disconnect()
        }
    }
}

private fun JSONObject.fields(): Map<String, Any?> = keys().asSequence().associateWith { key -> opt(key).takeUnless { it === JSONObject.NULL } }

private fun JSONObject.tags(key: String): List<String> = optJSONArray(key)?.let { array ->
    (0 until minOf(array.length(), 250)).mapNotNull { array.opt(it) as? String }
}.orEmpty()

/** A thin JSON boundary; the optional value/units policy is tested in the shared model module. */
internal fun decodeFoodLookup(root: JSONObject, barcode: Boolean, language: String): List<CatalogFoodDraft> {
    val products = if (barcode) {
        if (root.optInt("status", 0) != 1) emptyList() else listOfNotNull(root.optJSONObject("product"))
    } else {
        val array = root.optJSONArray("products") ?: return emptyList()
        (0 until minOf(array.length(), 20)).mapNotNull(array::optJSONObject)
    }
    return products.mapNotNull { item ->
        foodLookupDraft(item.fields(), item.optJSONObject("nutriments")?.fields().orEmpty(),
            item.tags("categories_tags"), language, item.tags("countries_tags"))
    }
}

internal fun decodeStebiLookup(root: JSONObject): List<CatalogFoodDraft> {
    if (root.optString("source") != "stebi.me" || root.optString("unit") != "per 100 g" ||
        root.optString("license") != "CC BY 4.0") return emptyList()
    val array = root.optJSONArray("rows") ?: return emptyList()
    return (0 until minOf(array.length(), 2_000)).mapNotNull { index -> array.optJSONObject(index)?.fields()?.let(::stebiFoodDraft) }
}
