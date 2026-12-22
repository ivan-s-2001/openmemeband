package club.touchtech.openmemeband.ui.today

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeGoalLayoutTest {
    @Test
    fun threeRingsFitSmallPhoneWithNormalFont() {
        assertFalse(shouldStackHomeGoals(3, 320f - 32f - 32f, 1f))
        assertFalse(shouldStackHomeGoals(3, 360f - 32f - 32f, 1f))
        assertTrue(shouldStackHomeGoals(3, 290f - 32f - 32f, 1f))
    }

    @Test
    fun largerTextUsesRowsBeforeClipping() {
        assertTrue(shouldStackHomeGoals(3, 360f - 32f - 32f, 1.3f))
        assertTrue(shouldStackHomeGoals(2, 360f - 32f - 32f, 1.5f))
        assertFalse(shouldStackHomeGoals(1, 200f, 1.5f))
    }
}
