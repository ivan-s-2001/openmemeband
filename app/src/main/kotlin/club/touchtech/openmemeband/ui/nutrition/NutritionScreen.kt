package club.touchtech.openmemeband.ui.nutrition

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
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
import club.touchtech.openmemeband.protocol.nutrition.asRecipeEstimate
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
import club.touchtech.openmemeband.ui.today.GoalRing
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface NutritionPanel {
    data class Pick(val meal: Meal?, val date: LocalDate, val barcode: Boolean = false, val query: MutableState<String> = mutableStateOf("")) : NutritionPanel
    data class PickBatch(val meal: Meal, val date: LocalDate) : NutritionPanel
    data class Portion(val food: FoodProduct, val meal: Meal, val date: LocalDate) : NutritionPanel
    data class CatalogPortion(val draft: CatalogFoodDraft, val food: FoodProduct, val meal: Meal, val date: LocalDate) : NutritionPanel
    data class Product(val meal: Meal?, val date: LocalDate, val existing: FoodProduct? = null,
        val draft: CatalogFoodDraft? = null) : NutritionPanel
    data class Entry(val entry: FoodEntry) : NutritionPanel
    data class Recipes(val meal: Meal?, val date: LocalDate) : NutritionPanel
    data class Recipe(val existing: RecipeTemplate?, val meal: Meal?, val date: LocalDate) : NutritionPanel
    data class RecipeDetails(val id: Long, val meal: Meal?, val date: LocalDate) : NutritionPanel
    data class Prepare(val template: RecipeTemplate, val meal: Meal?, val date: LocalDate) : NutritionPanel
    data class Batch(val id: Long, val date: LocalDate) : NutritionPanel
    data class BatchPortion(val id: Long, val meal: Meal, val date: LocalDate) : NutritionPanel
}

@Composable
fun NutritionScreen(initialDate: LocalDate? = null, asTab: Boolean = false, vm: NutritionViewModel = viewModel()) {
    val navigator = nav
    val flow: NutritionFlowViewModel = viewModel()
    LaunchedEffect(initialDate) {
        if (initialDate != null) {
            vm.selectDate(initialDate)
            flow.section = NutritionSection.DIARY
            if (asTab) navigator.consumeNutritionDate()
        }
    }
    val date by vm.date.collectAsStateWithLifecycle()
    val stored by vm.diary.collectAsStateWithLifecycle()
    val storedProducts by vm.products.collectAsStateWithLifecycle()
    val products = storedProducts?.filter { it.recipe == null }
    val recentIds by vm.recentProductIds.collectAsStateWithLifecycle()
    val templates by vm.templates.collectAsStateWithLifecycle()
    val batches by vm.batches.collectAsStateWithLifecycle()
    val activeBatches = batches.orEmpty().filter { it.remainingUnits > 0 }
    val targets by vm.targets.collectAsStateWithLifecycle()
    val water by vm.water.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val failed by vm.failed.collectAsStateWithLifecycle()
    val diary = stored?.takeIf { it.date == date }
    var quickMeal by remember { mutableStateOf<Meal?>(null) }

    fun begin(panel: NutritionPanel) {
        quickMeal = null
        vm.clearError()
        flow.open(panel)
        navigator.push(Route.NutritionFlow)
    }

    val content: LazyListScope.() -> Unit = {
        if (asTab) item {
            TabHeader(stringResource(R.string.nutrition_title)) {
                IconButton(onClick = { begin(NutritionPanel.Pick(null, date)) }) {
                    Icon(painterResource(R.drawable.ic_search), stringResource(R.string.nutrition_library), tint = Omb.colors.text)
                }
            }
        }
        item(key = "nutrition_section") {
            Segmented(
                listOf(
                    NutritionSection.DIARY to stringResource(R.string.nutrition_diary_tab),
                    NutritionSection.RECIPES to stringResource(R.string.nutrition_recipes),
                    NutritionSection.BATCHES to stringResource(R.string.nutrition_stock_tab),
                ), flow.section, { flow.section = it }, Modifier.fillMaxWidth(),
            )
        }
        when (flow.section) {
            NutritionSection.DIARY -> {
                item(key = "day") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { vm.shift(-1) }) {
                            Icon(painterResource(R.drawable.ic_chevron_left), stringResource(R.string.nutrition_previous_day), tint = Omb.colors.text)
                        }
                        Text(if (date == LocalDate.now()) stringResource(R.string.nutrition_today)
                        else date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
                            style = Omb.text.cardTitle, color = Omb.colors.text, textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f).clickable { vm.today() }.padding(vertical = 10.dp))
                        IconButton(onClick = { vm.shift(1) }, enabled = date < LocalDate.now()) {
                            Icon(painterResource(R.drawable.ic_chevron_right), stringResource(R.string.nutrition_next_day),
                                tint = if (date < LocalDate.now()) Omb.colors.text else Omb.colors.textSecondary.copy(alpha = .4f))
                        }
                    }
                }
                item(key = "energy") {
                    NutritionTodayCard(
                        diary?.total, targets, water, busy,
                        onTargets = { navigator.push(Route.SettingsSub(SettingsPage.PROFILE_NUTRITION)) },
                        onWater = vm::adjustWater,
                    )
                }
                if (failed) item { ErrorLine(true) }
                Meal.entries.forEach { meal ->
                    item(key = meal.name) {
                        MealCard(meal, diary, onAdd = { quickMeal = meal },
                            onEntry = { begin(NutritionPanel.Entry(it)) })
                    }
                }
            }
            NutritionSection.RECIPES -> {
                item(key = "new_recipe") {
                    PillButton(stringResource(R.string.nutrition_new_recipe), { begin(NutritionPanel.Recipe(null, null, date)) },
                        Modifier.fillMaxWidth(), icon = R.drawable.ic_add, large = true)
                }
                item(key = "recipes") {
                    RecipeCollection(
                        templates,
                        onOpen = { begin(NutritionPanel.RecipeDetails(it.id, null, date)) },
                        onPrepare = { begin(NutritionPanel.Prepare(it, null, date)) },
                    )
                }
            }
            NutritionSection.BATCHES -> {
                item(key = "prepare") {
                    PillButton(stringResource(R.string.nutrition_prepare_from_recipe), { begin(NutritionPanel.Recipes(null, date)) },
                        Modifier.fillMaxWidth(), icon = R.drawable.ic_add, large = true)
                }
                item(key = "batches") {
                    BatchCollection(activeBatches, loaded = batches != null) { begin(NutritionPanel.Batch(it.id, date)) }
                }
            }
        }
    }
    if (asTab) TabScreen(content = content)
    else PushedScreen(stringResource(R.string.nutrition_title), onBack = { navigator.back() }, content = content)

    quickMeal?.let { meal ->
        val recent = recentIds.mapNotNull { id -> products?.firstOrNull { it.id == id } }.take(5)
        MealQuickSheet(
            meal, recent, activeBatches.size,
            onDismiss = { quickMeal = null },
            onSearch = { begin(NutritionPanel.Pick(meal, date)) },
            onBarcode = { begin(NutritionPanel.Pick(meal, date, barcode = true)) },
            onBatch = { begin(NutritionPanel.PickBatch(meal, date)) },
            onNewFood = { begin(NutritionPanel.Product(meal, date)) },
            onRecent = { begin(NutritionPanel.Portion(it, meal, date)) },
        )
    }
}

@Composable
private fun MealQuickSheet(
    meal: Meal,
    recent: List<FoodProduct>,
    batches: Int,
    onDismiss: () -> Unit,
    onSearch: () -> Unit,
    onBarcode: () -> Unit,
    onBatch: () -> Unit,
    onNewFood: () -> Unit,
    onRecent: (FoodProduct) -> Unit,
) {
    val c = Omb.colors
    OmbSheet(onDismiss) {
        Text(stringResource(R.string.nutrition_add_to_meal, mealLabel(meal)), style = Omb.text.sheetTitle, color = c.text)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickActionTile(R.drawable.ic_search, stringResource(R.string.nutrition_quick_search), c.primaryContainer, c.onPrimaryContainer, Modifier.weight(1f), onSearch)
                QuickActionTile(R.drawable.ic_qr_code, stringResource(R.string.nutrition_barcode), c.mintContainer, c.onMintContainer, Modifier.weight(1f), onBarcode)
            }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickActionTile(R.drawable.ic_restaurant, stringResource(R.string.nutrition_batches), c.sunContainer, c.onSunContainer, Modifier.weight(1f), onBatch,
                    if (batches > 0) stringResource(R.string.nutrition_ready_count, batches) else null)
                QuickActionTile(R.drawable.ic_add, stringResource(R.string.nutrition_new_food), c.roseContainer, c.onRoseContainer, Modifier.weight(1f), onNewFood)
            }
        }
        if (recent.isNotEmpty()) {
            SectionTitle(stringResource(R.string.nutrition_recent))
            RowGroup {
                for (product in recent) row {
                    ListRow(product.name, listOfNotNull(product.brand, stringResource(R.string.nutrition_per100_value, fmt(product.facts.per100.kcal, 0))).joinToString(" · "),
                        onClick = { onRecent(product) }, trailing = {
                            Icon(painterResource(R.drawable.ic_add), null, tint = c.primary)
                        })
                }
            }
        }
    }
}

@Composable
private fun QuickActionTile(@DrawableRes icon: Int, title: String, container: Color, foreground: Color, modifier: Modifier, onClick: () -> Unit, detail: String? = null) {
    Column(modifier.fillMaxHeight().clip(OmbShapes.tile).background(container).clickable(role = Role.Button, onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(painterResource(icon), null, tint = foreground, modifier = Modifier.size(24.dp))
        Text(title, style = Omb.text.cardTitle, color = foreground)
        if (detail != null) Text(detail, style = Omb.text.meta, color = foreground)
    }
}

/** Real pushed navigation for all detailed food work. Only the quick meal choice is a bottom sheet. */
@Composable
fun NutritionFlowScreen(vm: NutritionViewModel = viewModel()) {
    val navigator = nav
    val flow: NutritionFlowViewModel = viewModel()
    val storedProducts by vm.products.collectAsStateWithLifecycle()
    val products = storedProducts?.filter { it.recipe == null }
    val templates by vm.templates.collectAsStateWithLifecycle()
    val batches by vm.batches.collectAsStateWithLifecycle()
    val activeBatches = batches.orEmpty().filter { it.remainingUnits > 0 }
    val busy by vm.busy.collectAsStateWithLifecycle()
    val failed by vm.failed.collectAsStateWithLifecycle()
    fun close() {
        if (navigator.top == Route.NutritionFlow) navigator.back()
        else flow.clear()
    }
    fun back() {
        if (!busy) {
            vm.clearError()
            if (!flow.back()) close()
        }
    }
    fun backAfterSave() { if (!flow.back()) close() }
    fun push(panel: NutritionPanel) { vm.clearError(); flow.push(panel) }
    fun replace(panel: NutritionPanel) { vm.clearError(); flow.replace(panel) }

    // The full page itself intercepts back; abandoning the route never retains an old meal.
    DisposableEffect(Unit) { onDispose { if (navigator.top != Route.NutritionFlow) flow.clear() } }

    when (val current = flow.current) {
        null -> Unit
        is NutritionPanel.Pick -> NutritionPage(
            stringResource(if (current.meal == null) R.string.nutrition_library else R.string.nutrition_add_food), ::back,
            subtitle = current.meal?.let { mealLabel(it) },
        ) {
            ProductList(products, onChoose = {
                if (current.meal == null) push(NutritionPanel.Product(null, current.date, it))
                else push(NutritionPanel.Portion(it, current.meal, current.date))
            }, onOnlineChoose = { draft ->
                val existing = draft.barcode?.let { code -> products.orEmpty().firstOrNull { sameBarcode(it.barcode, code) } }
                val complete = draft.completeFood()
                when {
                    existing != null && current.meal != null -> push(NutritionPanel.Portion(existing, current.meal, current.date))
                    current.meal != null && complete != null -> push(NutritionPanel.CatalogPortion(draft, complete, current.meal, current.date))
                    else -> push(NutritionPanel.Product(current.meal, current.date, existing = existing, draft = draft.takeIf { existing == null }))
                }
            }, barcodeMode = current.barcode, savedQuery = current.query)
            PillButton(stringResource(R.string.nutrition_new_food), { push(NutritionPanel.Product(current.meal, current.date)) },
                Modifier.fillMaxWidth(), icon = R.drawable.ic_add, style = PillStyle.TONAL)
        }
        is NutritionPanel.PickBatch -> NutritionPage(stringResource(R.string.nutrition_batches), ::back, mealLabel(current.meal)) {
            BatchCollection(activeBatches, loaded = batches != null) {
                push(NutritionPanel.BatchPortion(it.id, current.meal, current.date))
            }
            PillButton(stringResource(R.string.nutrition_prepare_from_recipe), { push(NutritionPanel.Recipes(current.meal, current.date)) },
                Modifier.fillMaxWidth(), icon = R.drawable.ic_add, large = true)
        }
        is NutritionPanel.Portion -> PortionSheet(current.food.name, current.food.facts, 100.0, current.meal, busy, failed, ::back,
            onSave = { grams, meal -> vm.log(current.food, current.date, meal, grams) { flow.section = NutritionSection.DIARY; close() } })
        is NutritionPanel.CatalogPortion -> PortionSheet(
            current.food.name, current.food.facts, 100.0, current.meal, busy, failed, ::back,
            onSave = { grams, meal -> vm.saveAndLog(current.food, current.date, meal, grams) { flow.section = NutritionSection.DIARY; close() } },
            productBrand = current.food.brand,
            onEditDetails = { replace(NutritionPanel.Product(current.meal, current.date, draft = current.draft)) },
        )
        is NutritionPanel.Product -> ProductEditor(current.existing, current.draft, busy, failed, ::back) { food ->
            vm.saveFood(food) { saved ->
                if (current.meal == null) backAfterSave()
                else replace(NutritionPanel.Portion(saved, current.meal, current.date))
            }
        }
        is NutritionPanel.Recipes -> NutritionPage(stringResource(R.string.nutrition_recipes), ::back) {
            PillButton(stringResource(R.string.nutrition_new_recipe), { push(NutritionPanel.Recipe(null, current.meal, current.date)) },
                Modifier.fillMaxWidth(), icon = R.drawable.ic_add, large = true)
            RecipeCollection(templates, onOpen = { push(NutritionPanel.RecipeDetails(it.id, current.meal, current.date)) },
                onPrepare = { push(NutritionPanel.Prepare(it, current.meal, current.date)) })
        }
        is NutritionPanel.RecipeDetails -> {
            val template = templates?.firstOrNull { it.id == current.id }
            if (template != null) RecipeDetailsPage(template, ::back,
                onEdit = { push(NutritionPanel.Recipe(template, current.meal, current.date)) },
                onPrepare = { push(NutritionPanel.Prepare(template, current.meal, current.date)) })
            else NutritionPage(stringResource(R.string.nutrition_recipe), ::back) { Text(stringResource(R.string.nutrition_loading)) }
        }
        is NutritionPanel.Recipe -> RecipeTemplateEditor(current.existing, products, busy, failed, dismiss = ::back,
            save = { template ->
                vm.saveRecipe(template) { saved ->
                    if (current.existing == null) {
                        replace(NutritionPanel.RecipeDetails(saved.id, current.meal, current.date))
                    } else backAfterSave()
                }
            })
        is NutritionPanel.Prepare -> PreparationEditor(current.template, products, busy, failed, dismiss = ::back,
            clearError = vm::clearError, saveProduct = vm::saveFood,
            save = { draft ->
                vm.prepare(draft) { batch ->
                    if (current.meal == null) flow.section = NutritionSection.BATCHES
                    flow.open(NutritionPanel.Batch(batch.id, current.date))
                    if (current.meal != null) flow.push(NutritionPanel.BatchPortion(batch.id, current.meal, current.date))
                }
            })
        is NutritionPanel.Batch -> {
            val batch = batches?.firstOrNull { it.id == current.id }
            if (batch != null) {
                val ingredientsFlow = remember(batch.id) { vm.batchIngredients(batch.id) }
                val ingredients by ingredientsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
                BatchDetails(batch, ingredients, busy, failed, ::back,
                    onLog = { meal -> push(NutritionPanel.BatchPortion(batch.id, meal, current.date)) },
                    consume = { grams -> vm.consumeBatch(batch.id, grams) { } },
                    finish = { vm.finishBatch(batch.id) { } })
            } else NutritionPage(stringResource(R.string.nutrition_batches), ::back) { Text(stringResource(R.string.nutrition_loading)) }
        }
        is NutritionPanel.BatchPortion -> {
            val batch = batches?.firstOrNull { it.id == current.id }
            if (batch != null && batch.remainingUnits > 0) PortionSheet(batch.name, batch.facts, minOf(100.0, batch.remainingGrams), current.meal, busy, failed,
                ::back, onSave = { grams, meal -> vm.logBatch(batch.id, current.date, meal, grams) { flow.section = NutritionSection.DIARY; close() } },
                maxUnits = batch.remainingUnits)
            else NutritionPage(stringResource(R.string.nutrition_batches), ::back) { Text(stringResource(R.string.nutrition_batch_finished)) }
        }
        is NutritionPanel.Entry -> {
            val batch = current.entry.batchId?.let { id -> batches?.firstOrNull { it.id == id } }
            val limit = if (current.entry.batchId != null) batch?.let {
                it.remainingUnits + BatchMass.units(current.entry.grams)
            } ?: 0L else null
            PortionSheet(current.entry.name, current.entry.facts, current.entry.grams, current.entry.meal,
                busy, failed, ::back, onSave = { grams, meal -> vm.edit(current.entry, grams, meal) { close() } },
                onRemove = { vm.remove(current.entry) { close() } }, maxUnits = limit, returnsToBatch = current.entry.batchId != null)
        }
    }
}

/** One compact daily overview. No second stack of colourful cards above the meals. */
@Composable
private fun NutritionTodayCard(
    total: Nutrients?,
    targets: NutritionTargets,
    water: Int?,
    busy: Boolean,
    onTargets: () -> Unit,
    onWater: (Int) -> Unit,
) {
    val c = Omb.colors
    Column(
        Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(painterResource(R.drawable.ic_restaurant), null, Modifier.size(18.dp), tint = c.primary)
                    Text(stringResource(R.string.nutrition_intake_kcal), style = Omb.text.tileLabel, color = c.text)
                }
                Text(total?.kcal?.let { fmt(it, 0) } ?: "—", style = Omb.text.figureXL, color = c.text, maxLines = 1)
                targets.kcal?.let {
                    Text(stringResource(R.string.nutrition_goal_value, stringResource(R.string.nutrition_kcal_value, fmt(it, 0))),
                        style = Omb.text.meta, color = c.textSecondary)
                }
                PillButton(stringResource(R.string.nutrition_goals), onTargets, style = PillStyle.TONAL)
            }
            Box(Modifier.size(80.dp), contentAlignment = Alignment.Center) {
                val goal = targets.kcal
                if (goal != null && goal > 0) {
                    val progress = total?.kcal?.div(goal)
                    GoalRing(progress?.coerceIn(0.0, 1.0)?.toFloat() ?: 0f, c.primary.copy(alpha = .14f), c.primary, diameter = 80.dp)
                    Text(progress?.let { "${fmt(it * 100, 0)}%" } ?: "—", style = Omb.text.cardTitle, color = c.text)
                } else {
                    Icon(painterResource(R.drawable.ic_restaurant), null, Modifier.size(32.dp), tint = c.primary)
                }
            }
        }
        // Native metric typography, three quiet progress tracks instead of nested circles/cards.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Macro(stringResource(R.string.nutrition_protein), total?.protein, targets.protein, c.onRoseContainer, c.roseContainer, Modifier.weight(1f))
            Macro(stringResource(R.string.nutrition_fat), total?.fat, targets.fat, c.onSunContainer, c.sunContainer, Modifier.weight(1f))
            Macro(stringResource(R.string.nutrition_carbs), total?.carbs, targets.carbs, c.onMintContainer, c.mintContainer, Modifier.weight(1f))
        }
        WaterCard(water, targets.waterMl, busy, onWater)
    }
}

@Composable
private fun Macro(label: String, amount: Double?, target: Double?, accent: Color, track: Color, modifier: Modifier) {
    val c = Omb.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, style = Omb.text.meta, color = c.textSecondary)
        Text(amount?.let { stringResource(R.string.nutrition_grams_value, fmt(it, 0)) } ?: "—", style = Omb.text.cardTitle, color = c.text)
        if (target != null && target > 0) {
            val fraction = amount?.div(target)?.coerceIn(0.0, 1.0)?.toFloat() ?: 0f
            Box(Modifier.fillMaxWidth().height(6.dp).clip(OmbShapes.banner).background(track)) {
                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(accent))
            }
            Text(stringResource(R.string.nutrition_goal_value, stringResource(R.string.nutrition_grams_value, fmt(target, 0))),
                style = Omb.text.meta, color = c.textSecondary)
        }
    }
}

@Composable
private fun MealCard(meal: Meal, diary: NutritionDay?, onAdd: () -> Unit, onEntry: (FoodEntry) -> Unit) {
    val c = Omb.colors
    val icon = when (meal) {
        Meal.BREAKFAST -> R.drawable.ic_brightness_high
        Meal.LUNCH -> R.drawable.ic_restaurant
        Meal.DINNER -> R.drawable.ic_bedtime
        Meal.SNACK -> R.drawable.ic_local_fire
    }
    Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(painterResource(icon), null, tint = c.primary, modifier = Modifier.size(26.dp))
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

internal fun CatalogFoodDraft.completeFood(): FoodProduct? {
    val estimate = asRecipeEstimate() ?: return null
    return runCatching {
        FoodProduct(0L, name, estimate.facts, barcode,
            brand = brand, catalogSource = source.name, catalogSourceId = sourceId?.take(160))
    }.getOrNull()
}

internal fun sameBarcode(left: String?, right: String?): Boolean =
    left != null && right != null && lookupBarcodeKey(left) == lookupBarcodeKey(right)

@Composable
internal fun ProductList(products: List<FoodProduct>?, onChoose: (FoodProduct) -> Unit,
    onOnlineChoose: ((CatalogFoodDraft) -> Unit)? = null, initialQuery: String = "", barcodeMode: Boolean = false,
    savedQuery: MutableState<String>? = null) {
    val localQuery = remember(initialQuery) { mutableStateOf(initialQuery) }
    var query by (savedQuery ?: localQuery)
    var looking by remember { mutableStateOf(false) }
    var online by remember { mutableStateOf<Pair<String, FoodLookupResult>?>(OpenFoodFactsLookup.cachedSearch(query.trim())?.let { query.trim() to it }) }
    var requestId by remember { mutableIntStateOf(0) }
    var lookupJob by remember { mutableStateOf<Job?>(null) }
    var retrySeconds by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var imageError by remember { mutableStateOf(false) }
    var readingImage by remember { mutableStateOf(false) }
    var scannerOpen by rememberSaveable(barcodeMode) { mutableStateOf(barcodeMode && query.isBlank()) }
    BackHandler(enabled = scannerOpen) { scannerOpen = false }

    fun changeQuery(value: String) {
        scannerOpen = false
        if (query == value) return
        query = value
        requestId++
        lookupJob?.cancel()
        looking = false
        retrySeconds = 0
        online = OpenFoodFactsLookup.cachedSearch(value.trim())?.let { value.trim() to it }
    }

    fun submit(value: String = query) {
        val term = value.trim()
        if (term.length < 2 || onOnlineChoose == null) return
        scannerOpen = false
        // Saved products already match this exact barcode, so no remote duplicate is needed.
        if (products.orEmpty().any { sameBarcode(it.barcode, term) }) return
        lookupJob?.cancel()
        val id = ++requestId
        looking = true
        retrySeconds = 0
        online = OpenFoodFactsLookup.cachedSearch(term)?.let { term to it }
        lookupJob = scope.launch {
            try {
                suspend fun fetch(): FoodLookupResult = OpenFoodFactsLookup.search(term) { partial ->
                    if (requestId == id && query.trim() == term) online = term to partial
                }
                var answer = fetch()
                // A genuine provider wait is different from local contention. Keep the screen
                // responsive and make one cancellable retry, without exceeding the provider quota.
                if (answer is FoodLookupResult.Throttled && answer.retryAfterMs <= 65_000L) {
                    var ms = answer.retryAfterMs
                    while (ms > 0) {
                        retrySeconds = ((ms + 999L) / 1000L).toInt()
                        val slice = minOf(ms, 1_000L)
                        delay(slice)
                        ms -= slice
                    }
                    retrySeconds = 0
                    answer = fetch()
                }
                if (requestId == id && query.trim() == term) online = term to answer
            } finally {
                if (requestId == id) { looking = false; retrySeconds = 0 }
            }
        }
    }

    fun acceptBarcode(value: String) {
        // Stop the live session first; a queued camera callback cannot submit twice.
        scannerOpen = false
        val alreadyRequested = sameBarcode(query, value) && looking
        if (!alreadyRequested) {
            changeQuery(value)
            submit(value)
        }
    }

    fun decodePhoto(uri: android.net.Uri) {
        scannerOpen = false
        val photoRequest = ++requestId
        lookupJob?.cancel()
        looking = false
        retrySeconds = 0
        readingImage = true
        imageError = false
        scope.launch {
            try {
                val code = withContext(Dispatchers.IO) { CodeImages.read(context, uri) }
                val value = code?.takeIf { CodeImages.isBarcode(it.format) }?.let {
                    if (it.format == "UPC_E") expandUpce(it.text) else it.text
                }
                // Typing or starting another search while decoding invalidates this photo.
                if (requestId == photoRequest) {
                    if (value != null && value.length in 1..32 && value.all { it in '0'..'9' }) acceptBarcode(value)
                    else imageError = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (requestId == photoRequest) imageError = true
            } finally { readingImage = false }
        }
    }
    val barcodePhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) decodePhoto(uri)
    }
    fun choosePhoto() {
        if (readingImage) return
        scannerOpen = false
        barcodePhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    fun openScanner() {
        if (readingImage || scannerOpen) return
        focusManager.clearFocus()
        keyboard?.hide()
        imageError = false
        scannerOpen = true
    }
    if (scannerOpen) {
        LiveBarcodeScanner(
            onResult = { value -> if (scannerOpen) acceptBarcode(value) },
            onDismiss = { scannerOpen = false },
            onPhoto = ::choosePhoto,
        )
    }
    // Tapping an ingredient opens a search already seeded with its abstract name.
    // Free typing never sends requests on each keystroke.
    LaunchedEffect(initialQuery) { if (initialQuery.isNotBlank()) submit(initialQuery) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        NutritionField(
            stringResource(if (barcodeMode) R.string.nutrition_barcode else R.string.nutrition_search), query,
            Modifier.weight(1f), keyboard = if (barcodeMode) KeyboardType.Number else KeyboardType.Text,
            onSubmit = { submit() },
            onChange = { value -> changeQuery(if (barcodeMode) value.filter(Char::isDigit).take(32) else value.take(120)) },
        )
        IconButton(onClick = { submit() }, enabled = !looking && query.trim().length >= 2 && onOnlineChoose != null) {
            Icon(painterResource(R.drawable.ic_search), stringResource(R.string.nutrition_online_search), tint = Omb.colors.primary)
        }
        if (barcodeMode) {
            IconButton(onClick = ::choosePhoto, enabled = !readingImage && !scannerOpen) {
                Icon(painterResource(R.drawable.ic_image), stringResource(R.string.nutrition_barcode_image), tint = Omb.colors.primary)
            }
        } else {
            IconButton(onClick = ::openScanner, enabled = !readingImage && !scannerOpen) {
                Icon(painterResource(R.drawable.ic_qr_code), stringResource(R.string.nutrition_scan_camera), tint = Omb.colors.primary)
            }
        }
    }
    if (barcodeMode && !scannerOpen) {
        PillButton(stringResource(R.string.nutrition_scan_camera), ::openScanner, Modifier.fillMaxWidth(),
            icon = R.drawable.ic_qr_code, style = PillStyle.TONAL, enabled = !readingImage)
        Text(stringResource(R.string.nutrition_barcode_help), style = Omb.text.meta, color = Omb.colors.textSecondary)
    }
    if (imageError) Text(stringResource(R.string.nutrition_barcode_image_error), color = Omb.colors.error, style = Omb.text.rowSub)
    if (scannerOpen) return
    if (products == null) {
        Text(stringResource(R.string.nutrition_loading), style = Omb.text.body)
        return
    }
    val term = query.trim()
    val words = term.lowercase(Locale.ROOT).replace('ё', 'е').split(Regex("""\s+""")).filter(String::isNotBlank)
    val matches = products.filter { product ->
        val searchText = listOfNotNull(product.name, product.brand, product.barcode).joinToString(" ").lowercase(Locale.ROOT).replace('ё', 'е')
        sameBarcode(product.barcode, term) || words.all(searchText::contains)
    }
    if (looking) Text(
        if (retrySeconds > 0) stringResource(R.string.nutrition_retry_countdown, retrySeconds) else stringResource(R.string.nutrition_online_loading),
        style = Omb.text.rowSub, color = Omb.colors.textSecondary,
    )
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
            FoodLookupResult.Busy -> if (!looking) Text(stringResource(R.string.nutrition_online_busy), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            is FoodLookupResult.Throttled -> if (!looking && matches.isEmpty()) Text(
                stringResource(R.string.nutrition_retry_later, ((result.retryAfterMs + 999L) / 1_000L).coerceAtLeast(1L).toInt()),
                style = Omb.text.rowSub, color = Omb.colors.textSecondary,
            )
            FoodLookupResult.Unavailable -> if (!looking && matches.isEmpty()) Text(stringResource(R.string.nutrition_online_unavailable), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            is FoodLookupResult.Matches -> {
                if (result.foods.isEmpty() && matches.isEmpty() && !looking) Text(stringResource(if (result.incomplete) R.string.nutrition_online_unavailable else R.string.nutrition_online_empty),
                    style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                for (draft in result.foods) {
                    val saved = products.firstOrNull {
                        sameBarcode(it.barcode, draft.barcode) ||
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
    maxUnits: Long? = null, returnsToBatch: Boolean = false,
    productBrand: String? = null, onEditDetails: (() -> Unit)? = null) {
    var grams by remember { mutableStateOf(input(initialGrams)) }
    var meal by remember { mutableStateOf(initialMeal) }
    var remove by remember { mutableStateOf(false) }
    val parsed = number(grams)?.takeIf { value ->
        runCatching {
            validGrams(value)
            maxUnits == null || BatchMass.units(value) <= maxUnits
        }.getOrDefault(false)
    }
    NutritionPage(name, onDismiss, mealLabel(meal)) {
        if (productBrand != null) Text(productBrand, style = Omb.text.rowTitle, color = Omb.colors.textSecondary)
        if (onEditDetails != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.nutrition_per100) + ": " + amountLine(facts.per100),
                    style = Omb.text.rowSub, color = Omb.colors.textSecondary, modifier = Modifier.weight(1f))
                PillButton(stringResource(R.string.nutrition_change_meal), onEditDetails, style = PillStyle.TEXT)
            }
        }
        if (maxUnits != null) Text(stringResource(R.string.nutrition_batch_available, fmt(BatchMass.grams(maxUnits), 3)),
            style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        NutritionField(stringResource(R.string.nutrition_grams), grams, decimal = true, onChange = { grams = it })
        if (maxUnits != null && parsed == null && grams.isNotBlank())
            Text(stringResource(R.string.nutrition_batch_invalid_mass), style = Omb.text.rowSub, color = Omb.colors.error)
        if (parsed != null) Text(amountLine(facts.portion(parsed)), style = Omb.text.body, color = Omb.colors.text)
        var changeMeal by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(mealLabel(meal), style = Omb.text.cardTitle, color = Omb.colors.text, modifier = Modifier.weight(1f))
            PillButton(stringResource(R.string.nutrition_change_meal), { changeMeal = !changeMeal }, style = PillStyle.TEXT)
        }
        if (changeMeal) Meal.entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { candidate ->
                    PillButton(mealLabel(candidate), { meal = candidate; changeMeal = false }, Modifier.weight(1f),
                        style = if (meal == candidate) PillStyle.FILLED else PillStyle.TONAL)
                }
            }
        }
        ErrorLine(failed)
        PillButton(stringResource(if (onRemove == null) R.string.nutrition_add else R.string.nutrition_save), { parsed?.let { onSave(it, meal) } },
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
    NutritionPage(stringResource(if (current == null && draft == null) R.string.nutrition_new_food else R.string.nutrition_product), dismiss) {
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
    val c = Omb.colors
    Row(
        Modifier.fillMaxWidth().clip(OmbShapes.inner).background(c.surface).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
            if (goal != null && goal > 0) {
                GoalRing(((water ?: 0).toFloat() / goal).coerceIn(0f, 1f),
                    c.primary.copy(alpha = .14f), c.primary, diameter = 38.dp)
            }
            Icon(painterResource(R.drawable.ic_water_drop), null, tint = c.primary, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.nutrition_water), style = Omb.text.meta, color = c.textSecondary)
            Text(water?.let { stringResource(R.string.nutrition_water_ml, it) } ?: "—",
                style = Omb.text.cardTitle, color = c.text)
            if (goal != null) Text(stringResource(R.string.nutrition_water_goal, goal), style = Omb.text.meta, color = c.textSecondary)
        }
        PillButton("−250", { onChange(-250) }, style = PillStyle.TONAL, container = c.surfaceContainer,
            enabled = !busy && (water ?: 0) > 0)
        PillButton("+250", { onChange(250) }, enabled = !busy && water != null && water < 20_000)
    }
}

@Composable
internal fun NutritionField(label: String, value: String, modifier: Modifier = Modifier.fillMaxWidth(),
    decimal: Boolean = false, keyboard: KeyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Text,
    onSubmit: (() -> Unit)? = null, onChange: (String) -> Unit) {
    OutlinedTextField(value, onValueChange = { text ->
        onChange(if (decimal) text.filter { it in '0'..'9' || it == '.' || it == ',' }.take(12) else text.take(120))
    }, modifier = modifier, singleLine = true, label = { Text(label, maxLines = 1) },
        textStyle = Omb.text.rowTitle.copy(color = Omb.colors.text), shape = OmbShapes.small,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = if (onSubmit != null) ImeAction.Search else ImeAction.Default),
        keyboardActions = KeyboardActions(onSearch = { onSubmit?.invoke() }))
}

@Composable
internal fun ErrorLine(failed: Boolean) {
    if (failed) Text(stringResource(R.string.nutrition_save_failed), color = Omb.colors.error, style = Omb.text.rowSub)
}

internal fun defaultMeal(now: LocalTime = LocalTime.now()): Meal = when (now.hour) {
    in 5..10 -> Meal.BREAKFAST
    in 11..15 -> Meal.LUNCH
    in 17..21 -> Meal.DINNER
    else -> Meal.SNACK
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
