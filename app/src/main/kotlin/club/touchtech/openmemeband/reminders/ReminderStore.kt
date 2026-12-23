package club.touchtech.openmemeband.reminders

import android.content.Context
import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.protocol.nutrition.Meal
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/** Local preferences, intentionally separate from wearable notification forwarding and family state. */
internal class ReminderStore(context: Context) {
    private val pref = context.applicationContext.getSharedPreferences("health_reminders", Context.MODE_PRIVATE)

    fun settings(): ReminderSettings = ReminderSettings(
        meals = pref.getBoolean("meals", false),
        water = pref.getBoolean("water", false),
        weight = pref.getBoolean("weight", false),
        diary = pref.getBoolean("diary", false),
        mealTimes = Meal.entries.associateWith { meal -> time("meal_${meal.name}", defaultMealTimes.getValue(meal)) },
        waterStart = time("water_start", 540),
        waterHours = pref.getInt("water_hours", 3).coerceIn(2, 8),
        weightTime = time("weight_time", 510),
        weightDays = pref.getInt("weight_days", 7).coerceIn(1, 30),
        diaryTime = time("diary_time", 1230),
        quietStart = time("quiet_start", 1320),
        quietEnd = time("quiet_end", 480),
        steps = !BuildConfig.NUTRITION_ONLY && pref.getBoolean("steps", false),
        training = pref.getBoolean("training", false),
        pressure = !BuildConfig.NUTRITION_ONLY && pref.getBoolean("pressure", false),
        bedtime = !BuildConfig.NUTRITION_ONLY && pref.getBoolean("bedtime", false),
        motivation = pref.getBoolean("motivation", false),
        trainingReview = pref.getBoolean("training_review", false),
        dishExpiry = pref.getBoolean("dish_expiry", false),
        dishExpiryTime = time("dish_expiry_time", 600),
        trainingReviewTime = time("training_review_time", 1230),
        stepsTime = time("steps_time", 1020),
        trainingTime = time("training_time", 1080),
        trainingWeekdays = pref.getStringSet("training_days", null)?.mapNotNull { name ->
            runCatching { DayOfWeek.valueOf(name) }.getOrNull()
        }?.toSet() ?: ReminderSettings().trainingWeekdays,
        pressureTime = time("pressure_time", 570),
        pressureDays = pref.getInt("pressure_days", 7).coerceIn(1, 30),
        bedtimeTime = time("bedtime_time", 1260),
        motivationTime = time("motivation_time", 1080),
    )

    private fun time(key: String, fallback: Int): Int = pref.getInt(key, fallback).coerceIn(0, 1439)

    fun save(value: ReminderSettings) {
        synchronized(lock) {
            val editor = pref.edit()
                .putBoolean("meals", value.meals).putBoolean("water", value.water)
                .putBoolean("weight", value.weight).putBoolean("diary", value.diary)
                .putInt("water_start", value.waterStart).putInt("water_hours", value.waterHours)
                .putInt("weight_time", value.weightTime).putInt("weight_days", value.weightDays)
                .putInt("diary_time", value.diaryTime)
                .putInt("quiet_start", value.quietStart).putInt("quiet_end", value.quietEnd)
                .putBoolean("steps", value.steps).putBoolean("training", value.training)
                .putBoolean("pressure", value.pressure).putBoolean("bedtime", value.bedtime)
                .putBoolean("motivation", value.motivation)
                .putBoolean("training_review", value.trainingReview).putInt("training_review_time", value.trainingReviewTime)
                .putBoolean("dish_expiry", value.dishExpiry).putInt("dish_expiry_time", value.dishExpiryTime)
                .putInt("steps_time", value.stepsTime).putInt("training_time", value.trainingTime)
                .putStringSet("training_days", value.trainingWeekdays.map { it.name }.toSet())
                .putInt("pressure_time", value.pressureTime).putInt("pressure_days", value.pressureDays)
                .putInt("bedtime_time", value.bedtimeTime).putInt("motivation_time", value.motivationTime)
            value.mealTimes.forEach { (meal, minute) -> editor.putInt("meal_${meal.name}", minute) }
            editor.apply()
        }
    }

    fun history(): ReminderHistory = ReminderHistory(
        processed = pref.getStringSet("processed", emptySet()).orEmpty().toSet(),
        waterDate = date("water_date"),
        waterMl = pref.getInt("water_ml", 0),
        lastWeightReminder = date("last_weight_reminder"),
        lastPressureReminder = date("last_pressure_reminder"),
        lastMotivation = date("last_motivation"),
        lastAlert = pref.getString("last_alert", null)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() },
    )

    private fun date(key: String): LocalDate? = pref.getString(key, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** Persist before dispatch to avoid duplicate alerts after process death. */
    fun saveHistory(value: ReminderHistory): Boolean = pref.edit()
        .putStringSet("processed", value.processed)
        .putString("water_date", value.waterDate?.toString())
        .putInt("water_ml", value.waterMl)
        .putString("last_weight_reminder", value.lastWeightReminder?.toString())
        .putString("last_pressure_reminder", value.lastPressureReminder?.toString())
        .putString("last_motivation", value.lastMotivation?.toString())
        .putString("last_alert", value.lastAlert?.toString()).commit()

    companion object {
        val lock = Any()
    }
}
