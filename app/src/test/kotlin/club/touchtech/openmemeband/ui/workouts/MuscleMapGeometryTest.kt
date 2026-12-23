package club.touchtech.openmemeband.ui.workouts

import club.touchtech.openmemeband.training.TrainingMuscle
import java.io.File
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MuscleMapGeometryTest {
    @Test
    fun profileSelectsCorrectDiagramWithoutAssumingSex() {
        assertEquals("male", anatomyFigure(1))
        assertEquals("female", anatomyFigure(2))
        assertEquals("neutral", anatomyFigure(null))
        assertEquals("neutral", anatomyFigure(0))
    }

    @Test
    fun allGroupsRepresentedByLicensedPathsForEachFigure() {
        val assets = listOf(File("src/main/assets/muscle_anatomy"), File("app/src/main/assets/muscle_anatomy")).first { it.isDirectory }
        for (figure in listOf("male", "female", "neutral")) {
            val regions = listOf("front", "back").flatMap { side ->
                val records = JSONArray(File(assets, "$figure-$side.json").readText())
                (0 until records.length()).map { records.getJSONObject(it) }
            }
            assertTrue(regions.all { it.getString("d").startsWith("M") && it.getString("d").length > 20 })
            assertEquals(TrainingMuscle.entries.toSet(), regions.mapNotNull { anatomyMuscle(it.getString("group")) }.toSet())
        }
        assertNull(anatomyMuscle("BODY"))
    }
}
