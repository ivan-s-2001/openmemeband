package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.protocol.nutrition.CatalogFoodDraft
import club.touchtech.openmemeband.protocol.nutrition.FoodLookupBackoff
import club.touchtech.openmemeband.protocol.nutrition.FoodLookupCache
import club.touchtech.openmemeband.protocol.nutrition.FoodLookupCacheKey
import club.touchtech.openmemeband.protocol.nutrition.FoodLookupQuery
import club.touchtech.openmemeband.protocol.nutrition.FoodLookupRequestWindow
import club.touchtech.openmemeband.protocol.nutrition.RecipeEstimate
import club.touchtech.openmemeband.protocol.nutrition.bundledReferenceFoods
import club.touchtech.openmemeband.protocol.nutrition.exactRecipeReference
import club.touchtech.openmemeband.protocol.nutrition.foodFullTextQuery
import club.touchtech.openmemeband.protocol.nutrition.foodFuzzyTextQuery
import club.touchtech.openmemeband.protocol.nutrition.foodLookupCacheKey
import club.touchtech.openmemeband.protocol.nutrition.foodLookupDraft
import club.touchtech.openmemeband.protocol.nutrition.foodLookupQuery
import club.touchtech.openmemeband.protocol.nutrition.foodRetryAfterMillis
import club.touchtech.openmemeband.protocol.nutrition.isFoodLookupBarcode
import club.touchtech.openmemeband.protocol.nutrition.isPartialFoodLookupBarcode
import club.touchtech.openmemeband.protocol.nutrition.isRussianFoodQuery
import club.touchtech.openmemeband.protocol.nutrition.lookupBarcodeKey
import club.touchtech.openmemeband.protocol.nutrition.mergeFoodCatalogs
import club.touchtech.openmemeband.protocol.nutrition.prefersRussianFoodMarket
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

    data class Unavailable(val retryAfterMs: Long? = null) : FoodLookupResult
    data object InvalidBarcode : FoodLookupResult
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

/** One client is shared by the diary, product library and ingredient picker. All data below
 * is bounded process RAM, not a persistent copy of an external catalogue. */
internal class FoodLookupClient(
    private val fetchJson: suspend (String) -> FoodHttpResponse = ::fetchFoodJson,
    private val now: () -> Long = { System.nanoTime() / 1_000_000L },
    private val offlineReference: (String) -> List<CatalogFoodDraft> = { emptyList() },
    private val modernTextSearch: Boolean = false,
    private val offlinePackaged: (String, String) -> List<CatalogFoodDraft> = { _, _ -> emptyList() },
) {
    private val offSearchRate = FoodLookupRequestWindow(maximum = 10)
    private val offBarcodeRate = FoodLookupRequestWindow(maximum = 15)
    private val offSearchBackoff = FoodLookupBackoff()
    private val offBarcodeBackoff = FoodLookupBackoff()
    private val offTransport = Semaphore(2)
    private val endpointCache = FoodLookupCache<FoodLookupCacheKey, FoodLookupResult.Matches>(
        positiveTtlMs = 30 * 60_000L, stalePositiveTtlMs = 24 * 60 * 60_000L,
    )
    private val flights = FoodLookupFlights<FoodLookupCacheKey, FoodLookupResult>()
    private val referenceFlights = FoodLookupFlights<String, FoodLookupResult>()
    private data class ReferenceCache(val until: Long, val staleUntil: Long, val rows: List<CatalogFoodDraft>)
    private data class ReferenceRetry(val until: Long, val throttled: Boolean)
    private val referenceCache = ConcurrentHashMap<String, ReferenceCache>()
    private val referenceRetry = ConcurrentHashMap<String, ReferenceRetry>()

    /** Previous exact searches plus matching known products provide local/instant results.
     * A stale match cannot suppress an explicit fresh search or become an authoritative miss. */
    fun cachedSearch(term: String, language: String = Locale.getDefault().language): FoodLookupResult.Matches? =
        cachedSearch(term, language, offlinePackaged(term, language))

    private fun cachedSearch(term: String, language: String, offline: List<CatalogFoodDraft>): FoodLookupResult.Matches? {
        val trimmed = term.trim()
        if (trimmed.isEmpty() || trimmed.length > 120 || trimmed.any(Char::isISOControl)) return null
        val locale = if (isRussianFoodQuery(trimmed, language)) "ru" else "en"
        val barcode = isFoodLookupBarcode(trimmed)
        val known = endpointCache.positiveValues(now()).flatMap { it.foods }
        val reference = if (barcode) emptyList() else
            referenceCache[locale]?.takeIf { now() < it.staleUntil }?.rows ?: offlineReference(locale)
        val merged = mergeFoodCatalogs(trimmed, locale, known + reference + offline)
        return merged.takeIf { it.isNotEmpty() }?.let { FoodLookupResult.Matches(it, incomplete = true) }
    }

    /** onPartial runs in the caller's context; the screen invokes this only on explicit
     * submission, scanning, or selecting a recipe ingredient. Typing never contacts OFF. */
    suspend fun search(term: String, language: String = Locale.getDefault().language,
        onPartial: (FoodLookupResult.Matches) -> Unit = {}): FoodLookupResult {
        val global = foodLookupQuery(term, language) ?: run {
            if (term.trim().isNotEmpty() && term.trim().all { it in '0'..'9' } &&
                !isPartialFoodLookupBarcode(term.trim())) return FoodLookupResult.InvalidBarcode
            return withContext(Dispatchers.IO) { FoodLookupResult.Matches(cachedSearch(term, language)?.foods.orEmpty()) }
        }
        val locale = if (isRussianFoodQuery(term, language)) "ru" else "en"
        val offline = withContext(Dispatchers.IO) { offlinePackaged(term, locale) }
        val known = withContext(Dispatchers.Default) { cachedSearch(term, locale, offline) }
        if (global.barcode) {
            known?.let(onPartial)
            val result = fetchOff(term, global, locale)
            return withContext(Dispatchers.Default) { retainKnownOnFailure(term, locale, result, known, offline) }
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
                    // Reference snapshot is the fallback, not an independent competing label.
                    // A refreshed source record supersedes the bundled version by its original ID.
                    val ids = rows.filter { it.barcode == null && it.sourceId != null }.map { it.source to it.sourceId }.toSet()
                    accumulated.removeAll { it.barcode == null && it.sourceId != null && (it.source to it.sourceId) in ids }
                    accumulated.addAll(rows)
                    val merged = withContext(Dispatchers.Default) { mergeFoodCatalogs(term, locale, accumulated) }
                    if (merged != last) {
                        last = merged
                        onPartial(FoodLookupResult.Matches(merged, incomplete = true))
                    }
                }
            }
            known?.let { emit(it) }
            val reference = async { fetchReference(term, locale).also { emit(it) } }
            val packaged = async {
                if (modernTextSearch) {
                    val query = foodFullTextQuery(term, locale) ?: global
                    fetchOff(term, query, locale).also { emit(it) }
                } else if (!prefersRussianFoodMarket(term)) fetchOff(term, global, locale).also { emit(it) }
                else {
                    val localQuery = requireNotNull(foodLookupQuery(term, locale, russianMarket = true))
                    val local = fetchOff(term, localQuery, locale, russianMarket = true)
                    emit(local)
                    // Local results are useful even when nutrition needs confirmation. Only an
                    // authoritative empty regional result justifies a second (global) search.
                    if (local is FoodLookupResult.Matches && local.foods.isEmpty() && !local.incomplete)
                        fetchOff(term, global, locale).also { emit(it) }
                    else local
                }
            }
            val combined = combineFoodLookupResults(packaged.await(), reference.await())
            withContext(Dispatchers.Default) { retainKnownOnFailure(term, locale, combined, known, offline) }
        }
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
        val backoff = if (query.barcode) offBarcodeBackoff else offSearchBackoff
        currentCoroutineContext().ensureActive()
        val rateWait = rate.waitMillis(now())
        if (rateWait > 0L) return@withPermit FoodLookupResult.Throttled(rateWait)
        val errorWait = backoff.waitMillis(now())
        if (errorWait > 0L) return@withPermit FoodLookupResult.Unavailable(errorWait)
        val wait = rate.reserve(now())
        if (wait > 0L) return@withPermit FoodLookupResult.Throttled(wait)
        try {
            var activeQuery = query
            var response = fetchJson(activeQuery.url)
            fun throttled(reply: FoodHttpResponse): FoodLookupResult.Throttled? {
                if (reply.status != 429 && reply.status != 503) return null
                val retry = reply.cooldown.coerceAtLeast(1_000L)
                rate.coolDown(now(), retry)
                // OFF documents global 503 limits.
                if (reply.status == 503) {
                    offSearchRate.coolDown(now(), retry)
                    offBarcodeRate.coolDown(now(), retry)
                }
                return FoodLookupResult.Throttled(rate.waitMillis(now()).coerceAtLeast(1L))
            }
            throttled(response)?.let { return@withPermit it }
            // Unsupported deployment only: legacy fallback shares the same quota and never
            // bypasses Search-a-licious throttling or an upstream overload response.
            if (query.modernSearch && response.status in setOf(404, 405, 410)) {
                val remaining = rate.reserve(now())
                if (remaining > 0) return@withPermit FoodLookupResult.Throttled(remaining)
                currentCoroutineContext().ensureActive()
                activeQuery = requireNotNull(foodLookupQuery(term, language, russianMarket = prefersRussianFoodMarket(term)))
                response = fetchJson(activeQuery.url)
                throttled(response)?.let { return@withPermit it }
            }
            fun decode(reply: FoodHttpResponse, active: FoodLookupQuery): FoodLookupResult? {
                if (reply.status !in 200..299 && !(active.barcode && reply.status == 404)) return null
                val decoded = reply.json?.let {
                    if (active.modernSearch) decodeModernOffResult(it, language)
                    else decodeOffResult(it, term, active.barcode, language)
                }
                // Provider full-text fields include categories and other metadata. Only
                // names/brands/codes matching the same local rank may reach the picker.
                return if (decoded is FoodLookupResult.Matches && !active.barcode)
                    decoded.copy(foods = searchReferenceFoods(decoded.foods, term)) else decoded
            }
            var result = decode(response, activeQuery)
            // One successful-but-unhelpful exact result may spend one additional search
            // slot on a generated prefix/typo query. No fallback on timeout, partial
            // documents, 429/503 or when a relevant exact result already exists.
            if (activeQuery.modernSearch &&
                result is FoodLookupResult.Matches &&
                !result.incomplete &&
                result.foods.isEmpty()) {
                val fallback = foodFuzzyTextQuery(term, language)
                if (fallback != null) {
                    val remaining = rate.reserve(now())
                    if (remaining > 0) return@withPermit FoodLookupResult.Throttled(remaining)
                    currentCoroutineContext().ensureActive()
                    response = fetchJson(fallback.url)
                    throttled(response)?.let { return@withPermit it }
                    result = decode(response, fallback)
                }
            }
            if (result is FoodLookupResult.Matches && !result.incomplete) {
                backoff.succeeded()
                return@withPermit result
            }
            // A malformed document, HTML 404, mismatch or 5xx is not an authoritative miss.
            val error = backoff.failed(now(), minimumMs = if (response.status in 400..499) 30_000L else 5_000L)
            if (result is FoodLookupResult.Matches && result.foods.isNotEmpty()) result.copy(retryAfterMs = error)
            else FoodLookupResult.Unavailable(error)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            FoodLookupResult.Unavailable(backoff.failed(now()))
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
            is FoodLookupResult.Matches -> withContext(Dispatchers.Default) {
                result.copy(foods = searchReferenceFoods(result.foods, term))
            }
            else -> result
        }

    private suspend fun referenceRows(language: String): FoodLookupResult {
        referenceCache[language]?.takeIf { now() < it.until }?.let { return FoodLookupResult.Matches(it.rows) }
        return referenceFlights.load(language) {
            val cached = referenceCache[language]
            if (cached != null && now() < cached.until) return@load FoodLookupResult.Matches(cached.rows)
            fun partialOrFailure(wait: Long, throttled: Boolean): FoodLookupResult {
                val stale = cached?.takeIf { now() < it.staleUntil }
                val rows = stale?.rows ?: offlineReference(language)
                return if (rows.isNotEmpty()) FoodLookupResult.Matches(rows, incomplete = true, retryAfterMs = wait)
                else if (throttled) FoodLookupResult.Throttled(wait) else FoodLookupResult.Unavailable(wait)
            }
            referenceRetry[language]?.let {
                val wait = it.until - now()
                if (wait > 0) return@load partialOrFailure(wait, it.throttled)
            }
            try {
                // Developer-published open JSON distribution, language only. The query stays on the phone.
                val response = fetchJson("https://stebi.me/$language/atviri-duomenys/kalorijos.json")
                if (response.status == 429 || response.status == 503) {
                    val retry = response.cooldown.coerceAtLeast(1_000L)
                    referenceRetry[language] = ReferenceRetry(now() + retry, true)
                    return@load partialOrFailure(retry, true)
                }
                val root = response.json ?: throw IOException("Reference unavailable")
                val liveRows = decodeStebiLookup(root)
                if (liveRows.isEmpty()) throw IOException("Reference format changed")
                // Preserve offline foods missing from a partial live distribution; live IDs win.
                val ids = liveRows.mapNotNull { it.sourceId }.toSet()
                val rows = liveRows + offlineReference(language).filterNot { it.sourceId in ids }
                referenceCache[language] = ReferenceCache(now() + 6 * 60 * 60_000L, now() + 24 * 60 * 60_000L, rows)
                referenceRetry.remove(language)
                FoodLookupResult.Matches(rows)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                referenceRetry[language] = ReferenceRetry(now() + 15_000L, false)
                partialOrFailure(15_000L, false)
            }
        }
    }
}

/** Single shared client in both editions. */
internal object OpenFoodFactsLookup {
    @Volatile private var seed: OfflinePackagedFoods? = null

    fun initialize(context: android.content.Context) { seed = OfflinePackagedFoods(context) }

    private val client = FoodLookupClient(offlineReference = ::bundledReferenceFoods, modernTextSearch = true,
        offlinePackaged = { term, language -> seed?.search(term, language).orEmpty() })

    // One speculative local query at a time; superseded prefixes cannot flood IO workers.
    private val speculativeSearch = Dispatchers.IO.limitedParallelism(1)

    suspend fun warmOfflineCatalog() = withContext(speculativeSearch) { seed?.warmUp(); Unit }
    suspend fun cachedSearch(term: String, language: String = Locale.getDefault().language) =
        withContext(speculativeSearch) { client.cachedSearch(term, language) }
    suspend fun search(term: String, language: String = Locale.getDefault().language,
        onPartial: (FoodLookupResult.Matches) -> Unit = {}): FoodLookupResult = client.search(term, language, onPartial)

    suspend fun recipeEstimates(names: List<String>, language: String = Locale.getDefault().language): Map<String, RecipeEstimate> =
        client.recipeEstimates(names, language)
}

internal fun FoodLookupResult.retryWait(): Long? = when (this) {
    is FoodLookupResult.Throttled -> retryAfterMs
    is FoodLookupResult.Unavailable -> retryAfterMs
    is FoodLookupResult.Matches -> retryAfterMs
    FoodLookupResult.InvalidBarcode -> null
}

internal fun combineFoodLookupResults(left: FoodLookupResult, right: FoodLookupResult): FoodLookupResult {
    val sides = listOf(left, right)
    val matches = sides.filterIsInstance<FoodLookupResult.Matches>()
    val foods = matches.flatMap { it.foods }
    val wait = sides.mapNotNull { it.retryWait() }.minOrNull()
    val incomplete = matches.size != sides.size || matches.any { it.incomplete }
    if (foods.isNotEmpty()) return FoodLookupResult.Matches(foods, incomplete, wait)
    val throttled = sides.filterIsInstance<FoodLookupResult.Throttled>().minOfOrNull { it.retryAfterMs }
    if (throttled != null) return FoodLookupResult.Throttled(minOf(throttled, wait ?: throttled))
    if (incomplete) return FoodLookupResult.Unavailable(wait)
    return FoodLookupResult.Matches(emptyList())
}

private fun retainKnownOnFailure(term: String, language: String, result: FoodLookupResult,
    known: FoodLookupResult.Matches?, offline: List<CatalogFoodDraft> = emptyList()): FoodLookupResult {
    val failed = result !is FoodLookupResult.Matches || result.incomplete
    val fresh = (result as? FoodLookupResult.Matches)?.foods.orEmpty()
    val freshGenericIds = fresh.filter { it.barcode == null && it.sourceId != null }.map { it.source to it.sourceId }.toSet()
    val fallback = if (failed) known?.foods.orEmpty().filterNot {
        it.barcode == null && it.sourceId != null && (it.source to it.sourceId) in freshGenericIds
    } else emptyList()
    val rows = mergeFoodCatalogs(term, language, fresh + fallback + offline)
    return when {
        rows.isNotEmpty() -> FoodLookupResult.Matches(rows, failed, result.retryWait())
        result is FoodLookupResult.Matches -> result.copy(foods = rows)
        else -> result
    }
}

/** Search-a-licious returns hits rather than products, and taxonomy labels are arrays.
 * Missing values remain missing; neither barcode nor nutrition are inferred. */
internal fun decodeModernOffResult(root: JSONObject, language: String): FoodLookupResult {
    val hits = root.optJSONArray("hits") ?: return FoodLookupResult.Unavailable()
    val products = (0 until minOf(hits.length(), 30)).mapNotNull { hits.optJSONObject(it) }
    val rows = products.mapNotNull { hit ->
        val raw = hit.fields().toMutableMap()
        if (hit.optJSONArray("brands") != null) {
            raw["brands"] = hit.tags("brands").map { label ->
                label.removePrefix("xx:").replace('-', ' ').trim()
            }.filter(String::isNotBlank).joinToString(", ").ifBlank { null }
        }
        foodLookupDraft(raw, hit.optJSONObject("nutriments")?.fields().orEmpty(),
            (hit.tags("categories") + hit.tags("categories_tags")).distinct(), language,
            (hit.tags("countries") + hit.tags("countries_tags")).distinct())
    }
    val incomplete = root.optBoolean("timed_out") || (rows.isEmpty() && (hits.length() > 0 || root.optInt("count", -1) != 0))
    return FoodLookupResult.Matches(rows, incomplete = incomplete)
}

/** Only an explicit not-found JSON document can enter the short negative cache. */
internal fun decodeOffResult(root: JSONObject, term: String, barcode: Boolean, language: String): FoodLookupResult {
    if (barcode) {
        if (root.optInt("status", -1) == 0) return FoodLookupResult.Matches(emptyList())
        if (root.optInt("status", -1) != 1 || root.optJSONObject("product") == null)
            return FoodLookupResult.Unavailable()
    } else {
        root.optJSONArray("products") ?: return FoodLookupResult.Unavailable()
    }
    val decoded = decodeFoodLookup(root, barcode, language)
    if (barcode) {
        val requested = lookupBarcodeKey(term.trim())
        val exact = decoded.filter { it.barcode?.let(::lookupBarcodeKey) == requested }
        return if (exact.isNotEmpty()) FoodLookupResult.Matches(exact) else FoodLookupResult.Unavailable()
    }
    val reportedCount = root.optInt("count", -1)
    val arrayLength = root.optJSONArray("products")?.length() ?: 0
    return FoodLookupResult.Matches(decoded, incomplete = decoded.isEmpty() && (arrayLength != 0 || reportedCount > 0))
}

internal data class FoodHttpResponse(val status: Int, val json: JSONObject? = null, val cooldown: Long = 30_000L)

/** Bounded, cancellable public transport. A JSON 404 is parsed for explicit barcode absence;
 * HTML access/redirect responses are errors, never an empty product result. */
private suspend fun fetchFoodJson(url: String): FoodHttpResponse = runInterruptible(Dispatchers.IO) {
    val started = System.nanoTime() / 1_000_000L
    val client = URL(url).openConnection() as HttpURLConnection
    try {
        client.connectTimeout = 8_000
        client.readTimeout = 8_000
        client.instanceFollowRedirects = false
        client.useCaches = false
        client.requestMethod = "GET"
        client.setRequestProperty("Accept", "application/json")
        client.setRequestProperty("User-Agent",
            "OpenMemeBand-Nutrition/${BuildConfig.VERSION_NAME} (https://github.com/ivan-s-2001/openmemeband)")
        val status = client.responseCode
        val cooldown = foodRetryAfterMillis(client.getHeaderField("Retry-After"), System.currentTimeMillis())
        if (status !in 200..299 && status != 404) return@runInterruptible FoodHttpResponse(status, cooldown = cooldown)
        val maxBytes = 1_048_576
        if (client.contentLengthLong > maxBytes) throw IOException("lookup response too large")
        val body = if (status == 404) client.errorStream else client.inputStream
        val json = body?.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8_192)
            while (true) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                if (System.nanoTime() / 1_000_000L - started > 16_000) throw IOException("lookup timeout")
                val n = stream.read(buffer)
                if (n < 0) break
                if (out.size() + n > maxBytes) throw IOException("lookup response too large")
                out.write(buffer, 0, n)
            }
            runCatching { JSONObject(out.toString(Charsets.UTF_8.name())) }.getOrNull()
        }
        FoodHttpResponse(status, json, cooldown)
    } finally {
        client.disconnect()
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
    if (root.optString("source") != "stebi.me" ||
        root.optString("unit") != "per 100 g" ||
        root.optString("license") != "CC BY 4.0") return emptyList()
    val array = root.optJSONArray("rows") ?: return emptyList()
    return (0 until minOf(array.length(), 2_000)).mapNotNull { index -> array.optJSONObject(index)?.fields()?.let(::stebiFoodDraft) }
}
