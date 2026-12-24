package club.touchtech.openmemeband.training

import java.util.Locale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private val gymSearchSeparators = Regex("[^\\p{L}\\p{N}]+")

internal fun gymSearchText(value: String): String = value.lowercase(Locale.ROOT).replace('ё', 'е')
    .replace(gymSearchSeparators, " ").trim()

private val usefulAliases = mapOf(
    "squat" to "присед присяд присед штанга",
    "assisted_squat" to "присед противовес присяд",
    "lat_pulldown" to "тяга верхнего вертикального блока",
    "close_pulldown" to "тяга верхнего блока узким хватом",
    "seated_row" to "горизонтальная тяга нижнего блока сидя",
    "chest_press" to "жим груди тренажер",
    "leg_extension" to "разгибание ног",
    "leg_curl" to "сгибание ног",
    "abduction" to "разведение ног отведение",
    "adduction" to "сведение ног приведение",
    "biceps_curl" to "бицепс сгибание рук",
    "treadmill" to "дорожка ходьба бег",
    "bike" to "велосипед велотренажер",
    "crunch" to "пресс скручивание",
    "cable_fly" to "кроссовер два блока грудь",
    "shoulder_press" to "жим плечи жим гантелей стоя",
)

private fun editDistance(a: String, b: String): Int {
    var prev = IntArray(b.length + 1) { it }
    for (i in a.indices) {
        val next = IntArray(b.length + 1); next[0] = i + 1
        for (j in b.indices) next[j + 1] = minOf(next[j] + 1, prev[j + 1] + 1, prev[j] + if (a[i] == b[j]) 0 else 1)
        prev = next
    }
    return prev.last()
}

internal class GymSearchDocument(id: String, name: String) {
    private val normalized = gymSearchText(name)
    private val aliases = gymExpansionAliases[id].orEmpty().map(::gymSearchText)
    private val words = gymSearchText(name + " " + id + " " + usefulAliases[id].orEmpty() + " " + aliases.joinToString(" ")).split(" ").filter { it.isNotBlank() }

    fun score(q: String): Int? {
        if (q.isEmpty()) return 0
        if (q == normalized) return 100
        if (normalized.startsWith(q)) return 90
        if (q in normalized) return 80
        if (q in aliases) return 98
        if (aliases.any { it.startsWith(q) }) return 88
        if (aliases.any { q in it }) return 78
        var score = 0
        for (term in q.split(" ")) {
            val best = words.maxOfOrNull { word ->
                when {
                    term == word -> 12
                    word.startsWith(term) -> 10
                    term.length >= 4 && kotlin.math.abs(term.length - word.length) <= (if (term.length >= 7) 2 else 1) &&
                        editDistance(term, word) <= if (term.length >= 7) 2 else 1 -> 5
                    else -> 0
                }
            } ?: 0
            if (best == 0) return null
            score += best
        }
        return score.coerceAtMost(70)
    }
}

internal fun gymSearchScore(query: String, id: String, name: String): Int? =
    GymSearchDocument(id, name).score(gymSearchText(query))

internal class GymSearchIndex(labels: List<Pair<GymExercise, String>>) {
    private val source = labels.map { (exercise, label) -> Triple(exercise, label, GymSearchDocument(exercise.id, label)) }

    suspend fun matches(query: String, recent: List<String>, limit: Int): List<Pair<GymExercise, String>> {
        val normalized = gymSearchText(query)
        val rank = recent.withIndex().associate { it.value to it.index }
        val scored = source.mapNotNull { (exercise, label, document) ->
            currentCoroutineContext().ensureActive()
            document.score(normalized)?.let { Triple(exercise, label, it) }
        }
        return scored.sortedWith(compareByDescending<Triple<GymExercise, String, Int>> { it.third }
            .thenBy { rank[it.first.id] ?: Int.MAX_VALUE }.thenBy { it.second })
            .take(limit).map { it.first to it.second }
    }
}
