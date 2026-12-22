package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.family.FamilyManager
import club.touchtech.openmemeband.family.FamilyRole
import club.touchtech.openmemeband.ui.components.OmbDialog
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Explicit confirmation and truthful family blocker. Backend rechecks in its writer transaction. */
@Composable
internal fun KitchenDeleteAction(recipe: Boolean, id: Long, busy: Boolean, failed: Boolean,
    onDelete: (() -> Unit) -> Unit) {
    val context = LocalContext.current
    val manager = remember { FamilyManager.get(context) }
    val family by manager.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var checking by remember(id, recipe) { mutableStateOf(false) }
    var submission by remember(id, recipe) { mutableStateOf(false) }
    var confirm by remember(id, recipe) { mutableStateOf(false) }
    var blocker by remember(id, recipe) { mutableStateOf<Int?>(null) }
    val label = stringResource(if (recipe) R.string.nutrition_delete_recipe else R.string.nutrition_delete_batch)
    PillButton(label, {
        checking = true
        submission = false
        scope.launch {
            try {
                if (family.role is FamilyRole.Guest && (family.pending || family.recoveryBusy || family.rejectedDish != null)) {
                    blocker = R.string.nutrition_delete_family_pending
                } else {
                    val selection = manager.selection()
                    val shared = if (recipe) selection.recipes else selection.batches
                    if (id in shared) blocker = R.string.nutrition_delete_unshare_first
                    else confirm = true
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { blocker = R.string.nutrition_delete_failed } finally { checking = false }
        }
    }, Modifier.fillMaxWidth(), style = PillStyle.TEXT, content = Omb.colors.error,
        icon = R.drawable.ic_delete_outline, enabled = !busy && !checking)

    blocker?.let { problem ->
        OmbDialog(onDismiss = { blocker = null }, title = { Text(label) },
            confirmButton = { PillButton(stringResource(R.string.ok), { blocker = null }, style = PillStyle.TONAL) }) {
            Text(stringResource(problem), color = Omb.colors.textSecondary)
        }
    }
    if (confirm) OmbDialog(
        onDismiss = { if (!busy) confirm = false },
        title = { Text(label) },
        confirmButton = {
            PillButton(stringResource(R.string.nutrition_delete), {
                submission = true
                onDelete { confirm = false }
            }, enabled = !busy, container = Omb.colors.error)
        },
        dismissButton = { PillButton(stringResource(R.string.cancel), { confirm = false }, style = PillStyle.TEXT, enabled = !busy) },
    ) {
        Column {
            Text(stringResource(if (recipe) R.string.nutrition_delete_recipe_confirm else R.string.nutrition_delete_batch_confirm))
            if (submission && failed) Text(stringResource(R.string.nutrition_delete_failed), color = Omb.colors.error, style = Omb.text.rowSub)
        }
    }
}
