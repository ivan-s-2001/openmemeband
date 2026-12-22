package club.touchtech.openmemeband.protocol.household

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ScaleWeighingSessionTest {
    private val t = 1_800_000_000_000L
    private fun measuring(kg: Double) = ScaleFrame(ScaleFramePhase.MEASURING, ScaleReading(kg, null, null))
    private fun stable(kg: Double, impedance: Double? = null, date: LocalDateTime? = null) =
        ScaleFrame(ScaleFramePhase.STABLE, ScaleReading(kg, impedance, date))
    private val removed = ScaleFrame(ScaleFramePhase.REMOVED, null)

    @Test fun liveFlagsAreSeparateFromSavedResults() {
        val frame = byteArrayOf(2, 0, 0xea.toByte(), 7, 12, 22, 8, 30, 45, 0, 0, 0x78, 0x50)
        val live = assertNotNull(XiaomiScaleParser.liveScale2(frame))
        assertEquals(ScaleFramePhase.MEASURING, live.phase)
        assertEquals(103.0, live.reading?.weightKg)
        assertNull(XiaomiScaleParser.parse(XiaomiScaleModel.MI_BODY_COMPOSITION_SCALE_2, frame))
        frame[1] = 0x20
        assertEquals(ScaleFramePhase.STABLE, XiaomiScaleParser.liveScale2(frame)?.phase)
        frame[1] = 0xa0.toByte()
        assertEquals(ScaleFramePhase.REMOVED, XiaomiScaleParser.liveScale2(frame)?.phase)
        assertNull(XiaomiScaleParser.parse(XiaomiScaleModel.MI_BODY_COMPOSITION_SCALE_2, frame))
    }

    @Test fun replayAndIncidentalLightLoadDoNotAutoOpen() {
        val m = ScaleWeighingMachine()
        m.watchStarted(t)
        m.accept(stable(103.0), t, null)
        m.accept(stable(103.0), t + 100, t - 60_000)
        m.accept(measuring(3.0), t + 200, null)
        assertNull(m.session)
    }

    @Test fun liveWeightAndImpedanceUseOneSessionAndDismissSuppressesReplay() {
        val m = ScaleWeighingMachine()
        m.watchStarted(t)
        m.accept(measuring(102.0), t + 100, null)
        val id = assertNotNull(m.session).id
        assertEquals(WeighingStage.WEIGHING, m.session?.stage)
        m.accept(stable(103.0), t + 1_000, t + 1_000)
        assertEquals(WeighingStage.COMPOSITION, m.session?.stage)
        m.accept(stable(103.0, 480.0), t + 2_000, t + 1_000)
        assertEquals(id, m.session?.id)
        assertEquals(WeighingStage.READY, m.session?.stage)
        assertEquals(480.0, m.session?.reading?.impedanceOhms)
        m.dismiss()
        m.accept(stable(103.0, 480.0), t + 2_100, t + 1_000)
        m.accept(measuring(103.0), t + 2_200, null)
        assertNull(m.session)
        m.accept(removed, t + 3_000, null)
        m.accept(measuring(50.0), t + 4_000, null)
        assertEquals(WeighingStage.WEIGHING, m.session?.stage)
    }

    @Test fun compositionTimeoutFinalizesWeightOnlyAndUnrelatedBiaIgnored() {
        val m = ScaleWeighingMachine()
        m.watchStarted(t)
        m.accept(measuring(103.0), t, null)
        m.accept(stable(103.0), t + 100, null)
        m.accept(stable(58.0, 430.0), t + 200, null)
        assertEquals(WeighingStage.COMPOSITION, m.session?.stage)
        m.tick(t + 12_100)
        assertEquals(WeighingStage.READY, m.session?.stage)
        assertEquals(103.0, m.session?.reading?.weightKg)
        assertNull(m.session?.reading?.impedanceOhms)
    }

    @Test fun freshClockCanOpenWhenIntermediatePacketsMissedButOldClockCannot() {
        val m = ScaleWeighingMachine()
        m.watchStarted(t)
        m.accept(stable(103.0, 485.0), t + 2_000, t + 1_000)
        assertEquals(WeighingStage.READY, m.session?.stage)
        m.dismiss()
        m.accept(stable(103.0, 485.0), t + 3_000, t + 1_000)
        assertNull(m.session)
    }

    @Test fun manualTimeoutAndForegroundInterruptionNeverProduceAReading() {
        val m = ScaleWeighingMachine()
        m.watchStarted(t)
        m.startManual(t)
        m.tick(t + 45_000)
        assertEquals(WeighingStage.TIMED_OUT, m.session?.stage)
        assertNull(m.session?.reading)
        m.startManual(t + 46_000)
        m.accept(measuring(99.9), t + 46_100, null)
        m.interrupt()
        assertEquals(WeighingStage.INTERRUPTED, m.session?.stage)
        assertNull(m.session?.reading)
    }
}
