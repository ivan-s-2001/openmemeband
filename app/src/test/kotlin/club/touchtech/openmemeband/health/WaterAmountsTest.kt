package club.touchtech.openmemeband.health

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WaterAmountsTest {
    @Test fun customAmountsStayExact() {
        assertEquals(333, waterTotalAfterChange(0, 333))
        assertEquals(216, waterTotalAfterChange(333, -117))
        assertEquals(0, waterTotalAfterChange(216, -216))
    }

    @Test fun impossibleAmountsAreRejected() {
        assertNull(waterTotalAfterChange(100, -101))
        assertNull(waterTotalAfterChange(MAX_WATER_ML, 1))
        assertNull(waterTotalAfterChange(0, 0))
        assertNull(waterTotalAfterChange(10, Int.MAX_VALUE))
    }

    @Test fun correctionIsAnAbsoluteTotalAndRejectsStaleEdits() {
        assertEquals(117, waterTotalAfterCorrection(333, 333, 117))
        assertEquals(0, waterTotalAfterCorrection(333, 333, 0))
        assertNull(waterTotalAfterCorrection(583, 333, 117))
        assertNull(waterTotalAfterCorrection(333, 333, -1))
        assertNull(waterTotalAfterCorrection(333, 333, MAX_WATER_ML + 1))
        assertNull(waterTotalAfterCorrection(333, 333, 333))
    }

    @Test fun entryCorrectionPreservesOtherAmounts() {
        assertEquals(750, waterTotalAfterEntryEdit(500, 250, 500))
        assertEquals(250, waterTotalAfterEntryEdit(500, 250, 0))
        assertEquals(0, waterTotalAfterEntryEdit(333, 333, 0))
        assertNull(waterTotalAfterEntryEdit(100, 101, 0))
        assertNull(waterTotalAfterEntryEdit(MAX_WATER_ML, 250, 251))
        assertNull(waterTotalAfterEntryEdit(500, 250, 250))
        assertNull(waterTotalAfterEntryEdit(500, 250, -1))
        assertNull(waterTotalAfterEntryEdit(500, 0, 100))
    }
}
