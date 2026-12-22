package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.PortionMeasure
import club.touchtech.openmemeband.health.ProductPreferences
import club.touchtech.openmemeband.health.canTransferDiaryEntry
import club.touchtech.openmemeband.health.measureGrams
import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.Meal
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

/** The previous-meal picker keeps facts from the original entries and lets each serving vary. */
@Composable
internal fun RepeatMealPage(targetDay: LocalDate, targetMeal: Meal, vm: NutritionViewModel,
    busy: Boolean, failed: Boolean, back: () -> Unit, done: () -> Unit) {
    var sourceDay by remember { mutableStateOf(targetDay.minusDays(1)) }
    var sourceMeal by remember { mutableStateOf(targetMeal) }
    val dayFlow = remember(sourceDay) { vm.mealDay(sourceDay) }
    val data by dayFlow.collectAsStateWithLifecycle(initialValue = null)
    // A previous emission from a different day is never selectable.
    val entries = data?.takeIf { it.diary.date == sourceDay }?.diary?.meal(sourceMeal).orEmpty()
    val selection = remember(sourceDay, sourceMeal, entries) { mutableStateOf(initialSharedMealLines(entries)) }
    val lines = selection.value
    val selected = selectedRepeatedEntries(entries, lines)
    NutritionPage(stringResource(R.string.nutrition_repeat_meal), back,
        subtitle = "${dayName(targetDay)} · ${mealLabel(targetMeal)}", footer = {
            ErrorLine(failed)
            PillButton(stringResource(R.string.nutrition_repeat_selected), {
                selected?.let { vm.repeatEntries(it, targetDay, targetMeal, done) }
            }, Modifier.fillMaxWidth(), enabled = !busy && selected != null, large = true)
        }) {
        DiaryDateRow(sourceDay, targetDay.minusDays(1), enabled = !busy) { sourceDay = it }
        NutritionMealChoices(sourceMeal, Meal.entries, !busy) { sourceMeal = it }
        if (data?.diary?.date != sourceDay) Text(stringResource(R.string.nutrition_loading), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        else if (entries.isEmpty()) Text(stringResource(R.string.nutrition_empty_meal), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        else {
            SharedMealChoices(NutritionSharePayload.MealContents(sourceMeal, entries), lines, busy) { changed ->
                selection.value = lines.map { if (it.index == changed.index) changed else it }
            }
            if (entries.any { it.batchId != null || it.catalogSource == "family_local" }) {
                Text(stringResource(R.string.nutrition_repeat_stock_note), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            }
            if (selected != null) NutritionPortionCard(sharedMealTotal(selected))
        }
    }
}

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
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth < 265.dp || LocalDensity.current.fontScale > 1.25f) 1 else 2
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            choices.chunked(columns).forEach { chunk ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    chunk.forEach {
                        PillButton(label(it), { select(it) }, Modifier.weight(1f), enabled = enabled,
                            style = if (it == selected) PillStyle.FILLED else PillStyle.TONAL)
                    }
                }
            }
        }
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

/** Collapsed until the user actually needs a unit; only known measures enter the portion picker. */
@Composable
internal fun ProductMeasuresEditor(preferences: ProductPreferences, busy: Boolean, save: (ProductPreferences) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var measure by remember { mutableStateOf(PortionMeasure.SERVING) }
    var value by remember { mutableStateOf(measureEditorText(preferences, measure)) }
    if (!expanded) {
        PillButton(stringResource(R.string.nutrition_measure_edit), {
            value = measureEditorText(preferences, measure)
            expanded = true
        }, style = PillStyle.TEXT, enabled = !busy)
    } else {
        Text(stringResource(R.string.nutrition_measure_help), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        NutritionChoiceRows(PortionMeasure.entries.filter { it != PortionMeasure.GRAMS }, measure, !busy,
            label = { measureLabel(it) }) { option ->
            measure = option
            value = measureEditorText(preferences, option)
        }
        NutritionField(stringResource(if (measure == PortionMeasure.ML) R.string.nutrition_measure_density else R.string.nutrition_measure_mass), value,
            decimal = true) { value = it }
        val grams = measureGrams(number(value)?.let { if (measure == PortionMeasure.ML) it / 100 else it }, PortionMeasure.GRAMS, preferences)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PillButton(stringResource(R.string.cancel), { expanded = false }, Modifier.weight(1f), style = PillStyle.TEXT)
            PillButton(stringResource(R.string.nutrition_save), {
                save(preferences.withMeasure(measure, grams))
                expanded = false
            }, Modifier.weight(1f), enabled = !busy && (grams != null || value.isBlank()))
        }
    }
}

@Composable
internal fun PortionMeasureChoices(preferences: ProductPreferences, selected: PortionMeasure, choose: (PortionMeasure) -> Unit) {
    if (preferences.measures.size <= 1) return
    NutritionChoiceRows(preferences.measures, selected, true, label = { measureLabel(it) }, select = choose)
}

/** Asking for the weight of 100 ml is easier than asking people to calculate density. */
private fun measureEditorText(preferences: ProductPreferences, measure: PortionMeasure): String =
    preferences.gramsPerUnit(measure)?.let { factor -> input(if (measure == PortionMeasure.ML) factor * 100 else factor) }.orEmpty()
