package club.touchtech.openmemeband.reminders

import club.touchtech.openmemeband.training.GymExercise
import club.touchtech.openmemeband.training.GymMuscle
import club.touchtech.openmemeband.training.GymSession
import club.touchtech.openmemeband.training.GymSource

/** Only actual performed sets, not plan entries. Current exercise definitions win over immutable
 * historical snapshots so reviewing or archiving a definition immediately suppresses reminders. */
internal fun needsTrainingReview(
    session: GymSession,
    catalogue: Map<String, GymExercise>,
    fromMillis: Long,
    toMillis: Long,
): Boolean = session.endMillis in fromMillis until toMillis &&
    session.entries.any { entry ->
        catalogue[entry.slot.exerciseId]?.let {
            it.source == GymSource.USER && it.muscle == GymMuscle.UNKNOWN && !it.reviewed && !it.archived
        } == true
    }
