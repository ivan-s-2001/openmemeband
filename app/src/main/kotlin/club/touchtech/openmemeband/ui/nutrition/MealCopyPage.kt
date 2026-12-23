package club.touchtech.openmemeband.ui.nutrition

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.health.MealCopySlot
import club.touchtech.openmemeband.health.canCopyMeal
import club.touchtech.openmemeband.health.uncopiedMealLines
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.lists.PickDateDialog
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private enum class CopyDirection { INTO, OUT_OF }

/** A direction first supplies the user's context without a separate duplicate action for each case.
 * The copy always has a fixed endpoint, a chosen endpoint and an explicit, editable preview. */
@Composable
internal fun MealCopyPage(day: LocalDate, meal: Meal, vm: NutritionViewModel,
    busy: Boolean, failed: Boolean, back: () -> Unit, done: (LocalDate, Meal) -> Unit) {
    val anchor = MealCopySlot(day, meal)
    val today = LocalDate.now()
    val anchorFlow = remember(day) { vm.mealDay(day) }
    val observed by anchorFlow.collectAsStateWithLifecycle(initialValue = null)
    val data = observed?.takeIf { it.diary.date == day }
    val anchorEntries = data?.diary?.meal(meal).orEmpty()
    val canInto = data != null && meal in data.plan.weights && !day.isAfter(today)
    val canOut = anchorEntries.isNotEmpty() && !day.isAfter(today)
    var direction by remember(anchor) { mutableStateOf<CopyDirection?>(null) }
    val activeDirection = direction
    if (activeDirection == null) {
        NutritionPage(stringResource(R.string.nutrition_copy_meal), back,
            subtitle = copySlotLabel(anchor)) {
            if (data == null) Text(stringResource(R.string.nutrition_loading), color = Omb.colors.textSecondary)
            else if (!canInto && !canOut) NutritionStateCard(R.drawable.ic_content_copy, stringResource(R.string.nutrition_copy_no_direction))
            else RowGroup {
                if (canInto) row {
                    NavRow(stringResource(R.string.nutrition_copy_into), stringResource(R.string.nutrition_copy_into_hint),
                        icon = R.drawable.ic_content_paste, onClick = { direction = CopyDirection.INTO })
                }
                if (canOut) row {
                    NavRow(stringResource(R.string.nutrition_copy_out_of), stringResource(R.string.nutrition_copy_out_of_hint),
                        icon = R.drawable.ic_content_copy, onClick = { direction = CopyDirection.OUT_OF })
                }
            }
        }
        return
    }

    val copyingInto = activeDirection == CopyDirection.INTO
    val initialOtherDay = if (copyingInto) day.minusDays(1)
    else if (day == today && data?.plan?.enabled?.none { it != meal } == true) day.minusDays(1)
    else today
    var otherDay by remember(anchor, activeDirection) { mutableStateOf(initialOtherDay.coerceAtMost(today)) }
    var requestedMeal by remember(anchor, activeDirection) { mutableStateOf(meal) }
    val otherFlow = remember(otherDay) { vm.mealDay(otherDay) }
    val otherObserved by otherFlow.collectAsStateWithLifecycle(initialValue = null)
    val otherData = otherObserved?.takeIf { it.diary.date == otherDay }
    val availableMeals = otherData?.let {
        val choices = if (copyingInto) Meal.entries.filter { candidate -> it.diary.meal(candidate).isNotEmpty() }
        else it.plan.enabled
        choices.filter { candidate ->
            val other = MealCopySlot(otherDay, candidate)
            canCopyMeal(anchor, other, today)
        }
    }.orEmpty()
    val otherMeal = requestedMeal.takeIf { it in availableMeals } ?: availableMeals.firstOrNull()
    val other = otherMeal?.let { MealCopySlot(otherDay, it) }
    val source = if (copyingInto) other else anchor
    val destination = if (copyingInto) anchor else other
    val sourceEntries = if (copyingInto) otherMeal?.let { otherData?.diary?.meal(it) }.orEmpty() else anchorEntries
    val destinationEntries = if (copyingInto) anchorEntries else otherMeal?.let { otherData?.diary?.meal(it) }.orEmpty()
    val selection = remember(source, sourceEntries) { mutableStateOf(initialSharedMealLines(sourceEntries)) }
    val lines = selection.value
    val selected = selectedMealCopyLines(sourceEntries, lines)
    val pending = selected?.let { uncopiedMealLines(it, destinationEntries) }.orEmpty()
    val skipped = (selected?.size ?: 0) - pending.size
    val valid = source != null && destination != null && data != null && otherData != null &&
        (if (copyingInto) canInto else canOut) && pending.isNotEmpty() && canCopyMeal(source, destination, today)
    val title = stringResource(if (copyingInto) R.string.nutrition_copy_into else R.string.nutrition_copy_out_of)
    NutritionPage(title, {
        if (!busy) { vm.clearError(); direction = null }
    }, footer = {
        ErrorLine(failed)
        PillButton(stringResource(R.string.nutrition_copy_confirm), {
            if (valid && source != null && destination != null && selected != null) {
                vm.copyMeal(source, destination, selected) { done(destination.day, destination.meal) }
            }
        }, Modifier.fillMaxWidth(), enabled = valid && !busy, large = true)
    }) {
        RowGroup {
            row {
                ListRow(
                    stringResource(if (copyingInto) R.string.nutrition_copy_target else R.string.nutrition_copy_source),
                    copySlotLabel(anchor),
                    leading = { Icon(painterResource(R.drawable.ic_restaurant), null, tint = Omb.colors.primary) },
                )
            }
        }
        SectionTitle(stringResource(if (copyingInto) R.string.nutrition_copy_source else R.string.nutrition_copy_target))
        MealCopyDateRow(otherDay, today, !busy) {
            otherDay = it
            vm.clearError()
        }
        if (otherData == null) Text(stringResource(R.string.nutrition_loading), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        else if (availableMeals.isEmpty()) NutritionStateCard(R.drawable.ic_calendar_today,
            stringResource(if (copyingInto) R.string.nutrition_copy_no_source else R.string.nutrition_copy_no_target))
        else if (otherMeal != null) {
            NutritionMealChoices(otherMeal, availableMeals, !busy) {
                requestedMeal = it
                vm.clearError()
            }
        }
        if (sourceEntries.isNotEmpty() && source != null && destination != null && otherData != null) {
            SectionTitle(stringResource(R.string.nutrition_copy_items))
            SharedMealChoices(NutritionSharePayload.MealContents(source.meal, sourceEntries), lines, busy) { changed ->
                selection.value = lines.map { if (it.index == changed.index) changed else it }
            }
            if (selected.orEmpty().any { it.original.batchId != null || it.original.catalogSource == "family_local" }) {
                Text(stringResource(R.string.nutrition_repeat_stock_note), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            }
            if (destinationEntries.isNotEmpty()) Text(stringResource(R.string.nutrition_copy_keeps_target),
                style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            if (skipped > 0) Text(stringResource(R.string.nutrition_copy_skipped, skipped), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            if (pending.isNotEmpty()) NutritionPortionCard(
                sharedMealTotal(pending.map { it.original.copy(grams = it.grams) }),
                title = stringResource(R.string.nutrition_copy_added),
                subtitle = stringResource(R.string.nutrition_copy_line_count, pending.size),
            )
        }
    }
}

@Composable
private fun copyDateLabel(day: LocalDate): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LocalConfiguration.current.locales[0]).format(day)

@Composable
private fun copySlotLabel(slot: MealCopySlot): String = "${copyDateLabel(slot.day)} · ${mealLabel(slot.meal)}"

@Composable
private fun MealCopyDateRow(day: LocalDate, today: LocalDate, enabled: Boolean, select: (LocalDate) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    RowGroup {
        row {
            ListRow(stringResource(R.string.nutrition_quick_date), copyDateLabel(day), enabled = enabled, onClick = { choosing = true },
                trailing = { Icon(painterResource(R.drawable.ic_calendar_today), null, tint = Omb.colors.primary) })
        }
    }
    if (choosing) PickDateDialog(day, { if (!it.isAfter(today)) select(it) }, { choosing = false }, latest = today)
}
