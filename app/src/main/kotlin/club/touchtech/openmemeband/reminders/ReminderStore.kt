package club.touchtech.openmemeband.reminders

import android.content.Context
import club.touchtech.openmemeband.protocol.nutrition.Meal
import java.time.LocalDate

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
            value.mealTimes.forEach { (meal, minute) -> editor.putInt("meal_${meal.name}", minute) }
            editor.apply()
        }
    }

    fun history(): ReminderHistory = ReminderHistory(
        processed = pref.getStringSet("processed", emptySet()).orEmpty().toSet(),
        waterDate = date("water_date"),
        waterMl = pref.getInt("water_ml", 0),
        lastWeightReminder = date("last_weight_reminder"),
    )

    private fun date(key: String): LocalDate? = pref.getString(key, null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** Persist before dispatch to avoid duplicate alerts after process death. */
    fun saveHistory(value: ReminderHistory): Boolean = pref.edit()
        .putStringSet("processed", value.processed)
        .putString("water_date", value.waterDate?.toString())
        .putInt("water_ml", value.waterMl)
        .putString("last_weight_reminder", value.lastWeightReminder?.toString()).commit()

    companion object {
        val lock = Any()
    }
}
