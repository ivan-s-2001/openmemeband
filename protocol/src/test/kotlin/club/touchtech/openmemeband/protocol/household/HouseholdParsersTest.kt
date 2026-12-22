package club.touchtech.openmemeband.protocol.household

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class HouseholdParsersTest {
    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    // Constructed from the published legacy service-data format, not a physical device capture.
    private val date = bytes(0xea, 0x07, 12, 22, 8, 30, 45)
    private fun v2(flags: Int = 0x22, unit: Int = 0x02, weight: Int = 20_600, impedance: Int = 485) =
        bytes(unit, flags) + date + bytes(impedance and 0xff, impedance shr 8, weight and 0xff, weight shr 8)

    @Test fun settledScale2WeightAndRealImpedance() {
        val result = assertNotNull(XiaomiScaleParser.parse(XiaomiScaleModel.MI_BODY_COMPOSITION_SCALE_2, v2()))
        assertEquals(103.0, result.weightKg)
        assertEquals(485.0, result.impedanceOhms)
        assertEquals(LocalDateTime.of(2026, 12, 22, 8, 30, 45), result.deviceTime)
    }

    @Test fun unstableStepOffAndMalformedFramesAreNotSaved() {
        val model = XiaomiScaleModel.MI_BODY_COMPOSITION_SCALE_2
        for (frame in listOf(v2(flags = 0x02), v2(flags = 0xa2), v2(unit = 0xff),
            v2(impedance = 0), v2(impedance = 3000), v2(weight = 0), v2(weight = 32_000), v2().copyOf(12))) {
            assertNull(XiaomiScaleParser.parse(model, frame))
        }
        assertNull(XiaomiScaleParser.parse(XiaomiScaleModel.MI_SCALE_V1, v2()))
    }

    @Test fun weightOnlyAndPoundsConversion() {
        val model = XiaomiScaleModel.MI_BODY_COMPOSITION_SCALE_2
        val reading = assertNotNull(XiaomiScaleParser.parse(model, v2(flags = 0x20, unit = 3, weight = 20_000)))
        assertEquals(90.718474, reading.weightKg, 0.000001)
        assertNull(reading.impedanceOhms)
    }

    @Test fun scaleV1WeightAndTimestamp() {
        val model = XiaomiScaleModel.MI_SCALE_V1
        val frame = bytes(0x22, 0x78, 0x50) + date
        val reading = assertNotNull(XiaomiScaleParser.parse(model, frame))
        assertEquals(103.0, reading.weightKg)
        assertNull(reading.impedanceOhms)
        assertNull(XiaomiScaleParser.parse(model, frame.copyOf().also { it[0] = 0xa2.toByte() }))
    }

    @Test fun invalidScaleClockIsUnknownRatherThanInvented() {
        val frame = v2().also { it[4] = 0 }
        assertNull(assertNotNull(XiaomiScaleParser.parse(XiaomiScaleModel.MI_BODY_COMPOSITION_SCALE_2, frame)).deviceTime)
    }

    @Test fun standardBloodPressureOptionalFieldsAndArbitraryUserId() {
        val frame = bytes(0x1e, 120, 0, 80, 0, 93, 0) + date + bytes(68, 0, 97, 2, 0)
        val pressure = assertNotNull(BloodPressureParser.parse(frame))
        assertEquals(120.0, pressure.systolicMmHg)
        assertEquals(80.0, pressure.diastolicMmHg)
        assertEquals(93.0, pressure.meanArterialMmHg)
        assertEquals(68.0, pressure.pulseBpm)
        assertEquals(97, pressure.userId)
        assertEquals(2, pressure.status)
        assertEquals(LocalDateTime.of(2026, 12, 22, 8, 30, 45), pressure.deviceTime)
    }

    @Test fun standardKpaSfloatAndUnknownUser() {
        // 16.0 and 10.7 kPa encoded with exponent -1; unknown MAP (NaN).
        val frame = bytes(0x09, 160, 0xf0, 107, 0xf0, 0xff, 0x07, 0xff)
        val pressure = assertNotNull(BloodPressureParser.parse(frame))
        assertEquals(120.009869232, pressure.systolicMmHg, 0.000001)
        assertEquals(80.2566000489, pressure.diastolicMmHg, 0.000001)
        assertNull(pressure.meanArterialMmHg)
        assertNull(pressure.userId)
        assertNull(pressure.pulseBpm)
    }

    @Test fun malformedOrInvalidPressureIsRejected() {
        for (frame in listOf(bytes(0x10, 120, 0, 80, 0, 93, 0),
            bytes(0, 0xff, 7, 80, 0, 93, 0), bytes(0, 60, 0, 80, 0, 93, 0),
            bytes(0x20, 120, 0, 80, 0, 93, 0))) {
            assertNull(BloodPressureParser.parse(frame))
        }
    }
}
