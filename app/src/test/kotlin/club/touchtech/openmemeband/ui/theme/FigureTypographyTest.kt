package club.touchtech.openmemeband.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FigureTypographyTest {
    private fun words(text: String): List<String> = figureWordRanges(text).map(text::substring)

    @Test
    fun pureFiguresKeepOriginalFont() {
        for (text in listOf("105,20", "12:45", "120/80", "98%", "1\u202f234", "−3.5", "—", "12°", "+0,3")) {
            assertTrue(text, figureWordRanges(text).isEmpty())
        }
    }

    @Test
    fun russianUnitsUseBundledBodyFontWithoutChangingDigits() {
        assertEquals(listOf("ккал"), words("1\u00a0234 ккал"))
        assertEquals(listOf("г"), words("100 г"))
        assertEquals(listOf("кг"), words("102,35 кг"))
        assertEquals(listOf("ч", "мин"), words("6 ч 43 мин"))
        assertEquals(listOf("Б", "Ж", "У"), words("Б 10 · Ж 20 · У 30"))
        assertEquals(listOf("мл"), words("250 мл"))
        assertEquals(listOf("Выкл"), words("Выкл"))
        assertEquals(listOf(6..7), figureWordRanges("100,5 кг"))
    }

    @Test
    fun latinUnitsAlsoUseBodyFontAndCombiningMarksStayTogether() {
        assertEquals(listOf("kg"), words("105 kg"))
        assertEquals(listOf("kcal"), words("150 kcal"))
        assertEquals(listOf("e\u0301", "ч"), words("7 e\u0301 / 8 ч"))
    }

    @Test
    fun spanIndicesAreUtf16AndCoverEntireAlphabet() {
        val alphabet = "АБВГДЕЁЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯабвгдеёжзийклмнопрстуфхцчшщъыьэюя"
        assertEquals(listOf(alphabet), words(alphabet))
        assertEquals(listOf(3..4), figureWordRanges("🙂 кг"))
    }
}
