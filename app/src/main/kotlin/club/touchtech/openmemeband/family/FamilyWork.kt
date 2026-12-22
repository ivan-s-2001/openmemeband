package club.touchtech.openmemeband.family

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay

/** OS-scheduled best effort, not an always-on server or a promise of an exact interval. */
class FamilyWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val manager = FamilyManager.get(applicationContext)
        if (!manager.beginWorker()) return Result.success()
        return try {
            // Enough for mDNS and an authenticated exchange when the other phone is awake.
            // No foreground-service launch from a background worker.
            delay(45_000)
            Result.success()
        } finally { manager.endWorker() }
    }
}

internal object FamilyWork {
    private const val PERIODIC = "family-sync-periodic"
    private const val IMMEDIATE = "family-sync-pending"
    private fun constraints() = Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build()
    fun schedule(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<FamilyWorker>(15, TimeUnit.MINUTES).setConstraints(constraints()).build())
    }
    fun nudge(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(IMMEDIATE, ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<FamilyWorker>().setConstraints(constraints()).build())
    }
    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
        WorkManager.getInstance(context).cancelUniqueWork(IMMEDIATE)
    }
}
