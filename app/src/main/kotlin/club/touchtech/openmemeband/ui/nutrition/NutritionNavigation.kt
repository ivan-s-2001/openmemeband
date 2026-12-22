package club.touchtech.openmemeband.ui.nutrition

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.ui.components.OmbTopBar
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.theme.Omb
import java.time.LocalDate

/** One real app route for the food workflow. Keeps the initiating meal and page history in-memory.
 * The root tab stays intact beneath the native pushed screen. */
internal class NutritionFlowViewModel : ViewModel() {
    private val history = mutableStateListOf<NutritionPanel>()
    val current: NutritionPanel? get() = history.lastOrNull()

    fun open(panel: NutritionPanel) {
        history.clear()
        history.add(panel)
    }

    fun push(panel: NutritionPanel) {
        if (history.lastOrNull() != panel) history.add(panel)
    }

    fun replace(panel: NutritionPanel) {
        if (history.isNotEmpty()) history.removeAt(history.lastIndex)
        history.add(panel)
    }

    fun back(): Boolean {
        if (history.size <= 1) return false
        history.removeAt(history.lastIndex)
        return true
    }

    /** Successful logging returns to the originating day and chosen meal, even via recipes or stock. */
    fun finishMeal(meal: Meal, date: LocalDate): Boolean {
        val detail = history.indexOfFirst { it is NutritionPanel.MealDetail }
        if (detail < 0) return false
        while (history.size > detail + 1) history.removeAt(history.lastIndex)
        history[detail] = NutritionPanel.MealDetail(meal, date)
        return true
    }

    /** Replace a cooking picker while retaining the meal page beneath it, if present. */
    fun continueMeal(panel: NutritionPanel) {
        val detail = history.indexOfFirst { it is NutritionPanel.MealDetail }
        if (detail < 0) open(panel)
        else {
            while (history.size > detail + 1) history.removeAt(history.lastIndex)
            push(panel)
        }
    }

    fun clear() { history.clear() }
}

/** Standard native full page, not another bottom sheet. A child picker consumes back before its editor. */
@Composable
internal fun NutritionPage(title: String, onBack: () -> Unit, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {},
    footer: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    BackHandler { onBack() }
    if (footer == null) {
        Column(Modifier.fillMaxSize().imePadding()) {
            PushedScreen(title, onBack = onBack, subtitle = subtitle, actions = actions) {
                item {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
                }
            }
        }
    } else {
        // Fixed actions use the same native top bar and gutters. Apply the system bottom
        // inset once, to the footer, instead of leaving a second empty navigation-bar
        // spacer inside the scrollable PushedScreen above it.
        Column(Modifier.fillMaxSize().background(Omb.colors.surface).windowInsetsPadding(WindowInsets.statusBars).imePadding()) {
            OmbTopBar(title, onBack, subtitle, actions)
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
            ) {
                item {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
                }
            }
            Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp), content = footer)
        }
    }
}
