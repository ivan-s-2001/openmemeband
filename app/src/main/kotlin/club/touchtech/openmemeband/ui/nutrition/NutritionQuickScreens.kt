package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.PortionMeasure
import club.touchtech.openmemeband.health.ProductPreferences
import club.touchtech.openmemeband.health.canTransferDiaryEntry
import club.touchtech.openmemeband.health.measureGrams
import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.ui.components.EqualHeightCards
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.Segmented
import club.touchtech.openmemeband.ui.lists.PickDateDialog
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.dayName
import java.time.LocalDate

/** Copy is detached; move retains the original entry and all stock links without another withdrawal. */
@Composable
internal fun TransferDiaryPage(entry: FoodEntry, vm: NutritionViewModel, busy: Boolean, failed: Boolean,
    back: () -> Unit, done: (LocalDate, Meal) -> Unit) {
    var day by remember { mutableStateOf(entry.day) }
    var meal by remember { mutableStateOf(entry.meal) }
    var copying by remember { mutableStateOf(false) }
    val destinationFlow = remember(day) { vm.mealDay(day) }
    val destination by destinationFlow.collectAsStateWithLifecycle(initialValue = null)
    val available = destination?.takeIf { it.diary.date == day }?.let { it.plan.visible(listOf(entry.meal)) }.orEmpty()
    val valid = canTransferDiaryEntry(entry, day, meal, LocalDate.now()) && meal in available
    NutritionPage(stringResource(R.string.nutrition_transfer_title), back, subtitle = entry.name, footer = {
        ErrorLine(failed)
        PillButton(stringResource(if (copying) R.string.nutrition_duplicate_entry else R.string.nutrition_move_entry), {
            if (copying) vm.repeatEntries(listOf(entry), day, meal) { done(day, meal) }
            else vm.moveEntry(entry, day, meal) { done(day, meal) }
        }, Modifier.fillMaxWidth(), enabled = !busy && valid, large = true)
    }) {
        Segmented(listOf(false to stringResource(R.string.nutrition_move_entry), true to stringResource(R.string.nutrition_duplicate_entry)),
            copying, { if (!busy) copying = it }, Modifier.fillMaxWidth(), equalWidth = true)
        DiaryDateRow(day, LocalDate.now(), enabled = !busy) { day = it }
        NutritionMealChoices(meal, available, !busy) { meal = it }
        NutritionPortionCard(entry.nutrients)
        if (copying && (entry.batchId != null || entry.catalogSource == "family_local")) {
            Text(stringResource(R.string.nutrition_repeat_stock_note), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
    }
}

@Composable
private fun DiaryDateRow(day: LocalDate, latest: LocalDate, enabled: Boolean, select: (LocalDate) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    RowGroup {
        row {
            ListRow(stringResource(R.string.nutrition_quick_date), dayName(day), enabled = enabled, onClick = { choosing = true },
                trailing = { Icon(painterResource(R.drawable.ic_calendar_today), null, tint = Omb.colors.primary) })
        }
    }
    if (choosing) PickDateDialog(day, select, { choosing = false }, latest = latest)
}

/** Same meal selector in repeat, transfer, portions and imported meals. The 2-up
 * layout accommodates translated snack names; larger fonts get one item per row. */
@Composable
internal fun NutritionMealChoices(meal: Meal, choices: List<Meal>, enabled: Boolean, select: (Meal) -> Unit) {
    NutritionChoiceRows(choices, meal, enabled, label = { mealLabel(it) }, select = select)
}

@Composable
private fun <T> NutritionChoiceRows(choices: List<T>, selected: T, enabled: Boolean,
    label: @Composable (T) -> String, select: (T) -> Unit) {
    EqualHeightCards(choices, maxColumns = 2, minWidth = 128.dp, gap = 6.dp) { item, modifier ->
        PillButton(label(item), { select(item) }, modifier, enabled = enabled,
            style = if (item == selected) PillStyle.FILLED else PillStyle.TONAL)
    }
}

@Composable
internal fun FavoriteProductAction(favorite: Boolean, busy: Boolean, toggle: () -> Unit) {
    IconButton(onClick = toggle, enabled = !busy) {
        Icon(painterResource(if (favorite) R.drawable.ic_star else R.drawable.ic_star_outline),
            stringResource(if (favorite) R.string.nutrition_unfavorite else R.string.nutrition_favorite),
            tint = if (favorite) Omb.colors.primary else Omb.colors.textSecondary)
    }
}

@Composable
internal fun measureLabel(measure: PortionMeasure): String = stringResource(when (measure) {
    PortionMeasure.GRAMS -> R.string.nutrition_measure_g
    PortionMeasure.SERVING -> R.string.nutrition_measure_serving
    PortionMeasure.PIECE -> R.string.nutrition_measure_piece
    PortionMeasure.PACKAGE -> R.string.nutrition_measure_package
    PortionMeasure.ML -> R.string.nutrition_measure_ml
})

@Composable
private fun unitShortLabel(measure: PortionMeasure): String = stringResource(when (measure) {
    PortionMeasure.GRAMS -> R.string.nutrition_measure_g
    PortionMeasure.SERVING -> R.string.nutrition_measure_short_serving
    PortionMeasure.PIECE -> R.string.nutrition_measure_short_piece
    PortionMeasure.PACKAGE -> R.string.nutrition_measure_short_package
    PortionMeasure.ML -> R.string.nutrition_measure_ml
})

/** One trailing selector, the same native filled field as the rest of the app.
 * Unknown conversions open an editor; they do not activate an invalid amount. */
@Composable
private fun PortionUnitMenu(preferences: ProductPreferences, selected: PortionMeasure, busy: Boolean,
    choose: (PortionMeasure) -> Unit, configure: (PortionMeasure) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val description = stringResource(R.string.nutrition_measure_select, measureLabel(selected))
    val c = Omb.colors
    Box {
        Row(
            Modifier.heightIn(min = 44.dp).widthIn(min = 60.dp)
                .clip(RoundedCornerShape(12.dp)).background(c.surface)
                .clickable(enabled = !busy, role = Role.DropdownList) { open = true }
                .semantics { contentDescription = description }
                .padding(start = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(unitShortLabel(selected), style = Omb.text.body, color = c.text)
            Icon(painterResource(R.drawable.ic_expand_more), null, Modifier.size(18.dp), tint = c.textSecondary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = c.surfaceContainer) {
            for (unit in PortionMeasure.entries.sortedBy { if (preferences.gramsPerUnit(it) == null) 1 else 0 }) {
                val factor = preferences.gramsPerUnit(unit)
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(if (unit == PortionMeasure.GRAMS) stringResource(R.string.nutrition_grams) else measureLabel(unit),
                                style = Omb.text.body, color = c.text)
                            if (unit != PortionMeasure.GRAMS) {
                                val detail = when {
                                    factor == null -> stringResource(R.string.nutrition_measure_set_weight)
                                    unit == PortionMeasure.ML -> stringResource(R.string.nutrition_measure_density_value, fmt(factor * 100, 3))
                                    else -> stringResource(R.string.nutrition_grams_value, fmt(factor, 3))
                                }
                                Text(detail, style = Omb.text.rowSub, color = c.textSecondary)
                            }
                        }
                    },
                    trailingIcon = if (selected == unit) {
                        { Icon(painterResource(R.drawable.ic_check), null, tint = c.primary) }
                    } else null,
                    enabled = !busy,
                    onClick = {
                        open = false
                        if (factor != null) choose(unit) else configure(unit)
                    },
                )
            }
            if (preferences.measures.size > 1) DropdownMenuItem(
                text = { Text(stringResource(R.string.nutrition_measure_other), style = Omb.text.body, color = c.primary) },
                enabled = !busy,
                onClick = {
                    open = false
                    configure(selected.takeUnless { it == PortionMeasure.GRAMS } ?: preferences.measures.first { it != PortionMeasure.GRAMS })
                },
            )
        }
    }
}

@Composable
private fun measureMassLabel(measure: PortionMeasure): String = stringResource(when (measure) {
    PortionMeasure.GRAMS -> R.string.nutrition_grams
    PortionMeasure.SERVING -> R.string.nutrition_measure_serving_mass
    PortionMeasure.PIECE -> R.string.nutrition_measure_piece_mass
    PortionMeasure.PACKAGE -> R.string.nutrition_measure_package_mass
    PortionMeasure.ML -> R.string.nutrition_measure_density
})

/** Optional, inline editor. Applying is for this entry; remembering is a separate explicit action.
 * The product-details variant remains a persistent editor with optional removal. */
@Composable
internal fun ProductMeasuresEditor(preferences: ProductPreferences, busy: Boolean,
    apply: ((PortionMeasure, Double) -> Unit)? = null, save: ((PortionMeasure, Double?) -> Unit)? = null,
    request: Pair<PortionMeasure, Int>? = null) {
    var expanded by remember { mutableStateOf(false) }
    var measure by remember { mutableStateOf(PortionMeasure.PACKAGE) }
    var value by remember { mutableStateOf(measureEditorText(preferences, measure)) }
    LaunchedEffect(request) {
        if (request != null) {
            measure = request.first
            value = measureEditorText(preferences, measure)
            expanded = true
        } else if (apply != null) expanded = false
    }
    if (!expanded) {
        if (apply == null) PillButton(stringResource(R.string.nutrition_measure_edit), {
            value = measureEditorText(preferences, measure)
            expanded = true
        }, Modifier.fillMaxWidth(), style = PillStyle.TEXT, enabled = !busy)
    } else {
        RowGroup {
            row {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NutritionChoiceRows(PortionMeasure.entries.filter { it != PortionMeasure.GRAMS }, measure, !busy,
                        label = { measureLabel(it) }) { option ->
                        measure = option
                        value = measureEditorText(preferences, option)
                    }
                    NutritionField(measureMassLabel(measure), value, decimal = true) { value = it }
                    val grams = measureGrams(number(value)?.let { if (measure == PortionMeasure.ML) it / 100 else it }, PortionMeasure.GRAMS, preferences)
                    if (value.isNotBlank() && grams == null) {
                        Text(stringResource(R.string.nutrition_portion_invalid_mass), style = Omb.text.rowSub, color = Omb.colors.error)
                    }
                    if (apply != null) PillButton(stringResource(R.string.nutrition_measure_use), {
                        grams?.let { apply(measure, it) }
                        expanded = false
                    }, Modifier.fillMaxWidth(), enabled = !busy && grams != null)
                    if (save != null) PillButton(stringResource(if (apply != null) R.string.nutrition_measure_remember else R.string.nutrition_save), {
                        save(measure, grams)
                        grams?.let { apply?.invoke(measure, it) }
                        expanded = false
                    }, Modifier.fillMaxWidth(), enabled = !busy && grams != null,
                        style = if (apply != null) PillStyle.TONAL else PillStyle.FILLED)
                    if (apply == null && save != null && preferences.gramsPerUnit(measure) != null) {
                        PillButton(stringResource(R.string.nutrition_measure_remove), {
                            save(measure, null)
                            expanded = false
                        }, Modifier.fillMaxWidth(), style = PillStyle.TEXT, enabled = !busy)
                    }
                    PillButton(stringResource(R.string.cancel), { expanded = false }, Modifier.fillMaxWidth(), style = PillStyle.TEXT, enabled = !busy)
                }
            }
        }
    }
}

/** Asking for the weight of 100 ml is easier than asking people to calculate density. */
private fun measureEditorText(preferences: ProductPreferences, measure: PortionMeasure): String =
    preferences.gramsPerUnit(measure)?.let { factor -> input(if (measure == PortionMeasure.ML) factor * 100 else factor) }.orEmpty()

/** Same amount editor for a food entry, an actual recipe ingredient and a planned product.
 * No amount is a packet multiple constraint. The caller validates its own stock and recipe bounds. */
@Composable
internal fun PortionAmountFields(
    amount: PortionAmount, preferences: ProductPreferences, busy: Boolean, allowUnits: Boolean = true,
    catalogSuggestion: Boolean = false, onChange: (PortionAmount) -> Unit, onUnit: (PortionMeasure, Double) -> Unit,
    onRemember: ((PortionMeasure, Double?) -> Unit)? = null,
) {
    var request by remember { mutableStateOf<Pair<PortionMeasure, Int>?>(null) }
    var requestCount by remember { mutableStateOf(0) }
    NutritionField(if (allowUnits) stringResource(R.string.nutrition_amount_label) else stringResource(R.string.nutrition_grams),
        amount.text, decimal = true, trailing = if (allowUnits) {
            {
                PortionUnitMenu(preferences, amount.measure, busy, choose = { request = null; onChange(amount.choose(it, preferences)) },
                    configure = { unit -> request = unit to ++requestCount })
            }
        } else null) { onChange(amount.edit(it)) }
    if (amount.measure != PortionMeasure.GRAMS) {
        amount.grams(preferences)?.let {
            Text(stringResource(R.string.nutrition_measure_total, fmt(it, 3)), style = Omb.text.cardTitle, color = Omb.colors.text)
        }
        if (catalogSuggestion) Text(stringResource(R.string.nutrition_measure_label_check), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    }
    if (allowUnits) ProductMeasuresEditor(preferences, busy, apply = onUnit, save = onRemember, request = request)
}
