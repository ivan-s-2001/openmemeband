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
import androidx.compose.material3.Text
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
import club.touchtech.openmemeband.ui.today.GoalRing
import club.touchtech.openmemeband.ui.today.Tile
import club.touchtech.openmemeband.ui.today.TileChevron
import club.touchtech.openmemeband.ui.today.TileTitle
import club.touchtech.openmemeband.ui.today.Track

/** Recipe management is directly beneath the diary summary, not hidden behind an icon. */
@Composable
internal fun NutritionKitchenShortcuts(recipes: Int?, batches: Int?, onRecipes: () -> Unit, onBatches: () -> Unit) {
    val c = Omb.colors
    Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        KitchenTile(R.drawable.ic_event_note, stringResource(R.string.nutrition_recipes), recipes,
            c.roseContainer, c.onRoseContainer, Modifier.weight(1f), onRecipes)
        KitchenTile(R.drawable.ic_restaurant, stringResource(R.string.nutrition_batches), batches,
            c.sunContainer, c.onSunContainer, Modifier.weight(1f), onBatches)
    }
}

@Composable
private fun KitchenTile(@DrawableRes icon: Int, title: String, count: Int?, container: Color, fg: Color,
    modifier: Modifier, open: () -> Unit) {
    Tile(container, OmbShapes.tile, modifier, onClick = open) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, Modifier.size(20.dp), tint = fg)
            TileChevron(fg)
        }
        Text(title, style = Omb.text.tileLabel, color = fg)
        Text(count?.let { fmt(it.toDouble(), 0) } ?: "—", style = Omb.text.figureM, color = fg)
    }
}

/**
 * Daily food energy mirrors the blue goal hero on Today and the native progress rows on Trends.
 * The figure represents diary intake (not an estimate of actually eaten food or energy balance).
 * Missing targets or unopened diary data never produce a fabricated goal or completion state.
 */
@Composable
internal fun NutritionTodayCard(total: Nutrients?, targets: NutritionTargets, onTargets: () -> Unit) {
    val c = Omb.colors
    val hasTarget = targets.kcal != null || targets.protein != null || targets.fat != null || targets.carbs != null
    val track = c.onPrimary.copy(alpha = .20f)
    val goal = targets.kcal
    val energyRatio = nutritionProgress(total?.kcal, goal)
    val energyLabel: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TileTitle(R.drawable.ic_restaurant, stringResource(R.string.nutrition_diary_logged_energy), c.onPrimary)
            }
            Text(total?.kcal?.let { fmt(it, 0) } ?: "—", style = Omb.text.figureXL, color = c.onPrimary)
            if (goal != null) {
                Text(
                    stringResource(R.string.nutrition_goal_value, stringResource(R.string.nutrition_kcal_value, fmt(goal, 0))),
                    style = Omb.text.meta, color = c.onPrimary,
                )
            } else {
                Text(stringResource(R.string.nutrition_goals_not_set).takeUnless { hasTarget } ?: stringResource(R.string.nutrition_diary_no_energy_goal),
                    style = Omb.text.meta, color = c.onPrimary)
            }
        }
    }
    val energyRing: @Composable () -> Unit = {
        if (goal != null) {
            Box(Modifier.size(78.dp), contentAlignment = Alignment.Center) {
                GoalRing(energyRatio ?: 0f, track, c.mintContainer, diameter = 78.dp)
                // Show the real amount vs. target, even above 100%; only the drawn arc is clamped.
                Text(total?.kcal?.let { "${fmt(it / goal * 100, 0)}%" } ?: "—",
                    style = Omb.text.figureS, color = c.onPrimary, textAlign = TextAlign.Center)
            }
        }
    }
    Column(
        Modifier.fillMaxWidth().clip(OmbShapes.hero).background(c.primary).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.nutrition_diary_summary), style = Omb.text.hero, color = c.onPrimary, modifier = Modifier.weight(1f))
            val editLabel = stringResource(R.string.nutrition_goals)
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(c.onPrimary.copy(alpha = .15f))
                    .clickable(role = Role.Button, onClickLabel = editLabel, onClick = onTargets)
                    .semantics { contentDescription = editLabel },
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_edit), null, Modifier.size(18.dp), tint = c.onPrimary)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 220.dp || LocalDensity.current.fontScale > 1.4f) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    energyLabel()
                    if (goal != null) energyRing()
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f)) { energyLabel() }
                    energyRing()
                }
            }
        }
        // These are independent gram targets, not a percent breakdown of calories. The same
        // Track() primitive is used for metrics in Today and Trends.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val stacked = maxWidth < 235.dp || LocalDensity.current.fontScale > 1.25f
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MacroProgress(stringResource(R.string.nutrition_protein), total?.protein, targets.protein, c.roseContainer, Modifier.fillMaxWidth())
                    MacroProgress(stringResource(R.string.nutrition_fat), total?.fat, targets.fat, c.sunContainer, Modifier.fillMaxWidth())
                    MacroProgress(stringResource(R.string.nutrition_carbs), total?.carbs, targets.carbs, c.mintContainer, Modifier.fillMaxWidth())
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MacroProgress(stringResource(R.string.nutrition_protein), total?.protein, targets.protein, c.roseContainer, Modifier.weight(1f))
                    MacroProgress(stringResource(R.string.nutrition_fat), total?.fat, targets.fat, c.sunContainer, Modifier.weight(1f))
                    MacroProgress(stringResource(R.string.nutrition_carbs), total?.carbs, targets.carbs, c.mintContainer, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun MacroProgress(label: String, amount: Double?, target: Double?, accent: Color, modifier: Modifier) {
    val c = Omb.colors
    Column(
        modifier.clip(OmbShapes.inner).background(c.onPrimary.copy(alpha = .10f)).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(label, style = Omb.text.meta, color = c.onPrimary)
        Text(amount?.let { stringResource(R.string.nutrition_grams_value, fmt(it, 0)) } ?: "—",
            style = Omb.text.figureM, color = c.onPrimary)
        if (target != null) {
            Track(nutritionProgress(amount, target) ?: 0f, c.onPrimary.copy(alpha = .20f), accent, height = 6.dp)
            Text(stringResource(R.string.nutrition_goal_value, stringResource(R.string.nutrition_grams_value, fmt(target, 0))),
                style = Omb.text.meta, color = c.onPrimary)
        }
    }
}

/** Standalone mint health tile, like the steps tile; the small actions log exactly 250 ml. */
@Composable
internal fun NutritionWaterTile(water: Int?, goal: Int?, busy: Boolean, onChange: (Int) -> Unit) {
    val c = Omb.colors
    val fg = c.onMintContainer
    val waterLabel: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TileTitle(R.drawable.ic_water_drop, stringResource(R.string.nutrition_water), fg)
            }
            Text(water?.let { stringResource(R.string.nutrition_water_ml, it) } ?: "—", style = Omb.text.figureL, color = fg)
            if (goal != null) Text(stringResource(R.string.nutrition_water_goal, goal), style = Omb.text.meta, color = fg)
        }
    }
    val waterButtons: @Composable () -> Unit = {
        val minusLabel = stringResource(R.string.nutrition_diary_water_minus_accessibility)
        val plusLabel = stringResource(R.string.nutrition_diary_water_plus_accessibility)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            PillButton(
                stringResource(R.string.nutrition_diary_water_minus), { onChange(-250) },
                Modifier.heightIn(min = 44.dp).semantics { contentDescription = minusLabel },
                style = PillStyle.TONAL, container = c.surface, content = fg,
                enabled = !busy && (water ?: 0) > 0,
            )
            PillButton(
                stringResource(R.string.nutrition_diary_water_plus), { onChange(250) },
                Modifier.heightIn(min = 44.dp).semantics { contentDescription = plusLabel },
                container = fg, content = c.mintContainer,
                enabled = !busy && water != null && water < 20_000,
            )
        }
    }
    Column(
        Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.mintContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 255.dp || LocalDensity.current.fontScale > 1.3f) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    waterLabel()
                    waterButtons()
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { waterLabel() }
                    waterButtons()
                }
            }
        }
        if (goal != null) {
            Track(nutritionProgress(water?.toDouble(), goal.toDouble()) ?: 0f, fg.copy(alpha = .16f), fg, height = 6.dp)
        }
    }
}

/**
 * The diary is a native Section Group rather than four identical enclosing cards. Each meal
 * remains one visibly actionable row; its entries keep their direct edit/portion navigation.
 */
@Composable
internal fun NutritionJournal(diary: NutritionDay?, onAdd: (Meal) -> Unit, onEntry: (FoodEntry) -> Unit) {
    RowGroup {
        Meal.entries.forEach { meal ->
            row { MealSection(meal, diary, onAdd = { onAdd(meal) }, onEntry = onEntry) }
        }
    }
}

@Composable
private fun MealSection(meal: Meal, diary: NutritionDay?, onAdd: () -> Unit, onEntry: (FoodEntry) -> Unit) {
    val c = Omb.colors
    val (icon, container, foreground) = when (meal) {
        Meal.BREAKFAST -> Triple(R.drawable.ic_brightness_high, c.sunContainer, c.onSunContainer)
        Meal.LUNCH -> Triple(R.drawable.ic_restaurant, c.mintContainer, c.onMintContainer)
        Meal.DINNER -> Triple(R.drawable.ic_bedtime, c.primaryContainer, c.onPrimaryContainer)
        Meal.SNACK -> Triple(R.drawable.ic_local_fire, c.roseContainer, c.onRoseContainer)
    }
    val entries = diary?.meal(meal).orEmpty()
    val summary = when {
        diary == null -> stringResource(R.string.nutrition_loading)
        entries.isEmpty() -> stringResource(R.string.nutrition_empty_meal)
        else -> stringResource(R.string.nutrition_kcal_value, fmt(diary.mealTotal(meal).kcal, 0))
    }
    val label = mealLabel(meal)
    val addLabel = stringResource(R.string.nutrition_add_to_meal, label)
    Column {
        // ListRow's leading shape/spacing/typography are the native shared row layout.
        ListRow(
            title = label,
            subtitle = summary,
            modifier = Modifier.semantics { contentDescription = "$addLabel, $summary" },
            leading = { IconTile(icon, container, foreground) },
            onClick = onAdd,
            trailing = {
                if (entries.isNotEmpty()) NutritionShareAction(NutritionSharePayload.MealContents(meal, entries))
                Box(Modifier.size(36.dp).clip(CircleShape).background(c.primary), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_add), null, Modifier.size(20.dp), tint = c.onPrimary)
                }
            },
        )
        entries.forEach { entry ->
            val portion = stringResource(R.string.nutrition_portion_line, fmt(entry.grams, 3), fmt(entry.nutrients.kcal, 0))
            Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp).height(1.dp).background(c.surface))
            ListRow(
                entry.name,
                listOfNotNull(entry.brand, portion, if (entry.batchId != null) stringResource(R.string.nutrition_batch_entry_label) else null).joinToString(" · "),
                modifier = Modifier.padding(start = 12.dp),
                onClick = { onEntry(entry) },
                trailing = { Icon(painterResource(R.drawable.ic_edit), null, tint = c.textSecondary) },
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
