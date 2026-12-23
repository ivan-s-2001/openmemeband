package club.touchtech.openmemeband.ui.workouts

import club.touchtech.openmemeband.training.TrainingMuscle

/** Mapping from licensed diagrams to our stable broad-group attribution. */
internal fun anatomyFigure(sex: Int?): String = when (sex) {
    1 -> "male"
    2 -> "female"
    else -> "neutral"
}

internal fun anatomyMuscle(group: String): TrainingMuscle? = when (group) {
    "TRAPEZIUS", "RHOMBOIDS" -> TrainingMuscle.UPPER_BACK
    "OBLIQUES", "BACK_LOWER", "CORE" -> TrainingMuscle.CORE
    "SHOULDERS_FRONT", "SHOULDERS_SIDE", "SHOULDERS_REAR" -> TrainingMuscle.SHOULDERS
    else -> TrainingMuscle.entries.firstOrNull { it.name == group }
}
