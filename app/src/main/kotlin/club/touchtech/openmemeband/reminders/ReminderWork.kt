package club.touchtech.openmemeband.reminders

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.bodyMeasurements
import club.touchtech.openmemeband.health.currentMealPlan
import club.touchtech.openmemeband.health.nutritionDay
import club.touchtech.openmemeband.health.nutritionDayCompletion
import club.touchtech.openmemeband.health.nutritionDayTargets
import club.touchtech.openmemeband.health.nutritionTargets
import club.touchtech.openmemeband.health.nutritionWater
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Android may defer work (battery saver, Doze, reboot, force-stop); no exact alarms. */
class HealthReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        val preferences = ReminderStore(context)
        try {
            synchronized(ReminderStore.lock) {
                val settings = preferences.settings()
                if (!settings.enabled || !HealthReminders.canNotify(context)) return@synchronized
                val zone = ZoneId.systemDefault()
                val now = LocalDateTime.now(zone)
                val day = now.toLocalDate()
                val db = HealthStore.get(context)
                val observedWeight = db.bodyMeasurements(1, now.atZone(zone).toEpochSecond() + 1).firstOrNull()
                val facts = ReminderFacts(
                    enabledMeals = db.currentMealPlan().enabled.toSet(),
                    recordedMeals = db.nutritionDay(day).entries.map { it.meal }.toSet(),
                    waterMl = db.nutritionWater(day),
                    waterGoalMl = db.nutritionTargets().waterMl ?: db.nutritionDayTargets(day)?.waterMl,
                    lastWeight = observedWeight?.value?.timestamp?.let { Instant.ofEpochSecond(it).atZone(zone).toLocalDate() },
                    diaryComplete = db.nutritionDayCompletion(day).confirmed,
                )
                val previous = preferences.history()
                val result = evaluateReminders(now, settings, facts, previous, true)
                if (result.history != previous && !preferences.saveHistory(result.history)) return@withContext Result.retry()
                result.due.forEach { HealthReminders.post(context, it) }
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

internal object HealthReminders {
    private const val CHANNEL = "health_reminders"
    private const val PERIODIC = "health-reminders-periodic"
    private const val IMMEDIATE = "health-reminders-now"
    private const val ID_BASE = 57320

    private fun manager(context: Context): NotificationManager = context.getSystemService(NotificationManager::class.java)

    fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val nm = manager(context)
        if (!nm.areNotificationsEnabled()) return false
        return nm.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun configure(context: Context, settings: ReminderSettings, immediate: Boolean = false) {
        val work = WorkManager.getInstance(context)
        if (!settings.enabled || !canNotify(context)) {
            work.cancelUniqueWork(PERIODIC)
            work.cancelUniqueWork(IMMEDIATE)
        } else {
            work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<HealthReminderWorker>(15, TimeUnit.MINUTES).build())
            if (immediate) work.enqueueUniqueWork(IMMEDIATE, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<HealthReminderWorker>().build())
        }
        for (kind in ReminderKind.entries) {
            val enabled = when (kind) {
                ReminderKind.WATER -> settings.water
                ReminderKind.WEIGHT -> settings.weight
                ReminderKind.DIARY -> settings.diary
                else -> settings.meals
            }
            if (!enabled) manager(context).cancel(ID_BASE + kind.ordinal)
        }
    }

    @SuppressLint("MissingPermission") // canNotify checks runtime permission, channel and global state.
    fun post(context: Context, kind: ReminderKind) {
        if (!canNotify(context)) return
        val nm = manager(context)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.reminder_title), NotificationManager.IMPORTANCE_DEFAULT))
        if (nm.getNotificationChannel(CHANNEL).importance == NotificationManager.IMPORTANCE_NONE) return
        val destination = if (kind == ReminderKind.WEIGHT) ReminderDestination.WEIGHT else ReminderDestination.NUTRITION
        val intent = PendingIntent.getActivity(context, ID_BASE + kind.ordinal, ReminderLinks.intent(context, destination),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val message = when (kind) {
            ReminderKind.WATER -> context.getString(R.string.reminder_water_notification)
            ReminderKind.WEIGHT -> context.getString(R.string.reminder_weight_notification)
            ReminderKind.DIARY -> context.getString(R.string.reminder_diary_notification)
            else -> context.getString(R.string.reminder_meal_notification, context.getString(mealLabelId(kind)))
        }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(context.getString(R.string.reminder_title))
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(TimeUnit.MINUTES.toMillis(90))
            .setContentIntent(intent)
            .build()
        runCatching { nm.notify(ID_BASE + kind.ordinal, notification) }
    }
}

internal fun mealLabelId(kind: ReminderKind): Int = when (kind) {
    ReminderKind.BREAKFAST -> R.string.nutrition_breakfast
    ReminderKind.LUNCH -> R.string.nutrition_lunch
    ReminderKind.DINNER -> R.string.nutrition_dinner
    ReminderKind.SNACK -> R.string.nutrition_snack
    ReminderKind.SNACK_2 -> R.string.nutrition_meal_snack2
    ReminderKind.SNACK_3 -> R.string.nutrition_meal_snack3
    else -> error("Not a meal")
}
