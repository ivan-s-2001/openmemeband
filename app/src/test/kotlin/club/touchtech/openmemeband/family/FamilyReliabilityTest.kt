package club.touchtech.openmemeband.family

import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import java.io.Closeable
import java.io.DataInputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyReliabilityTest {
    @Test fun processRestartAcceptsEqualRevisionInDifferentOrderButRejectsChangedFacts() {
        val a = FamilyProduct(UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff"),
            FoodProduct(0, "A", FoodFacts(Nutrients(100.0, 2.0, 5.0, 9.0))))
        val b = FamilyProduct(UUID.fromString("00000000-0000-0000-0000-000000000001"),
            FoodProduct(0, "B", FoodFacts(Nutrients(100.0, 2.0, 5.0, 9.0))))
        val owner = FamilySnapshot(products = listOf(a, b))
        val cached = FamilyCached(FamilySnapshot(products = listOf(b, a)), 2)
        val version = FamilyRevision(2, false, listOf(FamilyEvent(2, b.id, FamilyEventKind.SHARE_PRODUCT)))
        assertNotNull(reconcileRecipeNotes(cached, FamilyResponse(FamilyReceipt.NONE, owner), version, true))
        val changed = owner.copy(products = listOf(a.copy(food = a.food.copy(name = "Different")), b))
        assertNull(reconcileRecipeNotes(cached, FamilyResponse(FamilyReceipt.NONE, changed), version, true))
    }

    private class FakeSocket : Closeable {
        var closed = false
        override fun close() { closed = true }
    }

    @Test fun admissionIsBoundedPerAddressAndEpochCancellationClosesAll() {
        val pool = FamilyTransportSessions(limit = 4, addressLimit = 2)
        val items = List(7) { FakeSocket() }
        assertTrue(pool.admit(items[0], 1, "a"))
        assertTrue(pool.admit(items[1], 1, "a"))
        assertFalse(pool.admit(items[2], 1, "a"))
        assertTrue(items[2].closed)
        assertTrue(pool.admit(items[3], 1, "b"))
        assertTrue(pool.admit(items[4], 2, "c"))
        assertFalse(pool.admit(items[5], 2, "d"))
        assertTrue(items[5].closed)
        pool.closeEpoch(1)
        assertTrue(items[0].closed && items[1].closed && items[3].closed)
        assertFalse(items[4].closed)
        assertTrue(pool.admit(items[6], 2, "d"))
        pool.closeAll()
        assertTrue(items[4].closed && items[6].closed)
    }

    @Test fun dripReadIsStoppedByWholeConnectionDeadline() {
        val executor = Executors.newSingleThreadExecutor()
        try {
            ServerSocket(0).use { server ->
                Socket("127.0.0.1", server.localPort).use { client ->
                    server.accept().use { accepted ->
                        accepted.soTimeout = 1000 // individual reads would continue
                        val sender = executor.submit {
                            runCatching {
                                repeat(100) {
                                    client.getOutputStream().write(1); client.getOutputStream().flush()
                                    Thread.sleep(25)
                                }
                            }
                        }
                        val start = System.nanoTime()
                        val failed = runCatching {
                            FamilyTransportDeadline.bounded(accepted, 180) {
                                DataInputStream(accepted.getInputStream()).readFully(ByteArray(100))
                            }
                        }.isFailure
                        assertTrue(failed && accepted.isClosed)
                        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 2000)
                        sender.cancel(true)
                    }
                }
            }
        } finally { executor.shutdownNow() }
    }

    @Test fun blockedWriteAndExplicitCancellationDoNotHang() {
        val pool = FamilyTransportSessions()
        val executor = Executors.newSingleThreadExecutor()
        try {
            ServerSocket(0).use { server ->
                Socket("127.0.0.1", server.localPort).use { client ->
                    server.accept().use { accepted ->
                        accepted.sendBufferSize = 4096
                        val start = System.nanoTime()
                        assertTrue(runCatching {
                            FamilyTransportDeadline.bounded(accepted, 300) {
                                val bytes = ByteArray(64 * 1024)
                                repeat(512) { accepted.getOutputStream().write(bytes) }
                            }
                        }.isFailure)
                        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 2000)
                    }
                }
                Socket("127.0.0.1", server.localPort).use { client ->
                    server.accept().use { accepted ->
                        assertTrue(pool.admit(accepted, 5, "loopback"))
                        val read = executor.submit<Boolean> { runCatching { accepted.getInputStream().read() }.isFailure }
                        pool.closeAll()
                        assertEquals(true, read.get(2, TimeUnit.SECONDS))
                    }
                }
            }
        } finally { executor.shutdownNow() }
    }
}
