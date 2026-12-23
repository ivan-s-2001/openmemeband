package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.ManualShoppingItem
import club.touchtech.openmemeband.health.manualShoppingItems
import club.touchtech.openmemeband.health.removeManualShopping
import club.touchtech.openmemeband.health.saveManualShopping
import club.touchtech.openmemeband.health.setShoppingPurchased
import club.touchtech.openmemeband.ui.components.DeleteButton
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbDialog
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A handwritten local checklist, intentionally unrelated to meal dates or catalogue results. */
@Composable
internal fun ManualShoppingScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { HealthStore.get(context) }
    val flow = remember(store) { store.changes.map { store.manualShoppingItems() }.flowOn(Dispatchers.IO) }
    val items by flow.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<ManualShoppingItem?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    fun mutate(action: () -> Unit, done: () -> Unit = {}) {
        if (busy) return
        busy = true
        failed = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                done()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally { busy = false }
        }
    }

    val draft = ManualShoppingItem.fromInput(0, name, amount)
    NutritionPage(stringResource(R.string.manual_shopping_title), { if (!busy) onBack() }) {
        RowGroup {
            row {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NutritionField(stringResource(R.string.manual_shopping_name), name, container = Omb.colors.surface, onChange = { if (!busy) name = it })
                    NutritionField(stringResource(R.string.manual_shopping_amount), amount, container = Omb.colors.surface, onChange = { if (!busy) amount = it })
                    PillButton(stringResource(R.string.manual_shopping_add), {
                        draft?.let { note -> mutate({ store.saveManualShopping(note) }) { name = ""; amount = "" } }
                    }, Modifier.fillMaxWidth(), icon = R.drawable.ic_add, enabled = draft != null && !busy)
                    ErrorLine(failed)
                }
            }
        }
        val loaded = items
        if (loaded == null) {
            Text(stringResource(R.string.nutrition_loading), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        } else if (loaded.isEmpty()) {
            NutritionStateCard(R.drawable.ic_check, stringResource(R.string.manual_shopping_empty))
        } else {
            for (purchased in listOf(false, true)) {
                val rows = loaded.filter { it.purchased == purchased }
                if (rows.isEmpty()) continue
                SectionTitle(stringResource(if (purchased) R.string.manual_shopping_done else R.string.manual_shopping_needed))
                RowGroup {
                    for (item in rows) row {
                        ListRow(item.name, item.amount, enabled = !busy, onClick = { editing = item },
                            leading = {
                                Checkbox(item.purchased, { checked -> mutate({ store.setShoppingPurchased(item.id, checked) }) },
                                    enabled = !busy, colors = CheckboxDefaults.colors(
                                        checkedColor = Omb.colors.primary, uncheckedColor = Omb.colors.textSecondary,
                                        checkmarkColor = Omb.colors.onPrimary))
                            },
                            trailing = { Icon(painterResource(R.drawable.ic_edit), null, tint = Omb.colors.textSecondary) })
                    }
                }
            }
        }
        Text(stringResource(R.string.manual_shopping_local), style = Omb.text.meta, color = Omb.colors.textSecondary)
    }
    editing?.let { item ->
        var editName by rememberSaveable(item.id) { mutableStateOf(item.name) }
        var editAmount by rememberSaveable(item.id) { mutableStateOf(item.amount.orEmpty()) }
        val update = ManualShoppingItem.fromInput(item.id, editName, editAmount, item.purchased)
        OmbDialog(onDismiss = { if (!busy) editing = null }, title = { Text(stringResource(R.string.manual_shopping_edit)) },
            confirmButton = {
                PillButton(stringResource(R.string.nutrition_save), {
                    update?.let { note -> mutate({ store.saveManualShopping(note) }) { editing = null } }
                }, enabled = update != null && !busy)
            },
            dismissButton = { PillButton(stringResource(R.string.cancel), { editing = null }, style = PillStyle.TEXT, enabled = !busy) },
        ) {
            NutritionField(stringResource(R.string.manual_shopping_name), editName, onChange = { if (!busy) editName = it })
            NutritionField(stringResource(R.string.manual_shopping_amount), editAmount, onChange = { if (!busy) editAmount = it })
            DeleteButton(stringResource(R.string.nutrition_delete), {
                mutate({ store.removeManualShopping(item.id) }) { editing = null }
            }, Modifier.fillMaxWidth(), enabled = !busy, confirmed = true)
            ErrorLine(failed)
        }
    }
}
