package club.touchtech.openmemeband.family

import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.RecipeSlot
import club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyRecipeNotesTest {
    private val id = UUID.randomUUID()
    private val recipe = RecipeTemplate(0, "Омлет", listOf(RecipeSlot("Яйца", 200.0)), "Взбейте.\nГотовьте 10 минут.")
    private val shared = FamilyRecipe(id, recipe)
    private val stock = FamilyBatch(UUID.randomUUID(), "Блюдо", 400_000, 300_000,
        FoodFacts(Nutrients(100.0, 10.0, 4.0, 7.0)), emptyList())
    private val snapshot = FamilySnapshot(listOf(shared), listOf(stock))
    private val response = FamilyResponse(FamilyReceipt.NONE, snapshot)
    private val revision = FamilyRevision(1, false, listOf(FamilyEvent(1, id, FamilyEventKind.SHARE_RECIPE)))

    @Test fun supportsV1V2AndV3WithoutChangingTheirMessages() {
        val old = recipe.copy(notes = "")
        val oldResponse = response.copy(snapshot = snapshot.copy(recipes = listOf(shared.copy(recipe = old))))
        assertEquals(oldResponse, FamilyWire.response(FamilyWire.encode(response)))
        for (products in listOf(false, true)) {
            val request = FamilyWire.encodeSync(FamilyRequest.Snapshot, 0, products)
            assertEquals(if (products) 126 else 127, request.first().toInt())
            assertEquals(FamilyWire.SyncRequest(FamilyRequest.Snapshot, 0, products), FamilyWire.syncRequest(request))
            val encoded = FamilyWire.encodeSync(response, revision, products)
            assertEquals(FamilyWire.SyncResponse(oldResponse, revision), FamilyWire.syncResponse(encoded, true, products))
        }
        val publish = FamilyRequest.PublishRecipe(UUID.randomUUID(), id, old)
        assertEquals(2, FamilyWire.encode(publish).first().toInt())
        assertEquals(publish, FamilyWire.request(FamilyWire.encode(publish)))
    }

    @Test fun v4AndCachedResponsePreserveNotesAndAllOriginalFields() {
        val challenge = FamilyWire.notesChallenge()
        assertTrue(FamilyWire.supportsNotes(challenge))
        assertEquals(32, challenge.size)
        assertNotEquals(challenge.toList(), FamilyWire.notesChallenge().toList())
        assertFalse(FamilyWire.supportsNotes(ByteArray(32)))
        val publish = FamilyRequest.PublishRecipe(UUID.randomUUID(), id, recipe)
        assertEquals(6, FamilyWire.encode(publish).first().toInt())
        assertEquals(publish, FamilyWire.request(FamilyWire.encode(publish)))
        val request = FamilyWire.encodeSync(publish, 0, products = true, notes = true)
        assertEquals(125, request.first().toInt())
        assertEquals(FamilyWire.SyncRequest(publish, 0, true, true), FamilyWire.syncRequest(request))
        val encoded = FamilyWire.encodeSync(response, revision, products = true, notes = true)
        assertEquals(FamilyWire.SyncResponse(response, revision), FamilyWire.syncResponse(encoded, true, true))
        assertEquals(response, FamilyWire.response(FamilyWire.encode(response, notes = true)))
    }

    @Test fun obsoleteOwnersGetSnapshotWithoutNoteOperationAndOtherOperationsStillPass() {
        val publish = FamilyRequest.PublishRecipe(UUID.randomUUID(), id, recipe)
        assertEquals(FamilyRequest.Snapshot to true, publish.forNotesCapability(false))
        assertEquals(publish to false, publish.forNotesCapability(true))
        val ordinary = publish.copy(recipe = recipe.copy(notes = ""))
        assertEquals(ordinary to false, ordinary.forNotesCapability(false))
        val stockRequest = FamilyRequest.Consume(UUID.randomUUID(), stock.id, 100_000)
        assertEquals(stockRequest to false, stockRequest.forNotesCapability(false))
    }

    @Test fun upgradeAtSameRevisionCanAddNotesButCannotChangeStock() {
        val old = snapshot.copy(recipes = listOf(shared.copy(recipe = recipe.copy(notes = ""))))
        val cache = FamilyCached(old, revision.revision)
        assertEquals(snapshot, reconcileRecipeNotes(cache, response, revision, notes = true)?.snapshot)
        val changed = response.copy(snapshot = snapshot.copy(batches = listOf(stock.copy(remaining = 100_000))))
        assertNull(reconcileRecipeNotes(cache, changed, revision, notes = true))
        val badRecipe = response.copy(snapshot = snapshot.copy(recipes = listOf(shared.copy(recipe = recipe.copy(name = "Other")))))
        assertNull(reconcileRecipeNotes(cache, badRecipe, revision, notes = true))
    }

    @Test fun olderPeerCannotSilentlyRemovePreviouslySyncedNotesFromUnchangedRecipe() {
        val old = snapshot.copy(recipes = listOf(shared.copy(recipe = recipe.copy(notes = ""))))
        val cache = FamilyCached(snapshot, revision.revision)
        assertEquals(snapshot, reconcileRecipeNotes(cache, response.copy(snapshot = old), revision, notes = false)?.snapshot)
    }
}
