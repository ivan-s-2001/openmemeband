package club.touchtech.openmemeband.health

import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.PreparedDishDraft
import club.touchtech.openmemeband.protocol.nutrition.RecipeSlot
import club.touchtech.openmemeband.protocol.nutrition.RecipeTemplate
import club.touchtech.openmemeband.protocol.nutrition.lookupBarcodeKey

/** Do not overwrite any local product. An existing barcode must match the imported snapshot. */
internal fun HealthStore.importSharedProduct(product: FoodProduct): FoodProduct {
    require(product.id == 0L && product.recipe == null)
    val db = writableDatabase
    db.beginTransaction()
    try {
        val local = nutritionFoods().firstOrNull {
            val code = product.barcode
            val localCode = it.barcode
            if (code != null) localCode != null && lookupBarcodeKey(localCode) == lookupBarcodeKey(code)
            else it.barcode == null && it.name == product.name && it.brand == product.brand && it.facts == product.facts
        }
        val result = if (local != null) {
            require(local.recipe == null && local.facts == product.facts && local.name == product.name && local.brand == product.brand)
            local
        } else saveNutritionFood(product)
        db.setTransactionSuccessful()
        return result
    } finally { db.endTransaction(); notifyChanged() }
}

/** Copy full cooked yield as an independent local batch. No IDs or remaining stock travel between phones. */
internal fun HealthStore.importSharedDish(draft: PreparedDishDraft, availableGrams: Double) {
    val available = BatchMass.units(availableGrams)
    val cooked = BatchMass.units(draft.cookedGrams)
    require(available <= cooked)
    val db = writableDatabase
    db.beginTransaction()
    try {
        val slots = if (draft.plan.isNotEmpty()) draft.plan.map { RecipeSlot(it.name, it.plannedGrams) }
        else draft.ingredients.map { RecipeSlot(it.plannedName, it.grams) }
        val template = saveRecipeTemplate(RecipeTemplate(0, draft.name, slots))
        val known = nutritionFoods().filter { it.recipe == null }.toMutableList()
        val actual = draft.ingredients.map { ingredient ->
            val exact = known.firstOrNull {
                val code = ingredient.barcode
                val localCode = it.barcode
                if (code != null) localCode != null && lookupBarcodeKey(localCode) == lookupBarcodeKey(code)
                else localCode == null && it.name == ingredient.productName && it.brand == ingredient.brand && it.facts == ingredient.facts
            }
            val saved = exact ?: saveNutritionFood(FoodProduct(0, ingredient.productName, ingredient.facts, ingredient.barcode, brand = ingredient.brand)).also { known.add(it) }
            // Even when a barcode already exists locally, the received batch keeps its actual facts, not the current library values.
            ingredient.copy(productId = saved.id)
        }
        val batch = createPreparedDish(draft.copy(recipeId = template.id, ingredients = actual))
        // The user explicitly entered their own available amount. Anything not in their local
        // portion is accounted outside the diary, without inventing personal meals.
        if (available < cooked) consumePreparedDish(batch.id, BatchMass.grams(cooked - available))
        db.setTransactionSuccessful()
    } finally { db.endTransaction(); notifyChanged() }
}
