package club.touchtech.openmemeband.reminders

import club.touchtech.openmemeband.protocol.nutrition.Meal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderPolicyTest {
    private val today = LocalDate.of(2026, 12, 23)
    private fun time(h: Int, m: Int = 0): LocalDateTime = today.atTime(h, m)
    private val empty = ReminderFacts(setOf(Meal.BREAKFAST, Meal.DINNER), emptySet(), 0, null, null, false)

    @Test fun offAndDeniedDoNotAdvanceLedger() {
        val history = ReminderHistory(setOf("2026-12-22|WEIGHT"))
        for ((settings, allowed) in listOf(ReminderSettings() to true, ReminderSettings(meals = true) to false)) {
            val result = evaluateReminders(time(8), settings, empty, history, allowed)
            assertEquals(emptyList<ReminderKind>(), result.due)
            assertEquals(history, result.history)
        }
    }

    @Test fun enabledUnloggedMealRemindsOnlyOnce() {
        val settings = ReminderSettings(meals = true)
        val first = evaluateReminders(time(8, 15), settings, empty, ReminderHistory(), true)
        assertEquals(listOf(ReminderKind.BREAKFAST), first.due)
        assertTrue(evaluateReminders(time(8, 20), settings, empty, first.history, true).due.isEmpty())
        val changed = settings.copy(mealTimes = settings.mealTimes + (Meal.BREAKFAST to 510))
        assertTrue(evaluateReminders(time(8, 40), changed, empty, first.history, true).due.isEmpty())
    }

    @Test fun recordedMealOrDisabledSlotDoesNotRemind() {
        val settings = ReminderSettings(meals = true)
        val result = evaluateReminders(time(8, 15), settings,
            empty.copy(recordedMeals = setOf(Meal.BREAKFAST)), ReminderHistory(), true)
        assertTrue(result.due.isEmpty())
        // Even editing a meal out of the diary cannot nag again in the same window.
        assertTrue(evaluateReminders(time(8, 30), settings, empty, result.history, true).due.isEmpty())
        assertTrue(evaluateReminders(time(13, 30), settings, empty, result.history, true).due.isEmpty())
    }

    @Test fun completionSuppressesMealWaterAndDiary() {
        val settings = ReminderSettings(meals = true, water = true, diary = true, waterStart = 19 * 60, diaryTime = 19 * 60)
        val result = evaluateReminders(time(19), settings, empty.copy(diaryComplete = true), ReminderHistory(), true)
        assertTrue(result.due.isEmpty())
    }

    @Test fun waterRemindsInFreshWindowButSkipsNewEntryAndGoal() {
        val settings = ReminderSettings(water = true)
        val first = evaluateReminders(time(9), settings, empty, ReminderHistory(), true)
        assertEquals(listOf(ReminderKind.WATER), first.due)
        assertTrue(evaluateReminders(time(9, 15), settings, empty, first.history, true).due.isEmpty())
        val afterDrink = evaluateReminders(time(12), settings, empty.copy(waterMl = 250), first.history, true)
        assertTrue(afterDrink.due.isEmpty())
        val later = evaluateReminders(time(15), settings, empty.copy(waterMl = 250), afterDrink.history, true)
        assertEquals(listOf(ReminderKind.WATER), later.due)
        val reached = evaluateReminders(time(18), settings, empty.copy(waterMl = 900, waterGoalMl = 900), later.history, true)
        assertTrue(reached.due.isEmpty())
    }

    @Test fun weightCadenceRespectsMeasurementAndLastReminder() {
        val settings = ReminderSettings(weight = true, weightDays = 7)
        val first = evaluateReminders(time(8, 30), settings, empty, ReminderHistory(), true)
        assertEquals(listOf(ReminderKind.WEIGHT), first.due)
        assertTrue(evaluateReminders(time(8, 30).plusDays(1), settings, empty, first.history, true).due.isEmpty())
        val next = evaluateReminders(time(8, 30).plusDays(7), settings, empty, first.history, true)
        assertEquals(listOf(ReminderKind.WEIGHT), next.due)
        assertTrue(evaluateReminders(time(8, 30), settings, empty.copy(lastWeight = today), ReminderHistory(), true).due.isEmpty())
    }

    @Test fun quietHoursAndLateWindowsDontCatchUp() {
        assertTrue(quietAt(23 * 60, 22 * 60, 8 * 60))
        assertTrue(quietAt(7 * 60, 22 * 60, 8 * 60))
        assertFalse(quietAt(8 * 60, 22 * 60, 8 * 60))
        assertFalse(quietAt(1, 100, 100))
        val settings = ReminderSettings(diary = true, diaryTime = 23 * 60)
        assertTrue(evaluateReminders(time(23), settings, empty, ReminderHistory(), true).due.isEmpty())
        assertTrue(evaluateReminders(time(0).plusDays(1), settings, empty, ReminderHistory(), true).due.isEmpty())
        val meals = ReminderSettings(meals = true)
        assertTrue(evaluateReminders(time(10), meals, empty, ReminderHistory(), true).due.isEmpty())
    }

    @Test fun dateRolloverAndRepeatedDstHour() {
        val settings = ReminderSettings(meals = true)
        val first = evaluateReminders(time(8), settings, empty, ReminderHistory(), true)
        assertEquals(listOf(ReminderKind.BREAKFAST),
            evaluateReminders(time(8).plusDays(1), settings, empty, first.history, true).due)

        val zone = ZoneId.of("Europe/Berlin")
        val dstSettings = ReminderSettings(diary = true, diaryTime = 150, quietStart = 0, quietEnd = 0)
        val a = Instant.parse("2026-10-25T00:30:00Z").atZone(zone).toLocalDateTime()
        val b = Instant.parse("2026-10-25T01:30:00Z").atZone(zone).toLocalDateTime()
        assertEquals(a, b)
        val reminder = evaluateReminders(a, dstSettings, empty, ReminderHistory(), true)
        assertEquals(listOf(ReminderKind.DIARY), reminder.due)
        assertTrue(evaluateReminders(b, dstSettings, empty, reminder.history, true).due.isEmpty())
    }
}
