package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.protocol.nutrition.ShoppingKind
import club.touchtech.openmemeband.protocol.nutrition.ShoppingNeed
import club.touchtech.openmemeband.protocol.nutrition.WeeklyShopping
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.dateRange
import java.time.LocalDate

/** Child page of the existing planner; no new tab or separate food-supply database. */
@Composable
internal fun WeeklyShoppingScreen(today: LocalDate, shopping: WeeklyShopping?, onBack: () -> Unit) {
    val context = LocalContext.current
    val checks = remember(context) { ShoppingChecklistStore(context) }
    var checked by remember(checks) { mutableStateOf(checks.checked()) }
    val tokens = shopping?.needs?.flatMap { need -> need.purchases.map { it.token } }?.toSet()
    LaunchedEffect(tokens) {
        if (tokens != null) {
            val current = checked.intersect(tokens)
            if (current != checked) {
                checked = current
                checks.save(current)
            }
        }
    }

    NutritionPage(stringResource(R.string.weekly_shopping_title), onBack, dateRange(today, today.plusDays(6))) {
        if (shopping == null) {
            Text(stringResource(R.string.nutrition_loading), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            return@NutritionPage
        }
        Text(stringResource(R.string.weekly_shopping_hint), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        if (shopping.needs.isEmpty() && shopping.prepared.isEmpty() && shopping.missingRecipes.isEmpty()) {
            NutritionStateCard(R.drawable.ic_calendar_today, stringResource(R.string.weekly_shopping_empty))
        }
        for (purchased in listOf(false, true)) {
            val rows = shopping.needs.filter { it.isPurchased(checked) == purchased }
            if (rows.isEmpty()) continue
            SectionTitle(stringResource(if (purchased) R.string.weekly_shopping_purchased else R.string.weekly_shopping_needed))
            RowGroup {
                for (need in rows) row {
                    ShoppingNeedRow(need, checked, purchased) { value ->
                        val ids = need.purchases.map { it.token }.toSet()
                        checked = if (value) checked + ids else checked - ids
                        checks.save(checked)
                    }
                }
            }
        }
        if (shopping.prepared.isNotEmpty()) {
            SectionTitle(stringResource(R.string.weekly_shopping_prepared))
            Text(stringResource(R.string.weekly_shopping_prepared_hint), style = Omb.text.meta, color = Omb.colors.textSecondary)
            RowGroup {
                for (item in shopping.prepared) row {
                    val details = listOfNotNull(
                        stringResource(R.string.weekly_shopping_stock, shoppingGrams(item.coveredGrams)).takeIf { item.coveredGrams > 0 },
                        stringResource(R.string.weekly_shopping_shortage, shoppingGrams(item.missingGrams)).takeIf { item.missingGrams > 0 },
                    ).joinToString(" · ")
                    ListRow(item.name, details)
                }
            }
        }
        if (shopping.missingRecipes.isNotEmpty()) {
            SectionTitle(stringResource(R.string.weekly_shopping_missing_recipes))
            RowGroup {
                for (recipe in shopping.missingRecipes) row {
                    ListRow(recipe.name, stringResource(R.string.weekly_shopping_recipe_unavailable, fmt(recipe.percentage, 2)))
                }
            }
        }
    }
}

@Composable
private fun ShoppingNeedRow(need: ShoppingNeed, marks: Set<String>, checked: Boolean, change: (Boolean) -> Unit) {
    val purchasedGrams = need.purchasedGrams(marks)
    val weight = if (!checked && purchasedGrams > 0) stringResource(R.string.weekly_shopping_partial,
        shoppingGrams(need.remainingGrams(marks)), shoppingGrams(purchasedGrams)) else shoppingGrams(need.grams)
    val details = listOfNotNull(need.brand?.takeIf { it.isNotBlank() }, weight,
        stringResource(R.string.weekly_shopping_ingredient).takeIf { need.kind == ShoppingKind.INGREDIENT }).joinToString(" · ")
    ListRow(need.name, details, modifier = Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = change),
        trailing = {
            Checkbox(checked, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = Omb.colors.primary, uncheckedColor = Omb.colors.textSecondary, checkmarkColor = Omb.colors.onPrimary))
        })
}

@Composable
private fun shoppingGrams(value: Double): String =
    if (value > 0 && value < 0.001) stringResource(R.string.weekly_shopping_tiny_grams)
    else stringResource(R.string.nutrition_grams_value, fmt(value, 3))
