package club.touchtech.openmemeband.ui.workouts

import club.touchtech.openmemeband.training.MuscleSummary
import club.touchtech.openmemeband.training.TrainingMuscle

/** Broad schematic regions, not anatomy, physiology or measured activation. */
internal enum class MuscleMapSide { FRONT, BACK }
internal enum class MuscleMapRole { NONE, SECONDARY, PRIMARY }
internal data class MapPoint(val x: Float, val y: Float)
internal data class MuscleRegion(val muscle: TrainingMuscle, val points: List<MapPoint>)

internal fun muscleMapRole(summary: MuscleSummary, muscle: TrainingMuscle): MuscleMapRole {
    val count = summary.groups.firstOrNull { it.muscle == muscle }
    return when {
        count == null -> MuscleMapRole.NONE
        count.primary > 0 -> MuscleMapRole.PRIMARY
        count.secondary > 0 -> MuscleMapRole.SECONDARY
        else -> MuscleMapRole.NONE
    }
}

private fun points(vararg xy: Int): List<MapPoint> =
    xy.toList().chunked(2).map { MapPoint(it[0].toFloat(), it[1].toFloat()) }

/** Normalized 100 × 200 plan. All symmetrical regions are mirrored about x=50. */
internal object MuscleMapGeometry {
    val silhouette = points(
        44, 30, 44, 24, 56, 24, 56, 30, 72, 36, 80, 46, 85, 72, 92, 99, 90, 110, 82, 109,
        78, 99, 70, 77, 67, 65, 66, 84, 72, 106, 72, 126, 67, 151, 65, 184, 69, 194,
        58, 194, 54, 185, 51, 151, 50, 127, 49, 151, 46, 185, 42, 194, 31, 194, 35, 184,
        33, 151, 28, 126, 28, 106, 34, 84, 33, 65, 30, 77, 22, 99, 18, 109, 10, 110,
        8, 99, 15, 72, 20, 46, 28, 36,
    )

    private fun region(muscle: TrainingMuscle, vararg xy: Int) = MuscleRegion(muscle, points(*xy))

    private fun pair(muscle: TrainingMuscle, vararg xy: Int): List<MuscleRegion> {
        val one = region(muscle, *xy)
        return listOf(one, one.copy(points = one.points.map { MapPoint(100f - it.x, it.y) }))
    }

    private val shared = pair(TrainingMuscle.SHOULDERS, 29, 38, 37, 37, 38, 45, 28, 58, 21, 51) +
        pair(TrainingMuscle.ABDUCTORS, 32, 99, 37, 103, 38, 116, 31, 124, 30, 108) +
        pair(TrainingMuscle.FOREARMS, 16, 79, 24, 80, 19, 96, 13, 96)

    private val front = shared +
        pair(TrainingMuscle.CHEST, 39, 39, 48, 41, 48, 59, 39, 67, 32, 58, 39, 47) +
        pair(TrainingMuscle.BICEPS, 24, 56, 29, 60, 25, 77, 19, 77, 20, 64) +
        pair(TrainingMuscle.CORE, 40, 67, 48, 62, 48, 99, 40, 98, 36, 83) +
        pair(TrainingMuscle.QUADS, 33, 128, 40, 118, 45, 123, 43, 149, 37, 157) +
        pair(TrainingMuscle.ADDUCTORS, 43, 104, 49, 109, 48, 126, 45, 139, 43, 119)

    private val back = shared +
        pair(TrainingMuscle.UPPER_BACK, 44, 32, 48, 35, 48, 62, 39, 62, 36, 49) +
        pair(TrainingMuscle.LATS, 39, 64, 48, 65, 48, 88, 39, 84, 35, 75) +
        pair(TrainingMuscle.TRICEPS, 24, 56, 29, 60, 25, 77, 19, 77, 20, 64) +
        pair(TrainingMuscle.GLUTES, 39, 94, 48, 93, 49, 110, 43, 118, 39, 114, 37, 104) +
        pair(TrainingMuscle.HAMSTRINGS, 33, 127, 41, 120, 45, 125, 43, 149, 37, 157) +
        pair(TrainingMuscle.CALVES, 36, 159, 44, 160, 43, 174, 39, 183, 36, 172)

    fun regions(side: MuscleMapSide): List<MuscleRegion> = when (side) {
        MuscleMapSide.FRONT -> front
        MuscleMapSide.BACK -> back
    }
}
