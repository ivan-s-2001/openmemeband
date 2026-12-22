package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.protocol.nutrition.CatalogFoodDraft
import club.touchtech.openmemeband.protocol.nutrition.FoodLookupCache
import club.touchtech.openmemeband.protocol.nutrition.FoodLookupCacheKey
import club.touchtech.openmemeband.protocol.nutrition.FoodLookupQuery
import club.touchtech.openmemeband.protocol.nutrition.FoodLookupRequestWindow
import club.touchtech.openmemeband.protocol.nutrition.RecipeEstimate
import club.touchtech.openmemeband.protocol.nutrition.exactRecipeReference
import club.touchtech.openmemeband.protocol.nutrition.foodLookupCacheKey
import club.touchtech.openmemeband.protocol.nutrition.foodLookupDraft
import club.touchtech.openmemeband.protocol.nutrition.foodLookupQuery
import club.touchtech.openmemeband.protocol.nutrition.foodRetryAfterMillis
import club.touchtech.openmemeband.protocol.nutrition.isRussianFoodQuery
import club.touchtech.openmemeband.protocol.nutrition.lookupBarcodeKey
import club.touchtech.openmemeband.protocol.nutrition.mergeFoodCatalogs
import club.touchtech.openmemeband.protocol.nutrition.searchReferenceFoods
import club.touchtech.openmemeband.protocol.nutrition.stebiFoodDraft
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal sealed interface FoodLookupResult {
    /** Results remain useful while a second catalogue is temporarily unavailable. */
    data class Matches(
        val foods: List<CatalogFoodDraft>,
        val incomplete: Boolean = false,
        val retryAfterMs: Long? = null,
    ) : FoodLookupResult
    data class Throttled(val retryAfterMs: Long) : FoodLookupResult

    // Kept for older callers, but local contention is no longer surfaced as Busy.
    data object Busy : FoodLookupResult
    data object Unavailable : FoodLookupResult
}

/** One active transport per identity. Cancelling one caller does not cancel other waiters;
 * once the last caller disappears the flight is cancelled, including a queued quota delay. */
internal class FoodLookupFlights<K, V>(
    private val workerScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private class Flight<V>(val task: Deferred<V>, var waiters: Int)
    private val lock = Mutex()
    private val running = mutableMapOf<K, Flight<V>>()

    suspend fun load(key: K, loader: suspend () -> V): V {
        val flight = lock.withLock {
            running[key]?.also { it.waiters++ } ?: Flight(workerScope.async(start = CoroutineStart.LAZY) { loader() }, 1)
                .also { running[key] = it }
        }
        try {
            return flight.task.await()
        } finally {
            withContext(NonCancellable) {
                lock.withLock {
                    if (--flight.waiters == 0 && running[key] === flight) {
                        running.remove(key)
                        flight.task.cancel()
                    }
                }
            }
        }
    }
}

/** User-triggered searches share endpoint results in RAM. The two OFF quotas are independently
 * observed; cached results and the generic reference never spend them. No background requests,
 * login, diary/profile transmission or catalogue writes. */
internal object OpenFoodFactsLookup {
    private val offSearchRate = FoodLookupRequestWindow(maximum = 10)
    private val offBarcodeRate = FoodLookupRequestWindow(maximum = 15)
    private val offTransport = Semaphore(2)
    private val endpointCache = FoodLookupCache<FoodLookupCacheKey, FoodLookupResult.Matches>()
    private val flights = FoodLookupFlights<FoodLookupCacheKey, FoodLookupResult>()
    private const val REFERENCE_TTL = 6 * 60 * 60 * 1_000L
    private const val MAX_QUOTA_WAIT = 2_500L
    private const val MAX_BYTES = 1_048_576
    private data class ReferenceCache(val until: Long, val rows: List<CatalogFoodDraft>)
    private data class ReferenceRetry(val until: Long, val throttled: Boolean)
    private val referenceFlights = FoodLookupFlights<String, FoodLookupResult>()
    private val referenceCache = ConcurrentHashMap<String, ReferenceCache>()
    private val referenceRetry = ConcurrentHashMap<String, ReferenceRetry>()
    private fun now(): Long = System.nanoTime() / 1_000_000

    /** Instant positive results; caller may show these before network loading. */
    fun cachedSearch(term: String, language: String = Locale.getDefault().language): FoodLookupResult.Matches? {
        val global = foodLookupCacheKey(term, language) ?: return null
        val barcode = foodLookupQuery(term, language)?.barcode == true
        val cached = endpointCache.get(global, now())?.foods.orEmpty()
        if (barcode) return cached.takeIf { it.isNotEmpty() }?.let {
            FoodLookupResult.Matches(mergeFoodCatalogs(term, global.language, it), incomplete = true)
        }
        val regional = if (global.language == "ru") foodLookupCacheKey(term, language, russianMarket = true)
            ?.let { endpointCache.get(it, now())?.foods }.orEmpty() else emptyList()
        val reference = referenceCache[global.language]?.takeIf { now() < it.until }
            ?.let { searchReferenceFoods(it.rows, term) }.orEmpty()
        val merged = mergeFoodCatalogs(term, global.language, cached + regional + reference)
        return merged.takeIf { it.isNotEmpty() }?.let { FoodLookupResult.Matches(it, incomplete = true) }
    }

    /** onPartial runs in the caller's coroutine context (normally UI); a cancelled caller never
     * receives a later result from an old query. Debounce locally, and submit only deliberately:
     * OFF's terms prohibit search-as-you-type traffic. */
    suspend fun search(term: String, language: String = Locale.getDefault().language,
        onPartial: (FoodLookupResult.Matches) -> Unit = {}): FoodLookupResult {
        val global = foodLookupQuery(term, language) ?: return FoodLookupResult.Matches(emptyList())
        val russian = isRussianFoodQuery(term, language)
        val locale = if (russian) "ru" else "en"
        if (global.barcode) {
            val result = fetchOff(term, global, locale)
            return if (result is FoodLookupResult.Matches)
                result.copy(foods = mergeFoodCatalogs(term, locale, result.foods))
            else result
        }
        return supervisorScope {
            val partialLock = Mutex()
            val accumulated = mutableListOf<CatalogFoodDraft>()
            var last: List<CatalogFoodDraft> = emptyList()
            suspend fun emit(result: FoodLookupResult) {
                val rows = (result as? FoodLookupResult.Matches)?.foods.orEmpty()
                if (rows.isEmpty()) return
                partialLock.withLock {
                    currentCoroutineContext().ensureActive()
                    accumulated.addAll(rows)
                    val merged = mergeFoodCatalogs(term, locale, accumulated)
                    if (merged != last) {
                        last = merged
                        onPartial(FoodLookupResult.Matches(merged, incomplete = true))
                    }
                }
            }
            cachedSearch(term, locale)?.let { emit(it) }
            val reference = async { fetchReference(term, locale).also { emit(it) } }
            val packaged = async {
                if (!russian) fetchOff(term, global, locale).also { emit(it) }
                else {
                    val localQuery = requireNotNull(foodLookupQuery(term, locale, russianMarket = true))
                    val local = fetchOff(term, localQuery, locale, russianMarket = true)
                    emit(local)
                    val complete = (local as? FoodLookupResult.Matches)?.foods.orEmpty().count {
                        listOf(it.kcal, it.protein, it.fat, it.carbs).all { v -> v != null }
                    }
                    // A quota response applies to the whole search endpoint, not merely the region.
                    if (local is FoodLookupResult.Throttled || complete >= 8) local
                    else combineResults(local, fetchOff(term, global, locale).also { emit(it) })
                }
            }
            val merged = combineResults(packaged.await(), reference.await())
            if (merged is FoodLookupResult.Matches)
                merged.copy(foods = mergeFoodCatalogs(term, locale, merged.foods))
            else merged
        }
    }

    private fun combineResults(left: FoodLookupResult, right: FoodLookupResult): FoodLookupResult {
        val sides = listOf(left, right)
        val matches = sides.filterIsInstance<FoodLookupResult.Matches>()
        val foods = matches.flatMap { it.foods }
        val waits = sides.filterIsInstance<FoodLookupResult.Throttled>().map { it.retryAfterMs } +
            matches.mapNotNull { it.retryAfterMs }
        val incomplete = matches.size != sides.size || matches.any { it.incomplete }
        val wait = waits.maxOrNull()
        if (foods.isNotEmpty()) return FoodLookupResult.Matches(foods, incomplete, wait)
        // Do not falsely claim a food wasn't found when a source could not answer.
        if (wait != null) return FoodLookupResult.Throttled(wait)
        if (incomplete) return FoodLookupResult.Unavailable
        return FoodLookupResult.Matches(emptyList())
    }

    private suspend fun fetchOff(term: String, query: FoodLookupQuery, language: String, russianMarket: Boolean = false): FoodLookupResult {
        val key = requireNotNull(foodLookupCacheKey(term, language, russianMarket))
        endpointCache.get(key, now())?.let { return it }
        return flights.load(key) {
            endpointCache.get(key, now()) ?: requestOff(term, query, language).also { result ->
                if (result is FoodLookupResult.Matches && !result.incomplete)
                    endpointCache.put(key, result, result.foods.isEmpty(), now())
            }
        }
    }

    private suspend fun requestOff(term: String, query: FoodLookupQuery, language: String): FoodLookupResult = offTransport.withPermit {
        val rate = if (query.barcode) offBarcodeRate else offSearchRate
        val deadline = now() + MAX_QUOTA_WAIT
        var retried = false
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                val wait = rate.reserve(now())
                if (wait > 0) {
                    if (wait > (deadline - now()).coerceAtLeast(0L)) return@withPermit FoodLookupResult.Throttled(wait)
                    delay(wait)
                    continue
                }
                val response = fetchJson(query.url)
                if (response.status == 429 || response.status == 503) {
                    val retry = response.cooldown.coerceAtLeast(1_000L)
                    rate.coolDown(now(), retry)
                    // OFF documents global 503 limits.
                    if (response.status == 503) {
                        offSearchRate.coolDown(now(), retry)
                        offBarcodeRate.coolDown(now(), retry)
                    }
                    val waitAfterResponse = rate.waitMillis(now())
                    if (retried || waitAfterResponse > (deadline - now()).coerceAtLeast(0L))
                        return@withPermit FoodLookupResult.Throttled(waitAfterResponse.coerceAtLeast(1L))
                    retried = true
                    delay(waitAfterResponse)
                    continue
                }
                if (response.status == 404 && query.barcode) return@withPermit FoodLookupResult.Matches(emptyList())
                val root = response.json ?: return@withPermit FoodLookupResult.Unavailable
                return@withPermit decodeOffResult(root, term, query.barcode, language)
            }
            @Suppress("UNREACHABLE_CODE")
            FoodLookupResult.Unavailable
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            FoodLookupResult.Unavailable
        }
    }

    /** Only explicit not-found responses can enter the short negative cache. Invalid schema or
     * a barcode mismatch is a failed response, not an authoritative empty result. */
    private fun decodeOffResult(root: JSONObject, term: String, barcode: Boolean, language: String): FoodLookupResult {
        if (barcode) {
            if (root.optInt("status", -1) == 0) return FoodLookupResult.Matches(emptyList())
            if (root.optInt("status", -1) != 1 || root.optJSONObject("product") == null)
                return FoodLookupResult.Unavailable
        } else {
            root.optJSONArray("products") ?: return FoodLookupResult.Unavailable
        }
        val decoded = decodeFoodLookup(root, barcode, language)
        if (barcode) {
            val requested = lookupBarcodeKey(term.trim())
            val exact = decoded.filter { it.barcode?.let(::lookupBarcodeKey) == requested }
            return if (exact.isNotEmpty()) FoodLookupResult.Matches(exact) else FoodLookupResult.Unavailable
        }
        return FoodLookupResult.Matches(decoded, incomplete = decoded.isEmpty() && root.optJSONArray("products")?.length() != 0)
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
            is FoodLookupResult.Matches -> result.copy(foods = searchReferenceFoods(result.foods, term))
            else -> result
        }

    private suspend fun referenceRows(language: String): FoodLookupResult {
        referenceCache[language]?.takeIf { now() < it.until }?.let { return FoodLookupResult.Matches(it.rows) }
        return referenceFlights.load(language) {
            val cached = referenceCache[language]
            if (cached != null && now() < cached.until) return@load FoodLookupResult.Matches(cached.rows)
            referenceRetry[language]?.let {
                val wait = it.until - now()
                if (wait > 0) return@load if (it.throttled) FoodLookupResult.Throttled(wait) else FoodLookupResult.Unavailable
            }
            try {
                // Developer-published open JSON distribution, language only. The query stays on the phone.
                val response = fetchJson("https://stebi.me/$language/atviri-duomenys/kalorijos.json")
                if (response.status == 429 || response.status == 503) {
                    val retry = response.cooldown.coerceAtLeast(1_000L)
                    referenceRetry[language] = ReferenceRetry(now() + retry, true)
                    return@load FoodLookupResult.Throttled(retry)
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
                referenceRetry[language] = ReferenceRetry(now() + 15_000L, false)
                FoodLookupResult.Unavailable
            }
        }
    }

    private data class Response(val status: Int, val json: JSONObject? = null, val cooldown: Long = 30_000L)

    private suspend fun fetchJson(url: String): Response = runInterruptible(Dispatchers.IO) {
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
                val cooldown = foodRetryAfterMillis(client.getHeaderField("Retry-After"), System.currentTimeMillis())
                return@runInterruptible Response(status, cooldown = cooldown)
            }
            if (client.contentLengthLong > MAX_BYTES) throw IOException("lookup response too large")
            client.inputStream.use { stream ->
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
