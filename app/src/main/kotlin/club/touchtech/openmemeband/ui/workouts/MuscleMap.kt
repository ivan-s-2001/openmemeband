package club.touchtech.openmemeband.ui.workouts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.training.MuscleSummary
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text

/** Decorative view of exercise-group roles; exact accessible counts follow in the card. */
@Composable
internal fun MuscleMap(summary: MuscleSummary) {
    val c = Omb.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MuscleMapFigure(summary, MuscleMapSide.FRONT, stringResource(R.string.muscle_map_front), Modifier.weight(1f))
        MuscleMapFigure(summary, MuscleMapSide.BACK, stringResource(R.string.muscle_map_back), Modifier.weight(1f))
    }
    Text(stringResource(R.string.muscle_map_note), style = Omb.text.meta, color = c.textSecondary)
}

@Composable
private fun MuscleMapFigure(summary: MuscleSummary, side: MuscleMapSide, label: String, modifier: Modifier) {
    val c = Omb.colors
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.fillMaxWidth().height(158.dp)) {
            val scale = minOf(size.width / 100f, size.height / 200f)
            if (scale <= 0f) return@Canvas
            val offset = Offset((size.width - 100f * scale) / 2f, (size.height - 200f * scale) / 2f)
            fun actual(x: Float, y: Float) = offset + Offset(x * scale, y * scale)
            fun path(points: List<MapPoint>) = Path().apply {
                points.forEachIndexed { index, p ->
                    val pt = actual(p.x, p.y)
                    if (index == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y)
                }
                close()
            }
            val neutral = c.textSecondary.copy(alpha = .14f)
            val outline = c.textSecondary.copy(alpha = .42f)
            val silhouette = path(MuscleMapGeometry.silhouette)
            drawPath(silhouette, neutral)
            drawPath(silhouette, outline, style = Stroke(1.dp.toPx()))
            drawOval(neutral, actual(40f, 4f), Size(20f * scale, 24f * scale))
            drawOval(outline, actual(40f, 4f), Size(20f * scale, 24f * scale), style = Stroke(1.dp.toPx()))
            MuscleMapGeometry.regions(side).forEach { region ->
                val color = when (muscleMapRole(summary, region.muscle)) {
                    MuscleMapRole.PRIMARY -> c.primary
                    MuscleMapRole.SECONDARY -> c.primary.copy(alpha = .38f)
                    MuscleMapRole.NONE -> c.textSecondary.copy(alpha = .12f)
                }
                val shape = path(region.points)
                drawPath(shape, color)
                drawPath(shape, c.surfaceContainer, style = Stroke(.65.dp.toPx()))
            }
        }
        Text(label, style = Omb.text.meta, color = c.textSecondary)
    }
}
