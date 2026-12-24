package club.touchtech.openmemeband.ui.measurements

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.ui.components.InfoButton
import club.touchtech.openmemeband.ui.components.InfoSection
import club.touchtech.openmemeband.ui.components.OmbInfoDialog
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import java.text.NumberFormat

/** Keep the short reading visible; the existing native info dialog holds the full context. */
@Composable
internal fun ReferenceInfoButton(@StringRes title: Int, details: IntArray, tint: Color = Omb.colors.textSecondary) {
    var open by rememberSaveable { mutableStateOf(false) }
    InfoButton(stringResource(R.string.reference_about, stringResource(title)), tint, { open = true })
    if (open && details.isNotEmpty()) {
        val paragraphs = details.map { stringResource(it) }
        val sections = buildList {
            add(InfoSection(stringResource(R.string.info_heading_what), paragraphs.first()))
            if (paragraphs.size > 1) add(InfoSection(stringResource(R.string.info_heading_how), paragraphs.drop(1).joinToString("\n\n")))
        }
        OmbInfoDialog(R.drawable.ic_help_outline, stringResource(title), sections, { open = false })
    }
}

/** A common adult screening scale in the weight and profile pages. The category and
 * position use the unrounded measurement; extreme values clamp visually, never numerically. */
@Composable
internal fun BmiReadout(value: Double, foreground: Color = Omb.colors.text, supporting: Color = Omb.colors.textSecondary) {
    val c = Omb.colors
    val status = when {
        value < 18.5 -> R.string.body_analysis_under
        value < 25.0 -> R.string.body_analysis_reference
        value < 30.0 -> R.string.body_analysis_above
        else -> R.string.body_analysis_high
    }
    val number = NumberFormat.getNumberInstance().apply { minimumFractionDigits = 1; maximumFractionDigits = 1 }.format(value)
    val label = stringResource(R.string.assessment_bmi_value, number)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 220.dp || LocalDensity.current.fontScale > 1.3f) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(label, style = Omb.text.figureM, color = foreground)
                    Text(stringResource(status), style = Omb.text.rowTitle, color = supporting)
                }
            } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, style = Omb.text.figureM, color = foreground)
                Text(stringResource(status), style = Omb.text.rowTitle, color = supporting, modifier = Modifier.weight(1f))
            }
        }
        val colors = listOf(c.primary, c.onMintContainer, c.onSunContainer, c.onRoseContainer)
        Canvas(Modifier.fillMaxWidth().height(22.dp)) {
            val r = 6.dp.toPx()
            val inset = r + 1.dp.toPx()
            fun x(v: Double) = inset + (size.width - 2 * inset).coerceAtLeast(0f) * ((v.coerceIn(12.0, 42.0) - 12) / 30).toFloat()
            val boundaries = listOf(12.0, 18.5, 25.0, 30.0, 42.0)
            for (i in colors.indices) {
                drawLine(colors[i], Offset(x(boundaries[i]), center.y), Offset(x(boundaries[i + 1]), center.y),
                    strokeWidth = 6.dp.toPx(), cap = StrokeCap.Butt)
            }
            val marker = Offset(x(value), center.y)
            drawCircle(c.surface, r, marker)
            drawCircle(foreground, r, marker, style = Stroke(width = 2.dp.toPx()))
        }
        Text(stringResource(R.string.reference_bmi_range), style = Omb.text.meta, color = supporting)
    }
}
