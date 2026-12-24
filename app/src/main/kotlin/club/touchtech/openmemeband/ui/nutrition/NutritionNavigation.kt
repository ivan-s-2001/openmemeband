package club.touchtech.openmemeband.ui.nutrition

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.ui.components.ActionPage
import club.touchtech.openmemeband.ui.components.PushedScreen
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

    /** Add more starts the same retained collection from the selected portion, without logging
     * anything yet. Review is the only commit point for this collection. */
    fun continuePickingWith(line: MealBasketLine, meal: Meal, date: LocalDate) {
        val session = MealBasketSession(listOf(line)).apply { stage = BasketStage.Browse }
        continueMeal(NutritionPanel.Basket(meal, date, session))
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
        ActionPage(title, onBack, subtitle, actions, footer = footer) {
            item {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
            }
        }
    }
}
