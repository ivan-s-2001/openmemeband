package club.touchtech.openmemeband.training

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GymSearchIndexTest {
    private val squat = GymCatalog.get("squat")
    private val pull = GymCatalog.get("lat_pulldown")
    private val row = GymCatalog.get("seated_row")
    private val index = GymSearchIndex(listOf(squat to "Приседания", pull to "Тяга верхнего блока", row to "Горизонтальная тяга"))

    @Test fun recentPrefixAndTypoSearchPreserveRankingAndLimit() = runBlocking {
        assertEquals(row, index.matches("", listOf(row.id), 1).single().first)
        assertEquals(pull, index.matches("тяга верх", emptyList(), 1).single().first)
        assertEquals(squat, index.matches("приседнния", emptyList(), 1).single().first)
        assertTrue(index.matches("незнакомое упражнение", emptyList(), 5).isEmpty())
    }

    @Test fun supersededQueryIsCooperativelyCancelled() = runBlocking {
        val cancelled = Job().apply { cancel() }
        var observed = false
        try {
            withContext(cancelled) { index.matches("тяга", emptyList(), 5) }
        } catch (_: CancellationException) {
            observed = true
        }
        assertTrue(observed)
        assertEquals(row, index.matches("горизонтальная", emptyList(), 1).single().first)
    }
}
