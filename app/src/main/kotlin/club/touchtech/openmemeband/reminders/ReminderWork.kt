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
import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.features.FeatureSettings
import club.touchtech.openmemeband.features.FeatureState
import club.touchtech.openmemeband.features.GoalKind
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.bloodPressureMeasurements
import club.touchtech.openmemeband.health.bodyMeasurements
import club.touchtech.openmemeband.health.currentMealPlan
import club.touchtech.openmemeband.health.hasDueDishExpiry
import club.touchtech.openmemeband.health.hasTrainingReviewDue
import club.touchtech.openmemeband.health.markDueDishExpiry
import club.touchtech.openmemeband.health.nutritionDay
import club.touchtech.openmemeband.health.nutritionDayCompletion
import club.touchtech.openmemeband.health.nutritionDayTargets
import club.touchtech.openmemeband.health.nutritionTargets
import club.touchtech.openmemeband.health.nutritionWater
import club.touchtech.openmemeband.health.trainingCounts
import club.touchtech.openmemeband.protocol.activity.DailyTotals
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
            val initial = preferences.settings()
            if (!initial.enabled || !HealthReminders.canNotify(context)) return@withContext Result.success()
            // Read the persisted goals instead of the default-initialized FeatureHub StateFlow.
            val profile = if (!BuildConfig.NUTRITION_ONLY && (initial.steps || initial.motivation)) {
                try { FeatureSettings(context).current() } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) { null }
            } else null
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
                ).extend(db, settings, profile, now, zone)
                val previous = preferences.history()
                val result = evaluateReminders(now, settings, facts, previous, true)
                if (result.history != previous && !preferences.saveHistory(result.history)) return@withContext Result.retry()
                if (result.due.isNotEmpty() && HealthReminders.canNotify(context)) {
                    // Date markers are reserved only with current notification permission.
                    // Query and UPDATE include actual remaining stock, archived state and date.
                    val due = if (ReminderKind.DISH_EXPIRY in result.due && !db.markDueDishExpiry(day))
                        result.due - ReminderKind.DISH_EXPIRY else result.due
                    HealthReminders.post(context, due)
                }
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

/** Actual local observations only. Nothing here invents goals or interprets a medical measurement. */
private fun ReminderFacts.extend(
    db: HealthStore,
    config: ReminderSettings,
    profile: FeatureState?,
    now: LocalDateTime,
    zone: ZoneId,
): ReminderFacts {
    val day = now.toLocalDate()
    val start = day.atStartOfDay(zone).toEpochSecond()
    val end = now.atZone(zone).toEpochSecond() + 1
    val week = day.minusDays(6).atStartOfDay(zone).toEpochSecond()
    val full = !BuildConfig.NUTRITION_ONLY
    // FeatureSettings populates a full table of defaults. Require a saved profile or a user-selected
    // steps ring so an auto-populated, hidden default isn't silently a personal target.
    val goal = profile?.takeIf { it.profile != null || it.dailyGoals.any { goal -> goal.kind == GoalKind.STEPS } }
        ?.activityTargets?.get(GoalKind.STEPS)?.takeIf { it > 0 }
    var steps: Int? = null
    var fresh = false
    if (full && goal != null && (config.steps || config.motivation)) {
        val aggregate = db.aggregate(start, end)
        val summary = db.summary(start - 3 * 3600, start + 3 * 3600)?.takeIf {
            Instant.ofEpochSecond(it.time).atZone(zone).toLocalDate() == day
        }
        steps = DailyTotals.resolve(aggregate.steps, aggregate.activeKcal, aggregate.activeKcalFloor, summary?.toSummaryCounters()).steps
        val recent = maxOf(start, end - 90 * 60L)
        fresh = db.minutes(recent, end).any { it.steps != null } ||
            (summary?.steps != null && summary.updatedAt?.let { it in recent until end } == true)
    }
    val training = if (config.training || config.motivation) db.trainingCounts(week, end, zone, includeDevice = full) else emptyMap()
    val minute = now.hour * 60 + now.minute
    val inExpiryWindow = config.dishExpiry && minute - config.dishExpiryTime in 0..74 &&
        !quietAt(config.dishExpiryTime, config.quietStart, config.quietEnd) &&
        !quietAt(minute, config.quietStart, config.quietEnd)
    val inReviewWindow = config.trainingReview &&
        minute - config.trainingReviewTime in 0..74 &&
        !quietAt(config.trainingReviewTime, config.quietStart, config.quietEnd) &&
        !quietAt(minute, config.quietStart, config.quietEnd)
    val draft = if (config.training || inReviewWindow) db.readableDatabase.rawQuery(
        "SELECT EXISTS(SELECT 1 FROM manual_training_records WHERE id = 'draft')", null,
    ).use { it.moveToFirst() && it.getInt(0) != 0 } else false
    val pressure = if (full && config.pressure) db.bloodPressureMeasurements(1, end).firstOrNull()
        ?.value?.timestamp?.let { Instant.ofEpochSecond(it).atZone(zone).toLocalDate() } else null
    val nights = if (full && config.bedtime) db.sleeps(week - 86_400, end).mapNotNull { sleep ->
        val date = Instant.ofEpochSecond(sleep.end).atZone(zone).toLocalDate()
        date.takeIf {
            !sleep.nap &&
                sleep.end <= end &&
                sleep.end > sleep.start &&
                date >= day.minusDays(6) &&
                date <= day &&
                listOfNotNull(sleep.deepMin, sleep.lightMin, sleep.remMin).sum() > 0
        }
    }.distinct().size else 0
    val diaryDays = if (config.motivation) (0L..6L).count { db.nutritionDayCompletion(day.minusDays(it)).confirmed } else 0
    return copy(stepsToday = steps, stepGoal = goal, stepsFresh = fresh,
        trainedToday = (training[day] ?: 0) > 0, trainingInProgress = draft, lastPressure = pressure,
        observedNights = nights, completeDiaryDays = diaryDays, trainingDays = training.values.count { it > 0 },
        trainingReviewDue = inReviewWindow && !draft && db.hasTrainingReviewDue(start * 1000, end * 1000),
        dishExpiryDue = inExpiryWindow && db.hasDueDishExpiry(day))
}

internal object HealthReminders {
    private const val CHANNEL = "health_reminders"
    private const val PERIODIC = "health-reminders-periodic"
    private const val IMMEDIATE = "health-reminders-now"
    private const val ID_BASE = 57320
    private const val GROUP_ID = ID_BASE + 100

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
                ReminderKind.DISH_EXPIRY -> settings.dishExpiry
                ReminderKind.STEPS -> settings.steps
                ReminderKind.TRAINING -> settings.training
                ReminderKind.TRAINING_REVIEW -> settings.trainingReview
                ReminderKind.PRESSURE -> settings.pressure
                ReminderKind.BEDTIME -> settings.bedtime
                ReminderKind.POSITIVE_DIARY, ReminderKind.POSITIVE_TRAINING, ReminderKind.POSITIVE_STEPS -> settings.motivation
                else -> settings.meals
            }
            if (!enabled) manager(context).cancel(ID_BASE + kind.ordinal)
        }
        // A combined catch-up card may contain a reminder whose setting has just been disabled.
        manager(context).cancel(GROUP_ID)
    }

    @SuppressLint("MissingPermission") // canNotify checks runtime permission, channel and global state.
    fun post(context: Context, kinds: List<ReminderKind>) {
        if (kinds.isEmpty() || !canNotify(context)) return
        val nm = manager(context)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.reminder_title), NotificationManager.IMPORTANCE_DEFAULT))
        if (nm.getNotificationChannel(CHANNEL).importance == NotificationManager.IMPORTANCE_NONE) return
        val id = if (kinds.size == 1) ID_BASE + kinds.single().ordinal else GROUP_ID
        val destinations = kinds.map(::destinationOf).distinct()
        fun intent(destination: ReminderDestination) = PendingIntent.getActivity(context, ID_BASE + 200 + destination.ordinal,
            ReminderLinks.intent(context, destination), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val message = kinds.joinToString("\n") { kind -> messageOf(context, kind) }
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle(context.getString(R.string.reminder_title))
            .setContentText(if (kinds.size == 1) message else context.getString(R.string.reminder_combined))
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(TimeUnit.MINUTES.toMillis(90))
            .setContentIntent(intent(destinations.first()))
        if (destinations.size > 1) destinations.take(3).forEach { destination ->
            builder.addAction(0, context.getString(destination.label()), intent(destination))
        }
        runCatching { nm.notify(id, builder.build()) }
    }

    private fun destinationOf(kind: ReminderKind): ReminderDestination = when (kind) {
        ReminderKind.WEIGHT -> ReminderDestination.WEIGHT
        ReminderKind.STEPS, ReminderKind.POSITIVE_STEPS -> ReminderDestination.ACTIVITY
        ReminderKind.TRAINING, ReminderKind.POSITIVE_TRAINING -> ReminderDestination.TRAINING
        ReminderKind.TRAINING_REVIEW -> ReminderDestination.TRAINING_REVIEW
        ReminderKind.PRESSURE -> ReminderDestination.PRESSURE
        ReminderKind.BEDTIME -> ReminderDestination.SLEEP
        else -> ReminderDestination.NUTRITION
    }

    private fun ReminderDestination.label(): Int = when (this) {
        ReminderDestination.NUTRITION -> R.string.nutrition_title
        ReminderDestination.WEIGHT -> R.string.reminder_weight
        ReminderDestination.ACTIVITY -> R.string.reminder_steps
        ReminderDestination.TRAINING -> R.string.reminder_training
        ReminderDestination.TRAINING_REVIEW -> R.string.reminder_training_review
        ReminderDestination.PRESSURE -> R.string.reminder_pressure
        ReminderDestination.SLEEP -> R.string.reminder_bedtime
    }

    private fun messageOf(context: Context, kind: ReminderKind): String = when (kind) {
        ReminderKind.WATER -> context.getString(R.string.reminder_water_notification)
        ReminderKind.WEIGHT -> context.getString(R.string.reminder_weight_notification)
        ReminderKind.DIARY -> context.getString(R.string.reminder_diary_notification)
        ReminderKind.DISH_EXPIRY -> context.getString(R.string.reminder_dish_expiry_notification)
        ReminderKind.STEPS -> context.getString(R.string.reminder_steps_notification)
        ReminderKind.TRAINING -> context.getString(R.string.reminder_training_notification)
        ReminderKind.TRAINING_REVIEW -> context.getString(R.string.reminder_training_review_notification)
        ReminderKind.PRESSURE -> context.getString(R.string.reminder_pressure_notification)
        ReminderKind.BEDTIME -> context.getString(R.string.reminder_bedtime_notification)
        ReminderKind.POSITIVE_DIARY -> context.getString(R.string.reminder_positive_diary)
        ReminderKind.POSITIVE_TRAINING -> context.getString(R.string.reminder_positive_training)
        ReminderKind.POSITIVE_STEPS -> context.getString(R.string.reminder_positive_steps)
        else -> context.getString(R.string.reminder_meal_notification, context.getString(mealLabelId(kind)))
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
