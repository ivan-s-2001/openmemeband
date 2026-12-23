package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.health.ManualShoppingItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ManualShoppingTest {
    @Test fun freeTextAndOptionalQuantityRemainExactlyAsEntered() {
        val note = requireNotNull(ManualShoppingItem.fromInput(0, " Молоко ", " 2 пачки "))
        assertEquals("Молоко", note.name)
        assertEquals("2 пачки", note.amount)
        assertNull(ManualShoppingItem.fromInput(0, "Хлеб", "")!!.amount)
        assertEquals("по вкусу", ManualShoppingItem.fromInput(0, "Соль", "по вкусу")!!.amount)
    }

    @Test fun invalidEmptyTooLongAndControlCharactersAreRejected() {
        assertNull(ManualShoppingItem.fromInput(0, " ", "2"))
        assertNull(ManualShoppingItem.fromInput(0, "x".repeat(121), ""))
        assertNull(ManualShoppingItem.fromInput(0, "Хлеб", "x".repeat(121)))
        assertNull(ManualShoppingItem.fromInput(0, "Хле\nб", ""))
        assertNull(ManualShoppingItem.fromInput(-1, "Хлеб", ""))
    }

    @Test fun exactDuplicateNormalizationNeverInterpretsQuantities() {
        val a = requireNotNull(ManualShoppingItem.fromInput(0, "Куриное   филе", "2 пачки"))
        val b = requireNotNull(ManualShoppingItem.fromInput(0, "куриное филе", "2  ПАЧКИ"))
        val c = requireNotNull(ManualShoppingItem.fromInput(0, "куриное филе", "3 пачки"))
        assertEquals(a.nameKey, b.nameKey)
        assertEquals(a.amountKey, b.amountKey)
        assertNotEquals(a.amountKey, c.amountKey)
    }
}
