package club.touchtech.openmemeband.health

import android.content.Context
import club.touchtech.openmemeband.R

/** Translate the legacy persisted status only at the UI boundary: its English failure prefix
 * is part of the existing export-completion check and must not become locale-dependent.
 */
internal fun healthConnectResultText(context: Context, result: String): String {
    fun counts(raw: String): String = raw.split(", ").joinToString(", ") { item ->
        val amount = item.substringBefore(' ')
        val key = item.substringAfter(' ', "")
        val label = when (key) {
            "steps" -> R.string.hc_result_steps
            "distance" -> R.string.hc_result_distance
            "active kcal" -> R.string.hc_result_active_kcal
            "heart rate" -> R.string.hc_result_hr
            "SpO2" -> R.string.hc_result_spo2
            "resting HR" -> R.string.hc_result_resting_hr
            "sleep" -> R.string.hc_result_sleep
            "workout" -> R.string.hc_result_workout
            "VO₂ max" -> R.string.hc_result_vo2
            "HRV" -> R.string.hc_result_hrv
            else -> null
        }
        if (amount.toIntOrNull() != null && label != null) {
            context.getString(R.string.hc_result_count, context.getString(label), amount)
        } else {
            item
        }
    }
    return when {
        result == "Health Connect isn't available" -> context.getString(R.string.hc_result_unavailable)
        result == "No Health Connect permissions" -> context.getString(R.string.hc_result_no_permissions)
        result == "Nothing to export" -> context.getString(R.string.hc_result_empty)
        result.startsWith("Exported ") -> context.getString(R.string.hc_result_exported, counts(result.removePrefix("Exported ")))
        result.startsWith("Failed after ") -> {
            val partial = result.removePrefix("Failed after ").substringBeforeLast(": ")
            val error = result.substringAfterLast(": ")
            context.getString(R.string.hc_result_partial, healthConnectResultText(context, partial), error)
        }
        result.startsWith("Failed: ") -> context.getString(R.string.hc_result_failed, result.removePrefix("Failed: "))
        else -> result
    }
}
