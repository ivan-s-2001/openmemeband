package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.MealPlan
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.dayName
import java.time.LocalDate

@Composable
internal fun mealCounter(kcal: Double, goal: Int?): String =
    if (goal != null) stringResource(R.string.nutrition_meal_counter, fmt(kcal, 0), fmt(goal.toDouble(), 0))
    else stringResource(R.string.nutrition_kcal_value, fmt(kcal, 0))

@Composable
internal fun MealDetailPage(
    meal: Meal, date: LocalDate, data: MealDayData?, onBack: () -> Unit,
    onAdd: () -> Unit, onEntry: (FoodEntry) -> Unit, onCopy: () -> Unit,
) {
    val c = Omb.colors
    val current = data?.takeIf { it.diary.date == date }
    val entries = current?.diary?.meal(meal).orEmpty()
    val goal = current?.takeIf { it.hasPlan }?.let { it.plan.calories(it.targets.kcal)[meal] }
    val total = current?.diary?.mealTotal(meal)
    val enabled = current != null && meal in MealPlan.DEFAULT.weights
    NutritionPage(mealLabel(meal), onBack, subtitle = dayName(date), actions = {
        if (entries.isNotEmpty()) NutritionShareAction(NutritionSharePayload.MealContents(meal, entries))
    }, footer = {
        if (enabled) PillButton(stringResource(R.string.nutrition_add), onAdd, Modifier.fillMaxWidth(), icon = R.drawable.ic_add, large = true)
    }) {
        if (current == null || total == null) {
            Text(stringResource(R.string.nutrition_loading), color = c.textSecondary)
        } else {
            NutritionPortionCard(total, title = stringResource(R.string.nutrition_meal_total_summary),
                subtitle = null, energyGoal = goal, showExtras = false)
            if (entries.isEmpty()) NutritionStateCard(R.drawable.ic_restaurant, stringResource(R.string.nutrition_empty_meal))
            else RowGroup {
                for (entry in entries) row {
                    ListRow(entry.name, listOfNotNull(entry.brand,
                        stringResource(R.string.nutrition_portion_line, fmt(entry.grams, 3), fmt(entry.nutrients.kcal, 0)),
                        if (entry.batchId != null) stringResource(R.string.nutrition_batch_entry_label) else null).joinToString(" · "),
                        onClick = { onEntry(entry) },
                        trailing = { Icon(painterResource(R.drawable.ic_edit), null, tint = c.textSecondary) })
                }
            }
            if (entries.isNotEmpty()) ExtraNutrientCoverageCard(entries)
            MealPhotoCard(meal, date, canAdd = enabled || entries.isNotEmpty())
            if (enabled || entries.isNotEmpty()) PillButton(stringResource(R.string.nutrition_copy_meal), onCopy, Modifier.fillMaxWidth(),
                style = PillStyle.TONAL, icon = R.drawable.ic_content_copy, container = c.surfaceContainer)
        }
    }
}
