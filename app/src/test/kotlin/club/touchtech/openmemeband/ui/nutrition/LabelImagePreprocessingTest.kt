package club.touchtech.openmemeband.ui.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelImagePreprocessingTest {
    @Test
    fun tinyLowContrastDarkLabelInvertsAndExpandsWithoutMutatingSource() {
        val input = IntArray(30 * 20) { 0xff303030.toInt() }
        for (y in 5 until 15) for (x in 12 until 18) input[y * 30 + x] = 0xffaaaaaa.toInt()
        val before = input.copyOf()
        val result = prepareLabelRaster(30, 20, input)
        assertEquals(90, result.width)
        assertEquals(60, result.height)
        assertTrue(input.contentEquals(before))
        assertTrue((result.pixels[0] and 255) > 200)
        assertTrue((result.pixels[30 * result.width + 45] and 255) < 20)
        assertTrue(result.pixels.all { (it shr 24) == -1 })
    }

    @Test
    fun uniformImageAndNarrowImageAreSafe() {
        val uniform = prepareLabelRaster(1, 1, intArrayOf(-1), adaptive = true)
        assertEquals(9, uniform.pixels.size)
        assertTrue(uniform.pixels.all { it == -1 })
        val narrow = prepareLabelRaster(1, 1800, IntArray(1800) { -1 })
        assertEquals(1800, narrow.pixels.size)
    }

    @Test
    fun adaptiveThresholdUsesBoundedRasterAndMaintainsDarkStroke() {
        val input = IntArray(120 * 80) { i ->
            val x = i % 120
            val v = if (x in 50..55) 60 else 125 + x
            0xff000000.toInt() or (v shl 16) or (v shl 8) or v
        }
        val result = prepareLabelRaster(120, 80, input, adaptive = true)
        assertTrue(result.pixels.all { it == -1 || it == 0xff000000.toInt() })
        assertEquals(0xff000000.toInt(), result.pixels[120 * result.width + 158])
        assertEquals(360 * 240, result.pixels.size)
    }
}
