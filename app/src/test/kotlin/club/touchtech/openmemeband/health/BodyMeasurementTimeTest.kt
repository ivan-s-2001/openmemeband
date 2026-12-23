package club.touchtech.openmemeband.health

import org.junit.Assert.assertEquals
import org.junit.Test

class BodyMeasurementTimeTest {
    @Test fun latestAndDayQueriesExcludeFutureIncludingSameDayFuture() {
        assertEquals(BodyQueryBound(1001, null), bodyQueryBound(Long.MAX_VALUE, null, 1000, false))
        assertEquals(BodyQueryBound(1001, null), bodyQueryBound(3000, 17, 1000, false))
        assertEquals(BodyQueryBound(1000, 10), bodyQueryBound(1000, 10, 1000, false))
        assertEquals(BodyQueryBound(900, null), bodyQueryBound(900, null, 1000, false))
    }

    @Test fun onlyExplicitCorrectionHistoryCanPageFutureRows() {
        assertEquals(BodyQueryBound(Long.MAX_VALUE, null), bodyQueryBound(Long.MAX_VALUE, null, 1000, true))
        assertEquals(BodyQueryBound(3000, 17), bodyQueryBound(3000, 17, 1000, true))
    }
}
