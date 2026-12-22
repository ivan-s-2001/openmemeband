package club.touchtech.openmemeband.training

import club.touchtech.openmemeband.training.TrainingMuscle.ABDUCTORS
import club.touchtech.openmemeband.training.TrainingMuscle.ADDUCTORS
import club.touchtech.openmemeband.training.TrainingMuscle.BICEPS
import club.touchtech.openmemeband.training.TrainingMuscle.CHEST
import club.touchtech.openmemeband.training.TrainingMuscle.CORE
import club.touchtech.openmemeband.training.TrainingMuscle.GLUTES
import club.touchtech.openmemeband.training.TrainingMuscle.HAMSTRINGS
import club.touchtech.openmemeband.training.TrainingMuscle.LATS
import club.touchtech.openmemeband.training.TrainingMuscle.QUADS
import club.touchtech.openmemeband.training.TrainingMuscle.SHOULDERS
import club.touchtech.openmemeband.training.TrainingMuscle.TRICEPS
import club.touchtech.openmemeband.training.TrainingMuscle.UPPER_BACK

/** Exercise-category attribution only, not a measure of muscle activation. */
internal enum class TrainingMuscle {
    QUADS, HAMSTRINGS, GLUTES, ABDUCTORS, ADDUCTORS,
    LATS, UPPER_BACK, CHEST, SHOULDERS, BICEPS, TRICEPS, CORE,
}

internal data class MuscleAttribution(val primary: Set<TrainingMuscle>, val secondary: Set<TrainingMuscle> = emptySet())

/** Independently authored mapping for the app's fixed exercise IDs; never infer from a custom name. */
internal fun exerciseMuscles(id: String): MuscleAttribution? {
    fun groups(primary: Set<TrainingMuscle>, vararg secondary: TrainingMuscle) =
        MuscleAttribution(primary, secondary.toSet() - primary)
    return when (id) {
        "squat", "assisted_squat", "leg_press" -> groups(setOf(QUADS, GLUTES), HAMSTRINGS)
        "leg_extension" -> groups(setOf(QUADS))
        "leg_curl" -> groups(setOf(HAMSTRINGS))
        "abduction" -> groups(setOf(ABDUCTORS))
        "adduction" -> groups(setOf(ADDUCTORS))
        "lat_pulldown", "close_pulldown" -> groups(setOf(LATS), UPPER_BACK, BICEPS)
        "seated_row", "prone_row" -> groups(setOf(UPPER_BACK, LATS), BICEPS, SHOULDERS)
        "pullover" -> groups(setOf(LATS), CHEST)
        "chest_press", "incline_press", "push_up" -> groups(setOf(CHEST), TRICEPS, SHOULDERS)
        "cable_fly", "pec_deck" -> groups(setOf(CHEST), SHOULDERS)
        "shoulder_press" -> groups(setOf(SHOULDERS), TRICEPS)
        "lateral_raise" -> groups(setOf(SHOULDERS))
        "y_to_w" -> groups(setOf(SHOULDERS, UPPER_BACK))
        "biceps_curl" -> groups(setOf(BICEPS))
        "triceps_pushdown" -> groups(setOf(TRICEPS))
        "crunch" -> groups(setOf(CORE))
        else -> null
    }
}

internal data class MuscleSetCount(val muscle: TrainingMuscle, val primary: Int, val secondary: Int)
internal data class MuscleSummary(val totalStrengthSets: Int, val unknownSets: Int, val groups: List<MuscleSetCount>)

/** Count completed, valid strength entries only, once per entry; a set may hit several groups. */
internal fun muscleSummary(entries: List<GymEntry>): MuscleSummary {
    val strength = entries.distinctBy { it.id }.filter { it.value.reps != null && it.value.seconds == null }
    val attributed = strength.map { exerciseMuscles(it.slot.exerciseId) }
    val counts = TrainingMuscle.entries.map { muscle ->
        MuscleSetCount(muscle, attributed.count { it?.primary?.contains(muscle) == true },
            attributed.count { it?.secondary?.contains(muscle) == true })
    }.filter { it.primary + it.secondary > 0 }.sortedWith(compareByDescending<MuscleSetCount> { it.primary + it.secondary }
        .thenByDescending { it.primary }.thenBy { it.muscle.ordinal })
    return MuscleSummary(strength.size, attributed.count { it == null }, counts)
}
