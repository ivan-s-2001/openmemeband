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
import club.touchtech.openmemeband.ui.today.TileChevron
import club.touchtech.openmemeband.ui.today.Track

/** Kitchen shortcuts share a thin native surface instead of three competing dashboard tiles. */
@Composable
internal fun NutritionKitchenShortcuts(recipes: Int?, batches: Int?, onRecipes: () -> Unit, onBatches: () -> Unit,
    onShopping: () -> Unit) {
    val c = Omb.colors
    BoxWithConstraints(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer).padding(6.dp)) {
        if (club.touchtech.openmemeband.ui.components.adaptiveCardColumns(maxWidth.value, 84f, LocalDensity.current.fontScale, 4f, 3) < 3) {
            Column {
                ListRow(stringResource(R.string.nutrition_recipes), recipes?.toString(), onClick = onRecipes,
                    leading = { IconTile(R.drawable.ic_event_note, c.roseContainer, c.onRoseContainer) })
                ListRow(stringResource(R.string.nutrition_batches), batches?.toString(), onClick = onBatches,
                    leading = { IconTile(R.drawable.ic_restaurant, c.sunContainer, c.onSunContainer) })
                ListRow(stringResource(R.string.manual_shopping_title), onClick = onShopping,
                    leading = { IconTile(R.drawable.ic_check, c.primaryContainer, c.onPrimaryContainer) })
            }
        } else {
            Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                KitchenAction(R.drawable.ic_event_note, stringResource(R.string.nutrition_recipes), recipes,
                    c.roseContainer, c.onRoseContainer, Modifier.weight(1f), onRecipes)
                KitchenAction(R.drawable.ic_restaurant, stringResource(R.string.nutrition_batches), batches,
                    c.sunContainer, c.onSunContainer, Modifier.weight(1f), onBatches)
                KitchenAction(R.drawable.ic_check, stringResource(R.string.manual_shopping_title), null,
                    c.primaryContainer, c.onPrimaryContainer, Modifier.weight(1f), onShopping)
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

/** Neutral diary group with one energy form and three equal-height macro forms. */
@Composable
internal fun NutritionTodayCard(total: Nutrients?, targets: NutritionTargets, onTargets: () -> Unit, onInsights: () -> Unit,
    setupProfile: Boolean = false) {
    val c = Omb.colors
    val goal = targets.kcal
    val fg = c.onPrimaryContainer
    val ratio = nutritionProgress(total?.kcal, goal)
    val remaining = diaryRemaining(total?.kcal, goal)
    Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer)
        .padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.nutrition_diary_summary), style = Omb.text.cardTitle, color = c.text, modifier = Modifier.weight(1f))
            SummaryAction(R.drawable.ic_nav_trends, stringResource(R.string.nutrition_insight_title), c.textSecondary, onInsights)
            if (!setupProfile) SummaryAction(R.drawable.ic_edit, stringResource(R.string.nutrition_goals), c.textSecondary, onTargets)
        }
        Column(Modifier.fillMaxWidth().clip(OmbShapes.inner).background(c.primaryContainer).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (total == null) {
                Text("—", style = Omb.text.figureM, color = fg)
                Text(stringResource(R.string.nutrition_loading), style = Omb.text.meta, color = fg)
            } else if (remaining != null) {
                val label = stringResource(if (remaining < 0) R.string.nutrition_energy_above_label else R.string.nutrition_energy_left_label)
                val value = stringResource(R.string.nutrition_kcal_value, fmt(kotlin.math.abs(remaining).toDouble(), 0))
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (maxWidth < 220.dp || LocalDensity.current.fontScale > 1.3f) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(label, style = Omb.text.rowSub, color = fg)
                            Text(value, style = Omb.text.figureL, color = fg)
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(label, style = Omb.text.rowSub, color = fg, modifier = Modifier.weight(1f))
                            Text(value, style = Omb.text.figureL, color = fg, textAlign = TextAlign.End)
                        }
                    }
                }
                if (ratio != null) Track(ratio, fg.copy(alpha = .19f), fg, 7.dp)
                Text(stringResource(R.string.nutrition_energy_eaten_goal, fmt(total.kcal, 0), fmt(goal!!, 0)),
                    style = Omb.text.meta, color = fg)
            } else {
                Text(stringResource(R.string.nutrition_kcal_value, fmt(total.kcal, 0)), style = Omb.text.figureL, color = fg)
                Text(stringResource(R.string.nutrition_diary_no_energy_goal), style = Omb.text.meta, color = fg)
            }
        }
        DailyMacroCards(total, targets)
        if (setupProfile) PillButton(stringResource(R.string.profile_wizard_start), onTargets, Modifier.fillMaxWidth(),
            icon = R.drawable.ic_accessibility, style = PillStyle.TONAL, container = c.surface, content = c.primary)
    }
}

@Composable
private fun DailyMacroCards(amount: Nutrients?, targets: NutritionTargets) {
    val c = Omb.colors
    val macros = listOf(
        DailyMacro(stringResource(R.string.nutrition_protein), amount?.protein, targets.protein, c.roseContainer, c.onRoseContainer),
        DailyMacro(stringResource(R.string.nutrition_fat), amount?.fat, targets.fat, c.sunContainer, c.onSunContainer),
        DailyMacro(stringResource(R.string.nutrition_carbs), amount?.carbs, targets.carbs, c.mintContainer, c.onMintContainer),
    )
    club.touchtech.openmemeband.ui.components.EqualHeightCards(macros, maxColumns = 3, minWidth = 82.dp, gap = 6.dp) { macro, modifier ->
        Column(modifier.clip(OmbShapes.inner).background(macro.container).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(macro.label, style = Omb.text.meta, color = macro.foreground)
            val value = macro.amount?.let {
                if (macro.target != null) stringResource(R.string.nutrition_compact_macro, fmt(it, 0), fmt(macro.target, 0))
                else stringResource(R.string.nutrition_grams_value, fmt(it, 0))
            } ?: "—"
            Text(value, style = Omb.text.rowTitle, color = macro.foreground)
            val fraction = nutritionProgress(macro.amount, macro.target)
            if (fraction != null) Track(fraction, macro.foreground.copy(alpha = .18f), macro.foreground, 6.dp)
        }
    }
}

private data class DailyMacro(val label: String, val amount: Double?, val target: Double?, val container: Color, val foreground: Color)

@Composable
private fun SummaryAction(@DrawableRes icon: Int, label: String, foreground: Color, open: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = label, onClick = open)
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

/** Read the amount and remaining goal at a glance. Quick amounts are not the only permitted volumes. */
@Composable
internal fun NutritionWaterTile(water: Int?, goal: Int?, busy: Boolean, failed: Boolean,
    onOpen: () -> Unit, onChange: (Int, () -> Unit) -> Unit, onCorrect: (Int, Int, () -> Unit) -> Unit,
    onGoal: (() -> Unit)?) {
    val c = Omb.colors
    val fg = c.onMintContainer
    var expanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var adding by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var correcting by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val remaining = if (water != null && goal != null) goal - water else null
    val progress = nutritionProgress(water?.toDouble(), goal?.toDouble())
    val toggleLabel = stringResource(if (expanded) R.string.nutrition_water_collapse else R.string.nutrition_water_expand)
    Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClickLabel = toggleLabel) { expanded = !expanded }
            .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconTile(R.drawable.ic_water_drop, c.mintContainer, fg, size = 32.dp)
            Text(stringResource(R.string.nutrition_water), style = Omb.text.rowTitle, color = c.text, modifier = Modifier.weight(1f))
            val amount = when {
                water == null -> "—"
                goal != null -> stringResource(R.string.nutrition_compact_water, water, goal)
                else -> stringResource(R.string.nutrition_water_ml, water)
            }
            Text(amount, style = Omb.text.rowSub, color = c.textSecondary, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
            Icon(painterResource(if (expanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more), null,
                Modifier.size(24.dp), tint = c.textSecondary)
        }
        if (expanded) Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (water == null) {
                Text(stringResource(R.string.nutrition_loading), style = Omb.text.rowSub, color = c.textSecondary)
            } else {
                if (goal != null && progress != null && remaining != null) {
                    Track(progress, c.mintContainer, fg, 7.dp)
                    Text(when {
                        remaining > 0 -> stringResource(R.string.nutrition_water_left, remaining)
                        remaining == 0 -> stringResource(R.string.nutrition_water_goal_met)
                        else -> stringResource(R.string.nutrition_water_goal_exceeded, -remaining)
                    }, style = Omb.text.rowSub, color = c.textSecondary)
                } else if (onGoal != null) {
                    PillButton(stringResource(R.string.nutrition_water_set_goal), onGoal, style = PillStyle.TEXT)
                } else Text(stringResource(R.string.nutrition_water_no_goal), style = Omb.text.rowSub, color = c.textSecondary)
                val presets = listOf(250, 500, null)
                club.touchtech.openmemeband.ui.components.EqualHeightCards(presets, maxColumns = 3, minWidth = 88.dp, gap = 6.dp) { amount, modifier ->
                    PillButton(if (amount != null) stringResource(R.string.nutrition_water_quick, amount) else stringResource(R.string.nutrition_water_other),
                        { if (amount != null) onChange(amount) {} else { onOpen(); adding = true } },
                        modifier, style = PillStyle.TONAL, container = if (amount != null) c.mintContainer else c.surface,
                        content = if (amount != null) fg else c.text,
                        enabled = !busy && (if (amount != null) waterTotalAfterChange(water, amount) != null else water < MAX_WATER_ML))
                }
                if (!busy && water > 0) PillButton(stringResource(R.string.nutrition_water_correct), { onOpen(); correcting = true },
                    style = PillStyle.TEXT, icon = R.drawable.ic_edit)
            }
        }
    }
    if (adding && water != null) WaterAddSheet(water, busy, failed, { if (!busy) adding = false }) { amount ->
        onChange(amount) { adding = false }
    }
    if (correcting && water != null) WaterCorrectionSheet(water, busy, failed, { if (!busy) correcting = false }) { expected, total ->
        onCorrect(expected, total) { correcting = false }
    }
}

@Composable
private fun WaterAddSheet(current: Int, busy: Boolean, failed: Boolean, dismiss: () -> Unit, change: (Int) -> Unit) {
    val c = Omb.colors
    var amount by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("250") }
    val ml = amount.toIntOrNull()?.takeIf { it in 1..MAX_WATER_ML }
    val result = ml?.let { waterTotalAfterChange(current, it) }
    OmbSheet(dismiss) {
        Text(stringResource(R.string.nutrition_water_add_title), style = Omb.text.sheetTitle, color = c.text)
        club.touchtech.openmemeband.ui.components.EqualHeightCards(listOf(150, 200, 250, 330, 500, 1000), maxColumns = 3, minWidth = 82.dp, gap = 6.dp) { preset, modifier ->
            PillButton(stringResource(R.string.nutrition_water_ml, preset), { amount = preset.toString() }, modifier,
                style = if (ml == preset) PillStyle.FILLED else PillStyle.TONAL,
                enabled = !busy && waterTotalAfterChange(current, preset) != null)
        }
        NutritionField(stringResource(R.string.nutrition_water_amount), amount, keyboard = KeyboardType.Number,
            onChange = { amount = it.filter(Char::isDigit).take(5) })
        if (result != null) Text(stringResource(R.string.nutrition_water_after, result), style = Omb.text.rowSub, color = c.textSecondary)
        ErrorLine(failed)
        PillButton(ml?.let { stringResource(R.string.nutrition_water_add_amount, it) } ?: stringResource(R.string.nutrition_add), { ml?.let(change) },
            Modifier.fillMaxWidth(), large = true, enabled = !busy && result != null)
    }
}

@Composable
private fun WaterCorrectionSheet(current: Int, busy: Boolean, failed: Boolean, dismiss: () -> Unit, change: (Int, Int) -> Unit) {
    val c = Omb.colors
    val expected = androidx.compose.runtime.saveable.rememberSaveable { current }
    var amount by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(expected.toString()) }
    val total = amount.toIntOrNull()?.takeIf { it in 0..MAX_WATER_ML }
    OmbSheet(dismiss) {
        Text(stringResource(R.string.nutrition_water_correct), style = Omb.text.sheetTitle, color = c.text)
        Text(stringResource(R.string.nutrition_water_current, current), style = Omb.text.rowSub, color = c.textSecondary)
        NutritionField(stringResource(R.string.nutrition_water_total_field), amount, keyboard = KeyboardType.Number,
            onChange = { amount = it.filter(Char::isDigit).take(5) })
        if (current != expected) Text(stringResource(R.string.nutrition_water_changed), style = Omb.text.rowSub, color = c.error)
        ErrorLine(failed)
        PillButton(stringResource(R.string.nutrition_save), { total?.let { change(expected, it) } }, Modifier.fillMaxWidth(), large = true,
            enabled = !busy && current == expected && total != null && total != current)
    }
}

/** One summary row per planned or previously recorded meal. Food rows belong to its own page. */
@Composable
internal fun NutritionJournal(diary: NutritionDay?, plan: club.touchtech.openmemeband.protocol.nutrition.MealPlan,
    dailyKcal: Double?, onProducts: () -> Unit, onImport: () -> Unit, onSettings: () -> Unit,
    onOpen: (Meal) -> Unit, onAdd: (Meal) -> Unit) {
    val c = Omb.colors
    val allocated = plan.calories(dailyKcal)
    val visible = plan.visible(diary?.entries.orEmpty().map { it.meal })
    Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 340.dp || LocalDensity.current.fontScale > 1.15f
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.nutrition_diary_tab), style = Omb.text.cardTitle,
                        color = c.text, modifier = Modifier.weight(1f))
                    if (!compact) PillButton(stringResource(R.string.nutrition_library), onProducts,
                        style = PillStyle.TONAL, container = c.surface, icon = R.drawable.ic_search)
                    SummaryAction(R.drawable.ic_qr_code, stringResource(R.string.nutrition_share_import), c.textSecondary, onImport)
                    SummaryAction(R.drawable.ic_settings, stringResource(R.string.nutrition_meal_plan_title), c.textSecondary, onSettings)
                }
                if (compact) PillButton(stringResource(R.string.nutrition_library), onProducts,
                    Modifier.fillMaxWidth(), style = PillStyle.TONAL, container = c.surface, icon = R.drawable.ic_search)
            }
        }
        RowGroup(container = c.surface, divider = c.surfaceContainer, shape = OmbShapes.inner) {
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
                Column {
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
                    val fraction = nutritionProgress(diary?.mealTotal(meal)?.kcal, allocated[meal]?.toDouble())
                    if (fraction != null && enabled) Track(fraction, container, foreground.copy(alpha = .8f), 5.dp,
                        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp))
                }
            }
        }
    }
}

/** Food-source shortcuts mirror the diary's compact kitchen group and semantic accents. */
@Composable
internal fun AddFoodMethods(onBarcode: () -> Unit, onBatch: () -> Unit, onRecipe: () -> Unit) {
    val c = Omb.colors
    BoxWithConstraints(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(c.surfaceContainer).padding(6.dp)) {
        if (club.touchtech.openmemeband.ui.components.adaptiveCardColumns(maxWidth.value, 84f, LocalDensity.current.fontScale, 4f, 3) < 3) {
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
    energyGoal: Int? = null, digits: Int = 1, showExtras: Boolean = true) {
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
        if (showExtras && amount?.hasExtras == true && amount != Nutrients.ZERO) ExtraNutrientReadout(amount)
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
