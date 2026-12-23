package club.touchtech.openmemeband.ui.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NutritionDiaryMathTest {
    @Test
    fun unknownDataAndUnsetGoalStayUnknown() {
        assertNull(nutritionProgress(null, 100.0))
        assertNull(nutritionProgress(50.0, null))
        assertNull(nutritionProgress(null, null))
    }

    @Test
    fun actualRecordedZeroStaysZero() {
        assertEquals(0.0f, nutritionProgress(0.0, 100.0))
        assertEquals(.5f, nutritionProgress(50.0, 100.0))
    }

    @Test
    fun visualArcCapsAtFullButInputDataDoesNotChange() {
        assertEquals(1f, nutritionProgress(100.0, 100.0))
        assertEquals(1f, nutritionProgress(140.0, 100.0))
    }

    @Test
    fun invalidAmountsAndGoalsCannotCreateProgress() {
        assertNull(nutritionProgress(-1.0, 100.0))
        assertNull(nutritionProgress(50.0, 0.0))
        assertNull(nutritionProgress(Double.NaN, 100.0))
        assertNull(nutritionProgress(50.0, Double.POSITIVE_INFINITY))
    }

    @Test fun remainingBudgetIsExactForDisplayedNumbersAndSupportsOverGoal() {
        assertEquals(745, diaryRemaining(0.0, 745.0))
        assertEquals(20, diaryRemaining(725.0, 745.0))
        assertEquals(0, diaryRemaining(745.0, 745.0))
        assertEquals(-111, diaryRemaining(856.0, 745.0))
        assertEquals(-1, diaryRemaining(745.6, 745.0))
        assertNull(diaryRemaining(null, 745.0))
        assertNull(diaryRemaining(856.0, null))
        assertNull(diaryRemaining(Double.POSITIVE_INFINITY, 745.0))
    }
}
