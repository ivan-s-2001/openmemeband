package club.touchtech.openmemeband.ui.nutrition

import kotlin.math.roundToInt

internal data class LabelRaster(val width: Int, val height: Int, val pixels: IntArray)

/** Small, bounded, deterministic raster operations. No image is persisted or sent anywhere. */
internal fun prepareLabelRaster(width: Int, height: Int, pixels: IntArray, adaptive: Boolean = false): LabelRaster {
    require(width > 0 && height > 0 && width <= 1800 && height <= 1800 && pixels.size == width * height)
    val histogram = IntArray(256)
    val gray = ByteArray(pixels.size)
    for (i in pixels.indices) {
        val p = pixels[i]
        val v = (77 * (p shr 16 and 255) + 150 * (p shr 8 and 255) + 29 * (p and 255)) shr 8
        gray[i] = v.toByte()
        histogram[v]++
    }
    fun percentile(percent: Int): Int {
        val target = (gray.size.toLong() * percent / 100).coerceAtLeast(1)
        var cumulative = 0L
        for (i in histogram.indices) {
            cumulative += histogram[i]
            if (cumulative >= target) return i
        }
        return 255
    }
    val low = percentile(1)
    val high = percentile(99)
    val inverted = percentile(50) < 110
    for (i in gray.indices) {
        val v = gray[i].toInt() and 255
        val normalized = if (high - low > 10) ((v - low) * 255 / (high - low)).coerceIn(0, 255) else v
        gray[i] = (if (inverted) 255 - normalized else normalized).toByte()
    }
    val scale = (1500f / maxOf(width, height)).coerceIn(1f, 3f)
    val w = (width * scale).roundToInt().coerceAtLeast(1)
    val h = (height * scale).roundToInt().coerceAtLeast(1)
    val resized = if (w == width && h == height) gray else ByteArray(w * h)
    if (resized !== gray) {
        for (y in 0 until h) {
            val sy = (((y + 0.5f) * height / h) - 0.5f).coerceIn(0f, (height - 1).toFloat())
            val y0 = sy.toInt()
            val y1 = minOf(y0 + 1, height - 1)
            val dy = sy - y0
            for (x in 0 until w) {
                val sx = (((x + 0.5f) * width / w) - 0.5f).coerceIn(0f, (width - 1).toFloat())
                val x0 = sx.toInt()
                val x1 = minOf(x0 + 1, width - 1)
                val dx = sx - x0
                val upper = (gray[y0 * width + x0].toInt() and 255) * (1f - dx) + (gray[y0 * width + x1].toInt() and 255) * dx
                val lower = (gray[y1 * width + x0].toInt() and 255) * (1f - dx) + (gray[y1 * width + x1].toInt() and 255) * dx
                resized[y * w + x] = (upper * (1f - dy) + lower * dy).roundToInt().toByte()
            }
        }
    }
    fun color(v: Int) = -0x1000000 or (v shl 16) or (v shl 8) or v
    val output = IntArray(w * h)
    if (adaptive) {
        // Summed-area table: maximum 1800²*255 < Int.MAX_VALUE.
        val stride = w + 1
        val integral = IntArray(stride * (h + 1))
        for (y in 1..h) {
            var row = 0
            for (x in 1..w) {
                row += resized[(y - 1) * w + x - 1].toInt() and 255
                integral[y * stride + x] = integral[(y - 1) * stride + x] + row
            }
        }
        val radius = (minOf(w, h) / 18).coerceIn(10, 28)
        for (y in 0 until h) {
            val top = maxOf(0, y - radius)
            val bottom = minOf(h, y + radius + 1)
            for (x in 0 until w) {
                val left = maxOf(0, x - radius)
                val right = minOf(w, x + radius + 1)
                val sum = integral[bottom * stride + right] - integral[top * stride + right] -
                    integral[bottom * stride + left] + integral[top * stride + left]
                val average = sum / ((right - left) * (bottom - top))
                val v = resized[y * w + x].toInt() and 255
                output[y * w + x] = if (v < average - 10) -0x1000000 else -1
            }
        }
    } else {
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val v = resized[i].toInt() and 255
                val sharp = if (x == 0 || y == 0 || x == w - 1 || y == h - 1) v else {
                    val neighbors = (resized[i - 1].toInt() and 255) + (resized[i + 1].toInt() and 255) +
                        (resized[i - w].toInt() and 255) + (resized[i + w].toInt() and 255)
                    (v + (4 * v - neighbors) / 5).coerceIn(0, 255)
                }
                output[i] = color(sharp)
            }
        }
    }
    return LabelRaster(w, h, output)
}
