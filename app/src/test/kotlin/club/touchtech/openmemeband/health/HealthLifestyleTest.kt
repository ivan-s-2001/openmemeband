package club.touchtech.openmemeband.health

import club.touchtech.openmemeband.features.BodyGoalDirection
import club.touchtech.openmemeband.features.DailyGoal
import club.touchtech.openmemeband.features.GoalKind
import club.touchtech.openmemeband.features.HealthLifestyleGoals
import club.touchtech.openmemeband.features.LifestyleActivityLevel
import club.touchtech.openmemeband.features.decodeActivityTargets
import club.touchtech.openmemeband.features.encodeActivityTargets
import club.touchtech.openmemeband.features.initialActivityTargets
import club.touchtech.openmemeband.protocol.features.UserProfile
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class HealthLifestyleTest {
    @Test fun noCompositionIsInventedFromWeightOrImpedance() {
        val weightOnly = BodyMeasurement(123, 80.0, impedanceOhms = 500.0)
        assertNull(weightOnly.fatMassKg)
        assertEquals(20.0, weightOnly.copy(bodyFatPercent = 25.0).fatMassKg!!, 0.0001)
    }

    @Test fun estimatedCompositionHasExplicitInputs() {
        val estimate = FatEstimateInputs("example-estimator", 180, 30, 1)
        val record = BodyMeasurement(123, 80.0, 25.0, 500.0, MeasurementSource.BLE, "device-reading", estimate)
        assertEquals(estimate, record.fatEstimate)
        assertEquals(20.0, record.fatMassKg!!, 0.0001)
        assertThrows(IllegalArgumentException::class.java) {
            BodyMeasurement(123, 80.0, 25.0, fatEstimate = estimate)
        }
    }

    @Test fun manualPressureKeepsRawValuesWithoutClinicalClassification() {
        val pressure = BloodPressureMeasurement(123, 180, 120, 110)
        assertEquals(180, pressure.systolicMmHg)
        assertEquals(MeasurementSource.MANUAL, pressure.source)
        assertNull(pressure.userSlot)
        assertThrows(IllegalArgumentException::class.java) { BloodPressureMeasurement(123, 100, 120) }
    }

    @Test fun canonicalGoalsRoundTripWithoutInventingOptionalTargets() {
        val goals = HealthLifestyleGoals(BodyGoalDirection.LOSE, 75.0, 0.25, LifestyleActivityLevel.LIGHT,
            3, "strength | mobility", "new", "none %", 7, 120, 80, 18.5, 22.0)
        assertEquals(goals, HealthLifestyleGoals.decode(HealthLifestyleGoals.encode(goals)))
        assertEquals(HealthLifestyleGoals(), HealthLifestyleGoals.decode(HealthLifestyleGoals.encode(HealthLifestyleGoals())))
        assertNull(HealthLifestyleGoals.decode("LOSE|75|0.25|LIGHT|3||||7|120|80").targetFatMassKg)
    }

    @Test fun activityTargetsRetainGoalsForHiddenRingsAndMigrateLegacyValues() {
        val profile = UserProfile(180, 80f, LocalDate.of(1990, 1, 1), 1, goalSteps = 7000)
        val targets = initialActivityTargets(profile, listOf(DailyGoal(GoalKind.SLEEP, 7)))
        assertEquals(GoalKind.entries.toSet(), targets.keys)
        assertEquals(7000, targets[GoalKind.STEPS])
        assertEquals(7, targets[GoalKind.SLEEP])
        assertEquals(targets, decodeActivityTargets(encodeActivityTargets(targets)))
    }

    @Test fun profileEditRecordsOnlyChangedWeightAndBandProjectionUsesCanonicalGoals() {
        val baseline = UserProfile(180, 80f, LocalDate.of(1990, 1, 1), 1)
        val current = HealthProfile(baseline, BodyMeasurement(123, 79.2))
        assertNull(current.manualWeightChange(79.2f.toDouble(), 456))
        assertEquals(78.9, current.manualWeightChange(78.9, 456)!!.weightKg, 0.0001)
        assertEquals(79.2, current.forBand(mapOf(GoalKind.STEPS to 9000))!!.weightKg.toDouble(), 0.0001)
        assertEquals(9000, current.forBand(mapOf(GoalKind.STEPS to 9000))!!.goalSteps)
        assertEquals(80f, baseline.weightKg)
        assertNull(HealthProfile(null, BodyMeasurement(123, 79.2)).forBand(emptyMap()))
        assertNull(HealthProfile(baseline, BodyMeasurement(123, 310.0)).forBand(emptyMap()))
    }

    @Test fun newestMeasurementWinsOverProfileFallbackButNoProfileIsFabricated() {
        val profile = UserProfile(180, 80f, LocalDate.of(1990, 1, 1), 1)
        assertEquals(80.0, HealthProfile(profile, null).currentWeightKg!!, 0.0001)
        assertEquals(79.2, HealthProfile(profile, BodyMeasurement(123, 79.2)).currentWeightKg!!, 0.0001)
        assertNull(HealthProfile(null, null).currentWeightKg)
    }
}
