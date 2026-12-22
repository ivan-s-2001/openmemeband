package club.touchtech.openmemeband.health

import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class KitchenDeletionPolicyTest {
    @Test fun unusedObjectsCanBePhysicallyDeleted() {
        assertFalse(keepRecipeArchive(false))
        assertFalse(keepBatchArchive(100_000, 100_000, false, false))
    }

    @Test fun recipeWithAnyPreparedSnapshotMustBeArchived() {
        assertTrue(keepRecipeArchive(true))
    }

    @Test fun consumedOrLinkedBatchMustKeepHistoricalArchive() {
        assertTrue(keepBatchArchive(100_000, 99_999, false, false))
        assertTrue(keepBatchArchive(100_000, 100_000, true, false))
        assertTrue(keepBatchArchive(100_000, 100_000, false, true))
        assertTrue(keepBatchArchive(100_000, 0, true, true))
    }

    @Test fun invalidStockCannotBeTreatedAsUnused() {
        assertThrows(IllegalArgumentException::class.java) { keepBatchArchive(100, 101, false, false) }
    }
}
