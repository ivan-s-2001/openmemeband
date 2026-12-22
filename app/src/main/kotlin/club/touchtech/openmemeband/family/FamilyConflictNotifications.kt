package club.touchtech.openmemeband.family

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import club.touchtech.openmemeband.MainActivity
import club.touchtech.openmemeband.R

internal object FamilyConflictNotifications {
    private const val CHANNEL = "family_conflicts"

    fun post(context: Context, store: FamilyStore, invite: FamilyInvite) {
        if (!FamilySyncService.canNotify(context)) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.family_conflict_title), NotificationManager.IMPORTANCE_DEFAULT))
        if (nm.getNotificationChannel(CHANNEL).importance == NotificationManager.IMPORTANCE_NONE) return
        for (conflict in store.conflicts(invite).filterNot { it.notified }) {
            val content = PendingIntent.getActivity(context, 43923, Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val notification = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_sync)
                .setContentTitle(context.getString(R.string.family_conflict_title))
                .setContentText(context.getString(R.string.family_conflict_notification))
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setOnlyAlertOnce(true).setAutoCancel(true).setContentIntent(content).build()
            runCatching { nm.notify(conflict.operation.toString(), 43923, notification) }
                .onSuccess { store.markNotified(invite, conflict.operation) }
        }
    }
}
