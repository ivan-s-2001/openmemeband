package club.touchtech.openmemeband.ui.workouts

import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.Segmented
import club.touchtech.openmemeband.ui.components.ombSurface
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.DetailCard
import kotlinx.coroutines.delay

internal data class GymTechniqueVideo(val wgerId: Int, val file: String, val seconds: Int, val author: String) {
    val url: String get() = "https://wger.de/media/exercise-video/$wgerId/$file"
}

internal object GymTechniqueVideos {
    private val entries = mapOf(
        "adduction" to GymTechniqueVideo(12, "a79a9c84-d84f-4152-a8f1-8c524343f0c3.mp4", 21, "Goulart"),
        "barbell_bench_press" to GymTechniqueVideo(73, "636fc5a2-b156-4de7-9c1a-6f9ff8a74ccb.MP4", 9, "Goulart"),
        "dumbbell_bench_press" to GymTechniqueVideo(75, "9b11376f-ba10-4e74-b43d-fd22a077e960.mp4", 14, "Goulart"),
        "dumbbell_row" to GymTechniqueVideo(81, "e77555c7-8165-44c9-904d-2007471d8232.mp4", 23, "Goulart"),
        "reverse_fly" to GymTechniqueVideo(82, "9f73d70f-3a98-4217-8721-1497b033e224.mp4", 6, "Goulart"),
        "barbell_row" to GymTechniqueVideo(83, "3719fa1a-33f3-44f8-a521-44f26731f7cf.mp4", 15, "Goulart"),
        "barbell_curl" to GymTechniqueVideo(91, "116bd377-03f1-4cbb-b766-0e7b71fedc77.mp4", 11, "Goulart"),
        "biceps_curl" to GymTechniqueVideo(92, "4b2bd6aa-6104-48c1-a7db-4a333dc2aff0.mp4", 11, "Goulart"),
        "cable_curl" to GymTechniqueVideo(95, "8294680f-3e56-4947-af14-9d66645dd8e2.MP4", 11, "Goulart"),
        "pullover" to GymTechniqueVideo(161, "3d9b72f6-22da-49f1-93eb-3d09ba7070e4.mp4", 13, "Goulart"),
        "deadlift" to GymTechniqueVideo(184, "264851ae-0fa3-4ff8-9f55-4208c7fe1f2d.mp4", 20, "Goulart"),
        "dip" to GymTechniqueVideo(194, "7bd969ea-a602-420b-ab92-607388f2f91b.mp4", 10, "Goulart"),
        "lunge" to GymTechniqueVideo(205, "93b5f6bd-bddc-4a47-9a7c-f1be45c52b1c.mp4", 18, "Goulart"),
        "face_pull" to GymTechniqueVideo(222, "8cce1853-e034-4953-8c41-0ba52b4442e7.mp4", 9, "Goulart"),
        "dumbbell_fly" to GymTechniqueVideo(238, "8b5935a2-0cfb-4579-9e8f-40b6218d1d25.MP4", 46, "Goulart"),
        "skull_crusher" to GymTechniqueVideo(246, "0f5dd0d2-6c1e-4482-bdd5-6d4532e2e64d.mp4", 11, "Goulart"),
        "front_squat" to GymTechniqueVideo(257, "2a94a916-5508-41d7-8a6f-d98baf3f085e.mp4", 8, "Goulart"),
        "hammer_curl" to GymTechniqueVideo(272, "90caa959-13da-4620-94cb-d99212158bb8.mp4", 10, "Goulart"),
        "hip_thrust" to GymTechniqueVideo(294, "c6cf78b8-25b8-4afe-854b-6d29af10fcc9.mp4", 26, "Goulart"),
        "lateral_raise" to GymTechniqueVideo(348, "db747ec0-6f38-4735-a0e4-5e5048a7536c.mp4", 18, "Goulart"),
        "lat_pulldown" to GymTechniqueVideo(355, "f4e760e3-bc34-4aa1-a1b4-650a07338377.mp4", 19, "Goulart"),
        "leg_curl" to GymTechniqueVideo(365, "61c8c988-2a61-4254-b992-52f68b822eff.mp4", 15, "Goulart"),
        "leg_press" to GymTechniqueVideo(371, "ead7ed04-41e9-46f2-86c4-72694229ba72.mp4", 18, "Goulart"),
        "preacher_curl" to GymTechniqueVideo(465, "be212721-5167-4a2f-9a16-70d8a8c5aec7.mp4", 16, "Goulart"),
        "pull_up" to GymTechniqueVideo(475, "11ab2a25-ca6b-481f-9161-1043c17e2534.mp4", 19, "Goulart"),
        "romanian_deadlift" to GymTechniqueVideo(507, "b683ff23-5eb7-4631-bd82-12ca7cd61165.mp4", 13, "Goulart"),
        "incline_dumbbell_press" to GymTechniqueVideo(537, "e8987644-a057-43e4-a404-b9794dfe23ad.mp4", 27, "Goulart"),
        "dumbbell_overhead_press" to GymTechniqueVideo(567, "f8d771f9-492f-4743-a45d-747a3ef735ae.mp4", 6, "Goulart"),
        "shrug" to GymTechniqueVideo(572, "06aa0297-4619-45d5-bc25-90cce4979d1a.mp4", 9, "Goulart"),
        "seated_calf_raise" to GymTechniqueVideo(590, "aced4d22-1d08-49a0-90e8-09b2c07b7f00.mp4", 21, "Goulart"),
        "squat" to GymTechniqueVideo(615, "341081aa-218d-4011-8e71-fe3ffde3a20e.mp4", 22, "Goulart"),
        "standing_calf_raise" to GymTechniqueVideo(622, "53776e4d-a2f3-4042-b3c1-b0f2be2d99af.mp4", 17, "Goulart"),
        "sumo_deadlift" to GymTechniqueVideo(630, "f5e3c55a-d660-446d-90ae-692b07cfaec0.mp4", 28, "Goulart"),
        "triceps_kickback" to GymTechniqueVideo(655, "ccc244f4-5963-40f0-9135-b215c3b173cb.mp4", 10, "Goulart"),
        "triceps_pushdown" to GymTechniqueVideo(660, "8dd24e01-ea03-4140-9ffd-361f74ebe38f.MP4", 19, "Goulart"),
        "barbell_overhead_press" to GymTechniqueVideo(687, "5f488060-d579-42f3-b9db-a74f533a92e4.mp4", 8, "Goulart"),
        "seated_row" to GymTechniqueVideo(1117, "164a6d0d-dacf-44f3-81f1-8e74a35b0300.mp4", 12, "Goulart"),
        "hack_squat" to GymTechniqueVideo(1414, "c2928ee4-f89a-458c-aa44-eadc36049a17.mp4", 23, "Goulart"),
        "overhead_triceps_extension" to GymTechniqueVideo(1513, "fd300c18-73e5-4441-a863-833e5bde49a2.MP4", 11, "Goulart"),
        "bulgarian_split_squat" to GymTechniqueVideo(1706, "b49070e3-e460-4ad5-be17-fbcaa13ba6e9.mp4", 19, "Goulart"),
        "straight_arm_pulldown" to GymTechniqueVideo(1726, "5be24e07-c686-41e5-ba99-09155223bf89.mp4", 11, "Goulart"),
        "abduction" to GymTechniqueVideo(1748, "a98aa4e6-59be-44f0-83a6-f389e7395d8a.mp4", 26, "Goulart"),
        "rear_delt_machine" to GymTechniqueVideo(1775, "a0d24896-15c7-402b-ab00-3c8289b62615.mp4", 10, "Goulart"),
    )
    fun get(id: String): GymTechniqueVideo? = entries[id]
}

/** Single stable technique area. A video opens only here, never in another screen. */
@Composable
internal fun GymExerciseMedia(exerciseId: String) {
    val video = GymTechniqueVideos.get(exerciseId)
    val artwork = GymExerciseArtwork.hasPreview(exerciseId)
    if (video == null && !artwork) {
        DetailCard {
            Text(stringResource(R.string.gym_media_illustration), style = Omb.text.cardTitle, color = Omb.colors.text)
            Text(stringResource(R.string.gym_media_missing), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
        return
    }
    var useVideo by remember(exerciseId) { mutableStateOf(!artwork && video != null) }
    var requested by remember(exerciseId) { mutableStateOf(false) }
    var playing by remember(exerciseId) { mutableStateOf(false) }
    var failed by remember(exerciseId) { mutableStateOf(false) }
    var loaded by remember(exerciseId) { mutableStateOf(false) }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val uri = LocalUriHandler.current
    var credits by remember(exerciseId) { mutableStateOf(false) }
    LaunchedEffect(lifecycle) {
        if (!lifecycle.isAtLeast(Lifecycle.State.RESUMED)) { playing = false; requested = false; loaded = false }
    }
    LaunchedEffect(requested, loaded, useVideo) {
        if (useVideo && video != null && requested && !loaded) {
            delay(15000)
            requested = false
            playing = false
            failed = true
            loaded = false
            if (artwork) useVideo = false
        }
    }
    DetailCard {
        if (video != null && artwork) Segmented(
            listOf(false to stringResource(R.string.gym_media_illustration), true to stringResource(R.string.gym_media_video_short)),
            useVideo, { next ->
                playing = false; requested = false; loaded = false; failed = false; useVideo = next
            }, Modifier.fillMaxWidth(), equalWidth = true,
        )
        Box(Modifier.fillMaxWidth().height(220.dp).ombSurface(Omb.colors.surface, OmbShapes.inner),
            contentAlignment = Alignment.Center) {
            if (useVideo && video != null && requested) {
                AndroidView(
                    factory = { context ->
                        VideoView(context).apply {
                            setOnPreparedListener { player ->
                                player.setVolume(0f, 0f)
                                loaded = true
                            }
                            setOnCompletionListener { playing = false; seekTo(0) }
                            setOnErrorListener { _, _, _ ->
                                failed = true; requested = false; playing = false; loaded = false
                                if (artwork) useVideo = false
                                true
                            }
                            setVideoURI(Uri.parse(video.url))
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                    onReset = null,
                    onRelease = { it.stopPlayback() },
                    update = { view ->
                        if (loaded && playing && !view.isPlaying) view.start()
                        else if (!playing && view.isPlaying) view.pause()
                    },
                )
            } else if (artwork) {
                GymExercisePreview(exerciseId, Modifier.fillMaxSize(), animated = playing && !useVideo, container = Omb.colors.surface)
                if (failed) Text(stringResource(R.string.gym_media_fallback), modifier = Modifier.align(Alignment.BottomCenter).background(Omb.colors.surfaceContainer).padding(8.dp), style = Omb.text.meta, color = Omb.colors.textSecondary)
            } else {
                Text(stringResource(if (failed) R.string.gym_video_error else R.string.gym_media_video), color = Omb.colors.textSecondary, style = Omb.text.rowSub)
            }
        }
        PillButton(
            stringResource(when {
                useVideo && video != null && requested && !loaded -> R.string.gym_media_cancel_loading
                playing -> R.string.gym_media_pause
                failed && useVideo -> R.string.gym_media_retry
                else -> R.string.gym_media_play
            }),
            {
                if (requested && !loaded) { requested = false; playing = false; loaded = false } else if (playing) playing = false
                else { failed = false; requested = useVideo && video != null; playing = true }
            }, Modifier.fillMaxWidth(), style = PillStyle.TONAL,
        )
        PillButton(stringResource(R.string.gym_media_credits), { credits = true }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
    }
    if (credits) OmbSheet(onDismiss = { credits = false }) {
        Text(stringResource(R.string.gym_media_credits), style = Omb.text.sheetTitle, color = Omb.colors.text)
        RowGroup {
            if (artwork) row {
                NavRow(stringResource(R.string.gym_artwork_credit), stringResource(R.string.gym_artwork_license)) {
                    uri.openUri("https://github.com/bryllim/workout-guide/blob/aac599224bb9780305239607ef98540b7e0ce389/ATTRIBUTION.md")
                }
            }
            if (video != null) row {
                NavRow(stringResource(R.string.gym_video_source, video.author), "CC BY-SA 4.0") {
                    uri.openUri("https://wger.de/en/exercise/${video.wgerId}/view")
                }
            }
            row {
                NavRow("CC BY-SA 4.0") { uri.openUri("https://creativecommons.org/licenses/by-sa/4.0/") }
            }
        }
    }
}
