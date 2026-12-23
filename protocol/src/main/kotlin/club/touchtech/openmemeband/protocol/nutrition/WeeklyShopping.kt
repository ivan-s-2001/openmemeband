package club.touchtech.openmemeband.protocol.nutrition

import java.math.BigDecimal
import java.security.MessageDigest
import java.time.LocalDate

public fun planningWeek(today: LocalDate): List<LocalDate> = (0L..6L).map(today::plusDays)

public enum class ShoppingKind { PRODUCT, INGREDIENT }

public data class ShoppingPurchase(public val token: String, public val grams: Double)

public data class ShoppingNeed(
    public val name: String,
    public val brand: String?,
    public val kind: ShoppingKind,
    public val grams: Double,
    /** Marks apply to individual plan contributions, not a row's changing total. */
    public val purchases: List<ShoppingPurchase>,
) {
    public fun isPurchased(checked: Set<String>): Boolean = purchases.all { it.token in checked }
    public fun purchasedGrams(checked: Set<String>): Double = purchases.filter { it.token in checked }.sumOf { it.grams }
    public fun remainingGrams(checked: Set<String>): Double = purchases.filterNot { it.token in checked }.sumOf { it.grams }
}

public data class PreparedPlanBalance(
    public val name: String,
    public val requestedGrams: Double,
    public val coveredGrams: Double,
    public val missingGrams: Double,
)

public data class MissingRecipePlan(public val name: String, public val percentage: Double)

public data class WeeklyShopping(
    public val needs: List<ShoppingNeed>,
    public val prepared: List<PreparedPlanBalance>,
    public val missingRecipes: List<MissingRecipePlan>,
)

private data class NeedGroup(
    val name: String,
    val brand: String?,
    val kind: ShoppingKind,
    val contributions: MutableList<Pair<String, BigDecimal>> = mutableListOf(),
)

private fun decimal(value: Double): BigDecimal = BigDecimal.valueOf(value)

private fun token(key: String, contribution: Pair<String, BigDecimal>): String {
    val (id, grams) = contribution
    val body = "${key.length}:$key:${id.length}:$id:${grams.stripTrailingZeros().toPlainString()}"
    return MessageDigest.getInstance("SHA-256").digest(body.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

/** Shopping is read-only. Product entries have gram quantities, recipe slots use the requested
 * fraction of a whole recipe, and prepared-batch entries use actual remaining cooked mass.
 * A cooked gram is never guessed to equal a raw ingredient gram. A specific product is not
 * silently substituted for an abstract ingredient, even if labels look alike. */
public fun weeklyShopping(
    today: LocalDate,
    items: List<PlannedMealFood>,
    recipes: List<RecipeTemplate>,
    batches: List<PreparedDish>,
): WeeklyShopping {
    val dates = planningWeek(today).toSet()
    val eligible = items.filter { it.day in dates }.sortedWith(compareBy({ it.day }, { it.id }))
    val templates = recipes.associateBy { it.id }
    val needs = linkedMapOf<String, NeedGroup>()
    val missingRecipes = mutableListOf<MissingRecipePlan>()
    fun add(key: String, name: String, brand: String?, kind: ShoppingKind, id: String, amount: BigDecimal) {
        if (amount.signum() <= 0) return
        needs.getOrPut(key) { NeedGroup(name, brand, kind) }.contributions += id to amount
    }
    for (item in eligible) {
        when (item.kind) {
            PlannedFoodKind.PRODUCT -> {
                // For unpersisted catalogue drafts without a local ID use exact label/brand/facts.
                val key = item.productId?.let { "product:$it" } ?: "label:${normalizeFoodText(item.name)}:${normalizeFoodText(item.brand.orEmpty())}:${item.baseline}"
                add(key, item.name, item.brand, ShoppingKind.PRODUCT, "plan:${item.id}", decimal(item.quantity))
            }
            PlannedFoodKind.RECIPE -> {
                val recipe = templates[item.recipeId]
                if (recipe == null) {
                    missingRecipes += MissingRecipePlan(item.name, item.quantity)
                } else {
                    val portion = decimal(item.quantity).movePointLeft(2)
                    recipe.slots.forEachIndexed { index, slot ->
                        val key = "ingredient:${normalizeFoodText(slot.name)}"
                        add(key, slot.name, null, ShoppingKind.INGREDIENT, "plan:${item.id}:recipe:${recipe.id}:slot:$index",
                            decimal(slot.plannedGrams).multiply(portion))
                    }
                }
            }
            PlannedFoodKind.BATCH -> Unit
        }
    }
    val balances = eligible.filter { it.kind == PlannedFoodKind.BATCH }.groupBy { it.recipeId }.map { (recipeId, demand) ->
        val requested = demand.fold(BigDecimal.ZERO) { sum, item -> sum + decimal(item.quantity) }
        val available = batches.distinctBy { it.id }.filter { it.recipeId == recipeId }
            .fold(BigDecimal.ZERO) { sum, batch -> sum + BigDecimal.valueOf(batch.remainingUnits).movePointLeft(3) }
        val covered = requested.min(available)
        PreparedPlanBalance(templates[recipeId]?.name ?: demand.first().name, requested.toDouble(), covered.toDouble(),
            requested.subtract(covered).toDouble())
    }
    val rows = needs.map { (key, group) ->
        val grams = group.contributions.fold(BigDecimal.ZERO) { sum, contribution -> sum + contribution.second }
        ShoppingNeed(group.name, group.brand, group.kind, grams.toDouble(), group.contributions.map { contribution ->
            ShoppingPurchase(token(key, contribution), contribution.second.toDouble())
        })
    }.sortedWith(compareBy({ it.kind }, { normalizeFoodText(it.name) }, { normalizeFoodText(it.brand.orEmpty()) }))
    return WeeklyShopping(rows, balances, missingRecipes)
}
