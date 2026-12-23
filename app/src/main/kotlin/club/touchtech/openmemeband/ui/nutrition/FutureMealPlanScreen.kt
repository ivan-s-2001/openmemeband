package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.PortionMeasure
import club.touchtech.openmemeband.health.ProductPreferences
import club.touchtech.openmemeband.health.confirmFutureBatch
import club.touchtech.openmemeband.health.confirmFutureProduct
import club.touchtech.openmemeband.health.futureMealPlan
import club.touchtech.openmemeband.health.futureMealWeek
import club.touchtech.openmemeband.health.removeFutureMeal
import club.touchtech.openmemeband.health.saveFutureMeal
import club.touchtech.openmemeband.protocol.nutrition.CatalogFoodDraft
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.MealPlan
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import club.touchtech.openmemeband.protocol.nutrition.PlannedFoodKind
import club.touchtech.openmemeband.protocol.nutrition.PlannedMealFood
import club.touchtech.openmemeband.protocol.nutrition.PlannedNutritionSummary
import club.touchtech.openmemeband.protocol.nutrition.PreparedDish
import club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate
import club.touchtech.openmemeband.protocol.nutrition.planningWeek
import club.touchtech.openmemeband.protocol.nutrition.weeklyShopping
import club.touchtech.openmemeband.ui.components.DeleteButton
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbDialog
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.Segmented
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.DayStripRow
import club.touchtech.openmemeband.ui.today.dateRange
import club.touchtech.openmemeband.ui.today.dayName
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface FuturePlannerPage {
    data object Overview : FuturePlannerPage
    data object Shopping : FuturePlannerPage
    data class Pick(val meal: Meal) : FuturePlannerPage
    data class Edit(val item: PlannedMealFood, val new: Boolean, val draft: CatalogFoodDraft? = null) : FuturePlannerPage
    data class PickActual(val item: PlannedMealFood) : FuturePlannerPage
    data class Confirm(val item: PlannedMealFood, val batch: PreparedDish? = null) : FuturePlannerPage
}

/** Root food screen opens this single optional flow, never including future items in real totals. */
@Composable
internal fun FutureMealPlanScreen(
    initialDate: LocalDate, products: List<FoodProduct>?, recentIds: List<Long>,
    recipes: List<RecipeTemplate>?, batches: List<PreparedDish>?, mealPlan: MealPlan,
    targets: NutritionTargets, preferences: Map<Long, ProductPreferences>, onBack: () -> Unit, onPrepareRecipe: (RecipeTemplate) -> Unit,
) {
    val context = LocalContext.current
    val store = remember(context) { HealthStore.get(context) }
    val today = LocalDate.now()
    val tomorrow = today.plusDays(1)
    val dates = remember(today) { planningWeek(today) }
    // When today's diary is selected the action starts as a tomorrow planner; prior dates
    // are available for real confirmations without changing the existing diary date selector.
    var selected by remember(initialDate) { mutableStateOf(if (initialDate < today) initialDate else tomorrow) }
    var initialized by remember(initialDate, today) { mutableStateOf(initialDate < today) }
    LaunchedEffect(initialDate, today) {
        if (!initialized) {
            val existing = withContext(Dispatchers.IO) { store.futureMealPlan(today) }
            if (existing.isNotEmpty()) selected = today
            initialized = true
        }
    }
    var page by remember { mutableStateOf<FuturePlannerPage>(FuturePlannerPage.Overview) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val planDate = selected
    val weekFlow = remember(store, today) { store.changes.map { store.futureMealWeek(today) }.flowOn(Dispatchers.IO) }
    val weekItems by weekFlow.collectAsStateWithLifecycle(initialValue = null)
    val pastFlow = remember(store, planDate, today) {
        store.changes.map {
            if (planDate < today) store.futureMealPlan(planDate) else null
        }.flowOn(Dispatchers.IO)
    }
    val pastItems by pastFlow.collectAsStateWithLifecycle(initialValue = null)
    val items = if (planDate < today) pastItems?.takeIf { list -> list.all { it.day == planDate } }
    else weekItems?.takeIf { list -> list.all { it.day in dates } }?.filter { it.day == planDate }
    val shopping = remember(today, weekItems, recipes, batches) {
        if (weekItems == null || recipes == null || batches == null) null
        else weeklyShopping(today, weekItems.orEmpty(), recipes, batches)
    }

    fun move(next: FuturePlannerPage) {
        if (!busy) {
            failed = false
            page = next
        }
    }

    fun back() {
        if (busy) return
        when (val current = page) {
            FuturePlannerPage.Overview -> onBack()
            FuturePlannerPage.Shopping -> move(FuturePlannerPage.Overview)
            is FuturePlannerPage.Edit -> move(if (current.new) FuturePlannerPage.Pick(current.item.meal) else FuturePlannerPage.Overview)
            is FuturePlannerPage.Confirm -> move(if (current.batch != null) FuturePlannerPage.PickActual(current.item) else FuturePlannerPage.Edit(current.item, false))
            is FuturePlannerPage.PickActual -> move(FuturePlannerPage.Edit(current.item, false))
            is FuturePlannerPage.Pick -> move(FuturePlannerPage.Overview)
        }
    }

    fun mutate(action: () -> Unit) {
        if (busy) return
        busy = true
        failed = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                page = FuturePlannerPage.Overview
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally { busy = false }
        }
    }

    when (val current = page) {
        FuturePlannerPage.Overview -> NutritionPage(stringResource(R.string.future_meal_plan_title), ::back) {
            if (!initialized) {
                Text(stringResource(R.string.nutrition_loading), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                return@NutritionPage
            }
            if (initialDate < today) {
                PillButton(dayName(initialDate), { selected = initialDate },
                    style = if (selected == initialDate) PillStyle.FILLED else PillStyle.TONAL)
            }
            Text(dateRange(dates.first(), dates.last()), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            DayStripRow(dates, selected, { selected = it }, description = { day -> dayName(day) }, dots = { day, on ->
                val mark = weekItems?.any { it.day == day } == true
                listOf(if (mark) { if (on) Omb.colors.onPrimary else Omb.colors.primary } else if (on) Omb.colors.onPrimary.copy(alpha = .30f) else Omb.colors.primary.copy(alpha = .20f))
            })
            RowGroup {
                row {
                    NavRow(stringResource(R.string.weekly_shopping_title),
                        shopping?.let { stringResource(R.string.weekly_shopping_positions, it.needs.size) },
                        icon = R.drawable.ic_check, iconContainer = Omb.colors.roseContainer, iconContent = Omb.colors.onRoseContainer,
                        onClick = { move(FuturePlannerPage.Shopping) })
                }
            }
            Text(stringResource(R.string.future_meal_private_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            SectionTitle(dayName(selected))
            val loaded = items?.takeIf { list -> list.all { it.day == selected } }
            if (loaded == null) {
                Text(stringResource(R.string.nutrition_loading), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            } else {
                val summary = PlannedNutritionSummary.of(loaded)
                if (loaded.isNotEmpty()) NutritionPortionCard(
                    summary.known, stringResource(R.string.future_meal_planned_total),
                    summary.unknownCount.takeIf { it > 0 }?.let { stringResource(R.string.future_meal_partial, it) },
                )
                else NutritionStateCard(R.drawable.ic_calendar_today, stringResource(R.string.future_meal_empty))
                for (meal in mealPlan.visible(loaded.map { it.meal })) {
                    val mealItems = loaded.filter { it.meal == meal }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.weight(1f)) { SectionTitle(mealLabel(meal)) }
                        val subtotal = PlannedNutritionSummary.of(mealItems)
                        subtotal.known?.let {
                            Text(stringResource(R.string.nutrition_kcal_value, fmt(it.kcal, 0)), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                        }
                        if (selected >= today) IconButton(onClick = { move(FuturePlannerPage.Pick(meal)) }) {
                            Icon(painterResource(R.drawable.ic_add), stringResource(R.string.nutrition_add_to_meal, mealLabel(meal)), tint = Omb.colors.primary)
                        }
                    }
                    if (mealItems.isNotEmpty()) RowGroup {
                        for (item in mealItems) row {
                            ListRow(item.name, listOfNotNull(item.brand, plannedLine(item)).joinToString(" · "),
                                trailing = { Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Omb.colors.textSecondary) },
                                onClick = { move(FuturePlannerPage.Edit(item, false)) })
                        }
                    }
                }
            }
        }
        FuturePlannerPage.Shopping -> WeeklyShoppingScreen(today, shopping, ::back)
        is FuturePlannerPage.Pick -> PlanPicker(current.meal, selected, products, recentIds, recipes, batches, ::back) { item, draft ->
            move(FuturePlannerPage.Edit(item, true, draft))
        }
        is FuturePlannerPage.Edit -> PlannedItemPage(current.item, current.new, busy, failed, ::back,
            productPreferences = preferences[current.item.productId] ?: ProductPreferences(), draft = current.draft,
            save = { item -> mutate { store.saveFutureMeal(item) } },
            remove = { mutate { store.removeFutureMeal(current.item.id) } },
            confirm = if (current.new || current.item.day > today) null else { item ->
                move(if (item.kind == PlannedFoodKind.PRODUCT) FuturePlannerPage.Confirm(item) else FuturePlannerPage.PickActual(item))
            },
        )
        is FuturePlannerPage.PickActual -> NutritionPage(stringResource(R.string.future_meal_choose_actual), ::back, current.item.name) {
            val candidates = batches.orEmpty().filter { it.recipeId == current.item.recipeId && it.remainingUnits > 0L }
            Text(stringResource(R.string.future_meal_choose_actual_hint), style = Omb.text.body, color = Omb.colors.textSecondary)
            if (batches == null) Text(stringResource(R.string.nutrition_loading), style = Omb.text.rowSub)
            else if (candidates.isEmpty()) {
                Text(stringResource(R.string.future_meal_no_batch), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                recipes?.firstOrNull { it.id == current.item.recipeId }?.let { recipe ->
                    PillButton(stringResource(R.string.nutrition_prepare_from_recipe), { onPrepareRecipe(recipe) },
                        Modifier.fillMaxWidth(), style = PillStyle.TONAL)
                }
            } else RowGroup {
                for (batch in candidates) row {
                    BatchListRow(batch) { move(FuturePlannerPage.Confirm(current.item, batch)) }
                }
            }
        }
        is FuturePlannerPage.Confirm -> {
            val batch = current.batch?.let { chosen -> batches?.firstOrNull { it.id == chosen.id } }
            ConfirmPlannedItemPage(current.item, batch, current.batch != null, busy, failed, ::back,
                productPreferences = preferences[current.item.productId] ?: ProductPreferences()) { grams ->
                mutate {
                    if (current.item.kind == PlannedFoodKind.PRODUCT) store.confirmFutureProduct(current.item.id, grams, targets)
                    else store.confirmFutureBatch(current.item.id, requireNotNull(batch).id, grams, targets)
                }
            }
        }
    }
}

@Composable
private fun plannedLine(item: PlannedMealFood): String = listOf(
    if (item.kind == PlannedFoodKind.RECIPE) stringResource(R.string.future_meal_recipe_percent_value, fmt(item.quantity, 2))
    else stringResource(R.string.nutrition_grams_value, fmt(item.quantity, 3)),
    item.estimatedNutrients?.let { stringResource(R.string.nutrition_kcal_value, fmt(it.kcal, 0)) }
        ?: stringResource(R.string.future_meal_estimate_unknown),
).joinToString(" · ")

@Composable
private fun PlanPicker(
    meal: Meal, day: LocalDate, products: List<FoodProduct>?, recentIds: List<Long>,
    recipes: List<RecipeTemplate>?, batches: List<PreparedDish>?, onBack: () -> Unit, choose: (PlannedMealFood, CatalogFoodDraft?) -> Unit,
) {
    var kind by remember { mutableStateOf(PlannedFoodKind.PRODUCT) }
    var incomplete by remember { mutableStateOf(false) }
    NutritionPage(stringResource(R.string.future_meal_add), onBack, mealLabel(meal)) {
        Segmented(listOf(
            PlannedFoodKind.PRODUCT to stringResource(R.string.future_meal_products),
            PlannedFoodKind.RECIPE to stringResource(R.string.nutrition_recipes),
            PlannedFoodKind.BATCH to stringResource(R.string.future_meal_dishes),
        ), kind, { kind = it }, Modifier.fillMaxWidth(), equalWidth = true)
        when (kind) {
            PlannedFoodKind.PRODUCT -> {
                if (incomplete) Text(stringResource(R.string.future_meal_product_incomplete), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                ProductList(products, onChoose = { choose(PlannedMealFood.product(day, meal, it, 100.0), null) },
                    onOnlineChoose = { draft ->
                        val product = draft.completeFood()
                        if (product != null) choose(PlannedMealFood.product(day, meal, product, 100.0), draft)
                        else incomplete = true
                    }, recentIds = recentIds, onKnownCatalogChoose = { product, draft ->
                        choose(PlannedMealFood.product(day, meal, product, 100.0), draft)
                    })
            }
            PlannedFoodKind.RECIPE -> {
                if (recipes == null) Text(stringResource(R.string.nutrition_loading), style = Omb.text.rowSub)
                else if (recipes.isEmpty()) Text(stringResource(R.string.nutrition_recipe_empty), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                else RowGroup {
                    for (recipe in recipes) row {
                        NavRow(recipe.name, recipe.estimatedTotal?.let { amountLine(it) } ?: stringResource(R.string.future_meal_estimate_unknown),
                            icon = R.drawable.ic_event_note, iconContainer = Omb.colors.roseContainer, iconContent = Omb.colors.onRoseContainer,
                            onClick = { choose(PlannedMealFood.recipe(day, meal, recipe, 100.0), null) })
                    }
                }
            }
            PlannedFoodKind.BATCH -> {
                val active = batches.orEmpty().filter { it.remainingUnits > 0L }
                Text(stringResource(R.string.future_meal_no_reservation), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                if (batches == null) Text(stringResource(R.string.nutrition_loading), style = Omb.text.rowSub)
                else if (active.isEmpty()) Text(stringResource(R.string.future_meal_no_batch), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
                else RowGroup {
                    for (batch in active) row {
                        BatchListRow(batch) { choose(PlannedMealFood.batch(day, meal, batch, minOf(100.0, batch.remainingGrams)), null) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlannedItemPage(
    item: PlannedMealFood, new: Boolean, busy: Boolean, failed: Boolean, onBack: () -> Unit,
    productPreferences: ProductPreferences, draft: CatalogFoodDraft?,
    save: (PlannedMealFood) -> Unit, remove: () -> Unit, confirm: ((PlannedMealFood) -> Unit)?,
) {
    var quantity by remember(item) { mutableStateOf(input(item.quantity)) }
    var confirmRemove by remember(item) { mutableStateOf(false) }
    var amount by remember(item) { mutableStateOf(PortionAmount(input(item.quantity))) }
    var temporaryUnits by remember(item) { mutableStateOf(emptyMap<PortionMeasure, Double>()) }
    val effectivePrefs = portionPreferences(productPreferences, draft, temporaryUnits)
    val rawAmount = if (item.kind == PlannedFoodKind.PRODUCT) amount.grams(effectivePrefs) else number(quantity)
    val updated = rawAmount?.let { runCatching { item.copy(quantity = it) }.getOrNull() }
    NutritionPage(stringResource(R.string.future_meal_item), onBack, item.name, footer = {
        ErrorLine(failed)
        if (confirm != null) PillButton(stringResource(R.string.future_meal_confirm_open), { updated?.let(confirm) },
            Modifier.fillMaxWidth(), icon = R.drawable.ic_check, large = true, enabled = updated != null && !busy)
        PillButton(stringResource(if (new) R.string.future_meal_add else R.string.nutrition_save),
            { updated?.let(save) }, Modifier.fillMaxWidth(), large = true,
            style = if (confirm == null) PillStyle.FILLED else PillStyle.TONAL, enabled = updated != null && !busy)
        if (!new) DeleteButton(stringResource(R.string.future_meal_remove), { confirmRemove = true }, Modifier.fillMaxWidth(), enabled = !busy)
    }) {
        Text(mealLabel(item.meal), style = Omb.text.cardTitle, color = Omb.colors.text)
        if (item.kind == PlannedFoodKind.RECIPE) {
            Text(stringResource(R.string.future_meal_recipe_share_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(25.0 to "¼", 50.0 to "½", 100.0 to stringResource(R.string.future_meal_whole_recipe)).forEach { (value, label) ->
                    PillButton(label, { quantity = input(value) }, Modifier.weight(1f),
                        style = if (number(quantity) == value) PillStyle.FILLED else PillStyle.TONAL)
                }
            }
        }
        if (item.kind == PlannedFoodKind.PRODUCT) PortionAmountFields(amount, effectivePrefs, busy,
            catalogSuggestion = isCatalogSuggestion(amount.measure, productPreferences, draft, temporaryUnits),
            onChange = { amount = it }, onUnit = { unit, factor ->
                temporaryUnits = temporaryUnits + (unit to factor)
                amount = amount.applyUnit(unit)
            })
        else NutritionField(stringResource(if (item.kind == PlannedFoodKind.RECIPE) R.string.future_meal_recipe_percent else R.string.nutrition_grams),
            quantity, decimal = true, onChange = { quantity = it })
        if (updated == null) Text(stringResource(if (item.kind == PlannedFoodKind.RECIPE) R.string.future_meal_invalid_share else R.string.nutrition_portion_invalid_mass),
            style = Omb.text.rowSub, color = Omb.colors.error)
        NutritionPortionCard(updated?.estimatedNutrients, stringResource(R.string.future_meal_planned_total),
            if (updated != null && updated.estimatedNutrients == null) stringResource(R.string.future_meal_estimate_unknown) else null)
        Text(stringResource(R.string.future_meal_private_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    }
    if (confirmRemove) OmbDialog(
        onDismiss = { if (!busy) confirmRemove = false },
        title = { Text(stringResource(R.string.future_meal_remove)) },
        confirmButton = { DeleteButton(stringResource(R.string.future_meal_remove), remove, enabled = !busy, confirmed = true) },
        dismissButton = { PillButton(stringResource(R.string.cancel), { confirmRemove = false }, style = PillStyle.TEXT, enabled = !busy) },
    ) { Text(stringResource(R.string.future_meal_remove_confirm, item.name)); ErrorLine(failed) }
}

@Composable
private fun ConfirmPlannedItemPage(
    item: PlannedMealFood, batch: PreparedDish?, requiresBatch: Boolean, busy: Boolean, failed: Boolean,
    onBack: () -> Unit, productPreferences: ProductPreferences, confirm: (Double) -> Unit,
) {
    val initial = when {
        item.kind == PlannedFoodKind.RECIPE && batch != null ->
            java.math.BigDecimal.valueOf(batch.cookedGrams * item.quantity / 100.0)
                .setScale(3, java.math.RoundingMode.HALF_UP).toDouble().coerceAtLeast(0.001)
        else -> item.quantity
    }
    var amount by remember(item) { mutableStateOf(PortionAmount(input(initial))) }
    var temporaryUnits by remember(item) { mutableStateOf(emptyMap<PortionMeasure, Double>()) }
    val effectivePrefs = portionPreferences(productPreferences, null, temporaryUnits)
    val parsed = amount.grams(effectivePrefs)
    val actual = parsed?.let { value ->
        runCatching {
            if (requiresBatch) item.actualBatch(requireNotNull(batch), value, LocalDate.now())
            else item.actualProduct(value, LocalDate.now())
        }.getOrNull()
    }
    NutritionPage(stringResource(R.string.future_meal_confirm_title), onBack, batch?.name ?: item.name, footer = {
        ErrorLine(failed)
        PillButton(stringResource(if (requiresBatch) R.string.future_meal_confirm_stock else R.string.future_meal_confirm),
            { parsed?.let(confirm) }, Modifier.fillMaxWidth(), icon = R.drawable.ic_check, large = true, enabled = actual != null && !busy)
    }) {
        Text(stringResource(R.string.future_meal_actual_hint, dayName(item.day), mealLabel(item.meal)),
            style = Omb.text.body, color = Omb.colors.textSecondary)
        item.brand?.takeIf { !requiresBatch }?.let { Text(it, style = Omb.text.rowSub, color = Omb.colors.textSecondary) }
        if (requiresBatch && batch == null) Text(stringResource(R.string.future_meal_no_batch), style = Omb.text.rowSub, color = Omb.colors.error)
        if (batch != null) Text(stringResource(R.string.nutrition_batch_available, fmt(batch.remainingGrams, 3)), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        PortionAmountFields(amount, effectivePrefs, busy, allowUnits = !requiresBatch,
            onChange = { amount = it }, onUnit = { unit, factor ->
                temporaryUnits = temporaryUnits + (unit to factor)
                amount = amount.applyUnit(unit)
            })
        if (actual == null) Text(stringResource(if (requiresBatch) R.string.future_meal_actual_batch_invalid else R.string.nutrition_portion_invalid_mass),
            style = Omb.text.rowSub, color = Omb.colors.error)
        NutritionPortionCard(actual?.nutrients)
        Text(stringResource(if (requiresBatch) R.string.future_meal_actual_stock_hint else R.string.future_meal_actual_food_hint),
            style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    }
}
