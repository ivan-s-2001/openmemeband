package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.MealPlan
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.SwitchListRow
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
    val enabled = current != null && meal in current.plan.weights
    NutritionPage(mealLabel(meal), onBack, subtitle = dayName(date), actions = {
        if (entries.isNotEmpty()) NutritionShareAction(NutritionSharePayload.MealContents(meal, entries))
    }, footer = {
        if (enabled) PillButton(stringResource(R.string.nutrition_add), onAdd, Modifier.fillMaxWidth(), icon = R.drawable.ic_add, large = true)
    }) {
        if (current == null || total == null) {
            Text(stringResource(R.string.nutrition_loading), color = c.textSecondary)
        } else {
            NutritionPortionCard(total, title = stringResource(R.string.nutrition_meal_total_summary),
                subtitle = if (!enabled) stringResource(R.string.nutrition_meal_unplanned) else null, energyGoal = goal, showExtras = false)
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

/** User chooses the stable slots; automatic relative shares rebalance after a change. */
@Composable
internal fun MealPlanEditor(current: MealPlan, dailyKcal: Double?, busy: Boolean, failed: Boolean,
    onBack: () -> Unit, save: (MealPlan) -> Unit) {
    val c = Omb.colors
    val uriHandler = LocalUriHandler.current
    var plan by remember(current) { mutableStateOf(current) }
    var editingWeights by remember(current) { mutableStateOf(false) }
    var drafts by remember(current) { mutableStateOf(current.weights.mapValues { it.value.toString() }) }
    val parsed = if (!editingWeights) plan else runCatching {
        MealPlan(plan.enabled.associateWith { requireNotNull(drafts[it]?.toIntOrNull()) })
    }.getOrNull()
    val percentages = parsed?.percentages().orEmpty()
    val calories = parsed?.calories(dailyKcal).orEmpty()
    fun toggle(meal: Meal, active: Boolean) {
        val next = if (active) plan.weights.keys + meal else plan.weights.keys - meal
        if (next.isEmpty()) return
        val updated = MealPlan.automatic(next)
        if (editingWeights) {
            drafts = updated.weights.mapValues { (slot, weight) -> drafts[slot] ?: weight.toString() }
            plan = updated
        } else {
            val wasAutomatic = plan == MealPlan.automatic(plan.weights.keys)
            plan = if (wasAutomatic) updated else MealPlan(updated.weights.mapValues { (slot, weight) -> plan.weights[slot] ?: weight })
            drafts = plan.weights.mapValues { it.value.toString() }
        }
    }

    NutritionPage(stringResource(R.string.nutrition_meal_plan_title), onBack, footer = {
        ErrorLine(failed)
        PillButton(stringResource(R.string.nutrition_save), { parsed?.let(save) }, Modifier.fillMaxWidth(),
            enabled = parsed != null && !busy, large = true)
    }) {
        Text(stringResource(R.string.nutrition_meal_plan_hint), style = Omb.text.body, color = c.textSecondary)
        RowGroup {
            for (meal in Meal.entries) row {
                val checked = meal in plan.weights
                val pct = percentages[meal]
                val kcal = calories[meal]
                SwitchListRow(mealLabel(meal), if (checked && pct != null) {
                    if (kcal != null) stringResource(R.string.nutrition_meal_plan_share_kcal, pct, fmt(kcal.toDouble(), 0))
                    else stringResource(R.string.nutrition_meal_plan_share, pct)
                } else null, checked = checked, onChange = { toggle(meal, it) }, enabled = !busy && (!checked || plan.weights.size > 1))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SectionTitle(stringResource(R.string.nutrition_meal_distribution)) }
            IconButton(onClick = {
                if (editingWeights) {
                    if (parsed != null) { plan = parsed; editingWeights = false }
                } else {
                    drafts = plan.weights.mapValues { it.value.toString() }; editingWeights = true
                }
            }) {
                Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.nutrition_meal_edit_shares), tint = c.primary)
            }
        }
        if (editingWeights) {
            Text(stringResource(R.string.nutrition_meal_weight_hint), style = Omb.text.rowSub, color = c.textSecondary)
            for (meal in plan.enabled) NutritionField(mealLabel(meal), drafts[meal].orEmpty(), keyboard = KeyboardType.Number, onChange = { value ->
                drafts = drafts + (meal to value.filter(Char::isDigit).take(3))
            })
        }
        PillButton(stringResource(R.string.nutrition_meal_auto), {
            plan = MealPlan.automatic(plan.weights.keys)
            drafts = plan.weights.mapValues { it.value.toString() }
            editingWeights = false
        }, Modifier.fillMaxWidth(), style = PillStyle.TONAL)
        Text(stringResource(R.string.nutrition_meal_basis), style = Omb.text.rowSub, color = c.textSecondary)
        if (editingWeights) RowGroup {
            row {
                ListRow(stringResource(R.string.nutrition_meal_basis_ru), onClick = {
                    uriHandler.openUri("https://zpp.rospotrebnadzor.ru/news/federal/573288")
                })
            }
            row {
                ListRow(stringResource(R.string.nutrition_meal_basis_who), onClick = {
                    uriHandler.openUri("https://iris.who.int/bitstream/handle/10665/372383/9789240075436-eng.pdf#page=21")
                })
            }
        }
    }
}
