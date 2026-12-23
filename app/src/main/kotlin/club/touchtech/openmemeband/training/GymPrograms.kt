package club.touchtech.openmemeband.training

import java.time.LocalDate
import java.util.Base64
import java.util.UUID

/** A reusable training plan, with deliberately separate target and recorded values. */
data class GymProgram(val id: String, val name: String, val blocks: List<GymBlock>) {
    init {
        require(id.isNotBlank() && name.isNotBlank() && name.length <= 100)
        require(blocks.size in 1..50 && blocks.map { it.id }.distinct().size == blocks.size)
        require(blocks.all { it.plannedRounds != null && it.targets.keys == it.exerciseIds.toSet() })
    }
    val setCount get() = blocks.sumOf { it.plannedRounds!! * it.exerciseIds.size }
}

/** A date holds a snapshot of the program, so later edits do not change a planned session. */
data class GymAppointment(val id: String, val date: LocalDate, val program: GymProgram)

/** Custom IDs contain their immutable metadata, preserving old history after removing a library entry. */
object CustomGymExercise {
    private const val PREFIX = "custom:"
    fun create(name: String, muscle: GymMuscle, measure: GymMeasure, id: String = UUID.randomUUID().toString()): GymExercise {
        val label = name.trim()
        require(label.length in 1..100 && label.none(Char::isISOControl))
        require(id.matches(Regex("[a-zA-Z0-9-]{1,80}")))
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(label.encodeToByteArray())
        return GymExercise("$PREFIX$id:${muscle.name}:${measure.name}:$encoded", muscle, measure, label)
    }

    fun decode(id: String): GymExercise? {
        if (!id.startsWith(PREFIX) || id.length > 700) return null
        return runCatching {
            val parts = id.split(':')
            require(parts.size == 5)
            val label = Base64.getUrlDecoder().decode(parts[4]).decodeToString()
            create(label, GymMuscle.valueOf(parts[2]), GymMeasure.valueOf(parts[3]), parts[1]).also {
                require(it.id == id)
            }
        }.getOrNull()
    }
}

internal fun GymDraft.completed(block: GymBlock): Boolean =
    block.plannedRounds?.let { rounds -> entries.count { it.slot.blockId == block.id } >= rounds * block.exerciseIds.size } ?: false

internal fun GymDraft.nextBlock(afterId: String): GymBlock? {
    val index = blocks.indexOfFirst { it.id == afterId }
    return (blocks.drop(index + 1) + blocks.take(index.coerceAtLeast(0))).firstOrNull {
        it.plannedRounds != null && !completed(it)
    }
}
