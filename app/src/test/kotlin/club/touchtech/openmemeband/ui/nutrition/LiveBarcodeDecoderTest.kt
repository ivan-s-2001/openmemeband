package club.touchtech.openmemeband.ui.nutrition

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveBarcodeDecoderTest {
    @Test
    fun paddedPlaneAndOrientationAreDecodedWithoutMutatingBuffer() {
        val matrix = MultiFormatWriter().encode("4610093675007", BarcodeFormat.EAN_13, 520, 200)
        val width = matrix.width
        val height = matrix.height
        val stride = width + 21
        val input = ByteBuffer.allocate(stride * (height + 5))
        for (y in 0 until height) {
            for (x in 0 until width) input.put((y + 3) * stride + x + 7, if (matrix[x, y]) 0 else 0xff.toByte())
        }
        val decoder = LiveBarcodeDecoder()
        assertEquals("4610093675007", decoder.decode(input, stride, 1, 7, 3, width, height, 0))
        assertEquals(0, input.position())
        // Physically rotate the image and let the decoder use camera sensor rotation.
        val rotated = ByteBuffer.allocate(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) rotated.put(x * height + height - 1 - y, input.get((y + 3) * stride + x + 7))
        }
        assertEquals("4610093675007", decoder.decode(rotated, height, 1, 0, 0, height, width, 90))
        assertEquals("4610093675007", decoder.decode(rotated, height, 1, 0, 0, height, width, 0))
    }

    @Test
    fun upceIsExpandedToAnOrdinaryGtinAndChecksumIsChecked() {
        val matrix = MultiFormatWriter().encode("04252614", BarcodeFormat.UPC_E, 480, 200, mapOf(EncodeHintType.MARGIN to 30))
        val data = ByteArray(matrix.width * matrix.height) { index ->
            if (matrix[index % matrix.width, index / matrix.width]) 0 else 0xff.toByte()
        }
        assertEquals("042100005264", LiveBarcodeDecoder().decode(ByteBuffer.wrap(data), matrix.width, 1, 0, 0, matrix.width, matrix.height, 0))
        assertTrue(isProductGtin("4610093675007"))
        assertFalse(isProductGtin("4610093675008"))
        assertFalse(isProductGtin("0123456789"))
    }

    @Test
    fun ean8AndItf14AreRecognizedButNonProductNumbersAreRejected() {
        fun read(code: String, format: BarcodeFormat): String? {
            val matrix = MultiFormatWriter().encode(code, format, 680, 220, mapOf(EncodeHintType.MARGIN to 40))
            val data = ByteArray(matrix.width * matrix.height) { index ->
                if (matrix[index % matrix.width, index / matrix.width]) 0 else 0xff.toByte()
            }
            return LiveBarcodeDecoder().decode(ByteBuffer.wrap(data), matrix.width, 1, 0, 0, matrix.width, matrix.height, 0)
        }
        assertEquals("96385074", read("96385074", BarcodeFormat.EAN_8))
        assertEquals("04610093675007", read("04610093675007", BarcodeFormat.ITF))
        assertNull(read("04610093675008", BarcodeFormat.ITF))
        assertNull(read("1234567890", BarcodeFormat.ITF))
    }

    @Test
    fun qrModeReadsNutritionLinkButNotOtherLinksOrProductMode() {
        val link = NutritionShareCodec.encode(NutritionSharePayload.Product(club.touchtech.openmemeband.protocol.nutrition.FoodProduct(0, "Творог", club.touchtech.openmemeband.protocol.nutrition.FoodFacts(club.touchtech.openmemeband.protocol.nutrition.Nutrients(100.0, 10.0, 5.0, 4.0)))))
        fun scan(text: String, qr: Boolean): String? {
            val matrix = MultiFormatWriter().encode(text, BarcodeFormat.QR_CODE, 600, 600)
            val bytes = ByteArray(matrix.width * matrix.height) { i -> if (matrix[i % matrix.width, i / matrix.width]) 0 else 0xff.toByte() }
            return LiveBarcodeDecoder(qr).decode(ByteBuffer.wrap(bytes), matrix.width, 1, 0, 0, matrix.width, matrix.height, 0)
        }
        assertEquals(link, scan(link, true))
        assertNull(scan(link, false))
        assertNull(scan("https://example.com", true))
    }

    @Test
    fun croppingSupportsNonUnitPixelStrideAndRejectsTruncatedPlane() {
        val input = ByteBuffer.wrap(byteArrayOf(99, 1, 99, 2, 99, 3, 99, 99, 99, 4, 99, 5, 99, 6, 99, 99))
        input.position(1)
        assertArrayEquals(byteArrayOf(2, 3, 5, 6), copyLuminance(input, 8, 2, 1, 0, 2, 2))
        assertEquals(1, input.position())
        assertNull(copyLuminance(input, 8, 2, 1, 0, 2, 3))
        assertNull(LiveBarcodeDecoder().decode(ByteBuffer.allocate(16), 4, 1, 0, 0, 4, 4, 0))
    }
}
