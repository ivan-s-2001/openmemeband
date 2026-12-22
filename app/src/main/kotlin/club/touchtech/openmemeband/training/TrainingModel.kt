package club.touchtech.openmemeband.training

import java.util.UUID

/** Manual gym records are phone-side only; never synthesized into band-origin workout files. */
enum class GymMeasure { LOAD, REPS, ASSISTANCE, DURATION }
enum class GymMuscle { LEGS, BACK, CHEST, SHOULDERS, ARMS, CORE, CARDIO }
data class GymExercise(val id: String, val muscle: GymMuscle, val measure: GymMeasure)
enum class GymGroup(val minimum: Int, val maximum: Int) { SINGLE(1, 1), SUPERSET(2, 2), TRISET(3, 3), CIRCUIT(2, 6) }

object GymCatalog {
    private fun load(id: String, muscle: GymMuscle) = GymExercise(id, muscle, GymMeasure.LOAD)
    private fun cardio(id: String) = GymExercise(id, GymMuscle.CARDIO, GymMeasure.DURATION)
    val exercises = listOf(
        cardio("treadmill"), cardio("bike"), cardio("elliptical"), cardio("rowing"),
        load("squat", GymMuscle.LEGS), GymExercise("assisted_squat", GymMuscle.LEGS, GymMeasure.ASSISTANCE),
        load("leg_extension", GymMuscle.LEGS), load("leg_curl", GymMuscle.LEGS), load("leg_press", GymMuscle.LEGS),
        load("abduction", GymMuscle.LEGS), load("adduction", GymMuscle.LEGS),
        load("lat_pulldown", GymMuscle.BACK), load("close_pulldown", GymMuscle.BACK),
        load("seated_row", GymMuscle.BACK), load("pullover", GymMuscle.BACK), load("prone_row", GymMuscle.BACK),
        load("chest_press", GymMuscle.CHEST), load("incline_press", GymMuscle.CHEST), load("cable_fly", GymMuscle.CHEST),
        load("pec_deck", GymMuscle.CHEST), GymExercise("push_up", GymMuscle.CHEST, GymMeasure.REPS),
        load("shoulder_press", GymMuscle.SHOULDERS), load("lateral_raise", GymMuscle.SHOULDERS), load("y_to_w", GymMuscle.SHOULDERS),
        load("biceps_curl", GymMuscle.ARMS), load("triceps_pushdown", GymMuscle.ARMS),
        GymExercise("crunch", GymMuscle.CORE, GymMeasure.REPS),
    )
    private val byId = exercises.associateBy { it.id }
    fun get(id: String): GymExercise = requireNotNull(byId[id])
}

/** Fixed base units: integer grams, repetitions, whole seconds; no floating-point mass storage. */
data class GymValue(val reps: Int? = null, val grams: Int? = null, val seconds: Int? = null) {
    fun validFor(exercise: GymExercise): Boolean = when (exercise.measure) {
        GymMeasure.LOAD, GymMeasure.ASSISTANCE -> (reps ?: 0) in 1..999 && (grams ?: -1) in 0..1_000_000 && seconds == null
        GymMeasure.REPS -> (reps ?: 0) in 1..999 && grams == null && seconds == null
        GymMeasure.DURATION -> (seconds ?: 0) in 1..86_400 && reps == null && grams == null
    }
    companion object {
        fun default(exercise: GymExercise): GymValue = when (exercise.measure) {
            GymMeasure.LOAD, GymMeasure.ASSISTANCE -> GymValue(reps = 10, grams = 0)
            GymMeasure.REPS -> GymValue(reps = 10)
            GymMeasure.DURATION -> GymValue(seconds = 300)
        }
    }
}

data class GymSlot(val blockId: String, val round: Int, val exerciseId: String)
data class GymBlock(val id: String, val group: GymGroup, val exerciseIds: List<String>) {
    init {
        require(exerciseIds.size in group.minimum..group.maximum)
        require(exerciseIds.distinct().size == exerciseIds.size)
        exerciseIds.forEach(GymCatalog::get)
    }
}
data class GymEntry(val id: String, val slot: GymSlot, val value: GymValue, val atMillis: Long) {
    init { require(value.validFor(GymCatalog.get(slot.exerciseId))); require(slot.round >= 1) }
}
data class GymDraft(
    val id: String,
    val startMillis: Long,
    val blocks: List<GymBlock> = emptyList(),
    val selectedBlockId: String? = null,
    val entries: List<GymEntry> = emptyList(),
    val pausedAt: Long? = null,
    val pausedMillis: Long = 0,
    val restUntil: Long? = null,
    val restSeconds: Int = 90,
    val cardioStartedAt: Long? = null,
) {
    val selectedBlock: GymBlock? get() = blocks.firstOrNull { it.id == selectedBlockId }
    val slot: GymSlot? get() = selectedBlock?.let { block ->
        val count = entries.count { it.slot.blockId == block.id }
        GymSlot(block.id, count / block.exerciseIds.size + 1, block.exerciseIds[count % block.exerciseIds.size])
    }
    private fun effectiveNow(now: Long) = pausedAt ?: now
    fun elapsedSeconds(now: Long): Long = ((effectiveNow(now) - startMillis - pausedMillis).coerceAtLeast(0) / 1000)
    fun remainingRest(now: Long): Int = restUntil?.let {
        ((it - effectiveNow(now)).coerceIn(0, 1_200_000) + 999).div(1000).toInt()
    } ?: 0
    fun cardioSeconds(now: Long): Int? = cardioStartedAt?.let {
        ((effectiveNow(now) - it).coerceIn(0, 86_400_000) / 1000).toInt()
    }
}
data class GymSession(
    val id: String, val startMillis: Long, val endMillis: Long, val durationSeconds: Long,
    val blocks: List<GymBlock>, val entries: List<GymEntry>,
)
data class GymState(val draft: GymDraft? = null, val history: List<GymSession> = emptyList()) {
    fun recent(): List<String> = (draft?.entries.orEmpty().asReversed().asSequence() +
        history.asSequence().flatMap { it.entries.asReversed().asSequence() })
        .map { it.slot.exerciseId }.distinct().take(6).toList()

    fun previous(exerciseId: String): GymValue =
        draft?.entries?.lastOrNull { it.slot.exerciseId == exerciseId }?.value
            ?: history.firstNotNullOfOrNull { session -> session.entries.lastOrNull { it.slot.exerciseId == exerciseId }?.value }
            ?: GymValue.default(GymCatalog.get(exerciseId))
}

sealed interface GymAction {
    data object Start : GymAction
    data class AddBlock(val group: GymGroup, val exercises: List<String>) : GymAction
    data class SelectBlock(val id: String) : GymAction
    data class Record(val slot: GymSlot, val value: GymValue) : GymAction
    data class Correct(val entryId: String, val value: GymValue) : GymAction
    data class StartCardio(val slot: GymSlot) : GymAction
    data object CancelCardio : GymAction
    data object SkipRest : GymAction
    data class AdjustRest(val seconds: Int) : GymAction
    data class SetRest(val seconds: Int) : GymAction
    data object TogglePause : GymAction
    data object Finish : GymAction
    data object Discard : GymAction
}

/** All changes are explicit, idempotent on stale set buttons via the expected slot,
 * and use persisted deadlines instead of an in-memory ticking counter. */
fun GymState.applyAction(action: GymAction, now: Long, nextId: () -> String = { UUID.randomUUID().toString() }): GymState {
    if (action == GymAction.Start) return if (draft != null) this else copy(draft = GymDraft(nextId(), now))
    val d = draft ?: return this
    fun update(next: GymDraft) = copy(draft = next)
    return when (action) {
        GymAction.Start -> this
        is GymAction.AddBlock -> {
            require(d.pausedAt == null && d.cardioStartedAt == null)
            val block = GymBlock(nextId(), action.group, action.exercises.toList())
            update(d.copy(blocks = d.blocks + block, selectedBlockId = block.id))
        }
        is GymAction.SelectBlock -> {
            require(d.cardioStartedAt == null && d.blocks.any { it.id == action.id })
            update(d.copy(selectedBlockId = action.id))
        }
        is GymAction.Record -> {
            // Prevent a repeated tap from logging the next round/exercise.
            if (d.slot != action.slot || d.pausedAt != null || d.remainingRest(now) > 0) return this
            val exercise = GymCatalog.get(action.slot.exerciseId)
            require(action.value.validFor(exercise))
            val block = checkNotNull(d.selectedBlock)
            val completedRound = action.slot.exerciseId == block.exerciseIds.last()
            val needsRest = completedRound && (block.group != GymGroup.SINGLE || exercise.measure != GymMeasure.DURATION)
            update(d.copy(entries = d.entries + GymEntry(nextId(), action.slot, action.value, now),
                cardioStartedAt = null, restUntil = (now + d.restSeconds * 1000L).takeIf { needsRest && d.restSeconds > 0 }))
        }
        is GymAction.Correct -> {
            val entry = d.entries.firstOrNull { it.id == action.entryId } ?: return this
            require(action.value.validFor(GymCatalog.get(entry.slot.exerciseId)))
            // Corrections don't stop or restart a running rest timer.
            update(d.copy(entries = d.entries.map { if (it.id == action.entryId) it.copy(value = action.value) else it }))
        }
        is GymAction.StartCardio -> {
            if (d.slot != action.slot || d.pausedAt != null || d.remainingRest(now) > 0 || d.cardioStartedAt != null) return this
            require(GymCatalog.get(action.slot.exerciseId).measure == GymMeasure.DURATION)
            update(d.copy(cardioStartedAt = now))
        }
        GymAction.CancelCardio -> update(d.copy(cardioStartedAt = null))
        GymAction.SkipRest -> update(d.copy(restUntil = null))
        is GymAction.AdjustRest -> {
            val remaining = d.remainingRest(now)
            if (remaining <= 0) return this
            val next = (remaining + action.seconds).coerceIn(0, 1200)
            update(d.copy(restUntil = ((d.pausedAt ?: now) + next * 1000L).takeIf { next > 0 }))
        }
        is GymAction.SetRest -> update(d.copy(restSeconds = action.seconds.coerceIn(0, 1200)))
        GymAction.TogglePause -> if (d.pausedAt == null) update(d.copy(pausedAt = now)) else {
            val shift = (now - d.pausedAt).coerceAtLeast(0)
            update(d.copy(pausedAt = null, pausedMillis = d.pausedMillis + shift,
                restUntil = d.restUntil?.plus(shift), cardioStartedAt = d.cardioStartedAt?.plus(shift)))
        }
        GymAction.Finish -> if (d.entries.isEmpty() || d.cardioStartedAt != null) this else copy(draft = null,
            history = listOf(GymSession(d.id, d.startMillis, maxOf(now, d.startMillis), d.elapsedSeconds(now), d.blocks, d.entries)) + history)
        GymAction.Discard -> copy(draft = null)
    }
}
