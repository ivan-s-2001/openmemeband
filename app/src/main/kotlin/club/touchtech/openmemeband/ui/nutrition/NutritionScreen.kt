package club.touchtech.openmemeband.ui.nutrition

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.features.CodeImages
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.CatalogFoodDraft
import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.NutritionDay
import club.touchtech.openmemeband.protocol.nutrition.NutritionGoalMode
import club.touchtech.openmemeband.protocol.nutrition.NutritionSettings
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate
import club.touchtech.openmemeband.protocol.nutrition.lookupBarcodeKey
import club.touchtech.openmemeband.protocol.nutrition.nutritionName
import club.touchtech.openmemeband.protocol.nutrition.validGrams
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.Segmented
import club.touchtech.openmemeband.ui.components.TabHeader
import club.touchtech.openmemeband.ui.components.TabScreen
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.SettingsPage
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface NutritionPanel {
    data class Pick(val meal: Meal?, val date: LocalDate) : NutritionPanel
    data class Portion(val food: FoodProduct, val meal: Meal, val date: LocalDate) : NutritionPanel
    data class Product(val meal: Meal?, val date: LocalDate, val existing: FoodProduct? = null,
        val draft: CatalogFoodDraft? = null) : NutritionPanel
    data class Entry(val entry: FoodEntry) : NutritionPanel
    data class Recipes(val meal: Meal?, val date: LocalDate) : NutritionPanel
    data class Recipe(val existing: RecipeTemplate?, val meal: Meal?, val date: LocalDate) : NutritionPanel
    data class Prepare(val template: RecipeTemplate, val meal: Meal?, val date: LocalDate) : NutritionPanel
    data class Batch(val id: Long, val date: LocalDate) : NutritionPanel
    data class BatchPortion(val id: Long, val meal: Meal, val date: LocalDate) : NutritionPanel
}

@Composable
fun NutritionScreen(initialDate: LocalDate? = null, asTab: Boolean = false, vm: NutritionViewModel = viewModel()) {
    val navigator = nav
    LaunchedEffect(initialDate) {
        if (initialDate != null) {
            vm.selectDate(initialDate)
            if (asTab) navigator.consumeNutritionDate()
        }
    }
    val date by vm.date.collectAsStateWithLifecycle()
    val stored by vm.diary.collectAsStateWithLifecycle()
    val storedProducts by vm.products.collectAsStateWithLifecycle()
    // Legacy cooked recipes are preserved for old diary entries, but only actual products can be logged.
    val products = storedProducts?.filter { it.recipe == null }
    val templates by vm.templates.collectAsStateWithLifecycle()
    val batches by vm.batches.collectAsStateWithLifecycle()
    val activeBatches = batches.orEmpty().filter { it.remainingUnits > 0 }
    val targets by vm.targets.collectAsStateWithLifecycle()
    val water by vm.water.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val failed by vm.failed.collectAsStateWithLifecycle()
    val diary = stored?.takeIf { it.date == date }
    var panel by remember { mutableStateOf<NutritionPanel?>(null) }
    fun show(next: NutritionPanel?) { vm.clearError(); panel = next }
    val close = { if (!busy) show(null) }

    val content: LazyListScope.() -> Unit = {
        if (asTab) item { TabHeader(stringResource(R.string.nutrition_title)) }
        item {
            Row(Modifier.fillMaxWidth().clip(OmbShapes.banner).background(Omb.colors.surfaceContainer).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.shift(-1) }) {
                    Icon(painterResource(R.drawable.ic_chevron_left), stringResource(R.string.nutrition_previous_day), tint = Omb.colors.text)
                }
                Text(if (date == LocalDate.now()) stringResource(R.string.nutrition_today)
                else date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
                    style = Omb.text.cardTitle, color = Omb.colors.text, modifier = Modifier.weight(1f).clickable { vm.today() })
                IconButton(onClick = { vm.shift(1) }, enabled = date < LocalDate.now()) {
                    Icon(painterResource(R.drawable.ic_chevron_right), stringResource(R.string.nutrition_next_day),
                        tint = if (date < LocalDate.now()) Omb.colors.text else Omb.colors.textSecondary.copy(alpha = .4f))
                }
            }
        }
        item { Summary(diary?.total, targets, onTargets = { navigator.push(Route.SettingsSub(SettingsPage.PROFILE)) }) }
        item { WaterCard(water, targets.waterMl, busy, onChange = vm::adjustWater) }
        item(key = "prepared_dishes") {
            PreparedDishShelf(activeBatches, loaded = batches != null,
                onRecipes = { show(NutritionPanel.Recipes(null, date)) },
                onBatch = { show(NutritionPanel.Batch(it.id, date)) })
        }
        if (failed && panel == null) item { ErrorLine(true) }
        Meal.entries.forEach { meal ->
            item(key = meal.name) {
                MealCard(meal, diary, onAdd = { show(NutritionPanel.Pick(meal, date)) },
                    onEntry = { show(NutritionPanel.Entry(it)) })
            }
        }
        item {
            PillButton(stringResource(R.string.nutrition_library), { show(NutritionPanel.Pick(null, date)) },
                Modifier.fillMaxWidth(), style = PillStyle.TONAL, large = true)
        }
    }
    if (asTab) TabScreen(content = content)
    else PushedScreen(stringResource(R.string.nutrition_title), onBack = { navigator.back() }, content = content)
    when (val current = panel) {
        null -> Unit
        is NutritionPanel.Pick -> OmbSheet(close) {
            Text(stringResource(if (current.meal == null) R.string.nutrition_library else R.string.nutrition_add_food),
                style = Omb.text.sheetTitle, color = Omb.colors.text)
            if (current.meal != null) {
                if (activeBatches.isNotEmpty()) {
                    SectionTitle(stringResource(R.string.nutrition_batches))
                    activeBatches.forEach { batch ->
                        BatchListRow(batch) { show(NutritionPanel.BatchPortion(batch.id, current.meal, current.date)) }
                    }
                }
                PillButton(stringResource(R.string.nutrition_recipes), { show(NutritionPanel.Recipes(current.meal, current.date)) },
                    Modifier.fillMaxWidth(), style = PillStyle.TONAL)
                SectionTitle(stringResource(R.string.nutrition_library))
            }
            ProductList(products, onChoose = {
                if (current.meal == null)
                    show(NutritionPanel.Product(null, current.date, it))
                else show(NutritionPanel.Portion(it, current.meal, current.date))
            }, onOnlineChoose = { draft ->
                val existing = draft.barcode?.let { code -> products.orEmpty().firstOrNull { sameBarcode(it.barcode, code) } }
                if (existing != null && current.meal != null) show(NutritionPanel.Portion(existing, current.meal, current.date))
                else show(NutritionPanel.Product(current.meal, current.date, existing = existing, draft = draft.takeIf { existing == null }))
            })
            PillButton(stringResource(R.string.nutrition_new_food), { show(NutritionPanel.Product(current.meal, current.date)) },
                Modifier.fillMaxWidth(), icon = R.drawable.ic_add, large = true)
        }
        is NutritionPanel.Portion -> PortionSheet(current.food.name, current.food.facts, 100.0, current.meal, busy, failed, close,
            onSave = { grams, meal -> vm.log(current.food, current.date, meal, grams) { show(null) } })
        is NutritionPanel.Product -> ProductEditor(current.existing, current.draft, busy, failed, close) { food ->
            vm.saveFood(food) { saved ->
                show(if (current.meal == null) NutritionPanel.Pick(null, current.date)
                else NutritionPanel.Portion(saved, current.meal, current.date))
            }
        }
        is NutritionPanel.Recipes -> RecipeLibrary(templates, close,
            onNew = { show(NutritionPanel.Recipe(null, current.meal, current.date)) },
            onEdit = { show(NutritionPanel.Recipe(it, current.meal, current.date)) },
            onPrepare = { show(NutritionPanel.Prepare(it, current.meal, current.date)) })
        is NutritionPanel.Recipe -> RecipeTemplateEditor(current.existing, products, busy, failed,
            dismiss = { if (!busy) show(NutritionPanel.Recipes(current.meal, current.date)) },
            save = { template -> vm.saveRecipe(template) { show(NutritionPanel.Recipes(current.meal, current.date)) } })
        is NutritionPanel.Prepare -> PreparationEditor(current.template, products, busy, failed,
            dismiss = { if (!busy) show(NutritionPanel.Recipes(current.meal, current.date)) },
            clearError = vm::clearError,
            saveProduct = vm::saveFood,
            save = { draft ->
                vm.prepare(draft) { batch ->
                    show(if (current.meal != null) NutritionPanel.BatchPortion(batch.id, current.meal, current.date)
                    else NutritionPanel.Batch(batch.id, current.date))
                }
            })
        is NutritionPanel.Batch -> {
            val batch = batches?.firstOrNull { it.id == current.id }
            if (batch != null) {
                val flow = remember(batch.id) { vm.batchIngredients(batch.id) }
                val ingredients by flow.collectAsStateWithLifecycle(initialValue = emptyList())
                BatchDetails(batch, ingredients, busy, failed, close,
                    onLog = { meal -> show(NutritionPanel.BatchPortion(batch.id, meal, current.date)) },
                    consume = { grams -> vm.consumeBatch(batch.id, grams) { show(null) } },
                    finish = { vm.finishBatch(batch.id) { show(null) } })
            } else OmbSheet(close) { Text(stringResource(R.string.nutrition_loading)) }
        }
        is NutritionPanel.BatchPortion -> {
            val batch = batches?.firstOrNull { it.id == current.id }
            if (batch != null) PortionSheet(batch.name, batch.facts, minOf(100.0, batch.remainingGrams), current.meal, busy, failed,
                close, onSave = { grams, meal -> vm.logBatch(batch.id, current.date, meal, grams) { show(null) } },
                maxUnits = batch.remainingUnits)
            else OmbSheet(close) { Text(stringResource(R.string.nutrition_loading)) }
        }
        is NutritionPanel.Entry -> {
            val batch = current.entry.batchId?.let { id -> batches?.firstOrNull { it.id == id } }
            val limit = if (current.entry.batchId != null) batch?.let {
                it.remainingUnits + BatchMass.units(current.entry.grams)
            } ?: 0L else null
            PortionSheet(current.entry.name, current.entry.facts, current.entry.grams, current.entry.meal,
                busy, failed, close, onSave = { grams, meal -> vm.edit(current.entry, grams, meal) { show(null) } },
                onRemove = { vm.remove(current.entry) { show(null) } }, maxUnits = limit, returnsToBatch = current.entry.batchId != null)
        }
    }
}

@Composable
private fun Summary(total: Nutrients?, targets: NutritionTargets, onTargets: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(OmbShapes.hero).background(Omb.colors.primaryContainer).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.nutrition_energy), style = Omb.text.rowTitle, color = Omb.colors.onPrimaryContainer)
                Text(total?.kcal?.let { stringResource(R.string.nutrition_kcal_value, fmt(it, 0)) } ?: "—",
                    style = Omb.text.figureL, color = Omb.colors.onPrimaryContainer)
                targets.kcal?.let { Text(stringResource(R.string.nutrition_goal_value, fmt(it, 0)), style = Omb.text.rowSub, color = Omb.colors.onPrimaryContainer) }
            }
            PillButton(stringResource(R.string.nutrition_goals), onTargets, style = PillStyle.TONAL)
        }
        if (total != null && targets.kcal != null) {
            val goal = requireNotNull(targets.kcal)
            Box(Modifier.fillMaxWidth().height(8.dp).clip(OmbShapes.small).background(Omb.colors.surface.copy(alpha = .55f))) {
                Box(Modifier.fillMaxWidth((total.kcal / goal).coerceIn(0.0, 1.0).toFloat()).fillMaxHeight().background(Omb.colors.primary))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Macro(stringResource(R.string.nutrition_protein), total?.protein, targets.protein, Modifier.weight(1f))
            Macro(stringResource(R.string.nutrition_fat), total?.fat, targets.fat, Modifier.weight(1f))
            Macro(stringResource(R.string.nutrition_carbs), total?.carbs, targets.carbs, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Macro(label: String, amount: Double?, target: Double?, modifier: Modifier) {
    Column(modifier.clip(OmbShapes.inner).background(Omb.colors.surface.copy(alpha = .80f)).padding(10.dp)) {
        Text(label, style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        Text(amount?.let { stringResource(R.string.nutrition_grams_value, fmt(it)) } ?: "—",
            style = Omb.text.figureS, color = Omb.colors.text)
        if (target != null) Text(stringResource(R.string.nutrition_goal_value, fmt(target)), style = Omb.text.meta, color = Omb.colors.textSecondary)
    }
}

@Composable
private fun MealCard(meal: Meal, diary: NutritionDay?, onAdd: () -> Unit, onEntry: (FoodEntry) -> Unit) {
    Column(Modifier.fillMaxWidth().clip(OmbShapes.group).background(Omb.colors.surfaceContainer).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            Column(Modifier.weight(1f)) {
                Text(mealLabel(meal), style = Omb.text.cardTitle, color = Omb.colors.text)
                val total = diary?.mealTotal(meal)
                if (total != null) Text(stringResource(R.string.nutrition_kcal_value, fmt(total.kcal, 0)),
                    style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            }
            PillButton(stringResource(R.string.nutrition_add), onAdd, style = PillStyle.TONAL, icon = R.drawable.ic_add)
        }
        val entries = diary?.meal(meal).orEmpty()
        if (diary != null && entries.isEmpty()) Text(stringResource(R.string.nutrition_empty_meal),
            style = Omb.text.rowSub, color = Omb.colors.textSecondary, modifier = Modifier.padding(4.dp))
        for (entry in entries) {
            val portion = stringResource(R.string.nutrition_portion_line, fmt(entry.grams, 3), fmt(entry.nutrients.kcal, 0))
            ListRow(entry.name, listOfNotNull(entry.brand, portion, if (entry.batchId != null) stringResource(R.string.nutrition_batch_entry_label) else null).joinToString(" · "),
                modifier = Modifier.clip(OmbShapes.inner).background(Omb.colors.surface), onClick = { onEntry(entry) },
                trailing = { Icon(painterResource(R.drawable.ic_edit), null, tint = Omb.colors.textSecondary) })
        }
    }
}

internal fun sameBarcode(left: String?, right: String?): Boolean =
    left != null && right != null && lookupBarcodeKey(left) == lookupBarcodeKey(right)

@Composable
internal fun ProductList(products: List<FoodProduct>?, onChoose: (FoodProduct) -> Unit,
    onOnlineChoose: ((CatalogFoodDraft) -> Unit)? = null, initialQuery: String = "") {
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var looking by remember { mutableStateOf(false) }
    var online by remember { mutableStateOf<Pair<String, FoodLookupResult>?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var imageError by remember { mutableStateOf(false) }
    var readingImage by remember { mutableStateOf(false) }
    val barcodePhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            readingImage = true
            imageError = false
            try {
                val code = withContext(Dispatchers.IO) { CodeImages.read(context, uri) }
                val value = code?.takeIf { CodeImages.isBarcode(it.format) }?.text
                if (value != null && value.length in 1..32 && value.all { it in '0'..'9' }) {
                    query = value
                    online = null
                    if (onOnlineChoose != null && products.orEmpty().none { sameBarcode(it.barcode, value) } && !looking) {
                        looking = true
                        try { online = value to OpenFoodFactsLookup.search(value) } finally { looking = false }
                    }
                } else imageError = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                imageError = true
            } finally { readingImage = false }
        }
    }
    NutritionField(stringResource(R.string.nutrition_search), query, onChange = { query = it.take(120) })
    PillButton(stringResource(R.string.nutrition_barcode_image), {
        barcodePhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }, Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = !readingImage, icon = R.drawable.ic_image)
    if (imageError) Text(stringResource(R.string.nutrition_barcode_image_error), color = Omb.colors.error, style = Omb.text.rowSub)
    if (products == null) {
        Text(stringResource(R.string.nutrition_loading), style = Omb.text.body)
        return
    }
    val term = query.trim()
    val matches = products.filter { it.name.contains(term, ignoreCase = true) || it.brand?.contains(term, ignoreCase = true) == true || it.barcode?.contains(term) == true || sameBarcode(it.barcode, term) }
    if (onOnlineChoose != null) {
        PillButton(stringResource(if (looking) R.string.nutrition_online_loading else R.string.nutrition_online_search), {
            if (!looking) {
                val submitted = term
                looking = true
                online = null
                scope.launch {
                    try { online = submitted to OpenFoodFactsLookup.search(submitted) } finally { looking = false }
                }
            }
        }, Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = !looking && term.length >= 2 &&
            matches.none { sameBarcode(it.barcode, term) })
        Text(stringResource(R.string.nutrition_online_privacy), style = Omb.text.meta, color = Omb.colors.textSecondary)
    }
    val shownSaved = matches.take(50).mapTo(mutableSetOf()) { it.id }
    for (product in matches.take(50)) {
        SavedFoodResult(product, onChoose)
    }
    if (matches.size > 50) Text(stringResource(R.string.nutrition_refine_search), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    val result = online?.takeIf { it.first == term }?.second
    if (matches.isEmpty() && result == null && !looking) Text(
        stringResource(R.string.nutrition_search_hint),
        style = Omb.text.rowSub, color = Omb.colors.textSecondary,
    )
    if (onOnlineChoose != null && result != null) {
        when (result) {
            FoodLookupResult.Busy -> Text(stringResource(R.string.nutrition_online_busy), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            FoodLookupResult.Unavailable -> Text(stringResource(R.string.nutrition_online_unavailable), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            is FoodLookupResult.Matches -> {
                if (result.foods.isEmpty()) Text(stringResource(R.string.nutrition_online_empty), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                for (draft in result.foods) {
                    val saved = products.firstOrNull {
                        (sameBarcode(it.barcode, draft.barcode)) ||
                            (draft.sourceId != null && it.catalogSource == draft.source.name && it.catalogSourceId == draft.sourceId)
                    }
                    if (saved != null) {
                        if (shownSaved.add(saved.id)) SavedFoodResult(saved, onChoose)
                        continue
                    }
                    val subtitle = if (draft.possibleVolume) stringResource(R.string.nutrition_online_volume)
                    else stringResource(R.string.nutrition_per100) + ": " + stringResource(
                        R.string.nutrition_amount_line,
                        draft.kcal?.let { fmt(it, 0) } ?: "—", draft.protein?.let { fmt(it) } ?: "—",
                        draft.fat?.let { fmt(it) } ?: "—", draft.carbs?.let { fmt(it) } ?: "—",
                    )
                    ListRow(draft.name, listOfNotNull(listOfNotNull(draft.brand, draft.barcode).distinct().joinToString(" · ").ifBlank { null }, subtitle).joinToString("\n"), modifier = Modifier.clip(OmbShapes.inner).background(Omb.colors.surfaceContainer),
                        onClick = { onOnlineChoose(draft) }, trailing = {
                            Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Omb.colors.textSecondary)
                        })
                }
            }
        }
    }
}

@Composable
private fun SavedFoodResult(product: FoodProduct, onChoose: (FoodProduct) -> Unit) {
    ListRow(
        product.name,
        listOfNotNull(listOfNotNull(product.brand, product.barcode).distinct().joinToString(" · ").ifBlank { null }, stringResource(R.string.nutrition_per100) + ": " + amountLine(product.facts.per100)).joinToString("\n"),
        modifier = Modifier.clip(OmbShapes.inner).background(Omb.colors.surfaceContainer),
        onClick = { onChoose(product) },
        trailing = { Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Omb.colors.textSecondary) },
    )
}

@Composable
private fun PortionSheet(name: String, facts: FoodFacts, initialGrams: Double, initialMeal: Meal, busy: Boolean,
    failed: Boolean, onDismiss: () -> Unit, onSave: (Double, Meal) -> Unit, onRemove: (() -> Unit)? = null,
    maxUnits: Long? = null, returnsToBatch: Boolean = false) {
    var grams by remember { mutableStateOf(input(initialGrams)) }
    var meal by remember { mutableStateOf(initialMeal) }
    var remove by remember { mutableStateOf(false) }
    val parsed = number(grams)?.takeIf { value ->
        runCatching {
            validGrams(value)
            maxUnits == null || BatchMass.units(value) <= maxUnits
        }.getOrDefault(false)
    }
    OmbSheet(onDismiss) {
        Text(name, style = Omb.text.sheetTitle, color = Omb.colors.text)
        if (maxUnits != null) Text(stringResource(R.string.nutrition_batch_available, fmt(BatchMass.grams(maxUnits), 3)),
            style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        NutritionField(stringResource(R.string.nutrition_grams), grams, decimal = true, onChange = { grams = it })
        if (maxUnits != null && parsed == null && grams.isNotBlank())
            Text(stringResource(R.string.nutrition_batch_invalid_mass), style = Omb.text.rowSub, color = Omb.colors.error)
        if (parsed != null) Text(amountLine(facts.portion(parsed)), style = Omb.text.body, color = Omb.colors.text)
        Meal.entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { candidate ->
                    PillButton(mealLabel(candidate), { meal = candidate }, Modifier.weight(1f),
                        style = if (meal == candidate) PillStyle.FILLED else PillStyle.TONAL)
                }
            }
        }
        ErrorLine(failed)
        PillButton(stringResource(R.string.nutrition_save), { parsed?.let { onSave(it, meal) } },
            Modifier.fillMaxWidth(), enabled = parsed != null && !busy, large = true)
        if (onRemove != null) {
            if (remove) {
                Text(stringResource(if (returnsToBatch) R.string.nutrition_batch_delete_confirm else R.string.nutrition_delete_confirm), color = Omb.colors.textSecondary)
                PillButton(stringResource(R.string.nutrition_delete), onRemove,
                    Modifier.fillMaxWidth(), enabled = !busy, container = Omb.colors.error)
            } else PillButton(stringResource(R.string.nutrition_delete), { remove = true },
                Modifier.fillMaxWidth(), style = PillStyle.TEXT)
        }
    }
}

@Composable
internal fun ProductEditor(current: FoodProduct?, draft: CatalogFoodDraft?, busy: Boolean, failed: Boolean, dismiss: () -> Unit, save: (FoodProduct) -> Unit) {
    var name by remember { mutableStateOf((current?.name ?: draft?.name).orEmpty()) }
    var barcode by remember { mutableStateOf((current?.barcode ?: draft?.barcode).orEmpty()) }
    var brand by remember { mutableStateOf((current?.brand ?: draft?.brand).orEmpty()) }
    var kcal by remember { mutableStateOf((current?.facts?.per100?.kcal ?: draft?.kcal)?.let(::input).orEmpty()) }
    var protein by remember { mutableStateOf((current?.facts?.per100?.protein ?: draft?.protein)?.let(::input).orEmpty()) }
    var fat by remember { mutableStateOf((current?.facts?.per100?.fat ?: draft?.fat)?.let(::input).orEmpty()) }
    var carbs by remember { mutableStateOf((current?.facts?.per100?.carbs ?: draft?.carbs)?.let(::input).orEmpty()) }
    val originalBarcode = current?.barcode ?: draft?.barcode
    val originalName = current?.name ?: draft?.name
    val originalBrand = current?.brand ?: draft?.brand
    val selectedBarcode = barcode.ifBlank { null }
    // If the user changes product identity, keep the manually entered facts but don't misattribute them.
    val keepsIdentity = if (originalBarcode != null) sameBarcode(selectedBarcode, originalBarcode)
    else selectedBarcode == null && name.trim().equals(originalName?.trim(), ignoreCase = true) &&
        brand.trim().equals(originalBrand.orEmpty().trim(), ignoreCase = true)
    val parsed = runCatching {
        FoodProduct(current?.id ?: 0L, nutritionName(name), FoodFacts(Nutrients(
            requireNotNull(number(kcal)), requireNotNull(number(protein)),
            requireNotNull(number(fat)), requireNotNull(number(carbs)))), barcode.ifBlank { null },
            brand = brand.trim().ifBlank { null },
            catalogSource = (current?.catalogSource ?: draft?.source?.name).takeIf { keepsIdentity },
            catalogSourceId = (current?.catalogSourceId ?: draft?.sourceId?.take(160)).takeIf { keepsIdentity })
    }.getOrNull()
    OmbSheet(dismiss) {
        Text(stringResource(R.string.nutrition_product), style = Omb.text.sheetTitle, color = Omb.colors.text)
        if (draft != null) {
            Text(stringResource(when {
                draft.possibleVolume -> R.string.nutrition_online_volume_warning
                draft.barcode == null && draft.brand == null -> R.string.nutrition_reference_confirm
                else -> R.string.nutrition_online_confirm
            }),
                style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
        NutritionField(stringResource(R.string.nutrition_name), name, onChange = { name = it.take(120) })
        NutritionField(stringResource(R.string.nutrition_brand), brand, onChange = { brand = it.take(120) })
        NutritionField(stringResource(R.string.nutrition_barcode), barcode,
            keyboard = KeyboardType.Number, onChange = { barcode = it.filter(Char::isDigit).take(32) })
        Text(stringResource(R.string.nutrition_per100), style = Omb.text.cardTitle, color = Omb.colors.text)
        NutritionField(stringResource(R.string.nutrition_energy), kcal, decimal = true, onChange = { kcal = it })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NutritionField(stringResource(R.string.nutrition_protein), protein, Modifier.weight(1f), decimal = true, onChange = { protein = it })
            NutritionField(stringResource(R.string.nutrition_fat), fat, Modifier.weight(1f), decimal = true, onChange = { fat = it })
        }
        NutritionField(stringResource(R.string.nutrition_carbs), carbs, decimal = true, onChange = { carbs = it })
        ErrorLine(failed)
        PillButton(stringResource(R.string.nutrition_save), { parsed?.let(save) },
            Modifier.fillMaxWidth(), enabled = parsed != null && !busy, large = true)
    }
}

/** The shared Profile page embeds the same goal editor, rather than a nutrition profile. */
@Composable
internal fun NutritionTargetsSection(vm: NutritionViewModel = viewModel()) {
    val context by vm.profile.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val targets by vm.effectiveTargets.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val failed by vm.failed.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    val estimateAvailable = context.estimate(settings) != null
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.nutrition_title))
        RowGroup {
            row {
                ListRow(
                    stringResource(R.string.nutrition_goals),
                    subtitle = targets.kcal?.let { stringResource(R.string.nutrition_kcal_value, fmt(it, 0)) }
                        ?: stringResource(R.string.nutrition_goals_not_set),
                    onClick = { vm.clearError(); editing = true },
                    trailing = { Icon(painterResource(R.drawable.ic_edit), null, tint = Omb.colors.textSecondary) },
                )
            }
            row {
                val status = when {
                    settings.mode == NutritionGoalMode.MANUAL -> R.string.nutrition_mode_manual
                    estimateAvailable -> R.string.nutrition_mode_estimate
                    else -> R.string.nutrition_estimate_unavailable
                }
                ListRow(stringResource(status), subtitle = targets.waterMl?.let { stringResource(R.string.nutrition_water_goal, it) })
            }
        }
    }
    if (editing) TargetsEditor(settings, context, busy, failed, { if (!busy) editing = false }) {
        vm.saveSettings(it) { editing = false }
    }
}

@Composable
private fun TargetsEditor(current: NutritionSettings, context: NutritionProfileContext, busy: Boolean,
    failed: Boolean, dismiss: () -> Unit, save: (NutritionSettings) -> Unit) {
    var mode by remember { mutableStateOf(current.mode) }
    var kcal by remember { mutableStateOf(current.manual.kcal?.let(::input).orEmpty()) }
    var protein by remember { mutableStateOf(current.manual.protein?.let(::input).orEmpty()) }
    var fat by remember { mutableStateOf(current.manual.fat?.let(::input).orEmpty()) }
    var carbs by remember { mutableStateOf(current.manual.carbs?.let(::input).orEmpty()) }
    var water by remember { mutableStateOf(current.manual.waterMl?.toString().orEmpty()) }
    fun optional(text: String): Double? = if (text.isBlank()) null else requireNotNull(number(text))
    val parsed = runCatching {
        NutritionSettings(mode, NutritionTargets(optional(kcal), optional(protein), optional(fat),
            optional(carbs), if (water.isBlank()) null else requireNotNull(water.toIntOrNull())))
    }.getOrNull()
    val estimate = parsed?.let(context::estimate)
    OmbSheet(dismiss) {
        Text(stringResource(R.string.nutrition_goals), style = Omb.text.sheetTitle, color = Omb.colors.text)
        Text(stringResource(R.string.nutrition_goals_explain), style = Omb.text.body, color = Omb.colors.textSecondary)
        Segmented(listOf(NutritionGoalMode.MANUAL to stringResource(R.string.nutrition_mode_manual),
            NutritionGoalMode.ESTIMATED to stringResource(R.string.nutrition_mode_estimate)), mode, { mode = it })
        if (mode == NutritionGoalMode.ESTIMATED) {
            if (estimate != null) {
                Text(stringResource(R.string.nutrition_kcal_value, fmt(requireNotNull(estimate.kcal), 0)), style = Omb.text.figureL)
                Text(stringResource(R.string.nutrition_estimate_macros, fmt(requireNotNull(estimate.protein)),
                    fmt(requireNotNull(estimate.fat)), fmt(requireNotNull(estimate.carbs))), style = Omb.text.body)
            } else Text(stringResource(R.string.nutrition_estimate_unavailable), color = Omb.colors.error, style = Omb.text.body)
            Text(stringResource(R.string.nutrition_estimate_explain), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
        if (mode == NutritionGoalMode.MANUAL || estimate == null) {
            NutritionField(stringResource(R.string.nutrition_energy), kcal, decimal = true, onChange = { kcal = it })
            NutritionField(stringResource(R.string.nutrition_protein), protein, decimal = true, onChange = { protein = it })
            NutritionField(stringResource(R.string.nutrition_fat), fat, decimal = true, onChange = { fat = it })
            NutritionField(stringResource(R.string.nutrition_carbs), carbs, decimal = true, onChange = { carbs = it })
        }
        NutritionField(stringResource(R.string.nutrition_water_target), water, keyboard = KeyboardType.Number,
            onChange = { water = it.filter { ch -> ch in '0'..'9' }.take(5) })
        ErrorLine(failed)
        PillButton(stringResource(R.string.nutrition_save), { parsed?.let(save) }, Modifier.fillMaxWidth(),
            enabled = parsed != null && !busy, large = true)
    }
}

@Composable
private fun WaterCard(water: Int?, goal: Int?, busy: Boolean, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(OmbShapes.banner).background(Omb.colors.mintContainer).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.nutrition_water), style = Omb.text.cardTitle, color = Omb.colors.onMintContainer)
            Text(water?.let { stringResource(R.string.nutrition_water_ml, it) } ?: "—",
                style = Omb.text.figureM, color = Omb.colors.onMintContainer)
            if (goal != null) Text(stringResource(R.string.nutrition_water_goal, goal), style = Omb.text.rowSub, color = Omb.colors.onMintContainer)
        }
        PillButton("−250", { onChange(-250) }, style = PillStyle.TONAL, enabled = !busy && (water ?: 0) > 0)
        PillButton("+250", { onChange(250) }, style = PillStyle.TONAL, enabled = !busy && water != null && water < 20_000)
    }
}

@Composable
internal fun NutritionField(label: String, value: String, modifier: Modifier = Modifier.fillMaxWidth(),
    decimal: Boolean = false, keyboard: KeyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Text,
    onChange: (String) -> Unit) {
    OutlinedTextField(value, onValueChange = { text ->
        onChange(if (decimal) text.filter { it in '0'..'9' || it == '.' || it == ',' }.take(12) else text.take(120))
    }, modifier = modifier, singleLine = true, label = { Text(label, maxLines = 1) },
        textStyle = Omb.text.rowTitle.copy(color = Omb.colors.text), shape = OmbShapes.small,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard))
}

@Composable
internal fun ErrorLine(failed: Boolean) {
    if (failed) Text(stringResource(R.string.nutrition_save_failed), color = Omb.colors.error, style = Omb.text.rowSub)
}

@Composable
internal fun mealLabel(meal: Meal): String = stringResource(when (meal) {
    Meal.BREAKFAST -> R.string.nutrition_breakfast
    Meal.LUNCH -> R.string.nutrition_lunch
    Meal.DINNER -> R.string.nutrition_dinner
    Meal.SNACK -> R.string.nutrition_snack
})

@Composable
internal fun amountLine(amount: Nutrients): String = stringResource(R.string.nutrition_amount_line,
    fmt(amount.kcal, 0), fmt(amount.protein), fmt(amount.fat), fmt(amount.carbs))

internal fun fmt(value: Double, digits: Int = 1): String =
    NumberFormat.getNumberInstance(Locale.getDefault()).apply { maximumFractionDigits = digits }.format(value)

internal fun input(value: Double): String = java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
internal fun number(value: String): Double? = value.replace(',', '.').toDoubleOrNull()?.takeIf(Double::isFinite)
