package club.touchtech.openmemeband.ui.nutrition

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.MAX_WATER_ML
import club.touchtech.openmemeband.health.waterTotalAfterChange
import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.NutritionDay
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import club.touchtech.openmemeband.ui.components.IconTile
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.GoalRing
import club.touchtech.openmemeband.ui.today.TileChevron
import club.touchtech.openmemeband.ui.today.Track

/** Kitchen shortcuts share a thin native surface instead of three competing dashboard tiles. */
@Composable
internal fun NutritionKitchenShortcuts(recipes: Int?, batches: Int?, onRecipes: () -> Unit, onBatches: () -> Unit,
    onPlan: () -> Unit) {
    val c = Omb.colors
    BoxWithConstraints(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer).padding(6.dp)) {
        if (club.touchtech.openmemeband.ui.components.adaptiveCardColumns(maxWidth.value, 94f, LocalDensity.current.fontScale, 4f, 3) < 3) {
            Column {
                ListRow(stringResource(R.string.nutrition_recipes), recipes?.toString(), onClick = onRecipes,
                    leading = { IconTile(R.drawable.ic_event_note, c.roseContainer, c.onRoseContainer) })
                ListRow(stringResource(R.string.nutrition_batches), batches?.toString(), onClick = onBatches,
                    leading = { IconTile(R.drawable.ic_restaurant, c.sunContainer, c.onSunContainer) })
                ListRow(stringResource(R.string.future_meal_plan_title), onClick = onPlan,
                    leading = { IconTile(R.drawable.ic_calendar_today, c.primaryContainer, c.onPrimaryContainer) })
            }
        } else {
            Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                KitchenAction(R.drawable.ic_event_note, stringResource(R.string.nutrition_recipes), recipes,
                    c.roseContainer, c.onRoseContainer, Modifier.weight(1f), onRecipes)
                KitchenAction(R.drawable.ic_restaurant, stringResource(R.string.nutrition_batches), batches,
                    c.sunContainer, c.onSunContainer, Modifier.weight(1f), onBatches)
                KitchenAction(R.drawable.ic_calendar_today, stringResource(R.string.future_meal_plan_title), null,
                    c.primaryContainer, c.onPrimaryContainer, Modifier.weight(1f), onPlan)
            }
        }
    }
}

@Composable
private fun KitchenAction(@DrawableRes icon: Int, title: String, count: Int?, container: Color, fg: Color,
    modifier: Modifier, open: () -> Unit) {
    Column(modifier.fillMaxHeight().clip(OmbShapes.inner).background(container).clickable(role = Role.Button, onClick = open)
        .padding(horizontal = 4.dp, vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).clip(CircleShape).background(fg.copy(alpha = .10f)), contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), null, Modifier.size(17.dp), tint = fg)
            }
            if (count != null && count > 0) Text(count.toString(), color = fg, style = Omb.text.meta)
        }
        Text(title, style = Omb.text.meta, color = fg, textAlign = TextAlign.Center)
    }
}

/** Compact summary: exact consumed and planned energy, accessible ring and three unboxed macros. */
@Composable
internal fun NutritionTodayCard(total: Nutrients?, targets: NutritionTargets, onTargets: () -> Unit, onInsights: () -> Unit) {
    val c = Omb.colors
    val goal = targets.kcal
    val fg = c.onPrimaryContainer
    val track = fg.copy(alpha = .19f)
    val ratio = nutritionProgress(total?.kcal, goal)
    Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.primaryContainer)
        .padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.nutrition_diary_summary), style = Omb.text.cardTitle, color = fg, modifier = Modifier.weight(1f))
            SummaryAction(R.drawable.ic_nav_trends, stringResource(R.string.nutrition_insight_title), fg, onInsights)
            SummaryAction(R.drawable.ic_edit, stringResource(R.string.nutrition_goals), fg, onTargets)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(total?.kcal?.let { stringResource(R.string.nutrition_kcal_value, fmt(it, 0)) } ?: "—",
                    style = Omb.text.figureL, color = fg)
                Text(goal?.let { stringResource(R.string.nutrition_goal_value, stringResource(R.string.nutrition_kcal_value, fmt(it, 0))) }
                    ?: stringResource(R.string.nutrition_diary_no_energy_goal), style = Omb.text.meta, color = fg.copy(alpha = .88f))
            }
            if (goal != null) {
                Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) {
                    GoalRing(ratio ?: 0f, track, fg, diameter = 60.dp)
                    Text(total?.kcal?.let { "${fmt(it / goal * 100, 0)}%" } ?: "—",
                        style = Omb.text.figureS, color = fg, textAlign = TextAlign.Center)
                }
            }
        }
        NutritionMacroRow(total, targets, digits = 0, foreground = fg)
    }
}

@Composable
private fun SummaryAction(@DrawableRes icon: Int, label: String, foreground: Color, open: () -> Unit) {
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = label, onClick = open)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, Modifier.size(20.dp), tint = foreground)
    }
}

/** One macro layout across diary, meals, food previews, recipes, and analysis. */
@Composable
internal fun NutritionMacroRow(amount: Nutrients?, targets: NutritionTargets? = null, digits: Int = 1, foreground: Color? = null) {
    val c = Omb.colors
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 260.dp || LocalDensity.current.fontScale > 1.25f
        val protein = stringResource(R.string.nutrition_protein)
        val fat = stringResource(R.string.nutrition_fat)
        val carbs = stringResource(R.string.nutrition_carbs)
        if (stacked) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MacroProgress(protein, amount?.protein, targets?.protein, c.onRoseContainer, Modifier.fillMaxWidth(), digits, foreground)
            MacroProgress(fat, amount?.fat, targets?.fat, c.onSunContainer, Modifier.fillMaxWidth(), digits, foreground)
            MacroProgress(carbs, amount?.carbs, targets?.carbs, c.onMintContainer, Modifier.fillMaxWidth(), digits, foreground)
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MacroProgress(protein, amount?.protein, targets?.protein, c.onRoseContainer, Modifier.weight(1f), digits, foreground)
            MacroProgress(fat, amount?.fat, targets?.fat, c.onSunContainer, Modifier.weight(1f), digits, foreground)
            MacroProgress(carbs, amount?.carbs, targets?.carbs, c.onMintContainer, Modifier.weight(1f), digits, foreground)
        }
    }
}

@Composable
private fun MacroProgress(label: String, amount: Double?, target: Double?, accent: Color, modifier: Modifier, digits: Int, foreground: Color?) {
    val c = Omb.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = Omb.text.meta, color = foreground?.copy(alpha = .86f) ?: c.textSecondary)
        Text(if (amount == null) "—" else if (target != null) stringResource(R.string.nutrition_compact_macro, fmt(amount, digits), fmt(target, 0))
        else stringResource(R.string.nutrition_grams_value, fmt(amount, digits)), style = Omb.text.rowTitle, color = foreground ?: c.text)
        if (target != null) Track(nutritionProgress(amount, target) ?: 0f, (foreground ?: c.textSecondary).copy(alpha = .18f), accent, height = 5.dp)
    }
}

/** Mint keeps its original meaning; tap the water card to enter or correct any amount. */
@Composable
internal fun NutritionWaterTile(water: Int?, goal: Int?, busy: Boolean, failed: Boolean,
    onOpen: () -> Unit, onChange: (Int, () -> Unit) -> Unit) {
    val c = Omb.colors
    val fg = c.onMintContainer
    var editing by remember { mutableStateOf(false) }
    val editLabel = stringResource(R.string.nutrition_water_edit)
    val open = { onOpen(); editing = true }
    val waterLabel: @Composable () -> Unit = {
        Row(Modifier.clip(OmbShapes.inner).clickable(enabled = water != null && !busy, role = Role.Button,
            onClickLabel = editLabel, onClick = open).padding(vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(fg.copy(alpha = .12f)), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_water_drop), null, Modifier.size(18.dp), tint = fg)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.nutrition_water), style = Omb.text.meta, color = fg)
                Text(water?.let {
                    if (goal != null) stringResource(R.string.nutrition_compact_water, it, goal)
                    else stringResource(R.string.nutrition_water_ml, it)
                } ?: "—", style = Omb.text.rowTitle, color = fg)
            }
            Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(18.dp), tint = fg)
        }
    }
    val quickAdd: @Composable () -> Unit = {
        val plus = stringResource(R.string.nutrition_diary_water_plus_accessibility)
        PillButton(stringResource(R.string.nutrition_diary_water_plus), { onChange(250) {} },
            Modifier.semantics { contentDescription = plus }, container = fg, content = c.mintContainer,
            enabled = !busy && water != null && water <= MAX_WATER_ML - 250)
    }
    Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.mintContainer).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 220.dp || LocalDensity.current.fontScale > 1.4f) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                waterLabel()
                quickAdd()
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { waterLabel() }
                quickAdd()
            }
        }
        if (goal != null) Track(nutritionProgress(water?.toDouble(), goal.toDouble()) ?: 0f, fg.copy(alpha = .18f), fg, height = 4.dp)
    }
    if (editing && water != null) WaterAmountSheet(water, busy, failed, { if (!busy) editing = false }) { delta ->
        onChange(delta) { editing = false }
    }
}

@Composable
private fun WaterAmountSheet(current: Int, busy: Boolean, failed: Boolean, dismiss: () -> Unit, change: (Int) -> Unit) {
    val c = Omb.colors
    var amount by remember { mutableStateOf("250") }
    val ml = amount.toIntOrNull()?.takeIf { it in 1..MAX_WATER_ML }
    OmbSheet(dismiss) {
        Text(stringResource(R.string.nutrition_water_edit), style = Omb.text.sheetTitle, color = c.text)
        Text(stringResource(R.string.nutrition_water_current, current), style = Omb.text.body, color = c.textSecondary)
        for (row in listOf(listOf(150, 200, 250), listOf(330, 500, 1000))) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { preset ->
                    PillButton(stringResource(R.string.nutrition_water_ml, preset), { amount = preset.toString() }, Modifier.weight(1f),
                        style = if (amount.toIntOrNull() == preset) PillStyle.FILLED else PillStyle.TONAL, enabled = !busy)
                }
            }
        }
        NutritionField(stringResource(R.string.nutrition_water_amount), amount, keyboard = KeyboardType.Number,
            onChange = { amount = it.filter(Char::isDigit).take(5) })
        ErrorLine(failed)
        PillButton(stringResource(R.string.nutrition_add), { ml?.let(change) }, Modifier.fillMaxWidth(),
            enabled = !busy && ml != null && waterTotalAfterChange(current, ml) != null, large = true)
        PillButton(stringResource(R.string.nutrition_water_remove), { ml?.let { change(-it) } }, Modifier.fillMaxWidth(),
            enabled = !busy && ml != null && waterTotalAfterChange(current, -ml) != null, style = PillStyle.TEXT)
    }
}

/** One summary row per planned or previously recorded meal. Food rows belong to its own page. */
@Composable
internal fun NutritionJournal(diary: NutritionDay?, plan: club.touchtech.openmemeband.protocol.nutrition.MealPlan,
    dailyKcal: Double?, onOpen: (Meal) -> Unit, onAdd: (Meal) -> Unit) {
    val c = Omb.colors
    val allocated = plan.calories(dailyKcal)
    val visible = plan.visible(diary?.entries.orEmpty().map { it.meal })
    RowGroup {
        for (meal in visible) row {
            val (icon, container, foreground) = when (meal) {
                Meal.BREAKFAST -> Triple(R.drawable.ic_brightness_high, c.sunContainer, c.onSunContainer)
                Meal.LUNCH -> Triple(R.drawable.ic_restaurant, c.mintContainer, c.onMintContainer)
                Meal.DINNER -> Triple(R.drawable.ic_bedtime, c.primaryContainer, c.onPrimaryContainer)
                else -> Triple(R.drawable.ic_local_fire, c.roseContainer, c.onRoseContainer)
            }
            val enabled = meal in plan.weights
            val summary = diary?.mealTotal(meal)?.let { mealCounter(it.kcal, allocated[meal]) }
                ?: stringResource(R.string.nutrition_loading)
            ListRow(
                title = mealLabel(meal),
                subtitle = if (enabled) summary else summary + " · " + stringResource(R.string.nutrition_meal_unplanned),
                leading = { IconTile(icon, container, foreground) },
                onClick = { onOpen(meal) },
                trailing = {
                    if (enabled) androidx.compose.material3.IconButton(onClick = { onAdd(meal) }) {
                        Icon(painterResource(R.drawable.ic_add), stringResource(R.string.nutrition_add_to_meal, mealLabel(meal)),
                            tint = c.primary)
                    } else TileChevron(c.textSecondary)
                },
            )
        }
    }
}

/** Food-source shortcuts mirror the diary's compact kitchen group and semantic accents. */
@Composable
internal fun AddFoodMethods(onBarcode: () -> Unit, onBatch: () -> Unit, onRecipe: () -> Unit) {
    val c = Omb.colors
    BoxWithConstraints(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer).padding(6.dp)) {
        if (club.touchtech.openmemeband.ui.components.adaptiveCardColumns(maxWidth.value, 94f, LocalDensity.current.fontScale, 4f, 3) < 3) {
            Column {
                MethodRow(R.drawable.ic_barcode, stringResource(R.string.nutrition_scan_short), c.primaryContainer, c.onPrimaryContainer, onBarcode)
                MethodRow(R.drawable.ic_restaurant, stringResource(R.string.nutrition_stock_tab), c.sunContainer, c.onSunContainer, onBatch)
                MethodRow(R.drawable.ic_event_note, stringResource(R.string.nutrition_recipes), c.roseContainer, c.onRoseContainer, onRecipe)
            }
        } else {
            Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                KitchenAction(R.drawable.ic_barcode, stringResource(R.string.nutrition_scan_short), null,
                    c.primaryContainer, c.onPrimaryContainer, Modifier.weight(1f), onBarcode)
                KitchenAction(R.drawable.ic_restaurant, stringResource(R.string.nutrition_stock_tab), null,
                    c.sunContainer, c.onSunContainer, Modifier.weight(1f), onBatch)
                KitchenAction(R.drawable.ic_event_note, stringResource(R.string.nutrition_recipes), null,
                    c.roseContainer, c.onRoseContainer, Modifier.weight(1f), onRecipe)
            }
        }
    }
}

@Composable
private fun MethodRow(@DrawableRes icon: Int, title: String, container: Color, fg: Color, open: () -> Unit) {
    ListRow(title, leading = { IconTile(icon, container, fg) }, onClick = open,
        trailing = { Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Omb.colors.textSecondary) })
}

/** Live portion values use the same unboxed macro row and neutral surface as the diary. */
@Composable
internal fun NutritionPortionCard(amount: Nutrients?, title: String = stringResource(R.string.nutrition_portion_summary), subtitle: String? = null,
    energyGoal: Int? = null, digits: Int = 1) {
    val c = Omb.colors
    Column(
        Modifier.fillMaxWidth().clip(OmbShapes.hero).background(c.surfaceContainer).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = Omb.text.cardTitle, color = c.text)
        Text(amount?.let { mealCounter(it.kcal, energyGoal) } ?: "—", style = Omb.text.figureL, color = c.primary)
        if (energyGoal != null && energyGoal > 0) Track(
            nutritionProgress(amount?.kcal, energyGoal.toDouble()) ?: 0f,
            c.textSecondary.copy(alpha = .18f), c.primary, height = 5.dp,
        )
        NutritionMacroRow(amount, digits = digits)
        if (subtitle != null) Text(subtitle, style = Omb.text.rowSub, color = c.textSecondary)
    }
}

/** Empty and explanatory states use one neutral native tile, not a detached headline. */
@Composable
internal fun NutritionStateCard(@DrawableRes icon: Int, title: String, description: String? = null) {
    val c = Omb.colors
    Row(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(icon, c.primaryContainer, c.onPrimaryContainer)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = Omb.text.rowTitle, color = c.text)
            if (description != null) Text(description, style = Omb.text.rowSub, color = c.textSecondary)
        }
    }
}
