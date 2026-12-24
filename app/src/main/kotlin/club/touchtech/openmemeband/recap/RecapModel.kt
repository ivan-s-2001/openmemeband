package club.touchtech.openmemeband.recap

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

internal enum class RecapPeriod { DAY, WEEK, MONTH, YEAR }

internal data class RecapWindow(val period: RecapPeriod, val start: LocalDate, val endExclusive: LocalDate, val today: LocalDate) {
    val endActual = minOf(endExclusive, today.plusDays(1))
    val days = generateSequence(start) { it.plusDays(1) }.takeWhile { it < endActual }.toList()
    val hasNext = endExclusive <= today

    fun previous(): RecapWindow = recapWindow(period, start.minusDays(1), today)
    fun next(): RecapWindow = if (hasNext) recapWindow(period, endExclusive, today) else this
}

internal fun recapWindow(period: RecapPeriod, date: LocalDate, today: LocalDate): RecapWindow {
    val anchor = minOf(date, today)
    val start = when (period) {
        RecapPeriod.DAY -> anchor
        RecapPeriod.WEEK -> anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        RecapPeriod.MONTH -> anchor.withDayOfMonth(1)
        RecapPeriod.YEAR -> anchor.withDayOfYear(1)
    }
    val end = when (period) {
        RecapPeriod.DAY -> start.plusDays(1)
        RecapPeriod.WEEK -> start.plusWeeks(1)
        RecapPeriod.MONTH -> start.plusMonths(1)
        RecapPeriod.YEAR -> start.plusYears(1)
    }
    return RecapWindow(period, start, end, today)
}

internal data class RecapFoodDay(val date: LocalDate, val entries: Int, val complete: Boolean, val kcal: Double)
internal data class RecapWorkoutFact(val startMs: Long, val endMs: Long, val durationSeconds: Long, val band: Boolean)
internal data class RecapWeightDay(val date: LocalDate, val weightKg: Double)
internal data class RecapActivityDay(val date: LocalDate, val steps: Long?, val sleepMinutes: Int?)
internal data class RecapTraining(val count: Int, val seconds: Long, val dates: Set<LocalDate>)

/** Overlapping phone and band logs of the same activity contribute once, not twice. */
internal fun recapTraining(facts: List<RecapWorkoutFact>, zone: ZoneId): RecapTraining {
    val sorted = facts.filter { it.startMs > 0 && it.endMs > it.startMs && it.durationSeconds >= 0 }.sortedBy { it.startMs }
    val parent = IntArray(sorted.size) { it }
    fun root(index: Int): Int {
        var current = index
        while (parent[current] != current) {
            parent[current] = parent[parent[current]]
            current = parent[current]
        }
        return current
    }
    sorted.forEachIndexed { index, a ->
        for (next in index + 1 until sorted.size) {
            val b = sorted[next]
            if (b.startMs >= a.endMs) break
            if (a.band == b.band) continue
            val overlap = minOf(a.endMs, b.endMs) - maxOf(a.startMs, b.startMs)
            if (overlap >= minOf(a.endMs - a.startMs, b.endMs - b.startMs) * 0.8) parent[root(next)] = root(index)
        }
    }
    val groups = sorted.indices.groupBy(::root).values
    return RecapTraining(groups.size, groups.sumOf { group -> group.maxOf { sorted[it].durationSeconds } },
        groups.map { group -> Instant.ofEpochMilli(group.minOf { sorted[it].startMs }).atZone(zone).toLocalDate() }.toSet())
}

/** Historical best streak, not a fragile ongoing streak that punishes a missed day. */
internal fun longestRecapStreak(dates: Collection<LocalDate>): Int {
    var previous: LocalDate? = null
    var best = 0
    var run = 0
    dates.distinct().sorted().forEach { day ->
        run = if (previous?.plusDays(1) == day) run + 1 else 1
        best = maxOf(best, run)
        previous = day
    }
    return best
}

internal data class RecapSnapshot(
    val window: RecapWindow,
    val nutrition: List<RecapFoodDay>,
    val training: RecapTraining,
    val workingSets: Int,
    val liftedKg: Double,
    val exerciseDistanceMeters: Long,
    val weight: List<RecapWeightDay>,
    val activity: List<RecapActivityDay>,
) {
    val hasData = nutrition.isNotEmpty() || training.count > 0 || weight.isNotEmpty() || activity.any { it.steps != null || it.sleepMinutes != null }
    val recordedDays = (nutrition.map { it.date } + training.dates + weight.map { it.date } +
        activity.filter { it.steps != null || it.sleepMinutes != null }.map { it.date }).distinct().size
    val confirmedDays = nutrition.count { it.complete }
    val foodStreak = longestRecapStreak(nutrition.map { it.date })
    val confirmedAverageKcal = nutrition.filter { it.complete }.map { it.kcal }.takeIf { it.isNotEmpty() }?.average()
    val stepDays = activity.count { it.steps != null }
    val steps = activity.sumOf { it.steps ?: 0L }
    val sleepDays = activity.count { it.sleepMinutes != null }
    val averageSleepMinutes = activity.mapNotNull { it.sleepMinutes }.takeIf { it.isNotEmpty() }?.average()
    val weightChange = weight.takeIf { it.size >= 2 }?.let { it.last().weightKg - it.first().weightKg }
}

internal enum class RecapSection { OVERVIEW, NUTRITION, TRAINING, ACTIVITY, BODY }
internal enum class RecapFormat(val width: Int, val height: Int) { STORY(1080, 1920), POST(1080, 1350) }

internal data class RecapStat(val value: String, val label: String)
internal data class RecapCard(val section: RecapSection, val title: String, val hero: RecapStat, val stats: List<RecapStat> = emptyList())

internal fun recapSections(snapshot: RecapSnapshot, includeBody: Boolean): List<RecapSection> {
    if (!snapshot.hasData) return emptyList()
    val details = buildList {
        if (snapshot.nutrition.isNotEmpty()) add(RecapSection.NUTRITION)
        if (snapshot.training.count > 0) add(RecapSection.TRAINING)
        if (snapshot.activity.any { it.steps != null || it.sleepMinutes != null }) add(RecapSection.ACTIVITY)
        if (includeBody && snapshot.weight.isNotEmpty()) add(RecapSection.BODY)
    }
    return when (details.size) {
        0 -> listOf(RecapSection.OVERVIEW)
        1 -> details
        else -> listOf(RecapSection.OVERVIEW) + details
    }
}
