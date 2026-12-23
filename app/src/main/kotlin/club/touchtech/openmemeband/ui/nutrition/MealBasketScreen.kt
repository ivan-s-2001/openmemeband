package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.family.FAMILY_PRODUCT_SOURCE
import club.touchtech.openmemeband.health.ProductPreferences
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.CatalogFoodDraft
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.PreparedDish
import club.touchtech.openmemeband.protocol.nutrition.nutritionName
import club.touchtech.openmemeband.ui.components.DeleteButton
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbDialog
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import java.time.LocalDate
import java.util.UUID

internal sealed interface BasketStage {
    data object Browse : BasketStage
    data object Review : BasketStage
    data object Batches : BasketStage
    data object Quick : BasketStage
    data class Portion(val line: MealBasketLine, val hint: CatalogFoodDraft? = null, val returnToReview: Boolean = false) : BasketStage
    data class CreateProduct(val draft: CatalogFoodDraft?) : BasketStage
}

/** Retained by the existing navigation ViewModel (including rotation), not committed until Save. */
internal class MealBasketSession(initial: List<MealBasketLine> = emptyList(), val fromTemplate: Boolean = false) {
    val query = mutableStateOf("")
    var operation by mutableStateOf(UUID.randomUUID())
    var lines by mutableStateOf(initial)
        private set
    var stage by mutableStateOf<BasketStage>(if (initial.isEmpty()) BasketStage.Browse else BasketStage.Review)

    fun put(line: MealBasketLine) {
        val existing = lines.indexOfFirst { it.key == line.key }
        if (existing < 0 && lines.size < MAX_MEAL_BASKET) lines = lines + line
        else if (existing >= 0) lines = lines.mapIndexed { i, old -> if (i == existing) line else old }
        operation = UUID.randomUUID()
    }

    fun remove(key: UUID) {
        lines = lines.filterNot { it.key == key }
        operation = UUID.randomUUID()
    }
}

@Composable
internal fun QuickMacroPage(meal: Meal, busy: Boolean, failed: Boolean, dismiss: () -> Unit,
    save: (MealBasketLine.Snapshot) -> Unit) {
    val c = Omb.colors
    var name by rememberSaveable { mutableStateOf("") }
    var grams by rememberSaveable { mutableStateOf("") }
    var kcal by rememberSaveable { mutableStateOf("") }
    var protein by rememberSaveable { mutableStateOf("") }
    var fat by rememberSaveable { mutableStateOf("") }
    var carbs by rememberSaveable { mutableStateOf("") }
    val fallbackName = stringResource(R.string.nutrition_quick_macro_default)
    val key = rememberSaveable { UUID.randomUUID().toString() }
    val line = runCatching { quickMacroLine(name.ifBlank { fallbackName }, requireNotNull(number(grams)), Nutrients(requireNotNull(number(kcal)), requireNotNull(number(protein)), requireNotNull(number(fat)), requireNotNull(number(carbs))), UUID.fromString(key)) }.getOrNull()
    NutritionPage(stringResource(R.string.nutrition_quick_macro), dismiss, mealLabel(meal), footer = {
        ErrorLine(failed)
        PillButton(stringResource(R.string.nutrition_add), { line?.let(save) }, Modifier.fillMaxWidth(), enabled = line != null && !busy, large = true)
    }) {
        NutritionField(stringResource(R.string.nutrition_name), name, onChange = { name = it })
        NutritionField(stringResource(R.string.nutrition_quick_macro_mass), grams, decimal = true, onChange = { grams = it })
        SectionTitle(stringResource(R.string.nutrition_quick_macro_totals))
        NutritionField(stringResource(R.string.nutrition_energy), kcal, decimal = true, onChange = { kcal = it })
        NutritionField(stringResource(R.string.nutrition_protein), protein, decimal = true, onChange = { protein = it })
        NutritionField(stringResource(R.string.nutrition_fat), fat, decimal = true, onChange = { fat = it })
        NutritionField(stringResource(R.string.nutrition_carbs), carbs, decimal = true, onChange = { carbs = it })
        if (line != null) NutritionPortionCard(line.food.nutrients)
        else if (listOf(grams, kcal, protein, fat, carbs).all { it.isNotBlank() }) {
            Text(stringResource(R.string.nutrition_quick_macro_invalid), style = Omb.text.rowSub, color = c.error)
        }
        Text(stringResource(R.string.nutrition_quick_macro_hint), style = Omb.text.rowSub, color = c.textSecondary)
    }
}

@Composable
internal fun MealBasketPage(session: MealBasketSession, date: LocalDate, meal: Meal, products: List<FoodProduct>?,
    knownProducts: List<FoodProduct>?, batches: List<PreparedDish>, recentIds: List<Long>?, lastPortions: Map<Long, Double>,
    preferences: Map<Long, ProductPreferences>, busy: Boolean, failed: Boolean, onBack: () -> Unit,
    clearError: () -> Unit, save: (UUID, List<MealBasketLine>) -> Unit) {
    val c = Omb.colors
    var discard by remember { mutableStateOf(false) }
    val lines = session.lines
    val stockValid = basketStockValid(lines, batches)
    fun browse() { session.stage = BasketStage.Browse; clearError() }
    fun review() { session.stage = BasketStage.Review; clearError() }
    fun dismiss() { if (busy) return; if (lines.isEmpty()) onBack() else discard = true }
    fun selected(food: FoodProduct, hint: CatalogFoodDraft? = null, saveToCatalog: Boolean = false, staged: ProductPreferences? = null) {
        if (busy || lines.size >= MAX_MEAL_BASKET) return
        session.stage = BasketStage.Portion(MealBasketLine.Product(food, lastPortions[food.id] ?: 100.0, saveToCatalog, preferences = staged), hint)
        clearError()
    }
    fun stageLine(line: MealBasketLine, toReview: Boolean = false) {
        session.put(line)
        session.query.value = ""
        if (toReview) review() else browse()
    }
    when (val stage = session.stage) {
        BasketStage.Browse -> NutritionPage(stringResource(R.string.nutrition_multi_add), ::dismiss, mealLabel(meal), footer = {
            if (lines.isNotEmpty()) PillButton(stringResource(R.string.nutrition_basket_review_count, lines.size), ::review,
                Modifier.fillMaxWidth(), enabled = !busy, large = true)
        }) {
            if (lines.size < MAX_MEAL_BASKET) {
                RowGroup {
                    row { NavRow(stringResource(R.string.nutrition_quick_macro), icon = R.drawable.ic_add) { session.stage = BasketStage.Quick } }
                    if (batches.isNotEmpty()) row {
                        NavRow(stringResource(R.string.nutrition_batches), icon = R.drawable.ic_restaurant) { session.stage = BasketStage.Batches }
                    }
                }
                ProductList(products, onChoose = { selected(it) }, onOnlineChoose = { draft ->
                    val existing = draft.barcode?.let { code -> products.orEmpty().firstOrNull { sameBarcode(it.barcode, code) } }
                    val complete = draft.completeFood()
                    when {
                        existing != null -> selected(existing, draft)
                        complete != null -> selected(complete, draft, saveToCatalog = true)
                        else -> session.stage = BasketStage.CreateProduct(draft)
                    }
                }, savedQuery = session.query, recentIds = recentIds, favoriteIds = preferences.filterValues { it.favorite }.keys,
                    onKnownCatalogChoose = { food, draft -> selected(food, draft) })
                PillButton(stringResource(R.string.nutrition_new_food), { session.stage = BasketStage.CreateProduct(null) }, Modifier.fillMaxWidth(),
                    style = PillStyle.TONAL, icon = R.drawable.ic_add)
            } else Text(stringResource(R.string.nutrition_basket_limit), color = c.textSecondary, style = Omb.text.rowSub)
        }
        BasketStage.Batches -> NutritionPage(stringResource(R.string.nutrition_batches), ::browse, mealLabel(meal)) {
            val availableBatches = batches.filter { remainingBatchForBasket(it, lines) > 0 }
            if (availableBatches.isEmpty()) NutritionStateCard(R.drawable.ic_restaurant, stringResource(R.string.nutrition_batch_empty))
            else RowGroup {
                for (batch in availableBatches) row {
                    val available = remainingBatchForBasket(batch, lines)
                    ListRow(batch.name, stringResource(R.string.nutrition_batch_available, fmt(BatchMass.grams(available), 3)), onClick = {
                        session.stage = BasketStage.Portion(MealBasketLine.Batch(batch, minOf(100.0, BatchMass.grams(available))))
                    })
                }
            }
        }
        BasketStage.Quick -> QuickMacroPage(meal, busy, failed, ::browse) { stageLine(it) }
        is BasketStage.CreateProduct -> ProductEditor(null, stage.draft, busy, failed, ::browse, knownProducts = knownProducts) { food, measures ->
            selected(food, stage.draft, saveToCatalog = food.catalogSource != FAMILY_PRODUCT_SOURCE, staged = measures)
        }
        is BasketStage.Portion -> {
            val line = stage.line
            val entry = line.entry(date, meal)
            val currentBatch = (line as? MealBasketLine.Batch)?.let { staged -> batches.firstOrNull(staged::matches) }
            val max = currentBatch?.let { remainingBatchForBasket(it, lines, line.key) }
            fun back() { if (stage.returnToReview) review() else if (line is MealBasketLine.Batch) session.stage = BasketStage.Batches else browse() }
            if (line is MealBasketLine.Batch && (currentBatch == null || max == 0L)) NutritionPage(stringResource(R.string.nutrition_batches), ::back) {
                Text(stringResource(R.string.nutrition_basket_changed), color = c.error)
            } else PortionSheet(entry.name, entry.facts, line.grams, meal, busy, failed, ::back,
                onSave = { grams, _ -> stageLine(line.withGrams(grams), stage.returnToReview) },
                productBrand = entry.brand, availableMeals = listOf(meal), maxUnits = max,
                preferences = (line as? MealBasketLine.Product)?.let { it.preferences ?: preferences[it.food.id] } ?: ProductPreferences(),
                catalogDraft = stage.hint, allowUnits = line is MealBasketLine.Product,
                onEditDetails = if (line is MealBasketLine.Product && line.saveToCatalog && !stage.returnToReview && stage.hint != null) {
                    { session.stage = BasketStage.CreateProduct(stage.hint) }
                } else null)
        }
        BasketStage.Review -> NutritionPage(stringResource(R.string.nutrition_basket_review), ::dismiss, mealLabel(meal), footer = {
            ErrorLine(failed)
            PillButton(stringResource(R.string.nutrition_basket_record_count, lines.size), { save(session.operation, lines) }, Modifier.fillMaxWidth(),
                enabled = lines.isNotEmpty() && stockValid && !busy, large = true)
        }) {
            val total = lines.fold(Nutrients.ZERO) { acc, line -> acc + line.entry(date, meal).nutrients }
            NutritionPortionCard(total)
            if (!stockValid) Text(stringResource(R.string.nutrition_basket_changed), color = c.error, style = Omb.text.rowSub)
            if (session.fromTemplate) Text(stringResource(R.string.nutrition_template_detached_hint), style = Omb.text.rowSub, color = c.textSecondary)
            RowGroup {
                for (line in lines) {
                    val entry = line.entry(date, meal)
                    row {
                        ListRow(entry.name, listOfNotNull(entry.brand, stringResource(R.string.nutrition_portion_line, fmt(entry.grams, 3), fmt(entry.nutrients.kcal, 0)),
                            if (line is MealBasketLine.Batch) stringResource(R.string.nutrition_batch_entry_label) else null).joinToString(" · "),
                            onClick = { if (!busy) session.stage = BasketStage.Portion(line, returnToReview = true) }, trailing = {
                                IconButton(onClick = { session.remove(line.key) }, enabled = !busy) {
                                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.nutrition_delete), tint = c.textSecondary)
                                }
                            })
                    }
                }
            }
            PillButton(stringResource(R.string.nutrition_add_another), ::browse, Modifier.fillMaxWidth(), style = PillStyle.TONAL,
                icon = R.drawable.ic_add, enabled = !busy && lines.size < MAX_MEAL_BASKET)
        }
    }
    if (discard) DiscardDraftDialog({ discard = false }, onBack)
}

@Composable
internal fun MealTemplatesPage(templates: List<MealTemplate>?, entriesPresent: Boolean, meal: Meal, busy: Boolean, failed: Boolean,
    back: () -> Unit, add: (MealTemplate) -> Unit, save: (String, () -> Unit) -> Unit,
    rename: (Long, String, () -> Unit) -> Unit, remove: (Long, () -> Unit) -> Unit) {
    val c = Omb.colors
    var editing by remember { mutableStateOf<MealTemplate?>(null) }
    var create by remember { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var deleting by remember { mutableStateOf<MealTemplate?>(null) }
    NutritionPage(stringResource(R.string.nutrition_meal_templates), back, mealLabel(meal), footer = {
        if (entriesPresent) PillButton(stringResource(R.string.nutrition_template_save_current), {
            name = ""; create = true
        }, Modifier.fillMaxWidth(), icon = R.drawable.ic_add, enabled = !busy, large = true)
    }) {
        when {
            templates == null -> Text(stringResource(R.string.nutrition_loading), color = c.textSecondary)
            templates.isEmpty() -> NutritionStateCard(R.drawable.ic_event_note, stringResource(R.string.nutrition_template_empty))
            else -> RowGroup {
                for (template in templates) row {
                    val total = template.portions.fold(Nutrients.ZERO) { acc, entry -> acc + entry.nutrients }
                    ListRow(template.name, stringResource(R.string.nutrition_template_summary, template.portions.size, fmt(total.kcal, 0)),
                        onClick = { if (!busy) add(template) }, trailing = {
                            IconButton(onClick = { editing = template; name = template.name }) {
                                Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.nutrition_template_rename), tint = c.textSecondary)
                            }
                        })
                }
            }
        }
    }
    if (editing != null || create) {
        fun dismiss() { if (!busy) { editing = null; create = false } }
        val valid = runCatching { nutritionName(name) }.isSuccess && templates.orEmpty().none { it.id != editing?.id && it.name.equals(name.trim(), true) }
        OmbDialog(::dismiss, title = { Text(stringResource(if (create) R.string.nutrition_template_save_current else R.string.nutrition_template_rename)) },
            confirmButton = {
                PillButton(stringResource(R.string.nutrition_save), {
                    if (create) save(name) { editing = null; create = false } else editing?.let { rename(it.id, name) { editing = null; create = false } }
                }, enabled = valid && !busy)
            }, dismissButton = { PillButton(stringResource(R.string.cancel), ::dismiss, style = PillStyle.TEXT, enabled = !busy) }) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NutritionField(stringResource(R.string.nutrition_name), name, onChange = { name = it })
                if (create) Text(stringResource(R.string.nutrition_template_detached_hint), style = Omb.text.rowSub, color = c.textSecondary)
                if (!valid && name.isNotBlank()) Text(stringResource(R.string.nutrition_template_name_conflict), color = c.error, style = Omb.text.rowSub)
                if (editing != null) DeleteButton(stringResource(R.string.nutrition_delete), { deleting = editing; editing = null }, enabled = !busy)
                ErrorLine(failed)
            }
        }
    }
    deleting?.let { template ->
        OmbDialog(onDismiss = { if (!busy) deleting = null },
            title = { Text(stringResource(R.string.nutrition_delete)) },
            confirmButton = { DeleteButton(stringResource(R.string.nutrition_delete), { remove(template.id) { deleting = null } }, enabled = !busy, confirmed = true) },
            dismissButton = { PillButton(stringResource(R.string.cancel), { deleting = null }, style = PillStyle.TEXT, enabled = !busy) }) {
            Text(template.name)
            ErrorLine(failed)
        }
    }
}
