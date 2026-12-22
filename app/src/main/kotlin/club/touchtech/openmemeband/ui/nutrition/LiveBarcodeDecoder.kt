package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.family.FamilyInvite
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.oned.UPCEReader
import java.nio.ByteBuffer

/** An offline product-code reader; one instance is confined to the camera's analyzer thread. */
internal class LiveBarcodeDecoder(private val qrMode: Boolean = false) {
    private val reader = MultiFormatReader().apply {
        setHints(mapOf(
            DecodeHintType.POSSIBLE_FORMATS to if (qrMode) listOf(BarcodeFormat.QR_CODE) else listOf(BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E, BarcodeFormat.ITF),
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.ALLOWED_LENGTHS to intArrayOf(14),
        ))
    }

    /** Use the cropped Y plane directly instead of creating RGB bitmaps for each frame. */
    fun decode(plane: ByteBuffer, rowStride: Int, pixelStride: Int, left: Int, top: Int,
        width: Int, height: Int, rotation: Int): String? {
        val pixels = copyLuminance(plane, rowStride, pixelStride, left, top, width, height) ?: return null
        val source = PlanarYUVLuminanceSource(pixels, width, height, 0, 0, width, height, false)

        // A 180° change is handled by ZXing's reverse scanlines. The other axis is
        // needed for portrait sensors and barcodes printed vertically on a package.
        fun readRotated(): String? {
            val rotated = ByteArray(pixels.size)
            for (y in 0 until height) {
                for (x in 0 until width) rotated[x * height + height - 1 - y] = pixels[y * width + x]
            }
            return read(PlanarYUVLuminanceSource(rotated, height, width, 0, 0, height, width, false))
        }
        return if (rotation % 180 == 90) readRotated() ?: read(source) else read(source) ?: readRotated()
    }

    private fun read(source: PlanarYUVLuminanceSource): String? {
        return try {
            val result = reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))
            if (qrMode) return result.text.takeIf { NutritionShareCodec.recognizes(it) || runCatching { FamilyInvite.parse(it) }.isSuccess }
            val code = if (result.barcodeFormat == BarcodeFormat.UPC_E) expandUpce(result.text) else result.text
            // ITF can encode arbitrary numbers: only a valid GTIN-14 is a product code.
            code?.takeIf(::isProductGtin)
        } catch (_: NotFoundException) {
            null
        } finally {
            reader.reset()
        }
    }
}

/** Camera rows may include trailing padding. Never read or modify the original buffer cursor. */
internal fun copyLuminance(plane: ByteBuffer, rowStride: Int, pixelStride: Int, left: Int, top: Int,
    width: Int, height: Int): ByteArray? {
    if (rowStride <= 0 || pixelStride <= 0 || left < 0 || top < 0 || width <= 0 || height <= 0) return null
    val input = plane.duplicate()
    val origin = input.position().toLong() + top.toLong() * rowStride + left.toLong() * pixelStride
    val last = origin + (height - 1L) * rowStride + (width - 1L) * pixelStride
    val count = width.toLong() * height
    if (origin < input.position() || last >= input.limit() || count > Int.MAX_VALUE || (left.toLong() + width - 1) * pixelStride >= rowStride) return null
    val result = ByteArray(count.toInt())
    for (row in 0 until height) {
        val start = (origin + row.toLong() * rowStride).toInt()
        if (pixelStride == 1) {
            input.position(start)
            input.get(result, row * width, width)
        } else {
            for (col in 0 until width) result[row * width + col] = input.get(start + col * pixelStride)
        }
    }
    return result
}

internal fun expandUpce(code: String): String? = runCatching { UPCEReader.convertUPCEtoUPCA(code) }.getOrNull()

internal fun isProductGtin(code: String): Boolean {
    if (code.length !in setOf(8, 12, 13, 14) || !code.all { it in '0'..'9' }) return false
    val sum = code.reversed().mapIndexed { index, char -> (char - '0') * if (index % 2 == 0) 1 else 3 }.sum()
    return sum % 10 == 0
}
