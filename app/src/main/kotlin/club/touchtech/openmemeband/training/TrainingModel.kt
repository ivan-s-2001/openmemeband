package club.touchtech.openmemeband.training

import java.time.LocalDate
import java.util.UUID

/** Manual gym records are phone-side only; never synthesized into band-origin workout files. */
enum class GymDimension { REPS, WEIGHT, ASSISTANCE, TIME, DISTANCE }

/** All nonempty combinations; added modes never change the meaning of legacy enum names. */
enum class GymMeasure(vararg dimensions: GymDimension) {
    LOAD(GymDimension.REPS, GymDimension.WEIGHT),
    REPS(GymDimension.REPS),
    ASSISTANCE(GymDimension.REPS, GymDimension.ASSISTANCE),
    DURATION(GymDimension.TIME),
    WEIGHT(GymDimension.WEIGHT),
    DISTANCE(GymDimension.DISTANCE),
    TIME_DISTANCE(GymDimension.TIME, GymDimension.DISTANCE),
    REPS_TIME(GymDimension.REPS, GymDimension.TIME),
    REPS_DISTANCE(GymDimension.REPS, GymDimension.DISTANCE),
    REPS_TIME_DISTANCE(GymDimension.REPS, GymDimension.TIME, GymDimension.DISTANCE),
    WEIGHT_TIME(GymDimension.WEIGHT, GymDimension.TIME),
    WEIGHT_DISTANCE(GymDimension.WEIGHT, GymDimension.DISTANCE),
    WEIGHT_TIME_DISTANCE(GymDimension.WEIGHT, GymDimension.TIME, GymDimension.DISTANCE),
    LOAD_TIME(GymDimension.WEIGHT, GymDimension.REPS, GymDimension.TIME),
    LOAD_DISTANCE(GymDimension.WEIGHT, GymDimension.REPS, GymDimension.DISTANCE),
    LOAD_TIME_DISTANCE(GymDimension.WEIGHT, GymDimension.REPS, GymDimension.TIME, GymDimension.DISTANCE),
    ASSISTANCE_ONLY(GymDimension.ASSISTANCE),
    ASSISTANCE_TIME(GymDimension.ASSISTANCE, GymDimension.TIME),
    ASSISTANCE_DISTANCE(GymDimension.ASSISTANCE, GymDimension.DISTANCE),
    ASSISTANCE_TIME_DISTANCE(GymDimension.ASSISTANCE, GymDimension.TIME, GymDimension.DISTANCE),
    ASSISTANCE_REPS_TIME(GymDimension.ASSISTANCE, GymDimension.REPS, GymDimension.TIME),
    ASSISTANCE_REPS_DISTANCE(GymDimension.ASSISTANCE, GymDimension.REPS, GymDimension.DISTANCE),
    ASSISTANCE_REPS_TIME_DISTANCE(GymDimension.ASSISTANCE, GymDimension.REPS, GymDimension.TIME, GymDimension.DISTANCE),
    ;

    val fields = dimensions.toSet()
    val hasReps get() = GymDimension.REPS in fields
    val hasWeight get() = GymDimension.WEIGHT in fields
    val assisted get() = GymDimension.ASSISTANCE in fields
    val hasMass get() = hasWeight || assisted
    val hasTime get() = GymDimension.TIME in fields
    val hasDistance get() = GymDimension.DISTANCE in fields

    companion object {
        fun toggle(measure: GymMeasure?, field: GymDimension): GymMeasure? {
            val current = measure?.fields.orEmpty()
            val next = if (field in current) current - field else when (field) {
                GymDimension.WEIGHT -> current - GymDimension.ASSISTANCE + field
                GymDimension.ASSISTANCE -> current - GymDimension.WEIGHT + field
                else -> current + field
            }
            return entries.firstOrNull { it.fields == next }
        }
    }
}
enum class GymSetKind { WORKING, WARMUP, DROP, FAILURE }
enum class GymMuscle { LEGS, BACK, CHEST, SHOULDERS, ARMS, CORE, CARDIO, UNKNOWN }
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
    val reviewed: Boolean = false,
    val canonicalName: String? = null,
) {
    init {
        require(id.isNotBlank() && id.length <= 700)
        require(customName != null || (!id.startsWith("exercise:") && !id.startsWith("custom:")))
        require(customName == null || (customName.length in 1..100 && customName.isNotBlank() && customName.none(Char::isISOControl)))
        require(primaryMuscles.intersect(secondaryMuscles).isEmpty())
        require(notes == null || notes.length <= 2000)
        require(canonicalName == null || (canonicalName.isNotBlank() && canonicalName.length <= 100))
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
    } + expandedGymExercises + gymVariants
    private val byId = exercises.associateBy { it.id }
    fun get(id: String): GymExercise = requireNotNull(byId[id] ?: CustomGymExercise.decode(id))
}

/** Fixed base units: integer grams, repetitions, whole seconds; no floating-point mass storage. */
data class GymValue(val reps: Int? = null, val grams: Int? = null, val seconds: Int? = null, val distanceMeters: Int? = null) {
    fun validFor(exercise: GymExercise): Boolean {
        val measure = exercise.measure
        return (if (measure.hasReps) (reps ?: 0) in 1..999 else reps == null) &&
            (if (measure.hasMass) (grams ?: -1) in 0..1_000_000 else grams == null) &&
            (if (measure.hasTime) (seconds ?: 0) in 1..86_400 else seconds == null) &&
            (if (measure.hasDistance) (distanceMeters ?: 0) in 1..1_000_000 else distanceMeters == null)
    }

    fun validPartialFor(exercise: GymExercise): Boolean {
        if (forMeasure(exercise.measure, reps, grams, seconds, distanceMeters) != this) return false
        val fallback = default(exercise)
        return GymValue(reps ?: fallback.reps, grams ?: fallback.grams, seconds ?: fallback.seconds,
            distanceMeters ?: fallback.distanceMeters).validFor(exercise)
    }

    companion object {
        fun forMeasure(measure: GymMeasure, reps: Int?, grams: Int?, seconds: Int?, meters: Int?): GymValue =
            GymValue(reps.takeIf { measure.hasReps }, grams.takeIf { measure.hasMass },
                seconds.takeIf { measure.hasTime }, meters.takeIf { measure.hasDistance })

        fun default(exercise: GymExercise): GymValue = forMeasure(exercise.measure, 10, 0, 300, 100)
    }
}

data class GymSlot(val blockId: String, val round: Int, val exerciseId: String)
data class GymBlock(
    val id: String, val group: GymGroup, val exerciseIds: List<String>,
    val plannedRounds: Int? = null, val targets: Map<String, GymValue> = emptyMap(),
    val roundTargets: List<Map<String, GymValue>> = emptyList(),
    val roundKinds: List<Map<String, GymSetKind>> = emptyList(),
    val exerciseDefinitions: Map<String, GymExercise> = emptyMap(),
    val roundEnds: Map<String, Int> = emptyMap(),
    val roundStarts: Map<String, Int> = emptyMap(),
    val freeFlow: Boolean = false,
) {
    init {
        require(exerciseIds.size in group.minimum..group.maximum)
        require(exerciseIds.distinct().size == exerciseIds.size)
        require(exerciseDefinitions.keys.all { it in exerciseIds })
        require(exerciseDefinitions.all { (id, definition) -> id == definition.id })
        exerciseIds.forEach { exercise(it) }
        require(plannedRounds == null || plannedRounds in 1..30)
        require(roundEnds.keys.all { it in exerciseIds } && roundStarts.keys.all { it in exerciseIds })
        require(roundEnds.all { (id, end) -> plannedRounds != null && end in (roundStarts[id] ?: 1)..plannedRounds })
        require(roundStarts.all { (id, start) -> plannedRounds != null && start in 1..(roundEnds[id] ?: plannedRounds) })
        require(targets.keys.all { it in exerciseIds })
        targets.forEach { (id, value) -> require(value.validFor(exercise(id))) }
        require(roundTargets.isEmpty() || roundTargets.size == plannedRounds)
        require(roundKinds.isEmpty() || roundKinds.size == plannedRounds)
        roundTargets.forEach { round ->
            require(if (freeFlow) round.keys.all { it in exerciseIds } else round.keys == exerciseIds.toSet())
            round.forEach { (id, value) -> require(value.validFor(exercise(id))) }
        }
        roundKinds.forEach { require(it.keys == exerciseIds.toSet()) }
    }
    fun firstRound(id: String) = roundStarts[id] ?: 1
    fun finalRound(id: String): Int? = roundEnds[id] ?: plannedRounds
    fun contains(slot: GymSlot): Boolean = slot.blockId == this.id &&
        slot.exerciseId in exerciseIds &&
        slot.round >= firstRound(slot.exerciseId) &&
        (finalRound(slot.exerciseId)?.let { slot.round <= it } ?: true)
    fun exercise(id: String): GymExercise = exerciseDefinitions[id] ?: GymCatalog.get(id)
    fun targetFor(round: Int, id: String): GymValue? = roundTargets.getOrNull(round - 1)?.get(id) ?: targets[id]
    internal fun targetRow(round: Int): Map<String, GymValue> = exerciseIds.mapNotNull { id ->
        val value = targetFor(round, id) ?: GymValue.default(exercise(id)).takeUnless { freeFlow }
        value?.let { id to it }
    }.toMap()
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
    val cardioStartedAt: Long? = null,
    val programName: String? = null,
    val appointmentId: String? = null,
    val strengthStartedAt: Long? = null,
    val activeValue: GymValue? = null,
    val activeKind: GymSetKind? = null,
    val selectedSlot: GymSlot? = null,
    val skippedSlots: Set<GymSlot> = emptySet(),
    val programId: String? = null,
    val roundBoundary: Int? = null,
) {
    val isPerforming: Boolean get() = strengthStartedAt != null || cardioStartedAt != null
    val selectedBlock: GymBlock? get() = blocks.firstOrNull { it.id == selectedBlockId }
    fun nextPending(block: GymBlock): GymSlot? {
        val done = entries.mapTo(mutableSetOf()) { it.slot } + skippedSlots
        val last = block.plannedRounds ?: (done.filter { it.blockId == block.id }.maxOfOrNull { it.round } ?: 1)
        return (1..last).asSequence().flatMap { round -> block.exerciseIds.asSequence().map { GymSlot(block.id, round, it) } }
            .firstOrNull { block.contains(it) && it !in done }
    }
    fun nextPendingFor(block: GymBlock, exerciseId: String): GymSlot? {
        val done = entries.mapTo(mutableSetOf()) { it.slot } + skippedSlots
        val end = block.finalRound(exerciseId) ?: (done.filter { it.blockId == block.id }.maxOfOrNull { it.round } ?: 1)
        return (block.firstRound(exerciseId)..end).asSequence().map { GymSlot(block.id, it, exerciseId) }
            .firstOrNull { block.contains(it) && it !in done }
    }
    val slot: GymSlot? get() = selectedBlock?.takeIf { roundBoundary == null }?.let { block ->
        selectedSlot?.takeIf { (isPerforming || block.exerciseIds.size == 1) && block.contains(it) && it !in skippedSlots && entries.none { e -> e.slot == it } }
            ?: nextPending(block)
    }
    private fun effectiveNow(now: Long) = pausedAt ?: now
    fun elapsedSeconds(now: Long): Long = ((effectiveNow(now) - startMillis - pausedMillis).coerceAtLeast(0) / 1000)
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
    val programName: String? = null, val appointmentId: String? = null, val programId: String? = null,
)
data class GymState(
    val draft: GymDraft? = null, val history: List<GymSession> = emptyList(),
    val programs: List<GymProgram> = emptyList(), val appointments: List<GymAppointment> = emptyList(),
    val customExercises: List<GymExercise> = emptyList(),
    val exerciseAliases: Map<String, List<String>> = emptyMap(),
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
    fun reopensAppointmentOnRemove(sessionId: String): Boolean {
        val appointmentId = history.firstOrNull { it.id == sessionId }?.appointmentId ?: return false
        return appointments.any { it.id == appointmentId } && history.none { it.id != sessionId && it.appointmentId == appointmentId }
    }
    fun recent(): List<String> = (draft?.entries.orEmpty().asReversed().asSequence() +
        history.asSequence().flatMap { it.entries.asReversed().asSequence() })
        .map { it.slot.exerciseId }.distinct().take(6).toList()

    /** Actual history only; defaults for new exercises are never called historical measurements. */
    fun previousActual(exerciseId: String): GymValue? {
        val measure = runCatching { exercise(exerciseId) }.getOrNull() ?: return null
        return (draft?.entries.orEmpty().asReversed().asSequence() + history.asSequence().flatMap { it.entries.asReversed().asSequence() })
            .filter { it.matchesExercise(measure) && it.value.validFor(measure) }.maxByOrNull { it.atMillis }?.value
    }

    fun measurementVariant(source: GymExercise, measure: GymMeasure, label: String): GymExercise {
        if (source.measure == measure) return source
        val origin = source.originId?.takeIf { source.reviewed } ?: source.id
        val existing = exercises.firstOrNull { it.measure == measure && (it.id == origin || (it.originId == origin && (it.reviewed || it.canonicalName == label))) }
        if (existing != null) return existing
        return CustomGymExercise.create(label, source.muscle, measure).copy(category = source.category, equipment = source.equipment,
            primaryMuscles = source.primaryMuscles, secondaryMuscles = source.secondaryMuscles, originId = origin,
            reviewed = source.muscle != GymMuscle.UNKNOWN, canonicalName = label)
    }

    fun previous(exerciseId: String): GymValue = previousActual(exerciseId) ?: GymValue.default(exercise(exerciseId))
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
    data class SaveExerciseAliases(val exerciseId: String, val names: List<String>) : GymAction
    data class NormalizeExercise(val exercise: GymExercise) : GymAction
    data class NormalizeExercises(val exercises: List<GymExercise>) : GymAction
    data class RemoveExercise(val id: String) : GymAction
    data class AddBlock(val group: GymGroup, val exercises: List<String>, val initialRounds: Int? = null, val freeFlow: Boolean = false) : GymAction
    data class AddSingles(val exercises: List<String>, val initialRounds: Int? = null, val freeFlow: Boolean = false) : GymAction
    data class QuickAdd(val exercise: GymExercise, val blockId: String? = null, val initial: GymValue? = null) : GymAction
    data class AddToBlock(val blockId: String, val exerciseIds: List<String>) : GymAction
    data class SelectSlot(val slot: GymSlot) : GymAction
    data class SkipSlot(val slot: GymSlot) : GymAction

    /** Round extension and closing are explicit, idempotent on stale taps. */
    data class ContinueRound(val blockId: String, val completedRound: Int) : GymAction
    data class FinishBlock(val blockId: String) : GymAction
    data class ReorderExercises(val blockId: String, val ids: List<String>) : GymAction
    data class ReorderBlocks(val expectedIds: List<String>, val ids: List<String>) : GymAction
    data class ResizeExercise(val blockId: String, val exerciseId: String, val rounds: Int) : GymAction
    data class SaveSession(val session: GymSession) : GymAction
    data class RemoveSession(val id: String) : GymAction
    data class Regroup(val occurrences: Set<GymOccurrence>, val group: GymGroup?) : GymAction
    data class RemoveOccurrence(val occurrence: GymOccurrence, val confirmedEntryIds: Set<String>? = null) : GymAction
    data class AddRound(val blockId: String, val exerciseId: String? = null, val kind: GymSetKind? = null) : GymAction
    data class SelectBlock(val id: String) : GymAction
    data class StartSet(val slot: GymSlot, val value: GymValue? = null, val kind: GymSetKind? = null) : GymAction
    data class CancelSet(val slot: GymSlot) : GymAction
    data class SetPendingTarget(val slot: GymSlot, val value: GymValue, val kind: GymSetKind) : GymAction
    data class Record(val slot: GymSlot, val value: GymValue, val kind: GymSetKind = GymSetKind.WORKING) : GymAction
    data class Correct(val entryId: String, val value: GymValue, val kind: GymSetKind? = null) : GymAction
    data class UndoLast(val entryId: String) : GymAction
    data class RemoveSet(val entryId: String) : GymAction
    data class RemoveRound(val blockId: String, val round: Int, val confirmedEntryIds: Set<String>) : GymAction
    data class StartCardio(val slot: GymSlot) : GymAction
    data object CancelCardio : GymAction
    data object TogglePause : GymAction
    data object ResumeLegacyPause : GymAction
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
            programName = program.name, appointmentId = appointmentId, programId = program.id))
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
                programName = previous.programName, programId = previous.programId))
        }
        is GymAction.StartAppointment -> return appointments.firstOrNull { it.id == action.appointmentId && !appointmentComplete(it.id) }
            ?.let { startProgram(it.program, it.id) } ?: this
        is GymAction.SaveProgram -> return copy(programs = programs.filterNot { it.id == action.program.id } + action.program)
        is GymAction.RemoveSession -> return copy(history = history.filterNot { it.id == action.id })
        is GymAction.SaveSession -> {
            val original = history.firstOrNull { it.id == action.session.id } ?: return this
            val edited = action.session
            require(edited.id == original.id && edited.appointmentId == original.appointmentId && edited.programName == original.programName && edited.programId == original.programId)
            require(edited.entries.map { it.id }.distinct().size == edited.entries.size && edited.entries.map { it.slot }.distinct().size == edited.entries.size)
            require(edited.entries.all { entry -> edited.blocks.any { it.id == entry.slot.blockId && entry.slot.exerciseId in it.exerciseIds } })
            val fresh = edited.blocks.flatMap { it.exerciseDefinitions.values }.filter { definition ->
                definition.source == GymSource.USER && customExercises.none { it.id == definition.id }
            }.distinctBy { it.id }
            return copy(history = history.map { if (it.id == edited.id) edited else it }, customExercises = customExercises + fresh)
        }
        is GymAction.QuickAdd -> {
            if (draft == null || draft.pausedAt != null || draft.isPerforming) return this
            val item = action.exercise
            val existing = runCatching { exercise(item.id) }.getOrNull()
            if (existing == null) require(item.source == GymSource.USER && CustomGymExercise.isCustomId(item.id))
            else require(existing.measure == item.measure)
            // New identity and workout addition are a single transaction.
            val withExercise = if (existing == null) copy(customExercises = customExercises + item) else this
            val free = draft.programName == null && draft.appointmentId == null
            val added = withExercise.applyAction(if (action.blockId == null) GymAction.AddSingles(listOf(item.id), 1, freeFlow = free)
            else GymAction.AddToBlock(action.blockId, listOf(item.id)), now, nextId)
            if (added.draft == draft) return this
            val block = added.draft?.selectedBlock ?: return this
            val slot = added.draft.nextPendingFor(block, item.id) ?: return added
            val initial = action.initial
            val withTarget = if (initial == null) added else {
                require(initial.validFor(item))
                added.applyAction(GymAction.SetPendingTarget(slot, initial, GymSetKind.WORKING), now, nextId)
            }
            return withTarget.applyAction(GymAction.SelectSlot(slot), now, nextId)
        }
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
        is GymAction.SaveExerciseAliases -> {
            val item = runCatching { exercise(action.exerciseId) }.getOrNull() ?: return this
            val key = item.originId?.takeIf { item.reviewed } ?: item.id
            val names = cleanGymAliases(action.names)
            return copy(exerciseAliases = if (names.isEmpty()) exerciseAliases - key else exerciseAliases + (key to names))
        }
        is GymAction.NormalizeExercises -> {
            require(action.exercises.map { it.id }.distinct().size == action.exercises.size)
            return action.exercises.fold(this) { current, item -> current.applyAction(GymAction.NormalizeExercise(item), now, nextId) }
        }
        is GymAction.NormalizeExercise -> {
            val item = action.exercise
            val previous = customExercises.firstOrNull { it.id == item.id } ?: return this
            require(previous.measure == item.measure && previous.customName == item.customName && item.reviewed)
            // Confirmed metadata enrichment only. Every historical name, measured value, set ID and time stays intact.
            fun enrich(definition: GymExercise): GymExercise = definition.copy(muscle = item.muscle, category = item.category,
                equipment = item.equipment, primaryMuscles = item.primaryMuscles, secondaryMuscles = item.secondaryMuscles,
                reviewed = true, originId = item.originId, canonicalName = item.canonicalName)
            val sessions = history.map { session ->
                if (session.entries.none { it.slot.exerciseId == item.id }) session else session.copy(
                    entries = session.entries.map { entry -> if (entry.slot.exerciseId == item.id) entry.copy(exerciseDefinition = enrich(entry.exercise())) else entry },
                    blocks = session.blocks.map { block ->
                        if (item.id in block.exerciseIds) block.copy(exerciseDefinitions = block.exerciseDefinitions + (item.id to enrich(block.exercise(item.id)))) else block
                    })
            }
            fun enrichBlock(block: GymBlock): GymBlock =
                if (item.id in block.exerciseIds) block.copy(exerciseDefinitions = block.exerciseDefinitions + (item.id to enrich(block.exercise(item.id)))) else block
            val origin = item.originId
            val aliases = if (origin != null) {
                val original = checkNotNull(item.customName)
                val names = cleanGymAliases(exerciseAliases[origin].orEmpty() + exerciseAliases[item.id].orEmpty() + original)
                    .filter { gymSearchText(it) != gymSearchText(item.canonicalName.orEmpty()) }
                val withoutOld = exerciseAliases - item.id
                if (names.isEmpty()) withoutOld - origin else withoutOld + (origin to names)
            } else exerciseAliases
            return copy(history = sessions, customExercises = customExercises.map { if (it.id == item.id) item else it }, exerciseAliases = aliases,
                draft = draft?.let { active ->
                    active.copy(blocks = active.blocks.map(::enrichBlock),
                        entries = active.entries.map { entry -> if (entry.slot.exerciseId == item.id) entry.copy(exerciseDefinition = enrich(entry.exercise())) else entry })
                },
                programs = programs.map { it.copy(blocks = it.blocks.map(::enrichBlock)) },
                appointments = appointments.map { it.copy(program = it.program.copy(blocks = it.program.blocks.map(::enrichBlock))) })
        }
        is GymAction.RemoveExercise -> return copy(customExercises = customExercises.map {
            if (it.id == action.id) it.copy(archived = true) else it
        })
        else -> Unit
    }
    val d = draft ?: return this
    fun update(next: GymDraft) = copy(draft = next)
    fun insertAfterSelected(added: List<GymBlock>): List<GymBlock> {
        val anchor = d.blocks.indexOfFirst { it.id == d.selectedBlockId }
        return if (anchor < 0) d.blocks + added else d.blocks.take(anchor + 1) + added + d.blocks.drop(anchor + 1)
    }
    fun newBlock(group: GymGroup, ids: List<String>, rounds: Int?, freeFlow: Boolean = false): GymBlock =
        GymBlock(nextId(), group, ids, plannedRounds = rounds,
            targets = if (rounds == null) emptyMap() else if (freeFlow) ids.mapNotNull { id -> previousActual(id)?.let { id to it } }.toMap()
            else ids.associateWith { previous(it) },
            exerciseDefinitions = ids.associateWith { exercise(it) }, freeFlow = freeFlow)
    return when (action) {
        GymAction.Start, is GymAction.StartProgram, is GymAction.RepeatSession, is GymAction.StartAppointment, is GymAction.SaveProgram,
        is GymAction.RemoveProgram, is GymAction.Schedule, is GymAction.RemoveAppointment, is GymAction.MoveAppointment, is GymAction.SaveExercise,
        is GymAction.RemoveExercise, is GymAction.SaveSession, is GymAction.RemoveSession, is GymAction.QuickAdd, is GymAction.NormalizeExercise, is GymAction.NormalizeExercises, is GymAction.SaveExerciseAliases -> this
        is GymAction.AddBlock -> {
            if (d.pausedAt != null || d.isPerforming) return this
            val block = newBlock(action.group, action.exercises.toList(), action.initialRounds, action.freeFlow)
            update(d.copy(blocks = insertAfterSelected(listOf(block)), selectedBlockId = block.id, selectedSlot = null, roundBoundary = null))
        }
        is GymAction.AddSingles -> {
            if (d.pausedAt != null || d.isPerforming) return this
            require(action.exercises.size in 1..50 && action.exercises.distinct().size == action.exercises.size)
            val added = action.exercises.map { newBlock(GymGroup.SINGLE, listOf(it), action.initialRounds, action.freeFlow) }
            update(d.copy(blocks = insertAfterSelected(added), selectedBlockId = added.first().id, selectedSlot = null, roundBoundary = null))
        }
        is GymAction.AddToBlock -> {
            val block = d.blocks.firstOrNull { it.id == action.blockId } ?: return this
            if (d.pausedAt != null || d.isPerforming || block.plannedRounds == null) return this
            val additions = action.exerciseIds.distinct().filterNot { it in block.exerciseIds }
            if (additions.isEmpty() || additions.size + block.exerciseIds.size > 50) return this
            val first = d.roundBoundary?.takeIf { d.selectedBlockId == block.id } ?: d.nextPending(block)?.round ?: block.plannedRounds
            val ids = block.exerciseIds + additions
            val definitions = block.exerciseDefinitions + additions.associateWith { exercise(it) }
            val extra = additions.associateWith { previous(it) }
            val initialTargets = if (block.freeFlow) additions.mapNotNull { id -> previousActual(id)?.let { id to it } }.toMap() else extra
            val updated = block.copy(group = GymGroup.CIRCUIT, exerciseIds = ids,
                targets = block.targets + initialTargets, exerciseDefinitions = definitions,
                roundTargets = block.roundTargets.map { it + initialTargets },
                roundKinds = block.roundKinds.map { it + additions.associateWith { GymSetKind.WORKING } },
                roundStarts = block.roundStarts + additions.associateWith { first })
            update(d.copy(blocks = d.blocks.map { if (it.id == block.id) updated else it },
                selectedBlockId = block.id, roundBoundary = null, selectedSlot = d.slot?.takeIf { it.blockId == block.id && updated.contains(it) }))
        }
        is GymAction.SelectSlot -> {
            val block = d.blocks.firstOrNull { it.id == action.slot.blockId } ?: return this
            if (d.isPerforming ||
                d.pausedAt != null ||
                (d.roundBoundary != null && d.selectedBlockId == block.id) ||
                !block.contains(action.slot) ||
                (block.exerciseIds.size > 1 && d.nextPending(block) != action.slot) ||
                d.entries.any { it.slot == action.slot } ||
                action.slot in d.skippedSlots) return this
            update(d.copy(selectedBlockId = block.id, selectedSlot = action.slot, roundBoundary = null))
        }
        is GymAction.SkipSlot -> {
            val block = d.selectedBlock ?: return this
            if (d.isPerforming || d.pausedAt != null || d.slot != action.slot || !block.contains(action.slot)) return this
            val skipped = d.skippedSlots + action.slot
            val roundDone = block.exerciseIds.all { id ->
                val candidate = GymSlot(block.id, action.slot.round, id)
                !block.contains(candidate) || candidate in skipped || d.entries.any { it.slot == candidate }
            }
            update(d.copy(skippedSlots = skipped, selectedSlot = null, roundBoundary = action.slot.round.takeIf { (block.freeFlow || block.exerciseIds.size > 1) && roundDone }))
        }
        is GymAction.ContinueRound -> {
            val block = d.selectedBlock?.takeIf { it.id == action.blockId } ?: return this
            if (d.isPerforming || d.pausedAt != null || (d.roundBoundary == null && !d.completed(block))) return this
            val rounds = block.plannedRounds ?: (d.entries.filter { it.slot.blockId == block.id }.maxOfOrNull { it.slot.round } ?: 1)
            val closedRound = d.roundBoundary ?: rounds
            if (closedRound != action.completedRound) return this
            if (d.nextPending(block) != null) return update(d.copy(roundBoundary = null, selectedSlot = null))
            if (rounds >= 30) return this
            val nextRound = rounds + 1
            val ends = block.exerciseIds.associateWith { id ->
                val end = block.finalRound(id) ?: rounds
                if (end == rounds) nextRound else end
            }
            val targets = block.exerciseIds.mapNotNull { id ->
                val prior = d.entries.lastOrNull { it.slot.blockId == block.id && it.slot.exerciseId == id }?.value
                    ?: block.targetFor(rounds, id) ?: GymValue.default(block.exercise(id)).takeUnless { block.freeFlow }
                prior?.let { id to it }
            }.toMap()
            val targetRows = (1..rounds).map { r -> block.targetRow(r) }
            val kindRows = (1..rounds).map { r -> block.exerciseIds.associateWith { id -> block.kindFor(r, id) } }
            val extended = block.copy(plannedRounds = nextRound, roundEnds = ends,
                targets = block.targets.ifEmpty { targets }, roundTargets = targetRows + targets, roundKinds = kindRows + kindRows.last())
            update(d.copy(blocks = d.blocks.map { if (it.id == block.id) extended else it }, selectedSlot = null, roundBoundary = null))
        }
        is GymAction.FinishBlock -> {
            val block = d.selectedBlock?.takeIf { it.id == action.blockId } ?: return this
            val rounds = block.plannedRounds ?: (d.entries.filter { it.slot.blockId == block.id }.maxOfOrNull { it.slot.round } ?: 1)
            val actual = d.entries.mapTo(mutableSetOf()) { it.slot }
            val skipped = (1..rounds).flatMap { round -> block.exerciseIds.map { GymSlot(block.id, round, it) } }
                .filter { block.contains(it) && it !in actual }.toSet()
            val closed = d.copy(skippedSlots = d.skippedSlots + skipped, selectedSlot = null, roundBoundary = null, cardioStartedAt = null, strengthStartedAt = null, activeValue = null, activeKind = null)
            val next = closed.nextBlock(block.id)
            update(closed.copy(selectedBlockId = next?.id))
        }
        is GymAction.ReorderExercises -> {
            val block = d.blocks.firstOrNull { it.id == action.blockId } ?: return this
            if (d.pausedAt != null || d.isPerforming || block.exerciseIds.size < 2 ||
                action.ids.size != block.exerciseIds.size || action.ids.toSet() != block.exerciseIds.toSet() ||
                action.ids == block.exerciseIds) return this
            val updated = block.copy(exerciseIds = action.ids.toList())
            update(d.copy(blocks = d.blocks.map { if (it.id == block.id) updated else it },
                selectedSlot = d.selectedSlot.takeUnless { d.selectedBlockId == block.id }))
        }
        is GymAction.ReorderBlocks -> {
            // Validate against the transaction's current order, including stale editors.
            val currentIds = d.blocks.map { it.id }
            if (d.pausedAt != null || d.isPerforming || currentIds.size < 2 ||
                action.expectedIds != currentIds || action.ids == currentIds ||
                action.ids.size != currentIds.size || action.ids.toSet() != currentIds.toSet()) return this
            val byId = d.blocks.associateBy { it.id }
            // Only reorder the existing block objects. Slot identities, facts, boundaries,
            // skipped sets, and all planned targets remain byte-for-byte identical.
            update(d.copy(blocks = action.ids.map(byId::getValue)))
        }
        is GymAction.ResizeExercise -> {
            val block = d.blocks.firstOrNull { it.id == action.blockId } ?: return this
            val rounds = block.plannedRounds ?: return this
            if (d.isPerforming || d.pausedAt != null || action.exerciseId !in block.exerciseIds || action.rounds !in block.firstRound(action.exerciseId)..30) return this
            val lastFact = d.entries.filter { it.slot.blockId == block.id && it.slot.exerciseId == action.exerciseId }.maxOfOrNull { it.slot.round } ?: 0
            if (action.rounds < lastFact) return this
            val maxRounds = maxOf(rounds, action.rounds)
            val ends = block.exerciseIds.associateWith { if (it == action.exerciseId) action.rounds else block.finalRound(it) ?: rounds }
            val targets = block.roundTargets.takeIf { it.isNotEmpty() }?.let { old -> List(maxRounds) { old.getOrNull(it) ?: old.last() } }.orEmpty()
            val kinds = block.roundKinds.takeIf { it.isNotEmpty() }?.let { old -> List(maxRounds) { old.getOrNull(it) ?: old.last() } }.orEmpty()
            val updated = block.copy(plannedRounds = maxRounds, roundEnds = ends, roundTargets = targets, roundKinds = kinds)
            update(d.copy(blocks = d.blocks.map { if (it.id == block.id) updated else it }, selectedBlockId = block.id, selectedSlot = null, roundBoundary = null))
        }
        is GymAction.Regroup -> {
            val affected = action.occurrences.map { it.blockId }.toSet()
            // Never mutate historical slot identities or disturb an active set.
            if (d.pausedAt != null ||
                d.isPerforming ||
                d.entries.any { it.slot.blockId in affected } ||
                d.skippedSlots.any { it.blockId in affected }) return this
            val blocks = regroupBlocks(d.blocks, action.occurrences, action.group, nextId)
            if (blocks == d.blocks) return this
            val next = blocks.firstOrNull { it.id == d.selectedBlockId && !d.completed(it) }
                ?: blocks.firstOrNull { !d.completed(it) }
            update(d.copy(blocks = blocks, selectedBlockId = next?.id, selectedSlot = null, roundBoundary = null))
        }
        is GymAction.RemoveOccurrence -> update(d.removeWorkoutOccurrence(action.occurrence, action.confirmedEntryIds))
        is GymAction.AddRound -> {
            val block = d.blocks.firstOrNull { it.id == action.blockId } ?: return this
            val rounds = block.plannedRounds ?: return this
            if (d.pausedAt != null || d.isPerforming || rounds >= 30) return this
            val exerciseId = action.exerciseId?.takeIf { it in block.exerciseIds }
            val newRound = if (exerciseId == null) rounds + 1 else (block.finalRound(exerciseId) ?: rounds) + 1
            if (newRound > 30) return this
            val maxRounds = maxOf(rounds, newRound)
            val defaultKinds = (1..maxRounds).map { round -> block.exerciseIds.associateWith { block.kindFor(round.coerceAtMost(rounds), it) } }
            val chosen = defaultKinds.mapIndexed { index, kinds -> if (action.kind != null && exerciseId != null && index + 1 == newRound) kinds + (exerciseId to action.kind) else kinds }
            val updated = block.copy(plannedRounds = maxRounds,
                roundEnds = if (exerciseId == null) emptyMap() else block.exerciseIds.associateWith { id -> if (id == exerciseId) newRound else block.finalRound(id) ?: rounds },
                roundTargets = block.roundTargets.takeIf { it.isNotEmpty() }?.let { old -> List(maxRounds) { old.getOrNull(it) ?: old.last() } }.orEmpty(),
                roundKinds = chosen)
            update(d.copy(blocks = d.blocks.map { if (it.id == block.id) updated else it }, selectedBlockId = block.id, selectedSlot = null, roundBoundary = null))
        }
        is GymAction.SelectBlock -> {
            if (d.isPerforming || d.pausedAt != null || d.blocks.none { it.id == action.id }) return this
            update(d.copy(selectedBlockId = action.id, selectedSlot = null, roundBoundary = null))
        }
        is GymAction.StartSet -> {
            val block = d.selectedBlock ?: return this
            if (d.slot != action.slot || d.pausedAt != null || d.isPerforming || d.completed(block)) return this
            val exercise = block.exercise(action.slot.exerciseId)
            require(action.value == null || if (exercise.measure.hasTime) action.value.validPartialFor(exercise) else action.value.validFor(exercise))
            val started = d.copy(activeValue = action.value, activeKind = action.kind, selectedSlot = action.slot)
            if (exercise.measure.hasTime) update(started.copy(cardioStartedAt = now))
            else update(started.copy(strengthStartedAt = now))
        }
        is GymAction.CancelSet -> if (d.slot != action.slot) this else update(d.copy(strengthStartedAt = null, cardioStartedAt = null, activeValue = null, activeKind = null))
        is GymAction.SetPendingTarget -> {
            val block = d.blocks.firstOrNull { it.id == action.slot.blockId } ?: return this
            val rounds = block.plannedRounds ?: return this
            if (!block.contains(action.slot) ||
                d.entries.any { it.slot == action.slot } ||
                (d.isPerforming && d.slot == action.slot)) return this
            require(action.value.validFor(block.exercise(action.slot.exerciseId)))
            val values = (1..rounds).map { round -> block.targetRow(round) }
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
            if (d.slot != action.slot || d.pausedAt != null) return this
            val block = checkNotNull(d.selectedBlock)
            val exercise = block.exercise(action.slot.exerciseId)
            require(action.value.validFor(exercise))
            if (d.completed(block) || !block.contains(action.slot) || action.slot in d.skippedSlots || d.entries.any { it.slot == action.slot }) return this
            val completedRound = block.exerciseIds.all { id ->
                val slot = GymSlot(block.id, action.slot.round, id)
                !block.contains(slot) || slot == action.slot || slot in d.skippedSlots || d.entries.any { it.slot == slot }
            }
            val recorded = d.copy(entries = d.entries + GymEntry(nextId(), action.slot, action.value, now, action.kind, exercise, d.workSeconds(now)),
                cardioStartedAt = null, strengthStartedAt = null, activeValue = null, activeKind = null, selectedSlot = null, roundBoundary = action.slot.round.takeIf { (block.freeFlow || block.exerciseIds.size > 1) && completedRound })
            // Stay at the boundary. Recording a fact never creates a new set or selects another block.
            update(recorded)
        }
        is GymAction.Correct -> {
            val entry = d.entries.firstOrNull { it.id == action.entryId } ?: return this
            require(action.value.validFor(entry.exercise()))
            update(d.copy(entries = d.entries.map { if (it.id == action.entryId) it.copy(value = action.value, kind = action.kind ?: it.kind) else it }))
        }
        is GymAction.RemoveSet -> {
            val entry = d.entries.firstOrNull { it.id == action.entryId } ?: return this
            update(d.removeRecordedFacts(entry.slot.blockId, entry.slot.round, setOf(entry.id), wholeRound = false))
        }
        is GymAction.RemoveRound -> update(d.removeRecordedFacts(action.blockId, action.round, action.confirmedEntryIds, wholeRound = true))
        is GymAction.UndoLast -> {
            val last = d.entries.lastOrNull() ?: return this
            if (last.id != action.entryId || d.isPerforming || d.pausedAt != null) return this
            // Only the latest chronological record can be withdrawn; never reindex a partially
            // completed circuit or silently delete a different set.
            update(d.copy(entries = d.entries.dropLast(1), selectedBlockId = last.slot.blockId, selectedSlot = last.slot, roundBoundary = null))
        }
        is GymAction.StartCardio -> {
            if (d.slot != action.slot || d.pausedAt != null || d.isPerforming) return this
            require(d.selectedBlock?.exercise(action.slot.exerciseId)?.measure?.hasTime == true)
            if (d.selectedBlock?.let { d.completed(it) } == true) return this
            update(d.copy(cardioStartedAt = now, selectedSlot = action.slot))
        }
        GymAction.CancelCardio -> update(d.copy(cardioStartedAt = null, activeValue = null, activeKind = null))
        GymAction.TogglePause, GymAction.ResumeLegacyPause -> if (d.pausedAt == null) {
            if (action == GymAction.TogglePause) update(d.copy(pausedAt = now)) else this
        } else {
            val shift = (now - d.pausedAt).coerceAtLeast(0)
            update(d.copy(pausedAt = null, pausedMillis = d.pausedMillis + shift,
                cardioStartedAt = d.cardioStartedAt?.plus(shift), strengthStartedAt = d.strengthStartedAt?.plus(shift)))
        }
        GymAction.Finish -> if (d.entries.isEmpty() || d.isPerforming) this else copy(draft = null,
            history = listOf(GymSession(d.id, d.startMillis, maxOf(now, d.startMillis), d.elapsedSeconds(now), d.blocks.map { block ->
                if (block.freeFlow) block.copy(plannedRounds = null, roundTargets = emptyList(), roundKinds = emptyList(), roundEnds = emptyMap(), roundStarts = emptyMap(), freeFlow = false) else block
            }, d.entries, d.programName, d.appointmentId, d.programId)) + history)
        GymAction.Discard -> copy(draft = null)
    }
}

/** The store returns a complete authoritative history for removal, so no stale UI entry may
 * be merged back. Other actions can return only changed/new sessions. */
internal fun reconcileTrainingHistory(previous: GymState, next: GymState, action: GymAction): GymState {
    val history = if (action is GymAction.RemoveSession) next.history else
        next.history + previous.history.filter { old -> next.history.none { it.id == old.id } }
    return next.copy(history = history.sortedByDescending { it.startMillis })
}
