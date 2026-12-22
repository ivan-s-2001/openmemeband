package club.touchtech.openmemeband.family

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyTransportTest {
    @Test fun changingTransportDoesNotChangeOperationIdentity() {
        val invite = FamilyInvite(UUID.randomUUID(), UUID.randomUUID(), FamilyWire.key())
        val request = FamilyRequest.Consume(UUID.randomUUID(), UUID.randomUUID(), 300000)
        val wifiChallenge = FamilyWire.randomBytes(32)
        val btChallenge = FamilyWire.randomBytes(32)
        val wifi = FamilyWire.seal(invite, wifiChallenge, false, FamilyWire.encodeSync(request, -1, true))
        val bt = FamilyWire.seal(invite, btChallenge, false, FamilyWire.encodeSync(request, -1, true))
        fun read(frame: ByteArray, challenge: ByteArray): FamilyRequest {
            val stream = ByteArrayOutputStream()
            FamilyWire.writeFrame(DataOutputStream(stream), frame)
            val packet = FamilyWire.readFrame(DataInputStream(ByteArrayInputStream(stream.toByteArray())))
            return FamilyWire.syncRequest(FamilyWire.open(invite, challenge, false, packet)).request
        }
        assertEquals(request, read(wifi, wifiChallenge))
        assertEquals(request, read(bt, btChallenge))
        assertTrue(runCatching { read(wifi, btChallenge) }.isFailure)
        // The owner receipt table keys group/peer/operation, independent of transport.
        assertEquals(read(wifi, wifiChallenge).operationId(), read(bt, btChallenge).operationId())
    }

    @Test fun streamFrameRefusesOversizeAndTruncation() {
        val oversized = ByteArrayOutputStream().also { DataOutputStream(it).writeInt(FamilyWire.MAX_FRAME + 1) }
        assertTrue(runCatching { FamilyWire.readFrame(DataInputStream(ByteArrayInputStream(oversized.toByteArray()))) }.isFailure)
        val truncated = ByteArrayOutputStream().also { DataOutputStream(it).writeInt(64) }
        assertTrue(runCatching { FamilyWire.readFrame(DataInputStream(ByteArrayInputStream(truncated.toByteArray()))) }.isFailure)
    }
}
