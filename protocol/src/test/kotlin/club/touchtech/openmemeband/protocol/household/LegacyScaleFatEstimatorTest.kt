package club.touchtech.openmemeband.protocol.household

import club.touchtech.openmemeband.protocol.household.LegacyScaleFatEstimator.Input
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LegacyScaleFatEstimatorTest {
    @Test fun communityLegacyMaleReferenceVector() {
        // Public MiScaleBodyComposition Test fixture: 70.7kg, 442Ω, 182cm, age29, male.
        // Expected from the pinned formula, not a clinically validated device result.
        val result = assertNotNull(LegacyScaleFatEstimator.estimate(Input(70.7, 442.0, 182, 29, 1)))
        assertEquals(15.8750789250, result.fatPercent, 1e-8)
        assertEquals(11.2236808, result.fatMassKg, 1e-8)
    }

    @Test fun femaleAgeAndWeightBranchesAndMassConsistency() {
        val result = assertNotNull(LegacyScaleFatEstimator.estimate(Input(75.0, 550.0, 157, 60, 2)))
        assertEquals(43.281837824, result.fatPercent, 1e-8)
        assertEquals(32.461378368, result.fatMassKg, 1e-8)
        assertEquals(result.fatPercent * 75 / 100, result.fatMassKg, 1e-10)
        val lower = assertNotNull(LegacyScaleFatEstimator.estimate(Input(48.0, 600.0, 158, 30, 2)))
        assertEquals(25.1099187, lower.fatPercent, 1e-8)
    }

    @Test fun impedanceAndRealProfileInputsMatter() {
        val input = Input(103.0, 485.0, 175, 25, 1)
        val baseline = assertNotNull(LegacyScaleFatEstimator.estimate(input))
        val higherR = assertNotNull(LegacyScaleFatEstimator.estimate(input.copy(impedanceOhms = 650.0)))
        val tall = assertNotNull(LegacyScaleFatEstimator.estimate(input.copy(heightCm = 185)))
        assertTrue(higherR.fatPercent > baseline.fatPercent)
        assertTrue(tall.fatPercent < baseline.fatPercent)
        assertEquals(35.526875, baseline.fatMassKg, 1e-8)
    }

    @Test fun missingInvalidOrOutOfScopeInputsDoNotInventFat() {
        val input = Input(80.0, 500.0, 175, 35, 1)
        listOf(input.copy(ageYears = 17), input.copy(ageYears = 100), input.copy(sex = 0),
            input.copy(heightCm = 0), input.copy(impedanceOhms = 0.0),
            input.copy(impedanceOhms = Double.NaN), input.copy(weightKg = Double.POSITIVE_INFINITY),
            input.copy(weightKg = 151.0), Input(35.0, 500.0, 200, 30, 1),
            Input(150.0, 1500.0, 120, 99, 2)).forEach {
            assertNull(LegacyScaleFatEstimator.estimate(it))
        }
    }

    @Test fun supportedAdditionalMetricsMatchPinnedReferenceWithoutArtificialClamps() {
        val input = Input(70.7, 442.0, 182, 29, 1)
        val fat = assertNotNull(LegacyScaleFatEstimator.estimate(input)).fatPercent
        val value = assertNotNull(LegacyScaleFatEstimator.additionalComposition(input, fat))
        assertEquals(57.7096958574, assertNotNull(value.waterPercent), 1e-8)
        assertEquals(3.0288836043, assertNotNull(value.boneMassKg), 1e-8)
        assertEquals(56.4474355957, assertNotNull(value.softLeanMassKg), 1e-8)
        assertEquals(input.weightKg, input.weightKg * fat / 100 + value.boneMassKg!! + value.softLeanMassKg!!, 1e-8)
        val female = Input(75.0, 550.0, 157, 60, 2)
        val femaleFat = assertNotNull(LegacyScaleFatEstimator.estimate(female)).fatPercent
        val femaleValue = assertNotNull(LegacyScaleFatEstimator.additionalComposition(female, femaleFat))
        assertEquals(40.4967677937, assertNotNull(femaleValue.waterPercent), 1e-8)
        assertEquals(2.5138286774, assertNotNull(femaleValue.boneMassKg), 1e-8)
        assertNull(LegacyScaleFatEstimator.additionalComposition(input, fat + 1))
        assertNull(LegacyScaleFatEstimator.additionalComposition(input.copy(ageYears = 17), fat))
        assertNull(LegacyScaleFatEstimator.additionalComposition(input, Double.NaN))
    }

    @Test fun noSaturatedValuesOrImpossibleMassesAcrossInputGrid() {
        var observed = 0
        for (sex in 1..2) for (height in 120..220 step 10) for (age in 18..98 step 10) {
            for (weight in 20..150 step 5) for (resistance in 100..1500 step 100) {
                val input = Input(weight.toDouble(), resistance.toDouble(), height, age, sex)
                val fat = LegacyScaleFatEstimator.estimate(input) ?: continue
                val composition = assertNotNull(LegacyScaleFatEstimator.additionalComposition(input, fat.fatPercent))
                observed++
                val lean = weight - fat.fatMassKg
                composition.waterPercent?.let { assertTrue(it in 35.0..<65.0 && weight * it / 100 <= lean + 1e-9) }
                composition.boneMassKg?.let { assertTrue(it in 0.5..5.2 && it < lean) }
                composition.softLeanMassKg?.let { assertEquals(lean, it + composition.boneMassKg!!, 1e-8) }
            }
        }
        assertTrue(observed > 1000)
    }
}
