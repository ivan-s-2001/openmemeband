package club.touchtech.openmemeband.family

import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyLedgerTest {
    private val id = UUID.randomUUID()
    private fun snapshot(units: Long) = FamilySnapshot(batches = listOf(FamilyBatch(id, "Meal", 400000, units,
        FoodFacts(Nutrients(100.0, 3.0, 5.0, 10.0)), emptyList())))
    private fun response(units: Long) = FamilyResponse(FamilyReceipt.NONE, snapshot(units))
    private fun event(rev: Long, before: Long, after: Long) = FamilyEvent(rev, id, FamilyEventKind.STOCK, before, after)

    @Test fun offlineConcurrentPortionsNeverOverdraw() {
        val remaining = BatchMass.adjust(400000, 400000, 0, 300000)
        assertEquals(100000L, remaining)
        assertTrue(runCatching { BatchMass.adjust(400000, remaining, 0, 300000) }.isFailure)
        assertEquals(0L, BatchMass.adjust(400000, remaining, 0, 100000))
        assertEquals(200000L, BatchMass.adjust(400000, remaining, 100000, 0))
    }

    @Test fun authenticatedRecordsMonotonicAndTamperDetected() {
        val old = FamilyCached(snapshot(400000), 1)
        val accepted = requireNotNull(reconcileFamily(old, response(100000), FamilyRevision(2, false, listOf(event(2, 400000, 100000)))))
        assertEquals(100000L, accepted.snapshot.batches.single().remaining)
        assertNull(reconcileFamily(accepted, response(400000), FamilyRevision(1, false, listOf(FamilyEvent(1, id, FamilyEventKind.SHARE_BATCH, after = 400000)))))
        assertNull(reconcileFamily(accepted, response(400000), null))
        assertNull(reconcileFamily(old, response(300000), FamilyRevision(2, false, listOf(event(2, 400000, 100000)))))
        assertEquals(accepted, reconcileFamily(accepted, FamilyResponse(FamilyReceipt.NONE, FamilySnapshot()),
            FamilyRevision(2, true, listOf(event(2, 400000, 100000)))))
    }

    @Test fun removedBatchCannotResurrectAndGapRepairs() {
        val old = FamilyCached(snapshot(100000), 2)
        val removed = requireNotNull(reconcileFamily(old, FamilyResponse(FamilyReceipt.NONE, FamilySnapshot()),
            FamilyRevision(3, false, listOf(FamilyEvent(3, id, FamilyEventKind.UNSHARE_BATCH)))))
        assertTrue(removed.snapshot.batches.isEmpty())
        assertNull(reconcileFamily(removed, response(100000), FamilyRevision(2, false, listOf(event(2, 400000, 100000)))))
        val gap = requireNotNull(reconcileFamily(old, response(50000), FamilyRevision(500, false, listOf(event(500, 100000, 50000)))))
        assertEquals(500L, gap.revision)
    }

    @Test fun protocolExtensionAndLegacy() {
        val request = FamilyRequest.Return(UUID.randomUUID(), UUID.randomUUID(), 1000)
        val raw = FamilyWire.encodeSync(request, 2)
        assertEquals(FamilyWire.SyncRequest(request, 2), FamilyWire.syncRequest(raw))
        assertEquals(FamilyWire.SyncRequest(FamilyRequest.Snapshot, null), FamilyWire.syncRequest(FamilyWire.encode(FamilyRequest.Snapshot)))
        val revision = FamilyRevision(2, false, listOf(event(2, 400000, 100000)))
        val response = response(100000)
        assertEquals(FamilyWire.SyncResponse(response, revision), FamilyWire.syncResponse(FamilyWire.encodeSync(response, revision), true))
        assertTrue(runCatching { FamilyRequest.Return(UUID.randomUUID(), UUID.randomUUID(), -1) }.isFailure)
    }
}
