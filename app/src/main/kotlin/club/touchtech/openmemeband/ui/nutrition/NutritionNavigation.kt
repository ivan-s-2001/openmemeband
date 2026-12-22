package club.touchtech.openmemeband.ui.nutrition

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import club.touchtech.openmemeband.ui.components.PushedScreen

internal enum class NutritionSection { DIARY, RECIPES, BATCHES }

/** One real app route for the food workflow. Keeps the initiating meal and page history in-memory.
 * The root tab stays intact beneath the native pushed screen. */
internal class NutritionFlowViewModel : ViewModel() {
    var section by mutableStateOf(NutritionSection.DIARY)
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

    fun clear() { history.clear() }
}

/** Standard native full page, not another bottom sheet. A child picker consumes back before its editor. */
@Composable
internal fun NutritionPage(title: String, onBack: () -> Unit, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    BackHandler { onBack() }
    Box(Modifier.fillMaxSize().imePadding()) {
        PushedScreen(title, onBack = onBack, subtitle = subtitle) {
            item {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
            }
        }
    }
}
