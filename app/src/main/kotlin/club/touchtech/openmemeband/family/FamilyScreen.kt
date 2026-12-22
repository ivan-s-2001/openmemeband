package club.touchtech.openmemeband.family

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.features.CodeImages
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbDialog
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.SwitchListRow
import club.touchtech.openmemeband.ui.lists.FilledField
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.nutrition.LiveBarcodeScanner
import club.touchtech.openmemeband.ui.nutrition.NutritionField
import club.touchtech.openmemeband.ui.nutrition.amountLine
import club.touchtech.openmemeband.ui.nutrition.fmt
import club.touchtech.openmemeband.ui.nutrition.mealLabel
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun status(state: FamilyUi): String = stringResource(when {
    state.pending -> R.string.family_pending
    state.connection == FamilyConnection.CONNECTED -> R.string.family_connected
    state.connection == FamilyConnection.AVAILABLE -> R.string.family_host_ready
    else -> R.string.family_offline
})

@Composable
internal fun FamilyPage() {
    val context = LocalContext.current
    val manager = remember { FamilyManager.get(context) }
    val state by manager.state.collectAsStateWithLifecycle()
    val nav = nav
    val scope = rememberCoroutineScope()
    var invitation by remember { mutableStateOf<FamilyInvite?>(null) }
    var joining by remember { mutableStateOf(false) }
    var members by remember { mutableStateOf(manager.members()) }
    var leave by remember { mutableStateOf(false) }
    var revoke by remember { mutableStateOf<UUID?>(null) }
    var problem by remember { mutableStateOf(false) }
    var autoShare by remember(state.role) { mutableStateOf(manager.autoShareEnabled()) }
    var permission by remember { mutableStateOf(manager.permissionGranted()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed -> permission = allowed }
    fun askPermission() { if (!manager.permissionGranted()) launcher.launch(FamilyManager.LOCAL_PERMISSION) }
    LaunchedEffect(state.connection) { permission = manager.permissionGranted() }
    PushedScreen(stringResource(R.string.family_title), onBack = { nav.back() }) {
        item {
            Text(stringResource(R.string.family_privacy), style = Omb.text.body, color = Omb.colors.textSecondary)
        }
        if (state.role == FamilyRole.None) {
            item {
                PillButton(stringResource(R.string.family_create), { manager.create(); askPermission() }, Modifier.fillMaxWidth(), large = true)
            }
            item {
                PillButton(stringResource(R.string.family_join), { joining = true }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
            }
        } else {
            if (!permission) item {
                Text(stringResource(R.string.family_permission_hint), color = Omb.colors.textSecondary, style = Omb.text.body)
                PillButton(stringResource(R.string.family_permission), ::askPermission, Modifier.fillMaxWidth())
            }
            item { RowGroup { row { ListRow(status(state), stringResource(R.string.family_foreground)) } } }
            if (state.role is FamilyRole.Owner) {
                item {
                    PillButton(stringResource(R.string.family_invite), {
                        invitation = manager.invite(); members = manager.members(); problem = invitation == null
                    }, Modifier.fillMaxWidth(), enabled = members.size < 12, large = true)
                }
                item { SectionTitle(stringResource(R.string.family_members)) }
                item {
                    RowGroup {
                        row { ListRow(stringResource(R.string.family_owner_phone), stringResource(R.string.family_host_explain)) }
                        for (member in members) row {
                            ListRow(stringResource(R.string.family_member, member.toString().take(6)), trailing = {
                                PillButton(stringResource(R.string.family_revoke), { revoke = member }, style = PillStyle.TEXT)
                            })
                        }
                    }
                }
                item {
                    RowGroup {
                        row {
                            SwitchListRow(stringResource(R.string.family_auto_share), stringResource(R.string.family_auto_share_hint),
                                checked = autoShare, onChange = { autoShare = it; manager.setAutoShare(it) })
                        }
                    }
                    Text(stringResource(R.string.family_share_hint), style = Omb.text.body, color = Omb.colors.textSecondary)
                }
            } else {
                item { Text(stringResource(R.string.family_guest_hint), style = Omb.text.body, color = Omb.colors.textSecondary) }
            }
            item {
                PillButton(stringResource(R.string.family_leave), { leave = true }, Modifier.fillMaxWidth(),
                    style = PillStyle.TEXT)
                if (problem || state.problem) Text(stringResource(if (state.rejectedDish != null) R.string.family_dish_recover_before_leave else R.string.family_operation_error), color = Omb.colors.error)
            }
        }
    }
    invitation?.let { invite -> InviteSheet(invite) { invitation = null } }
    if (joining) JoinSheet(onDismiss = { joining = false }, onJoin = { text ->
        val success = manager.join(text)
        if (success) { joining = false; askPermission() }
        success
    })
    if (leave) OmbDialog(onDismiss = { leave = false }, title = { Text(stringResource(R.string.family_leave_title)) },
        confirmButton = {
            PillButton(stringResource(R.string.family_leave), {
                scope.launch { problem = !manager.leave(abandonPending = state.pending); leave = false }
            })
        }, dismissButton = { PillButton(stringResource(R.string.cancel), { leave = false }, style = PillStyle.TEXT) }) {
        Text(stringResource(if (state.pending) R.string.family_abandon_hint else R.string.family_leave_hint))
    }
    revoke?.let { member ->
        OmbDialog(onDismiss = { revoke = null }, title = { Text(stringResource(R.string.family_revoke)) },
            confirmButton = { PillButton(stringResource(R.string.family_revoke), { manager.revoke(member); members = manager.members(); revoke = null }) },
            dismissButton = { PillButton(stringResource(R.string.cancel), { revoke = null }, style = PillStyle.TEXT) }) {
            Text(stringResource(R.string.family_revoke_hint))
        }
    }
}

@Composable
private fun InviteSheet(invite: FamilyInvite, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val code = remember(invite) {
        val matrix = QRCodeWriter().encode(invite.text(), BarcodeFormat.QR_CODE, 600, 600)
        val pixels = IntArray(matrix.width * matrix.height) { i -> if (matrix[i % matrix.width, i / matrix.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
        Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    }
    var copied by remember { mutableStateOf(false) }
    val title = stringResource(R.string.family_invite)
    OmbSheet(onDismiss) {
        Text(title, style = Omb.text.sheetTitle, color = Omb.colors.text)
        Text(stringResource(R.string.family_invite_hint), color = Omb.colors.textSecondary)
        Image(code.asImageBitmap(), title, Modifier.align(Alignment.CenterHorizontally).size(272.dp))
        PillButton(stringResource(if (copied) R.string.family_copied else R.string.family_copy), {
            val clip = ClipData.newPlainText(title, invite.text())
            if (android.os.Build.VERSION.SDK_INT >= 24) clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            copied = true
        }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun JoinSheet(onDismiss: () -> Unit, onJoin: (String) -> Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var scan by remember { mutableStateOf(false) }
    var bad by remember { mutableStateOf(false) }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) { CodeImages.read(context, uri) }
            val value = result?.text
            if (value != null && runCatching { FamilyInvite.parse(value) }.isSuccess) text = value else bad = true
        }
    }
    OmbSheet(onDismiss) {
        Text(stringResource(R.string.family_join), style = Omb.text.sheetTitle, color = Omb.colors.text)
        FilledField(stringResource(R.string.family_invite_code), text, onValue = { text = it.take(180); bad = false }, focusUnderlineOnly = true)
        PillButton(stringResource(R.string.family_scan), { scan = true }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
        PillButton(stringResource(R.string.family_join), { bad = !onJoin(text) }, Modifier.fillMaxWidth(), enabled = text.isNotBlank())
        if (bad) Text(stringResource(R.string.family_invalid_invite), color = Omb.colors.error)
    }
    if (scan) LiveBarcodeScanner(
        onResult = { code ->
            scan = false
            if (runCatching { FamilyInvite.parse(code) }.isSuccess) { text = code; bad = false } else bad = true
        }, onDismiss = { scan = false }, onPhoto = {
            scan = false; photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }, qrMode = true,
    )
}

@Composable
internal fun FamilyShareAction(kind: String, localId: Long, recipe: RecipeTemplate? = null) {
    val context = LocalContext.current
    val manager = remember { FamilyManager.get(context) }
    val state by manager.state.collectAsStateWithLifecycle()
    if (state.role == FamilyRole.None) return
    val scope = rememberCoroutineScope()
    var shared by remember(localId, state.role) { mutableStateOf(false) }
    var loading by remember(localId, state.role) { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(localId, kind, state.role) {
        val selection = manager.selection()
        shared = localId in (if (kind == "recipe") selection.recipes else selection.batches)
        loading = false
    }
    if (state.role is FamilyRole.Owner) {
        RowGroup {
            row {
                ListRow(stringResource(R.string.family_share_item), stringResource(if (shared) R.string.family_shared else R.string.family_private),
                    trailing = {
                        PillButton(stringResource(if (shared) R.string.family_unshare else R.string.family_share), {
                            loading = true
                            scope.launch {
                                failed = !manager.share(kind, localId, !shared)
                                if (!failed) shared = !shared
                                loading = false
                            }
                        }, enabled = !loading, style = PillStyle.TONAL)
                    })
            }
        }
    } else if (recipe != null) {
        PillButton(stringResource(R.string.family_publish_recipe), { failed = !manager.publish(recipe) },
            Modifier.fillMaxWidth(), enabled = state.connection == FamilyConnection.CONNECTED && !state.pending, style = PillStyle.TONAL)
        Text(stringResource(R.string.family_publish_recipe_hint), color = Omb.colors.textSecondary, style = Omb.text.rowSub)
        FamilyFeedback(state)
    }
    if (failed) Text(stringResource(R.string.family_operation_error), color = Omb.colors.error)
}

@Composable
private fun FamilyFeedback(state: FamilyUi) {
    if (state.pending) Text(stringResource(R.string.family_pending), color = Omb.colors.textSecondary, style = Omb.text.rowSub)
    else when {
        state.problem || state.receipt == FamilyReceipt.REJECTED -> Text(stringResource(R.string.family_rejected), color = Omb.colors.error)
        state.receipt == FamilyReceipt.ACCEPTED -> Text(stringResource(R.string.family_accepted), color = Omb.colors.primary)
    }
}

/** Guest sections are rendered in the ordinary Recipes and Ready dishes collections, not a second diary. */
@Composable
internal fun FamilyRecipeRows(onCopy: (RecipeTemplate) -> Unit) {
    val context = LocalContext.current
    val manager = remember { FamilyManager.get(context) }
    val state by manager.state.collectAsStateWithLifecycle()
    if (state.role !is FamilyRole.Guest) return
    var selected by remember { mutableStateOf<FamilyRecipe?>(null) }
    SectionTitle(stringResource(R.string.family_recipes))
    Text(status(state), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    if (state.snapshot.recipes.isNotEmpty()) RowGroup {
        for (r in state.snapshot.recipes) row {
            ListRow(r.recipe.name, stringResource(R.string.family_recipe_slots, r.recipe.slots.size), onClick = { selected = r })
        }
    }
    selected?.let { r ->
        OmbSheet({ selected = null }) {
            Text(r.recipe.name, style = Omb.text.sheetTitle, color = Omb.colors.text)
            RowGroup { for (slot in r.recipe.slots) row { ListRow(slot.name, stringResource(R.string.nutrition_grams_value, fmt(slot.plannedGrams, 3))) } }
            PillButton(stringResource(R.string.family_copy_recipe), { onCopy(r.recipe.copy(id = 0)); selected = null }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun FamilyBatchRows(day: LocalDate, meal: Meal?, targets: NutritionTargets,
    availableMeals: List<Meal> = listOf(Meal.BREAKFAST, Meal.LUNCH, Meal.DINNER, Meal.SNACK),
    onLogged: ((Meal) -> Unit)? = null) {
    val context = LocalContext.current
    val manager = remember { FamilyManager.get(context) }
    val state by manager.state.collectAsStateWithLifecycle()
    if (state.role !is FamilyRole.Guest) return
    var selectedId by remember { mutableStateOf<UUID?>(null) }
    var pendingMeal by remember { mutableStateOf<Meal?>(null) }
    LaunchedEffect(state.pending, state.receipt, state.problem, pendingMeal) {
        val logged = pendingMeal
        if (!state.pending && logged != null) {
            when (state.receipt) {
                FamilyReceipt.ACCEPTED -> { pendingMeal = null; onLogged?.invoke(logged) }
                FamilyReceipt.REJECTED -> pendingMeal = null
                FamilyReceipt.NONE -> { if (state.problem) pendingMeal = null }
            }
        }
    }
    SectionTitle(stringResource(R.string.family_batches))
    Text(status(state), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    FamilyFeedback(state)
    state.rejectedDish?.let { name ->
        RowGroup {
            row { ListRow(name, stringResource(R.string.family_dish_recovery)) }
        }
        PillButton(stringResource(R.string.family_dish_retry), { manager.recoverDish(saveLocal = false) },
            Modifier.fillMaxWidth(), enabled = !state.recoveryBusy && !state.pending && state.connection == FamilyConnection.CONNECTED)
        PillButton(stringResource(R.string.family_dish_save_local), { manager.recoverDish(saveLocal = true) },
            Modifier.fillMaxWidth(), enabled = !state.recoveryBusy && !state.pending, style = PillStyle.TONAL)
    }
    val batches = state.snapshot.batches.filter { it.remaining > 0L }
    if (batches.isNotEmpty()) RowGroup {
        for (b in batches) row {
            ListRow(b.name, stringResource(R.string.nutrition_grams_value, fmt(BatchMass.grams(b.remaining), 3)), onClick = {
                manager.clearReceipt(); selectedId = b.id
            })
        }
    }
    val selected = state.snapshot.batches.firstOrNull { it.id == selectedId }
    if (selected != null) {
        var grams by remember(selected.id) { mutableStateOf("") }
        var chosenMeal by remember(selected.id, meal) { mutableStateOf(meal) }
        var failed by remember(selected.id) { mutableStateOf(false) }
        val units = runCatching { BatchMass.units(grams.replace(',', '.').toDouble()) }.getOrNull()
        val enabled = state.connection == FamilyConnection.CONNECTED && !state.pending && units != null && units <= selected.remaining
        OmbSheet({ selectedId = null }) {
            Text(selected.name, style = Omb.text.sheetTitle, color = Omb.colors.text)
            Text(stringResource(R.string.nutrition_grams_value, fmt(BatchMass.grams(selected.remaining), 3)), style = Omb.text.figureM, color = Omb.colors.primary)
            Text(amountLine(selected.facts.per100), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            NutritionField(stringResource(R.string.family_portion_grams), grams, decimal = true, onChange = { grams = it })
            if (meal == null) RowGroup {
                for (m in availableMeals) row {
                    ListRow(mealLabel(m), onClick = { chosenMeal = m }, trailing = {
                        if (chosenMeal == m) Text(stringResource(R.string.family_selected), color = Omb.colors.primary)
                    })
                }
            }
            Text(stringResource(R.string.family_diary_notice), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            PillButton(stringResource(R.string.family_log_portion), {
                val m = chosenMeal
                if (m != null && units != null) {
                    failed = !manager.consume(selected, units, FamilyDiaryDraft(selected, day, m, targets))
                    if (!failed) { pendingMeal = m; selectedId = null }
                }
            }, Modifier.fillMaxWidth(), enabled = enabled && chosenMeal != null)
            if (meal == null) PillButton(stringResource(R.string.family_reduce_only), {
                if (units != null) { failed = !manager.consume(selected, units); if (!failed) selectedId = null }
            }, Modifier.fillMaxWidth(), enabled = enabled, style = PillStyle.TONAL)
            if (failed) Text(stringResource(R.string.family_operation_error), color = Omb.colors.error)
        }
    }
}
