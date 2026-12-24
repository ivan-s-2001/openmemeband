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

// Whole phrases rank before generic word matches; slang and abbreviated gym notes stay searchable.
private val gymNoteAliases = mapOf(
    "treadmill" to listOf("беговая", "дорожка", "беговая дорожка", "ходьба на дорожке", "бег дорожка"),
    "incline_dumbbell_press" to listOf("жим гантелей почти лежа", "жим гантелей 45", "жим гантелей под углом", "жим гантелей наклон"),
    "dumbbell_bench_press" to listOf("жим гантелей лежа", "жим гантелей горизонтально"),
    "single_arm_dumbbell_bench_press" to listOf("жим гантелей одной рукой на скамье", "жим одной гантели лежа", "жим гантели одной рукой на скамье"),
    "push_up" to listOf("отжимания", "отжимание", "отжимания от пола"),
    "close_pulldown" to listOf("вертикальная тяга узким хватом", "тяга блока узким хватом верт", "верхняя тяга узким хватом", "тяга верхнего узким"),
    "lat_pulldown" to listOf("верхняя тяга", "вертикальная тяга", "тяга сверху", "тяга верхнего"),
    "squat" to listOf("приседание со штангой", "присед со штангой", "присяд штанга"),
    "assisted_squat" to listOf("присед с противовесом", "присяд с противовесом"),
    "hyperextension" to listOf("гиперэкстензия", "гиперэкстенция", "разгибание спины"),
    "leg_extension" to listOf("разгибание ног", "разгибания ног", "разгибание ног сидя"),
    "leg_curl" to listOf("сгибание ног", "сгибания ног"),
    "lying_leg_curl" to listOf("сгибание ног лежа", "сгибания ног лежа", "сгибание лежа"),
    "seated_leg_curl" to listOf("сгибание ног сидя", "сгибание сидя"),
    "crunch" to listOf("пресс", "скручивания", "скручивания на пресс"),
    "plank" to listOf("планка", "планка на локтях", "планка на предплечьях"),
    "seated_dumbbell_curl" to listOf("бицепс сидя гантелями", "бицепс гантелями сидя"),
    "cable_fly" to listOf("два блока грудь", "сведение рук в кроссовере", "два блока на грудь"),
    "prone_row" to listOf("жим гантелей лежа на животе на лопатки", "тяга гантелей лежа на животе"),
    "y_to_w" to listOf("y to w", "y w лежа", "разведение на лопатки"),
    "dumbbell_overhead_press" to listOf("жим гантелей стоя", "плечи жим гантелей стоя"),
    "abduction" to listOf("разведение ног", "отведение ног в тренажере"),
    "adduction" to listOf("сведение ног", "приведение ног в тренажере"),
    "seated_row" to listOf("нижняя тяга", "тяга сидя", "тяга нижнего блока к поясу", "горизонтальная тяга блока"),
    "dumbbell_row" to listOf("тяга гантели к поясу", "тяга гантели в наклоне одной рукой", "тяга гантели с опорой"),
    "barbell_row" to listOf("тяга штанги в наклоне", "тяга штанги к поясу"),
    "t_bar_row" to listOf("тяга т грифа", "тяга т штанги"),
    "straight_arm_pulldown" to listOf("тяга прямыми руками", "пуловер на верхнем блоке"),
    "pullover" to listOf("пуловер с гантелью", "пуловер гантелью лежа"),
    "face_pull" to listOf("тяга каната к лицу", "тяга к лицу", "фейс пул"),
    "reverse_fly" to listOf("разведение гантелей в наклоне", "разводка на заднюю дельту"),
    "rear_delt_machine" to listOf("обратная бабочка", "обратный пек дек", "разведение на заднюю дельту в тренажере"),
    "pec_deck" to listOf("бабочка", "пек дек", "сведение рук в тренажере"),
    "barbell_bench_press" to listOf("жим штанги лежа", "жим лежа штанга"),
    "dumbbell_fly" to listOf("разводка гантелей лежа", "разведение гантелей лежа"),
    "incline_bench_press" to listOf("жим штанги 45 градусов", "жим штанги под углом"),
    "lateral_raise" to listOf("махи гантелями в стороны", "разведение гантелей стоя", "мах в сторону"),
    "front_raise" to listOf("подъем гантелей перед собой", "махи вперед"),
    "shrug" to listOf("шраги с гантелями", "подъем плеч с гантелями"),
    "hammer_curl" to listOf("молотки", "бицепс молотком", "молотковые сгибания"),
    "preacher_curl" to listOf("бицепс на скамье скотта", "сгибание на скамье скотта"),
    "skull_crusher" to listOf("французский жим лежа", "французский жим штанги лежа"),
    "overhead_triceps_extension" to listOf("разгибание рук из за головы", "французский жим стоя"),
    "triceps_pushdown" to listOf("разгибание рук на блоке", "трицепс на блоке", "разгибание рук с прямой рукоятью"),
    "leg_press" to listOf("жим ногами", "жим платформы ногами", "жим ногами под углом"),
    "hack_squat" to listOf("гакк присед", "гак приседания", "присед в гакке"),
    "smith_machine_squat" to listOf("присед в смите", "приседания в смите"),
    "romanian_deadlift" to listOf("румынская тяга", "румынская становая тяга"),
    "hip_thrust" to listOf("ягодичный мост со штангой", "хип траст"),
    "glute_bridge" to listOf("ягодичный мост без веса", "мостик лежа"),
    "cable_kickback" to listOf("отведение ноги назад в кроссовере", "мах ногой назад на блоке"),
    "seated_calf_raise" to listOf("икры сидя", "подъем на носки сидя"),
    "standing_calf_raise" to listOf("икры стоя с весом", "подъем на носки стоя с весом"),
    "bike" to listOf("велотренажер", "велик в зале"),
    "elliptical" to listOf("эллипс", "орбитрек", "эллиптический тренажер"),
    "rowing" to listOf("гребной тренажер", "гребля на тренажере"),
    "stair_climber" to listOf("лестница тренажер", "степмилл"),
    "leg_raise" to listOf("подъем ног лежа", "пресс подъем ног"),
    "hanging_leg_raise" to listOf("подъем ног в висе", "ноги к турнику"),
    "hanging_knee_raise" to listOf("подъем коленей в висе", "колени к груди в висе"),
    "side_plank" to listOf("планка на боку", "боковая планка"),
)

private fun editDistance(a: String, b: String): Int {
    var prev = IntArray(b.length + 1) { it }
    var older: IntArray? = null
    for (i in a.indices) {
        val next = IntArray(b.length + 1); next[0] = i + 1
        for (j in b.indices) {
            next[j + 1] = minOf(next[j] + 1, prev[j + 1] + 1, prev[j] + if (a[i] == b[j]) 0 else 1)
            if (i > 0 && j > 0 && a[i] == b[j - 1] && a[i - 1] == b[j]) {
                next[j + 1] = minOf(next[j + 1], checkNotNull(older)[j - 1] + 1)
            }
        }
        older = prev
        prev = next
    }
    return prev.last()
}

internal fun gymCatalogueAlternativeNames(id: String): List<String> =
    (gymExpansionAliases[id].orEmpty() + gymVariantAliases[id].orEmpty() + gymNoteAliases[id].orEmpty()).distinctBy(::gymSearchText)

/** Preserve entered text, deduplicate case/spacing/ё, bound local storage. */
internal fun cleanGymAliases(values: List<String>): List<String> = values.map { it.trim() }
    .filter { it.isNotBlank() && it.length <= 100 && it.none(Char::isISOControl) && gymSearchText(it).isNotBlank() }
    .distinctBy(::gymSearchText).take(100)

/** Exact matches can be linked on explicit Add, but fuzzy or broad terms need confirmation. */
private val ambiguousGymNames = setOf("пресс", "сгибание ног", "разгибание ног", "жим", "тяга")

internal class GymExactNameIndex(labels: List<Pair<GymExercise, String>>, personal: Map<String, List<String>>, recent: List<String> = emptyList()) {
    private val rank = recent.withIndex().associate { it.value to it.index }
    private val byName = labels.sortedBy { rank[it.first.id] ?: Int.MAX_VALUE }.flatMap { pair ->
        val (exercise, label) = pair
        val key = exercise.originId?.takeIf { exercise.reviewed } ?: exercise.id
        val catalogueNames = (listOf(label) + gymCatalogueAlternativeNames(key)).map(::gymSearchText).filterNot { it in ambiguousGymNames }
        val personalNames = (personal[key].orEmpty() + personal[exercise.id].orEmpty()).map(::gymSearchText)
        (catalogueNames + personalNames).filter(String::isNotBlank).distinct().map { it to pair }
    }.groupBy({ it.first }, { it.second })

    fun unique(query: String): Pair<GymExercise, String>? =
        byName[gymSearchText(query)].orEmpty().distinctBy { it.first.canonicalIdentity() }.singleOrNull()
}

internal class GymSearchDocument(id: String, name: String, originalName: String? = null, personal: List<String> = emptyList()) {
    private val normalized = gymSearchText(name)
    private val personalAliases = personal.map(::gymSearchText).distinct()
    private val aliases = (gymCatalogueAlternativeNames(id) + listOfNotNull(originalName) + personal).map(::gymSearchText).distinct()
    private val phrases = (listOf(normalized) + aliases).distinct().map { it.split(" ") }
    private val words = gymSearchText(name + " " + id + " " + usefulAliases[id].orEmpty() + " " + aliases.joinToString(" ")).split(" ").filter { it.isNotBlank() }

    fun score(q: String): Int? {
        if (q.isEmpty()) return 0
        if (q in personalAliases) return 106
        if (q == normalized) return 100
        if (q in aliases) return 98
        val terms = q.split(" ")
        val near = phrases.minOfOrNull { phrase ->
            if (terms.size != phrase.size) return@minOfOrNull Int.MAX_VALUE
            var edits = 0
            for ((term, word) in terms.zip(phrase)) {
                if (term == word) continue
                val allowance = if (term.length >= 7) 2 else if (term.length >= 4 || (terms.size >= 3 && term.length >= 3)) 1 else 0
                if (kotlin.math.abs(term.length - word.length) > allowance) return@minOfOrNull Int.MAX_VALUE
                val distance = editDistance(term, word)
                if (distance > allowance) return@minOfOrNull Int.MAX_VALUE
                edits += distance
                if (edits > 2) return@minOfOrNull Int.MAX_VALUE
            }
            edits
        }
        if (near != null && near in 1..2) return if (near == 1) 94 else 91
        if (normalized.startsWith(q)) return 90
        if (q in normalized) return 80
        if (aliases.any { it.startsWith(q) }) return 88
        if (aliases.any { q in it }) return 78
        var score = 0
        for (term in terms) {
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

internal class GymSearchIndex(labels: List<Pair<GymExercise, String>>, personal: Map<String, List<String>> = emptyMap()) {
    private val source = labels.map { (exercise, label) ->
        val key = exercise.originId?.takeIf { exercise.reviewed } ?: exercise.id
        Triple(exercise, label, GymSearchDocument(key, label, exercise.customName, personal[key].orEmpty() + personal[exercise.id].orEmpty()))
    }

    suspend fun reviewSuggestion(query: String): Pair<GymExercise, String>? {
        val normalized = gymSearchText(query)
        if (normalized.isEmpty() || normalized in ambiguousGymNames) return null
        val scored = source.mapNotNull { (exercise, label, document) ->
            currentCoroutineContext().ensureActive()
            document.score(normalized)?.let { Triple(exercise, label, it) }
        }.sortedByDescending { it.third }
        val top = scored.firstOrNull() ?: return null
        if (top.third < 94 || top.third - (scored.getOrNull(1)?.third ?: 0) < 3) return null
        return top.first to top.second
    }

    suspend fun matches(query: String, recent: List<String>, limit: Int): List<Pair<GymExercise, String>> {
        val normalized = gymSearchText(query)
        val rank = recent.withIndex().associate { it.value to it.index }
        val scored = source.mapNotNull { (exercise, label, document) ->
            currentCoroutineContext().ensureActive()
            document.score(normalized)?.let { Triple(exercise, label, it) }
        }
        val sorted = scored.sortedWith(compareByDescending<Triple<GymExercise, String, Int>> { it.third }
            .thenBy { rank[it.first.id] ?: Int.MAX_VALUE }.thenBy { it.second })
        val distinct = if (normalized.isEmpty()) sorted else sorted.distinctBy { it.first.canonicalIdentity() }
        return distinct.take(limit).map { it.first to it.second }
    }
}
