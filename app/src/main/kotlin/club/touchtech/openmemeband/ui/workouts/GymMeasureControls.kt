package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.GymDimension
import club.touchtech.openmemeband.training.GymMeasure
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text

@Composable
internal fun gymDimensionLabel(field: GymDimension): String = stringResource(when (field) {
    GymDimension.REPS -> R.string.gym_reps
    GymDimension.WEIGHT -> R.string.gym_measure_weight
    GymDimension.ASSISTANCE -> R.string.gym_measure_counterweight
    GymDimension.TIME -> R.string.gym_measure_time
    GymDimension.DISTANCE -> R.string.gym_measure_distance
})

/** The choice is a set of dimensions, not a long list of combinations. */
@Composable
internal fun GymMeasureSelector(value: GymMeasure?, choose: (GymMeasure?) -> Unit, enabled: Boolean = true, allowEmpty: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    val c = Omb.colors
    Box(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(OmbShapes.inner).background(c.surface)
            .clickable(enabled = enabled, role = Role.DropdownList) { open = true }.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(value?.let { gymMeasureLabel(it) } ?: stringResource(if (allowEmpty) R.string.gym_ownership_all else R.string.gym_measure_choose),
                Modifier.weight(1f), style = Omb.text.rowTitle, color = if (enabled) c.text else c.textSecondary)
            Icon(painterResource(R.drawable.ic_expand_more), null, Modifier.size(20.dp), tint = c.textSecondary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = c.surfaceContainer) {
            GymDimension.entries.forEach { field ->
                val checked = value?.fields?.contains(field) == true
                val next = GymMeasure.toggle(value, field)
                DropdownMenuItem(text = { Text(gymDimensionLabel(field), style = Omb.text.body, color = c.text) },
                    leadingIcon = { Checkbox(checked, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = c.primary)) },
                    enabled = enabled && (next != null || allowEmpty), onClick = { choose(next) })
            }
            if (allowEmpty && value != null) DropdownMenuItem(text = { Text(stringResource(R.string.gym_ownership_all), color = c.text) },
                onClick = { choose(null); open = false })
            DropdownMenuItem(text = { Text(stringResource(R.string.gym_measure_done), style = Omb.text.rowTitle, color = c.primary) },
                onClick = { open = false })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GymValueFields(measure: GymMeasure, reps: String, onReps: (String) -> Unit, mass: String, onMass: (String) -> Unit,
    seconds: String, onSeconds: (String) -> Unit, meters: String, onMeters: (String) -> Unit, enabled: Boolean,
    container: Color = Omb.colors.surfaceContainer, firstFocus: FocusRequester? = null) {
    val fields = listOf(GymDimension.WEIGHT, GymDimension.ASSISTANCE, GymDimension.REPS, GymDimension.TIME, GymDimension.DISTANCE)
        .filter { it in measure.fields }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth < 248.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) 1 else 2
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = columns) {
            fields.forEachIndexed { index, field ->
                val mod = Modifier.weight(1f).fillMaxRowHeight()
                val focus = if (index == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier
                val ime = if (index < fields.lastIndex) ImeAction.Next else ImeAction.Done
                when (field) {
                    GymDimension.WEIGHT, GymDimension.ASSISTANCE -> NumberField(stringResource(if (measure.assisted) R.string.gym_assistance else R.string.gym_mass),
                        mass, onMass, mod, enabled, decimal = true, imeAction = ime, container = container, fieldModifier = focus)
                    GymDimension.REPS -> NumberField(stringResource(R.string.gym_reps), reps, onReps, mod, enabled, imeAction = ime, container = container, fieldModifier = focus)
                    GymDimension.TIME -> NumberField(stringResource(R.string.gym_seconds), seconds, onSeconds, mod, enabled, imeAction = ime, container = container, fieldModifier = focus)
                    GymDimension.DISTANCE -> NumberField(stringResource(R.string.gym_distance_input), meters, onMeters, mod, enabled, imeAction = ime, container = container, fieldModifier = focus)
                }
            }
        }
    }
}
