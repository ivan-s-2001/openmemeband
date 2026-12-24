package club.touchtech.openmemeband.ui.measurements

import club.touchtech.openmemeband.health.BodyMeasurement
import club.touchtech.openmemeband.health.FatEstimateInputs
import club.touchtech.openmemeband.health.MeasurementSource
import club.touchtech.openmemeband.protocol.household.LegacyScaleFatEstimator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BodyAnalysisTest {
    @Test
    fun bmiUsesActualAdultHeight() {
        assertNull(screeningBmi(80.0, null, 180))
        assertNull(screeningBmi(80.0, 19, 180))
        assertNull(screeningBmi(80.0, 30, null))
        assertNull(screeningBmi(Double.NaN, 30, 180))
        assertEquals(24.691, screeningBmi(80.0, 30, 180)!!.value, 0.001)
        assertEquals(BmiCategory.REFERENCE, screeningBmi(80.0, 30, 180)!!.category)
        assertEquals(BmiCategory.UNDER, screeningBmi(70.0, 30, 200)!!.category)
        assertEquals(BmiCategory.ABOVE, screeningBmi(100.0, 30, 200)!!.category)
        assertEquals(BmiCategory.HIGH, screeningBmi(120.0, 30, 200)!!.category)
    }

    @Test
    fun compositionRequiresFatAndSameObservation() {
        assertNull(compositionMasses(BodyMeasurement(1, 100.0)))
        val composition = compositionMasses(BodyMeasurement(1, 80.0, 25.0))!!
        assertEquals(20.0, composition.fatKg, 0.0001)
        assertEquals(60.0, composition.fatFreeKg, 0.0001)
        assertEquals(0.25, composition.fraction, 0.0001)
    }

    @Test
    fun extraCompositionUsesOnlyOriginalAcceptedEstimate() {
        val known = FatEstimateInputs(LegacyScaleFatEstimator.ALGORITHM_ID, 182, 29, 1)
        val input = LegacyScaleFatEstimator.Input(70.7, 442.0, 182, 29, 1)
        val percent = requireNotNull(LegacyScaleFatEstimator.estimate(input)).fatPercent
        val reading = BodyMeasurement(1, 70.7, percent, 442.0, MeasurementSource.BLE, fatEstimate = known)
        val estimate = requireNotNull(legacyComposition(reading))
        assertEquals(57.70969586, estimate.waterPercent!!, 0.000001)
        assertEquals(3.02888360, estimate.boneMassKg!!, 0.000001)
        assertEquals(56.44743560, estimate.softLeanMassKg!!, 0.000001)
        assertNull(legacyComposition(BodyMeasurement(1, 70.7, percent)))
        assertNull(legacyComposition(reading.copy(fatEstimate = null)))
        assertNull(legacyComposition(reading.copy(fatEstimate = known.copy(algorithm = "unknown"))))
        assertNull(legacyComposition(reading.copy(fatEstimate = known.copy(ageYears = 40))))
        assertNull(legacyComposition(reading.copy(bodyFatPercent = percent + 3)))
    }

    @Test
    fun restingEnergyHasIndependentProfileGuards() {
        assertEquals(1780.0, restingEnergyEstimate(80.0, 30, 180, 1)!!, 0.001)
        assertEquals(1614.0, restingEnergyEstimate(80.0, 30, 180, 2)!!, 0.001)
        assertNull(restingEnergyEstimate(80.0, 18, 180, 1))
        assertNull(restingEnergyEstimate(80.0, 90, 180, 1))
        assertNull(restingEnergyEstimate(80.0, 30, 180, null))
        assertNull(restingEnergyEstimate(Double.NaN, 30, 180, 2))
    }
}
