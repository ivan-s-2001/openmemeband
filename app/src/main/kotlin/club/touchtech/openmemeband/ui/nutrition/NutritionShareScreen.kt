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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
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
import club.touchtech.openmemeband.health.importSharedDish
import club.touchtech.openmemeband.health.importSharedMeal
import club.touchtech.openmemeband.health.importSharedProduct
import club.touchtech.openmemeband.health.importSharedRecipe
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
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
    var link by remember(payload) { mutableStateOf<String?>(null) }
    var qr by remember(payload) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(payload) { mutableStateOf(true) }
    var copied by remember(payload) { mutableStateOf(false) }
    LaunchedEffect(payload) {
        val result = withContext(Dispatchers.Default) {
            runCatching {
                val encoded = NutritionShareCodec.encode(payload)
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
        val ready = link
        if (loading) Text(stringResource(R.string.nutrition_loading), color = Omb.colors.textSecondary)
        else if (ready == null) Text(stringResource(R.string.nutrition_share_too_large), color = Omb.colors.error)
        else {
            qr?.let { image ->
                Image(image.asImageBitmap(), stringResource(R.string.nutrition_share_qr), Modifier.align(Alignment.CenterHorizontally).size(272.dp))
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
    RowGroup {
        when (payload) {
            is NutritionSharePayload.Product -> row { ListRow(payload.food.name, listOfNotNull(payload.food.brand, amountLine(payload.food.facts.per100)).joinToString(" · ")) }
            is NutritionSharePayload.Recipe -> {
                row { ListRow(payload.template.name, stringResource(R.string.nutrition_share_recipe)) }
                if (details) for (slot in payload.template.slots) row { ListRow(slot.name, stringResource(R.string.nutrition_grams_value, fmt(slot.plannedGrams, 3))) }
            }
            is NutritionSharePayload.Dish -> {
                row { ListRow(payload.draft.name, stringResource(R.string.nutrition_share_dish_yield, fmt(payload.draft.cookedGrams, 3))) }
                row { ListRow(stringResource(R.string.nutrition_per100), amountLine(payload.draft.facts.per100)) }
                if (details) for (ingredient in payload.draft.ingredients) row { ListRow(ingredient.productName, stringResource(R.string.nutrition_grams_value, fmt(ingredient.grams, 3))) }
            }
            is NutritionSharePayload.MealContents -> {
                val total = payload.portions.fold(Nutrients.ZERO) { acc, item -> acc + item.nutrients }
                row { ListRow(mealLabel(payload.meal), amountLine(total)) }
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

    fun read(value: String) {
        if (busy) return
        scanning = false
        busy = true
        error = false
        saveError = false
        imported = false
        payload = null
        userPickedMeal = false
        scope.launch {
            val result = withContext(Dispatchers.Default) { runCatching { NutritionShareCodec.decode(value.trim()) }.getOrNull() }
            payload = result
            if (result is NutritionSharePayload.MealContents) meal = result.meal.takeIf { it in mealPlan.weights } ?: mealPlan.enabled.first()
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
    LaunchedEffect(mealPlan, preview) {
        if (preview is NutritionSharePayload.MealContents) {
            if (!userPickedMeal) meal = preview.meal.takeIf { it in mealPlan.weights } ?: mealPlan.enabled.first()
            else if (meal !in mealPlan.weights) meal = mealPlan.enabled.first()
        }
    }
    val available = number(amount)?.takeIf { value ->
        preview is NutritionSharePayload.Dish && runCatching {
            BatchMass.units(value) <= BatchMass.units(preview.draft.cookedGrams)
        }.getOrDefault(false)
    }
    val today = LocalDate.now()
    NutritionPage(stringResource(R.string.nutrition_share_import), { if (!busy) navigator.back() }) {
        if (imported) {
            Text(stringResource(R.string.nutrition_share_imported), style = Omb.text.cardTitle, color = Omb.colors.text)
            PillButton(stringResource(R.string.nutrition_share_done), { navigator.back() }, Modifier.fillMaxWidth(), large = true)
        } else if (preview == null) {
            Text(stringResource(R.string.nutrition_share_import_hint), style = Omb.text.body, color = Omb.colors.textSecondary)
            if (scanning) LiveBarcodeScanner({ read(it) }, { scanning = false }, ::pickPhoto, qrMode = true)
            else {
                PillButton(stringResource(R.string.nutrition_share_scan), { scanning = true }, Modifier.fillMaxWidth(), enabled = !busy, large = true, icon = R.drawable.ic_qr_code)
                PillButton(stringResource(R.string.nutrition_share_paste), {
                    val text = context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                    if (text == null) error = true else read(text)
                }, Modifier.fillMaxWidth(), enabled = !busy, style = PillStyle.TONAL)
                PillButton(stringResource(R.string.nutrition_share_photo), ::pickPhoto, Modifier.fillMaxWidth(), enabled = !busy, style = PillStyle.TONAL)
            }
        } else {
            SharePreview(preview)
            when (preview) {
                is NutritionSharePayload.Dish -> {
                    Text(stringResource(R.string.nutrition_share_own_stock_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                    NutritionField(stringResource(R.string.nutrition_share_own_mass), amount, decimal = true, onChange = { amount = it })
                    PillButton(stringResource(R.string.nutrition_share_full_yield), { amount = input(preview.draft.cookedGrams) }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
                }
                is NutritionSharePayload.MealContents -> {
                    Text(stringResource(R.string.nutrition_share_meal_today), style = Omb.text.cardTitle, color = Omb.colors.text)
                    mealPlan.enabled.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (choice in pair) PillButton(mealLabel(choice), { meal = choice; userPickedMeal = true }, Modifier.weight(1f),
                                style = if (choice == meal) PillStyle.FILLED else PillStyle.TONAL)
                        }
                    }
                }
                else -> Text(stringResource(R.string.nutrition_share_copy_local), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            }
            PillButton(stringResource(R.string.nutrition_share_confirm), {
                busy = true
                saveError = false
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            val store = HealthStore.get(context)
                            when (preview) {
                                is NutritionSharePayload.Product -> store.importSharedProduct(preview.food)
                                is NutritionSharePayload.Recipe -> store.importSharedRecipe(preview.template)
                                is NutritionSharePayload.Dish -> store.importSharedDish(preview.draft, requireNotNull(available))
                                is NutritionSharePayload.MealContents -> store.importSharedMeal(preview.portions, today, meal, targets)
                            }
                        }
                        imported = true
                        payload = null
                    } catch (e: CancellationException) { throw e } catch (_: Exception) { saveError = true } finally { busy = false }
                }
            }, Modifier.fillMaxWidth(), enabled = !busy && (preview !is NutritionSharePayload.Dish || available != null), large = true)
            PillButton(stringResource(R.string.cancel), { payload = null }, Modifier.fillMaxWidth(), enabled = !busy, style = PillStyle.TEXT)
        }
        if (busy) Text(stringResource(R.string.nutrition_loading), color = Omb.colors.textSecondary)
        if (error) Text(stringResource(R.string.nutrition_share_invalid), color = Omb.colors.error)
        if (saveError) Text(stringResource(R.string.nutrition_share_save_error), color = Omb.colors.error)
    }
}
