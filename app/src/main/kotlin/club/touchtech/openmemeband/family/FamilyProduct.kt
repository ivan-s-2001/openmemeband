package club.touchtech.openmemeband.family

import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import java.util.UUID

/** User-selected product metadata only: no recent searches, diary entries or external cache. */
internal data class FamilyProduct(val id: UUID, val food: FoodProduct) {
    init { require(food.id == 0L && food.recipe == null && food.catalogSource == null && food.catalogSourceId == null) }
    fun display(): FoodProduct = food.copy(catalogSource = FAMILY_PRODUCT_SOURCE, catalogSourceId = id.toString())
}
internal const val FAMILY_PRODUCT_SOURCE = "family_product"
internal fun FoodProduct.familyContent() = copy(id = 0, catalogSource = null, catalogSourceId = null)
internal fun FoodProduct.customForFamily() = id > 0 && recipe == null && catalogSource == null && catalogSourceId == null

/** Exact label and facts can be collapsed, but alternate facts under the same barcode remain separate. */
internal fun combineFamilyProducts(local: List<FoodProduct>?, shared: List<FamilyProduct>): List<FoodProduct>? {
    if (local == null && shared.isEmpty()) return null
    fun identity(food: FoodProduct): FoodProduct {
        val content = food.familyContent()
        return content.copy(barcode = content.barcode?.let { code -> code.trimStart('0').ifEmpty { code } })
    }
    val result = local.orEmpty().toMutableList()
    val identities = result.mapTo(mutableSetOf(), ::identity)
    for (product in shared) if (identities.add(identity(product.food))) result += product.display()
    return result
}
