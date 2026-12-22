package club.touchtech.openmemeband.ui.nutrition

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
        assertTrue(client.search("461009", "ru") == FoodLookupResult.InvalidBarcode)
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
}
