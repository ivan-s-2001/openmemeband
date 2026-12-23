package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.protocol.nutrition.FoodFacts
import club.touchtech.openmemeband.protocol.nutrition.FoodProduct
import club.touchtech.openmemeband.protocol.nutrition.Nutrients
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProductBarcodeLogicTest {
    private val saved = FoodProduct(42, "Молоко", FoodFacts(Nutrients(60.0, 3.0, 3.2, 4.7)), "4610093675007")

    @Test
    fun decodedPackageBarcodeMatchesExistingGtinWithoutChangingProductFacts() {
        val matrix = MultiFormatWriter().encode("04610093675007", BarcodeFormat.ITF, 680, 220)
        val data = ByteArray(matrix.width * matrix.height) { i -> if (matrix[i % matrix.width, i / matrix.width]) 0 else 0xff.toByte() }
        val scanned = LiveBarcodeDecoder().decode(ByteBuffer.wrap(data), matrix.width, 1, 0, 0, matrix.width, matrix.height, 0)
        assertEquals("04610093675007", scanned)
        assertEquals(saved, conflictingProductBarcode(scanned, null, listOf(saved)))
        assertNull(conflictingProductBarcode(scanned, saved.id, listOf(saved)))
    }

    @Test
    fun emptyUnknownAndUnsavedRowsDoNotPreventManualSave() {
        assertNull(conflictingProductBarcode(null, null, listOf(saved)))
        assertNull(conflictingProductBarcode("", null, listOf(saved)))
        assertNull(conflictingProductBarcode("96385074", null, listOf(saved)))
        assertNull(conflictingProductBarcode(saved.barcode, null, listOf(saved.copy(id = 0))))
        assertEquals(saved, conflictingProductBarcode(saved.barcode, 99L, listOf(saved)))
    }
}
