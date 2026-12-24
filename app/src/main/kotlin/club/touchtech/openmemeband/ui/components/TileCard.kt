package club.touchtech.openmemeband.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text

/** The sole rounded container primitive for application cards, groups and inner surfaces. */
internal fun Modifier.ombSurface(color: Color, shape: Shape = OmbShapes.tile): Modifier =
    clip(shape).background(color)

/**
 * The round "open" mark of a tile (surface at 60%). It sits right beside the tile's title, on the
 * side towards the middle of the grid: after it on the left-hand tiles, before it on the
 * right-hand ones, so the two columns mirror each other.
 */
@Composable
fun TileChevron(tint: Color, size: Dp = 24.dp, icon: Dp = 18.dp, solid: Boolean = false) {
    Box(
        Modifier.size(size).clip(CircleShape).background(if (solid) Omb.colors.surface else Omb.colors.surface.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(icon), tint = tint)
    }
}

@Composable
internal fun TileCard(color: Color = Omb.colors.surfaceContainer, shape: Shape = OmbShapes.tile,
    modifier: Modifier = Modifier, end: Boolean = false, onClick: (() -> Unit)? = null, enabled: Boolean = true,
    fillHeight: Boolean = false, chart: Boolean = false, padding: Dp = 16.dp,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = if (end) Alignment.End else Alignment.Start,
    content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.then(if (fillHeight) Modifier.fillMaxHeight() else Modifier)
            .then(if (chart) Modifier.chartCard(shape) else Modifier)
            .ombSurface(color, shape)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else Modifier)
            .padding(padding),
        horizontalAlignment = horizontalAlignment,
        verticalArrangement = verticalArrangement,
        content = content,
    )
}

@Composable
internal fun androidx.compose.foundation.layout.RowScope.TileTitle(@DrawableRes icon: Int, label: String, tint: Color, labelColor: Color = tint) {
    Icon(painterResource(icon), null, Modifier.size(18.dp), tint = tint)
    Text(label, style = Omb.text.tileLabel, color = labelColor, modifier = Modifier.weight(1f, fill = false))
}

/** A heading without a trailing action uses the exact same icon/label as a tile row. */
@Composable
internal fun TileHeading(@DrawableRes icon: Int, label: String, iconTint: Color, labelColor: Color = iconTint) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TileTitle(icon, label, iconTint, labelColor)
    }
}
