package club.touchtech.openmemeband.family

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import club.touchtech.openmemeband.MainActivity
import club.touchtech.openmemeband.R

/** Explicit opt-in local device connection. A persistent notification makes it visible and stoppable.
 * Never started by periodic background work; Android may stop the process/service at any time. */
class FamilySyncService : Service() {
    private val manager by lazy { FamilyManager.get(this) }
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            manager.enableBackground(false)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!manager.backgroundEnabled() || !manager.connectionAllowed() || !canNotify(this)) {
            manager.enableBackground(false)
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            startForeground(ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            manager.serviceStarted()
        } catch (_: Exception) {
            manager.enableBackground(false)
            stopSelf()
            return START_NOT_STICKY
        }
        // A system restart of this opted-in connected-device service is allowed; force-stop remains OS-controlled.
        return START_STICKY
    }

    override fun onDestroy() {
        manager.serviceStopped()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.family_background_title), NotificationManager.IMPORTANCE_LOW))
        val content = PendingIntent.getActivity(this, ID, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, ID + 1, Intent(this, FamilySyncService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_sync)
            .setContentTitle(getString(R.string.family_background_title))
            .setContentText(getString(R.string.family_background_notification))
            .setContentIntent(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .addAction(R.drawable.ic_close, getString(R.string.family_background_stop), stop)
            .build()
    }

    companion object {
        private const val CHANNEL = "family_sync"
        private const val ID = 43921
        private const val STOP = "club.touchtech.openmemeband.family.STOP"

        fun canNotify(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
            return context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        }
    }
}
