package club.touchtech.openmemeband.ui.workouts

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Licensed offline pose artwork, only for explicitly matched stable catalogue IDs. */
internal object GymExerciseArtwork {
    internal fun packIndex(id: String): Int? =
        when (id) {
            "elliptical", "rowing", "squat", "leg_extension", "leg_curl", "leg_press" -> 0
            "abduction", "adduction", "lat_pulldown", "close_pulldown", "seated_row", "chest_press" -> 1
            "cable_fly", "pec_deck", "push_up", "lateral_raise", "biceps_curl", "triceps_pushdown" -> 2
            "crunch", "walking", "running", "jump_rope", "stair_climber", "front_squat" -> 3
            "goblet_squat", "hack_squat", "bodyweight_squat", "bulgarian_split_squat", "step_up", "romanian_deadlift" -> 4
            "deadlift", "sumo_deadlift", "hip_thrust", "glute_bridge", "cable_kickback", "standing_calf_raise" -> 5
            "seated_calf_raise", "pull_up", "assisted_pull_up", "chin_up", "barbell_row", "dumbbell_row" -> 6
            "t_bar_row", "straight_arm_pulldown", "face_pull", "hyperextension", "barbell_bench_press", "dumbbell_bench_press" -> 7
            "incline_dumbbell_press", "decline_press", "dumbbell_fly", "dip", "assisted_dip", "incline_push_up" -> 8
            "barbell_overhead_press", "dumbbell_overhead_press", "front_raise", "reverse_fly", "rear_delt_machine", "shrug" -> 9
            "hammer_curl", "preacher_curl", "cable_curl", "overhead_triceps_extension", "skull_crusher", "close_grip_bench_press" -> 10
            "triceps_kickback", "plank", "side_plank", "leg_raise", "hanging_knee_raise", "russian_twist" -> 11
            "cable_crunch", "dead_bug", "bird_dog", "mountain_climber" -> 12
            else -> gymExpansionPackIndex(id)
        }

    fun hasPreview(id: String): Boolean = packIndex(id) != null

    private val cache = object : LruCache<String, ImageBitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    private fun cacheKey(id: String, frame: Int) = "$id/$frame"

    fun cached(id: String, count: Int): List<ImageBitmap>? {
        return (1..count).map { cache.get(cacheKey(id, it)) ?: return null }
    }

    /** Decode one small archive on IO; cache individual frames and do not load non-visible exercises. */
    fun load(assets: AssetManager, id: String, count: Int): List<ImageBitmap> {
        val pack = packIndex(id) ?: return emptyList()
        cached(id, count)?.let { return it }
        val wanted = (1..count).associateBy { "$id/$it.webp" }
        runCatching {
            val name = "gym_art/pack-${pack.toString().padStart(2, '0')}.zip"
            ZipInputStream(assets.open(name)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val frame = wanted[entry.name]
                    if (frame != null && cache.get(cacheKey(id, frame)) == null) {
                        val bytes = zip.readBytes()
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()?.let { image ->
                            cache.put(cacheKey(id, frame), image)
                        }
                    }
                    zip.closeEntry()
                    if (cached(id, count) != null) break
                }
            }
        }
        return cached(id, count).orEmpty()
    }
}

/** Thumbnails are static; only the one explicitly opened technique panel animates. */
@Composable
internal fun GymExercisePreview(exerciseId: String, modifier: Modifier = Modifier, animated: Boolean = false, container: androidx.compose.ui.graphics.Color = Omb.colors.surfaceContainer) {
    key(exerciseId, animated) {
        val context = LocalContext.current
        val assets = context.assets
        val motionEnabled = remember(context) {
            runCatching {
                android.provider.Settings.Global.getFloat(
                    context.contentResolver,
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
                    1f,
                ) != 0f
            }.getOrDefault(true)
        }
        val count = if (animated && motionEnabled) 3 else 1
        val pictures by produceState(GymExerciseArtwork.cached(exerciseId, count).orEmpty(), assets, exerciseId, count) {
            value = withContext(Dispatchers.IO) { GymExerciseArtwork.load(assets, exerciseId, count) }
        }
        var index by remember { mutableIntStateOf(0) }
        LaunchedEffect(pictures, animated) {
            index = 0
            if (animated && motionEnabled && pictures.size == 3) {
                val cycle = listOf(0, 1, 2, 1)
                var step = 0
                while (true) {
                    delay(800)
                    step = (step + 1) % cycle.size
                    index = cycle[step]
                }
            }
        }
        Box(
            modifier.clip(RoundedCornerShape(12.dp)).background(container).padding(5.dp),
            contentAlignment = Alignment.Center,
        ) {
            val picture = pictures.getOrNull(index) ?: pictures.firstOrNull()
            if (picture == null) {
                Icon(painterResource(R.drawable.ic_fitness_center), null, Modifier.fillMaxSize(0.55f), tint = Omb.colors.textSecondary)
            } else {
                Image(
                    picture,
                    contentDescription = if (animated) stringResource(R.string.gym_artwork_pose) else null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                    colorFilter = ColorFilter.tint(Omb.colors.text),
                )
            }
        }
    }
}

@Composable
internal fun GymExerciseArtworkCredit(exerciseId: String) {
    if (!GymExerciseArtwork.hasPreview(exerciseId)) return
    val uri = LocalUriHandler.current
    Column {
        Box(
            Modifier.heightIn(min = 44.dp).clickable {
                uri.openUri("https://github.com/bryllim/workout-guide/blob/aac599224bb9780305239607ef98540b7e0ce389/ATTRIBUTION.md")
            },
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(stringResource(R.string.gym_artwork_credit), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
        Box(
            Modifier.heightIn(min = 44.dp).clickable { uri.openUri("https://creativecommons.org/licenses/by-sa/4.0/") },
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(stringResource(R.string.gym_artwork_license), style = Omb.text.rowSub, color = Omb.colors.primary)
        }
    }
}
