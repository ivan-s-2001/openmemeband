package club.touchtech.openmemeband.reminders

import club.touchtech.openmemeband.protocol.nutrition.Meal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

internal enum class ReminderKind { BREAKFAST, LUNCH, DINNER, SNACK, SNACK_2, SNACK_3, WATER, WEIGHT, DIARY }

internal val defaultMealTimes = mapOf(
    Meal.BREAKFAST to 8 * 60, Meal.LUNCH to 13 * 60, Meal.DINNER to 19 * 60,
    Meal.SNACK to 16 * 60, Meal.SNACK_2 to 11 * 60, Meal.SNACK_3 to 17 * 60,
)

internal data class ReminderSettings(
    val meals: Boolean = false,
    val water: Boolean = false,
    val weight: Boolean = false,
    val diary: Boolean = false,
    val mealTimes: Map<Meal, Int> = defaultMealTimes,
    val waterStart: Int = 9 * 60,
    val waterHours: Int = 3,
    val weightTime: Int = 8 * 60 + 30,
    val weightDays: Int = 7,
    val diaryTime: Int = 20 * 60 + 30,
    val quietStart: Int = 22 * 60,
    val quietEnd: Int = 8 * 60,
) {
    val enabled: Boolean get() = meals || water || weight || diary
}

internal data class ReminderFacts(
    val enabledMeals: Set<Meal>,
    val recordedMeals: Set<Meal>,
    val waterMl: Int,
    val waterGoalMl: Int?,
    val lastWeight: LocalDate?,
    val diaryComplete: Boolean,
)

internal data class ReminderHistory(
    val processed: Set<String> = emptySet(),
    val waterDate: LocalDate? = null,
    val waterMl: Int = 0,
    val lastWeightReminder: LocalDate? = null,
)

internal data class ReminderResult(val due: List<ReminderKind>, val history: ReminderHistory)

internal fun quietAt(minute: Int, start: Int, end: Int): Boolean = when {
    start == end -> false
    start < end -> minute in start until end
    else -> minute >= start || minute < end
}

/** Wall-clock time, finite grace window, no yesterday's backlog. DST overlap remains one date/slot. */
internal fun evaluateReminders(
    now: LocalDateTime,
    settings: ReminderSettings,
    facts: ReminderFacts,
    history: ReminderHistory,
    notificationAllowed: Boolean,
): ReminderResult {
    if (!settings.enabled || !notificationAllowed) return ReminderResult(emptyList(), history)
    val day = now.toLocalDate()
    val minute = now.hour * 60 + now.minute
    val processed = history.processed.filterTo(mutableSetOf()) { key ->
        runCatching { LocalDate.parse(key.substringBefore('|')) }.getOrNull()?.let { it >= day.minusDays(8) } == true
    }
    var waterDate = history.waterDate
    var waterMl = history.waterMl
    var lastWeight = history.lastWeightReminder
    val due = mutableListOf<ReminderKind>()
    fun at(slot: Int): Boolean =
        slot in 0..1439 && minute - slot in 0..74 &&
            !quietAt(slot, settings.quietStart, settings.quietEnd) &&
            !quietAt(minute, settings.quietStart, settings.quietEnd)

    fun process(kind: ReminderKind, slot: Int, suppress: Boolean, distinctSlot: Boolean = false): Boolean {
        if (!at(slot)) return false
        // Editing today's notification time must not send a second reminder for the same meal.
        val key = "$day|${kind.name}" + if (distinctSlot) "|$slot" else ""
        if (!processed.add(key) || suppress) return false
        due += kind
        return true
    }

    if (settings.meals) {
        for (meal in facts.enabledMeals) {
            val kind = ReminderKind.valueOf(meal.name)
            process(kind, settings.mealTimes[meal] ?: defaultMealTimes.getValue(meal), meal in facts.recordedMeals || facts.diaryComplete)
        }
    }
    if (settings.water) {
        val interval = settings.waterHours.coerceIn(2, 8) * 60
        // Only the latest scheduled window; skip old windows instead of waking up to a burst.
        val slot = (settings.waterStart.coerceIn(0, 1439)..1439 step interval).lastOrNull { it <= minute }
        if (slot != null && at(slot)) {
            val key = "$day|WATER|$slot"
            if (key !in processed) {
                val previous = if (waterDate == day) waterMl else 0
                val increased = facts.waterMl > previous
                process(ReminderKind.WATER, slot, increased || facts.diaryComplete ||
                    facts.waterGoalMl?.let { facts.waterMl >= it } == true, distinctSlot = true)
                waterDate = day
                waterMl = facts.waterMl
            }
        }
        // A user may correct their water amount downward between windows. Don't treat old
        // higher totals as a new drink next time.
        if (waterDate == day && facts.waterMl < waterMl) waterMl = facts.waterMl
    }
    if (settings.weight) {
        val mostRecent = listOfNotNull(facts.lastWeight, history.lastWeightReminder).maxOrNull()
        val enoughDays = mostRecent == null || ChronoUnit.DAYS.between(mostRecent, day) >= settings.weightDays.coerceIn(1, 30)
        if (at(settings.weightTime) && enoughDays && process(ReminderKind.WEIGHT, settings.weightTime, false)) lastWeight = day
    }
    if (settings.diary) process(ReminderKind.DIARY, settings.diaryTime, facts.diaryComplete)
    return ReminderResult(due, ReminderHistory(processed, waterDate, waterMl, lastWeight))
}
