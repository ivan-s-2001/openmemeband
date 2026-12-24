package club.touchtech.openmemeband.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveCardLayoutTest {
    @Test fun equalCardColumnsRespectActualContentWidthAndTextScale() {
        // 16dp page margins and 16dp card padding each side.
        for (window in listOf(320f, 360f, 400f)) {
            val width = window - 64f
            for (scale in listOf(1f, 1.15f, 1.3f, 1.5f)) {
                val columns = adaptiveCardColumns(width, 100f, scale, 8f, 3)
                assertTrue(columns in 1..3)
                if (columns > 1) assertTrue((width - (columns - 1) * 8f) / columns >= 100f * scale)
            }
        }
        assertEquals(2, adaptiveCardColumns(256f, 100f, 1f, 8f, 3))
        assertEquals(1, adaptiveCardColumns(256f, 100f, 1.5f, 8f, 3))
        assertEquals(3, adaptiveCardColumns(336f, 100f, 1f, 8f, 3))
    }

    @Test fun longActionStacksInsteadOfCrushingRussianTitle() {
        // Narrow page with icon, gap and a long membership action.
        assertTrue(shouldStackListAction(256f, 52f, 144f, 120f, 60f))
        assertFalse(shouldStackListAction(336f, 52f, 100f, 120f, 60f))
        assertTrue(shouldStackListAction(336f, 52f, 120f, 180f, 60f))
        // Chevron and simple icon actions keep their normal place.
        assertFalse(shouldStackListAction(256f, 52f, 36f, 180f, 60f))
    }

    @Test fun sevenRepeatDaysNeverSqueezeTheLastDay() {
        assertEquals(7, repeatDayColumns(360f))
        assertEquals(4, repeatDayColumns(288f))
        assertEquals(4, repeatDayColumns(270f, 64f))
        assertEquals(3, repeatDayColumns(200f, 64f))
        assertEquals(1, repeatDayColumns(90f))
        for (width in 180..480) {
            for (cell in listOf(48f, 64f)) {
                val count = repeatDayColumns(width.toFloat(), cell)
                assertTrue(count * cell + (count - 1) * 4 <= width)
            }
        }
    }

    @Test fun measuredStepperRetainsBothActionsAndItsLabel() {
        assertTrue(shouldStackListAction(256f, 0f, 180f, 120f, 60f))
        assertTrue(shouldStackListAction(300f, 56f, 144f, 120f, 60f))
        assertFalse(shouldStackListAction(390f, 56f, 144f, 120f, 60f))
    }
}
