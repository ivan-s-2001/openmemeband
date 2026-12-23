package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.GymExercise
import club.touchtech.openmemeband.ui.components.IconTile
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.theme.Omb

@Composable
internal fun TrainingExerciseRow(exercise: GymExercise, label: String, onClick: () -> Unit,
    selected: Boolean? = null, enabled: Boolean = true) {
    val c = Omb.colors
    ListRow(label, muscleSubtitle(exercise) + " · " + gymMeasureLabel(exercise.measure),
        enabled = enabled, onClick = onClick, leading = {
            val artId = exercise.originId ?: exercise.id
            if (GymExerciseArtwork.hasPreview(artId)) GymExercisePreview(artId, Modifier.size(40.dp), container = c.surface)
            else IconTile(R.drawable.ic_fitness_center)
        }, trailing = {
            Icon(
                painterResource(when (selected) {
                    true -> R.drawable.ic_check_circle
                    false -> R.drawable.ic_add
                    null -> R.drawable.ic_chevron_right
                }), null, tint = if (selected == true) c.primary else c.textSecondary,
            )
        })
}
