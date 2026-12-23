package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.protocol.nutrition.DishExpiryState
import club.touchtech.openmemeband.protocol.nutrition.dishExpiryState
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DishExpiryTest {
    @Test fun userDateCrossesCalendarBoundaryWithoutSafetyInference() {
        val today = LocalDate.of(2026, 12, 31)
        assertNull(dishExpiryState(null, today))
        assertEquals(DishExpiryState.PASSED, dishExpiryState(today.minusDays(1), today))
        assertEquals(DishExpiryState.TODAY, dishExpiryState(today, today))
        assertEquals(DishExpiryState.TOMORROW, dishExpiryState(today.plusDays(1), today))
        assertEquals(DishExpiryState.LATER, dishExpiryState(today.plusDays(2), today))
        assertEquals(DishExpiryState.PASSED, dishExpiryState(today.plusDays(1), today.plusDays(2)))
    }
}
