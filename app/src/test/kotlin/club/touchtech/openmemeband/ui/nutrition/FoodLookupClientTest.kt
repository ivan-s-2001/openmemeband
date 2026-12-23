package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.protocol.nutrition.CatalogFoodDraft
import club.touchtech.openmemeband.protocol.nutrition.bundledReferenceFoods
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FoodLookupClientTest {
    private val code = "4610093675007"
    private val product = """{"code":"$code","product_name_ru":"Кефир 2,5%","product_name":"Кефир 2,5%","brands":"Марка","countries_tags":["en:russia"],"nutriments":{"energy-kcal_100g":51,"proteins_100g":3,"fat_100g":2.5}}"""
    private val reference = """{"source":"stebi.me","license":"CC BY 4.0","unit":"per 100 g","rows":[{"name":"Кефир 2,5 %","slug":"kefyras","kcal":51,"protein_g":3,"fat_g":2.5,"carbs_g":4}]}"""

    private fun rows(json: String = product): JSONObject = JSONObject("""{"count":1,"products":[$json]}""")
    private fun ref() = FoodHttpResponse(200, JSONObject(reference))
    private fun exact(codeValue: String = code) = JSONObject("""{"status":1,"product":${product.replace(code, codeValue)}}""")

    @Test fun regionalRowsWithIncompleteMacrosDoNotSpendGlobalSearchQuota() = runBlocking {
        val calls = CopyOnWriteArrayList<String>()
        val client = FoodLookupClient(fetchJson = { url ->
            calls += url
            if (url.contains("stebi.me")) ref()
            else FoodHttpResponse(200, rows())
        })
        val result = client.search("кефир", "ru") as FoodLookupResult.Matches
        assertEquals(2, result.foods.size)
        assertFalse(result.incomplete)
        assertEquals(1, calls.count { it.contains("openfoodfacts") })
        assertTrue(calls.first { it.contains("openfoodfacts") }.contains("tag_0=Russia"))
        assertTrue(result.foods.first { it.barcode == code }.carbs == null)
        client.search("КЕФИР", "ru")
        assertEquals(2, calls.size)
    }

    @Test fun authoritativeEmptyRegionalSearchAllowsOneGlobalFallback() = runBlocking {
        val calls = CopyOnWriteArrayList<String>()
        val client = FoodLookupClient(fetchJson = { url ->
            calls += url
            when {
                url.contains("stebi.me") -> ref()
                url.contains("tag_0=Russia") -> FoodHttpResponse(200, JSONObject("""{"count":0,"products":[]}"""))
                else -> FoodHttpResponse(200, rows())
            }
        })
        val result = client.search("кефир", "ru") as FoodLookupResult.Matches
        assertTrue(result.foods.any { it.barcode == code })
        assertEquals(2, calls.count { it.contains("openfoodfacts") })
    }

    @Test fun latinQueryOnRussianPhoneUsesOneUnrestrictedSearch() = runBlocking {
        val calls = CopyOnWriteArrayList<String>()
        val client = FoodLookupClient(fetchJson = { url ->
            calls += url
            if (url.contains("stebi.me")) ref() else FoodHttpResponse(200, rows())
        })
        client.search("Nutella", "ru")
        val off = calls.filter { it.contains("openfoodfacts") }
        assertEquals(1, off.size)
        assertFalse(off.single().contains("tag_0=Russia"))
    }

    @Test fun rateLimitKeepsPartialRowsAndDoesNotRetryAutomaticallyOrForAnotherName() = runBlocking {
        var clock = 0L
        val offCalls = AtomicInteger()
        val client = FoodLookupClient(now = { clock }, fetchJson = { url ->
            if (url.contains("stebi.me")) ref()
            else {
                offCalls.incrementAndGet()
                FoodHttpResponse(429, cooldown = 30_000L)
            }
        })
        val result = client.search("кефир", "ru") as FoodLookupResult.Matches
        assertTrue(result.incomplete)
        assertEquals(30_000L, result.retryAfterMs)
        assertEquals(1, result.foods.size)
        assertEquals(1, offCalls.get())
        clock = 29_999L
        val next = client.search("гречка", "ru") as FoodLookupResult.Throttled
        assertEquals(1L, next.retryAfterMs)
        assertEquals(1, offCalls.get())
        clock = 30_000L
        client.search("гречка", "ru")
        assertEquals(2, offCalls.get())
    }

    @Test fun networkTimeoutBackoffRetainsKnownRowsAndBarcodeFromPriorNameSearch() = runBlocking {
        var clock = 0L
        var online = true
        val offCalls = AtomicInteger()
        val client = FoodLookupClient(now = { clock }, fetchJson = { url ->
            if (url.contains("stebi.me")) ref()
            else {
                offCalls.incrementAndGet()
                if (!online) throw IOException("network unavailable")
                if (url.contains("/product/")) FoodHttpResponse(200, exact()) else FoodHttpResponse(200, rows())
            }
        })
        client.search("кефир", "ru")
        assertTrue(client.cachedSearch(code, "ru")!!.foods.any { it.barcode == code })
        clock = 31 * 60_000L
        online = false
        val result = client.search("кефир", "ru") as FoodLookupResult.Matches
        assertTrue(result.incomplete)
        assertTrue(result.foods.any { it.barcode == code })
        assertEquals(5_000L, result.retryAfterMs)
        assertEquals(2, offCalls.get())
        val another = client.search("гречка", "ru") as FoodLookupResult.Unavailable
        assertEquals(5_000L, another.retryAfterMs)
        assertEquals(2, offCalls.get())
        // Barcode endpoint is independent of name failure and retains its exact known product.
        val barcode = client.search(code, "ru") as FoodLookupResult.Matches
        assertTrue(barcode.incomplete)
        assertTrue(barcode.foods.any { it.barcode == code })
        assertEquals(3, offCalls.get())
    }

    @Test fun missingBarcodeIsCachedOnlyWhenExplicitAndMalformed404IsNotAMiss() = runBlocking {
        var clock = 0L
        val calls = AtomicInteger()
        val client = FoodLookupClient(now = { clock }, fetchJson = {
            when (calls.incrementAndGet()) {
                1 -> FoodHttpResponse(404)
                else -> FoodHttpResponse(404, JSONObject("""{"status":0,"code":"$code"}"""))
            }
        })
        assertEquals(FoodLookupResult.Matches(emptyList()), client.search("461009", "ru"))
        assertEquals(0, calls.get())
        assertTrue(client.search(code, "ru") is FoodLookupResult.Unavailable)
        assertEquals(1, calls.get())
        clock = 30_000L
        assertEquals(FoodLookupResult.Matches(emptyList()), client.search(code, "ru"))
        assertEquals(FoodLookupResult.Matches(emptyList()), client.search(code, "ru"))
        assertEquals(2, calls.get())
        assertTrue(decodeOffResult(exact("4607016243276"), code, true, "ru") is FoodLookupResult.Unavailable)
    }

    @Test fun cancellingLastCallerStopsInFlightWorkWithoutRecordingFailure() = runBlocking {
        val calls = AtomicInteger()
        val entered = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val client = FoodLookupClient(fetchJson = {
            if (calls.incrementAndGet() == 1) {
                try {
                    entered.complete(Unit)
                    awaitCancellation()
                } finally { stopped.complete(Unit) }
            } else FoodHttpResponse(200, exact())
        })
        val old = async { client.search(code, "ru") }
        withTimeout(2_000L) { entered.await() }
        old.cancelAndJoin()
        withTimeout(2_000L) { stopped.await() }
        assertTrue(client.search(code, "ru") is FoodLookupResult.Matches)
        assertEquals(2, calls.get())
    }

    @Test fun bundledReferenceSurvivesBothProvidersCoolingDownAndNeverPollutesBarcodeSearch() = runBlocking {
        val calls = CopyOnWriteArrayList<String>()
        val client = FoodLookupClient(
            now = { 0L },
            offlineReference = ::bundledReferenceFoods,
            fetchJson = { url ->
                calls += url
                FoodHttpResponse(503, cooldown = if (url.contains("stebi.me")) 5_000L else 30_000L)
            },
        )
        val cached = client.cachedSearch("Курица филе", "ru")!!
        assertEquals(110.0, cached.foods.first().kcal)
        val partials = mutableListOf<FoodLookupResult.Matches>()
        val result = client.search("Курица филе", "ru") { partials += it } as FoodLookupResult.Matches
        assertTrue(partials.first().foods.any { it.name == "Куриная грудка (сырая)" })
        assertTrue(result.incomplete)
        assertEquals(5_000L, result.retryAfterMs)
        assertEquals(2, calls.size)
        assertTrue(client.search("Куриная грудка", "ru") is FoodLookupResult.Matches)
        assertEquals(2, calls.size)
        assertTrue(client.cachedSearch(code, "ru") == null)
        assertTrue(client.search(code, "ru") !is FoodLookupResult.Matches)
        assertEquals(2, calls.size) // documented OFF 503 cooldown covers text and barcode
    }

    @Test fun officialModernSearchDecodesRealResponseShapeAndDoesNotBypassThrottle() = runBlocking {
        val calls = mutableListOf<String>()
        val hit = """{"hits":[{"code":"4630035077560","product_name":"Куриное филе","product_name_ru":"Куриное филе карпаччо","brands":["xx:Лавка"],"countries":["en:russia"],"nutriments":{"energy-kcal_100g":107,"fat_100g":3,"carbohydrates_100g":3,"proteins_100g":17}}],"count":1,"timed_out":false}"""
        val client = FoodLookupClient(modernTextSearch = true, offlineReference = ::bundledReferenceFoods, fetchJson = { url ->
            synchronized(calls) { calls += url }
            if (url.contains("stebi.me")) FoodHttpResponse(503, cooldown = 5_000)
            else FoodHttpResponse(200, JSONObject(hit))
        })
        val result = client.search("Курица филе", "ru") as FoodLookupResult.Matches
        val row = result.foods.first { it.barcode != null }
        assertEquals("Лавка", row.brand)
        assertEquals("Куриное филе карпаччо", row.name)
        assertTrue(row.marketRussia)
        assertEquals(107.0, row.kcal)
        assertTrue(result.foods.any { it.barcode == null })
        assertEquals(1, calls.count { it.contains("search.openfoodfacts.org") })
        assertTrue(calls.first { it.contains("search.openfoodfacts.org") }.contains("langs=ru%2Cen"))
        assertTrue(calls.none { it.contains("cgi/search.pl") })
        assertTrue(decodeModernOffResult(JSONObject("""{"hits":[],"count":0}"""), "ru") == FoodLookupResult.Matches(emptyList()))
        assertTrue(decodeModernOffResult(JSONObject("""{"error":"unavailable"}"""), "ru") is FoodLookupResult.Unavailable)
        val throttledCalls = mutableListOf<String>()
        val throttled = FoodLookupClient(modernTextSearch = true, offlineReference = ::bundledReferenceFoods, fetchJson = { url ->
            synchronized(throttledCalls) { throttledCalls += url }
            FoodHttpResponse(429, cooldown = 30_000)
        })
        assertTrue(throttled.search("Курица филе", "ru") is FoodLookupResult.Matches)
        assertEquals(1, throttledCalls.count { it.contains("openfoodfacts") })
    }

    @Test fun exactMissUsesOneFuzzyFallbackAndCachesRelevantHit() = runBlocking {
        val calls = CopyOnWriteArrayList<String>()
        val hit = JSONObject("""{"hits":[$product],"count":1,"timed_out":false}""")
        val unrelatedHit = JSONObject("""{"hits":[$product],"count":1}""".replace("Кефир 2,5%", "Рис"))
        val client = FoodLookupClient(modernTextSearch = true, fetchJson = { url ->
            calls += url
            when {
                url.contains("stebi.me") -> ref()
                url.contains("~1") || url.contains("%7E1") -> FoodHttpResponse(200, hit)
                else -> FoodHttpResponse(200, unrelatedHit)
            }
        })
        val result = client.search("кеифр", "ru") as FoodLookupResult.Matches
        assertTrue(result.foods.any { it.barcode == code && it.name == "Кефир 2,5%" })
        assertTrue(result.foods.none { it.name == "Рис" })
        assertFalse(result.incomplete)
        assertEquals(2, calls.count { it.contains("search.openfoodfacts.org") })
        client.search("КЕИФР", "ru")
        assertEquals(2, calls.count { it.contains("search.openfoodfacts.org") })
    }

    @Test fun noSecondSearchOnPartialOrUnavailableMainResult() = runBlocking {
        for (response in listOf(
            FoodHttpResponse(503, cooldown = 30_000),
            FoodHttpResponse(429, cooldown = 30_000),
            FoodHttpResponse(200, JSONObject("""{"hits":[],"count":0,"timed_out":true}""")),
            FoodHttpResponse(500),
        )) {
            val offCalls = AtomicInteger()
            val client = FoodLookupClient(modernTextSearch = true, fetchJson = { url ->
                if (url.contains("stebi.me")) ref()
                else { offCalls.incrementAndGet(); response }
            })
            client.search("кеифр", "ru")
            assertEquals(1, offCalls.get())
        }
    }

    @Test fun exactAndFuzzyShareQuotaAndShortQueriesRemainOffline() = runBlocking {
        val offCalls = AtomicInteger()
        val client = FoodLookupClient(modernTextSearch = true, now = { 0L }, offlineReference = ::bundledReferenceFoods, fetchJson = { url ->
            if (url.contains("stebi.me")) ref()
            else {
                offCalls.incrementAndGet()
                FoodHttpResponse(200, JSONObject("""{"hits":[],"count":0}"""))
            }
        })
        assertTrue(client.cachedSearch("мо", "ru")!!.foods.any { it.name.startsWith("Молоко") })
        assertTrue((client.search("мо", "ru") as FoodLookupResult.Matches).foods.any { it.name.startsWith("Молоко") })
        assertEquals(0, offCalls.get())
        for (name in listOf("abcdefghij", "qwertyuiop", "zxcvbnmas", "nonsenseword", "jhgfdsalk")) client.search(name, "en")
        assertEquals(10, offCalls.get())
        assertTrue(client.search("mnbvcxz", "en") is FoodLookupResult.Throttled)
        assertEquals(10, offCalls.get())
    }

    @Test fun offlinePackagedSearchRemainsAlongsideLiveAndWorksWithoutNetwork() = runBlocking {
        val seed = club.touchtech.openmemeband.protocol.nutrition.CatalogFoodDraft(
            "Кефир 3,2%", "4600000000000", "Молочный завод", 60.0, 3.0, 3.2, 4.0, false,
            marketRussia = true,
        )
        var online = true
        val calls = mutableListOf<String>()
        val client = FoodLookupClient(offlinePackaged = { _, _ -> listOf(seed) }, fetchJson = { url ->
            calls.add(url)
            if (!online) throw IOException("offline")
            if (url.contains("stebi.me")) ref()
            else if (url.contains("/product/")) FoodHttpResponse(404, JSONObject("""{"status":0}"""))
            else FoodHttpResponse(200, rows())
        })
        assertEquals(seed, client.cachedSearch("кефир", "ru")!!.foods.single())
        assertTrue(calls.isEmpty())
        val result = client.search("кефир", "ru") as FoodLookupResult.Matches
        assertTrue(result.foods.any { it.barcode == seed.barcode })
        assertTrue(result.foods.any { it.barcode == code })
        assertTrue(calls.any { it.contains("stebi.me") })
        val exact = client.search(seed.barcode!!, "ru") as FoodLookupResult.Matches
        assertTrue(exact.foods.any { it.barcode == seed.barcode })
        online = false
        val offline = client.search("молочный завод", "ru") as FoodLookupResult.Matches
        assertTrue(offline.foods.any { it.barcode == seed.barcode })
    }

    @Test fun incompleteCodesRetainOfflineMatchesWithoutTransport() = runBlocking {
        val seed = CatalogFoodDraft("Творог", code, "Дубки", 121.0, 17.0, 5.0, 2.0, false)
        val client = FoodLookupClient(offlinePackaged = { _, _ -> listOf(seed) }, fetchJson = {
            error("Incomplete numeric input must never contact a provider")
        })
        for (prefix in listOf("461009", "4610093675")) {
            assertEquals(seed, (client.search(prefix, "ru") as FoodLookupResult.Matches).foods.single())
        }
    }
}
