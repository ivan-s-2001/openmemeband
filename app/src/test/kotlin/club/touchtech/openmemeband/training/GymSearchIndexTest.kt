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

    @Test fun actualRussianGymNotesResolveToTheExpectedCatalogueCandidates() = runBlocking {
        val full = GymSearchIndex(GymCatalog.exercises.map { ex ->
            ex to (gymVariantAliases[ex.id]?.get(1) ?: gymExpansionAliases[ex.id]?.get(1) ?: ex.id)
        })
        val notes = mapOf(
            "Беговая" to "treadmill",
            "Дим гантелей почти лежа" to "incline_dumbbell_press",
            "Отдимания" to "push_up",
            "Вертикальная тяга узким хватом" to "close_pulldown",
            "Жим гантелей одной рукой на скамье" to "single_arm_dumbbell_bench_press",
            "Приседание со штангой" to "squat",
            "Гиперэкстензия" to "hyperextension",
            "Разгибание ног" to "leg_extension",
            "Сгибание ног" to "leg_curl",
            "Пресс" to "crunch",
            "Планка" to "plank",
            "Сгибание ног лёжа" to "lying_leg_curl",
            "Сгибание ног сидя" to "seated_leg_curl",
        )
        notes.forEach { (query, expected) ->
            assertEquals(query, expected, full.matches(query, emptyList(), 1).firstOrNull()?.first?.id)
        }
        assertEquals(null, full.reviewSuggestion("пресс"))
        assertEquals(null, full.reviewSuggestion("сгибание ног"))
        assertEquals("push_up", full.reviewSuggestion("отдимания")?.first?.id)
    }

    @Test fun personalNamesAreEditableAndResolveToTheSameExercise() = runBlocking {
        val label = "Тяга верхнего блока"
        val state = GymState().applyAction(GymAction.SaveExerciseAliases(pull.id, listOf("Верх", "  верх ", "Моя тяга")), 1)
        assertEquals(listOf("Верх", "Моя тяга"), state.exerciseAliases[pull.id])
        val labels = listOf(pull to label, row to "Горизонтальная тяга")
        assertEquals(pull.id, GymExactNameIndex(labels, state.exerciseAliases).unique("ВЕРХ")?.first?.id)
        assertEquals(pull.id, GymSearchIndex(labels, state.exerciseAliases).matches("моя тяга", emptyList(), 1).single().first.id)
        val ambiguous = state.applyAction(GymAction.SaveExerciseAliases(row.id, listOf("Верх")), 2)
        assertEquals(null, GymExactNameIndex(labels, ambiguous.exerciseAliases).unique("верх"))
        val edited = state.applyAction(GymAction.SaveExerciseAliases(pull.id, emptyList()), 3)
        assertEquals(null, GymExactNameIndex(labels, edited.exerciseAliases).unique("моя тяга"))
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
