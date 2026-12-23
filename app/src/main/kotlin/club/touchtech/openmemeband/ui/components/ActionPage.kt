package club.touchtech.openmemeband.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.ui.theme.Omb

/** Native pushed screen, same shell/gutters as nutrition, with a persistent action footer. */
@Composable
internal fun ActionPage(
    title: String, back: () -> Unit, subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    footer: @Composable ColumnScope.() -> Unit,
    content: LazyListScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Omb.colors.surface).windowInsetsPadding(WindowInsets.statusBars).imePadding()) {
        // Leave the form scrollable even on a short landscape screen with the keyboard open.
        // On normal screens the commit action remains stationary at the bottom.
        val density = LocalDensity.current
        val keyboardCrowdsContent = maxHeight < 220.dp && WindowInsets.ime.getBottom(density) > 0
        val scrollFooter = maxHeight < 360.dp || (density.fontScale >= 1.45f && maxHeight < 650.dp)
        Column(Modifier.fillMaxSize()) {
            // The input must remain visible above a landscape keyboard. The title returns
            // as soon as the keyboard closes; keep the same form/list instance.
            if (!keyboardCrowdsContent) OmbTopBar(title, back, subtitle, actions)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                content()
                if (scrollFooter) item {
                    Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars),
                        verticalArrangement = Arrangement.spacedBy(6.dp), content = footer)
                }
            }
            if (!scrollFooter) Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = footer)
        }
    }
}
