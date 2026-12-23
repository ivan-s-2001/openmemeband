package club.touchtech.openmemeband.training

/** Only actual, completed working sets; warm-up does not enter working-load statistics. */
internal enum class GymMetric {
    MAX_LOAD, VOLUME, MEAN_LOAD, ESTIMATED_ONE_RM, REPS, MIN_ASSISTANCE, DURATION
}
internal data class GymMetricPoint(val sessionId: String, val timestamp: Long, val value: Double)
internal data class GymTotals(val sets: Int, val exercises: Int, val reps: Long, val externalKg: Double, val durationSeconds: Long)

internal fun metricsFor(exercise: GymExercise): List<GymMetric> = when (exercise.measure) {
    GymMeasure.LOAD -> listOf(GymMetric.MAX_LOAD, GymMetric.VOLUME, GymMetric.REPS, GymMetric.MEAN_LOAD, GymMetric.ESTIMATED_ONE_RM)
    GymMeasure.REPS -> listOf(GymMetric.REPS)
    GymMeasure.ASSISTANCE -> listOf(GymMetric.MIN_ASSISTANCE, GymMetric.REPS)
    GymMeasure.DURATION -> listOf(GymMetric.DURATION)
}

internal fun gymTotals(entries: List<GymEntry>): GymTotals {
    val working = entries.distinctBy { it.id }.filter { it.kind != GymSetKind.WARMUP }
    return GymTotals(working.size, working.map { it.slot.exerciseId }.distinct().size,
        working.sumOf { (it.value.reps ?: 0).toLong() }, working.filter { it.exercise().measure == GymMeasure.LOAD }
            .sumOf { (it.value.grams ?: 0).toLong() * (it.value.reps ?: 0) } / 1000.0,
        working.sumOf { (it.value.seconds ?: 0).toLong() })
}

internal fun exerciseMetric(exercise: GymExercise, sessions: List<GymSession>, metric: GymMetric): List<GymMetricPoint> {
    require(metric in metricsFor(exercise))
    return sessions.mapNotNull { session ->
        val sets = session.entries.distinctBy { it.id }.filter { it.slot.exerciseId == exercise.id && it.kind != GymSetKind.WARMUP }
        if (sets.isEmpty()) return@mapNotNull null
        val values = sets.map { it.value }
        val value = when (metric) {
            GymMetric.MAX_LOAD -> values.mapNotNull { it.grams }.maxOrNull()?.div(1000.0)
            GymMetric.VOLUME -> values.sumOf { (it.grams ?: 0).toLong() * (it.reps ?: 0) }.div(1000.0)
            GymMetric.MEAN_LOAD -> values.sumOf { (it.grams ?: 0).toLong() * (it.reps ?: 0) }.div(1000.0).div(values.sumOf { it.reps ?: 0 })
            GymMetric.ESTIMATED_ONE_RM -> values.mapNotNull oneRm@{
                val weight = it.grams?.div(1000.0) ?: return@oneRm null
                val reps = it.reps ?: return@oneRm null
                // Conservative estimate for short sets only. A logged single is not an estimate.
                if (weight <= 0.0 || reps !in 1..10) null else if (reps == 1) weight else weight * (1.0 + reps / 30.0)
            }.maxOrNull()
            GymMetric.REPS -> values.sumOf { (it.reps ?: 0).toLong() }.toDouble()
            GymMetric.MIN_ASSISTANCE -> values.mapNotNull { it.grams }.minOrNull()?.div(1000.0)
            GymMetric.DURATION -> values.sumOf { (it.seconds ?: 0).toLong() }.toDouble()
        }
        value?.takeIf { it.isFinite() && it >= 0.0 }?.let { GymMetricPoint(session.id, session.startMillis, it) }
    }.sortedWith(compareBy<GymMetricPoint> { it.timestamp }.thenBy { it.sessionId })
}
