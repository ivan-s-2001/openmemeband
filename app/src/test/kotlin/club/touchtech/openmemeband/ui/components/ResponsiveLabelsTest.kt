package club.touchtech.openmemeband.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ResponsiveLabelsTest {
    @Test fun shortLabelsStayNatural() {
        assertEquals(SegmentLayout.NATURAL, segmentLayout(320f, listOf(35f, 50f), false))
    }

    @Test fun threeRussianLabelsShareWidth() {
        assertEquals(SegmentLayout.EQUAL, segmentLayout(320f, listOf(67f, 74f, 28f), true))
    }

    @Test fun narrowScreensStackLongLabels() {
        assertEquals(SegmentLayout.STACKED, segmentLayout(260f, listOf(160f, 104f, 82f), true))
    }

    @Test fun largeAccessibleFontStacksRatherThanClips() {
        assertEquals(SegmentLayout.STACKED, segmentLayout(320f, listOf(255f, 145f), false))
    }

    @Test fun roomyScreenKeepsEqualSegments() {
        assertEquals(SegmentLayout.EQUAL, segmentLayout(480f, listOf(125f, 110f, 75f), true))
    }

    @Test fun noSegmentSplitsAnIndivisibleRussianWord() {
        assertEquals(SegmentLayout.STACKED, segmentLayout(288f, listOf(96f, 104f, 40f), true, listOf(96f, 104f, 40f)))
        assertEquals(SegmentLayout.EQUAL, segmentLayout(384f, listOf(96f, 104f, 40f), true, listOf(96f, 104f, 40f)))
    }
}
