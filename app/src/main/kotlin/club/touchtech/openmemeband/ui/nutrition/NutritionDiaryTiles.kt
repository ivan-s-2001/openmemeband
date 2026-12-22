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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.NutritionDay
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import club.touchtech.openmemeband.ui.components.IconTile
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.GoalRing
import club.touchtech.openmemeband.ui.today.TileChevron
import club.touchtech.openmemeband.ui.today.TileTitle
import club.touchtech.openmemeband.ui.today.Track

/** Kitchen shortcuts share a thin native surface instead of three competing dashboard tiles. */
@Composable
internal fun NutritionKitchenShortcuts(recipes: Int?, batches: Int?, onRecipes: () -> Unit, onBatches: () -> Unit,
    onPlan: () -> Unit) {
    val c = Omb.colors
    BoxWithConstraints(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer).padding(6.dp)) {
        if (maxWidth < 260.dp || LocalDensity.current.fontScale > 1.3f) {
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
    val c = Omb.colors
    Column(modifier.fillMaxHeight().clip(OmbShapes.inner).clickable(role = Role.Button, onClick = open)
        .padding(horizontal = 4.dp, vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).clip(CircleShape).background(container), contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), null, Modifier.size(17.dp), tint = fg)
            }
            if (count != null && count > 0) Text(count.toString(), color = c.textSecondary, style = Omb.text.meta)
        }
        Text(title, style = Omb.text.meta, color = c.text, textAlign = TextAlign.Center)
    }
}

/** Compact summary: exact consumed and planned energy, accessible ring and three unboxed macros. */
@Composable
internal fun NutritionTodayCard(total: Nutrients?, targets: NutritionTargets, onTargets: () -> Unit, onInsights: () -> Unit) {
    val c = Omb.colors
    val goal = targets.kcal
    val track = c.textSecondary.copy(alpha = .18f)
    val ratio = nutritionProgress(total?.kcal, goal)
    Column(Modifier.fillMaxWidth().clip(OmbShapes.hero).background(c.surfaceContainer).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.nutrition_diary_summary), style = Omb.text.cardTitle, color = c.text, modifier = Modifier.weight(1f))
            SummaryAction(R.drawable.ic_nav_trends, stringResource(R.string.nutrition_insight_title), onInsights)
            SummaryAction(R.drawable.ic_edit, stringResource(R.string.nutrition_goals), onTargets)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(total?.kcal?.let { stringResource(R.string.nutrition_kcal_value, fmt(it, 0)) } ?: "—",
                    style = Omb.text.figureL, color = c.primary)
                Text(goal?.let { stringResource(R.string.nutrition_goal_value, stringResource(R.string.nutrition_kcal_value, fmt(it, 0))) }
                    ?: stringResource(R.string.nutrition_diary_no_energy_goal), style = Omb.text.meta, color = c.textSecondary)
            }
            if (goal != null) {
                Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) {
                    GoalRing(ratio ?: 0f, track, c.primary, diameter = 60.dp)
                    Text(total?.kcal?.let { "${fmt(it / goal * 100, 0)}%" } ?: "—",
                        style = Omb.text.figureS, color = c.text, textAlign = TextAlign.Center)
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stacked = maxWidth < 235.dp || LocalDensity.current.fontScale > 1.25f
            if (stacked) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MacroProgress(stringResource(R.string.nutrition_protein), total?.protein, targets.protein, c.onRoseContainer, Modifier.fillMaxWidth())
                MacroProgress(stringResource(R.string.nutrition_fat), total?.fat, targets.fat, c.onSunContainer, Modifier.fillMaxWidth())
                MacroProgress(stringResource(R.string.nutrition_carbs), total?.carbs, targets.carbs, c.onMintContainer, Modifier.fillMaxWidth())
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MacroProgress(stringResource(R.string.nutrition_protein), total?.protein, targets.protein, c.onRoseContainer, Modifier.weight(1f))
                MacroProgress(stringResource(R.string.nutrition_fat), total?.fat, targets.fat, c.onSunContainer, Modifier.weight(1f))
                MacroProgress(stringResource(R.string.nutrition_carbs), total?.carbs, targets.carbs, c.onMintContainer, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SummaryAction(@DrawableRes icon: Int, label: String, open: () -> Unit) {
    val c = Omb.colors
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = label, onClick = open)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, Modifier.size(20.dp), tint = c.primary)
    }
}

@Composable
private fun MacroProgress(label: String, amount: Double?, target: Double?, accent: Color, modifier: Modifier) {
    val c = Omb.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = Omb.text.meta, color = c.textSecondary)
        Text(if (amount == null) "—" else if (target != null) stringResource(R.string.nutrition_compact_macro, fmt(amount, 0), fmt(target, 0))
        else stringResource(R.string.nutrition_grams_value, fmt(amount, 0)), style = Omb.text.rowTitle, color = c.text)
        if (target != null) Track(nutritionProgress(amount, target) ?: 0f, c.textSecondary.copy(alpha = .16f), accent, height = 5.dp)
    }
}

/** Water remains a first-class quick action without consuming an entire tall tile. */
@Composable
internal fun NutritionWaterTile(water: Int?, goal: Int?, busy: Boolean, onChange: (Int) -> Unit) {
    val c = Omb.colors
    val fg = c.onMintContainer
    val waterLabel: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(c.mintContainer), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_water_drop), null, Modifier.size(18.dp), tint = fg)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.nutrition_water), style = Omb.text.meta, color = c.textSecondary)
                Text(water?.let {
                    if (goal != null) stringResource(R.string.nutrition_compact_water, it, goal)
                    else stringResource(R.string.nutrition_water_ml, it)
                } ?: "—", style = Omb.text.rowTitle, color = c.text)
            }
        }
    }
    val waterButtons: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            val minus = stringResource(R.string.nutrition_diary_water_minus_accessibility)
            val plus = stringResource(R.string.nutrition_diary_water_plus_accessibility)
            PillButton(stringResource(R.string.nutrition_diary_water_minus), { onChange(-250) },
                Modifier.heightIn(min = 44.dp).semantics { contentDescription = minus }, style = PillStyle.TEXT,
                enabled = !busy && (water ?: 0) > 0)
            PillButton(stringResource(R.string.nutrition_diary_water_plus), { onChange(250) },
                Modifier.heightIn(min = 44.dp).semantics { contentDescription = plus }, container = c.mintContainer,
                content = fg, enabled = !busy && water != null && water < 20_000)
        }
    }
    Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 255.dp || LocalDensity.current.fontScale > 1.3f) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                waterLabel()
                waterButtons()
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { waterLabel() }
                waterButtons()
            }
        }
        if (goal != null) Track(nutritionProgress(water?.toDouble(), goal.toDouble()) ?: 0f, c.textSecondary.copy(alpha = .16f), fg, height = 4.dp)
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

/** OpenNutriTracker's three compact method tiles; adapted to the local stock/recipe flow. */
@Composable
internal fun AddFoodMethods(onBarcode: () -> Unit, onBatch: () -> Unit, onRecipe: () -> Unit) {
    val c = Omb.colors
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 280.dp || LocalDensity.current.fontScale > 1.3f
        if (stacked) {
            RowGroup {
                row { MethodRow(R.drawable.ic_barcode, stringResource(R.string.nutrition_scan_short), c.primaryContainer, c.onPrimaryContainer, onBarcode) }
                row { MethodRow(R.drawable.ic_restaurant, stringResource(R.string.nutrition_stock_tab), c.mintContainer, c.onMintContainer, onBatch) }
                row { MethodRow(R.drawable.ic_event_note, stringResource(R.string.nutrition_recipes), c.sunContainer, c.onSunContainer, onRecipe) }
            }
        } else {
            Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AddMethodTile(R.drawable.ic_barcode, stringResource(R.string.nutrition_scan_short),
                    c.primaryContainer, c.onPrimaryContainer, Modifier.weight(1f), onBarcode)
                AddMethodTile(R.drawable.ic_restaurant, stringResource(R.string.nutrition_stock_tab),
                    c.mintContainer, c.onMintContainer, Modifier.weight(1f), onBatch)
                AddMethodTile(R.drawable.ic_event_note, stringResource(R.string.nutrition_recipes),
                    c.sunContainer, c.onSunContainer, Modifier.weight(1f), onRecipe)
            }
        }
    }
}

@Composable
private fun AddMethodTile(@DrawableRes icon: Int, title: String, container: Color, fg: Color,
    modifier: Modifier, open: () -> Unit) {
    Column(
        modifier.fillMaxHeight().clip(OmbShapes.tile).background(container)
            .clickable(role = Role.Button, onClick = open).padding(vertical = 14.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(painterResource(icon), null, Modifier.size(26.dp), tint = fg)
        Text(title, style = Omb.text.tileLabel, color = fg, textAlign = TextAlign.Center)
    }
}

@Composable
private fun MethodRow(@DrawableRes icon: Int, title: String, container: Color, fg: Color, open: () -> Unit) {
    ListRow(title, leading = { IconTile(icon, container, fg) }, onClick = open,
        trailing = { Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Omb.colors.textSecondary) })
}

/** Live portion values use the same semantic colours and figure styles as the diary. */
@Composable
internal fun NutritionPortionCard(amount: Nutrients?, title: String = stringResource(R.string.nutrition_portion_summary), subtitle: String? = null) {
    val c = Omb.colors
    Column(
        Modifier.fillMaxWidth().clip(OmbShapes.hero).background(c.primaryContainer).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TileTitle(R.drawable.ic_restaurant, title, c.onPrimaryContainer)
        }
        Text(amount?.let { stringResource(R.string.nutrition_kcal_value, fmt(it.kcal, 0)) } ?: "—",
            style = Omb.text.figureL, color = c.onPrimaryContainer)
        if (subtitle != null) Text(subtitle, style = Omb.text.rowSub, color = c.onPrimaryContainer)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 235.dp || LocalDensity.current.fontScale > 1.25f) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PortionMacro(stringResource(R.string.nutrition_protein), amount?.protein, c.roseContainer, c.onRoseContainer, Modifier.fillMaxWidth())
                    PortionMacro(stringResource(R.string.nutrition_fat), amount?.fat, c.sunContainer, c.onSunContainer, Modifier.fillMaxWidth())
                    PortionMacro(stringResource(R.string.nutrition_carbs), amount?.carbs, c.mintContainer, c.onMintContainer, Modifier.fillMaxWidth())
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PortionMacro(stringResource(R.string.nutrition_protein), amount?.protein, c.roseContainer, c.onRoseContainer, Modifier.weight(1f))
                    PortionMacro(stringResource(R.string.nutrition_fat), amount?.fat, c.sunContainer, c.onSunContainer, Modifier.weight(1f))
                    PortionMacro(stringResource(R.string.nutrition_carbs), amount?.carbs, c.mintContainer, c.onMintContainer, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun PortionMacro(label: String, grams: Double?, container: Color, fg: Color, modifier: Modifier) {
    Column(modifier.clip(OmbShapes.inner).background(container).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = Omb.text.meta, color = fg)
        Text(grams?.let { stringResource(R.string.nutrition_grams_value, fmt(it)) } ?: "—", style = Omb.text.figureM, color = fg)
    }
}
