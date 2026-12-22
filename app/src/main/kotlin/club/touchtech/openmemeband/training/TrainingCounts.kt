package club.touchtech.openmemeband.training

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal data class TrainingInterval(val startMs: Long, val endMs: Long, val fromBand: Boolean)

/** A single physical workout can be recorded by both the phone and the band. Combine substantially
 * overlapping intervals for goal counts only; retain both source records and never duplicate their calories. */
internal fun uniqueWorkoutDays(intervals: List<TrainingInterval>, zone: ZoneId): Map<LocalDate, Int> {
    val valid = intervals.filter { it.startMs > 0 && it.endMs > it.startMs }.sortedBy { it.startMs }
    val parents = IntArray(valid.size) { it }
    fun root(index: Int): Int {
        var current = index
        while (parents[current] != current) {
            parents[current] = parents[parents[current]]
            current = parents[current]
        }
        return current
    }
    for (i in valid.indices) {
        val a = valid[i]
        for (j in i + 1 until valid.size) {
            val b = valid[j]
            if (b.startMs >= a.endMs) break
            if (a.fromBand == b.fromBand) continue
            val overlap = minOf(a.endMs, b.endMs) - maxOf(a.startMs, b.startMs)
            val shorter = minOf(a.endMs - a.startMs, b.endMs - b.startMs)
            if (overlap >= shorter * 0.8) parents[root(j)] = root(i)
        }
    }
    return valid.indices.groupBy(::root).values
        .map { indices -> Instant.ofEpochMilli(indices.minOf { valid[it].startMs }).atZone(zone).toLocalDate() }
        .groupingBy { it }.eachCount()
}
