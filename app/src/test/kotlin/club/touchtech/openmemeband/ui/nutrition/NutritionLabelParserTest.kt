package club.touchtech.openmemeband.ui.nutrition

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class NutritionLabelParserTest {
    @Test
    fun russianPer100AndDecimalCommaPreferExplicitKcal() {
        val label = parseNutritionLabel("""
            Пищевая ценность на 100 г
            Энергетическая ценность 900 кДж / 215 ккал
            Белки 12,5 г
            Жиры 10,2 г
            Углеводы 18,9 г
        """.trimIndent())
        assertEquals(LabelBasis.PER_100_GRAMS, label.basis)
        assertEquals(LabelValues(215.0, 12.5, 10.2, 18.9), label.values)
        assertEquals(label.values, label.values.per100(label.basis, null))
    }

    @Test
    fun englishServingAndPercentDailyValueScaleOnlyWithServingWeight() {
        val label = parseNutritionLabel("""
            Nutrition Facts per serving
            Serving size 50 g
            Calories 125
            Total Fat 5 g 7%
            Saturated Fat 2 g
            Total Carbohydrate 10 g 4%
            Protein 10 g
        """.trimIndent())
        assertEquals(LabelBasis.PER_SERVING, label.basis)
        assertEquals(50.0, requireNotNull(label.servingGrams), 0.001)
        assertEquals(LabelValues(125.0, 10.0, 5.0, 10.0, saturatedFat = 2.0), label.values)
        assertNull(label.values.per100(label.basis, null))
        assertEquals(LabelValues(250.0, 20.0, 10.0, 20.0, saturatedFat = 4.0), label.values.per100(label.basis, label.servingGrams))
    }

    @Test
    fun kilojoulesConvertButMissingOrAmbiguousMacrosStayUnknown() {
        val label = parseNutritionLabel("На 100 г\nЭнергия 418,4 кДж\nБелки 5 г\nЖиры <1 г\nУглеводы 6 г 12 г")
        assertEquals(LabelValues(100.0, 5.0, null, null), label.values)
        assertNull(parseNutritionLabel("на 100 г\nЭнергетическая ценность 180").values.kcal)
        assertNull(parseNutritionLabel("на 100 г\nБелки 2 г\nБелки 5 г").values.protein)
        assertEquals(0.0, parseNutritionLabel("на 100 г\nЖиры 0 г").values.fat)
    }

    @Test
    fun multipleColumnsAndUnspecifiedBasisNeverAutomaticallyNormalize() {
        val multiple = parseNutritionLabel("Пищевая ценность на 100 г / на порцию\nБелки 12 г 6 г")
        assertEquals(LabelBasis.MULTIPLE, multiple.basis)
        assertFalse(multiple.values.hasValue)
        assertNull(multiple.values.per100(multiple.basis, 50.0))
        val unknown = parseNutritionLabel("Energy 100 kcal\nProtein 5 g")
        assertEquals(LabelBasis.UNSPECIFIED, unknown.basis)
        assertNull(unknown.values.per100(unknown.basis, null))
    }

    @Test
    fun invalidConversionAndPartialValues() {
        assertNull(LabelValues(kcal = 200.0).per100(LabelBasis.PER_SERVING, 0.0))
        assertNull(LabelValues(fat = 60.0, protein = 41.0).per100(LabelBasis.PER_100_GRAMS, null))
        assertNull(LabelValues(kcal = Double.NaN).per100(LabelBasis.PER_100_GRAMS, null))
        assertNull(LabelValues(kcal = 1100.0).per100(LabelBasis.PER_100_GRAMS, null))
        assertEquals(LabelValues(protein = 10.0), LabelValues(protein = 2.5).per100(LabelBasis.PER_SERVING, 25.0))
    }

    @Test
    fun signedGroupedAndMilligramValuesNeverBecomePositiveSuffixes() {
        val label = parseNutritionLabel("На порцию\nПорция 500 г\nЭнергия 1 200 ккал\nБелки −5 г\nЖиры 500 мг\nУглеводы 10 г\nСоль -2 г")
        assertEquals(1200.0, label.values.kcal)
        assertNull(label.values.protein)
        assertEquals(0.5, label.values.fat)
        assertNull(label.values.salt)
        assertEquals(240.0, label.values.per100(label.basis, label.servingGrams)?.kcal)
        assertNull(parseNutritionLabel("Энергия -120 ккал").values.kcal)
        assertNull(parseNutritionLabel("Белки 5 кг").values.protein)
        assertNull(parseNutritionLabel("Углеводы - 5 г").values.carbs)
        assertEquals(0.1, parseNutritionLabel("Соль 100 мг").values.salt)
        assertEquals(1200.0, parseNutritionLabel("Energy 1\u202F200 kcal").values.kcal)
    }

    @Test
    fun inconsistentExtraAmountsAreNotNormalized() {
        assertNull(LabelValues(fat = 3.0, saturatedFat = 12.0).per100(LabelBasis.PER_100_GRAMS, null))
        assertNull(LabelValues(carbs = 10.0, sugars = 20.0).per100(LabelBasis.PER_100_GRAMS, null))
        assertEquals(LabelValues(carbs = 10.0, sugars = 10.1), LabelValues(carbs = 10.0, sugars = 10.1).per100(LabelBasis.PER_100_GRAMS, null))
    }

    @Test
    fun printedHeadingsAndGenitiveNutrientsAreRecognized() {
        val r = parseNutritionLabel("Пищевая ценность 100 г продукта:\nбелка 3,0 г; жира 2,5 г; углеводов 4,7 г\n53 ккал")
        assertEquals(LabelBasis.PER_100_GRAMS, r.basis)
        assertEquals(LabelValues(53.0, 3.0, 2.5, 4.7), r.values)
        assertEquals(LabelBasis.UNSPECIFIED, parseNutritionLabel("масса белков 100 г").basis)
        val serving = parseNutritionLabel("Nutrition Facts\nServing size 7 pcs (40g)\nCalories 220")
        assertEquals(LabelBasis.PER_SERVING, serving.basis)
        assertEquals(40.0, serving.servingGrams)
    }

    @Test
    fun brokenNumbersAndVolumeBasisDoNotBecomeGrams() {
        assertNull(parseNutritionLabel("Калорийность 409 5 ккал").values.kcal)
        assertNull(parseNutritionLabel("Белки 12 5 г").values.protein)
        val volume = parseNutritionLabel("Пищевая ценность на 100 мл\nБелки 3 г\n39 ккал")
        assertEquals(LabelBasis.PER_100_MILLILITERS, volume.basis)
        assertFalse(volume.values.hasValue)
        assertNull(LabelValues(kcal = 39.0).per100(volume.basis, null))
    }

    @Test
    fun complementaryPassesMergeButDisagreementStaysBlank() {
        val combined = mergeLabelPasses(listOf("На 100 г\nБелки 12 г\nЖиры 8 г", "На 100 г\nБелки 13 г\nУглеводы 20 г"))
        assertEquals(LabelBasis.PER_100_GRAMS, combined.reading.basis)
        assertEquals(LabelValues(fat = 8.0, carbs = 20.0), combined.reading.values)
        assertEquals(1, combined.conflicts)
        val conflictingBasis = mergeLabelPasses(listOf("На 100 г\nБелки 12 г", "На порцию\nБелки 12 г"))
        assertEquals(LabelBasis.MULTIPLE, conflictingBasis.reading.basis)
        assertFalse(conflictingBasis.reading.values.hasValue)
        val volume = mergeLabelPasses(listOf("На 100 мл\nБелки 3 г", "Белки 3 г"))
        assertEquals(LabelBasis.PER_100_MILLILITERS, volume.reading.basis)
        assertFalse(volume.reading.values.hasValue)
    }

    @Test
    fun optionalDecimalsFromOnlyOneProcessedPassAreNotSuggested() {
        val reading = mergeLabelPasses(listOf("На 100 г", "Соль 22 г", "Соль 0,22 г"))
        assertNull(reading.reading.values.salt)
        assertNull(mergeLabelPasses(listOf("", "Соль 22 г")).reading.values.salt)
        assertEquals(0.22, mergeLabelPasses(listOf("", "Соль 0,22 г", "Соль 0,22 г")).reading.values.salt)
    }
}
