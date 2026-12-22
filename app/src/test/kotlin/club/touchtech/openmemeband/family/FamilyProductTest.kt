package club.touchtech.openmemeband.family

import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyProductTest {
    private val id = UUID.randomUUID()
    private val food = FoodProduct(0, "Творог", FoodFacts(Nutrients(100.0, 12.0, 4.0, 2.0)), "123456", brand = "Бренд")
    private val product = FamilyProduct(id, food)

    @Test fun v3RoundTripDoesNotLeakPrivateIdentity() {
        val request = FamilyRequest.PublishProduct(UUID.randomUUID(), product)
        assertEquals(request, FamilyWire.syncRequest(FamilyWire.encodeSync(request, -1, true)).request)
        val snapshot = FamilySnapshot(products = listOf(product))
        val response = FamilyResponse(FamilyReceipt.ACCEPTED, snapshot)
        val revision = FamilyRevision(1, false, listOf(FamilyEvent(1, id, FamilyEventKind.SHARE_PRODUCT)))
        assertEquals(FamilyWire.SyncResponse(response, revision), FamilyWire.syncResponse(FamilyWire.encodeSync(response, revision, true), true, true))
        val legacy = FamilyWire.syncResponse(FamilyWire.encodeSync(response, revision), true)
        assertTrue(legacy.response.snapshot.products.isEmpty())
        assertEquals(FamilyEventKind.EDIT_RECIPE, legacy.revision!!.events.single().kind)
        assertEquals(food, food.copy(id = 123, catalogSource = "private", catalogSourceId = "a").familyContent())
    }

    @Test fun sameBarcodeDifferentFactsRemainSeparate() {
        val local = food.copy(id = 1)
        assertEquals(listOf(local), combineFamilyProducts(listOf(local), listOf(product)))
        val changed = product.copy(food = food.copy(facts = FoodFacts(Nutrients(200.0, 12.0, 10.0, 2.0))))
        val choices = combineFamilyProducts(listOf(local), listOf(changed))!!
        assertEquals(2, choices.size)
        assertEquals(id.toString(), choices[1].catalogSourceId)
        assertEquals(0L, choices[1].id)
    }

    @Test fun tombstoneCannotResurrect() {
        val old = FamilyCached(FamilySnapshot(products = listOf(product)), 1)
        val removed = requireNotNull(reconcileFamily(old, FamilyResponse(FamilyReceipt.NONE, FamilySnapshot()),
            FamilyRevision(2, false, listOf(FamilyEvent(2, id, FamilyEventKind.UNSHARE_PRODUCT)))))
        assertTrue(removed.snapshot.products.isEmpty())
        assertNull(reconcileFamily(removed, FamilyResponse(FamilyReceipt.NONE, old.snapshot),
            FamilyRevision(1, false, listOf(FamilyEvent(1, id, FamilyEventKind.SHARE_PRODUCT)))))
        assertNull(reconcileFamily(old, FamilyResponse(FamilyReceipt.NONE, old.snapshot),
            FamilyRevision(2, false, listOf(FamilyEvent(2, id, FamilyEventKind.UNSHARE_PRODUCT)))))
    }
}
