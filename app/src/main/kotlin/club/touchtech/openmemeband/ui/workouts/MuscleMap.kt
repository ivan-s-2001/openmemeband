package club.touchtech.openmemeband.ui.workouts

import android.graphics.Region
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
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
import club.touchtech.openmemeband.training.GymExercise
import club.touchtech.openmemeband.training.MuscleSetCount
import club.touchtech.openmemeband.training.MuscleSummary
import club.touchtech.openmemeband.training.TrainingMuscle
import club.touchtech.openmemeband.training.attribution
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.ombSurface
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.DetailCard
import club.touchtech.openmemeband.ui.today.LegendItem
import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

private data class AnatomyRegion(val muscle: TrainingMuscle?, val path: Path, val hit: Region)
private data class AnatomyDiagram(val regions: List<AnatomyRegion>, val bounds: AnatomyBounds)

/** Use licensed original paths, united by the app's documented broad muscle categories.
 * No interior strokes between same-colored subregions; no assumed anatomical proportions.
 */
private object AnatomyCache {
    private val cache = mutableMapOf<String, AnatomyDiagram>()

    @Synchronized fun load(context: android.content.Context, name: String): AnatomyDiagram = cache.getOrPut(name) {
        val data = JSONArray(context.assets.open("muscle_anatomy/$name.json").bufferedReader().use { it.readText() })
        val raw = (0 until data.length()).map { i ->
            val entry = data.getJSONObject(i)
            anatomyMuscle(entry.getString("group")) to PathParser().parsePathString(entry.getString("d")).toPath()
        }
        val bounds = raw.map { it.second.getBounds() }.let { boxes ->
            AnatomyBounds(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom }).padded()
        }
        val clip = Region(floor(bounds.left).toInt(), floor(bounds.top).toInt(), ceil(bounds.right).toInt(), ceil(bounds.bottom).toInt())
        // A body silhouette belongs below the classified paths even if source asset order differs.
        // Fall back to the original paths if a native path boolean operation fails.
        val regions = raw.groupBy({ it.first }, { it.second }).entries.sortedBy { it.key != null }.flatMap { (muscle, paths) ->
            val united = runCatching { paths.reduce { a, b -> Path.combine(PathOperation.Union, a, b) } }.getOrNull()
            (united?.let(::listOf) ?: paths).map { path ->
                AnatomyRegion(muscle, path, Region().apply { setPath(path.asAndroidPath(), clip) })
            }
        }
        AnatomyDiagram(regions, bounds)
    }
}

@Composable
internal fun musclePrimaryColor(): Color = Omb.colors.primary

@Composable
internal fun muscleSecondaryColor(): Color = Omb.colors.onMintContainer.copy(alpha = if (Omb.colors.isDark) .86f else .70f)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MuscleMap(summary: MuscleSummary, selected: TrainingMuscle? = null, select: ((TrainingMuscle) -> Unit)? = null) {
    val settings by LocalContext.current.features.state.collectAsStateWithLifecycle()
    val figure = anatomyFigure(settings.profile?.sex)
    val c = Omb.colors
    val primary = musclePrimaryColor()
    val secondary = muscleSecondaryColor()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MuscleMapFigure(summary, "$figure-front", stringResource(R.string.muscle_map_front), Modifier.weight(1f), selected, select, primary, secondary)
        MuscleMapFigure(summary, "$figure-back", stringResource(R.string.muscle_map_back), Modifier.weight(1f), selected, select, primary, secondary)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LegendItem(primary, stringResource(R.string.gym_primary_muscles))
        LegendItem(secondary, stringResource(R.string.gym_secondary_muscles))
    }
    if (select != null) Text(stringResource(R.string.muscle_map_tap), style = Omb.text.meta, color = c.textSecondary)
}

/** Reusable exercise detail hook: use known exercise attribution, not fictional set counts. */
@Composable
internal fun ExerciseMuscleMap(exercise: GymExercise) {
    val muscles = attribution(exercise) ?: return
    if (muscles.primary.isEmpty() && muscles.secondary.isEmpty()) return
    val groups = (muscles.primary + muscles.secondary).map {
        MuscleSetCount(it, if (it in muscles.primary) 1 else 0, if (it in muscles.secondary && it !in muscles.primary) 1 else 0)
    }
    DetailCard {
        MuscleMap(MuscleSummary(0, 0, groups))
    }
}

@Composable
private fun MuscleMapFigure(summary: MuscleSummary, name: String, label: String, modifier: Modifier,
    selected: TrainingMuscle?, select: ((TrainingMuscle) -> Unit)?, primary: Color, secondary: Color) {
    val c = Omb.colors
    val context = LocalContext.current.applicationContext
    val loaded by produceState<Result<AnatomyDiagram>?>(null, name) {
        value = withContext(Dispatchers.IO) { runCatching { AnatomyCache.load(context, name) } }
    }
    val diagram = loaded?.getOrNull()
    val roles = summary.groups.associateBy { it.muscle }
    Column(modifier.ombSurface(c.surface, OmbShapes.inner).padding(horizontal = 3.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (loaded?.isFailure == true) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(238.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.muscle_map_unavailable), style = Omb.text.meta, color = c.textSecondary,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        } else Canvas(Modifier.fillMaxWidth().height(238.dp).then(if (select != null) Modifier.pointerInput(diagram, roles, select) {
            detectTapGestures { point ->
                val art = diagram ?: return@detectTapGestures
                val fit = art.bounds.fit(size.width.toFloat(), size.height.toFloat()) ?: return@detectTapGestures
                val x = fit.originalX(point.x).toInt()
                val y = fit.originalY(point.y).toInt()
                art.regions.asReversed().firstOrNull { it.muscle != null && it.muscle in roles && it.hit.contains(x, y) }?.muscle?.let(select)
            }
        } else Modifier)) {
            val art = diagram ?: return@Canvas
            val fit = art.bounds.fit(size.width, size.height) ?: return@Canvas
            withTransform({ translate(fit.x, fit.y); scale(fit.scale, fit.scale, Offset.Zero) }) {
                art.regions.forEach { region ->
                    val group = region.muscle?.let(roles::get)
                    val role = when {
                        group == null -> c.textSecondary.copy(alpha = if (region.muscle == null) .18f else .26f)
                        group.primary > 0 -> primary
                        else -> secondary
                    }
                    val color = if (group != null && selected != null && region.muscle != selected) role.copy(alpha = .31f) else role
                    drawPath(region.path, color)
                    if (region.muscle != null) drawPath(region.path, c.surface, style = Stroke(.70.dp.toPx() / fit.scale))
                    if (selected != null && region.muscle == selected) {
                        drawPath(region.path, c.text, style = Stroke(1.1.dp.toPx() / fit.scale))
                    }
                }
            }
        }
        Text(label, style = Omb.text.meta, color = c.textSecondary)
    }
}
