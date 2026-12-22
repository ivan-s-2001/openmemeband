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
    fun waterRequiresKnownStoredProvenanceAndRejectsJumps() {
        val known = FatEstimateInputs(LegacyScaleFatEstimator.ALGORITHM_ID, 180, 30, 1)
        fun reading(fat: Double, provenance: FatEstimateInputs = known) =
            BodyMeasurement(1, 80.0, fat, 450.0, MeasurementSource.BLE, fatEstimate = provenance)
        assertNull(legacyWaterPercent(BodyMeasurement(1, 80.0, 25.0)))
        assertNull(legacyWaterPercent(reading(25.0, known.copy(algorithm = "unknown"))))
        assertEquals(51.45, legacyWaterPercent(reading(25.0))!!, 0.001)
        assertNull(legacyWaterPercent(reading(5.0)))
        assertNull(legacyWaterPercent(reading(63.0)))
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
