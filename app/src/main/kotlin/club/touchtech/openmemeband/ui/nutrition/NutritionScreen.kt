package club.touchtech.openmemeband.ui.nutrition

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import club.touchtech.openmemeband.BuildConfig
import club.touchtech.openmemeband.R
import club.touchtech.openmemeband.data.LinkState
import club.touchtech.openmemeband.family.FAMILY_PRODUCT_SOURCE
import club.touchtech.openmemeband.family.FamilyBatchRows
import club.touchtech.openmemeband.family.FamilyManager
import club.touchtech.openmemeband.family.FamilyRecipeRows
import club.touchtech.openmemeband.family.FamilyRole
import club.touchtech.openmemeband.family.FamilyShareProduct
import club.touchtech.openmemeband.family.combineFamilyProducts
import club.touchtech.openmemeband.family.familyContent
import club.touchtech.openmemeband.features.CodeImages
import club.touchtech.openmemeband.health.PortionMeasure
import club.touchtech.openmemeband.health.ProductPreferences
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.CatalogFoodDraft
import club.touchtech.openmemeband.protocol.nutrition.FoodEntry
import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.Meal
import club.touchtech.openmemeband.protocol.nutrition.MealPlan
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import club.touchtech.openmemeband.protocol.nutrition.NutritionDay
import club.touchtech.openmemeband.protocol.nutrition.NutritionGoalMode
import club.touchtech.openmemeband.protocol.nutrition.NutritionMacroStrategy
import club.touchtech.openmemeband.protocol.nutrition.NutritionSettings
import club.touchtech.openmemeband.protocol.nutrition.NutritionTargets
import club.touchtech.openmemeband.protocol.nutrition.PreparedDishEditBasis
import club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate
import club.touchtech.openmemeband.protocol.nutrition.asRecipeEstimate
import club.touchtech.openmemeband.protocol.nutrition.catalogMatchPriority
import club.touchtech.openmemeband.protocol.nutrition.hasPlausibleNutritionMass
import club.touchtech.openmemeband.protocol.nutrition.isFoodLookupBarcode
import club.touchtech.openmemeband.protocol.nutrition.lookupBarcodeKey
import club.touchtech.openmemeband.protocol.nutrition.matchingSavedCatalogProduct
import club.touchtech.openmemeband.protocol.nutrition.nutritionName
import club.touchtech.openmemeband.protocol.nutrition.rankSavedCatalogMatches
import club.touchtech.openmemeband.protocol.nutrition.validGrams
import club.touchtech.openmemeband.ui.alerts.SearchField
import club.touchtech.openmemeband.ui.components.DeleteButton
import club.touchtech.openmemeband.ui.components.ListRow
import club.touchtech.openmemeband.ui.components.NavRow
import club.touchtech.openmemeband.ui.components.OmbDialog
import club.touchtech.openmemeband.ui.components.OmbShapes
import club.touchtech.openmemeband.ui.components.OmbSheet
import club.touchtech.openmemeband.ui.components.PillButton
import club.touchtech.openmemeband.ui.components.PillStyle
import club.touchtech.openmemeband.ui.components.PushedScreen
import club.touchtech.openmemeband.ui.components.RowGroup
import club.touchtech.openmemeband.ui.components.SectionTitle
import club.touchtech.openmemeband.ui.components.Segmented
import club.touchtech.openmemeband.ui.components.TabHeader
import club.touchtech.openmemeband.ui.components.TabScreen
import club.touchtech.openmemeband.ui.health.HealthViewModel
import club.touchtech.openmemeband.ui.lists.FilledField
import club.touchtech.openmemeband.ui.nav.Route
import club.touchtech.openmemeband.ui.nav.SettingsPage
import club.touchtech.openmemeband.ui.nav.Tab
import club.touchtech.openmemeband.ui.nav.nav
import club.touchtech.openmemeband.ui.theme.Omb
import club.touchtech.openmemeband.ui.theme.OmbText as Text
import club.touchtech.openmemeband.ui.today.DailyHeaderBar
import club.touchtech.openmemeband.ui.today.TodayViewModel
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface NutritionPanel {
    data class MealDetail(val meal: Meal, val date: LocalDate) : NutritionPanel
    data class CopyMeal(val meal: Meal, val date: LocalDate) : NutritionPanel
    data class TransferEntry(val entry: FoodEntry) : NutritionPanel
    data object MealSettings : NutritionPanel
    data class Basket(val meal: Meal, val date: LocalDate, val session: MealBasketSession = MealBasketSession()) : NutritionPanel
    data class QuickMacro(val meal: Meal, val date: LocalDate, val operation: java.util.UUID = java.util.UUID.randomUUID()) : NutritionPanel
    data class Templates(val meal: Meal, val date: LocalDate) : NutritionPanel
    data class Pick(val meal: Meal?, val date: LocalDate, val barcode: Boolean = false, val query: MutableState<String> = mutableStateOf("")) : NutritionPanel
    data class Stock(val date: LocalDate) : NutritionPanel
    data class PickBatch(val meal: Meal, val date: LocalDate) : NutritionPanel
    data class Portion(val food: FoodProduct, val meal: Meal, val date: LocalDate, val draft: CatalogFoodDraft? = null) : NutritionPanel
    data class CatalogPortion(val draft: CatalogFoodDraft, val food: FoodProduct, val meal: Meal, val date: LocalDate) : NutritionPanel
    data class Product(val meal: Meal?, val date: LocalDate, val existing: FoodProduct? = null,
        val draft: CatalogFoodDraft? = null) : NutritionPanel
    data class Entry(val entry: FoodEntry) : NutritionPanel
    data class Recipes(val meal: Meal?, val date: LocalDate) : NutritionPanel
    data class Recipe(val existing: RecipeTemplate?, val meal: Meal?, val date: LocalDate) : NutritionPanel
    data class RecipeDetails(val id: Long, val meal: Meal?, val date: LocalDate) : NutritionPanel
    data class Prepare(val template: RecipeTemplate, val meal: Meal?, val date: LocalDate) : NutritionPanel
    data class Batch(val id: Long, val date: LocalDate) : NutritionPanel
    data class EditBatch(val basis: PreparedDishEditBasis) : NutritionPanel
    data class BatchPortion(val id: Long, val meal: Meal, val date: LocalDate) : NutritionPanel
    data class Insights(val date: LocalDate) : NutritionPanel
    data object Shopping : NutritionPanel
}

@Composable
fun NutritionScreen(initialDate: LocalDate? = null, asTab: Boolean = false, vm: NutritionViewModel = viewModel(),
    health: HealthViewModel? = if (BuildConfig.NUTRITION_ONLY) null else viewModel(), todayVm: TodayViewModel? = if (BuildConfig.NUTRITION_ONLY) null else viewModel()) {
    val navigator = nav
    val flow: NutritionFlowViewModel = viewModel()
    LaunchedEffect(initialDate) {
        if (initialDate != null) {
            vm.selectDate(initialDate)
            if (asTab) navigator.consumeNutritionDate()
        }
    }
    val date by vm.date.collectAsStateWithLifecycle()
    val stored by vm.dailyOverview.collectAsStateWithLifecycle()
    val overview = stored?.takeIf { it.diary.date == date }
    val calendarMarks by vm.calendarMarks.collectAsStateWithLifecycle()
    val templates by vm.templates.collectAsStateWithLifecycle()
    val batches by vm.batches.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val family = remember { FamilyManager.get(context) }
    val familyState by family.state.collectAsStateWithLifecycle()
    val familyGuest = familyState.role is FamilyRole.Guest
    val sharedRecipes = if (familyGuest) familyState.snapshot.recipes.size else 0
    val sharedBatches = if (familyGuest) familyState.snapshot.batches.count { it.remaining > 0 } else 0
    val activeBatches = batches.orEmpty().filter { it.remainingUnits > 0 }
    val targets = overview?.targets ?: NutritionTargets()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val nutritionSettings by vm.settings.collectAsStateWithLifecycle()
    val incompleteProfile = profile.input == null || (nutritionSettings.mode == NutritionGoalMode.ESTIMATED && (profile.direction == null || profile.activity == null))
    val water = overview?.waterMl
    val busy by vm.busy.collectAsStateWithLifecycle()
    val failed by vm.failed.collectAsStateWithLifecycle()
    val diary = overview?.diary

    fun begin(panel: NutritionPanel) {
        vm.clearError()
        flow.open(panel)
        navigator.push(Route.NutritionFlow)
    }

    val content: LazyListScope.() -> Unit = {
        item(key = "header") {
            Column {
                if (asTab) {
                    if (BuildConfig.NUTRITION_ONLY) {
                        TabHeader(stringResource(R.string.nutrition_title))
                    } else {
                        val battery by requireNotNull(todayVm).battery.collectAsStateWithLifecycle()
                        val link by requireNotNull(todayVm).link.collectAsStateWithLifecycle()
                        val sync by requireNotNull(health).sync.collectAsStateWithLifecycle()
                        DailyHeaderBar(date, sync, battery, link is LinkState.Connected,
                            { navigator.push(Route.Settings) }) { navigator.select(Tab.DEVICES) }
                    }
                    Box(Modifier.height(14.dp))
                }
                NutritionCalendar(
                    date, calendarMarks,
                    onSelect = vm::selectDate, onPrevious = { vm.shift(-7) }, onNext = { vm.shift(7) }, onToday = vm::today,
                )
            }
        }
        item(key = "energy") {
            NutritionTodayCard(
                diary?.total, targets,
                onTargets = {
                    navigator.push(if (incompleteProfile) Route.ProfileQuestionnaire else Route.SettingsSub(SettingsPage.PROFILE_NUTRITION))
                },
                onInsights = { begin(NutritionPanel.Insights(date)) },
            )
        }
        if (incompleteProfile) item(key = "profile_questionnaire") {
            PillButton(stringResource(R.string.profile_wizard_start), { navigator.push(Route.ProfileQuestionnaire) },
                Modifier.fillMaxWidth(), icon = R.drawable.ic_accessibility, large = true)
        }
        item(key = "kitchen_shortcuts") {
            NutritionKitchenShortcuts(
                recipes = templates?.let { it.size + sharedRecipes }, batches = batches?.let { activeBatches.size + sharedBatches },
                onRecipes = { begin(NutritionPanel.Recipes(null, date)) },
                onBatches = { begin(NutritionPanel.Stock(date)) },
                onShopping = { begin(NutritionPanel.Shopping) },
            )
        }
        if (failed) item { ErrorLine(true) }
        item(key = "diary_header") {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compact = maxWidth < 330.dp || LocalDensity.current.fontScale > 1.2f
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val openProducts = { begin(NutritionPanel.Pick(null, date)) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SectionTitle(stringResource(R.string.nutrition_diary_tab)) }
                        if (!compact) PillButton(stringResource(R.string.nutrition_library), openProducts,
                            style = PillStyle.TONAL, icon = R.drawable.ic_search)
                        NutritionImportAction { navigator.push(Route.NutritionImport) }
                        IconButton(onClick = { begin(NutritionPanel.MealSettings) }) {
                            Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.nutrition_meal_plan_title), tint = Omb.colors.primary)
                        }
                    }
                    if (compact) PillButton(stringResource(R.string.nutrition_library), openProducts,
                        Modifier.fillMaxWidth(), style = PillStyle.TONAL, icon = R.drawable.ic_search)
                }
            }
        }
        item(key = "meals") {
            val plan = overview?.plan ?: MealPlan.DEFAULT
            NutritionJournal(diary, plan, targets.kcal.takeIf { overview?.hasPlan == true },
                onOpen = { begin(NutritionPanel.MealDetail(it, date)) },
                onAdd = {
                    begin(NutritionPanel.MealDetail(it, date))
                    flow.push(NutritionPanel.Pick(it, date))
                })
        }
        item(key = "water") {
            key(date) {
                NutritionWaterTile(water, targets.waterMl, busy, failed, vm::clearError,
                    onChange = { amount, done -> vm.adjustWater(date, amount, done) },
                    onCorrect = { expected, total, done -> vm.correctWater(date, expected, total, done) },
                    onGoal = if (date == LocalDate.now()) {
                        { navigator.push(if (incompleteProfile) Route.ProfileQuestionnaire else Route.SettingsSub(SettingsPage.PROFILE_NUTRITION)) }
                    } else null)
            }
        }
        if (!diary?.entries.isNullOrEmpty()) item(key = "nutrition_extra_coverage") { ExtraNutrientCoverageCard(diary?.entries.orEmpty()) }
        item(key = "diary_complete") { NutritionDayCompletionControl(date) }
    }
    if (asTab) TabScreen(content = content)
    else PushedScreen(stringResource(R.string.nutrition_title), onBack = { navigator.back() }, content = content)
}

/** Real pushed navigation for the unified food picker and detailed food work. */
@Composable
fun NutritionFlowScreen(vm: NutritionViewModel = viewModel()) {
    val navigator = nav
    val flow: NutritionFlowViewModel = viewModel()
    val storedProducts by vm.products.collectAsStateWithLifecycle()
    val localProducts = storedProducts?.filter { it.recipe == null }
    val recentIds by vm.recentProductIds.collectAsStateWithLifecycle()
    val preferences by vm.productPreferences.collectAsStateWithLifecycle()
    val lastPortions by vm.lastPortions.collectAsStateWithLifecycle()
    val templates by vm.templates.collectAsStateWithLifecycle()
    val batches by vm.batches.collectAsStateWithLifecycle()
    val familyTargets by vm.effectiveTargets.collectAsStateWithLifecycle()
    val currentPlan by vm.mealPlan.collectAsStateWithLifecycle()
    val planDay by vm.dailyOverview.collectAsStateWithLifecycle()
    val selectedDate by vm.date.collectAsStateWithLifecycle()
    val activePlan = planDay?.takeIf { it.diary.date == selectedDate }?.plan
        ?: if (selectedDate == LocalDate.now()) currentPlan else MealPlan.DEFAULT
    val context = LocalContext.current
    val family = remember { FamilyManager.get(context) }
    val familyState by family.state.collectAsStateWithLifecycle()
    val familyGuest = familyState.role is FamilyRole.Guest
    val products = combineFamilyProducts(localProducts, familyState.snapshot.products)
    val activeBatches = batches.orEmpty().filter { it.remainingUnits > 0 }
    val busy by vm.busy.collectAsStateWithLifecycle()
    val failed by vm.failed.collectAsStateWithLifecycle()
    fun close() {
        if (navigator.top == Route.NutritionFlow) navigator.back()
        else flow.clear()
    }
    fun back() {
        if (!busy) {
            vm.clearError()
            if (!flow.back()) close()
        }
    }
    fun backAfterSave() { if (!flow.back()) close() }
    fun afterMeal(meal: Meal, date: LocalDate) { if (!flow.finishMeal(meal, date)) flow.open(NutritionPanel.MealDetail(meal, date)) }
    fun mealChoices(existing: Meal): List<Meal> = activePlan.visible(listOf(existing))
    fun push(panel: NutritionPanel) { vm.clearError(); flow.push(panel) }
    fun replace(panel: NutritionPanel) { vm.clearError(); flow.replace(panel) }

    // The full page itself intercepts back; abandoning the route never retains an old meal.
    DisposableEffect(Unit) { onDispose { if (navigator.top != Route.NutritionFlow) flow.clear() } }

    when (val current = flow.current) {
        null -> Unit
        is NutritionPanel.Insights -> NutritionInsightsScreen(current.date, ::back) { day ->
            vm.selectDate(day)
            back()
        }
        NutritionPanel.Shopping -> ManualShoppingScreen(::back)
        NutritionPanel.MealSettings -> MealPlanEditor(currentPlan, familyTargets.kcal, busy, failed, ::back) { plan ->
            vm.saveMealPlan(plan) { backAfterSave() }
        }
        is NutritionPanel.MealDetail -> {
            val state = remember(current.date) { vm.mealDay(current.date) }
            val data by state.collectAsStateWithLifecycle(initialValue = null)
            MealDetailPage(current.meal, current.date, data, ::back,
                onAdd = { push(NutritionPanel.Pick(current.meal, current.date)) },
                onEntry = { push(NutritionPanel.Entry(it)) },
                onCopy = { push(NutritionPanel.CopyMeal(current.meal, current.date)) })
        }
        is NutritionPanel.CopyMeal -> MealCopyPage(current.date, current.meal, vm, busy, failed, ::back) { day, meal ->
            vm.selectDate(day)
            afterMeal(meal, day)
        }
        is NutritionPanel.TransferEntry -> TransferDiaryPage(current.entry, vm, busy, failed, ::back) { day, meal ->
            vm.selectDate(day)
            afterMeal(meal, day)
        }
        is NutritionPanel.Basket -> MealBasketPage(current.session, current.date, current.meal, products, storedProducts, activeBatches,
            recentIds, lastPortions, preferences, busy, failed, ::back, vm::clearError) { operation, entries ->
            vm.addBasket(operation, entries, current.date, current.meal) { afterMeal(current.meal, current.date) }
        }
        is NutritionPanel.QuickMacro -> QuickMacroPage(current.meal, busy, failed, ::back) { line ->
            vm.addBasket(current.operation, listOf(line), current.date, current.meal) { afterMeal(current.meal, current.date) }
        }
        is NutritionPanel.Templates -> {
            val saved by vm.mealTemplates.collectAsStateWithLifecycle()
            val dayFlow = remember(current.date) { vm.mealDay(current.date) }
            val dayData by dayFlow.collectAsStateWithLifecycle(initialValue = null)
            MealTemplatesPage(saved, dayData?.diary?.meal(current.meal).orEmpty().isNotEmpty(), current.meal, busy, failed, ::back,
                add = { push(NutritionPanel.Basket(current.meal, current.date, MealBasketSession(it.basket(), fromTemplate = true))) },
                save = { name, done -> vm.saveMealTemplate(name, current.date, current.meal, done) },
                rename = vm::renameMealTemplate, remove = vm::removeMealTemplate)
        }
        is NutritionPanel.Pick -> NutritionPage(
            current.meal?.let { mealLabel(it) } ?: stringResource(R.string.nutrition_library), ::back,
            subtitle = current.meal?.let { club.touchtech.openmemeband.ui.today.dayName(current.date) },
            actions = {
                IconButton(onClick = { push(NutritionPanel.Product(current.meal, current.date)) }) {
                    Icon(painterResource(R.drawable.ic_add), stringResource(R.string.nutrition_new_food), tint = Omb.colors.primary)
                }
            },
        ) {
            val meal = current.meal
            ProductList(products, onChoose = {
                if (meal == null) push(NutritionPanel.Product(null, current.date, it))
                else push(NutritionPanel.Portion(it, meal, current.date))
            }, onOnlineChoose = { draft ->
                val existing = draft.barcode?.let { code -> products.orEmpty().firstOrNull { sameBarcode(it.barcode, code) } }
                val complete = draft.completeFood()
                when {
                    existing != null && meal != null -> push(NutritionPanel.Portion(existing, meal, current.date, draft))
                    meal != null && complete != null -> push(NutritionPanel.CatalogPortion(draft, complete, meal, current.date))
                    else -> push(NutritionPanel.Product(meal, current.date, existing = existing, draft = draft.takeIf { existing == null }))
                }
            }, barcodeMode = current.barcode, savedQuery = current.query,
                recentIds = if (meal != null) recentIds else null,
                extraActions = if (meal == null) null else {
                    {
                        club.touchtech.openmemeband.ui.components.EqualHeightCards(listOf(
                            R.string.nutrition_multi_short to { push(NutritionPanel.Basket(meal, current.date)) },
                            R.string.nutrition_quick_short to { push(NutritionPanel.QuickMacro(meal, current.date)) },
                            R.string.nutrition_templates_short to { push(NutritionPanel.Templates(meal, current.date)) },
                        ), maxColumns = 3, minWidth = 94.dp, gap = 6.dp) { (label, action), modifier ->
                            PillButton(stringResource(label), action, modifier, style = PillStyle.TONAL,
                                container = Omb.colors.surfaceContainer)
                        }
                    }
                },
                favoriteIds = preferences.filterValues { it.favorite }.keys,
                onBatches = meal?.let { selected -> { push(NutritionPanel.PickBatch(selected, current.date)) } },
                onRecipes = meal?.let { selected -> { push(NutritionPanel.Recipes(selected, current.date)) } },
                onKnownCatalogChoose = meal?.let { selected ->
                    { product, draft ->
                        push(NutritionPanel.Portion(product, selected, current.date, draft))
                    }
                })
        }
        is NutritionPanel.Stock -> NutritionPage(stringResource(R.string.nutrition_batches), ::back) {
            RowGroup {
                row {
                    NavRow(stringResource(R.string.nutrition_prepare_from_recipe), icon = R.drawable.ic_add) {
                        push(NutritionPanel.Recipes(null, current.date))
                    }
                }
            }
            if (activeBatches.isNotEmpty() || !familyGuest || batches == null) {
                SectionTitle(stringResource(R.string.nutrition_batch_current_stock))
                BatchCollection(activeBatches, loaded = batches != null) { push(NutritionPanel.Batch(it.id, current.date)) }
            }
            FamilyBatchRows(current.date, null, familyTargets, availableMeals = activePlan.enabled, onLogged = { afterMeal(it, current.date) })
            FinishedBatchHistory(batches.orEmpty()) { push(NutritionPanel.Batch(it.id, current.date)) }
        }
        is NutritionPanel.PickBatch -> NutritionPage(stringResource(R.string.nutrition_batches), ::back, mealLabel(current.meal)) {
            if (activeBatches.isNotEmpty() || !familyGuest || batches == null) {
                BatchCollection(activeBatches, loaded = batches != null) {
                    push(NutritionPanel.BatchPortion(it.id, current.meal, current.date))
                }
            }
            FamilyBatchRows(current.date, current.meal, familyTargets, availableMeals = mealChoices(current.meal), onLogged = { afterMeal(it, current.date) })
            PillButton(stringResource(R.string.nutrition_prepare_from_recipe), { push(NutritionPanel.Recipes(current.meal, current.date)) },
                Modifier.fillMaxWidth(), icon = R.drawable.ic_add, large = true)
        }
        is NutritionPanel.Portion -> {
            val pref = preferences[current.food.id] ?: ProductPreferences()
            val id = current.food.id.takeIf { it > 0 }
            PortionSheet(current.food.name, current.food.facts, lastPortions[current.food.id] ?: 100.0, current.meal, busy, failed, ::back,
                onSave = { grams, meal -> vm.log(current.food, current.date, meal, grams) { afterMeal(meal, current.date) } },
                onSaveAnother = { grams, meal ->
                    vm.log(current.food, current.date, meal, grams) {
                        afterMeal(meal, current.date); push(NutritionPanel.Pick(meal, current.date))
                    }
                }, productBrand = current.food.brand, availableMeals = mealChoices(current.meal),
                preferences = pref, catalogDraft = current.draft, allowUnits = true, onPreferences = id?.let { foodId -> { value -> vm.saveProductPreferences(foodId, value) } },
                onEditDetails = { replace(NutritionPanel.Product(current.meal, current.date, existing = current.food, draft = current.draft)) })
        }
        is NutritionPanel.CatalogPortion -> {
            var stagedPreferences by remember(current) { mutableStateOf(ProductPreferences()) }
            PortionSheet(
                current.food.name, current.food.facts, 100.0, current.meal, busy, failed, ::back,
                onSave = { grams, meal -> vm.saveAndLog(current.food, current.date, meal, grams, stagedPreferences) { afterMeal(meal, current.date) } },
                onSaveAnother = { grams, meal ->
                    vm.saveAndLog(current.food, current.date, meal, grams, stagedPreferences) {
                        afterMeal(meal, current.date); push(NutritionPanel.Pick(meal, current.date))
                    }
                }, productBrand = current.food.brand, availableMeals = mealChoices(current.meal),
                catalogDraft = current.draft, allowUnits = true, preferences = stagedPreferences,
                onPreferences = { stagedPreferences = it },
                onEditDetails = { replace(NutritionPanel.Product(current.meal, current.date, draft = current.draft)) },
            )
        }
        is NutritionPanel.Product -> ProductEditor(current.existing, current.draft, busy, failed, ::back,
            preferences = preferences[current.existing?.id] ?: ProductPreferences(), knownProducts = storedProducts) { food, measures ->
            vm.saveFood(if (food.catalogSource == FAMILY_PRODUCT_SOURCE) food.familyContent() else food, measures) { saved ->
                if (current.meal == null) backAfterSave()
                else replace(NutritionPanel.Portion(saved, current.meal, current.date,
                    current.draft?.takeIf { it.barcode != null && sameBarcode(it.barcode, saved.barcode) }))
            }
        }
        is NutritionPanel.Recipes -> NutritionPage(stringResource(R.string.nutrition_recipes), ::back) {
            RowGroup {
                row {
                    NavRow(stringResource(R.string.nutrition_new_recipe), icon = R.drawable.ic_add) {
                        push(NutritionPanel.Recipe(null, current.meal, current.date))
                    }
                }
            }
            if (!familyGuest || templates == null || templates.orEmpty().isNotEmpty()) {
                RecipeCollection(templates, activeBatches, onOpen = { push(NutritionPanel.RecipeDetails(it.id, current.meal, current.date)) })
            }
            FamilyRecipeRows { recipe -> vm.copyFamilyRecipe(recipe) { saved -> push(NutritionPanel.RecipeDetails(saved.id, current.meal, current.date)) } }
        }
        is NutritionPanel.RecipeDetails -> {
            val template = templates?.firstOrNull { it.id == current.id }
            if (template != null) RecipeDetailsPage(template, batches.orEmpty(), ::back,
                onEdit = { push(NutritionPanel.Recipe(template, current.meal, current.date)) },
                onPrepare = { push(NutritionPanel.Prepare(template, current.meal, current.date)) },
                onBatch = { batch ->
                    if (current.meal != null && batch.remainingUnits > 0) push(NutritionPanel.BatchPortion(batch.id, current.meal, current.date))
                    else push(NutritionPanel.Batch(batch.id, current.date))
                }, busy = busy, failed = failed, onDelete = { closed -> vm.deleteRecipe(template.id) { closed(); backAfterSave() } })
            else NutritionPage(stringResource(R.string.nutrition_recipe), ::back) { Text(stringResource(R.string.nutrition_loading)) }
        }
        is NutritionPanel.Recipe -> RecipeTemplateEditor(current.existing, products, busy, failed, dismiss = ::back,
            save = { template ->
                vm.saveRecipe(template) { saved ->
                    if (current.existing == null) {
                        replace(NutritionPanel.RecipeDetails(saved.id, current.meal, current.date))
                    } else backAfterSave()
                }
            })
        is NutritionPanel.Prepare -> PreparationEditor(current.template, products, busy, failed, dismiss = ::back,
            clearError = vm::clearError, saveProduct = vm::saveFood, preferences = preferences,
            onFamilySubmitted = {
                if (current.meal == null) flow.open(NutritionPanel.Stock(current.date))
                else flow.continueMeal(NutritionPanel.PickBatch(current.meal, current.date))
            },
            save = { draft ->
                vm.prepare(draft) { batch ->
                    if (current.meal == null) {
                        flow.open(NutritionPanel.Stock(current.date))
                        flow.push(NutritionPanel.Batch(batch.id, current.date))
                    } else {
                        flow.continueMeal(NutritionPanel.Batch(batch.id, current.date))
                        flow.push(NutritionPanel.BatchPortion(batch.id, current.meal, current.date))
                    }
                }
            })
        is NutritionPanel.Batch -> {
            val batch = batches?.firstOrNull { it.id == current.id }
            if (batch != null) {
                val compositionFlow = remember(batch.id) { vm.batchComposition(batch.id) }
                val composition by compositionFlow.collectAsStateWithLifecycle(initialValue = null)
                val recipe = templates?.firstOrNull { it.id == batch.recipeId }
                BatchDetails(batch, composition?.first, composition?.second, composition?.third, recipe, busy, failed, ::back,
                    onEdit = composition?.let { (ingredients, plan, _) ->
                        runCatching { PreparedDishEditBasis(batch, ingredients, plan) }.getOrNull()?.let { basis ->
                            { push(NutritionPanel.EditBatch(basis)) }
                        }
                    },
                    onRecipe = recipe?.let { template ->
                        { push(NutritionPanel.RecipeDetails(template.id, null, current.date)) }
                    },
                    onLog = { meal -> push(NutritionPanel.BatchPortion(batch.id, meal.takeIf { it in activePlan.weights } ?: activePlan.enabled.first(), current.date)) },
                    consume = { grams, done -> vm.consumeBatch(batch.id, grams, done) },
                    finish = { done -> vm.finishBatch(batch.id, done) },
                    onDelete = { closed -> vm.deleteBatch(batch.id) { closed(); backAfterSave() } })
            } else NutritionPage(stringResource(R.string.nutrition_batches), ::back) { Text(stringResource(R.string.nutrition_loading)) }
        }
        is NutritionPanel.EditBatch -> PreparationEditor(current.basis.editorTemplate(), products, busy, failed,
            dismiss = ::back, clearError = vm::clearError, saveProduct = vm::saveFood, preferences = preferences,
            onFamilySubmitted = {}, save = { draft -> vm.editBatch(current.basis, draft) { backAfterSave() } }, editBasis = current.basis,
            liveBatch = batches?.firstOrNull { it.id == current.basis.batch.id })
        is NutritionPanel.BatchPortion -> {
            val batch = batches?.firstOrNull { it.id == current.id }
            if (batch != null && batch.remainingUnits > 0) PortionSheet(batch.name, batch.facts, minOf(100.0, batch.remainingGrams), current.meal, busy, failed,
                ::back, onSave = { grams, meal -> vm.logBatch(batch.id, current.date, meal, grams) { afterMeal(meal, current.date) } },
                maxUnits = batch.remainingUnits, availableMeals = mealChoices(current.meal))
            else NutritionPage(stringResource(R.string.nutrition_batches), ::back) { Text(stringResource(R.string.nutrition_batch_finished)) }
        }
        is NutritionPanel.Entry -> {
            val batchId = current.entry.batchId
            if (batchId != null && batches == null) {
                NutritionPage(stringResource(R.string.nutrition_portion_title), ::back) { Text(stringResource(R.string.nutrition_loading)) }
            } else {
                val batch = batchId?.let { id -> batches?.firstOrNull { it.id == id } }
                val limit = batch?.let { it.remainingUnits + BatchMass.units(current.entry.grams) }
                PortionSheet(current.entry.name, current.entry.facts, current.entry.grams, current.entry.meal,
                    busy, failed, ::back, onSave = { grams, meal -> vm.edit(current.entry, grams, meal) { afterMeal(meal, current.entry.day) } },
                    onRemove = { vm.remove(current.entry) { afterMeal(current.entry.meal, current.entry.day) } }, maxUnits = limit,
                    availableMeals = mealChoices(current.entry.meal), returnsToBatch = batch != null,
                    preferences = products.orEmpty().firstOrNull {
                        it.id == current.entry.productId && it.name == current.entry.name && it.brand == current.entry.brand &&
                            it.facts == current.entry.facts && batchId == null && current.entry.catalogSource != "family_local"
                    }?.let { preferences[it.id] } ?: ProductPreferences(),
                    allowUnits = batchId == null && current.entry.catalogSource != "family_local",
                    productBrand = current.entry.brand, familySnapshot = current.entry.catalogSource == "family_local",
                    archivedBatch = batchId != null && batch == null,
                    onTransfer = { push(NutritionPanel.TransferEntry(current.entry)) })
            }
        }
    }
}

internal fun CatalogFoodDraft.completeFood(): FoodProduct? {
    val estimate = asRecipeEstimate() ?: return null
    return runCatching {
        FoodProduct(0L, name, estimate.facts, barcode,
            brand = brand, catalogSource = source.name, catalogSourceId = sourceId?.take(160))
    }.getOrNull()
}

internal fun sameBarcode(left: String?, right: String?): Boolean =
    left != null && right != null && lookupBarcodeKey(left) == lookupBarcodeKey(right)

@Composable
internal fun ProductList(products: List<FoodProduct>?, onChoose: (FoodProduct) -> Unit,
    onOnlineChoose: ((CatalogFoodDraft) -> Unit)? = null, initialQuery: String = "", barcodeMode: Boolean = false,
    savedQuery: MutableState<String>? = null,
    recentIds: List<Long>? = null, favoriteIds: Set<Long>? = null,
    onBatches: (() -> Unit)? = null, onRecipes: (() -> Unit)? = null,
    onKnownCatalogChoose: ((FoodProduct, CatalogFoodDraft) -> Unit)? = null,
    extraActions: (@Composable () -> Unit)? = null) {
    val localQuery = remember(initialQuery) { mutableStateOf(initialQuery) }
    var query by (savedQuery ?: localQuery)
    var looking by remember { mutableStateOf(false) }
    var online by remember { mutableStateOf<Pair<String, FoodLookupResult>?>(null) }
    var requestId by remember { mutableIntStateOf(0) }
    var lookupJob by remember { mutableStateOf<Job?>(null) }
    var retrySeconds by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var imageError by remember { mutableStateOf(false) }
    var readingImage by remember { mutableStateOf(false) }
    var scannerOpen by rememberSaveable(barcodeMode) { mutableStateOf(barcodeMode && query.isBlank()) }
    var recentOnly by rememberSaveable { mutableStateOf(recentIds != null && query.isBlank()) }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var stickOnRecent by rememberSaveable { mutableStateOf(false) }
    var submittedTerm by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = scannerOpen) { scannerOpen = false }

    fun changeQuery(value: String) {
        scannerOpen = false
        if (query == value) return
        query = value
        recentOnly = recentScopeAfterQuery(recentIds != null, recentOnly, stickOnRecent, value)
        if (!stickOnRecent) favoritesOnly = false
        submittedTerm = null
        requestId++
        lookupJob?.cancel()
        looking = false
        retrySeconds = 0
        online = null
    }

    fun submit(value: String = query) {
        val term = value.trim()
        if (!canSubmitFoodLookup(term, onOnlineChoose != null, looking, submittedTerm, retrySeconds)) return
        if (recentOnly || favoritesOnly) {
            recentOnly = false
            favoritesOnly = false
            stickOnRecent = false
        }
        submittedTerm = term
        focusManager.clearFocus()
        keyboard?.hide()
        scannerOpen = false
        lookupJob?.cancel()
        val id = ++requestId
        retrySeconds = 0
        // Saved products already match this exact barcode: no duplicate network request.
        if (products.orEmpty().any { sameBarcode(it.barcode, term) }) {
            looking = false
            online = null
            return
        }
        looking = true
        online = online?.takeIf { it.first == term }
        lookupJob = scope.launch {
            try {
                val answer = OpenFoodFactsLookup.search(term) { partial ->
                    if (requestId == id && query.trim() == term) online = term to partial
                }
                if (requestId == id && query.trim() == term) {
                    online = term to answer
                    retrySeconds = foodRetrySeconds(answer.retryWait())
                }
            } finally {
                if (requestId == id) looking = false
            }
        }
    }

    // Cooldown is an affordance, not an automatic retry. Every repeated network search is
    // explicitly requested, so two phones on the same connection cannot create a retry loop.
    LaunchedEffect(online, submittedTerm, looking) {
        val answer = online?.takeIf { it.first == submittedTerm }?.second
        if (looking || answer == null) {
            retrySeconds = 0
            return@LaunchedEffect
        }
        val wait = answer.retryWait()
        val deadline = android.os.SystemClock.elapsedRealtime() + (wait ?: 0L)
        while (true) {
            retrySeconds = foodRetrySeconds(deadline - android.os.SystemClock.elapsedRealtime())
            if (retrySeconds == 0) break
            delay(1_000L)
        }
    }

    fun acceptBarcode(value: String) {
        // Stop the live session first; a queued camera callback cannot submit twice.
        scannerOpen = false
        val alreadyRequested = sameBarcode(query, value) && looking
        if (!alreadyRequested) {
            changeQuery(value)
            submit(value)
        }
    }

    fun decodePhoto(uri: android.net.Uri) {
        scannerOpen = false
        val photoRequest = ++requestId
        lookupJob?.cancel()
        looking = false
        retrySeconds = 0
        readingImage = true
        imageError = false
        scope.launch {
            try {
                val code = withContext(Dispatchers.IO) { CodeImages.read(context, uri) }
                val value = code?.takeIf { CodeImages.isBarcode(it.format) }?.let {
                    if (it.format == "UPC_E") expandUpce(it.text) else it.text
                }
                // Typing or starting another search while decoding invalidates this photo.
                if (requestId == photoRequest) {
                    if (value != null && value.length in 1..32 && value.all { it in '0'..'9' }) acceptBarcode(value)
                    else imageError = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (requestId == photoRequest) imageError = true
            } finally { readingImage = false }
        }
    }
    val barcodePhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) decodePhoto(uri)
    }
    fun choosePhoto() {
        if (readingImage) return
        scannerOpen = false
        barcodePhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    fun openScanner() {
        if (readingImage || scannerOpen) return
        lookupJob?.cancel()
        requestId++
        looking = false
        retrySeconds = 0
        focusManager.clearFocus()
        keyboard?.hide()
        imageError = false
        scannerOpen = true
    }
    if (scannerOpen) {
        LiveBarcodeScanner(
            onResult = { value -> if (scannerOpen) acceptBarcode(value) },
            onDismiss = { scannerOpen = false },
            onPhoto = ::choosePhoto,
        )
    }
    // Tapping an ingredient opens a search already seeded with its abstract name.
    // Free typing never sends requests on each keystroke.
    LaunchedEffect(initialQuery) { if (initialQuery.isNotBlank()) submit(initialQuery) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        SearchField(
            value = query,
            onChange = { value -> changeQuery(if (barcodeMode) value.filter(Char::isDigit).take(32) else value.take(120)) },
            placeholder = stringResource(if (barcodeMode) R.string.nutrition_barcode else R.string.nutrition_search_short),
            onSearch = { submit() }, modifier = Modifier.weight(1f),
            keyboardType = if (barcodeMode) KeyboardType.Number else KeyboardType.Text,
            clearLabel = stringResource(R.string.nutrition_clear_search),
            submitLabel = null,
            submitEnabled = canSubmitFoodLookup(query.trim(), onOnlineChoose != null, looking, submittedTerm, retrySeconds),
            inputTransformation = foodTextInput(if (barcodeMode) 32 else 120, digitsOnly = barcodeMode),
        )
        if (barcodeMode) {
            IconButton(onClick = ::choosePhoto, enabled = !readingImage && !scannerOpen) {
                Icon(painterResource(R.drawable.ic_image), stringResource(R.string.nutrition_barcode_image), tint = Omb.colors.primary)
            }
        } else if (onBatches == null || onRecipes == null || query.isNotBlank()) {
            IconButton(onClick = ::openScanner, enabled = !readingImage && !scannerOpen) {
                Icon(painterResource(R.drawable.ic_barcode), stringResource(R.string.nutrition_scan_camera), tint = Omb.colors.primary)
            }
        }
    }
    if (!scannerOpen && query.isNotBlank() && onOnlineChoose != null &&
        canSubmitFoodLookup(query.trim(), true, looking, submittedTerm, retrySeconds) && submittedTerm != query.trim()) {
        PillButton(stringResource(R.string.nutrition_search_more), { submit() }, Modifier.fillMaxWidth(),
            style = PillStyle.TONAL, icon = R.drawable.ic_search, container = Omb.colors.surfaceContainer)
    }
    if (!scannerOpen && !barcodeMode && query.isBlank() && onBatches != null && onRecipes != null) {
        AddFoodMethods(::openScanner, onBatches, onRecipes)
    }
    if (!scannerOpen && query.isBlank()) extraActions?.invoke()
    if (barcodeMode && !scannerOpen) {
        PillButton(stringResource(R.string.nutrition_scan_camera), ::openScanner, Modifier.fillMaxWidth(),
            icon = R.drawable.ic_barcode, style = PillStyle.TONAL, enabled = !readingImage)
        Text(stringResource(R.string.nutrition_barcode_help), style = Omb.text.meta, color = Omb.colors.textSecondary)
    }
    if (imageError) Text(stringResource(R.string.nutrition_barcode_image_error), color = Omb.colors.error, style = Omb.text.rowSub)
    if (scannerOpen) return
    if (recentIds != null || favoriteIds != null) {
        val scopes = buildList {
            if (recentIds != null) add(0 to stringResource(R.string.nutrition_recent_short))
            if (favoriteIds != null) add(1 to stringResource(R.string.nutrition_favorites))
            add(2 to stringResource(R.string.nutrition_all_products))
        }
        Segmented(scopes, if (recentOnly) 0 else if (favoritesOnly) 1 else 2, {
            recentOnly = it == 0
            favoritesOnly = it == 1
            stickOnRecent = it != 2
            if (it != 2) {
                requestId++
                lookupJob?.cancel()
                looking = false
                retrySeconds = 0
                submittedTerm = null
            }
        }, Modifier.fillMaxWidth(), equalWidth = true)
    }
    // Free typing filters saved products and cached/reference results immediately.
    // OFF's search API forbids search-as-you-type, including a delayed retry per typed prefix.
    val term = query.trim()
    // Cached matching is CPU work, not a network request. Keep typing responsive even
    // with a full provider-result cache; stale results from cancelled terms cannot appear.
    var localCatalogPending by remember(term, recentOnly, favoritesOnly) { mutableStateOf(term.isNotBlank() && !recentOnly && !favoritesOnly && submittedTerm != term) }
    LaunchedEffect(term, recentOnly, favoritesOnly, submittedTerm) {
        if (term.isBlank() || recentOnly || favoritesOnly || submittedTerm == term) {
            localCatalogPending = false
            return@LaunchedEffect
        }
        val id = requestId
        delay(180)
        val cached = OpenFoodFactsLookup.cachedSearch(term)
        localCatalogPending = false
        if (requestId == id && query.trim() == term && submittedTerm != term && !looking)
            online = cached?.let { term to it }
    }
    val localProducts = products.orEmpty()
    val visible = remember(localProducts, recentOnly, favoritesOnly, recentIds, favoriteIds) {
        when {
            recentOnly && recentIds != null -> recentIds.mapNotNull { id -> localProducts.firstOrNull { it.id == id } }
            favoritesOnly && favoriteIds != null -> localProducts.filter { it.id in favoriteIds }
            else -> localProducts
        }
    }
    val localSearch = remember(visible, term) { mutableStateOf<List<FoodProduct>?>(visible.takeIf { term.isBlank() }) }
    LaunchedEffect(visible, term) {
        if (term.isNotBlank()) localSearch.value = withContext(Dispatchers.Default) { rankSavedCatalogMatches(visible, term) }
    }
    val matches = localSearch.value.orEmpty()
    fun savedKey(product: FoodProduct) = if (product.id > 0) "local:${product.id}" else "family:${product.catalogSourceId}"
    val result = online?.takeIf { !recentOnly && !favoritesOnly && it.first == term }?.second
    // The discoverable search button and keyboard action use the same explicit submit.
    // The local snapshot and cached matches never contact the network while typing.
    if ((products == null || localSearch.value == null || localCatalogPending) && !looking && result == null)
        Text(stringResource(R.string.nutrition_loading), style = Omb.text.rowSub)
    val rows = remember(result, matches, localProducts) {
        val savedRows = matches.take(50)
        val shownSaved = savedRows.mapTo(mutableSetOf(), ::savedKey)
        val remote = (result as? FoodLookupResult.Matches)?.foods.orEmpty().map { draft ->
            draft to matchingSavedCatalogProduct(localProducts, draft)
        }
        // Keep a saved identity once, but retain the matching provider label for relevance.
        val remoteBySaved = remote.filter { it.second != null }.groupBy { savedKey(requireNotNull(it.second)) }
        val local: List<Pair<CatalogFoodDraft?, FoodProduct?>> = savedRows.map {
            remoteBySaved[savedKey(it)]?.firstOrNull()?.first to it
        }
        local + remote.filter { (_, saved) -> saved == null || shownSaved.add(savedKey(saved)) }
    }
    // A single ranked native list, irrespective of how a product was found. An edited saved
    // identity matched remotely retains that match's rank even if its display label changed.
    val ranked = remember(term, rows, recentOnly, favoritesOnly) {
        if (term.isBlank() || recentOnly || favoritesOnly) rows else rows.sortedByDescending { (draft, saved) ->
            maxOf(saved?.let { catalogMatchPriority(term, it.name, it.brand, it.barcode) } ?: 0,
                draft?.let { catalogMatchPriority(term, it.name, it.brand, it.barcode) } ?: 0)
        }
    }
    if (ranked.isNotEmpty()) RowGroup {
        for ((draft, saved) in ranked) row {
            if (saved != null) {
                SavedFoodResult(saved, { product ->
                    if (draft != null && sameBarcode(product.barcode, draft.barcode) && onKnownCatalogChoose != null) {
                        onKnownCatalogChoose(product, draft)
                    } else onChoose(product)
                }, addingToMeal = recentIds != null)
            } else if (draft != null && onOnlineChoose != null) {
                val detail = if (draft.possibleVolume) stringResource(R.string.nutrition_online_volume)
                else foodResultFacts(draft.kcal, draft.protein, draft.fat, draft.carbs)
                FoodResultRow(draft.name, draft.brand, draft.barcode, detail,
                    catalogFoodQualityDetail(draft), recentIds != null) { onOnlineChoose(draft) }
            }
        }
    }
    if (looking) Text(
        stringResource(R.string.nutrition_online_loading),
        style = Omb.text.rowSub, color = Omb.colors.textSecondary,
    )
    if (recentOnly && matches.isEmpty() && localSearch.value != null) {
        Text(stringResource(if (term.isBlank()) R.string.nutrition_recent_empty else R.string.nutrition_recent_no_match),
            style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    }
    if (matches.size > 50) Text(stringResource(R.string.nutrition_refine_search), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    if (favoritesOnly && matches.isEmpty() && localSearch.value != null) Text(stringResource(R.string.nutrition_favorites_empty), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
    if (!recentOnly && !favoritesOnly && matches.isEmpty() && result == null && !looking && !localCatalogPending && localSearch.value != null) Text(
        stringResource(when {
            term.isNotBlank() && term.all { it in '0'..'9' } && !isFoodLookupBarcode(term) -> R.string.nutrition_barcode_continue
            term.isNotBlank() && term.length < 3 -> R.string.nutrition_search_short_query
            else -> R.string.nutrition_search_hint
        }),
        style = Omb.text.rowSub, color = Omb.colors.textSecondary,
    )
    if (onOnlineChoose != null && result != null && !looking && submittedTerm == term) {
        val hasMatches = ranked.isNotEmpty()
        val message = when (result) {
            FoodLookupResult.InvalidBarcode -> stringResource(R.string.nutrition_invalid_product_barcode)
            is FoodLookupResult.Throttled -> stringResource(if (hasMatches) R.string.nutrition_lookup_partial else R.string.nutrition_lookup_rate_limit)
            is FoodLookupResult.Unavailable -> stringResource(if (hasMatches) R.string.nutrition_lookup_partial else R.string.nutrition_online_unavailable)
            is FoodLookupResult.Matches -> when {
                result.incomplete -> stringResource(if (hasMatches) R.string.nutrition_lookup_partial else R.string.nutrition_online_unavailable)
                !hasMatches -> stringResource(R.string.nutrition_online_empty)
                else -> null
            }
        }
        if (message != null) Text(message, style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        if (result is FoodLookupResult.Throttled || result is FoodLookupResult.Unavailable ||
            (result is FoodLookupResult.Matches && result.incomplete)) {
            PillButton(
                if (retrySeconds > 0) stringResource(R.string.nutrition_lookup_retry_wait, retrySeconds)
                else stringResource(R.string.nutrition_lookup_retry),
                { submit(term) }, Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = retrySeconds == 0,
            )
        }
    }
}

/** One native row model for saved products and both types of online search result.
 * Use separate lines so Russian names and the per-100 basis never compete with the action. */
@Composable
private fun foodResultFacts(kcal: Double?, protein: Double?, fat: Double?, carbs: Double?): String =
    stringResource(R.string.nutrition_per100_value, kcal?.let { fmt(it, 0) } ?: "—") + "\n" +
        stringResource(R.string.nutrition_result_macros, protein?.let { fmt(it) } ?: "—",
            fat?.let { fmt(it) } ?: "—", carbs?.let { fmt(it) } ?: "—")

@Composable
private fun SavedFoodResult(product: FoodProduct, onChoose: (FoodProduct) -> Unit, addingToMeal: Boolean = false) {
    val value = product.facts.per100
    FoodResultRow(product.name, product.brand, product.barcode,
        foodResultFacts(value.kcal, value.protein, value.fat, value.carbs), null,
        addingToMeal) { onChoose(product) }
}

@Composable
private fun FoodResultRow(name: String, brand: String?, barcode: String?, facts: String, status: String?,
    addingToMeal: Boolean, onChoose: () -> Unit) {
    val c = Omb.colors
    ListRow(
        name,
        listOfNotNull(listOfNotNull(brand, barcode).distinct().joinToString(" · ").ifBlank { null },
            facts, status).joinToString("\n"),
        onClick = onChoose,
        trailing = {
            if (addingToMeal) {
                Box(Modifier.size(36.dp).clip(androidx.compose.foundation.shape.CircleShape).background(c.primaryContainer),
                    contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_add), null, Modifier.size(20.dp), tint = c.onPrimaryContainer)
                }
            } else Icon(painterResource(R.drawable.ic_chevron_right), null, tint = c.textSecondary)
        },
    )
}

@Composable
internal fun PortionSheet(name: String, facts: FoodFacts, initialGrams: Double, initialMeal: Meal, busy: Boolean,
    failed: Boolean, onDismiss: () -> Unit, onSave: (Double, Meal) -> Unit, onRemove: (() -> Unit)? = null,
    maxUnits: Long? = null, returnsToBatch: Boolean = false,
    productBrand: String? = null, onEditDetails: (() -> Unit)? = null, familySnapshot: Boolean = false,
    availableMeals: List<Meal> = MealPlan.DEFAULT.enabled, archivedBatch: Boolean = false,
    preferences: ProductPreferences = ProductPreferences(), onPreferences: ((ProductPreferences) -> Unit)? = null,
    catalogDraft: CatalogFoodDraft? = null, allowUnits: Boolean = false,
    onSaveAnother: ((Double, Meal) -> Unit)? = null, onTransfer: (() -> Unit)? = null) {
    var amount by remember { mutableStateOf(PortionAmount(input(initialGrams))) }
    val effectivePreferences = preferences
    var amountEdited by remember { mutableStateOf(false) }
    // A delayed recent-portion lookup must not overwrite an amount the user has started entering.
    LaunchedEffect(initialGrams) {
        if (!amountEdited) amount = PortionAmount(input(initialGrams))
    }
    var meal by remember { mutableStateOf(initialMeal) }
    var remove by remember { mutableStateOf(false) }
    val parsed = amount.grams(effectivePreferences)?.takeIf { value ->
        runCatching {
            validGrams(value)
            maxUnits == null || BatchMass.units(value) <= maxUnits
        }.getOrDefault(false)
    }
    NutritionPage(stringResource(R.string.nutrition_portion_title), onDismiss, mealLabel(meal), actions = {
        if (onPreferences != null) FavoriteProductAction(preferences.favorite, busy) {
            onPreferences(preferences.copy(favorite = !preferences.favorite))
        }
    }, footer = {
        ErrorLine(failed)
        PillButton(stringResource(if (onRemove == null) R.string.nutrition_add else R.string.nutrition_save), { parsed?.let { onSave(it, meal) } },
            Modifier.fillMaxWidth(), enabled = parsed != null && !busy, large = true)
        if (onSaveAnother != null) PillButton(stringResource(R.string.nutrition_add_another), {
            parsed?.let { onSaveAnother(it, meal) }
        }, Modifier.fillMaxWidth(), enabled = parsed != null && !busy, style = PillStyle.TEXT)
    }) {
        RowGroup {
            row {
                ListRow(name, listOfNotNull(productBrand, stringResource(R.string.nutrition_per100) + ": " + amountLine(facts.per100)).joinToString("\n"),
                    onClick = onEditDetails,
                    trailing = onEditDetails?.let {
                        {
                            Icon(painterResource(R.drawable.ic_edit),
                                stringResource(R.string.nutrition_edit_product), tint = Omb.colors.primary)
                        }
                    })
            }
        }
        if (familySnapshot) Text(stringResource(R.string.family_diary_notice), color = Omb.colors.textSecondary, style = Omb.text.rowSub)
        if (archivedBatch) Text(stringResource(R.string.nutrition_deleted_batch_diary_notice), color = Omb.colors.textSecondary, style = Omb.text.rowSub)
        if (maxUnits != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.nutrition_batch_available, fmt(BatchMass.grams(maxUnits), 3)),
                modifier = Modifier.weight(1f), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            if (maxUnits > 0 && parsed?.let { BatchMass.units(it) } != maxUnits) PillButton(stringResource(R.string.nutrition_use_remaining), {
                amountEdited = true
                amount = PortionAmount(input(BatchMass.grams(maxUnits)))
            },
                style = PillStyle.TEXT)
        }
        PortionAmountFields(amount, effectivePreferences, busy, allowUnits, onChange = { amountEdited = true; amount = it })
        if (parsed == null && amount.text.isNotBlank())
            Text(stringResource(if (maxUnits != null) R.string.nutrition_batch_invalid_mass else R.string.nutrition_portion_invalid_mass),
                style = Omb.text.rowSub, color = Omb.colors.error)
        NutritionPortionCard(parsed?.let(facts::portion))
        var changeMeal by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(mealLabel(meal), style = Omb.text.cardTitle, color = Omb.colors.text, modifier = Modifier.weight(1f))
            if (availableMeals.any { it != meal }) PillButton(
                stringResource(if (changeMeal) R.string.cancel else R.string.nutrition_change_meal),
                { changeMeal = !changeMeal }, style = PillStyle.TEXT, enabled = !busy,
            )
        }
        if (changeMeal && availableMeals.any { it != meal }) NutritionMealChoices(meal, availableMeals, !busy) {
            meal = it
            changeMeal = false
        }
        if (onTransfer != null) PillButton(stringResource(R.string.nutrition_transfer_title), onTransfer,
            Modifier.fillMaxWidth(), style = PillStyle.TONAL, enabled = !busy)
        if (onRemove != null) {
            DeleteButton(stringResource(R.string.nutrition_delete), { remove = true },
                Modifier.fillMaxWidth(), enabled = !busy)
            if (remove) OmbDialog(
                onDismiss = { if (!busy) remove = false },
                title = { Text(stringResource(R.string.nutrition_delete)) },
                confirmButton = { DeleteButton(stringResource(R.string.nutrition_delete), onRemove, enabled = !busy, confirmed = true) },
                dismissButton = { PillButton(stringResource(R.string.cancel), { remove = false }, style = PillStyle.TEXT, enabled = !busy) },
            ) {
                Text(stringResource(if (returnsToBatch) R.string.nutrition_batch_delete_confirm else R.string.nutrition_delete_confirm))
                if (failed) ErrorLine(true)
            }
        }
    }
}

@Composable
internal fun ProductEditor(current: FoodProduct?, draft: CatalogFoodDraft?, busy: Boolean, failed: Boolean, dismiss: () -> Unit,
    preferences: ProductPreferences = ProductPreferences(), knownProducts: List<FoodProduct>? = null, save: (FoodProduct, ProductPreferences?) -> Unit) {
    var editedPreferences by rememberSaveable(current?.id, stateSaver = listSaver<ProductPreferences, String>(
        save = { encodeProductPreferences(it) }, restore = { decodeProductPreferences(it) },
    )) { mutableStateOf(preferences) }
    var preferencesEdited by rememberSaveable(current?.id) { mutableStateOf(false) }
    LaunchedEffect(preferences) { if (!preferencesEdited) editedPreferences = preferences }
    var name by rememberSaveable { mutableStateOf((current?.name ?: draft?.name).orEmpty()) }
    var barcode by rememberSaveable { mutableStateOf((current?.barcode ?: draft?.barcode).orEmpty()) }
    var brand by rememberSaveable { mutableStateOf((current?.brand ?: draft?.brand).orEmpty()) }
    var kcal by rememberSaveable { mutableStateOf((current?.facts?.per100?.kcal ?: draft?.kcal)?.let(::input).orEmpty()) }
    var protein by rememberSaveable { mutableStateOf((current?.facts?.per100?.protein ?: draft?.protein)?.let(::input).orEmpty()) }
    var fat by rememberSaveable { mutableStateOf((current?.facts?.per100?.fat ?: draft?.fat)?.let(::input).orEmpty()) }
    var carbs by rememberSaveable { mutableStateOf((current?.facts?.per100?.carbs ?: draft?.carbs)?.let(::input).orEmpty()) }
    var fiber by rememberSaveable { mutableStateOf((current?.facts?.per100?.fiber ?: draft?.fiber)?.let(::input).orEmpty()) }
    var sugars by rememberSaveable { mutableStateOf((current?.facts?.per100?.sugars ?: draft?.sugars)?.let(::input).orEmpty()) }
    var salt by rememberSaveable { mutableStateOf((current?.facts?.per100?.salt ?: draft?.salt)?.let(::input).orEmpty()) }
    var saturatedFat by rememberSaveable { mutableStateOf((current?.facts?.per100?.saturatedFat ?: draft?.saturatedFat)?.let(::input).orEmpty()) }
    val initialFields = rememberSaveable(current?.id, draft?.sourceId) {
        arrayListOf(name, barcode, brand, kcal, protein, fat, carbs, fiber, sugars, salt, saturatedFat)
    }
    val currentFields = listOf(name, barcode, brand, kcal, protein, fat, carbs, fiber, sugars, salt, saturatedFat)
    var discard by rememberSaveable { mutableStateOf(false) }
    fun optional(value: String): Double? = if (value.isBlank()) null else requireNotNull(number(value))
    val originalBarcode = current?.barcode ?: draft?.barcode
    val originalName = current?.name ?: draft?.name
    val originalBrand = current?.brand ?: draft?.brand
    val selectedBarcode = barcode.ifBlank { null }
    val duplicate = conflictingProductBarcode(selectedBarcode, current?.id, knownProducts.orEmpty())
    // If the user changes product identity, keep the manually entered facts but don't misattribute them.
    val keepsIdentity = if (originalBarcode != null) sameBarcode(selectedBarcode, originalBarcode)
    else selectedBarcode == null && name.trim().equals(originalName?.trim(), ignoreCase = true) &&
        brand.trim().equals(originalBrand.orEmpty().trim(), ignoreCase = true)
    val parsedCandidate = runCatching {
        FoodProduct(current?.id ?: 0L, nutritionName(name), FoodFacts(Nutrients(
            requireNotNull(number(kcal)), requireNotNull(number(protein)),
            requireNotNull(number(fat)), requireNotNull(number(carbs)), optional(fiber), optional(sugars), optional(salt), optional(saturatedFat))), barcode.ifBlank { null },
            brand = brand.trim().ifBlank { null },
            catalogSource = (current?.catalogSource ?: draft?.source?.name).takeIf { keepsIdentity },
            catalogSourceId = (current?.catalogSourceId ?: draft?.sourceId?.take(160)).takeIf { keepsIdentity })
    }.getOrNull()
    val invalidMass = parsedCandidate != null && parsedCandidate.facts != current?.facts &&
        !parsedCandidate.facts.per100.hasPlausibleNutritionMass()
    val parsed = parsedCandidate?.takeUnless { invalidMass }
    NutritionPage(stringResource(if (current == null && draft == null) R.string.nutrition_new_food else R.string.nutrition_product), {
        if (!busy) {
            if (currentFields != initialFields || preferencesEdited) discard = true else dismiss()
        }
    }, actions = {
        if (current != null && currentFields == initialFields && !preferencesEdited) NutritionShareAction(NutritionSharePayload.Product(current, preferences), enabled = !busy)
        FavoriteProductAction(editedPreferences.favorite, busy) {
            preferencesEdited = true; editedPreferences = editedPreferences.copy(favorite = !editedPreferences.favorite)
        }
    }, footer = {
        ErrorLine(failed)
        if (!busy && parsed == null && !failed) Text(stringResource(when {
            name.isBlank() -> R.string.nutrition_product_need_name
            listOf(kcal, protein, fat, carbs).any(String::isBlank) -> R.string.nutrition_product_need_core
            else -> R.string.nutrition_product_check_values
        }), style = Omb.text.meta, color = Omb.colors.textSecondary)
        PillButton(stringResource(if (current?.catalogSource == FAMILY_PRODUCT_SOURCE) R.string.family_product_copy else R.string.nutrition_save), { parsed?.let { save(it, editedPreferences.takeIf { preferencesEdited || (current?.id ?: 0L) == 0L }) } },
            Modifier.fillMaxWidth(), enabled = parsed != null && duplicate == null && !busy, large = true)
    }) {
        if (draft != null) {
            Text(stringResource(when {
                draft.possibleVolume -> R.string.nutrition_online_volume_warning
                draft.barcode == null && draft.brand == null -> R.string.nutrition_reference_confirm
                else -> R.string.nutrition_online_confirm
            }),
                style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        }
        SectionTitle(stringResource(R.string.nutrition_product_details_section))
        NutritionField(stringResource(R.string.nutrition_name), name, onChange = { name = it.take(120) })
        NutritionField(stringResource(R.string.nutrition_brand), brand, onChange = { brand = it.take(120) })
        ProductBarcodeField(barcode, busy, duplicate, onChange = { barcode = it })
        SectionTitle(stringResource(R.string.nutrition_per100))
        ProductLabelOcr(enabled = !busy) { values ->
            // Confirmed values only; unrecognized/blank fields keep existing manual input.
            values.kcal?.let { kcal = input(it) }
            values.protein?.let { protein = input(it) }
            values.fat?.let { fat = input(it) }
            values.carbs?.let { carbs = input(it) }
            values.fiber?.let { fiber = input(it) }
            values.sugars?.let { sugars = input(it) }
            values.salt?.let { salt = input(it) }
            values.saturatedFat?.let { saturatedFat = input(it) }
        }
        val nutrientFields = listOf(
            ProductNutrientInput(R.string.nutrition_energy, kcal, 1000.0) { kcal = it },
            ProductNutrientInput(R.string.nutrition_protein, protein, 100.0) { protein = it },
            ProductNutrientInput(R.string.nutrition_fat, fat, 100.0) { fat = it },
            ProductNutrientInput(R.string.nutrition_carbs, carbs, 100.0) { carbs = it },
        )
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = club.touchtech.openmemeband.ui.components.adaptiveCardColumns(maxWidth.value, 132f, LocalDensity.current.fontScale, 8f, 2)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                nutrientFields.chunked(columns).forEach { fields ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        fields.forEach { field ->
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                NutritionField(stringResource(field.label), field.value, decimal = true, onChange = field.update)
                                if (field.value.isNotBlank() && number(field.value)?.let { it in 0.0..field.maximum } != true)
                                    Text(stringResource(R.string.nutrition_product_range, fmt(field.maximum, 0)),
                                        style = Omb.text.meta, color = Omb.colors.error)
                            }
                        }
                    }
                }
            }
        }
        ExtraNutrientFields(fiber, sugars, salt, saturatedFat, { fiber = it }, { sugars = it }, { salt = it }, { saturatedFat = it })
        if (invalidMass) Text(stringResource(R.string.nutrition_invalid_mass), style = Omb.text.rowSub, color = Omb.colors.error)
        else CatalogQualityNotice(draft, parsed?.facts?.per100)
        val suggested = portionPreferences(ProductPreferences(), draft, emptyMap())
        ProductMeasuresEditor(editedPreferences, busy, suggestions = suggested) {
            preferencesEdited = true; editedPreferences = it
        }
        if (editedPreferences.measures.size > 1) Text(stringResource(R.string.nutrition_measure_local_note),
            style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        if (current != null) FamilyShareProduct(current, parsed)
    }
    if (discard) DiscardDraftDialog({ discard = false }, dismiss)
}

private data class ProductNutrientInput(val label: Int, val value: String, val maximum: Double, val update: (String) -> Unit)

/** One shared goal calculator and editor, embedded in the weight/nutrition plan. */
@Composable
internal fun NutritionTargetsSection(vm: NutritionViewModel = viewModel()) {
    val context by vm.profile.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val targets by vm.effectiveTargets.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val failed by vm.failed.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    var openingManual by remember { mutableStateOf(false) }
    var clinical by remember { mutableStateOf(false) }
    val estimateAvailable = context.estimate(settings) != null
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.nutrition_title))
        Column(Modifier.fillMaxWidth().clip(OmbShapes.tile).background(Omb.colors.surfaceContainer).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.nutrition_goals), style = Omb.text.cardTitle, color = Omb.colors.text)
            Text(targets.kcal?.let { stringResource(R.string.nutrition_kcal_value, fmt(it, 0)) } ?: "—",
                style = Omb.text.figureL, color = Omb.colors.text)
            if (targets.protein != null && targets.fat != null && targets.carbs != null) {
                Text(stringResource(R.string.nutrition_estimate_macros, fmt(requireNotNull(targets.protein)), fmt(requireNotNull(targets.fat)),
                    fmt(requireNotNull(targets.carbs))), style = Omb.text.body, color = Omb.colors.text)
            }
            targets.waterMl?.let { Text(stringResource(R.string.nutrition_water_goal, it), style = Omb.text.rowSub, color = Omb.colors.textSecondary) }
            val status = when {
                settings.mode == NutritionGoalMode.MANUAL -> stringResource(R.string.nutrition_mode_manual)
                estimateAvailable -> stringResource(R.string.nutrition_strategy_active, strategyLabel(settings.strategy))
                else -> stringResource(R.string.nutrition_auto_unavailable_fallback)
            }
            Text(status, style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            PillButton(stringResource(R.string.nutrition_strategy_edit), { vm.clearError(); openingManual = false; editing = true },
                Modifier.fillMaxWidth(), large = true, icon = R.drawable.ic_edit)
        }
        // Diabetes is intentionally educational/manual, never an automatic medical macro preset.
        RowGroup {
            row {
                ListRow(stringResource(R.string.nutrition_diabetes_title), subtitle = stringResource(R.string.nutrition_diabetes_subtitle),
                    onClick = { clinical = true },
                    trailing = { Icon(painterResource(R.drawable.ic_chevron_right), null, tint = Omb.colors.textSecondary) })
            }
        }
    }
    if (clinical) OmbSheet({ clinical = false }) {
        Text(stringResource(R.string.nutrition_diabetes_title), style = Omb.text.sheetTitle, color = Omb.colors.text)
        Text(stringResource(R.string.nutrition_diabetes_plate), style = Omb.text.body, color = Omb.colors.text)
        Text(stringResource(R.string.nutrition_clinical_limit), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
        PillButton(stringResource(R.string.nutrition_clinical_manual), {
            clinical = false
            vm.clearError()
            openingManual = true
            editing = true
        }, Modifier.fillMaxWidth(), large = true)
        PillButton(stringResource(R.string.nutrition_diabetes_subtitle),
            { uriHandler.openUri("https://diabetes.org/food-nutrition/meal-planning") }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
        PillButton(stringResource(R.string.nutrition_diabetes_guidelines),
            { uriHandler.openUri("https://cr.minzdrav.gov.ru/view-cr/290_2") }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
        PillButton(stringResource(R.string.nutrition_diabetes_ada),
            { uriHandler.openUri("https://diabetesjournals.org/care/article/49/Supplement_1/S89/163932/5-Facilitating-Positive-Health-Behaviors-and-Well") },
            Modifier.fillMaxWidth(), style = PillStyle.TEXT)
    }
    if (editing) TargetsEditor(settings, context, busy, failed, { if (!busy) editing = false },
        initialMode = if (openingManual) NutritionGoalMode.MANUAL else settings.mode) {
        vm.saveSettings(it) { editing = false }
    }
}

@Composable
private fun strategyLabel(strategy: NutritionMacroStrategy): String = stringResource(when (strategy) {
    NutritionMacroStrategy.BALANCED -> R.string.nutrition_strategy_balanced
    NutritionMacroStrategy.PROTEIN_EMPHASIS -> R.string.nutrition_strategy_protein
    NutritionMacroStrategy.LOWER_FAT -> R.string.nutrition_strategy_lower_fat
})

@Composable
private fun TargetsEditor(current: NutritionSettings, context: NutritionProfileContext, busy: Boolean,
    failed: Boolean, dismiss: () -> Unit, initialMode: NutritionGoalMode, save: (NutritionSettings) -> Unit) {
    var mode by remember { mutableStateOf(initialMode) }
    var sources by remember { mutableStateOf(false) }
    var strategy by remember { mutableStateOf(current.strategy) }
    var kcal by remember { mutableStateOf(current.manual.kcal?.let(::input).orEmpty()) }
    var protein by remember { mutableStateOf(current.manual.protein?.let(::input).orEmpty()) }
    var fat by remember { mutableStateOf(current.manual.fat?.let(::input).orEmpty()) }
    var carbs by remember { mutableStateOf(current.manual.carbs?.let(::input).orEmpty()) }
    var water by remember { mutableStateOf(current.manual.waterMl?.toString().orEmpty()) }
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    fun optional(text: String): Double? = if (text.isBlank()) null else requireNotNull(number(text))
    val parsed = runCatching {
        val waterTarget = if (water.isBlank()) null else requireNotNull(water.toIntOrNull())
        val manual = if (mode == NutritionGoalMode.MANUAL) NutritionTargets(optional(kcal), optional(protein), optional(fat),
            optional(carbs), waterTarget) else current.manual.copy(waterMl = waterTarget)
        NutritionSettings(mode, manual, strategy)
    }.getOrNull()
    val estimate = parsed?.let(context::estimate)
    OmbSheet(dismiss) {
        Text(stringResource(R.string.nutrition_goals), style = Omb.text.sheetTitle, color = Omb.colors.text)
        Text(stringResource(R.string.nutrition_goals_explain), style = Omb.text.body, color = Omb.colors.textSecondary)
        Segmented(listOf(NutritionGoalMode.MANUAL to stringResource(R.string.nutrition_mode_manual),
            NutritionGoalMode.ESTIMATED to stringResource(R.string.nutrition_mode_estimate)), mode, { mode = it },
            Modifier.fillMaxWidth(), equalWidth = true)
        if (mode == NutritionGoalMode.ESTIMATED) {
            SectionTitle(stringResource(R.string.nutrition_strategy_title))
            RowGroup {
                for (choice in NutritionMacroStrategy.entries) {
                    row {
                        ListRow(strategyLabel(choice), subtitle = stringResource(R.string.nutrition_strategy_split, choice.proteinPercent,
                            choice.fatPercent, choice.carbsPercent), onClick = { strategy = choice },
                            trailing = {
                                if (strategy == choice) Icon(painterResource(R.drawable.ic_check), stringResource(R.string.nutrition_strategy_selected),
                                    tint = Omb.colors.primary)
                            })
                    }
                }
            }
            if (estimate != null) {
                NutritionPortionCard(
                    Nutrients(requireNotNull(estimate.kcal), requireNotNull(estimate.protein),
                        requireNotNull(estimate.fat), requireNotNull(estimate.carbs)),
                    title = stringResource(R.string.nutrition_goals),
                )
            } else {
                Text(stringResource(R.string.nutrition_estimate_unavailable), color = Omb.colors.error, style = Omb.text.body)
            }
            Text(stringResource(R.string.nutrition_estimate_explain), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            Text(stringResource(R.string.nutrition_strategy_explain), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            Text(stringResource(R.string.nutrition_clinical_limit), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            PillButton(stringResource(R.string.assessment_sources), { sources = !sources }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
            if (sources) {
                PillButton(stringResource(R.string.nutrition_strategy_source),
                    { uriHandler.openUri("https://www.ncbi.nlm.nih.gov/books/NBK610333/") }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
                PillButton(stringResource(R.string.nutrition_healthy_diet_source),
                    { uriHandler.openUri("https://www.who.int/news-room/fact-sheets/detail/healthy-diet") }, Modifier.fillMaxWidth(), style = PillStyle.TEXT)
            }
        } else {
            Text(stringResource(R.string.nutrition_manual_clinical), style = Omb.text.rowSub, color = Omb.colors.textSecondary)
            NutritionField(stringResource(R.string.nutrition_energy), kcal, decimal = true, onChange = { kcal = it })
            NutritionField(stringResource(R.string.nutrition_protein), protein, decimal = true, onChange = { protein = it })
            NutritionField(stringResource(R.string.nutrition_fat), fat, decimal = true, onChange = { fat = it })
            NutritionField(stringResource(R.string.nutrition_carbs), carbs, decimal = true, onChange = { carbs = it })
        }
        NutritionField(stringResource(R.string.nutrition_water_target), water, keyboard = KeyboardType.Number,
            onChange = { water = it.filter { ch -> ch in '0'..'9' }.take(5) })
        ErrorLine(failed)
        PillButton(stringResource(R.string.nutrition_save), { parsed?.let(save) }, Modifier.fillMaxWidth(),
            enabled = parsed != null && !busy && (mode == NutritionGoalMode.MANUAL || estimate != null), large = true)
    }
}

@Composable
internal fun NutritionField(label: String, value: String, modifier: Modifier = Modifier.fillMaxWidth(),
    decimal: Boolean = false, keyboard: KeyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Text,
    container: androidx.compose.ui.graphics.Color? = null, trailing: (@Composable () -> Unit)? = null, onChange: (String) -> Unit) {
    FilledField(
        label, value, onValue = { text ->
            onChange(if (decimal) text.filter { it in '0'..'9' || it == '.' || it == ',' }.take(12) else text.take(120))
        },
        keyboardType = keyboard, modifier = modifier, focusUnderlineOnly = true, container = container, trailing = trailing,
        inputTransformation = foodTextInput(if (decimal) 12 else if (keyboard == KeyboardType.Number) 32 else 120,
            decimal = decimal, digitsOnly = keyboard == KeyboardType.Number),
    )
}

/** Validate before the native state-based field emits edits, so a rejected character never stays visible. */
private fun foodTextInput(maxLength: Int, decimal: Boolean = false, digitsOnly: Boolean = false) = InputTransformation {
    for (i in length - 1 downTo 0) {
        val ch = asCharSequence()[i]
        if ((decimal || digitsOnly) && ch !in '0'..'9' && !(decimal && (ch == '.' || ch == ','))) delete(i, i + 1)
    }
    if (length > maxLength) delete(maxLength, length)
}

@Composable
internal fun ErrorLine(failed: Boolean) {
    if (failed) Text(stringResource(R.string.nutrition_save_failed), color = Omb.colors.error, style = Omb.text.rowSub)
}

internal fun defaultMeal(now: LocalTime = LocalTime.now()): Meal = when (now.hour) {
    in 5..10 -> Meal.BREAKFAST
    in 11..15 -> Meal.LUNCH
    in 17..21 -> Meal.DINNER
    else -> Meal.SNACK
}

@Composable
internal fun mealLabel(meal: Meal): String = stringResource(when (meal) {
    Meal.BREAKFAST -> R.string.nutrition_breakfast
    Meal.LUNCH -> R.string.nutrition_lunch
    Meal.DINNER -> R.string.nutrition_dinner
    Meal.SNACK -> R.string.nutrition_snack
    Meal.SNACK_2 -> R.string.nutrition_meal_snack2
    Meal.SNACK_3 -> R.string.nutrition_meal_snack3
})

@Composable
internal fun amountLine(amount: Nutrients): String = stringResource(R.string.nutrition_amount_line,
    fmt(amount.kcal, 0), fmt(amount.protein), fmt(amount.fat), fmt(amount.carbs))

internal fun fmt(value: Double, digits: Int = 1): String =
    NumberFormat.getNumberInstance(Locale.getDefault()).apply { maximumFractionDigits = digits }.format(value)

internal fun input(value: Double): String = java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
internal fun number(value: String): Double? = value.replace(',', '.').toDoubleOrNull()?.takeIf(Double::isFinite)
