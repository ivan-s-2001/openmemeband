package club.touchtech.openmemeband.ui.nutrition

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.Shared
import club.touchtech.openmemeband.SharedToApp
import club.touchtech.openmemeband.features.CodeImages
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.ProductPreferences
import club.touchtech.openmemeband.health.importSharedDish
import club.touchtech.openmemeband.health.importSharedMeal
import club.touchtech.openmemeband.health.importSharedProduct
import club.touchtech.openmemeband.health.importSharedRecipe
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.ui.components.IconTile
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SwitchListRow
import club.touchtech.openmemeband.ui.lists.PickDateDialog
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.dayName
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Reusable, opt-in export action for native top bars and journal rows. */
@Composable
internal fun NutritionShareAction(payload: NutritionSharePayload, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, enabled = enabled) {
        Icon(painterResource(R.drawable.ic_ios_share), stringResource(R.string.nutrition_share), tint = Omb.colors.primary)
    }
    if (open) NutritionShareSheet(payload, onDismiss = { open = false })
}

@Composable
internal fun NutritionImportAction(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(painterResource(R.drawable.ic_qr_code), stringResource(R.string.nutrition_share_import), tint = Omb.colors.primary)
    }
}

private fun makeQr(link: String): Bitmap? {
    // Limit QR density to remain scannable by a normal phone camera. Longer links remain shareable.
    if (link.length > 1800) return null
    return runCatching {
        val matrix = QRCodeWriter().encode(link, BarcodeFormat.QR_CODE, 600, 600,
            mapOf(EncodeHintType.MARGIN to 4, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L))
        val pixels = IntArray(matrix.width * matrix.height) { index ->
            if (matrix[index % matrix.width, index / matrix.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
        Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    }.getOrNull()
}

@Composable
internal fun NutritionShareSheet(payload: NutritionSharePayload, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val chooser = stringResource(R.string.nutrition_share)
    val hasMeasures = (payload as? NutritionSharePayload.Product)?.preferences?.measures?.size?.let { it > 1 } == true
    var includeMeasures by remember(payload) { mutableStateOf(hasMeasures) }
    val hasExtras = payload.hasExtraNutrients()
    var includeExtras by remember(payload) { mutableStateOf(hasExtras) }
    val exportPayload = if (hasMeasures && !includeMeasures) (payload as NutritionSharePayload.Product).copy(preferences = ProductPreferences()) else payload
    var link by remember(exportPayload, includeExtras) { mutableStateOf<String?>(null) }
    var qr by remember(exportPayload, includeExtras) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(exportPayload, includeExtras) { mutableStateOf(true) }
    var copied by remember(exportPayload, includeExtras) { mutableStateOf(false) }
    LaunchedEffect(exportPayload, includeExtras) {
        val result = withContext(Dispatchers.Default) {
            runCatching {
                val encoded = NutritionShareCodec.encode(exportPayload, includeExtras)
                encoded to makeQr(encoded)
            }.getOrNull()
        }
        link = result?.first
        qr = result?.second
        loading = false
    }
    OmbSheet(onDismiss) {
        Text(chooser, style = Omb.text.sheetTitle, color = Omb.colors.text)
        SharePreview(payload, details = false)
        if (hasMeasures) RowGroup {
            row {
                SwitchListRow(stringResource(R.string.nutrition_measure_qr_switch), checked = includeMeasures, onChange = { includeMeasures = it })
            }
        }
        if (hasExtras) RowGroup {
            row { SwitchListRow(stringResource(R.string.nutrition_extras_share_switch), checked = includeExtras, onChange = { includeExtras = it }) }
        }
        if (hasExtras && includeExtras) Text(stringResource(R.string.nutrition_extras_share_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        val ready = link
        if (loading) Text(stringResource(R.string.nutrition_loading), color = Omb.colors.textSecondary)
        else if (ready == null) Text(stringResource(R.string.nutrition_share_too_large), color = Omb.colors.error)
        else {
            qr?.let { image ->
                Image(image.asImageBitmap(), stringResource(R.string.nutrition_share_qr), Modifier.align(Alignment.CenterHorizontally).widthIn(max = 272.dp).fillMaxWidth().aspectRatio(1f))
            } ?: Text(stringResource(R.string.nutrition_share_link_only), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            PillButton(stringResource(R.string.nutrition_share_link), {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, ready)
                }, chooser))
            }, Modifier.fillMaxWidth(), large = true)
            PillButton(stringResource(if (copied) R.string.nutrition_share_copied else R.string.nutrition_share_copy), {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(chooser, ready))
                copied = true
            }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
        }
    }
}

@Composable
private fun SharePreview(payload: NutritionSharePayload, details: Boolean = true) {
    val c = Omb.colors
    RowGroup {
        when (payload) {
            is NutritionSharePayload.Product -> row {
                ListRow(payload.food.name, listOfNotNull(payload.food.brand, amountLine(payload.food.facts.per100)).joinToString(" · "),
                    leading = { IconTile(R.drawable.ic_restaurant, c.primaryContainer, c.onPrimaryContainer) })
            }
            is NutritionSharePayload.Recipe -> {
                row { ListRow(payload.template.name, stringResource(R.string.nutrition_share_recipe), leading = { IconTile(R.drawable.ic_event_note, c.roseContainer, c.onRoseContainer) }) }
                if (details) for (slot in payload.template.slots) row { ListRow(slot.name, stringResource(R.string.nutrition_grams_value, fmt(slot.plannedGrams, 3))) }
                if (payload.template.notes.isNotBlank()) row {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.nutrition_recipe_notes), style = Omb.text.rowTitle, color = Omb.colors.text)
                        if (details) Text(payload.template.notes, style = Omb.text.body, color = Omb.colors.textSecondary)
                    }
                }
            }
            is NutritionSharePayload.Dish -> {
                row { ListRow(payload.draft.name, stringResource(R.string.nutrition_share_dish_yield, fmt(payload.draft.cookedGrams, 3)), leading = { IconTile(R.drawable.ic_restaurant, c.sunContainer, c.onSunContainer) }) }
                row { ListRow(stringResource(R.string.nutrition_per100), amountLine(payload.draft.facts.per100)) }
                if (details) for (ingredient in payload.draft.ingredients) row { ListRow(ingredient.productName, stringResource(R.string.nutrition_grams_value, fmt(ingredient.grams, 3))) }
            }
            is NutritionSharePayload.MealContents -> {
                val total = payload.portions.fold(Nutrients.ZERO) { acc, item -> acc + item.nutrients }
                row { ListRow(mealLabel(payload.meal), amountLine(total), leading = { IconTile(R.drawable.ic_restaurant) }) }
                if (details) for (item in payload.portions) row { ListRow(item.name, stringResource(R.string.nutrition_grams_value, fmt(item.grams, 3))) }
            }
        }
    }
}

@Composable
internal fun NutritionImportScreen(vm: NutritionViewModel = viewModel()) {
    val context = LocalContext.current
    val navigator = nav
    val scope = rememberCoroutineScope()
    val targets by vm.effectiveTargets.collectAsStateWithLifecycle()
    val mealPlan by vm.mealPlan.collectAsStateWithLifecycle()
    val flow: NutritionFlowViewModel = viewModel()
    val today = LocalDate.now()
    var destinationDate by remember { mutableStateOf(today) }
    var selectingDate by remember { mutableStateOf(false) }
    val mealDay = remember(destinationDate) { vm.mealDay(destinationDate) }
    val loadedDay by mealDay.collectAsStateWithLifecycle(initialValue = null)
    val dayPlan = loadedDay?.takeIf { it.diary.date == destinationDate }?.plan
    val destinationPlan = dayPlan ?: mealPlan
    val shared by SharedToApp.pending.collectAsStateWithLifecycle()
    var payload by remember { mutableStateOf<NutritionSharePayload?>(null) }
    var meal by remember { mutableStateOf(Meal.BREAKFAST) }
    var userPickedMeal by remember { mutableStateOf(false) }
    var amount by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var imported by remember { mutableStateOf(false) }
    var importedMeal by remember { mutableStateOf<Pair<Meal, LocalDate>?>(null) }
    var lines by remember { mutableStateOf<List<SharedMealLine>>(emptyList()) }

    fun read(value: String) {
        if (busy) return
        scanning = false
        busy = true
        error = false
        saveError = false
        imported = false
        importedMeal = null
        payload = null
        lines = emptyList()
        destinationDate = today
        userPickedMeal = false
        scope.launch {
            val result = withContext(Dispatchers.Default) { runCatching { NutritionShareCodec.decode(value.trim()) }.getOrNull() }
            payload = result
            if (result is NutritionSharePayload.MealContents) {
                lines = initialSharedMealLines(result.portions)
                meal = result.meal.takeIf { it in mealPlan.weights } ?: mealPlan.enabled.first()
            }
            amount = "" // Never infer that the sender's full batch is present on the recipient's phone.
            error = result == null
            busy = false
        }
    }
    LaunchedEffect(shared, busy) {
        val incoming = shared as? Shared.Nutrition
        if (incoming != null && !busy) {
            SharedToApp.consume()
            read(incoming.link)
        }
    }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && !busy) {
            scanning = false
            busy = true
            scope.launch {
                val code = withContext(Dispatchers.IO) { CodeImages.read(context, uri) }
                busy = false
                if (code != null && code.format == "QR_CODE") read(code.text)
                else error = true
            }
        }
    }
    fun pickPhoto() { photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val preview = payload
    LaunchedEffect(dayPlan, preview) {
        val plan = dayPlan ?: return@LaunchedEffect
        if (preview is NutritionSharePayload.MealContents) {
            if (!userPickedMeal) meal = preview.meal.takeIf { it in plan.weights } ?: plan.enabled.first()
            else if (meal !in plan.weights) meal = plan.enabled.first()
        }
    }
    val selectedEntries = (preview as? NutritionSharePayload.MealContents)?.let { selectedSharedMeal(it.portions, lines) }
    val available = number(amount)?.takeIf { value ->
        preview is NutritionSharePayload.Dish && runCatching {
            BatchMass.units(value) <= BatchMass.units(preview.draft.cookedGrams)
        }.getOrDefault(false)
    }
    val canConfirm = !busy && when (preview) {
        is NutritionSharePayload.Dish -> available != null
        is NutritionSharePayload.MealContents -> selectedEntries != null && dayPlan != null && meal in destinationPlan.weights
        null -> false
        else -> true
    }
    val confirm: () -> Unit = {
        val current = preview
        if (!busy && canConfirm && current != null) {
            val copiedEntries = selectedEntries
            val copiedMeal = meal
            val copiedDay = destinationDate
            busy = true
            saveError = false
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val store = HealthStore.get(context)
                        when (current) {
                            is NutritionSharePayload.Product -> store.importSharedProduct(current.food, current.preferences)
                            is NutritionSharePayload.Recipe -> store.importSharedRecipe(current.template)
                            is NutritionSharePayload.Dish -> store.importSharedDish(current.draft, requireNotNull(available))
                            is NutritionSharePayload.MealContents -> store.importSharedMeal(requireNotNull(copiedEntries), copiedDay, copiedMeal, targets)
                        }
                    }
                    importedMeal = if (current is NutritionSharePayload.MealContents) copiedMeal to copiedDay else null
                    imported = true
                    payload = null
                } catch (e: CancellationException) { throw e } catch (_: Exception) { saveError = true } finally { busy = false }
            }
        }
    }
    NutritionPage(stringResource(R.string.nutrition_share_import), { if (!busy) navigator.back() }, footer = if (preview != null) {
        {
            if (selectedEntries != null) Text(stringResource(R.string.nutrition_copy_total_line, amountLine(sharedMealTotal(selectedEntries))), style = Omb.text.rowSub, color = Omb.colors.text)
            if (saveError) Text(stringResource(if (preview is NutritionSharePayload.MealContents) R.string.nutrition_copy_save_error else R.string.nutrition_share_save_error), color = Omb.colors.error)
            PillButton(stringResource(R.string.nutrition_share_confirm), confirm, Modifier.fillMaxWidth(), enabled = canConfirm, large = true)
            PillButton(stringResource(R.string.cancel), { payload = null; lines = emptyList() }, Modifier.fillMaxWidth(), enabled = !busy, style = PillStyle.TEXT)
        }
    } else null) {
        if (imported) {
            NutritionStateCard(R.drawable.ic_check_circle, stringResource(R.string.nutrition_share_imported))
            val result = importedMeal
            PillButton(stringResource(if (result != null) R.string.nutrition_copy_open_meal else R.string.nutrition_share_done), {
                if (result != null) {
                    navigator.openNutrition(result.second)
                    flow.open(NutritionPanel.MealDetail(result.first, result.second))
                    navigator.push(Route.NutritionFlow)
                } else navigator.back()
            }, Modifier.fillMaxWidth(), large = true)
        } else if (preview == null) {
            Text(stringResource(R.string.nutrition_share_import_hint), style = Omb.text.body, color = Omb.colors.textSecondary)
            if (scanning) LiveBarcodeScanner({ read(it) }, { scanning = false }, ::pickPhoto, qrMode = true)
            else {
                PillButton(stringResource(R.string.nutrition_share_scan), { scanning = true }, Modifier.fillMaxWidth(), enabled = !busy, large = true, icon = R.drawable.ic_qr_code)
                RowGroup {
                    row {
                        NavRow(stringResource(R.string.nutrition_share_paste), icon = R.drawable.ic_content_copy, enabled = !busy, onClick = {
                            val text = context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                            if (text == null) error = true else read(text)
                        })
                    }
                    row { NavRow(stringResource(R.string.nutrition_share_photo), icon = R.drawable.ic_image, enabled = !busy, onClick = ::pickPhoto) }
                }
            }
        } else {
            if (preview !is NutritionSharePayload.MealContents) SharePreview(preview)
            when (preview) {
                is NutritionSharePayload.Dish -> {
                    Text(stringResource(R.string.nutrition_share_own_stock_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                    NutritionField(stringResource(R.string.nutrition_share_own_mass), amount, decimal = true, onChange = { amount = it })
                    PillButton(stringResource(R.string.nutrition_share_full_yield), { amount = input(preview.draft.cookedGrams) }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
                }
                is NutritionSharePayload.MealContents -> {
                    Text(stringResource(R.string.nutrition_copy_choose_items), style = Omb.text.cardTitle, color = Omb.colors.text)
                    SharedMealChoices(preview, lines, busy) { updated ->
                        if (!busy) lines = lines.map { if (it.index == updated.index) updated else it }
                    }
                    RowGroup {
                        row {
                            ListRow(stringResource(R.string.nutrition_copy_date), dayName(destinationDate),
                                onClick = if (busy) null else { { selectingDate = true } },
                                trailing = { Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Omb.colors.textSecondary) })
                        }
                    }
                    if (selectingDate) PickDateDialog(destinationDate, onPick = { if (!it.isAfter(today)) destinationDate = it }, onDismiss = { selectingDate = false }, latest = today)
                    Text(stringResource(R.string.nutrition_copy_destination), style = Omb.text.cardTitle, color = Omb.colors.text)
                    NutritionMealChoices(meal, destinationPlan.enabled, !busy && dayPlan != null) {
                        meal = it
                        userPickedMeal = true
                    }
                    Text(stringResource(R.string.nutrition_copy_diary_only), color = Omb.colors.textSecondary, style = Omb.text.rowSub)
                }
                else -> Text(stringResource(R.string.nutrition_share_copy_local), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            }
        }
        if (busy) Text(stringResource(R.string.nutrition_loading), color = Omb.colors.textSecondary)
        if (error) Text(stringResource(R.string.nutrition_share_invalid), color = Omb.colors.error)
    }
}

@Composable
internal fun SharedMealChoices(preview: NutritionSharePayload.MealContents, lines: List<SharedMealLine>, busy: Boolean,
    onChange: (SharedMealLine) -> Unit) {
    val c = Omb.colors
    val count = lines.count { it.selected }
    Text(stringResource(R.string.nutrition_copy_selected, count, lines.size), style = Omb.text.rowSub, color = c.textSecondary)
    RowGroup {
        for (line in lines) row {
            key(line.index) {
                val item = preview.portions[line.index]
                val grams = parseSharedGrams(line.grams)
                Column {
                    SwitchListRow(item.name, listOfNotNull(item.brand,
                        stringResource(R.string.nutrition_copy_original, fmt(item.grams, 3))).joinToString(" · "),
                        checked = line.selected, enabled = !busy, onChange = { onChange(line.copy(selected = it)) })
                    if (line.selected) {
                        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
                            val field: @Composable (Modifier) -> Unit = { modifier ->
                                NutritionField(stringResource(R.string.nutrition_grams), line.grams, modifier, decimal = true, container = c.surface) { value ->
                                    if (!busy) onChange(line.copy(grams = value))
                                }
                            }
                            if (maxWidth < 220.dp || LocalDensity.current.fontScale > 1.25f) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    field(Modifier.fillMaxWidth())
                                    if (grams != null) Text(stringResource(R.string.nutrition_kcal_value, fmt(item.facts.portion(grams).kcal, 0)),
                                        style = Omb.text.rowTitle, color = c.text)
                                }
                            } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                field(Modifier.weight(1f))
                                if (grams != null) Text(stringResource(R.string.nutrition_kcal_value, fmt(item.facts.portion(grams).kcal, 0)),
                                    style = Omb.text.rowTitle, color = c.text)
                            }
                        }
                        if (grams == null) Text(stringResource(R.string.nutrition_portion_invalid_mass),
                            Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = Omb.text.rowSub, color = c.error)
                    }
                }
            }
        }
    }
    if (count == 0) Text(stringResource(R.string.nutrition_copy_at_least_one), style = Omb.text.rowSub, color = c.textSecondary)
}
