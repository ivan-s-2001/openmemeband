package club.touchtech.openmemeband.ui.settings

import club.touchtech.openmemeband.features.BodyGoalDirection
import club.touchtech.openmemeband.features.HealthLifestyleGoals
import club.touchtech.openmemeband.features.LifestyleActivityLevel
import club.touchtech.openmemeband.protocol.features.UserProfile
import club.touchtech.openmemeband.protocol.nutrition.NutritionGoalMode
import club.touchtech.openmemeband.protocol.nutrition.NutritionMacroStrategy
import club.touchtech.openmemeband.protocol.nutrition.NutritionSettings
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileQuestionnaireDraftTest {
    private val today = LocalDate.of(2026, 12, 22)
    private val complete = QuestionnaireDraft(direction = BodyGoalDirection.MAINTAIN, sex = 1, birthDay = "12", birthMonth = "6",
        birthYear = "1995", height = "180", weight = "85", activity = LifestyleActivityLevel.LIGHT)

    @Test fun noProfileFabricationAndInvalidBirthdayRejected() {
        val empty = QuestionnaireDraft()
        assertFalse(empty.valid(ProfileQuestion.SEX, today))
        assertFalse(empty.valid(ProfileQuestion.BIRTHDAY, today))
        assertNull(empty.profileInput(today))
        assertFalse(complete.copy(birthDay = "31", birthMonth = "2").valid(ProfileQuestion.BIRTHDAY, today))
        assertFalse(complete.copy(birthYear = "2030").valid(ProfileQuestion.BIRTHDAY, today))
        assertFalse(complete.copy(sex = 0).valid(ProfileQuestion.SEX, today))
    }

    @Test fun maintenanceSkipsUnneededQuestionsAndUsesSharedStrategy() {
        assertFalse(ProfileQuestion.TARGET in complete.steps)
        assertFalse(ProfileQuestion.PACE in complete.steps)
        assertTrue(complete.valid(ProfileQuestion.REVIEW, today))
        val balanced = complete.preview(today)
        val higherProtein = complete.copy(strategy = NutritionMacroStrategy.PROTEIN_EMPHASIS).preview(today)
        assertNotNull(balanced.kcal)
        assertEquals(balanced.kcal, higherProtein.kcal)
        assertTrue(requireNotNull(higherProtein.protein) > requireNotNull(balanced.protein))
    }

    @Test fun losePlanUsesExistingMilestoneAndPaceLimits() {
        val weight = complete.copy(weight = "110", direction = BodyGoalDirection.LOSE)
        val suggestedTarget = requireNotNull(firstLossTarget(weight.profileInput(today)))
        val suggestedPace = requireNotNull(suggestedLossPace(weight.profileInput(today), weight.activity, suggestedTarget))
        val plan = weight.copy(target = decimalString(suggestedTarget), pace = decimalString(suggestedPace))
        assertTrue(plan.valid(ProfileQuestion.REVIEW, today))
        assertTrue(suggestedPace <= 0.5)
        assertNotNull(plan.preview(today).kcal)
        assertFalse(weight.copy(target = "120").valid(ProfileQuestion.TARGET, today))
        assertFalse(weight.copy(pace = "1.1").valid(ProfileQuestion.PACE, today))
        assertNull(weight.copy(target = "40", pace = "0.5").preview(today).kcal)
    }

    @Test fun questionnaireAndCanonicalGoalRejectUnsafeTargetAndMinor() {
        val adult = complete.copy(direction = BodyGoalDirection.LOSE, weight = "100", target = "50", pace = "0.5")
        assertFalse(adult.valid(ProfileQuestion.TARGET, today))
        assertFalse(adult.valid(ProfileQuestion.REVIEW, today))
        val minor = adult.copy(birthYear = "2010", target = "95")
        assertFalse(minor.valid(ProfileQuestion.TARGET, today))
        assertFalse(minor.valid(ProfileQuestion.REVIEW, today))
        assertFalse(minor.copy(target = "", pace = "").valid(ProfileQuestion.REVIEW, today))
        assertTrue(adult.copy(target = "90").valid(ProfileQuestion.REVIEW, today))
    }

    @Test fun unsupportedProfileDoesNotInventNutritionAndManualIsPreserved() {
        val minor = complete.copy(birthYear = "2010")
        assertTrue(minor.valid(ProfileQuestion.REVIEW, today))
        assertNull(minor.preview(today).kcal)
        val manual = NutritionTargets(kcal = 2375.0, waterMl = 1800)
        val plan = minor.copy(mode = NutritionGoalMode.MANUAL, existingNutrition = NutritionSettings(NutritionGoalMode.MANUAL, manual))
        assertEquals(manual, plan.preview(today))
    }

    @Test fun knownWeightAndConfirmedScaleOriginPreserveGoalData() {
        val existing = UserProfile(172, 70.0f, today.minusYears(30), 2)
        val oldGoals = HealthLifestyleGoals(bodyDirection = BodyGoalDirection.LOSE, targetWeightKg = 70.0, activityLevel = LifestyleActivityLevel.LIGHT,
            targetFatMassKg = 13.0, workoutsPerWeek = 3)
        val initial = QuestionnaireDraft.from(existing, 68.35, oldGoals, NutritionSettings())
        assertEquals(WizardWeightSource.EXISTING, initial.weightSource)
        assertEquals(68.35, requireNotNull(initial.weightKg), 0.000001)
        assertTrue(initial.validTarget(today)) // Existing goal reached, not an invalid new loss target.
        val measured = initial.measured(67.8)
        assertEquals(WizardWeightSource.SCALE, measured.weightSource)
        assertEquals(67.8, requireNotNull(measured.weightKg), 0.000001)
        assertEquals(13.0, measured.goals().targetFatMassKg)
        assertEquals(3, measured.goals().workoutsPerWeek)
        assertEquals(2, measured.sex)
        assertEquals("", measured.changing(BodyGoalDirection.GAIN).target)
    }
}
