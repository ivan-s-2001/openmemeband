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
import club.touchtech.openmemeband.protocol.nutrition.MealPlan
import club.touchtech.openmemeband.ui.components.EqualHeightCards
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbDialog
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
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
    val available = destination?.takeIf { it.diary.date == day }?.let { MealPlan.DEFAULT.visible(listOf(entry.meal)) }.orEmpty()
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
internal fun measureLabel(measure: PortionMeasure, preferences: ProductPreferences? = null): String =
    preferences?.customName?.takeIf { measure == PortionMeasure.CUSTOM } ?: stringResource(when (measure) {
        PortionMeasure.GRAMS -> R.string.nutrition_measure_g
        PortionMeasure.SERVING -> R.string.nutrition_measure_serving
        PortionMeasure.PIECE -> R.string.nutrition_measure_piece
        PortionMeasure.PACKAGE -> R.string.nutrition_measure_package
        PortionMeasure.ML -> R.string.nutrition_measure_ml
        PortionMeasure.GLASS -> R.string.nutrition_measure_glass
        PortionMeasure.CUP -> R.string.nutrition_measure_cup
        PortionMeasure.TABLESPOON -> R.string.nutrition_measure_tablespoon
        PortionMeasure.TEASPOON -> R.string.nutrition_measure_teaspoon
        PortionMeasure.CUSTOM -> R.string.nutrition_measure_custom
    })

@Composable
private fun unitShortLabel(measure: PortionMeasure): String = stringResource(when (measure) {
    PortionMeasure.GRAMS -> R.string.nutrition_measure_g
    PortionMeasure.SERVING -> R.string.nutrition_measure_short_serving
    PortionMeasure.PIECE -> R.string.nutrition_measure_short_piece
    PortionMeasure.PACKAGE -> R.string.nutrition_measure_short_package
    PortionMeasure.ML -> R.string.nutrition_measure_ml
    PortionMeasure.GLASS -> R.string.nutrition_measure_short_glass
    PortionMeasure.CUP -> R.string.nutrition_measure_short_cup
    PortionMeasure.TABLESPOON -> R.string.nutrition_measure_short_tablespoon
    PortionMeasure.TEASPOON -> R.string.nutrition_measure_short_teaspoon
    PortionMeasure.CUSTOM -> R.string.nutrition_measure_short_custom
})

/** Only explicitly configured units appear. The trailing field action never opens a calculator. */
@Composable
private fun PortionUnitMenu(preferences: ProductPreferences, selected: PortionMeasure, busy: Boolean, choose: (PortionMeasure) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val description = stringResource(R.string.nutrition_measure_select, measureLabel(selected, preferences))
    val c = Omb.colors
    Box {
        Row(Modifier.heightIn(min = 44.dp).widthIn(min = 60.dp)
            .clip(RoundedCornerShape(12.dp)).background(c.surface)
            .clickable(enabled = !busy, role = Role.DropdownList) { open = true }
            .semantics { contentDescription = description }.padding(start = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(unitShortLabel(selected), style = Omb.text.body, color = c.text)
            Icon(painterResource(R.drawable.ic_expand_more), null, Modifier.size(18.dp), tint = c.textSecondary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = c.surfaceContainer) {
            for (unit in preferences.measures) DropdownMenuItem(text = {
                Column {
                    Text(if (unit == PortionMeasure.GRAMS) stringResource(R.string.nutrition_grams) else measureLabel(unit, preferences),
                        style = Omb.text.body, color = c.text)
                    if (unit != PortionMeasure.GRAMS) Text(measureDetail(unit, preferences), style = Omb.text.rowSub, color = c.textSecondary)
                }
            }, trailingIcon = if (selected == unit) { { Icon(painterResource(R.drawable.ic_check), null, tint = c.primary) } } else null,
                enabled = !busy, onClick = { open = false; choose(unit) })
        }
    }
}

@Composable
private fun measureDetail(unit: PortionMeasure, preferences: ProductPreferences): String {
    val factor = preferences.gramsPerUnit(unit) ?: return ""
    return if (unit == PortionMeasure.ML) stringResource(R.string.nutrition_measure_density_value, fmt(factor * 100, 3))
    else stringResource(R.string.nutrition_grams_value, fmt(factor, 3))
}

/** One editable row per configured measure. New measures are added explicitly; blank catalog
 * hints aren't stored or offered in the diary until the user confirms the actual mass here. */
@Composable
internal fun ProductMeasuresEditor(preferences: ProductPreferences, busy: Boolean,
    suggestions: ProductPreferences = ProductPreferences(), change: (ProductPreferences) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<PortionMeasure?>(null) }
    var measure by remember { mutableStateOf(PortionMeasure.SERVING) }
    var value by remember { mutableStateOf("") }
    var customName by remember { mutableStateOf("") }
    val available = PortionMeasure.entries.filter { it != PortionMeasure.GRAMS && preferences.gramsPerUnit(it) == null }
    fun select(unit: PortionMeasure) {
        measure = unit
        val factor = preferences.gramsPerUnit(unit) ?: suggestions.gramsPerUnit(unit)
        value = factor?.let { input(if (unit == PortionMeasure.ML) it * 100 else it) }.orEmpty()
        customName = preferences.customName.orEmpty()
    }
    SectionTitle(stringResource(R.string.nutrition_measures_title))
    RowGroup {
        for (unit in preferences.measures.filter { it != PortionMeasure.GRAMS }) row {
            ListRow(measureLabel(unit, preferences), measureDetail(unit, preferences), enabled = !busy,
                onClick = { editing = unit; select(unit); open = true },
                trailing = { Icon(painterResource(R.drawable.ic_edit), null, tint = Omb.colors.textSecondary) })
        }
        if (available.isNotEmpty()) row {
            NavRow(stringResource(R.string.nutrition_measure_add), icon = R.drawable.ic_add, enabled = !busy) {
                editing = null; select(available.first()); open = true
            }
        }
    }
    if (open) {
        val weight = measureGrams(number(value)?.let { if (measure == PortionMeasure.ML) it / 100 else it }, PortionMeasure.GRAMS, preferences)
        val next = weight?.let {
            runCatching {
                if (measure == PortionMeasure.CUSTOM) preferences.withCustom(customName, it) else preferences.withMeasure(measure, it)
            }.getOrNull()
        }
        OmbDialog(onDismiss = { if (!busy) open = false },
            title = { Text(stringResource(if (editing == null) R.string.nutrition_measure_add else R.string.nutrition_measure_edit)) },
            confirmButton = { PillButton(stringResource(R.string.nutrition_save), { next?.let(change); open = false }, enabled = next != null && !busy) },
            dismissButton = { PillButton(stringResource(R.string.cancel), { open = false }, style = PillStyle.TEXT, enabled = !busy) }) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (editing == null) {
                    var choosing by remember { mutableStateOf(false) }
                    RowGroup {
                        row {
                            ListRow(measureLabel(measure, preferences), onClick = { choosing = true }, trailing = {
                                Icon(painterResource(R.drawable.ic_expand_more), null, tint = Omb.colors.textSecondary)
                            })
                            DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                                for (unit in available) DropdownMenuItem(text = { Text(measureLabel(unit, preferences)) }, onClick = { select(unit); choosing = false })
                            }
                        }
                    }
                } else Text(measureLabel(measure, preferences), style = Omb.text.rowTitle, color = Omb.colors.text)
                if (measure == PortionMeasure.CUSTOM) NutritionField(stringResource(R.string.nutrition_measure_custom_name), customName, onChange = { customName = it.take(32) })
                NutritionField(stringResource(if (measure == PortionMeasure.ML) R.string.nutrition_measure_density else R.string.nutrition_measure_gram_mass),
                    value, decimal = true, onChange = { value = it })
                if (editing != null) PillButton(stringResource(R.string.nutrition_measure_remove), {
                    change(preferences.withMeasure(measure, null)); open = false
                }, Modifier.fillMaxWidth(), style = PillStyle.TEXT, enabled = !busy)
            }
        }
    }
}

/** Single amount field, same controls for diary, prepared ingredients, basket and plan. */
@Composable
internal fun PortionAmountFields(amount: PortionAmount, preferences: ProductPreferences, busy: Boolean,
    allowUnits: Boolean = true, onChange: (PortionAmount) -> Unit) {
    val showUnits = allowUnits && preferences.measures.size > 1
    NutritionField(if (showUnits) stringResource(R.string.nutrition_amount_label) else stringResource(R.string.nutrition_grams),
        amount.text, decimal = true, trailing = if (showUnits) {
            { PortionUnitMenu(preferences, amount.measure, busy, choose = { onChange(amount.choose(it, preferences)) }) }
        } else null) { onChange(amount.edit(it)) }
    if (amount.measure != PortionMeasure.GRAMS) amount.grams(preferences)?.let {
        Text(listOfNotNull(preferences.customName.takeIf { amount.measure == PortionMeasure.CUSTOM },
            stringResource(R.string.nutrition_measure_total, fmt(it, 3))).joinToString(" · "), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    }
}
