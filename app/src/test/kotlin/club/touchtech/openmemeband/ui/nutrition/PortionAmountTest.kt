package club.touchtech.openmemeband.ui.nutrition

import club.touchtech.openmemeband.health.PortionMeasure
import club.touchtech.openmemeband.health.ProductPreferences
import club.touchtech.openmemeband.protocol.nutrition.BatchMass
import club.touchtech.openmemeband.protocol.nutrition.foodLookupDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PortionAmountTest {
    @Test fun configuredUnitsSurviveEditorStateAndKeepExactGrams() {
        val prefs = ProductPreferences(servingGrams = 120.0, glassGrams = 210.0, cupGrams = 185.0,
            tablespoonGrams = 13.4, teaspoonGrams = 4.2).withCustom("Мерная ложка", 32.5)
        assertEquals(prefs, decodeProductPreferences(encodeProductPreferences(prefs)))
        assertNull(decodeProductPreferences(listOf("broken")))
        assertEquals(185.0, PortionAmount("100").choose(PortionMeasure.CUP, prefs).grams(prefs)!!, 0.0)
        assertEquals(97.5, PortionAmount("3", PortionMeasure.CUSTOM).grams(prefs)!!, 0.0)
        assertEquals(32.5, PortionAmount("100").choose(PortionMeasure.CUSTOM, prefs).choose(PortionMeasure.GRAMS, prefs).grams(prefs)!!, 0.0)
    }

    @Test fun packageIsAQuickChoiceNotAConstraint() {
        val prefs = ProductPreferences(packageGrams = 350.0)
        val pack = PortionAmount("100").choose(PortionMeasure.PACKAGE, prefs)
        assertEquals("1", pack.text)
        assertEquals(350.0, pack.grams(prefs)!!, 0.0)
        val half = pack.edit("0,5")
        assertEquals(175.0, half.grams(prefs)!!, 0.0)
        val grams = pack.choose(PortionMeasure.GRAMS, prefs)
        assertEquals("350", grams.text)
        assertEquals(177.3, grams.edit("177,3").grams(prefs)!!, 0.0)
        // The user can type the number before or after selecting the unit.
        assertEquals(175.0, PortionAmount("100").edit("0,5").choose(PortionMeasure.PACKAGE, prefs).grams(prefs)!!, 0.0)
        assertEquals(0.5, half.choose(PortionMeasure.GRAMS, prefs).grams(prefs)!!, 0.0)
        assertNull(pack.edit("0").grams(prefs))
        assertNull(pack.edit("").grams(prefs))
        assertEquals("2", PortionAmount("100").edit("2").applyUnit(PortionMeasure.PIECE).text)
    }

    @Test fun volumeRequiresKnownDensityAndRetainsMassOnConversion() {
        val start = PortionAmount("123.456")
        val missing = ProductPreferences()
        assertEquals(start, start.choose(PortionMeasure.ML, missing))
        val prefs = ProductPreferences(gramsPerMl = 1.037)
        val volume = start.choose(PortionMeasure.ML, prefs)
        assertEquals(123.456, volume.grams(prefs)!!, 0.0)
        assertEquals(123.456, volume.choose(PortionMeasure.GRAMS, prefs).grams(prefs)!!, 0.0)
        assertEquals(103.7, volume.edit("100").grams(prefs)!!, 0.0)
    }

    @Test fun explicitTemporaryWeightOverridesLabelWithoutOverwritingSavedSettings() {
        val draft = foodLookupDraft(mapOf("product_name" to "Творог", "quantity" to "180 г",
            "serving_size" to "50 g"), emptyMap(), emptyList(), "ru")!!
        val saved = ProductPreferences(packageGrams = 200.0)
        val effective = portionPreferences(saved, draft, mapOf(PortionMeasure.PACKAGE to 250.0))
        assertEquals(250.0, effective.packageGrams)
        assertEquals(50.0, effective.servingGrams)
        assertEquals(200.0, saved.packageGrams)
        assertNull(saved.servingGrams)
        assertEquals(125.0, PortionAmount("0,5", PortionMeasure.PACKAGE).grams(effective))
    }

    @Test fun decimalQuantityDoesNotCreateInvalidStockMass() {
        val exact = PortionAmount("0.3", PortionMeasure.PIECE).grams(ProductPreferences(pieceGrams = 0.1))!!
        assertEquals(30L, BatchMass.units(exact))
    }
}
