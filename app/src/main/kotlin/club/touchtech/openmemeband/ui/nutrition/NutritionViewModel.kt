package club.touchtech.openmemeband.ui.nutrition

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import club.touchtech.openmemeband.family.FamilyManager
import club.touchtech.openmemeband.family.FamilyRole
import club.touchtech.openmemeband.features
import club.touchtech.openmemeband.features.nutritionActivity
import club.touchtech.openmemeband.health.HealthStore
import club.touchtech.openmemeband.health.MealCopyLine
import club.touchtech.openmemeband.health.MealCopySlot
import club.touchtech.openmemeband.health.ProductPreferences
import club.touchtech.openmemeband.health.WaterEntry
import club.touchtech.openmemeband.health.addWaterEntry
import club.touchtech.openmemeband.health.consumePreparedDish
import club.touchtech.openmemeband.health.copyNutritionEntries
import club.touchtech.openmemeband.health.copyNutritionMeal
import club.touchtech.openmemeband.health.createPreparedDish
import club.touchtech.openmemeband.health.currentHealthProfile
import club.touchtech.openmemeband.health.deleteMealTemplate
import club.touchtech.openmemeband.health.deletePreparedDish
import club.touchtech.openmemeband.health.deleteRecipeTemplate
import club.touchtech.openmemeband.health.editWaterEntry
import club.touchtech.openmemeband.health.importSharedRecipe
import club.touchtech.openmemeband.health.lastNutritionPortions
import club.touchtech.openmemeband.health.logMealBasket
import club.touchtech.openmemeband.health.logNutritionFood
import club.touchtech.openmemeband.health.logPreparedDish
import club.touchtech.openmemeband.health.moveNutritionEntry
import club.touchtech.openmemeband.health.nutritionBatchIngredients
import club.touchtech.openmemeband.health.nutritionBatchPlan
import club.touchtech.openmemeband.health.nutritionBatchUsage
import club.touchtech.openmemeband.health.nutritionBatches
import club.touchtech.openmemeband.health.nutritionDay
import club.touchtech.openmemeband.health.nutritionDayMarks
import club.touchtech.openmemeband.health.nutritionDayTargets
import club.touchtech.openmemeband.health.nutritionFoods
import club.touchtech.openmemeband.health.nutritionMealTemplates
import club.touchtech.openmemeband.health.nutritionProductPreferences
import club.touchtech.openmemeband.health.nutritionRecipeTemplates
import club.touchtech.openmemeband.health.nutritionSettings
import club.touchtech.openmemeband.health.nutritionWater
import club.touchtech.openmemeband.health.recentNutritionProductIds
import club.touchtech.openmemeband.health.recordedMealPlan
import club.touchtech.openmemeband.health.removeNutritionEntry
import club.touchtech.openmemeband.health.removeWaterEntry
import club.touchtech.openmemeband.health.renameMealTemplate
import club.touchtech.openmemeband.health.saveAndLogNutritionFood
import club.touchtech.openmemeband.health.saveMealTemplateFromDiary
import club.touchtech.openmemeband.health.saveNutritionFood
import club.touchtech.openmemeband.health.saveNutritionProductPreferences
import club.touchtech.openmemeband.health.saveNutritionSettings
import club.touchtech.openmemeband.health.saveRecipeTemplate
import club.touchtech.openmemeband.health.setWaterGoal
import club.touchtech.openmemeband.health.updateNutritionEntry
import club.touchtech.openmemeband.health.updatePreparedDish
import club.touchtech.openmemeband.health.waterDiary
import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.MealPlan
import club.touchtech.openmemeband.protocol.nutrition.NutritionActivity
import club.touchtech.openmemeband.protocol.nutrition.NutritionDay
import club.touchtech.openmemeband.protocol.nutrition.NutritionGoalMode
import club.touchtech.openmemeband.protocol.nutrition.NutritionProfileInput
import club.touchtech.openmemeband.protocol.nutrition.NutritionReferenceSex
import club.touchtech.openmemeband.protocol.nutrition.NutritionSettings
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import club.touchtech.openmemeband.protocol.nutrition.NutritionWeightGoal
import club.touchtech.openmemeband.protocol.nutrition.PreparedDish
import club.touchtech.openmemeband.protocol.nutrition.PreparedDishDraft
import club.touchtech.openmemeband.protocol.nutrition.PreparedDishEditBasis
import club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate
import java.time.LocalDate
import java.time.Period
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class NutritionDayOverview(val diary: NutritionDay, val waterMl: Int, val targets: NutritionTargets, val plan: MealPlan, val hasPlan: Boolean)

internal data class MealDayData(val diary: NutritionDay, val plan: MealPlan, val targets: NutritionTargets, val hasPlan: Boolean)

data class NutritionProfileContext(
    val input: NutritionProfileInput? = null,
    val activity: NutritionActivity? = null,
    val direction: NutritionWeightGoal? = null,
    val paceKgPerWeek: Double? = null,
    val targetWeightKg: Double? = null,
) {
    fun effective(settings: NutritionSettings): NutritionTargets = settings.effective(input, activity, direction, paceKgPerWeek, targetWeightKg)
    fun estimate(settings: NutritionSettings): NutritionTargets? = settings.estimate(input, activity, direction, paceKgPerWeek, targetWeightKg)
}

class NutritionViewModel(application: Application) : AndroidViewModel(application) {
    private val store = HealthStore.get(application)
    private val family = FamilyManager.get(application)
    private val _date = MutableStateFlow(LocalDate.now())
    val date = _date.asStateFlow()
    internal val calendarMarks = combine(date.map { nutritionWeekEnd(it, LocalDate.now()) }.distinctUntilChanged(), store.changes) { end, _ ->
        NutritionCalendarMarks(end, store.nutritionDayMarks(end.minusDays(6), end))
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val products: StateFlow<List<FoodProduct>?> = store.changes.map { store.nutritionFoods() }
        .flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val recentProductIds: StateFlow<List<Long>> = store.changes.map { store.recentNutritionProductIds() }
        .flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    internal val productPreferences = store.changes.map { store.nutritionProductPreferences() }
        .flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    internal val lastPortions = store.changes.map { store.lastNutritionPortions() }
        .flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    internal fun saveProductPreferences(id: Long, preferences: ProductPreferences, done: () -> Unit = {}) =
        mutate({ store.saveNutritionProductPreferences(id, preferences) }) { done() }

    internal fun repeatEntries(entries: List<FoodEntry>, day: LocalDate, meal: Meal, done: () -> Unit) =
        mutate({ store.copyNutritionEntries(entries, day, meal, effectiveTargets.value) }) { done() }

    internal fun copyMeal(source: MealCopySlot, destination: MealCopySlot, lines: List<MealCopyLine>, done: () -> Unit) =
        mutate({ store.copyNutritionMeal(source, destination, lines, effectiveTargets.value) }) { done() }

    internal fun moveEntry(entry: FoodEntry, day: LocalDate, meal: Meal, done: () -> Unit) =
        mutate({ store.moveNutritionEntry(entry, day, meal, effectiveTargets.value) }) { done() }

    val templates: StateFlow<List<RecipeTemplate>?> = store.changes.map { store.nutritionRecipeTemplates() }
        .flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val batches: StateFlow<List<PreparedDish>?> = store.changes.map { store.nutritionBatches() }
        .flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    internal fun batchComposition(id: Long) = store.changes.map {
        Triple(store.nutritionBatchIngredients(id), store.nutritionBatchPlan(id), store.nutritionBatchUsage(id))
    }.flowOn(Dispatchers.IO)

    val settings: StateFlow<NutritionSettings> = store.changes.map { store.nutritionSettings() }
        .flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NutritionSettings(NutritionGoalMode.ESTIMATED))
    val profile: StateFlow<NutritionProfileContext> = combine(application.features.state, store.changes) { feature, _ ->
        val shared = store.currentHealthProfile(feature.profile)
        val user = shared.user
        val sex = when (user?.sex) {
            1 -> NutritionReferenceSex.MALE
            2 -> NutritionReferenceSex.FEMALE
            else -> null
        }
        val weight = shared.currentWeightKg
        val input = if (user != null && sex != null && weight != null)
            NutritionProfileInput(Period.between(user.birthday, LocalDate.now()).years, sex, user.heightCm, weight)
        else null
        val activity = feature.lifestyleGoals.activityLevel.nutritionActivity()
        val direction = NutritionWeightGoal.entries.firstOrNull { it.name == feature.lifestyleGoals.bodyDirection?.name }
        NutritionProfileContext(input, activity, direction, feature.lifestyleGoals.paceKgPerWeek, feature.lifestyleGoals.targetWeightKg)
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NutritionProfileContext())

    val effectiveTargets: StateFlow<NutritionTargets> = combine(settings, profile) { config, context -> context.effective(config) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NutritionTargets())

    /** All data displayed on one diary date is tagged together; never show yesterday's water or goal on today's calendar. */
    internal val dailyOverview: StateFlow<NutritionDayOverview?> = combine(date, store.changes, effectiveTargets) { day, _, current ->
        val plan = store.recordedMealPlan(day)
        NutritionDayOverview(store.nutritionDay(day), store.nutritionWater(day),
            if (day == LocalDate.now()) current else store.nutritionDayTargets(day) ?: NutritionTargets(),
            plan ?: MealPlan.DEFAULT, plan != null)
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** A dated water screen observes the goal and its individual records in one transaction. */
    internal fun waterDay(day: LocalDate) = store.changes.map { store.waterDiary(day) }.flowOn(Dispatchers.IO)

    internal fun mealDay(day: LocalDate) = combine(store.changes, effectiveTargets) { _, effective ->
        val recorded = store.recordedMealPlan(day)
        MealDayData(store.nutritionDay(day), recorded ?: MealPlan.DEFAULT,
            if (day == LocalDate.now()) effective else store.nutritionDayTargets(day) ?: NutritionTargets(),
            recorded != null)
    }.flowOn(Dispatchers.IO)

    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _failed = MutableStateFlow(false)
    val failed = _failed.asStateFlow()

    fun shift(days: Long) {
        _date.value = _date.value.plusDays(days).coerceAtMost(LocalDate.now())
    }

    fun today() { selectDate(LocalDate.now()) }
    fun selectDate(day: LocalDate) { _date.value = day.coerceAtMost(LocalDate.now()) }
    fun clearError() { _failed.value = false }

    internal fun saveFood(food: FoodProduct, preferences: ProductPreferences? = null, done: (FoodProduct) -> Unit) = mutate({ store.saveNutritionFood(food, preferences).also { if (food.id == 0L) family.autoShareProduct(it) } }, done)
    internal val mealTemplates: StateFlow<List<MealTemplate>?> = store.changes.map { store.nutritionMealTemplates() }
        .flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    internal fun addBasket(operation: java.util.UUID, lines: List<MealBasketLine>, day: LocalDate, meal: Meal, done: () -> Unit) =
        mutate({ store.logMealBasket(operation, lines, day, meal, effectiveTargets.value).forEach { runCatching { family.autoShareProduct(it) } } }) { done() }

    internal fun saveMealTemplate(name: String, day: LocalDate, meal: Meal, done: () -> Unit) =
        mutate({ store.saveMealTemplateFromDiary(name, day, meal) }) { done() }

    internal fun renameMealTemplate(id: Long, name: String, done: () -> Unit) =
        mutate({ store.renameMealTemplate(id, name) }) { done() }

    internal fun removeMealTemplate(id: Long, done: () -> Unit) =
        mutate({ store.deleteMealTemplate(id) }) { done() }

    fun log(food: FoodProduct, day: LocalDate, meal: Meal, grams: Double, done: () -> Unit) =
        mutate({
            require(food.recipe == null) { "Prepare a recipe before logging it" }
            store.logNutritionFood(food.entry(day, meal, grams), effectiveTargets.value)
        }) { done() }

    internal fun saveAndLog(food: FoodProduct, day: LocalDate, meal: Meal, grams: Double, preferences: ProductPreferences? = null, done: () -> Unit) =
        mutate({ store.saveAndLogNutritionFood(food, day, meal, grams, effectiveTargets.value, preferences) }) { done() }

    fun saveRecipe(template: RecipeTemplate, done: (RecipeTemplate) -> Unit) =
        mutate({ store.saveRecipeTemplate(template).also { if (template.id == 0L) family.autoShareNew("recipe", it.id) } }, done)

    fun copyFamilyRecipe(template: RecipeTemplate, done: (RecipeTemplate) -> Unit) =
        mutate({ store.importSharedRecipe(template.copy(id = 0)) }, done)

    private fun checkedDeletionRole(): FamilyRole {
        val role = family.deletionRole()
        val state = family.state.value
        if (role is FamilyRole.Guest) check(!state.pending && !state.recoveryBusy && state.rejectedDish == null)
        return role
    }

    fun deleteRecipe(id: Long, done: () -> Unit) =
        mutate({ store.deleteRecipeTemplate(id, checkedDeletionRole()) }) { done() }

    fun deleteBatch(id: Long, done: () -> Unit) =
        mutate({ store.deletePreparedDish(id, checkedDeletionRole()) }) { done() }

    fun prepare(draft: PreparedDishDraft, done: (PreparedDish) -> Unit) =
        mutate({ store.createPreparedDish(draft).also { family.autoShareNew("batch", it.id) } }, done)

    fun editBatch(basis: PreparedDishEditBasis, draft: PreparedDishDraft, done: (PreparedDish) -> Unit) =
        mutate({ store.updatePreparedDish(basis, draft, family.deletionRole()) }, done)

    fun logBatch(id: Long, day: LocalDate, meal: Meal, grams: Double, done: () -> Unit) =
        mutate({ store.logPreparedDish(id, day, meal, grams, effectiveTargets.value) }) { done() }

    fun consumeBatch(id: Long, grams: Double, done: () -> Unit) =
        mutate({ store.consumePreparedDish(id, grams) }) { done() }

    fun finishBatch(id: Long, done: () -> Unit) =
        mutate({ store.consumePreparedDish(id, null, finish = true) }) { done() }

    fun edit(entry: FoodEntry, grams: Double, meal: Meal, done: () -> Unit) =
        mutate({ store.updateNutritionEntry(entry, grams, meal) }) { done() }

    fun remove(entry: FoodEntry, done: () -> Unit) =
        mutate({ store.removeNutritionEntry(entry.id) }) { done() }

    fun addWater(day: LocalDate, ml: Int, done: () -> Unit = {}) =
        mutate({ store.addWaterEntry(day, ml, effectiveTargets.value) }) { done() }

    internal fun editWater(day: LocalDate, entry: WaterEntry, ml: Int, done: () -> Unit = {}) =
        mutate({ store.editWaterEntry(day, entry, ml, effectiveTargets.value) }) { done() }

    internal fun removeWater(day: LocalDate, entry: WaterEntry, done: () -> Unit = {}) =
        mutate({ store.removeWaterEntry(day, entry, effectiveTargets.value) }) { done() }

    fun saveWaterGoal(day: LocalDate, expected: Int?, goal: Int?, done: () -> Unit = {}) =
        mutate({ store.setWaterGoal(day, expected, goal, effectiveTargets.value) }) { done() }

    fun saveSettings(settings: NutritionSettings, done: () -> Unit) =
        mutate({ store.saveNutritionSettings(settings, profile.value.effective(settings)) }) { done() }

    private fun <T> mutate(work: () -> T, done: (T) -> Unit) {
        if (_busy.value) return
        _busy.value = true
        _failed.value = false
        viewModelScope.launch {
            try { done(withContext(Dispatchers.IO) { work() }) } catch (e: CancellationException) { throw e } catch (_: Exception) { _failed.value = true } finally { _busy.value = false }
        }
    }
}
