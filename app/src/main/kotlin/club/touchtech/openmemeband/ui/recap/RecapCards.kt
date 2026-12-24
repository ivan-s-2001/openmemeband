package club.touchtech.openmemeband.ui.recap

import android.content.Context
import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.recap.RecapCard
import club.touchtech.openmemeband.recap.RecapSection
import club.touchtech.openmemeband.recap.RecapSnapshot
import club.touchtech.openmemeband.recap.RecapStat
import club.touchtech.openmemeband.recap.RecapWindow
import club.touchtech.openmemeband.recap.recapSections
import java.text.NumberFormat
import java.time.format.DateTimeFormatter

internal fun recapDateLabel(context: Context, window: RecapWindow): String {
    val locale = context.resources.configuration.locales[0]
    val date = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
    val start = window.start
    val last = window.endActual.minusDays(1)
    return when {
        start == last -> date.format(start)
        start.year == last.year && start.month == last.month -> "${start.dayOfMonth}–" + date.format(last)
        start.year == last.year -> DateTimeFormatter.ofPattern("d MMM", locale).format(start) + " – " + date.format(last)
        else -> date.format(start) + " – " + date.format(last)
    }
}

internal fun recapBrand(context: Context) = context.getString(if (BuildConfig.NUTRITION_ONLY) R.string.nutrition_app_name else R.string.app_name)

/** The exact same text model is used by the private carousel and exported graphics. */
internal fun recapCards(context: Context, snapshot: RecapSnapshot, includeBody: Boolean, includeNutritionAmounts: Boolean): List<RecapCard> {
    val locale = context.resources.configuration.locales[0]
    val whole = NumberFormat.getIntegerInstance(locale)
    val decimal = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }
    fun int(n: Number) = whole.format(n)
    fun num(n: Double) = decimal.format(n)
    fun text(id: Int) = context.getString(id)
    fun stat(n: Number, id: Int) = RecapStat(int(n), text(id))
    fun duration(seconds: Long): String {
        val min = seconds / 60
        return if (seconds in 1..59) context.getString(R.string.recap_seconds_value, int(seconds))
        else if (min >= 60) context.getString(R.string.recap_hours_minutes, int(min / 60), (min % 60).toInt())
        else context.getString(R.string.recap_minutes_value, int(min))
    }
    fun kg(n: Double) = context.getString(R.string.recap_kg, num(n))
    fun distance(meters: Long) = if (meters >= 1000) context.getString(R.string.recap_km, num(meters / 1000.0))
    else context.getString(R.string.gym_distance_value, meters)

    return recapSections(snapshot, includeBody).map { section ->
        when (section) {
            RecapSection.OVERVIEW -> {
                val summary = buildList {
                    if (snapshot.training.count > 0) add(stat(snapshot.training.count, R.string.recap_workouts))
                    if (snapshot.nutrition.isNotEmpty()) add(stat(snapshot.nutrition.size, R.string.recap_food_days))
                    if (snapshot.stepDays > 0) add(stat(snapshot.steps, R.string.recap_steps))
                }
                val hero = if (snapshot.window.days.size != 1) stat(snapshot.recordedDays, R.string.recap_data_days)
                else if (snapshot.training.count > 0) stat(snapshot.training.count, R.string.recap_workouts)
                else if (snapshot.stepDays > 0) stat(snapshot.steps, R.string.recap_steps)
                else if (snapshot.nutrition.isNotEmpty()) stat(snapshot.nutrition.sumOf { it.entries }, R.string.recap_food_entries)
                else stat(snapshot.recordedDays, R.string.recap_data_days)
                RecapCard(section, text(R.string.recap_title), hero, summary.filterNot { it.label == hero.label })
            }
            RecapSection.NUTRITION -> {
                val count = snapshot.nutrition.sumOf { it.entries }
                val daily = snapshot.window.days.size == 1
                val hero = if (daily) stat(count, R.string.recap_food_entries) else stat(snapshot.nutrition.size, R.string.recap_food_days)
                val details = buildList {
                    if (snapshot.foodStreak > 1) add(stat(snapshot.foodStreak, R.string.recap_food_streak))
                    else if (!daily) add(stat(count, R.string.recap_food_entries))
                    if (snapshot.confirmedDays > 0) add(stat(snapshot.confirmedDays, R.string.recap_confirmed_days))
                    if (includeNutritionAmounts) {
                        val kcal = if (daily) snapshot.nutrition.firstOrNull()?.kcal else snapshot.confirmedAverageKcal
                        if (kcal != null && kcal.isFinite()) add(RecapStat(context.getString(R.string.recap_kcal, int(kcal)),
                            text(if (daily) R.string.recap_logged_energy else R.string.recap_avg_confirmed_energy)))
                    }
                }
                RecapCard(section, text(R.string.nutrition_title), hero, details)
            }
            RecapSection.TRAINING -> {
                val details = buildList {
                    add(RecapStat(duration(snapshot.training.seconds), text(R.string.recap_workout_time)))
                    if (snapshot.liftedKg > 0) add(RecapStat(kg(snapshot.liftedKg), text(R.string.recap_workout_volume)))
                    if (snapshot.exerciseDistanceMeters > 0) add(RecapStat(distance(snapshot.exerciseDistanceMeters), text(R.string.gym_measure_distance)))
                    if (snapshot.workingSets > 0 && size < 3) add(stat(snapshot.workingSets, R.string.gym_metric_working_sets))
                }
                RecapCard(section, text(R.string.recap_training), stat(snapshot.training.count, R.string.recap_workouts), details)
            }
            RecapSection.ACTIVITY -> {
                val hero = if (snapshot.stepDays > 0) stat(snapshot.steps, R.string.recap_steps)
                else RecapStat(duration((snapshot.averageSleepMinutes ?: 0.0).toLong() * 60), text(R.string.recap_avg_sleep))
                val details = buildList {
                    if (snapshot.stepDays > 1) add(stat(snapshot.steps / snapshot.stepDays, R.string.recap_avg_steps))
                    if (snapshot.stepDays > 0) add(stat(snapshot.stepDays, R.string.recap_step_days))
                    if (snapshot.stepDays > 0 && snapshot.sleepDays > 0) add(RecapStat(duration((snapshot.averageSleepMinutes ?: 0.0).toLong() * 60), text(R.string.recap_avg_sleep)))
                    else if (snapshot.sleepDays > 0) add(stat(snapshot.sleepDays, R.string.recap_sleep_days))
                }
                RecapCard(section, text(R.string.recap_activity), hero, details)
            }
            RecapSection.BODY -> {
                val latest = snapshot.weight.last().weightKg
                val details = buildList {
                    add(stat(snapshot.weight.size, R.string.recap_weight_days))
                    if (snapshot.weightChange != null) {
                        val change = snapshot.weightChange
                        val sign = if (change > 0) "+" else ""
                        add(RecapStat(sign + kg(change), text(R.string.recap_weight_change)))
                        add(RecapStat(kg(snapshot.weight.first().weightKg), text(R.string.recap_first_weight)))
                    }
                }
                RecapCard(section, text(R.string.recap_body), RecapStat(kg(latest), text(R.string.recap_last_weight)), details)
            }
        }
    }
}
