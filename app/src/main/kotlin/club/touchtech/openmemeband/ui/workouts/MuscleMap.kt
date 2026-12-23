package club.touchtech.openmemeband.ui.workouts

import android.graphics.Region
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.features
import club.touchtech.openmemeband.training.MuscleSummary
import club.touchtech.openmemeband.training.TrainingMuscle
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

private data class AnatomyRegion(val muscle: TrainingMuscle?, val path: Path)
private data class AnatomyDiagram(val regions: List<AnatomyRegion>, val left: Float, val top: Float, val width: Float, val height: Float)

/** Cached only on demand; the diagrams are licensed vector geometry, not medical measurements. */
private object AnatomyCache {
    private val cache = mutableMapOf<String, AnatomyDiagram>()

    @Synchronized fun load(context: android.content.Context, name: String): AnatomyDiagram {
        return cache.getOrPut(name) {
            val data = JSONArray(context.assets.open("muscle_anatomy/$name.json").bufferedReader().use { it.readText() })
            val regions = (0 until data.length()).map { i ->
                val entry = data.getJSONObject(i)
                AnatomyRegion(anatomyMuscle(entry.getString("group")), PathParser().parsePathString(entry.getString("d")).toPath())
            }
            if (name.startsWith("neutral")) AnatomyDiagram(regions, -20f, -20f, 1040f, 2240f)
            else AnatomyDiagram(regions, 180f, 20f, 660f, 1520f)
        }
    }
}

@Composable
internal fun MuscleMap(summary: MuscleSummary, selected: TrainingMuscle? = null, select: ((TrainingMuscle) -> Unit)? = null) {
    val settings by LocalContext.current.features.state.collectAsStateWithLifecycle()
    val figure = anatomyFigure(settings.profile?.sex)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MuscleMapFigure(summary, "$figure-front", stringResource(R.string.muscle_map_front), Modifier.weight(1f), selected, select)
        MuscleMapFigure(summary, "$figure-back", stringResource(R.string.muscle_map_back), Modifier.weight(1f), selected, select)
    }
    Text(stringResource(R.string.muscle_map_note), style = Omb.text.meta, color = Omb.colors.textSecondary)
    if (select != null) Text(stringResource(R.string.muscle_map_tap), style = Omb.text.meta, color = Omb.colors.textSecondary)
}

@Composable
private fun MuscleMapFigure(summary: MuscleSummary, name: String, label: String, modifier: Modifier,
    selected: TrainingMuscle?, select: ((TrainingMuscle) -> Unit)?) {
    val c = Omb.colors
    val context = LocalContext.current.applicationContext
    val diagram by produceState<AnatomyDiagram?>(null, name) {
        value = withContext(Dispatchers.IO) { runCatching { AnatomyCache.load(context, name) }.getOrNull() }
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(Modifier.fillMaxWidth().height(246.dp).then(if (select != null) Modifier.pointerInput(diagram, summary, select) {
            detectTapGestures { point ->
                val art = diagram ?: return@detectTapGestures
                val scale = minOf(size.width / art.width, size.height / art.height)
                val x0 = (size.width - art.width * scale) / 2f - art.left * scale
                val y0 = (size.height - art.height * scale) / 2f - art.top * scale
                val x = ((point.x - x0) / scale).toInt()
                val y = ((point.y - y0) / scale).toInt()
                val clip = Region(-20, -20, 2300, 2300)
                art.regions.asReversed().firstOrNull { region ->
                    region.muscle != null &&
                        summary.groups.any { it.muscle == region.muscle } &&
                        Region().apply { setPath(region.path.asAndroidPath(), clip) }.contains(x, y)
                }?.muscle?.let(select)
            }
        } else Modifier)) {
            val art = diagram ?: return@Canvas
            val scale = minOf(size.width / art.width, size.height / art.height)
            val x0 = (size.width - art.width * scale) / 2f - art.left * scale
            val y0 = (size.height - art.height * scale) / 2f - art.top * scale
            val peak = summary.groups.maxOfOrNull { it.primary + it.secondary } ?: 1
            withTransform({ translate(x0, y0); scale(scale, scale, Offset.Zero) }) {
                art.regions.forEach { region ->
                    val group = summary.groups.firstOrNull { it.muscle == region.muscle }
                    val alpha = when {
                        group == null -> if (region.muscle == null) .16f else .24f
                        selected != null && region.muscle != selected -> .26f
                        group.primary > 0 -> (.55f + .45f * group.primary / peak).coerceIn(.55f, 1f)
                        else -> (.25f + .20f * group.secondary / peak).coerceIn(.25f, .45f)
                    }
                    drawPath(region.path, if (group == null) c.textSecondary.copy(alpha = alpha) else c.primary.copy(alpha = alpha))
                    drawPath(region.path, c.surfaceContainer, style = Stroke(.55.dp.toPx() / scale))
                }
            }
        }
        Text(label, style = Omb.text.meta, color = c.textSecondary)
    }
}
