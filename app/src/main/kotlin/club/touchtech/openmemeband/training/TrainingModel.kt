package club.touchtech.openmemeband.training

import java.time.LocalDate
import java.util.UUID

/** Manual gym records are phone-side only; never synthesized into band-origin workout files. */
enum class GymMeasure { LOAD, REPS, ASSISTANCE, DURATION }
enum class GymSetKind { WORKING, WARMUP, DROP, FAILURE }
enum class GymMuscle { LEGS, BACK, CHEST, SHOULDERS, ARMS, CORE, CARDIO }
enum class GymSource { BUILTIN, USER }
enum class GymCategory { STRENGTH, CARDIO, MOBILITY, YOGA, PILATES, OTHER }
enum class GymEquipment { BODYWEIGHT, MACHINE, BARBELL, DUMBBELL, CABLE, KETTLEBELL, BAND, BENCH, OTHER }

/** Immutable identity, editable catalogue metadata. Tracking remains fixed for the same ID. */
data class GymExercise(
    val id: String, val muscle: GymMuscle, val measure: GymMeasure, val customName: String? = null,
    val category: GymCategory = if (muscle == GymMuscle.CARDIO) GymCategory.CARDIO else GymCategory.STRENGTH,
    val equipment: Set<GymEquipment> = emptySet(),
    val primaryMuscles: Set<TrainingMuscle> = emptySet(),
    val secondaryMuscles: Set<TrainingMuscle> = emptySet(),
    val notes: String? = null,
    val archived: Boolean = false,
    val source: GymSource = if (customName == null) GymSource.BUILTIN else GymSource.USER,
    val originId: String? = null,
) {
    init {
        require(id.isNotBlank() && id.length <= 700)
        require(customName != null || (!id.startsWith("exercise:") && !id.startsWith("custom:")))
        require(customName == null || (customName.length in 1..100 && customName.isNotBlank() && customName.none(Char::isISOControl)))
        require(primaryMuscles.intersect(secondaryMuscles).isEmpty())
        require(notes == null || notes.length <= 2000)
        require((source == GymSource.USER) == (customName != null))
        require(originId == null || (originId.isNotBlank() && originId.length <= 700 && originId != id))
    }
}
enum class GymGroup(val minimum: Int, val maximum: Int) { SINGLE(1, 1), SUPERSET(2, 2), TRISET(3, 3), CIRCUIT(2, 50) }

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
        GymExercise("walking", GymMuscle.CARDIO, GymMeasure.DURATION),
        GymExercise("running", GymMuscle.CARDIO, GymMeasure.DURATION),
        GymExercise("jump_rope", GymMuscle.CARDIO, GymMeasure.DURATION),
        GymExercise("stair_climber", GymMuscle.CARDIO, GymMeasure.DURATION),
        GymExercise("front_squat", GymMuscle.LEGS, GymMeasure.LOAD),
        GymExercise("goblet_squat", GymMuscle.LEGS, GymMeasure.LOAD),
        GymExercise("hack_squat", GymMuscle.LEGS, GymMeasure.LOAD),
        GymExercise("bodyweight_squat", GymMuscle.LEGS, GymMeasure.REPS),
        GymExercise("lunge", GymMuscle.LEGS, GymMeasure.LOAD),
        GymExercise("bulgarian_split_squat", GymMuscle.LEGS, GymMeasure.LOAD),
        GymExercise("step_up", GymMuscle.LEGS, GymMeasure.LOAD),
        GymExercise("romanian_deadlift", GymMuscle.LEGS, GymMeasure.LOAD),
        GymExercise("deadlift", GymMuscle.BACK, GymMeasure.LOAD),
        GymExercise("sumo_deadlift", GymMuscle.LEGS, GymMeasure.LOAD),
        GymExercise("hip_thrust", GymMuscle.LEGS, GymMeasure.LOAD),
        GymExercise("glute_bridge", GymMuscle.LEGS, GymMeasure.REPS),
        GymExercise("cable_kickback", GymMuscle.LEGS, GymMeasure.LOAD),
        GymExercise("standing_calf_raise", GymMuscle.LEGS, GymMeasure.LOAD),
        GymExercise("seated_calf_raise", GymMuscle.LEGS, GymMeasure.LOAD),
        GymExercise("pull_up", GymMuscle.BACK, GymMeasure.REPS),
        GymExercise("assisted_pull_up", GymMuscle.BACK, GymMeasure.ASSISTANCE),
        GymExercise("chin_up", GymMuscle.BACK, GymMeasure.REPS),
        GymExercise("barbell_row", GymMuscle.BACK, GymMeasure.LOAD),
        GymExercise("dumbbell_row", GymMuscle.BACK, GymMeasure.LOAD),
        GymExercise("t_bar_row", GymMuscle.BACK, GymMeasure.LOAD),
        GymExercise("straight_arm_pulldown", GymMuscle.BACK, GymMeasure.LOAD),
        GymExercise("face_pull", GymMuscle.SHOULDERS, GymMeasure.LOAD),
        GymExercise("hyperextension", GymMuscle.BACK, GymMeasure.REPS),
        GymExercise("barbell_bench_press", GymMuscle.CHEST, GymMeasure.LOAD),
        GymExercise("dumbbell_bench_press", GymMuscle.CHEST, GymMeasure.LOAD),
        GymExercise("incline_dumbbell_press", GymMuscle.CHEST, GymMeasure.LOAD),
        GymExercise("decline_press", GymMuscle.CHEST, GymMeasure.LOAD),
        GymExercise("dumbbell_fly", GymMuscle.CHEST, GymMeasure.LOAD),
        GymExercise("dip", GymMuscle.CHEST, GymMeasure.REPS),
        GymExercise("assisted_dip", GymMuscle.CHEST, GymMeasure.ASSISTANCE),
        GymExercise("incline_push_up", GymMuscle.CHEST, GymMeasure.REPS),
        GymExercise("barbell_overhead_press", GymMuscle.SHOULDERS, GymMeasure.LOAD),
        GymExercise("dumbbell_overhead_press", GymMuscle.SHOULDERS, GymMeasure.LOAD),
        GymExercise("front_raise", GymMuscle.SHOULDERS, GymMeasure.LOAD),
        GymExercise("reverse_fly", GymMuscle.SHOULDERS, GymMeasure.LOAD),
        GymExercise("rear_delt_machine", GymMuscle.SHOULDERS, GymMeasure.LOAD),
        GymExercise("shrug", GymMuscle.BACK, GymMeasure.LOAD),
        GymExercise("barbell_curl", GymMuscle.ARMS, GymMeasure.LOAD),
        GymExercise("hammer_curl", GymMuscle.ARMS, GymMeasure.LOAD),
        GymExercise("preacher_curl", GymMuscle.ARMS, GymMeasure.LOAD),
        GymExercise("cable_curl", GymMuscle.ARMS, GymMeasure.LOAD),
        GymExercise("overhead_triceps_extension", GymMuscle.ARMS, GymMeasure.LOAD),
        GymExercise("skull_crusher", GymMuscle.ARMS, GymMeasure.LOAD),
        GymExercise("close_grip_bench_press", GymMuscle.ARMS, GymMeasure.LOAD),
        GymExercise("triceps_kickback", GymMuscle.ARMS, GymMeasure.LOAD),
        GymExercise("wrist_curl", GymMuscle.ARMS, GymMeasure.LOAD),
        GymExercise("reverse_wrist_curl", GymMuscle.ARMS, GymMeasure.LOAD),
        GymExercise("plank", GymMuscle.CORE, GymMeasure.DURATION),
        GymExercise("side_plank", GymMuscle.CORE, GymMeasure.DURATION),
        GymExercise("leg_raise", GymMuscle.CORE, GymMeasure.REPS),
        GymExercise("hanging_knee_raise", GymMuscle.CORE, GymMeasure.REPS),
        GymExercise("russian_twist", GymMuscle.CORE, GymMeasure.LOAD),
        GymExercise("cable_crunch", GymMuscle.CORE, GymMeasure.LOAD),
        GymExercise("dead_bug", GymMuscle.CORE, GymMeasure.REPS),
        GymExercise("bird_dog", GymMuscle.CORE, GymMeasure.REPS),
        GymExercise("mountain_climber", GymMuscle.CORE, GymMeasure.REPS),
    ).map { exercise ->
        val muscles = exerciseMuscles(exercise.id)
        exercise.copy(primaryMuscles = muscles?.primary.orEmpty(), secondaryMuscles = muscles?.secondary.orEmpty(),
            equipment = equipmentFor(exercise.id))
    }
    private val byId = exercises.associateBy { it.id }
    fun get(id: String): GymExercise = requireNotNull(byId[id] ?: CustomGymExercise.decode(id))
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
data class GymBlock(
    val id: String, val group: GymGroup, val exerciseIds: List<String>,
    val plannedRounds: Int? = null, val targets: Map<String, GymValue> = emptyMap(), val plannedRestSeconds: Int? = null,
    val roundTargets: List<Map<String, GymValue>> = emptyList(),
    val roundKinds: List<Map<String, GymSetKind>> = emptyList(),
    val exerciseDefinitions: Map<String, GymExercise> = emptyMap(),
) {
    init {
        require(exerciseIds.size in group.minimum..group.maximum)
        require(exerciseIds.distinct().size == exerciseIds.size)
        require(exerciseDefinitions.keys.all { it in exerciseIds })
        require(exerciseDefinitions.all { (id, definition) -> id == definition.id })
        exerciseIds.forEach { exercise(it) }
        require(plannedRounds == null || plannedRounds in 1..30)
        require(plannedRestSeconds == null || plannedRestSeconds in 0..1200)
        require(targets.keys.all { it in exerciseIds })
        targets.forEach { (id, value) -> require(value.validFor(exercise(id))) }
        require(roundTargets.isEmpty() || roundTargets.size == plannedRounds)
        require(roundKinds.isEmpty() || roundKinds.size == plannedRounds)
        roundTargets.forEach { round ->
            require(round.keys == exerciseIds.toSet())
            round.forEach { (id, value) -> require(value.validFor(exercise(id))) }
        }
        roundKinds.forEach { require(it.keys == exerciseIds.toSet()) }
    }
    fun exercise(id: String): GymExercise = exerciseDefinitions[id] ?: GymCatalog.get(id)
    fun targetFor(round: Int, id: String): GymValue? = roundTargets.getOrNull(round - 1)?.get(id) ?: targets[id]
    fun kindFor(round: Int, id: String): GymSetKind = roundKinds.getOrNull(round - 1)?.get(id) ?: GymSetKind.WORKING
}
data class GymEntry(val id: String, val slot: GymSlot, val value: GymValue, val atMillis: Long, val kind: GymSetKind = GymSetKind.WORKING,
    val exerciseDefinition: GymExercise? = null, val workSeconds: Int? = null) {
    fun exercise(): GymExercise = exerciseDefinition ?: GymCatalog.get(slot.exerciseId)
    init {
        require(exerciseDefinition == null || exerciseDefinition.id == slot.exerciseId)
        require(workSeconds == null || workSeconds in 0..86400)
        require(value.validFor(exercise())); require(slot.round >= 1)
    }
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
    val programName: String? = null,
    val appointmentId: String? = null,
    val strengthStartedAt: Long? = null,
    val activeValue: GymValue? = null,
    val activeKind: GymSetKind? = null,
) {
    val isPerforming: Boolean get() = strengthStartedAt != null || cardioStartedAt != null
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
    fun workSeconds(now: Long): Int? = (strengthStartedAt ?: cardioStartedAt)?.let {
        ((effectiveNow(now) - it).coerceIn(0, 86_400_000) / 1000).toInt()
    }
}
data class GymSession(
    val id: String, val startMillis: Long, val endMillis: Long, val durationSeconds: Long,
    val blocks: List<GymBlock>, val entries: List<GymEntry>,
    val programName: String? = null, val appointmentId: String? = null,
)
data class GymState(
    val draft: GymDraft? = null, val history: List<GymSession> = emptyList(),
    val programs: List<GymProgram> = emptyList(), val appointments: List<GymAppointment> = emptyList(),
    val customExercises: List<GymExercise> = emptyList(),
) {
    val exercises: List<GymExercise> get() = GymCatalog.exercises + customExercises.filterNot { it.archived }
    fun exercise(id: String): GymExercise = customExercises.firstOrNull { it.id == id }
        ?: runCatching { GymCatalog.get(id) }.getOrNull()
        ?: draft?.blocks?.firstNotNullOfOrNull { it.exerciseDefinitions[id] }
        ?: programs.firstNotNullOfOrNull { program -> program.blocks.firstNotNullOfOrNull { it.exerciseDefinitions[id] } }
        ?: appointments.firstNotNullOfOrNull { appointment -> appointment.program.blocks.firstNotNullOfOrNull { it.exerciseDefinitions[id] } }
        ?: history.firstNotNullOfOrNull { session -> session.entries.firstOrNull { it.slot.exerciseId == id }?.exerciseDefinition }
        ?: error("Unknown exercise identity")
    fun appointmentComplete(id: String) = history.any { it.appointmentId == id }
    fun recent(): List<String> = (draft?.entries.orEmpty().asReversed().asSequence() +
        history.asSequence().flatMap { it.entries.asReversed().asSequence() })
        .map { it.slot.exerciseId }.distinct().take(6).toList()

    fun previous(exerciseId: String): GymValue =
        draft?.entries?.lastOrNull { it.slot.exerciseId == exerciseId }?.value
            ?: history.firstNotNullOfOrNull { session -> session.entries.lastOrNull { it.slot.exerciseId == exerciseId }?.value }
            ?: GymValue.default(exercise(exerciseId))
}

sealed interface GymAction {
    data object Start : GymAction
    data class StartProgram(val programId: String) : GymAction
    data class RepeatSession(val sessionId: String) : GymAction
    data class StartAppointment(val appointmentId: String) : GymAction
    data class SaveProgram(val program: GymProgram) : GymAction
    data class RemoveProgram(val id: String) : GymAction
    data class Schedule(val programId: String, val firstDate: LocalDate, val weeks: Int = 1) : GymAction
    data class RemoveAppointment(val id: String) : GymAction
    data class MoveAppointment(val id: String, val date: LocalDate) : GymAction
    data class SaveExercise(val exercise: GymExercise) : GymAction
    data class RemoveExercise(val id: String) : GymAction
    data class AddBlock(val group: GymGroup, val exercises: List<String>, val initialRounds: Int? = null) : GymAction
    data class AddSingles(val exercises: List<String>, val initialRounds: Int? = null) : GymAction
    data class Regroup(val occurrences: Set<GymOccurrence>, val group: GymGroup?) : GymAction
    data class RemoveOccurrence(val occurrence: GymOccurrence) : GymAction
    data class AddRound(val blockId: String, val exerciseId: String? = null, val kind: GymSetKind? = null) : GymAction
    data class SelectBlock(val id: String) : GymAction
    data class StartSet(val slot: GymSlot, val value: GymValue? = null, val kind: GymSetKind? = null) : GymAction
    data class CancelSet(val slot: GymSlot) : GymAction
    data class SetPendingTarget(val slot: GymSlot, val value: GymValue, val kind: GymSetKind) : GymAction
    data class Record(val slot: GymSlot, val value: GymValue, val kind: GymSetKind = GymSetKind.WORKING) : GymAction
    data class Correct(val entryId: String, val value: GymValue, val kind: GymSetKind? = null) : GymAction
    data class UndoLast(val entryId: String) : GymAction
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
    fun startProgram(program: GymProgram, appointmentId: String? = null): GymState {
        if (draft != null) return this
        val blocks = program.blocks.map { block ->
            block.copy(id = nextId(), exerciseDefinitions = block.exerciseIds.associateWith { id ->
                val saved = block.exercise(id)
                // Plans are snapshots; stable catalogue metadata may be edited without changing
                // the measure or targets. A missing definition never invalidates an old plan.
                runCatching { exercise(id) }.getOrNull()?.takeIf { it.measure == saved.measure } ?: saved
            })
        }
        return copy(draft = GymDraft(nextId(), now, blocks, blocks.first().id,
            programName = program.name, appointmentId = appointmentId, restSeconds = blocks.first().plannedRestSeconds ?: 90))
    }
    when (action) {
        GymAction.Start -> return if (draft != null) this else copy(draft = GymDraft(nextId(), now))
        is GymAction.StartProgram -> return programs.firstOrNull { it.id == action.programId }?.let { startProgram(it) } ?: this
        is GymAction.RepeatSession -> {
            if (draft != null) return this
            val previous = history.firstOrNull { it.id == action.sessionId } ?: return this
            val blocks = repeatBlocks(previous, nextId)
            if (blocks.isEmpty()) return this
            return copy(draft = GymDraft(nextId(), now, blocks, blocks.first().id,
                programName = previous.programName, restSeconds = blocks.first().plannedRestSeconds ?: 90))
        }
        is GymAction.StartAppointment -> return appointments.firstOrNull { it.id == action.appointmentId && !appointmentComplete(it.id) }
            ?.let { startProgram(it.program, it.id) } ?: this
        is GymAction.SaveProgram -> return copy(programs = programs.filterNot { it.id == action.program.id } + action.program)
        is GymAction.RemoveProgram -> return copy(programs = programs.filterNot { it.id == action.id })
        is GymAction.Schedule -> {
            require(action.weeks in 1..12)
            val program = programs.firstOrNull { it.id == action.programId } ?: return this
            val new = (0 until action.weeks).map { action.firstDate.plusWeeks(it.toLong()) }.filter { date ->
                appointments.none { it.date == date && it.program.id == program.id }
            }.map { GymAppointment(nextId(), it, program) }
            return copy(appointments = appointments + new)
        }
        is GymAction.MoveAppointment -> {
            val current = appointments.firstOrNull { it.id == action.id } ?: return this
            if (draft?.appointmentId == action.id || appointmentComplete(action.id)) return this
            if (appointments.any { it.id != action.id && it.program.id == current.program.id && it.date == action.date }) return this
            return copy(appointments = appointments.map { if (it.id == action.id) it.copy(date = action.date) else it })
        }
        is GymAction.RemoveAppointment -> return if (draft?.appointmentId == action.id || appointmentComplete(action.id)) this
        else copy(appointments = appointments.filterNot { it.id == action.id })
        is GymAction.SaveExercise -> {
            val item = action.exercise
            require(CustomGymExercise.isCustomId(item.id) && item.source == GymSource.USER && item.customName != null)
            val previous = runCatching { exercise(item.id) }.getOrNull()
            require(previous == null || previous.measure == item.measure) { "Tracking is fixed for an exercise identity" }
            return copy(customExercises = customExercises.filterNot { it.id == item.id } + item)
        }
        is GymAction.RemoveExercise -> return copy(customExercises = customExercises.map {
            if (it.id == action.id) it.copy(archived = true) else it
        })
        else -> Unit
    }
    val d = draft ?: return this
    fun update(next: GymDraft) = copy(draft = next)
    fun newBlock(group: GymGroup, ids: List<String>, rounds: Int?): GymBlock =
        GymBlock(nextId(), group, ids, plannedRounds = rounds,
            targets = if (rounds != null) ids.associateWith { previous(it) } else emptyMap(),
            exerciseDefinitions = ids.associateWith { exercise(it) })
    return when (action) {
        GymAction.Start, is GymAction.StartProgram, is GymAction.RepeatSession, is GymAction.StartAppointment, is GymAction.SaveProgram,
        is GymAction.RemoveProgram, is GymAction.Schedule, is GymAction.RemoveAppointment, is GymAction.MoveAppointment, is GymAction.SaveExercise,
        is GymAction.RemoveExercise -> this
        is GymAction.AddBlock -> {
            require(d.pausedAt == null && !d.isPerforming)
            val block = newBlock(action.group, action.exercises.toList(), action.initialRounds)
            update(d.copy(blocks = d.blocks + block, selectedBlockId = block.id))
        }
        is GymAction.AddSingles -> {
            require(d.pausedAt == null && !d.isPerforming)
            require(action.exercises.size in 1..50 && action.exercises.distinct().size == action.exercises.size)
            val added = action.exercises.map { newBlock(GymGroup.SINGLE, listOf(it), action.initialRounds) }
            update(d.copy(blocks = d.blocks + added, selectedBlockId = added.first().id))
        }
        is GymAction.Regroup -> {
            val affected = action.occurrences.map { it.blockId }.toSet()
            // Never mutate historical slot identities or disturb an active/resting interval.
            if (d.pausedAt != null || d.isPerforming || d.remainingRest(now) > 0 ||
                d.entries.any { it.slot.blockId in affected }) return this
            val blocks = regroupBlocks(d.blocks, action.occurrences, action.group, nextId)
            if (blocks == d.blocks) return this
            val next = blocks.firstOrNull { it.id == d.selectedBlockId && !d.completed(it) }
                ?: blocks.firstOrNull { !d.completed(it) }
            update(d.copy(blocks = blocks, selectedBlockId = next?.id, restSeconds = next?.plannedRestSeconds ?: d.restSeconds))
        }
        is GymAction.RemoveOccurrence -> {
            if (d.pausedAt != null || d.isPerforming || d.remainingRest(now) > 0 ||
                d.entries.any { it.slot.blockId == action.occurrence.blockId }) return this
            val blocks = removeOccurrence(d.blocks, action.occurrence)
            val next = blocks.firstOrNull { it.id == d.selectedBlockId && !d.completed(it) } ?: blocks.firstOrNull { !d.completed(it) }
            update(d.copy(blocks = blocks, selectedBlockId = next?.id, restSeconds = next?.plannedRestSeconds ?: d.restSeconds))
        }
        is GymAction.AddRound -> {
            val block = d.blocks.firstOrNull { it.id == action.blockId } ?: return this
            val rounds = block.plannedRounds ?: return this
            if (d.pausedAt != null || d.isPerforming || rounds >= 30) return this
            val defaultKinds = (1..rounds).map { round -> block.exerciseIds.associateWith { block.kindFor(round, it) } }
            val chosenKinds = if (action.kind != null && action.exerciseId in block.exerciseIds) defaultKinds.last() + (checkNotNull(action.exerciseId) to action.kind)
            else defaultKinds.last()
            val updated = block.copy(plannedRounds = rounds + 1,
                roundTargets = block.roundTargets.takeIf { it.isNotEmpty() }?.let { it + it.last() }.orEmpty(),
                roundKinds = defaultKinds + chosenKinds)
            update(d.copy(blocks = d.blocks.map { if (it.id == block.id) updated else it }, selectedBlockId = block.id,
                restSeconds = block.plannedRestSeconds ?: d.restSeconds))
        }
        is GymAction.SelectBlock -> {
            require(!d.isPerforming && d.blocks.any { it.id == action.id })
            update(d.copy(selectedBlockId = action.id, restSeconds = d.blocks.first { it.id == action.id }.plannedRestSeconds ?: d.restSeconds))
        }
        is GymAction.StartSet -> {
            val block = d.selectedBlock ?: return this
            if (d.slot != action.slot || d.pausedAt != null || d.remainingRest(now) > 0 || d.isPerforming || d.completed(block)) return this
            val exercise = block.exercise(action.slot.exerciseId)
            require(action.value == null || action.value.validFor(exercise))
            val started = d.copy(activeValue = action.value, activeKind = action.kind)
            if (exercise.measure == GymMeasure.DURATION) update(started.copy(cardioStartedAt = now))
            else update(started.copy(strengthStartedAt = now))
        }
        is GymAction.CancelSet -> if (d.slot != action.slot) this else update(d.copy(strengthStartedAt = null, cardioStartedAt = null, activeValue = null, activeKind = null))
        is GymAction.SetPendingTarget -> {
            val block = d.blocks.firstOrNull { it.id == action.slot.blockId } ?: return this
            val rounds = block.plannedRounds ?: return this
            if (action.slot.round !in 1..rounds || action.slot.exerciseId !in block.exerciseIds ||
                d.entries.any { it.slot == action.slot } || (d.isPerforming && d.slot == action.slot)) return this
            require(action.value.validFor(block.exercise(action.slot.exerciseId)))
            val values = (1..rounds).map { round -> block.exerciseIds.associateWith { id -> checkNotNull(block.targetFor(round, id)) } }
            val types = (1..rounds).map { round -> block.exerciseIds.associateWith { id -> block.kindFor(round, id) } }
            val index = action.slot.round - 1
            update(d.copy(blocks = d.blocks.map {
                if (it.id != block.id) it else block.copy(
                    roundTargets = values.mapIndexed { i, map -> if (i == index) map + (action.slot.exerciseId to action.value) else map },
                    roundKinds = types.mapIndexed { i, map -> if (i == index) map + (action.slot.exerciseId to action.kind) else map },
                )
            }))
        }
        is GymAction.Record -> {
            // Prevent a repeated tap from logging the next round/exercise.
            if (d.slot != action.slot || d.pausedAt != null || d.remainingRest(now) > 0) return this
            val block = checkNotNull(d.selectedBlock)
            val exercise = block.exercise(action.slot.exerciseId)
            require(action.value.validFor(exercise))
            if (d.completed(block)) return this
            val completedRound = action.slot.exerciseId == block.exerciseIds.last()
            val needsRest = completedRound && (block.group != GymGroup.SINGLE || exercise.measure != GymMeasure.DURATION)
            val recorded = d.copy(entries = d.entries + GymEntry(nextId(), action.slot, action.value, now, action.kind, exercise, d.workSeconds(now)),
                cardioStartedAt = null, strengthStartedAt = null, activeValue = null, activeKind = null, restUntil = (now + d.restSeconds * 1000L).takeIf { needsRest && d.restSeconds > 0 })
            if (recorded.completed(block)) {
                val next = recorded.nextBlock(block.id)
                update(recorded.copy(selectedBlockId = next?.id, restSeconds = next?.plannedRestSeconds ?: recorded.restSeconds,
                    restUntil = recorded.restUntil.takeIf { next != null }))
            } else update(recorded)
        }
        is GymAction.Correct -> {
            val entry = d.entries.firstOrNull { it.id == action.entryId } ?: return this
            require(action.value.validFor(entry.exercise()))
            // Corrections don't stop or restart a running rest timer.
            update(d.copy(entries = d.entries.map { if (it.id == action.entryId) it.copy(value = action.value, kind = action.kind ?: it.kind) else it }))
        }
        is GymAction.UndoLast -> {
            val last = d.entries.lastOrNull() ?: return this
            if (last.id != action.entryId || d.isPerforming || d.pausedAt != null) return this
            // Only the latest chronological record can be withdrawn; never reindex a partially
            // completed circuit or silently delete a different set.
            update(d.copy(entries = d.entries.dropLast(1), selectedBlockId = last.slot.blockId, restUntil = null,
                restSeconds = d.blocks.firstOrNull { it.id == last.slot.blockId }?.plannedRestSeconds ?: d.restSeconds))
        }
        is GymAction.StartCardio -> {
            if (d.slot != action.slot || d.pausedAt != null || d.remainingRest(now) > 0 || d.isPerforming) return this
            require(d.selectedBlock?.exercise(action.slot.exerciseId)?.measure == GymMeasure.DURATION)
            if (d.selectedBlock?.let { d.completed(it) } == true) return this
            update(d.copy(cardioStartedAt = now))
        }
        GymAction.CancelCardio -> update(d.copy(cardioStartedAt = null, activeValue = null, activeKind = null))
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
                restUntil = d.restUntil?.plus(shift), cardioStartedAt = d.cardioStartedAt?.plus(shift), strengthStartedAt = d.strengthStartedAt?.plus(shift)))
        }
        GymAction.Finish -> if (d.entries.isEmpty() || d.isPerforming) this else copy(draft = null,
            history = listOf(GymSession(d.id, d.startMillis, maxOf(now, d.startMillis), d.elapsedSeconds(now), d.blocks, d.entries, d.programName, d.appointmentId)) + history)
        GymAction.Discard -> copy(draft = null)
    }
}
