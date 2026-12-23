package club.touchtech.openmemeband.reminders

import club.touchtech.openmemeband.protocol.nutrition.Meal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

// Keep the initial ordinals stable for previously issued Android notification IDs.
internal enum class ReminderKind {
    BREAKFAST, LUNCH, DINNER, SNACK, SNACK_2, SNACK_3, WATER, WEIGHT, DIARY,
    STEPS, TRAINING, PRESSURE, BEDTIME, POSITIVE_DIARY, POSITIVE_TRAINING, POSITIVE_STEPS, TRAINING_REVIEW, DISH_EXPIRY,
}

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
    val steps: Boolean = false,
    val training: Boolean = false,
    val pressure: Boolean = false,
    val bedtime: Boolean = false,
    val motivation: Boolean = false,
    val stepsTime: Int = 17 * 60,
    val trainingTime: Int = 18 * 60,
    val trainingWeekdays: Set<DayOfWeek> = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY),
    val pressureTime: Int = 9 * 60 + 30,
    val pressureDays: Int = 7,
    val bedtimeTime: Int = 21 * 60,
    val motivationTime: Int = 18 * 60,
    val trainingReview: Boolean = false,
    val trainingReviewTime: Int = 20 * 60 + 30,
    val dishExpiry: Boolean = false,
    val dishExpiryTime: Int = 10 * 60,
) {
    val enabled: Boolean get() = meals || water || weight || diary || steps || training || pressure || bedtime || motivation || trainingReview || dishExpiry
}

internal data class ReminderFacts(
    val enabledMeals: Set<Meal>,
    val recordedMeals: Set<Meal>,
    val waterMl: Int,
    val waterGoalMl: Int?,
    val lastWeight: LocalDate?,
    val diaryComplete: Boolean,
    /** A null observation means no trustworthy recent record, not zero activity. */
    val stepsToday: Int? = null,
    val stepGoal: Int? = null,
    val stepsFresh: Boolean = false,
    val trainedToday: Boolean = false,
    val trainingInProgress: Boolean = false,
    val lastPressure: LocalDate? = null,
    val observedNights: Int = 0,
    val completeDiaryDays: Int = 0,
    val trainingDays: Int = 0,
    val trainingReviewDue: Boolean = false,
    val dishExpiryDue: Boolean = false,
)

internal data class ReminderHistory(
    val processed: Set<String> = emptySet(),
    val waterDate: LocalDate? = null,
    val waterMl: Int = 0,
    val lastWeightReminder: LocalDate? = null,
    val lastPressureReminder: LocalDate? = null,
    val lastMotivation: LocalDate? = null,
    val lastAlert: LocalDateTime? = null,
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
        runCatching { LocalDate.parse(key.substringBefore('|')) }.getOrNull()?.let { it >= day.minusDays(8) && it <= day.plusDays(2) } == true
    }
    var waterDate = history.waterDate
    var waterMl = history.waterMl
    var lastWeight = history.lastWeightReminder
    var lastPressure = history.lastPressureReminder
    var lastMotivation = history.lastMotivation
    val due = mutableListOf<ReminderKind>()
    // Combine overlapping slots into a single Android notification and avoid repeatedly
    // interrupting the user in adjacent worker wakes. Deferred slots remain eligible in their window.
    val cooldown = history.lastAlert?.let { ChronoUnit.MINUTES.between(it, now) in -30..29 } == true
    fun at(slot: Int): Boolean =
        slot in 0..1439 &&
            minute - slot in 0..74 &&
            !quietAt(slot, settings.quietStart, settings.quietEnd) &&
            !quietAt(minute, settings.quietStart, settings.quietEnd)

    fun process(kind: ReminderKind, slot: Int, suppress: Boolean, distinctSlot: Boolean = false): Boolean {
        if (!at(slot)) return false
        // Editing today's notification time must not send a second reminder for the same meal.
        val key = "$day|${kind.name}" + if (distinctSlot) "|$slot" else ""
        if (key in processed) return false
        if (suppress) {
            processed.add(key)
            return false
        }
        if (cooldown) return false
        processed.add(key)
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
                process(ReminderKind.WATER, slot, increased ||
                    facts.diaryComplete ||
                    facts.waterGoalMl?.let { facts.waterMl >= it } == true, distinctSlot = true)
                if (key in processed) {
                    waterDate = day
                    waterMl = facts.waterMl
                }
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
    // The local batch store records the actual date marker before delivery. No candidate,
    // completed stock, changed date or already notified date must become a new alert.
    if (settings.dishExpiry && facts.dishExpiryDue) process(ReminderKind.DISH_EXPIRY, settings.dishExpiryTime, false)

    // A movement reminder must never turn missing or stale telemetry into a claim of inactivity.
    val observedProgress = facts.stepsToday?.takeIf { it >= 0 }
    val stepGoal = facts.stepGoal?.takeIf { it > 0 }
    if (settings.steps && observedProgress != null && stepGoal != null && facts.stepsFresh) {
        process(ReminderKind.STEPS, settings.stepsTime, observedProgress >= stepGoal)
    }
    // A recurring workout is the user's intent, not an inference that they haven't moved.
    if (settings.training && now.dayOfWeek in settings.trainingWeekdays) {
        process(ReminderKind.TRAINING, settings.trainingTime, facts.trainedToday || facts.trainingInProgress)
    }
    if (settings.pressure && facts.lastPressure != null && facts.lastPressure <= day) {
        val recent = listOfNotNull(facts.lastPressure, lastPressure?.takeIf { it <= day }).max()
        if (ChronoUnit.DAYS.between(recent, day) >= settings.pressureDays.coerceIn(1, 30) &&
            process(ReminderKind.PRESSURE, settings.pressureTime, false)) lastPressure = day
    }
    // No fabricated sleep estimate: at least two recorded nights are necessary, and the owner
    // chooses their reminder time. The text is a neutral invitation to wind down.
    if (settings.bedtime && facts.observedNights >= 2) process(ReminderKind.BEDTIME, settings.bedtimeTime, false)

    if (settings.trainingReview && facts.trainingReviewDue && !facts.trainingInProgress) {
        process(ReminderKind.TRAINING_REVIEW, settings.trainingReviewTime, false)
    }

    // Positive feedback is optional, at most once in seven days, and tied to actual observations.
    // No calorie adherence judgments, weight-loss praise, streak-loss warnings or pressure.
    val motivationReady = lastMotivation == null || lastMotivation > day || ChronoUnit.DAYS.between(lastMotivation, day) >= 7
    if (settings.motivation && motivationReady) {
        val milestone = when {
            facts.completeDiaryDays >= 3 -> ReminderKind.POSITIVE_DIARY
            facts.trainingDays >= 2 -> ReminderKind.POSITIVE_TRAINING
            observedProgress != null && stepGoal != null && observedProgress >= stepGoal && facts.stepsFresh -> ReminderKind.POSITIVE_STEPS
            else -> null
        }
        if (milestone != null && process(milestone, settings.motivationTime, false)) lastMotivation = day
    }
    return ReminderResult(due, ReminderHistory(processed, waterDate, waterMl, lastWeight,
        lastPressure, lastMotivation, if (due.isEmpty()) history.lastAlert else now))
}
