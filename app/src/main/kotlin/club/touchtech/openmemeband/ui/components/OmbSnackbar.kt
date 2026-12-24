package club.touchtech.openmemeband.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.ui.theme.Omb
import kotlin.math.abs
import kotlinx.coroutines.launch

/**
 * The designs' snackbar (inverse surface, 16 dp corners, action in the inverse primary) that you
 * can get rid of: an X, or a swipe sideways. A lighter band across it drains from right to left
 * over the time the host keeps it up, so you can see when it'll go (as the install result card does).
 */
@Composable
fun OmbSnackbar(data: SnackbarData) {
    val c = Omb.colors
    val a11y = LocalAccessibilityManager.current
    val action = data.visuals.actionLabel
    val left = remember(data) { Animatable(1f) }
    val drag = remember(data) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(data) {
        // The same timeout SnackbarHost uses, so the colour runs out as it goes.
        val base = when (data.visuals.duration) {
            SnackbarDuration.Short -> 4_000L
            SnackbarDuration.Long -> 10_000L
            SnackbarDuration.Indefinite -> return@LaunchedEffect
        }
        val ms = a11y?.calculateRecommendedTimeoutMillis(base, containsIcons = true, containsText = true, containsControls = action != null) ?: base
        if (ms > Int.MAX_VALUE) return@LaunchedEffect
        left.animateTo(0f, tween(ms.toInt(), easing = LinearEasing))
    }
    AdaptiveContentRow(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationX = drag.value
                alpha = (1f - abs(drag.value) / size.width).coerceIn(0f, 1f)
            }
            .pointerInput(data) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (abs(drag.value) > size.width * SWIPE_FRACTION) {
                                drag.animateTo(if (drag.value > 0) size.width.toFloat() else -size.width.toFloat(), tween(150))
                                data.dismiss()
                            } else {
                                drag.animateTo(0f)
                            }
                        }
                    },
                    onDragCancel = { scope.launch { drag.animateTo(0f) } },
                ) { change, amount ->
                    change.consume()
                    scope.launch { drag.snapTo(drag.value + amount) }
                }
            }
            .clip(OmbShapes.small)
            .drawBehind {
                // Solid underneath so the text keeps its contrast; the lighter band is the time left.
                drawRect(c.inverseSurface)
                drawRect(c.inverseOnSurface.copy(alpha = TIMER_ALPHA), size = Size(size.width * left.value, size.height))
            }
            .heightIn(min = 48.dp)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        leading = null,
        center = {
            Text(data.visuals.message, style = Omb.text.body, color = c.inverseOnSurface, modifier = Modifier.padding(vertical = 6.dp))
        },
        trailing = {
            if (action != null) PillButton(action, { data.performAction() }, Modifier.weight(1f, fill = false), style = PillStyle.TEXT, content = c.inversePrimary)
            IconButton(onClick = { data.dismiss() }) {
                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.snackbar_dismiss), tint = c.inverseOnSurface)
            }
        },
    )
}

/** The time-left band: a light wash over the inverse surface. */
private const val TIMER_ALPHA = 0.14f

/** Swipe this much of its width sideways and it goes. */
private const val SWIPE_FRACTION = 0.35f
