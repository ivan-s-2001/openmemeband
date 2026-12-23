package club.touchtech.openmemeband.ui.workouts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnatomyFitTest {
    @Test
    fun measuredBoundsFitAndInvertOnNarrowAndWideScreens() {
        val assets = listOf(
            AnatomyBounds(200.3f, 69.46f, 820.24f, 1419.92f),
            AnatomyBounds(209.85f, 64.28f, 812.03f, 1443.52f),
            AnatomyBounds(246.18f, 43.91f, 773.5f, 1421.61f),
            AnatomyBounds(221.81f, 39.3f, 792.37f, 1522.34f),
            AnatomyBounds(4.66f, 2.35f, 994.98f, 1955f),
            AnatomyBounds(4.37f, .94f, 995.63f, 2191.48f),
        )
        for (bounds in assets) for (width in listOf(88f, 120f, 180f, 230f)) {
            val fit = bounds.padded().fit(width, 238f)!!
            val x1 = bounds.left * fit.scale + fit.x
            val x2 = bounds.right * fit.scale + fit.x
            val y1 = bounds.top * fit.scale + fit.y
            val y2 = bounds.bottom * fit.scale + fit.y
            assertTrue(x1 > 0 && x2 < width && y1 > 0 && y2 < 238f)
            assertEquals(bounds.left, fit.originalX(x1), .001f)
            assertEquals(bounds.bottom, fit.originalY(y2), .001f)
        }
    }

    @Test
    fun collapsedCanvasNeverDividesByZero() {
        assertNull(AnatomyBounds(1f, 1f, 1f, 2f).fit(100f, 200f))
        assertNull(AnatomyBounds(1f, 1f, 2f, 2f).fit(0f, 200f))
    }
}
