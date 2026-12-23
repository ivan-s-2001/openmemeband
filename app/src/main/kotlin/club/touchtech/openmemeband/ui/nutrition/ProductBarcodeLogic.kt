package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.lookupBarcodeKey

/** Match the local store's uniqueness rule, excluding the row currently being edited. */
internal fun conflictingProductBarcode(barcode: String?, currentId: Long?, products: List<FoodProduct>): FoodProduct? {
    if (barcode.isNullOrBlank()) return null
    val key = lookupBarcodeKey(barcode)
    return products.firstOrNull { it.id > 0L && it.id != currentId && it.barcode?.let(::lookupBarcodeKey) == key }
}
