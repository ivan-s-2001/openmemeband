package club.touchtech.openmemeband.family

import club.touchtech.openmemeband.protocol.nutrition.BatchIngredient
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.BatchPlanSlot
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.PreparedDishDraft
import club.touchtech.openmemeband.protocol.nutrition.RecipeSlot
import club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate
import club.touchtech.openmemeband.ui.nutrition.NutritionShareCodec
import club.touchtech.openmemeband.ui.nutrition.NutritionSharePayload
import java.net.InetAddress
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyWireTest {
    private val invite = FamilyInvite(UUID.randomUUID(), UUID.randomUUID(), FamilyWire.key())

    @Test fun invitationAndSnapshotRoundTrip() {
        assertEquals(invite, FamilyInvite.parse(invite.text()))
        val recipe = FamilyRecipe(UUID.randomUUID(), RecipeTemplate(0, "Рагу", listOf(RecipeSlot("Овощи", 300.0))))
        val batch = FamilyBatch(UUID.randomUUID(), "Рагу", 300000L, 250000L,
            FoodFacts(Nutrients(50.0, 3.0, 1.0, 8.0)), listOf(FamilyIngredient("Овощи", "Томаты", 300.0)))
        val response = FamilyResponse(FamilyReceipt.ACCEPTED, FamilySnapshot(listOf(recipe), listOf(batch)))
        assertEquals(response, FamilyWire.response(FamilyWire.encode(response)))
    }

    @Test fun wrongKeyReplayAndTamperingRejected() {
        val challenge = FamilyWire.randomBytes(32)
        val request = FamilyRequest.Consume(UUID.randomUUID(), UUID.randomUUID(), 120000L)
        val packet = FamilyWire.seal(invite, challenge, false, FamilyWire.encode(request))
        assertEquals(request, FamilyWire.request(FamilyWire.open(invite, challenge, false, packet)))
        assertTrue(runCatching { FamilyWire.open(invite.copy(secret = FamilyWire.key()), challenge, false, packet) }.isFailure)
        assertTrue(runCatching { FamilyWire.open(invite, FamilyWire.randomBytes(32), false, packet) }.isFailure)
        assertTrue(runCatching { FamilyWire.open(invite, challenge, true, packet) }.isFailure)
        assertTrue(runCatching { FamilyWire.open(invite, challenge, false, packet.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }) }.isFailure)
        assertTrue(runCatching { FamilyWire.open(invite.copy(peer = UUID.randomUUID()), challenge, false, packet) }.isFailure)
    }

    @Test fun strictBoundsAndLocalAddresses() {
        assertTrue(runCatching { FamilyRequest.Consume(UUID.randomUUID(), UUID.randomUUID(), 0) }.isFailure)
        assertTrue(runCatching { FamilyRequest.Consume(UUID.randomUUID(), UUID.randomUUID(), BatchMass.MAX_UNITS + 1) }.isFailure)
        assertTrue(FamilyWire.isLocal(InetAddress.getByName("192.168.10.2")))
        assertFalse(FamilyWire.isLocal(InetAddress.getByName("8.8.8.8")))
        assertFalse(FamilyWire.isLocal(InetAddress.getByName("127.0.0.1")))
        assertTrue(runCatching { FamilyWire.request(byteArrayOf(0, 0)) }.isFailure)
        assertTrue(runCatching { FamilyInvite.parse("openmemeband-family:1:invalid") }.isFailure)
    }

    @Test fun publishRetainsGloballyStableIdentity() {
        val request = FamilyRequest.PublishRecipe(UUID.randomUUID(), UUID.randomUUID(),
            RecipeTemplate(0, "Рагу", listOf(RecipeSlot("Овощи", 300.0))))
        assertEquals(request, FamilyWire.request(FamilyWire.encode(request)))
        val immutableRecipe = request.recipe
        assertEquals(0L, immutableRecipe.id)
    }

    @Test fun sharedBatchMetadataRefreshKeepsSameStockAndGlobalIdentityOnLegacyWire() {
        val id = UUID.randomUUID()
        val old = FamilyBatch(id, "Крупа", 400_000, 250_000, FoodFacts(Nutrients(100.0, 2.0, 1.0, 20.0)), emptyList())
        val changed = old.copy(name = "Гречка", facts = FoodFacts(Nutrients(120.0, 3.0, 2.0, 21.0)))
        val previous = FamilyCached(FamilySnapshot(batches = listOf(old)), 1)
        val events = FamilyRevision(3, false, listOf(FamilyEvent(2, id, FamilyEventKind.UNSHARE_BATCH),
            FamilyEvent(3, id, FamilyEventKind.SHARE_BATCH, after = old.remaining)))
        val response = FamilyResponse(FamilyReceipt.NONE, FamilySnapshot(batches = listOf(changed)))
        val wire = FamilyWire.syncResponse(FamilyWire.encodeSync(response, events), true)
        val cache = requireNotNull(reconcileFamily(previous, wire.response, wire.revision))
        assertEquals(listOf(changed), cache.snapshot.batches)
        val returned = changed.copy(remaining = 300_000)
        val stock = FamilyRevision(4, false, listOf(FamilyEvent(4, id, FamilyEventKind.STOCK, 250_000, 300_000)))
        val afterReturn = requireNotNull(reconcileFamily(cache, FamilyResponse(FamilyReceipt.ACCEPTED, FamilySnapshot(batches = listOf(returned))), stock))
        assertEquals(listOf(returned), afterReturn.snapshot.batches)
    }

    @Test fun distinctDishNameIsDeferredForOlderOwnersButStockOperationsRemainCompatible() {
        val ingredient = BatchIngredient("Крупа", 787, "Гречка", FoodFacts(Nutrients(340.0, 12.0, 3.0, 68.0)), 100.0)
        val draft = PreparedDishDraft(384, "Варёная гречка", listOf(ingredient), 300.0,
            listOf(BatchPlanSlot("Крупа", 100.0, 0)), recipeName = "Варёная крупа")
        val request = FamilyRequest.PublishDish(UUID.randomUUID(), NutritionShareCodec.encode(NutritionSharePayload.Dish(draft)))
        assertTrue(request.requiresDishNames)
        assertEquals(7, FamilyWire.encode(request).first().toInt())
        assertEquals(request, FamilyWire.request(FamilyWire.encode(request)))
        val legacyChallenge = ByteArray(32).also { "OMB-NOTE".toByteArray().copyInto(it) }
        assertTrue(FamilyWire.supportsNotes(legacyChallenge))
        assertTrue(!FamilyWire.supportsDishNames(legacyChallenge))
        assertTrue(FamilyWire.supportsDishNames(FamilyWire.notesChallenge()))
        assertEquals(FamilyRequest.Snapshot to true, request.forDishNamesCapability(false))
        assertEquals(request to false, request.forDishNamesCapability(true))
        val old = FamilyRequest.PublishDish(UUID.randomUUID(), NutritionShareCodec.encode(NutritionSharePayload.Dish(draft.copy(recipeName = draft.name))))
        assertEquals(3, FamilyWire.encode(old).first().toInt())
        assertEquals(old to false, old.forDishNamesCapability(false))
        val consume = FamilyRequest.Consume(UUID.randomUUID(), UUID.randomUUID(), 1000)
        assertEquals(consume to false, consume.forDishNamesCapability(false))
    }

    @Test fun publishDishCarriesActualIngredientsAndYieldButNoLocalIds() {
        val ingredient = BatchIngredient("Яйца", 787, "Яйца С1", FoodFacts(Nutrients(140.0, 10.0, 8.0, 1.0)), 250.0)
        val draft = PreparedDishDraft(384, "Омлет", listOf(ingredient), 200.0, listOf(BatchPlanSlot("Яйца", 250.0, 0)))
        val request = FamilyRequest.PublishDish(UUID.randomUUID(), NutritionShareCodec.encode(NutritionSharePayload.Dish(draft)))
        val decoded = FamilyWire.request(FamilyWire.encode(request)) as FamilyRequest.PublishDish
        assertEquals(request, decoded)
        val dish = (NutritionShareCodec.decode(decoded.encoded) as NutritionSharePayload.Dish).draft
        assertEquals(200.0, dish.cookedGrams, 0.00001)
        assertEquals(250.0, dish.ingredients.single().grams, 0.00001)
        assertEquals(1L, dish.recipeId)
        assertEquals(1L, dish.ingredients.single().productId)
        assertTrue(runCatching { FamilyRequest.PublishDish(UUID.randomUUID(), NutritionShareCodec.encode(NutritionSharePayload.Recipe(RecipeTemplate(0, "Рецепт", listOf(RecipeSlot("Яйца", 250.0)))))) }.isFailure)
    }
}
