package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.family.FamilyConnection
import club.touchtech.openmemeband.family.FamilyManager
import club.touchtech.openmemeband.family.FamilyReceipt
import club.touchtech.openmemeband.family.FamilyRole
import club.touchtech.openmemeband.family.FamilyShareAction
import club.touchtech.openmemeband.health.BatchUsage
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.PortionMeasure
import club.touchtech.openmemeband.health.ProductPreferences
import club.touchtech.openmemeband.health.latestRecipeBatch
import club.touchtech.openmemeband.protocol.nutrition.BatchIngredient
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.BatchPlanSlot
import club.touchtech.openmemeband.protocol.nutrition.CatalogFoodDraft
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.MAX_RECIPE_NOTES
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.PreparedDish
import club.touchtech.openmemeband.protocol.nutrition.PreparedDishDraft
import club.touchtech.openmemeband.protocol.nutrition.PreparedDishEditBasis
import club.touchtech.openmemeband.protocol.nutrition.RecipeEstimate
import club.touchtech.openmemeband.protocol.nutrition.RecipeSlot
import club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate
import club.touchtech.openmemeband.protocol.nutrition.asRecipeEstimate
import club.touchtech.openmemeband.protocol.nutrition.hasPlausibleNutritionMass
import club.touchtech.openmemeband.protocol.nutrition.nutritionName
import club.touchtech.openmemeband.ui.alerts.SearchField
import club.touchtech.openmemeband.ui.components.DeleteButton
import club.touchtech.openmemeband.ui.components.DeleteIconButton
import club.touchtech.openmemeband.ui.components.IconTile
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbDialog
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.TileCard
import club.touchtech.openmemeband.ui.components.ombSurface
import club.touchtech.openmemeband.ui.lists.FilledField
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.Track
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Current dishes and finished batches share a compact row, distinguished by actual inventory. */
@Composable
internal fun BatchCollection(batches: List<PreparedDish>, loaded: Boolean, onBatch: (PreparedDish) -> Unit) {
    val c = Omb.colors
    when {
        !loaded -> Text(stringResource(R.string.nutrition_loading), style = Omb.text.rowSub, color = c.textSecondary)
        batches.isEmpty() -> NutritionStateCard(R.drawable.ic_restaurant, stringResource(R.string.nutrition_stock_empty_title),
            stringResource(R.string.nutrition_batch_empty))
        else -> RowGroup {
            for (batch in batches) row { BatchListRow(batch) { onBatch(batch) } }
        }
    }
}

@Composable
private fun batchDate(batch: PreparedDish): String = remember(batch.createdAt) {
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(batch.createdAt))
}

@Composable
internal fun BatchListRow(batch: PreparedDish, onClick: () -> Unit) {
    val c = Omb.colors
    val hasStock = batch.remainingUnits > 0
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(R.drawable.ic_restaurant, if (hasStock) c.sunContainer else c.surface, if (hasStock) c.onSunContainer else c.textSecondary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(batch.name, style = Omb.text.rowTitle, color = c.text)
                Text(batchDate(batch), style = Omb.text.rowSub, color = c.textSecondary)
                Text(stringResource(R.string.nutrition_stock_left) + " · " +
                    stringResource(R.string.nutrition_grams_value, fmt(batch.remainingGrams, 3)),
                    style = Omb.text.rowSub, color = if (hasStock) c.text else c.textSecondary)
                if (hasStock) DishExpiryLine(batch.expiresOn, true)
            }
            club.touchtech.openmemeband.ui.components.TileChevron(c.textSecondary)
        }
        if (hasStock) Track((batch.remainingUnits.toDouble() / batch.cookedUnits).toFloat(),
            c.surface, c.primary, height = 5.dp)
    }
}

@Composable
internal fun RecipeCollection(templates: List<RecipeTemplate>?, batches: List<PreparedDish>,
    onOpen: (RecipeTemplate) -> Unit) {
    val c = Omb.colors
    var query by remember { mutableStateOf("") }
    if (!templates.isNullOrEmpty()) SearchField(query, { query = it }, placeholder = stringResource(R.string.nutrition_find_recipe),
        clearLabel = stringResource(R.string.nutrition_clear_search))
    if (templates == null) Text(stringResource(R.string.nutrition_loading), color = c.textSecondary)
    else if (templates.isEmpty()) {
        NutritionStateCard(R.drawable.ic_event_note, stringResource(R.string.nutrition_recipe_empty),
            stringResource(R.string.nutrition_recipe_template_explain))
    } else {
        val term = query.trim()
        var matching by remember(templates, term) { mutableStateOf(templates.takeIf { term.isBlank() }) }
        LaunchedEffect(templates, term) {
            if (term.isNotBlank()) {
                delay(120)
                matching = withContext(Dispatchers.Default) {
                    templates.filter { template ->
                        template.name.contains(term, ignoreCase = true) ||
                            template.slots.any { slot -> slot.name.contains(term, ignoreCase = true) }
                    }
                }
            }
        }
        val activeCounts = remember(batches) {
            batches.asSequence().filter { it.remainingUnits > 0 }.groupingBy { it.recipeId }.eachCount()
        }
        var limit by remember(term) { mutableIntStateOf(20) }
        val results = matching
        if (results == null) Text(stringResource(R.string.nutrition_loading), style = Omb.text.rowSub, color = c.textSecondary)
        else if (results.isEmpty()) Text(stringResource(R.string.nutrition_recipe_no_matches), style = Omb.text.rowSub, color = c.textSecondary)
        else {
            RowGroup {
                for (template in results.take(limit)) row {
                    key(template.id) {
                        val count = activeCounts[template.id] ?: 0
                        val subtitle = if (count > 0) stringResource(R.string.nutrition_recipe_active_count, count)
                        else stringResource(R.string.nutrition_recipe_slot_count, template.slots.size)
                        NavRow(template.name, subtitle, icon = R.drawable.ic_event_note,
                            iconContainer = c.roseContainer, iconContent = c.onRoseContainer, onClick = { onOpen(template) })
                    }
                }
            }
            if (results.size > limit) PillButton(stringResource(R.string.nutrition_history_more), { limit += 20 },
                Modifier.fillMaxWidth(), style = PillStyle.TONAL)
        }
    }
}

@Composable
internal fun RecipeDetailsPage(template: RecipeTemplate, batches: List<PreparedDish>, dismiss: () -> Unit,
    onEdit: () -> Unit, onPrepare: () -> Unit, onBatch: (PreparedDish) -> Unit,
    busy: Boolean, failed: Boolean, onDelete: (() -> Unit) -> Unit) {
    val c = Omb.colors
    val related = batches.filter { it.recipeId == template.id }
    val active = related.filter { it.remainingUnits > 0 }
    NutritionPage(template.name, dismiss, subtitle = stringResource(R.string.nutrition_recipe), actions = {
        NutritionShareAction(NutritionSharePayload.Recipe(template))
        IconButton(onClick = onEdit) {
            Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.nutrition_recipe_edit), tint = c.primary)
        }
    }, footer = {
        PillButton(stringResource(R.string.nutrition_prepare), onPrepare, Modifier.fillMaxWidth(), icon = R.drawable.ic_restaurant, large = true)
    }) {
        RecipeSummary(template.estimatedTotal, template.plannedRawGrams, template.estimatedSlots, template.slots.size)
        if (active.isNotEmpty()) {
            SectionTitle(stringResource(R.string.nutrition_batch_current_stock))
            BatchCollection(active, true, onBatch)
        }
        SectionTitle(stringResource(R.string.nutrition_ingredients))
        RowGroup {
            for (slot in template.slots) row {
                ListRow(slot.name, slot.estimatedNutrients?.let { stringResource(R.string.nutrition_estimate_kcal, fmt(it.kcal, 0)) },
                    trailing = { MassValue(slot.plannedGrams) })
            }
        }
        RecipeNotes(template.notes)
        FamilyShareAction("recipe", template.id, template)
        KitchenDeleteAction(recipe = true, id = template.id, busy = busy, failed = failed, onDelete = onDelete)
        FinishedBatchHistory(related, onBatch)
    }
}

@Composable
internal fun FinishedBatchHistory(batches: List<PreparedDish>, onBatch: (PreparedDish) -> Unit) {
    val finished = batches.filter { it.remainingUnits == 0L }
    if (finished.isEmpty()) return
    var show by remember { mutableStateOf(false) }
    var limit by remember { mutableStateOf(10) }
    RowGroup {
        row {
            NavRow(stringResource(R.string.nutrition_finished_history), stringResource(R.string.nutrition_history_count, finished.size),
                icon = R.drawable.ic_history, onClick = { show = !show })
        }
    }
    if (show) {
        BatchCollection(finished.take(limit), true, onBatch)
        if (finished.size > limit) PillButton(stringResource(R.string.nutrition_history_more), { limit += 10 },
            Modifier.fillMaxWidth(), style = PillStyle.TONAL)
    }
}

/** Amount is always in the trailing position, while names and provenance can wrap independently. */
@Composable
private fun MassValue(grams: Double, label: String? = null) {
    Column(horizontalAlignment = Alignment.End) {
        Text(stringResource(R.string.nutrition_grams_value, fmt(grams, 3)), style = Omb.text.rowTitle, color = Omb.colors.text)
        if (label != null) Text(label, style = Omb.text.meta, color = Omb.colors.textSecondary)
    }
}

@Composable
private fun RecipeSummary(total: Nutrients?, raw: Double?, known: Int, count: Int) {
    val detail = listOfNotNull(
        stringResource(R.string.nutrition_weight_plan_short) + " · " + (raw?.let { stringResource(R.string.nutrition_grams_value, fmt(it, 3)) } ?: "—"),
        if (total == null) stringResource(R.string.nutrition_estimate_partial, known, count) else null,
    ).joinToString(" · ").ifBlank { null }
    NutritionPortionCard(total, title = stringResource(R.string.nutrition_recipe_estimate_title), subtitle = detail)
}

@Composable
internal fun RecipeTemplateEditor(existing: RecipeTemplate?, products: List<FoodProduct>?, busy: Boolean, failed: Boolean,
    dismiss: () -> Unit, save: (RecipeTemplate) -> Unit) {
    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var notes by rememberSaveable(existing?.id) { mutableStateOf(existing?.notes.orEmpty()) }
    var slots by rememberSaveable(existing?.id, stateSaver = listSaver<List<SlotDraft>, String>(
        save = { encodeSlotDrafts(it) }, restore = { decodeSlotDrafts(it) },
    )) {
        mutableStateOf(existing?.slots?.map { SlotDraft(it.name, input(it.plannedGrams), it.estimate, autoEstimate = false) } ?: listOf(SlotDraft()))
    }
    var discard by remember { mutableStateOf(false) }
    var expanded by remember(existing?.id) { mutableStateOf(if (existing == null) slots.first().key else null) }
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
            NutritionPage(stringResource(R.string.nutrition_estimate_pick_title), { selecting = null; estimateError = false }, subtitle = slot.name) {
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
        }, notes.trim())
    }.getOrNull()
    val raw = slots.map { number(it.grams)?.takeIf { value -> runCatching { BatchMass.units(value) }.isSuccess } }
    val estimated = if (slots.all { it.estimate != null } && raw.all { it != null })
        slots.zip(raw).fold(Nutrients.ZERO) { acc, (slot, grams) -> acc + requireNotNull(slot.estimate).facts.portion(requireNotNull(grams)) }
    else null
    val changed = if (existing == null) name.isNotBlank() || notes.isNotBlank() || slots.any { it.name.isNotBlank() || it.grams.isNotBlank() }
    else parsed != existing
    NutritionPage(stringResource(if (existing == null) R.string.nutrition_new_recipe else R.string.nutrition_recipe_edit),
        { if (!busy) { if (changed) discard = true else dismiss() } }, footer = {
            ErrorLine(failed)
            PillButton(stringResource(R.string.nutrition_save), { parsed?.let(save) }, Modifier.fillMaxWidth(),
                enabled = parsed != null && !busy, large = true)
        }) {
        NutritionField(stringResource(R.string.nutrition_name), name, onChange = { name = it })
        SectionTitle(stringResource(R.string.nutrition_ingredients))
        RowGroup {
            slots.forEachIndexed { index, slot ->
                row {
                    key(slot.key) {
                        val c = Omb.colors
                        val isOpen = expanded == slot.key
                        if (!isOpen) ListRow(slot.name.ifBlank { stringResource(R.string.nutrition_ingredient_name) },
                            slot.estimate?.let { estimate ->
                                raw[index]?.let { grams ->
                                    stringResource(R.string.nutrition_estimate_kcal, fmt(estimate.facts.portion(grams).kcal, 0))
                                }
                            },
                            onClick = { expanded = slot.key },
                            trailing = {
                                raw[index]?.let { MassValue(it) }
                                Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.nutrition_recipe_edit), tint = c.textSecondary)
                            })
                        else Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            NutritionField(stringResource(R.string.nutrition_ingredient_name), slot.name, container = c.surface,
                                onChange = { value ->
                                    change(index) {
                                        if (it.name.trim().equals(value.trim(), ignoreCase = true)) it.copy(name = value)
                                        else it.copy(name = value, estimate = null, autoEstimate = true)
                                    }
                                })
                            NutritionField(stringResource(R.string.nutrition_grams), slot.grams, decimal = true, container = c.surface,
                                onChange = { value -> change(index) { it.copy(grams = value) } })
                            val estimate = slot.estimate
                            ListRow(stringResource(if (estimate == null) R.string.nutrition_estimate_pick else R.string.nutrition_estimate_per100),
                                estimate?.let { amountLine(it.facts.per100) } ?: stringResource(R.string.nutrition_optional_short),
                                enabled = slot.name.isNotBlank(),
                                onClick = if (slot.name.isNotBlank()) { { selecting = index; estimateError = false } } else null,
                                trailing = {
                                    if (estimate != null) IconButton(onClick = { change(index) { it.copy(estimate = null, autoEstimate = false) } }) {
                                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.nutrition_estimate_remove), tint = c.textSecondary)
                                    } else Icon(painterResource(R.drawable.ic_chevron_right), null, tint = c.textSecondary)
                                })
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (slots.size > 1) DeleteIconButton(stringResource(R.string.nutrition_delete), {
                                    slots = slots.filterIndexed { i, _ -> i != index }; expanded = null
                                })
                                PillButton(stringResource(R.string.nutrition_ingredient_done), { expanded = null }, Modifier.weight(1f),
                                    enabled = slot.name.isNotBlank() && raw[index] != null, style = PillStyle.TONAL)
                            }
                        }
                    }
                }
            }
            row {
                NavRow(stringResource(R.string.nutrition_add_ingredient), icon = R.drawable.ic_add, onClick = {
                    val next = SlotDraft(); slots = slots + next; expanded = next.key
                })
            }
        }
        RecipeSummary(estimated, if (raw.all { it != null }) raw.filterNotNull().sum() else null,
            slots.count { it.estimate != null }, slots.size)
        FilledField(stringResource(R.string.nutrition_recipe_notes), notes, onValue = { notes = it.take(MAX_RECIPE_NOTES) },
            focusUnderlineOnly = true, multiline = true, inputTransformation = {
                for (i in length - 1 downTo 0) {
                    val ch = asCharSequence()[i]
                    if (ch.isISOControl() && ch !in "\n\r\t") delete(i, i + 1)
                }
                if (length > MAX_RECIPE_NOTES) delete(MAX_RECIPE_NOTES, length)
            })
    }
    if (discard) DiscardDraftDialog({ discard = false }, dismiss)
}

@Composable
private fun RecipeNotes(notes: String, collapsible: Boolean = false) {
    if (notes.isNotBlank()) {
        var expanded by rememberSaveable(notes) { mutableStateOf(!collapsible) }
        if (collapsible) RowGroup {
            row {
                NavRow(stringResource(R.string.nutrition_recipe_notes),
                    icon = R.drawable.ic_event_note, onClick = { expanded = !expanded })
            }
        } else SectionTitle(stringResource(R.string.nutrition_recipe_notes))
        if (expanded) TileCard(color = Omb.colors.surfaceContainer, modifier = Modifier.fillMaxWidth(), padding = 16.dp) {
            Text(notes, style = Omb.text.body, color = Omb.colors.text)
        }
    }
}

@Composable
internal fun DiscardDraftDialog(keep: () -> Unit, discard: () -> Unit) {
    OmbDialog(onDismiss = keep, title = { Text(stringResource(R.string.nutrition_discard_title)) },
        confirmButton = { PillButton(stringResource(R.string.nutrition_discard_action), discard, style = PillStyle.TEXT) },
        dismissButton = { PillButton(stringResource(R.string.nutrition_continue_editing), keep) },
    ) { Text(stringResource(R.string.nutrition_discard_hint)) }
}

@Composable
private fun ManualRecipeEstimate(slot: SlotDraft, dismiss: () -> Unit, save: (RecipeEstimate) -> Unit) {
    var kcal by remember { mutableStateOf(slot.estimate?.facts?.per100?.kcal?.let(::input).orEmpty()) }
    var protein by remember { mutableStateOf(slot.estimate?.facts?.per100?.protein?.let(::input).orEmpty()) }
    var fat by remember { mutableStateOf(slot.estimate?.facts?.per100?.fat?.let(::input).orEmpty()) }
    var carbs by remember { mutableStateOf(slot.estimate?.facts?.per100?.carbs?.let(::input).orEmpty()) }
    val candidate = runCatching {
        RecipeEstimate(nutritionName(slot.name), FoodFacts(Nutrients(
            requireNotNull(number(kcal)), requireNotNull(number(protein)), requireNotNull(number(fat)), requireNotNull(number(carbs)),
        )))
    }.getOrNull()
    val invalidMass = candidate != null && candidate.facts != slot.estimate?.facts && !candidate.facts.per100.hasPlausibleNutritionMass()
    val parsed = candidate?.takeUnless { invalidMass }
    NutritionPage(stringResource(R.string.nutrition_estimate_manual_title), dismiss, subtitle = slot.name, footer = {
        PillButton(stringResource(R.string.nutrition_save), { parsed?.let(save) }, Modifier.fillMaxWidth(), enabled = parsed != null, large = true)
    }) {
        SectionTitle(stringResource(R.string.nutrition_estimate_per100))
        NutritionCoreFields(kcal, protein, fat, carbs, { kcal = it }, { protein = it }, { fat = it }, { carbs = it }, per100 = true)
        if (invalidMass) Text(stringResource(R.string.nutrition_invalid_mass), style = Omb.text.rowSub, color = Omb.colors.error)
    }
}

/** One draft stays alive while choosing or creating real products; every reference slot is resolved before cooking. */
@Composable
internal fun PreparationEditor(template: RecipeTemplate, products: List<FoodProduct>?, busy: Boolean, failed: Boolean,
    dismiss: () -> Unit, clearError: () -> Unit,
    saveProduct: (FoodProduct, ProductPreferences?, (FoodProduct) -> Unit) -> Unit,
    preferences: Map<Long, ProductPreferences> = emptyMap(), onFamilySubmitted: () -> Unit, save: (PreparedDishDraft) -> Unit,
    editBasis: PreparedDishEditBasis? = null, liveBatch: PreparedDish? = null) {
    val context = LocalContext.current
    val family = remember { FamilyManager.get(context) }
    val familyState by family.state.collectAsStateWithLifecycle()
    var familySubmitted by rememberSaveable(template.id) { mutableStateOf(false) }
    var familyError by rememberSaveable(template.id) { mutableStateOf(false) }
    LaunchedEffect(familySubmitted, familyState.pending, familyState.receipt, familyState.rejectedDish, familyState.problem) {
        if (familySubmitted && !familyState.pending) {
            when {
                familyState.receipt == FamilyReceipt.ACCEPTED || familyState.rejectedDish != null -> onFamilySubmitted()
                familyState.problem || familyState.receipt == FamilyReceipt.REJECTED -> {
                    familySubmitted = false; familyError = true
                }
            }
        }
    }
    var slots by rememberSaveable(template.id, stateSaver = listSaver<List<ActualSlot>, String>(
        save = { encodePreparation(it) }, restore = { decodePreparation(it) },
    )) { mutableStateOf(editBasis?.let(::initialBatchEditSlots) ?: initialPreparationSlots(template)) }
    var cooked by rememberSaveable(template.id) { mutableStateOf(editBasis?.batch?.cookedGrams?.let { input(it) }.orEmpty()) }
    var dishName by rememberSaveable(template.id) { mutableStateOf(editBasis?.batch?.name ?: template.name) }
    var expiryText by rememberSaveable(template.id) { mutableStateOf(editBasis?.batch?.expiresOn?.toString()) }
    val expiry = expiryText?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    var weighing by rememberSaveable(template.id) { mutableStateOf(false) }
    var previous by remember(template.id) { mutableStateOf<PreviousPreparation?>(null) }
    LaunchedEffect(template.id) {
        if (editBasis == null) previous = withContext(Dispatchers.IO) {
            runCatching { HealthStore.get(context).latestRecipeBatch(template.id) }
                .getOrNull()?.let { PreviousPreparation(it.ingredients, it.plan) }
        }
    }
    val repeat = previous?.let { prior -> products?.let { repeatPreparation(template, prior, it) } }
    var repeatUsed by rememberSaveable(template.id) { mutableStateOf(false) }
    var replaceWithLast by remember { mutableStateOf(false) }
    var scaling by remember { mutableStateOf(false) }
    var factor by rememberSaveable(template.id) { mutableStateOf("1") }
    val modified = if (editBasis != null) true else slots.any { it.product != null || it.omitted || it.extra } ||
        slots.map { it.plannedGrams } != template.slots.map { it.plannedGrams } || cooked.isNotBlank() || dishName != template.name || expiry != null
    fun useLast(candidate: List<ActualSlot>) {
        slots = candidate
        cooked = ""
        repeatUsed = true
        replaceWithLast = false
        clearError()
    }
    var discard by remember(template.id) { mutableStateOf(false) }
    var picking by rememberSaveable(template.id) { mutableStateOf<Int?>(null) }
    var editing by rememberSaveable(template.id) { mutableStateOf<Int?>(null) }
    var editGrams by rememberSaveable(template.id) { mutableStateOf("") }
    var newProduct by remember { mutableStateOf(false) }
    var onlineDraft by remember { mutableStateOf<CatalogFoodDraft?>(null) }
    fun change(index: Int, update: (ActualSlot) -> ActualSlot) {
        slots = slots.mapIndexed { i, draft -> if (i == index) update(draft) else draft }
    }
    fun choose(index: Int, product: FoodProduct) {
        if (index !in slots.indices || picking != index) return
        change(index) { it.select(product) }
        editing = index
        editGrams = slots[index].grams
        newProduct = false
        onlineDraft = null
        picking = null
        clearError()
    }
    fun cancelPick(index: Int) {
        if (busy) return
        if (slots[index].extra && slots[index].product == null) slots = slots.filterIndexed { i, _ -> i != index }
        picking = null
        clearError()
    }
    val index = picking
    if (index != null) {
        if (newProduct) {
            ProductEditor(null, onlineDraft, busy, failed, dismiss = {
                if (!busy) { newProduct = false; onlineDraft = null; clearError() }
            }, knownProducts = products, save = { product, measures -> saveProduct(product, measures) { choose(index, it) } })
        } else NutritionPage(stringResource(R.string.nutrition_choose_product_short), { cancelPick(index) }, subtitle = slots[index].plannedName) {
            ProductList(products, onChoose = { if (!busy) choose(index, it) }, onOnlineChoose = { draft ->
                if (busy) return@ProductList
                val existing = draft.barcode?.let { code -> products.orEmpty().firstOrNull { sameBarcode(it.barcode, code) } }
                val complete = draft.completeFood()
                when {
                    existing != null -> choose(index, existing)
                    complete != null -> saveProduct(complete, null) { choose(index, it) }
                    else -> { onlineDraft = draft; newProduct = true; clearError() }
                }
            }, initialQuery = if (slots[index].product != null || slots[index].extra) ""
            else slots[index].previousProductName ?: slots[index].plannedName,
                onKnownCatalogChoose = { product, _ -> if (!busy) choose(index, product) })
            PillButton(stringResource(R.string.nutrition_new_food), { newProduct = true; onlineDraft = null; clearError() },
                Modifier.fillMaxWidth(), style = PillStyle.TONAL, icon = R.drawable.ic_add, enabled = !busy)
        }
        return
    }

    val c = Omb.colors
    editing?.let { i ->
        val slot = slots[i]
        val product = slot.product
        var amount by remember(i, product?.id) { mutableStateOf(PortionAmount(editGrams)) }
        val savedPrefs = preferences[product?.id] ?: ProductPreferences()
        val effectivePrefs = savedPrefs
        val mass = amount.grams(effectivePrefs)?.let { parseBatchMass(input(it)) }
        fun updateAmount(value: PortionAmount, prefs: ProductPreferences = effectivePrefs) {
            amount = value
            editGrams = value.grams(prefs)?.let(::input).orEmpty()
        }
        NutritionPage(slot.plannedName, { editing = null }, subtitle = stringResource(R.string.nutrition_actual_weight_title), footer = {
            PillButton(stringResource(R.string.nutrition_ingredient_done), {
                if (mass != null && product != null) {
                    change(i) { it.confirm(mass) }
                    editing = null
                }
            }, Modifier.fillMaxWidth(), enabled = mass != null && product != null && !busy, large = true)
        }) {
            if (product != null) RowGroup {
                row {
                    NavRow(stringResource(R.string.nutrition_replace_product),
                        listOfNotNull(product.name, product.brand).distinct().joinToString(" · "),
                        icon = R.drawable.ic_restaurant, onClick = {
                            editing = null; picking = i; clearError()
                        })
                }
            }
            slot.plannedGrams?.let { planned ->
                RowGroup { row { ListRow(stringResource(R.string.nutrition_weight_plan_short), trailing = { MassValue(planned) }) } }
            }
            PortionAmountFields(amount, effectivePrefs, busy, allowUnits = product != null, onChange = { updateAmount(it) })
            if (amount.text.isNotBlank() && mass == null) Text(stringResource(R.string.nutrition_portion_invalid_mass),
                style = Omb.text.rowSub, color = c.error)
            if (product != null && mass != null) NutritionPortionCard(product.facts.portion(mass))
            if (slot.extra) DeleteButton(stringResource(R.string.nutrition_delete), {
                slots = slots.filterIndexed { k, _ -> k != i }; editing = null
            }, Modifier.fillMaxWidth())
            else PillButton(stringResource(R.string.nutrition_ingredient_skip), {
                change(i) { it.copy(omitted = true) }; editing = null
            }, Modifier.fillMaxWidth(), style = PillStyle.TEXT, icon = R.drawable.ic_visibility_off)
        }
        return
    }

    val included = slots.filterNot { it.omitted }
    val ingredients = included.mapNotNull { it.ingredient() }
    val complete = included.isNotEmpty() && ingredients.size == included.size
    val total = if (complete) ingredients.fold(Nutrients.ZERO) { acc, item -> acc + item.nutrients } else null
    val validDishName = runCatching { nutritionName(dishName) }.isSuccess
    val currentBatch = liveBatch ?: editBasis?.batch
    val editStale = editBasis != null && currentBatch != null && !editBasis.matches(currentBatch, editBasis.ingredients, editBasis.plan)
    val draft = (if (editBasis != null && currentBatch != null) buildEditedDraft(editBasis, slots, cooked, dishName, currentBatch)
    else buildPreparedDraft(template, slots, cooked, dishName))?.copy(expiresOn = expiry)
    val alreadyUsed = currentBatch?.let { it.cookedUnits - it.remainingUnits }
    val insufficientYield = alreadyUsed?.let { used -> parseBatchMass(cooked)?.let { BatchMass.units(it) < used } } == true
    val extraLabel = stringResource(R.string.nutrition_extra_ingredient)
    if (weighing) {
        NutritionPage(stringResource(R.string.nutrition_yield_title), {
            if (!busy && !familySubmitted) weighing = false
            else if (familySubmitted && familyState.pendingStored) onFamilySubmitted()
        }, template.name, footer = {
            ErrorLine(failed)
            if (!familySubmitted) PillButton(stringResource(if (editBasis == null) R.string.nutrition_batch_save else R.string.nutrition_save), { draft?.let(save) }, Modifier.fillMaxWidth(),
                enabled = draft != null && !busy && !familySubmitted, large = true)
            if (editBasis == null && familyState.role is FamilyRole.Guest) {
                if (familySubmitted && familyState.pendingStored) {
                    PillButton(stringResource(R.string.family_pending_back), onFamilySubmitted, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
                } else if (!familySubmitted) PillButton(stringResource(R.string.family_prepare), {
                    if (draft != null) {
                        familyError = !family.publishDish(draft.copy(expiresOn = null))
                        familySubmitted = !familyError
                    }
                }, Modifier.fillMaxWidth(), enabled = draft != null && !busy && !familySubmitted && !familyState.pending &&
                    familyState.rejectedDish == null && familyState.connection == FamilyConnection.CONNECTED, style = PillStyle.TONAL)
            }
        }) {
            if (familySubmitted) Text(stringResource(if (familyState.legacyDishNames && dishName.trim() != template.name)
                R.string.family_dish_name_update_peer else R.string.family_pending), color = c.textSecondary, style = Omb.text.rowSub)
            else if (familyError) Text(stringResource(R.string.family_operation_error), color = c.error, style = Omb.text.rowSub)
            if (familySubmitted || busy) RowGroup {
                row { ListRow(stringResource(R.string.nutrition_batch_name), dishName.trim()) }
            } else NutritionField(stringResource(R.string.nutrition_batch_name), dishName, onChange = { dishName = it })
            if (!validDishName) Text(stringResource(R.string.nutrition_batch_name_required), style = Omb.text.rowSub, color = c.error)
            DishExpiryEditor(expiry, !busy && !familySubmitted) { expiryText = it?.toString() }
            if (editBasis != null) {
                val spent = requireNotNull(alreadyUsed)
                Text(stringResource(R.string.nutrition_batch_edit_history_hint), style = Omb.text.rowSub, color = c.textSecondary)
                RowGroup {
                    row { ListRow(stringResource(R.string.nutrition_batch_already_used), trailing = { MassValue(BatchMass.grams(spent)) }) }
                    draft?.let { corrected ->
                        row {
                            ListRow(stringResource(R.string.nutrition_stock_left), trailing = {
                                MassValue(BatchMass.grams(BatchMass.units(corrected.cookedGrams) - spent))
                            })
                        }
                    }
                }
            }
            RowGroup {
                row { ListRow(stringResource(R.string.nutrition_weight_raw), trailing = { MassValue(ingredients.sumOf { it.grams }) }) }
                row { ListRow(stringResource(R.string.nutrition_batch_total), total?.let { amountLine(it) }) }
            }
            if (familySubmitted && draft != null) RowGroup {
                row { ListRow(stringResource(R.string.nutrition_weight_cooked), trailing = { MassValue(draft.cookedGrams) }) }
            } else NutritionField(stringResource(R.string.nutrition_cooked_weight), cooked, decimal = true, onChange = { cooked = it })
            Text(stringResource(R.string.nutrition_yield_hint), style = Omb.text.rowSub, color = c.textSecondary)
            if (draft != null) NutritionPortionCard(draft.facts.per100, stringResource(R.string.nutrition_per100))
            else if (editStale) Text(stringResource(R.string.nutrition_batch_edit_stale), color = c.error, style = Omb.text.rowSub)
            else if (insufficientYield) Text(stringResource(R.string.nutrition_batch_edit_minimum), color = c.error, style = Omb.text.rowSub)
            else if (validDishName && cooked.isNotBlank()) Text(stringResource(R.string.nutrition_batch_invalid_yield), color = c.error, style = Omb.text.rowSub)
        }
        return
    }
    NutritionPage(if (editBasis == null) template.name else stringResource(R.string.nutrition_batch_edit), {
        if (!busy) {
            if (modified) discard = true else dismiss()
        }
    }, subtitle = if (editBasis == null) stringResource(R.string.nutrition_prepare_stage) else editBasis.batch.name, footer = {
        ErrorLine(failed)
        PillButton(stringResource(R.string.nutrition_prepare_next), { weighing = true }, Modifier.fillMaxWidth(),
            enabled = complete && !busy, large = true)
    }) {
        TileCard(color = c.surfaceContainer, modifier = Modifier.fillMaxWidth(), padding = 16.dp,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.nutrition_prepare_count, ingredients.size, included.size), style = Omb.text.cardTitle, color = c.text)
            Track(if (included.isEmpty()) 0f else ingredients.size.toFloat() / included.size, c.surface, c.primary, height = 6.dp)
            if (complete) Text(stringResource(R.string.nutrition_raw_mass, fmt(ingredients.sumOf { it.grams }, 3)),
                style = Omb.text.rowSub, color = c.textSecondary)
        }
        if (editBasis == null) RowGroup {
            if (repeat != null && !repeatUsed) row {
                NavRow(stringResource(R.string.nutrition_prepare_repeat),
                    stringResource(R.string.nutrition_prepare_repeat_hint), icon = R.drawable.ic_history,
                    onClick = { if (modified) replaceWithLast = true else useLast(repeat) })
            }
            row {
                NavRow(stringResource(R.string.nutrition_prepare_scale),
                    icon = R.drawable.ic_scale, onClick = { factor = "1"; scaling = true })
            }
        }
        if (editBasis == null) RecipeNotes(template.notes, collapsible = true)
        SectionTitle(stringResource(R.string.nutrition_ingredients))
        RowGroup {
            slots.forEachIndexed { i, slot ->
                row {
                    key(slot.key) {
                        val product = slot.product
                        val actual = slot.ingredient()
                        val title = if (slot.extra) product?.name ?: slot.previousProductName ?: slot.plannedName else slot.plannedName
                        val status = when {
                            slot.omitted -> stringResource(R.string.nutrition_ingredient_omitted)
                            product == null -> slot.previousProductName?.let { stringResource(R.string.nutrition_previous_product_missing, it) }
                                ?: stringResource(R.string.nutrition_choose_product_short)
                            actual == null -> stringResource(R.string.nutrition_confirm_actual_weight)
                            else -> listOfNotNull(product.name.takeUnless { slot.extra || it.equals(slot.plannedName, true) }, product.brand)
                                .distinct().joinToString(" · ").ifBlank { stringResource(R.string.nutrition_actual_product_selected) }
                        }
                        val canSkip = product == null && !slot.extra && !slot.omitted
                        val plannedStatus = if (canSkip) slot.plannedGrams?.let {
                            stringResource(R.string.nutrition_planned_grams, fmt(it, 3))
                        } else null
                        ListRow(title, listOfNotNull(status, plannedStatus).joinToString("\n"), leading = {
                            IconTile(when {
                                slot.omitted -> R.drawable.ic_visibility_off
                                actual != null -> R.drawable.ic_check_circle
                                product != null -> R.drawable.ic_scale
                                else -> R.drawable.ic_search
                            }, if (actual != null && !slot.omitted) c.mintContainer else c.surface,
                                if (actual != null && !slot.omitted) c.onMintContainer else c.textSecondary)
                        }, onClick = {
                            if (slot.omitted) change(i) { it.copy(omitted = false, confirmed = false) }
                            else if (product == null) { picking = i; clearError() } else { editing = i; editGrams = slot.grams }
                        }, trailing = {
                            if (!slot.omitted && !canSkip) {
                                if (actual != null) MassValue(actual.grams, stringResource(R.string.nutrition_mass_actual))
                                else if (slot.previousProductName != null) parseBatchMass(slot.grams)?.let {
                                    MassValue(it, stringResource(R.string.nutrition_prepare_previous_mass))
                                } else slot.plannedGrams?.let { MassValue(it, stringResource(R.string.nutrition_mass_plan)) }
                            }
                            if (slot.omitted) PillButton(stringResource(R.string.nutrition_ingredient_restore), {
                                change(i) { it.copy(omitted = false, confirmed = false) }
                            }, style = PillStyle.TEXT)
                            else if (canSkip) PillButton(stringResource(R.string.nutrition_ingredient_skip_short), {
                                change(i) { it.copy(omitted = true, confirmed = false) }
                            }, style = PillStyle.TEXT)
                            else Icon(painterResource(R.drawable.ic_chevron_right), null, tint = c.textSecondary)
                        })
                    }
                }
            }
            row {
                NavRow(extraLabel, icon = R.drawable.ic_add, onClick = {
                    slots = slots + ActualSlot(extraLabel, grams = "", extra = true)
                    picking = slots.lastIndex
                })
            }
        }
        if (complete && total != null) RowGroup {
            row { ListRow(stringResource(R.string.nutrition_batch_total), amountLine(total)) }
        }
    }
    if (discard) DiscardDraftDialog({ discard = false }, dismiss)
    if (replaceWithLast && repeat != null) OmbDialog(
        onDismiss = { replaceWithLast = false },
        title = { Text(stringResource(R.string.nutrition_prepare_repeat)) },
        confirmButton = { PillButton(stringResource(R.string.nutrition_prepare_repeat), { useLast(repeat) }) },
        dismissButton = { PillButton(stringResource(R.string.nutrition_continue_editing), { replaceWithLast = false }, style = PillStyle.TEXT) },
    ) {
        Text(stringResource(R.string.nutrition_prepare_repeat_replace))
    }
    if (scaling) {
        val scaled = scalePreparation(slots, factor)
        OmbDialog(onDismiss = { scaling = false },
            title = { Text(stringResource(R.string.nutrition_prepare_scale)) },
            confirmButton = {
                PillButton(stringResource(R.string.nutrition_prepare_apply_scale), {
                    scaled?.let { slots = it; cooked = ""; scaling = false; clearError() }
                }, enabled = scaled != null)
            },
            dismissButton = {
                PillButton(stringResource(R.string.nutrition_continue_editing), { scaling = false }, style = PillStyle.TEXT)
            },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.nutrition_prepare_scale_hint), style = Omb.text.rowSub, color = c.textSecondary)
                NutritionField(stringResource(R.string.nutrition_prepare_factor), factor, decimal = true, onChange = { factor = it })
                if (scaled == null) {
                    Text(stringResource(R.string.nutrition_prepare_scale_invalid), style = Omb.text.rowSub, color = c.error)
                } else scaled.mapNotNull { it.plannedGrams }.sum().takeIf { it > 0 }?.let {
                    Text(stringResource(R.string.nutrition_prepare_scaled_plan, fmt(it, 3)), style = Omb.text.body, color = c.text)
                }
            }
        }
    }
}

@Composable
internal fun BatchDetails(batch: PreparedDish, ingredients: List<BatchIngredient>?, plan: List<BatchPlanSlot>?, usage: BatchUsage?,
    recipe: RecipeTemplate?, busy: Boolean, failed: Boolean,
    dismiss: () -> Unit, onRecipe: (() -> Unit)?, onLog: (Meal) -> Unit, consume: (Double, () -> Unit) -> Unit,
    finish: (() -> Unit) -> Unit, onDelete: (() -> Unit) -> Unit, onEdit: (() -> Unit)? = null) {
    val c = Omb.colors
    var familyMass by remember { mutableStateOf("") }
    var showFamily by remember { mutableStateOf(false) }
    var confirmFinish by remember { mutableStateOf(false) }
    val parsed = number(familyMass)?.takeIf { value -> runCatching { BatchMass.units(value) <= batch.remainingUnits }.getOrDefault(false) }
    val used = batch.cookedUnits - batch.remainingUnits
    val hasStock = batch.remainingUnits > 0
    // A concurrent diary edit or incomplete legacy data must never produce a fictional breakdown.
    val verifiedUsage = usage?.takeIf { it.diaryUnits >= 0 && it.otherUnits >= 0 && it.diaryUnits + it.otherUnits == used }
    val share = remember(batch, ingredients, plan) {
        if (!ingredients.isNullOrEmpty() && plan != null)
            runCatching { PreparedDishDraft(batch.recipeId, batch.name, ingredients, batch.cookedGrams, plan, recipeName = batch.recipeName) }.getOrNull()
        else null
    }
    NutritionPage(batch.name, dismiss, subtitle = batchDate(batch), actions = {
        share?.let { NutritionShareAction(NutritionSharePayload.Dish(it), enabled = !busy) }
        onEdit?.let { edit ->
            IconButton(onClick = edit, enabled = !busy) {
                Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.nutrition_batch_edit), tint = c.primary)
            }
        }
    }) {
        Column(Modifier.fillMaxWidth().ombSurface(c.surfaceContainer, OmbShapes.hero).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(if (hasStock) R.string.nutrition_stock_left else R.string.nutrition_batch_finished),
                style = Omb.text.cardTitle, color = c.text)
            Text(stringResource(R.string.nutrition_grams_value, fmt(batch.remainingGrams, 3)),
                style = Omb.text.figureL, color = c.primary)
            Track((batch.remainingUnits.toDouble() / batch.cookedUnits).toFloat(),
                c.textSecondary.copy(alpha = .18f), c.primary, height = 5.dp)
            Text(stringResource(R.string.nutrition_cooked_total, fmt(batch.cookedGrams, 3)), style = Omb.text.rowSub, color = c.textSecondary)
            if (hasStock) {
                ErrorLine(failed)
                PillButton(stringResource(R.string.nutrition_batch_log_short), { onLog(defaultMeal()) },
                    Modifier.fillMaxWidth(), enabled = !busy, icon = R.drawable.ic_add, large = true)
            }
        }
        if (batch.expiresOn != null) {
            RowGroup {
                row {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.dish_expiry_title), style = Omb.text.rowTitle, color = c.text)
                        DishExpiryLine(batch.expiresOn, hasStock)
                        Text(stringResource(R.string.dish_expiry_hint), style = Omb.text.rowSub, color = c.textSecondary)
                    }
                }
            }
        }
        FamilyShareAction("batch", batch.id, hasExtras = batch.facts.per100.hasExtras)
        if (hasStock) RowGroup {
            row {
                NavRow(stringResource(R.string.nutrition_batch_consume_short), stringResource(R.string.nutrition_other_consumption_short),
                    icon = R.drawable.ic_restaurant, enabled = !busy, onClick = { showFamily = true })
            }
            row {
                NavRow(stringResource(R.string.nutrition_finish), icon = R.drawable.ic_check_circle,
                    iconContainer = c.sunContainer, iconContent = c.onSunContainer, enabled = !busy, onClick = { confirmFinish = true })
            }
        }
        if (verifiedUsage != null && used > 0) RowGroup {
            row { ListRow(stringResource(R.string.nutrition_my_logged_mass), trailing = { MassValue(BatchMass.grams(verifiedUsage.diaryUnits)) }) }
            row { ListRow(stringResource(R.string.nutrition_other_consumption_short), trailing = { MassValue(BatchMass.grams(verifiedUsage.otherUnits)) }) }
        } else if (used > 0) RowGroup {
            row { ListRow(stringResource(R.string.nutrition_weight_used), trailing = { MassValue(BatchMass.grams(used)) }) }
        }
        NutritionPortionCard(batch.facts.per100, stringResource(R.string.nutrition_per100))
        SectionTitle(stringResource(R.string.nutrition_ingredients))
        RowGroup {
            row {
                ListRow(recipe?.name ?: batch.name, stringResource(if (onRecipe != null) R.string.nutrition_original_recipe else R.string.nutrition_recipe_snapshot_name),
                    leading = { IconTile(R.drawable.ic_event_note, c.roseContainer, c.onRoseContainer) },
                    onClick = onRecipe,
                    trailing = if (onRecipe != null) { { Icon(painterResource(R.drawable.ic_chevron_right), null, tint = c.textSecondary) } } else null)
            }
            if (!plan.isNullOrEmpty()) row {
                ListRow(stringResource(R.string.nutrition_weight_plan_short), trailing = { MassValue(plan.sumOf { it.plannedGrams }) })
            }
            row { ListRow(stringResource(R.string.nutrition_weight_raw), trailing = { MassValue(batch.rawGrams) }) }
        }
        if (ingredients == null || plan == null) {
            Text(stringResource(R.string.nutrition_loading), color = c.textSecondary, style = Omb.text.rowSub)
        } else if (plan.isEmpty()) {
            Text(stringResource(R.string.nutrition_legacy_plan_missing), color = c.textSecondary, style = Omb.text.rowSub)
            RowGroup { for (item in ingredients) row { ActualIngredientRow(item) } }
        } else {
            val mapped = plan.mapNotNull { it.actualIndex }.toSet()
            RowGroup {
                for (slot in plan) row {
                    val actual = slot.actualIndex?.let(ingredients::getOrNull)
                    val planned = stringResource(R.string.nutrition_planned_grams, fmt(slot.plannedGrams, 3))
                    val detail = if (actual == null) stringResource(R.string.nutrition_ingredient_omitted)
                    else listOfNotNull(actual.productName.takeUnless { it.equals(slot.name, true) }, actual.brand)
                        .distinct().joinToString(" · ").ifBlank { stringResource(R.string.nutrition_actual_product_selected) }
                    ListRow(slot.name, "$planned\n$detail", trailing = {
                        if (actual != null) MassValue(actual.grams, stringResource(R.string.nutrition_mass_actual))
                        else Icon(painterResource(R.drawable.ic_visibility_off), null, tint = c.textSecondary)
                    })
                }
                for ((index, item) in ingredients.withIndex()) if (index !in mapped) row {
                    ActualIngredientRow(item, extra = true)
                }
            }
        }
        KitchenDeleteAction(recipe = false, id = batch.id, busy = busy, failed = failed, onDelete = onDelete)
        if (!hasStock) ErrorLine(failed)
    }
    if (showFamily) OmbSheet({ if (!busy) showFamily = false }) {
        Text(stringResource(R.string.nutrition_batch_consume_short), style = Omb.text.sheetTitle, color = c.text)
        Text(stringResource(R.string.nutrition_batch_available, fmt(batch.remainingGrams, 3)), style = Omb.text.rowSub, color = c.textSecondary)
        NutritionField(stringResource(R.string.nutrition_grams), familyMass, decimal = true, onChange = { familyMass = it })
        if (familyMass.isNotBlank() && parsed == null) Text(stringResource(R.string.nutrition_batch_invalid_mass), color = c.error, style = Omb.text.rowSub)
        Text(stringResource(R.string.nutrition_family_explain), style = Omb.text.rowSub, color = c.textSecondary)
        ErrorLine(failed)
        PillButton(stringResource(R.string.nutrition_batch_consume), {
            parsed?.let { consume(it) { showFamily = false; familyMass = "" } }
        }, Modifier.fillMaxWidth(), enabled = parsed != null && !busy, large = true)
    }
    if (confirmFinish) OmbDialog(
        onDismiss = { if (!busy) confirmFinish = false },
        title = { Text(stringResource(R.string.nutrition_finish)) },
        confirmButton = { PillButton(stringResource(R.string.nutrition_finish_confirm_action), { finish { confirmFinish = false } }, enabled = !busy) },
        dismissButton = { PillButton(stringResource(R.string.cancel), { confirmFinish = false }, style = PillStyle.TEXT, enabled = !busy) },
    ) {
        Column {
            Text(stringResource(R.string.nutrition_finish_confirm))
            ErrorLine(failed)
        }
    }
}

@Composable
private fun ActualIngredientRow(item: BatchIngredient, extra: Boolean = false) {
    ListRow(item.productName, listOfNotNull(if (extra) stringResource(R.string.nutrition_extra_ingredient) else item.plannedName,
        item.brand).distinct().joinToString(" · "), trailing = { MassValue(item.grams, stringResource(R.string.nutrition_mass_actual)) })
}
