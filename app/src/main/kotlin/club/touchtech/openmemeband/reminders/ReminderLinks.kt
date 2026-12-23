package club.touchtech.openmemeband.reminders

import android.content.Context
import android.content.Intent
import club.touchtech.openmemeband.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class ReminderDestination { NUTRITION, WEIGHT, ACTIVITY, TRAINING, PRESSURE, SLEEP, TRAINING_REVIEW }

internal object ReminderLinks {
    private const val ACTION = "club.touchtech.openmemeband.HEALTH_REMINDER"
    private const val DESTINATION = "reminder_destination"
    private val _pending = MutableStateFlow<ReminderDestination?>(null)
    val pending = _pending.asStateFlow()

    fun intent(context: Context, destination: ReminderDestination): Intent =
        Intent(context, MainActivity::class.java).setAction(ACTION)
            .putExtra(DESTINATION, destination.name)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun take(intent: Intent?): Boolean {
        if (intent?.action != ACTION) return false
        val destination = intent.getStringExtra(DESTINATION)?.let {
            runCatching { ReminderDestination.valueOf(it) }.getOrNull()
        } ?: return false
        _pending.value = destination
        return true
    }

    fun consume() { _pending.value = null }
}
