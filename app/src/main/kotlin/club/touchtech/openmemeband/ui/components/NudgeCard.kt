package club.touchtech.openmemeband.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.ui.theme.Omb

/**
 * A card at the top of Today that suggests something (an update, a star): icon disc, title and
 * line, one pill action and a close button. It stays until acted on or closed.
 */
@Composable
fun NudgeCard(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String?,
    action: String?,
    onAction: () -> Unit,
    closeLabel: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    disc: Color = Omb.colors.primaryContainer,
    mark: Color = Omb.colors.onPrimaryContainer,
    onClick: (() -> Unit)? = null,
) {
    val c = Omb.colors
    AdaptiveContentRow(
        modifier = modifier
            .fillMaxWidth()
            .ombSurface(c.surfaceContainer, OmbShapes.banner)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(12.dp),
        leading = {
            Box(Modifier.size(44.dp).clip(CircleShape).background(disc), contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), null, Modifier.size(22.dp), tint = mark)
            }
        },
        center = {
            Column {
                Text(title, style = Omb.text.tileLabel, color = c.text)
                if (subtitle != null) Text(subtitle, style = Omb.text.rowSub, color = c.textSecondary)
            }
        },
        trailing = {
            if (action != null) PillButton(action, onAction, Modifier.weight(1f, fill = false))
            IconButton(onClick = onClose) {
                Icon(painterResource(R.drawable.ic_close), closeLabel, tint = c.textSecondary)
            }
        },
    )
}
