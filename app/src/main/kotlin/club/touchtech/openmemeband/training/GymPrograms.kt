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

/** New IDs are opaque and stable. Decode older keys only to read existing records/backups. */
object CustomGymExercise {
    private const val LEGACY_PREFIX = "custom:"
    private const val PREFIX = "exercise:"
    fun create(name: String, muscle: GymMuscle, measure: GymMeasure, id: String = UUID.randomUUID().toString()): GymExercise {
        val label = name.trim()
        require(label.length in 1..100 && label.none(Char::isISOControl))
        require(id.matches(Regex("[a-zA-Z0-9-]{1,80}")))
        return GymExercise("$PREFIX$id", muscle, measure, label)
    }

    fun isCustomId(id: String): Boolean = (id.startsWith(PREFIX) && id.removePrefix(PREFIX).matches(Regex("[a-zA-Z0-9-]{1,80}"))) || decode(id) != null

    /** Do not rewrite legacy keys: their old label is a fallback for historical facts. */
    fun decode(id: String): GymExercise? {
        if (!id.startsWith(LEGACY_PREFIX) || id.length > 700) return null
        return runCatching {
            val parts = id.split(':')
            require(parts.size == 5 && parts[1].matches(Regex("[a-zA-Z0-9-]{1,80}")))
            val label = Base64.getUrlDecoder().decode(parts[4]).decodeToString()
            require(label.trim() == label && Base64.getUrlEncoder().withoutPadding().encodeToString(label.encodeToByteArray()) == parts[4])
            GymExercise(id, GymMuscle.valueOf(parts[2]), GymMeasure.valueOf(parts[3]), label)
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

/** Repeat only recorded sets, with each round's actual values as new targets. Incomplete
 * last rounds become singles, so missing planned exercises are never synthesized as facts. */
internal fun repeatBlocks(session: GymSession, nextId: () -> String): List<GymBlock> = buildList {
    val facts = session.entries.distinctBy { it.id }
    fun single(entry: GymEntry, rest: Int?) {
        val id = entry.slot.exerciseId
        val target = mapOf(id to entry.value)
        add(GymBlock(nextId(), GymGroup.SINGLE, listOf(id), 1, target, rest, listOf(target), listOf(mapOf(id to entry.kind)),
            mapOf(id to entry.exercise())))
    }
    session.blocks.forEach { block ->
        val rounds = facts.filter { it.slot.blockId == block.id }.groupBy { it.slot.round }.toSortedMap().values
        val complete = mutableListOf<List<GymEntry>>()
        fun flush() {
            complete.chunked(30).forEach { chunk ->
                val targets = chunk.map { round -> round.associate { it.slot.exerciseId to it.value } }
                val kinds = chunk.map { round -> round.associate { it.slot.exerciseId to it.kind } }
                add(GymBlock(nextId(), block.group, block.exerciseIds, chunk.size, targets.first(), block.plannedRestSeconds,
                    targets, kinds, block.exerciseIds.associateWith { id ->
                        chunk.first().first { it.slot.exerciseId == id }.exercise()
                    }))
            }
            complete.clear()
        }
        rounds.forEach { round ->
            if (round.map { it.slot.exerciseId } == block.exerciseIds) complete.add(round)
            else {
                flush()
                round.forEach { single(it, block.plannedRestSeconds) }
            }
        }
        flush()
    }
    // Preserve a legacy record even if its group metadata is missing.
    val known = session.blocks.map { it.id }.toSet()
    facts.filterNot { it.slot.blockId in known }.forEach { single(it, null) }
}
