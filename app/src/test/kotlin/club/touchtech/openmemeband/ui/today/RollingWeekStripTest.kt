package club.touchtech.openmemeband.ui.today

import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.MealPlan
import club.touchtech.openmemeband.ui.nutrition.nutritionWeekDates
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class RollingWeekStripTest {
    @Test
    fun rollingPagesMatchNutritionAndStopAtToday() {
        val today = LocalDate.of(2026, 12, 24)
        for (i in 0L..30L) {
            val selected = today.minusDays(i)
            val dates = rollingWeekDates(selected, today)
            assertEquals(nutritionWeekDates(selected, today), dates)
            assertEquals(today.minusWeeks(i / 7), dates.last())
            assertEquals(7, dates.size)
        }
        assertEquals(today, rollingWeekEnd(today.plusDays(2), today))
    }

    @Test
    fun conventionalTwoLetterRussianWeekdays() {
        val monday = LocalDate.of(2026, 12, 21)
        assertEquals(listOf("ПН", "ВТ", "СР", "ЧТ", "ПТ", "СБ", "ВС"),
            (0L..6L).map { localizedWeekdayLabel(monday.plusDays(it), Locale.forLanguageTag("ru-RU")) })
        assertEquals("M", localizedWeekdayLabel(monday, Locale.US))
    }

    @Test
    fun fixedFourMealsPreserveRecordedLegacySnack() {
        assertEquals(listOf(Meal.BREAKFAST, Meal.LUNCH, Meal.DINNER, Meal.SNACK), MealPlan.DEFAULT.visible(emptyList()))
        assertEquals(listOf(Meal.BREAKFAST, Meal.LUNCH, Meal.DINNER, Meal.SNACK, Meal.SNACK_2), MealPlan.DEFAULT.visible(listOf(Meal.SNACK_2)))
    }
}
