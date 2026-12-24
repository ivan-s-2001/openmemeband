package club.touchtech.openmemeband.training

import club.touchtech.openmemeband.training.TrainingMuscle.ABDUCTORS
import club.touchtech.openmemeband.training.TrainingMuscle.ADDUCTORS
import club.touchtech.openmemeband.training.TrainingMuscle.BICEPS
import club.touchtech.openmemeband.training.TrainingMuscle.CALVES
import club.touchtech.openmemeband.training.TrainingMuscle.CHEST
import club.touchtech.openmemeband.training.TrainingMuscle.CORE
import club.touchtech.openmemeband.training.TrainingMuscle.FOREARMS
import club.touchtech.openmemeband.training.TrainingMuscle.GLUTES
import club.touchtech.openmemeband.training.TrainingMuscle.HAMSTRINGS
import club.touchtech.openmemeband.training.TrainingMuscle.LATS
import club.touchtech.openmemeband.training.TrainingMuscle.QUADS
import club.touchtech.openmemeband.training.TrainingMuscle.SHOULDERS
import club.touchtech.openmemeband.training.TrainingMuscle.TRICEPS
import club.touchtech.openmemeband.training.TrainingMuscle.UPPER_BACK

/** Exercise-category attribution only, not a measure of muscle activation. */
enum class TrainingMuscle {
    QUADS, HAMSTRINGS, GLUTES, ABDUCTORS, ADDUCTORS,
    LATS, UPPER_BACK, CHEST, SHOULDERS, BICEPS, TRICEPS, CORE, CALVES, FOREARMS,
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
        "front_squat" -> groups(setOf(QUADS, GLUTES), CORE)
        "goblet_squat" -> groups(setOf(QUADS, GLUTES), CORE)
        "hack_squat" -> groups(setOf(QUADS), GLUTES)
        "bodyweight_squat" -> groups(setOf(QUADS, GLUTES), HAMSTRINGS)
        "lunge" -> groups(setOf(QUADS, GLUTES), HAMSTRINGS)
        "bulgarian_split_squat" -> groups(setOf(QUADS, GLUTES), HAMSTRINGS)
        "step_up" -> groups(setOf(QUADS, GLUTES), HAMSTRINGS)
        "romanian_deadlift" -> groups(setOf(HAMSTRINGS, GLUTES), UPPER_BACK, CORE)
        "deadlift" -> groups(setOf(GLUTES, HAMSTRINGS), UPPER_BACK, CORE, QUADS)
        "sumo_deadlift" -> groups(setOf(GLUTES, QUADS, ADDUCTORS), HAMSTRINGS, UPPER_BACK)
        "hip_thrust" -> groups(setOf(GLUTES), HAMSTRINGS)
        "glute_bridge" -> groups(setOf(GLUTES), HAMSTRINGS)
        "cable_kickback" -> groups(setOf(GLUTES), HAMSTRINGS)
        "standing_calf_raise" -> groups(setOf(CALVES))
        "seated_calf_raise" -> groups(setOf(CALVES))
        "pull_up" -> groups(setOf(LATS, UPPER_BACK), BICEPS)
        "assisted_pull_up" -> groups(setOf(LATS, UPPER_BACK), BICEPS)
        "chin_up" -> groups(setOf(LATS, BICEPS), UPPER_BACK)
        "barbell_row" -> groups(setOf(UPPER_BACK, LATS), BICEPS, SHOULDERS)
        "dumbbell_row" -> groups(setOf(LATS, UPPER_BACK), BICEPS)
        "t_bar_row" -> groups(setOf(UPPER_BACK, LATS), BICEPS)
        "straight_arm_pulldown" -> groups(setOf(LATS), SHOULDERS)
        "face_pull" -> groups(setOf(SHOULDERS, UPPER_BACK))
        "hyperextension" -> groups(setOf(GLUTES, HAMSTRINGS), CORE)
        "barbell_bench_press" -> groups(setOf(CHEST), TRICEPS, SHOULDERS)
        "dumbbell_bench_press" -> groups(setOf(CHEST), TRICEPS, SHOULDERS)
        "incline_dumbbell_press" -> groups(setOf(CHEST, SHOULDERS), TRICEPS)
        "decline_press" -> groups(setOf(CHEST), TRICEPS, SHOULDERS)
        "dumbbell_fly" -> groups(setOf(CHEST), SHOULDERS)
        "dip" -> groups(setOf(CHEST, TRICEPS), SHOULDERS)
        "assisted_dip" -> groups(setOf(CHEST, TRICEPS), SHOULDERS)
        "incline_push_up" -> groups(setOf(CHEST), TRICEPS, SHOULDERS)
        "barbell_overhead_press" -> groups(setOf(SHOULDERS), TRICEPS, CORE)
        "dumbbell_overhead_press" -> groups(setOf(SHOULDERS), TRICEPS)
        "front_raise" -> groups(setOf(SHOULDERS))
        "reverse_fly" -> groups(setOf(SHOULDERS, UPPER_BACK))
        "rear_delt_machine" -> groups(setOf(SHOULDERS, UPPER_BACK))
        "shrug" -> groups(setOf(UPPER_BACK))
        "barbell_curl" -> groups(setOf(BICEPS))
        "hammer_curl" -> groups(setOf(BICEPS), FOREARMS)
        "preacher_curl" -> groups(setOf(BICEPS))
        "cable_curl" -> groups(setOf(BICEPS))
        "overhead_triceps_extension" -> groups(setOf(TRICEPS))
        "skull_crusher" -> groups(setOf(TRICEPS))
        "close_grip_bench_press" -> groups(setOf(TRICEPS, CHEST), SHOULDERS)
        "triceps_kickback" -> groups(setOf(TRICEPS))
        "wrist_curl" -> groups(setOf(FOREARMS))
        "reverse_wrist_curl" -> groups(setOf(FOREARMS))
        "plank" -> groups(setOf(CORE))
        "side_plank" -> groups(setOf(CORE))
        "leg_raise" -> groups(setOf(CORE))
        "hanging_knee_raise" -> groups(setOf(CORE))
        "russian_twist" -> groups(setOf(CORE))
        "cable_crunch" -> groups(setOf(CORE))
        "dead_bug" -> groups(setOf(CORE))
        "bird_dog" -> groups(setOf(CORE, GLUTES))
        "mountain_climber" -> groups(setOf(CORE), SHOULDERS)
        else -> null
    }
}

internal data class MuscleSetCount(val muscle: TrainingMuscle, val primary: Int, val secondary: Int)
internal data class MuscleSummary(val totalStrengthSets: Int, val unknownSets: Int, val groups: List<MuscleSetCount>)

/** Count completed, valid strength entries only, once per entry; a set may hit several groups. */
internal fun muscleSummary(entries: List<GymEntry>): MuscleSummary {
    val strength = entries.distinctBy { it.id }.filter {
        val exercise = it.exercise()
        it.kind != GymSetKind.WARMUP &&
            exercise.category != GymCategory.CARDIO &&
            exercise.category != GymCategory.MOBILITY &&
            (it.value.reps != null || ((it.value.seconds != null || it.value.distanceMeters != null || it.value.grams != null) && attribution(exercise) != null))
    }
    val attributed = strength.map { attribution(it.exercise()) }
    val counts = TrainingMuscle.entries.map { muscle ->
        MuscleSetCount(muscle, attributed.count { it?.primary?.contains(muscle) == true },
            attributed.count { it?.secondary?.contains(muscle) == true })
    }.filter { it.primary + it.secondary > 0 }.sortedWith(compareByDescending<MuscleSetCount> { it.primary + it.secondary }
        .thenByDescending { it.primary }.thenBy { it.muscle.ordinal })
    return MuscleSummary(strength.size, attributed.count { it == null }, counts)
}

/** Historical definition snapshot, never current mutable metadata. */
internal fun attribution(exercise: GymExercise): MuscleAttribution? =
    if (exercise.primaryMuscles.isNotEmpty() || exercise.secondaryMuscles.isNotEmpty()) MuscleAttribution(exercise.primaryMuscles, exercise.secondaryMuscles)
    else if (exercise.customName == null) exerciseMuscles(exercise.id) else null

internal data class MuscleHistoryPoint(val date: java.time.LocalDate, val primary: Int, val secondary: Int)

/** A day is shown only when actual attributed sets exist; no fabricated zero-valued measurements. */
internal fun muscleHistory(sessions: List<GymSession>, muscle: TrainingMuscle, zone: java.time.ZoneId): List<MuscleHistoryPoint> =
    sessions.distinctBy { it.id }.groupBy { java.time.Instant.ofEpochMilli(it.startMillis).atZone(zone).toLocalDate() }
        .mapNotNull { (date, day) ->
            val count = muscleSummary(day.flatMap { it.entries }).groups.firstOrNull { it.muscle == muscle } ?: return@mapNotNull null
            MuscleHistoryPoint(date, count.primary, count.secondary)
        }.sortedBy { it.date }
