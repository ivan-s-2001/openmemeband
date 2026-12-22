package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.protocol.nutrition.CatalogFoodDraft
import club.touchtech.openmemeband.protocol.nutrition.FoodLookupGate
import club.touchtech.openmemeband.protocol.nutrition.foodLookupDraft
import club.touchtech.openmemeband.protocol.nutrition.foodLookupQuery
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal sealed interface FoodLookupResult {
    data class Matches(val foods: List<CatalogFoodDraft>) : FoodLookupResult
    data object Busy : FoodLookupResult
    data object Unavailable : FoodLookupResult
}

/** Explicit lookup only; no background requests, login, telemetry, writes or automatic retries. */
internal object OpenFoodFactsLookup {
    private val gate = FoodLookupGate()
    private const val MAX_BYTES = 1_048_576

    suspend fun search(term: String, language: String = Locale.getDefault().language): FoodLookupResult = withContext(Dispatchers.IO) {
        val query = foodLookupQuery(term, language) ?: return@withContext FoodLookupResult.Matches(emptyList())
        val now = System.nanoTime() / 1_000_000
        if (!gate.enter(now)) return@withContext FoodLookupResult.Busy
        var cooldown = 0L
        var connection: HttpURLConnection? = null
        try {
            val client = URL(query.url).openConnection() as HttpURLConnection
            connection = client
            client.connectTimeout = 5_000
            client.readTimeout = 7_000
            client.instanceFollowRedirects = false
            client.useCaches = false
            client.requestMethod = "GET"
            client.setRequestProperty("Accept", "application/json")
            client.setRequestProperty("User-Agent",
                "OpenMemeBand-Nutrition/${BuildConfig.VERSION_NAME} (https://github.com/ivan-s-2001/openmemeband)")
            val status = client.responseCode
            if (status == 429 || status == 503) {
                cooldown = (client.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(10, 300) ?: 30L) * 1_000
                return@withContext FoodLookupResult.Busy
            }
            if (status == 404 && query.barcode) return@withContext FoodLookupResult.Matches(emptyList())
            if (status !in 200..299) return@withContext FoodLookupResult.Unavailable
            if (client.contentLengthLong > MAX_BYTES) return@withContext FoodLookupResult.Unavailable
            val result = client.inputStream.use { stream ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8_192)
                while (true) {
                    if (System.nanoTime() / 1_000_000 - now > 12_000) throw IOException("lookup timeout")
                    val n = stream.read(buffer)
                    if (n < 0) break
                    if (out.size() + n > MAX_BYTES) throw IOException("lookup response too large")
                    out.write(buffer, 0, n)
                }
                decodeFoodLookup(JSONObject(out.toString(Charsets.UTF_8.name())), query.barcode, language)
            }
            FoodLookupResult.Matches(result)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            FoodLookupResult.Unavailable
        } finally {
            connection?.disconnect()
            gate.leave(System.nanoTime() / 1_000_000, cooldown)
        }
    }
}

/** A thin JSON boundary; the optional value/units policy is tested in the shared model module. */
internal fun decodeFoodLookup(root: JSONObject, barcode: Boolean, language: String): List<CatalogFoodDraft> {
    val products = if (barcode) {
        if (root.optInt("status", 0) != 1) emptyList() else listOfNotNull(root.optJSONObject("product"))
    } else {
        val array = root.optJSONArray("products") ?: return emptyList()
        (0 until minOf(array.length(), 20)).mapNotNull(array::optJSONObject)
    }
    fun JSONObject.fields(): Map<String, Any?> = keys().asSequence().associateWith { key -> opt(key).takeUnless { it === JSONObject.NULL } }
    return products.mapNotNull { item ->
        val categories = item.optJSONArray("categories_tags")?.let { array ->
            (0 until minOf(array.length(), 250)).mapNotNull { array.opt(it) as? String }
        }.orEmpty()
        foodLookupDraft(item.fields(), item.optJSONObject("nutriments")?.fields().orEmpty(), categories, language)
    }.distinctBy { it.barcode ?: it.name }
}
