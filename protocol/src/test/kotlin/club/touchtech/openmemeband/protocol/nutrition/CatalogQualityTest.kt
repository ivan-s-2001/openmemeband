package club.touchtech.openmemeband.protocol.nutrition

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CatalogQualityTest {
    private val dairy = CatalogFoodDraft("Творог 5%", "4610093675007", "Бренд", 121.0, 17.0, 5.0, 2.0, false)

    @Test
    fun obviousContradictionsRequireUserReviewNotCalorieRecalculation() {
        val impossible = dairy.copy(kcal = 80.0, protein = 10.0, fat = 35.0)
        assertEquals(CatalogQualityIssue.ENERGY_MISMATCH, catalogQualityIssue(impossible))
        assertEquals(80.0, impossible.kcal)
        assertNull(impossible.asRecipeEstimate())
        val excessive = dairy.copy(kcal = 500.0, fat = 60.0, protein = 50.0)
        assertEquals(CatalogQualityIssue.MACRO_MASS, catalogQualityIssue(excessive))
        assertNull(excessive.asRecipeEstimate())
        assertNull(catalogQualityIssue(dairy))
        assertEquals(121.0, dairy.asRecipeEstimate()?.facts?.per100?.kcal)
    }

    @Test
    fun fiberPolyolsAlcoholAndRoundingDoNotTriggerFalseAlarms() {
        assertNull(catalogQualityIssue(Nutrients(30.0, 0.0, 0.0, 30.0),
            CatalogEnergyContext(polyolsGrams = 25.0, fiberGrams = 2.0)))
        assertNull(catalogQualityIssue(Nutrients(200.0, 4.0, 2.0, 65.0),
            CatalogEnergyContext(polyolsGrams = 20.0, fiberGrams = 35.0)))
        assertNull(catalogQualityIssue(Nutrients(220.0, 0.0, 0.0, 0.0),
            CatalogEnergyContext(possibleAlcohol = true)))
        assertNull(catalogQualityIssue(Nutrients(89.0, 5.0, 5.5, 6.0)))
        assertNull(catalogQualityIssue(Nutrients(520.0, 7.0, 30.3, 60.0)))
        // Some labels include fiber in carbohydrate; where metadata is missing, stay conservative.
        assertNull(catalogQualityIssue(Nutrients(90.0, 3.0, 1.0, 45.0)))
    }

    @Test
    fun knownEnergyUnitsCanDisagreeWithoutOverwritingLabel() {
        val draft = foodLookupDraft(mapOf("product_name" to "Продукт"),
            mapOf("energy-kcal_100g" to 121.0, "energy-kj_100g" to 1210.0,
                "proteins_100g" to 17.0, "fat_100g" to 5.0, "carbohydrates_100g" to 2.0),
            emptyList(), "ru")!!
        assertEquals(121.0, draft.kcal)
        assertEquals(CatalogQualityIssue.ENERGY_MISMATCH, catalogQualityIssue(draft))
    }

    @Test
    fun barcodeDuplicatesRemainOneRecordButConflictingLabelsRequireReview() {
        val other = dairy.copy(barcode = "04610093675007", kcal = 160.0, fat = 9.0)
        val merged = mergeFoodCatalogs("4610093675007", "ru", listOf(dairy, other))
        assertEquals(1, merged.size)
        val row = merged.single()
        assertTrue(row.conflictingNutrition)
        assertEquals(CatalogQualityIssue.CONFLICTING_RECORDS, catalogQualityIssue(row))
        assertNull(row.asRecipeEstimate())
        assertTrue((row.kcal == dairy.kcal && row.fat == dairy.fat) || (row.kcal == other.kcal && row.fat == other.fat))
        val rounded = dairy.copy(kcal = 122.0, fat = 5.1)
        assertFalse(mergeFoodCatalogs("4610093675007", "ru", listOf(dairy, rounded)).single().conflictingNutrition)
    }

    @Test
    fun separateBrandBarcodeNutritionAndPreparationVariantsAreNotCollapsed() {
        val plain = dairy.copy(barcode = null, sourceId = null, name = "Кефир 2,5 %")
        val duplicate = plain.copy(name = "КЕФИР 2.5%")
        val distinctBrands = plain.copy(brand = "Другой бренд")
        val lowerFat = plain.copy(name = "Кефир 1%")
        val differentFacts = plain.copy(fat = 1.0)
        val sameNameDifferentPreparation = plain.copy(preparation = FoodPreparation.COOKED)
        val separateCode1 = plain.copy(barcode = "4610093675007")
        val separateCode2 = plain.copy(barcode = "4607016243276")
        val rows = mergeFoodCatalogs("кефир", "ru", listOf(plain, duplicate, distinctBrands,
            lowerFat, differentFacts, sameNameDifferentPreparation, separateCode1, separateCode2))
        assertEquals(6, rows.size)
        assertTrue(rows.any { it.barcode == separateCode1.barcode })
        assertTrue(rows.any { it.barcode == separateCode2.barcode })
        assertTrue(rows.any { it.preparation == FoodPreparation.COOKED })
    }

    @Test
    fun preparationComesFromExplicitNamesOrTagsNotFromFoodOrPackagingGuess() {
        assertEquals(FoodPreparation.RAW, foodPreparation("Гречка сырая"))
        assertEquals(FoodPreparation.COOKED, foodPreparation("Филе варёное"))
        assertEquals(FoodPreparation.COOKED, foodPreparation("Rice", listOf("en:cooked-rice")))
        assertNull(foodPreparation("Рис"))
        assertNull(foodPreparation("Готовая смесь"))
        assertNull(foodPreparation("Сыр"))
        assertNull(foodPreparation("Варенье"))
        assertNull(foodPreparation("Сухое молоко"))
        assertEquals(FoodPreparation.RAW, foodPreparation("Гречка сухая"))
        assertNull(foodPreparation("Сырой или варёный"))
        assertEquals(FoodPreparation.RAW, foodPreparation("Uncooked rice"))
    }

    @Test
    fun exactNameOutranksBrandOnlyAndWordBoundaryPreventsCandyMatches() {
        val exact = dairy.copy(name = "Рис", brand = "А")
        val maker = dairy.copy(name = "Ирис", brand = "Рис", barcode = "4607016243276")
        val candy = dairy.copy(name = "Ирис молочный", brand = "А")
        assertEquals(listOf(exact, maker), searchReferenceFoods(listOf(exact, candy, maker), "рис"))
        assertEquals(exact, mergeFoodCatalogs("рис", "ru", listOf(maker, exact)).first())
    }

    @Test
    fun localEditsHavePriorityButNoFuzzyBarcodeOrGuessingFromSimilarNames() {
        val manuallyEdited = FoodProduct(5, dairy.name, FoodFacts(Nutrients(133.0, 18.0, 5.0, 2.0)),
            "04610093675007", brand = dairy.brand)
        assertEquals(manuallyEdited, matchingSavedCatalogProduct(listOf(manuallyEdited), dairy))
        val distinct = manuallyEdited.copy(barcode = "4607016243276")
        assertNull(matchingSavedCatalogProduct(listOf(distinct), dairy))
        val generic = dairy.copy(barcode = null, sourceId = null)
        val saved = manuallyEdited.copy(barcode = null, facts = FoodFacts(Nutrients(121.0, 17.0, 5.0, 2.0)))
        assertEquals(saved, matchingSavedCatalogProduct(listOf(saved), generic))
        assertNull(matchingSavedCatalogProduct(listOf(saved, saved.copy(id = 6L)), generic))
        assertNull(matchingSavedCatalogProduct(listOf(saved.copy(name = "Творог 9%")), generic))
    }

    @Test
    fun savedRecentsRetainTheirOrderAndSearchRanksExactOnlyBarcode() {
        val facts = FoodFacts(Nutrients(121.0, 17.0, 5.0, 2.0))
        val exact = FoodProduct(1, "Творог", facts, "4610093675007")
        val variant = FoodProduct(2, "Творог 5%", facts, "4607016243276")
        assertEquals(listOf(variant, exact), rankSavedCatalogMatches(listOf(variant, exact), ""))
        assertEquals(listOf(exact, variant), rankSavedCatalogMatches(listOf(variant, exact), "творог"))
        assertEquals(listOf(exact), rankSavedCatalogMatches(listOf(variant, exact), "04610093675007"))
        assertEquals(listOf(variant), rankSavedCatalogMatches(listOf(variant, exact), "5"))
        assertTrue(rankSavedCatalogMatches(listOf(variant, exact), "4610093675008").isEmpty())
    }

    @Test
    fun suspiciousOrConflictingGenericReferenceNeverAutomaticallyEstimatesRecipe() {
        val generic = dairy.copy(barcode = null, brand = null, sourceId = null)
        assertEquals(121.0, exactRecipeReference(listOf(generic), generic.name)?.facts?.per100?.kcal)
        assertNull(exactRecipeReference(listOf(generic, generic.copy(conflictingNutrition = true)), generic.name))
        assertNull(exactRecipeReference(listOf(generic, generic.copy(preparation = FoodPreparation.COOKED)), generic.name))
    }

    @Test
    fun impossibleNewLabelsAndExtraConflictsAreDistinguishedFromUnknowns() {
        assertFalse(Nutrients(500.0, 90.0, 90.0, 90.0).hasPlausibleNutritionMass())
        assertFalse(Nutrients(121.0, 17.0, 5.0, 2.0, sugars = 20.0).hasPlausibleNutritionMass())
        assertFalse(Nutrients(121.0, 17.0, 5.0, 2.0, saturatedFat = 12.0).hasPlausibleNutritionMass())
        assertTrue(Nutrients(121.0, 17.0, 5.0, 2.0, sugars = 2.1).hasPlausibleNutritionMass())
        // Old snapshots still load, even if a new entry would be impossible.
        assertEquals(270.0, FoodFacts(Nutrients(500.0, 90.0, 90.0, 90.0)).per100.let { it.protein + it.fat + it.carbs })
        val salted = dairy.copy(salt = 0.1)
        val conflicting = dairy.copy(salt = 4.0)
        assertTrue(mergeFoodCatalogs(dairy.barcode!!, "ru", listOf(salted, conflicting)).single().conflictingNutrition)
        assertFalse(mergeFoodCatalogs(dairy.barcode!!, "ru", listOf(salted, dairy)).single().conflictingNutrition)
        assertEquals(CatalogQualityIssue.MACRO_MASS, catalogQualityIssue(dairy.copy(saturatedFat = 12.0)))
        assertNull(exactRecipeReference(listOf(dairy.copy(barcode = null, brand = null, sugars = 20.0)), dairy.name))
    }

    @Test
    fun shortOfflineTypoAlternativesHaveExactRankerSupport() {
        assertTrue("сыр" in shortFoodTypoAlternatives("сры"))
        assertTrue(shortFoodTypoAlternatives("5%").isEmpty())
        assertTrue(shortFoodTypoAlternatives("сырок").isEmpty())
        assertTrue(catalogMatchPriority("сры", "Сыр", null, null) > 0)
        assertEquals(0, catalogMatchPriority("сры", "Ирис", null, null))
        assertTrue(catalogMatchPriority("4610093675", dairy.name, dairy.brand, dairy.barcode) > 0)
    }
}
