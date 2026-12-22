package club.touchtech.openmemeband.ui.nutrition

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
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.protocol.nutrition.BatchIngredient
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.CatalogFoodDraft
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.PreparedDish
import club.touchtech.openmemeband.protocol.nutrition.PreparedDishDraft
import club.touchtech.openmemeband.protocol.nutrition.RecipeEstimate
import club.touchtech.openmemeband.protocol.nutrition.RecipeSlot
import club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate
import club.touchtech.openmemeband.protocol.nutrition.asRecipeEstimate
import club.touchtech.openmemeband.protocol.nutrition.nutritionName
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbDialog
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.theme.Omb
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.delay

/** Prepared food is a shelf of real batches, separate from the recipe library. */
@Composable
internal fun BatchCollection(batches: List<PreparedDish>, loaded: Boolean, onBatch: (PreparedDish) -> Unit) {
    val c = Omb.colors
    when {
        !loaded -> Text(stringResource(R.string.nutrition_loading), style = Omb.text.rowSub, color = c.textSecondary)
        batches.isEmpty() -> Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(R.drawable.ic_restaurant), null, tint = c.primary)
            Text(stringResource(R.string.nutrition_stock_empty_title), style = Omb.text.cardTitle, color = c.text)
            Text(stringResource(R.string.nutrition_batch_empty), style = Omb.text.body, color = c.textSecondary)
        }
        else -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (batch in batches) BatchListRow(batch) { onBatch(batch) }
        }
    }
}

@Composable
internal fun BatchListRow(batch: PreparedDish, onClick: () -> Unit) {
    val c = Omb.colors
    Column(
        Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.mintContainer).clickable(role = Role.Button, onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(R.drawable.ic_restaurant), null, tint = c.onMintContainer)
            Text(batch.name, style = Omb.text.cardTitle, color = c.onMintContainer, modifier = Modifier.weight(1f))
            Icon(painterResource(R.drawable.ic_chevron_right), null, tint = c.onMintContainer)
        }
        Text(stringResource(R.string.nutrition_batch_available, fmt(batch.remainingGrams, 1)), style = Omb.text.figureM, color = c.onMintContainer)
        Box(Modifier.fillMaxWidth().height(8.dp).clip(OmbShapes.small).background(c.surface.copy(alpha = .55f))) {
            Box(Modifier.fillMaxWidth((batch.remainingUnits.toDouble() / batch.cookedUnits).toFloat())
                .fillMaxHeight().background(c.onMintContainer))
        }
        Text(stringResource(R.string.nutrition_batch_remaining, fmt(batch.remainingGrams, 1), fmt(batch.cookedGrams, 1)),
            style = Omb.text.rowSub, color = c.onMintContainer)
    }
}

@Composable
internal fun RecipeCollection(templates: List<RecipeTemplate>?,
    onOpen: (RecipeTemplate) -> Unit, onPrepare: (RecipeTemplate) -> Unit) {
    val c = Omb.colors
    var query by remember { mutableStateOf("") }
    if (!templates.isNullOrEmpty()) NutritionField(stringResource(R.string.nutrition_find_recipe), query, onChange = { query = it })
    if (templates == null) Text(stringResource(R.string.nutrition_loading), color = c.textSecondary)
    else if (templates.isEmpty()) {
        Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(R.drawable.ic_event_note), null, tint = c.primary)
            Text(stringResource(R.string.nutrition_recipe_empty), style = Omb.text.cardTitle, color = c.text)
            Text(stringResource(R.string.nutrition_recipe_template_explain), style = Omb.text.body, color = c.textSecondary)
        }
    } else {
        val matching = templates.filter { it.name.contains(query.trim(), ignoreCase = true) }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (matching.isEmpty()) Text(stringResource(R.string.nutrition_recipe_no_matches), style = Omb.text.rowSub, color = c.textSecondary)
            for (template in matching) {
                Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.primaryContainer).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(template) },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(painterResource(R.drawable.ic_event_note), null, tint = c.onPrimaryContainer)
                        Column(Modifier.weight(1f)) {
                            Text(template.name, style = Omb.text.cardTitle, color = c.onPrimaryContainer)
                            Text(template.slots.take(3).joinToString(" · ") { it.name }, style = Omb.text.rowSub, color = c.onPrimaryContainer, maxLines = 2)
                        }
                        Icon(painterResource(R.drawable.ic_chevron_right), null, tint = c.onPrimaryContainer)
                    }
                    template.estimatedTotal?.let { total ->
                        Text(stringResource(R.string.nutrition_recipe_estimated_total, amountLine(total)),
                            style = Omb.text.meta, color = c.onPrimaryContainer)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.nutrition_grams_value, fmt(template.plannedRawGrams, 1)), Modifier.weight(1f), color = c.onPrimaryContainer, style = Omb.text.figureM)
                        PillButton(stringResource(R.string.nutrition_prepare), { onPrepare(template) }, style = PillStyle.TONAL)
                    }
                }
            }
        }
    }
}

@Composable
internal fun RecipeDetailsPage(template: RecipeTemplate, dismiss: () -> Unit, onEdit: () -> Unit, onPrepare: () -> Unit) {
    val c = Omb.colors
    NutritionPage(template.name, dismiss) {
        Column(Modifier.fillMaxWidth().clip(OmbShapes.hero).background(c.primaryContainer).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.nutrition_recipe_planned_mass, fmt(template.plannedRawGrams, 1)), style = Omb.text.figureM, color = c.onPrimaryContainer)
            Text(template.estimatedTotal?.let { stringResource(R.string.nutrition_recipe_estimated_total, amountLine(it)) }
                ?: stringResource(R.string.nutrition_estimate_partial, template.estimatedSlots, template.slots.size),
                style = Omb.text.body, color = c.onPrimaryContainer)
            PillButton(stringResource(R.string.nutrition_prepare), onPrepare, Modifier.fillMaxWidth(), icon = R.drawable.ic_restaurant, large = true)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(stringResource(R.string.nutrition_ingredients))
            PillButton(stringResource(R.string.nutrition_recipe_edit), onEdit, style = PillStyle.TEXT, icon = R.drawable.ic_edit)
        }
        RowGroup {
            for (slot in template.slots) row {
                ListRow(slot.name,
                    listOfNotNull(stringResource(R.string.nutrition_grams_value, fmt(slot.plannedGrams, 1)),
                        slot.estimatedNutrients?.let { stringResource(R.string.nutrition_recipe_estimated_total, amountLine(it)) }).joinToString(" · "))
            }
        }
    }
}

private data class SlotDraft(
    val name: String = "",
    val grams: String = "",
    val estimate: RecipeEstimate? = null,
    val autoEstimate: Boolean = true,
)

@Composable
internal fun RecipeTemplateEditor(existing: RecipeTemplate?, products: List<FoodProduct>?, busy: Boolean, failed: Boolean,
    dismiss: () -> Unit, save: (RecipeTemplate) -> Unit) {
    var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var slots by remember(existing?.id) {
        mutableStateOf(existing?.slots?.map { SlotDraft(it.name, input(it.plannedGrams), it.estimate) } ?: listOf(SlotDraft()))
    }
    var selecting by remember { mutableStateOf<Int?>(null) }
    var manual by remember { mutableStateOf(false) }
    var estimateError by remember { mutableStateOf(false) }
    fun change(index: Int, update: (SlotDraft) -> SlotDraft) {
        slots = slots.mapIndexed { i, draft -> if (i == index) update(draft) else draft }
    }
    fun choose(index: Int, estimate: RecipeEstimate) {
        change(index) { it.copy(estimate = estimate, autoEstimate = false) }
        selecting = null
        estimateError = false
        manual = false
    }
    // Only the language-specific generic reference file is downloaded. The ingredient name is
    // matched locally and only an unambiguous exact match is accepted automatically.
    val unresolved = slots.filter { it.autoEstimate && it.estimate == null && it.name.trim().length >= 3 }
        .map { it.name.trim() }.distinct()
    LaunchedEffect(unresolved) {
        if (unresolved.isNotEmpty()) {
            delay(650)
            val guesses = OpenFoodFactsLookup.recipeEstimates(unresolved)
            slots = slots.map { slot ->
                if (slot.autoEstimate && slot.estimate == null) slot.copy(estimate = guesses[slot.name.trim()]) else slot
            }
        }
    }

    selecting?.let { index ->
        val slot = slots[index]
        if (manual) {
            ManualRecipeEstimate(slot, dismiss = { manual = false }, save = { choose(index, it) })
        } else {
            NutritionPage(stringResource(R.string.nutrition_estimate_for, slot.name), { selecting = null; estimateError = false }) {
                Text(stringResource(R.string.nutrition_recipe_estimate_explain), style = Omb.text.body, color = Omb.colors.textSecondary)
                ProductList(products, onChoose = { product ->
                    choose(index, RecipeEstimate(product.name, product.facts, product.catalogSource, product.catalogSourceId))
                }, onOnlineChoose = { draft ->
                    val estimate = draft.asRecipeEstimate()
                    if (estimate == null) estimateError = true else choose(index, estimate)
                }, initialQuery = slot.name)
                if (estimateError) Text(stringResource(R.string.nutrition_estimate_missing_values), style = Omb.text.rowSub, color = Omb.colors.error)
                PillButton(stringResource(R.string.nutrition_estimate_manual), { manual = true; estimateError = false },
                    Modifier.fillMaxWidth(), style = PillStyle.TONAL)
            }
        }
        return
    }

    val parsed = runCatching {
        RecipeTemplate(existing?.id ?: 0L, nutritionName(name), slots.map { draft ->
            val grams = requireNotNull(number(draft.grams))
            BatchMass.units(grams)
            RecipeSlot(nutritionName(draft.name), grams, draft.estimate)
        })
    }.getOrNull()
    NutritionPage(stringResource(if (existing == null) R.string.nutrition_new_recipe else R.string.nutrition_recipe_edit), dismiss) {
        NutritionField(stringResource(R.string.nutrition_name), name, onChange = { name = it })
        SectionTitle(stringResource(R.string.nutrition_ingredients))
        Text(stringResource(R.string.nutrition_recipe_template_hint), style = Omb.text.body, color = Omb.colors.textSecondary)
        slots.forEachIndexed { index, slot ->
            Column(Modifier.fillMaxWidth().clip(OmbShapes.inner).background(Omb.colors.surfaceContainer).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NutritionField(stringResource(R.string.nutrition_ingredient_name), slot.name, Modifier.weight(1f),
                        onChange = { value ->
                            change(index) {
                                if (it.name.trim().equals(value.trim(), ignoreCase = true)) it.copy(name = value)
                                else it.copy(name = value, estimate = null, autoEstimate = true)
                            }
                        })
                    NutritionField(stringResource(R.string.nutrition_grams), slot.grams, Modifier.width(92.dp), decimal = true,
                        onChange = { value -> change(index) { it.copy(grams = value) } })
                    if (slots.size > 1) IconButton(onClick = { slots = slots.filterIndexed { i, _ -> i != index } }) {
                        Icon(painterResource(R.drawable.ic_remove), stringResource(R.string.nutrition_delete), tint = Omb.colors.textSecondary)
                    }
                }
                val estimate = slot.estimate
                ListRow(
                    stringResource(if (estimate == null) R.string.nutrition_estimate_pick else R.string.nutrition_estimate_per100),
                    estimate?.let { amountLine(it.facts.per100) }
                        ?: stringResource(R.string.nutrition_estimate_optional),
                    onClick = if (slot.name.isNotBlank()) { { selecting = index; estimateError = false } } else null,
                    trailing = {
                        if (estimate != null) IconButton(onClick = { change(index) { it.copy(estimate = null, autoEstimate = false) } }) {
                            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.nutrition_estimate_remove), tint = Omb.colors.textSecondary)
                        } else Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Omb.colors.textSecondary)
                    },
                )
            }
        }
        PillButton(stringResource(R.string.nutrition_add_ingredient), { slots = slots + SlotDraft() },
            Modifier.fillMaxWidth(), style = PillStyle.TONAL, icon = R.drawable.ic_add)
        val raw = slots.map { number(it.grams)?.takeIf { value -> runCatching { BatchMass.units(value) }.isSuccess } }
        if (raw.all { it != null }) Text(stringResource(R.string.nutrition_recipe_planned_mass, fmt(raw.filterNotNull().sum(), 3)),
            style = Omb.text.cardTitle, color = Omb.colors.text)
        val estimated = if (slots.all { it.estimate != null } && raw.all { it != null })
            slots.zip(raw).fold(Nutrients.ZERO) { acc, (slot, grams) -> acc + requireNotNull(slot.estimate).facts.portion(requireNotNull(grams)) }
        else null
        if (estimated != null) {
            Text(stringResource(R.string.nutrition_recipe_estimated_total, amountLine(estimated)), style = Omb.text.cardTitle, color = Omb.colors.text)
        } else {
            Text(stringResource(R.string.nutrition_estimate_partial, slots.count { it.estimate != null }, slots.size),
                style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
        ErrorLine(failed)
        PillButton(stringResource(R.string.nutrition_save), { parsed?.let(save) }, Modifier.fillMaxWidth(),
            enabled = parsed != null && !busy, large = true)
    }
}

@Composable
private fun ManualRecipeEstimate(slot: SlotDraft, dismiss: () -> Unit, save: (RecipeEstimate) -> Unit) {
    var kcal by remember { mutableStateOf(slot.estimate?.facts?.per100?.kcal?.let(::input).orEmpty()) }
    var protein by remember { mutableStateOf(slot.estimate?.facts?.per100?.protein?.let(::input).orEmpty()) }
    var fat by remember { mutableStateOf(slot.estimate?.facts?.per100?.fat?.let(::input).orEmpty()) }
    var carbs by remember { mutableStateOf(slot.estimate?.facts?.per100?.carbs?.let(::input).orEmpty()) }
    val parsed = runCatching {
        RecipeEstimate(nutritionName(slot.name), FoodFacts(Nutrients(
            requireNotNull(number(kcal)), requireNotNull(number(protein)), requireNotNull(number(fat)), requireNotNull(number(carbs)),
        )))
    }.getOrNull()
    NutritionPage(stringResource(R.string.nutrition_estimate_for, slot.name), dismiss) {
        Text(stringResource(R.string.nutrition_estimate_per100), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        NutritionField(stringResource(R.string.nutrition_energy), kcal, decimal = true, onChange = { kcal = it })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NutritionField(stringResource(R.string.nutrition_protein), protein, Modifier.weight(1f), decimal = true, onChange = { protein = it })
            NutritionField(stringResource(R.string.nutrition_fat), fat, Modifier.weight(1f), decimal = true, onChange = { fat = it })
        }
        NutritionField(stringResource(R.string.nutrition_carbs), carbs, decimal = true, onChange = { carbs = it })
        PillButton(stringResource(R.string.nutrition_save), { parsed?.let(save) }, Modifier.fillMaxWidth(), enabled = parsed != null, large = true)
    }
}

private data class ActualSlot(val plannedName: String, val product: FoodProduct? = null, val grams: String,
    val omitted: Boolean = false, val extra: Boolean = false, val plannedEstimate: RecipeEstimate? = null) {
    fun ingredient(): BatchIngredient? = runCatching {
        val actual = requireNotNull(product)
        BatchIngredient(plannedName, actual.id, actual.name, actual.facts, requireNotNull(number(grams)), actual.barcode, actual.brand, actual.catalogSource, actual.catalogSourceId)
    }.getOrNull()
}

/** One draft stays alive while choosing or creating real products; every reference slot is resolved before cooking. */
@Composable
internal fun PreparationEditor(template: RecipeTemplate, products: List<FoodProduct>?, busy: Boolean, failed: Boolean,
    dismiss: () -> Unit, clearError: () -> Unit,
    saveProduct: (FoodProduct, (FoodProduct) -> Unit) -> Unit, save: (PreparedDishDraft) -> Unit) {
    var slots by remember(template.id) { mutableStateOf(template.slots.map { ActualSlot(it.name, grams = input(it.plannedGrams), plannedEstimate = it.estimate) }) }
    var cooked by remember(template.id) { mutableStateOf("") }
    var weighing by remember(template.id) { mutableStateOf(false) }
    var picking by remember { mutableStateOf<Int?>(null) }
    var newProduct by remember { mutableStateOf(false) }
    var onlineDraft by remember { mutableStateOf<CatalogFoodDraft?>(null) }
    fun change(index: Int, update: (ActualSlot) -> ActualSlot) {
        slots = slots.mapIndexed { i, draft -> if (i == index) update(draft) else draft }
    }
    fun choose(index: Int, product: FoodProduct) {
        change(index) { it.copy(product = product, omitted = false) }
        newProduct = false
        onlineDraft = null
        picking = null
        clearError()
    }
    val index = picking
    if (index != null) {
        if (newProduct) {
            ProductEditor(null, onlineDraft, busy, failed, dismiss = {
                if (!busy) { newProduct = false; onlineDraft = null; clearError() }
            }, save = { product -> saveProduct(product) { choose(index, it) } })
        } else NutritionPage(stringResource(R.string.nutrition_actual_for, slots[index].plannedName), { picking = null; clearError() }) {
            ProductList(products, onChoose = { choose(index, it) }, onOnlineChoose = { draft ->
                val existing = draft.barcode?.let { code -> products.orEmpty().firstOrNull { sameBarcode(it.barcode, code) } }
                val complete = draft.completeFood()
                when {
                    existing != null -> choose(index, existing)
                    complete != null -> saveProduct(complete) { choose(index, it) }
                    else -> { onlineDraft = draft; newProduct = true; clearError() }
                }
            }, initialQuery = if (slots[index].extra) "" else slots[index].plannedName)
            PillButton(stringResource(R.string.nutrition_new_food), { newProduct = true; onlineDraft = null; clearError() },
                Modifier.fillMaxWidth(), style = PillStyle.TONAL, icon = R.drawable.ic_add)
        }
        return
    }

    val included = slots.filterNot { it.omitted }
    val ingredients = included.mapNotNull { it.ingredient() }
    val rawMass = included.map { number(it.grams)?.takeIf { value -> runCatching { BatchMass.units(value) }.isSuccess } }
    val complete = included.isNotEmpty() && ingredients.size == included.size
    val total = if (complete) ingredients.fold(Nutrients.ZERO) { acc, item -> acc + item.nutrients } else null
    val draft = if (complete) runCatching {
        PreparedDishDraft(template.id, template.name, ingredients, requireNotNull(number(cooked)))
    }.getOrNull() else null
    val c = Omb.colors
    val extraLabel = stringResource(R.string.nutrition_extra_ingredient)
    if (weighing) {
        NutritionPage(stringResource(R.string.nutrition_yield_title), { if (!busy) weighing = false }, template.name) {
            Column(Modifier.fillMaxWidth().clip(OmbShapes.hero).background(c.primaryContainer).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.nutrition_raw_mass, fmt(rawMass.filterNotNull().sum(), 1)), color = c.onPrimaryContainer, style = Omb.text.figureM)
                total?.let { Text(amountLine(it), color = c.onPrimaryContainer, style = Omb.text.body) }
            }
            Text(stringResource(R.string.nutrition_recipe_explain), style = Omb.text.body, color = c.textSecondary)
            NutritionField(stringResource(R.string.nutrition_cooked_weight), cooked, decimal = true, onChange = { cooked = it })
            if (draft != null) {
                Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.mintContainer).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.nutrition_per100), style = Omb.text.cardTitle, color = c.onMintContainer)
                    Text(amountLine(draft.facts.per100), style = Omb.text.figureM, color = c.onMintContainer)
                }
            } else if (cooked.isNotBlank()) Text(stringResource(R.string.nutrition_batch_invalid_yield), color = c.error, style = Omb.text.rowSub)
            ErrorLine(failed)
            PillButton(stringResource(R.string.nutrition_batch_save), { draft?.let(save) }, Modifier.fillMaxWidth(),
                enabled = draft != null && !busy, large = true)
        }
        return
    }
    NutritionPage(stringResource(R.string.nutrition_prepare), dismiss, template.name) {
        Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.primaryContainer).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.nutrition_prepare_count, ingredients.size, included.size), style = Omb.text.cardTitle, color = c.onPrimaryContainer)
            if (rawMass.all { it != null }) Text(stringResource(R.string.nutrition_raw_mass, fmt(rawMass.filterNotNull().sum(), 1)), style = Omb.text.figureM, color = c.onPrimaryContainer)
            total?.let { Text(amountLine(it), style = Omb.text.rowSub, color = c.onPrimaryContainer) }
        }
        Text(stringResource(R.string.nutrition_prepare_explain), style = Omb.text.body, color = c.textSecondary)
        slots.forEachIndexed { i, slot ->
            Column(Modifier.fillMaxWidth().clip(OmbShapes.group).background(Omb.colors.surfaceContainer).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (slot.omitted) {
                    ListRow(slot.plannedName, stringResource(R.string.nutrition_ingredient_omitted), trailing = {
                        PillButton(stringResource(R.string.nutrition_ingredient_restore), { change(i) { it.copy(omitted = false) } },
                            style = PillStyle.TONAL)
                    })
                } else {
                    ListRow(slot.plannedName, slot.product?.let { product ->
                        listOfNotNull(product.name, product.brand, product.barcode).distinct().joinToString(" · ")
                    } ?: stringResource(R.string.nutrition_choose_actual),
                        onClick = { picking = i; clearError() }, trailing = {
                            Icon(painterResource(R.drawable.ic_search), null, tint = Omb.colors.textSecondary)
                        })
                    NutritionField(stringResource(R.string.nutrition_actual_grams), slot.grams, decimal = true,
                        onChange = { value -> change(i) { it.copy(grams = value) } })
                    val actual = slot.ingredient()
                    if (actual != null) Text(amountLine(actual.nutrients), color = Omb.colors.textSecondary, style = Omb.text.rowSub)
                    else slot.plannedEstimate?.let {
                        Text(stringResource(R.string.nutrition_estimated_reference, amountLine(it.facts.per100)),
                            color = Omb.colors.textSecondary, style = Omb.text.rowSub)
                    }
                    PillButton(stringResource(if (slot.extra) R.string.nutrition_delete else R.string.nutrition_ingredient_skip), {
                        if (slot.extra) slots = slots.filterIndexed { k, _ -> k != i }
                        else change(i) { it.copy(omitted = true) }
                    }, style = PillStyle.TEXT)
                }
            }
        }
        PillButton(stringResource(R.string.nutrition_extra_ingredient), {
            slots = slots + ActualSlot(extraLabel, grams = "", extra = true)
            picking = slots.lastIndex
        }, Modifier.fillMaxWidth(), style = PillStyle.TONAL, icon = R.drawable.ic_add)
        ErrorLine(failed)
        PillButton(stringResource(R.string.nutrition_prepare_next), { weighing = true }, Modifier.fillMaxWidth(),
            enabled = complete && !busy, large = true)
    }
}

@Composable
internal fun BatchDetails(batch: PreparedDish, ingredients: List<BatchIngredient>, busy: Boolean, failed: Boolean,
    dismiss: () -> Unit, onLog: (Meal) -> Unit, consume: (Double) -> Unit, finish: () -> Unit) {
    val c = Omb.colors
    var familyMass by remember { mutableStateOf("") }
    var showFamily by remember { mutableStateOf(false) }
    var confirmFinish by remember { mutableStateOf(false) }
    val parsed = number(familyMass)?.takeIf { value -> runCatching { BatchMass.units(value) <= batch.remainingUnits }.getOrDefault(false) }
    val date = remember(batch.createdAt) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(batch.createdAt))
    }
    NutritionPage(batch.name, dismiss) {
        Column(Modifier.fillMaxWidth().clip(OmbShapes.hero).background(c.mintContainer).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.nutrition_batch_prepared_at, date), style = Omb.text.meta, color = c.onMintContainer)
            Text(stringResource(R.string.nutrition_batch_available, fmt(batch.remainingGrams, 1)), style = Omb.text.figureL, color = c.onMintContainer)
            Box(Modifier.fillMaxWidth().height(8.dp).clip(OmbShapes.small).background(c.surface.copy(alpha = .55f))) {
                Box(Modifier.fillMaxWidth((batch.remainingUnits.toDouble() / batch.cookedUnits).toFloat())
                    .fillMaxHeight().background(c.onMintContainer))
            }
            Text(stringResource(R.string.nutrition_batch_remaining, fmt(batch.remainingGrams, 1), fmt(batch.cookedGrams, 1)), style = Omb.text.rowSub, color = c.onMintContainer)
            if (batch.remainingUnits > 0) Text(amountLine(batch.facts.portion(batch.remainingGrams)), style = Omb.text.body, color = c.onMintContainer)
            if (batch.remainingUnits > 0) PillButton(stringResource(R.string.nutrition_batch_log),
                { onLog(defaultMeal()) }, Modifier.fillMaxWidth(), enabled = !busy, icon = R.drawable.ic_add, large = true)
        }
        if (batch.remainingUnits > 0) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(stringResource(R.string.nutrition_batch_consume_short), { showFamily = true }, Modifier.weight(1f), enabled = !busy, style = PillStyle.TONAL)
                PillButton(stringResource(R.string.nutrition_finish), { confirmFinish = true }, Modifier.weight(1f), enabled = !busy, style = PillStyle.TONAL)
            }
        } else Text(stringResource(R.string.nutrition_batch_finished), style = Omb.text.cardTitle, color = c.textSecondary)
        Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.nutrition_per100), style = Omb.text.cardTitle, color = c.text)
            Text(amountLine(batch.facts.per100), style = Omb.text.body, color = c.text)
            Text(stringResource(R.string.nutrition_raw_mass, fmt(batch.rawGrams, 1)), style = Omb.text.rowSub, color = c.textSecondary)
        }
        SectionTitle(stringResource(R.string.nutrition_actual_ingredients))
        RowGroup {
            ingredients.forEach { item ->
                row {
                    ListRow(item.productName, listOfNotNull(item.brand, item.plannedName, stringResource(R.string.nutrition_grams_value, fmt(item.grams, 1))).distinct().joinToString(" · "))
                }
            }
        }
        ErrorLine(failed)
    }
    if (showFamily) OmbSheet({ if (!busy) showFamily = false }) {
        Text(stringResource(R.string.nutrition_family_consumption), style = Omb.text.sheetTitle, color = c.text)
        Text(stringResource(R.string.nutrition_family_explain), style = Omb.text.rowSub, color = c.textSecondary)
        Text(stringResource(R.string.nutrition_batch_available, fmt(batch.remainingGrams, 1)), style = Omb.text.figureM, color = c.text)
        NutritionField(stringResource(R.string.nutrition_grams), familyMass, decimal = true, onChange = { familyMass = it })
        if (familyMass.isNotBlank() && parsed == null) Text(stringResource(R.string.nutrition_batch_invalid_mass), color = c.error, style = Omb.text.rowSub)
        PillButton(stringResource(R.string.nutrition_batch_consume), {
            parsed?.let { consume(it); showFamily = false; familyMass = "" }
        }, Modifier.fillMaxWidth(), enabled = parsed != null && !busy, large = true)
    }
    if (confirmFinish) OmbDialog(
        onDismiss = { if (!busy) confirmFinish = false },
        title = { Text(stringResource(R.string.nutrition_finish)) },
        confirmButton = { PillButton(stringResource(R.string.nutrition_finish_confirm_action), { finish(); confirmFinish = false }, enabled = !busy) },
        dismissButton = { PillButton(stringResource(R.string.cancel), { confirmFinish = false }, style = PillStyle.TEXT) },
    ) { Text(stringResource(R.string.nutrition_finish_confirm)) }
}
