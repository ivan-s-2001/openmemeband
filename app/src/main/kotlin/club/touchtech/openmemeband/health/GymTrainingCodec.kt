package club.touchtech.openmemeband.health

import club.touchtech.openmemeband.training.CustomGymExercise
import club.touchtech.openmemeband.training.GymBlock
import club.touchtech.openmemeband.training.GymCategory
import club.touchtech.openmemeband.training.GymDraft
import club.touchtech.openmemeband.training.GymEntry
import club.touchtech.openmemeband.training.GymEquipment
import club.touchtech.openmemeband.training.GymExercise
import club.touchtech.openmemeband.training.GymGroup
import club.touchtech.openmemeband.training.GymMeasure
import club.touchtech.openmemeband.training.GymMuscle
import club.touchtech.openmemeband.training.GymProgram
import club.touchtech.openmemeband.training.GymSession
import club.touchtech.openmemeband.training.GymSetKind
import club.touchtech.openmemeband.training.GymSlot
import club.touchtech.openmemeband.training.GymSource
import club.touchtech.openmemeband.training.GymValue
import club.touchtech.openmemeband.training.TrainingMuscle
import org.json.JSONArray
import org.json.JSONObject

/** Schema 1 fields are additive. Older sessions keep their exact facts; optional plan metadata stays absent. */
private const val SCHEMA = 1

private fun JSONObject.nullableLong(key: String) = if (isNull(key)) null else getLong(key)
private fun JSONObject.nullableInt(key: String) = if (isNull(key)) null else getInt(key)
private fun JSONObject.nullableString(key: String) = if (isNull(key)) null else getString(key)
private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
private fun <T> List<T>.asJson(encode: (T) -> Any) = JSONArray().also { a -> forEach { a.put(encode(it)) } }
private fun JSONObject.schema() { require(getInt("version") == SCHEMA) { "Unsupported manual training schema" } }

internal fun GymExercise.json() = JSONObject().put("id", id).put("name", customName ?: JSONObject.NULL)
    .put("muscle", muscle.name).put("measure", measure.name).put("category", category.name)
    .put("equipment", equipment.toList().sortedBy { it.ordinal }.asJson { it.name })
    .put("primary", primaryMuscles.toList().sortedBy { it.ordinal }.asJson { it.name })
    .put("secondary", secondaryMuscles.toList().sortedBy { it.ordinal }.asJson { it.name })
    .put("notes", notes ?: JSONObject.NULL).put("archived", archived)
    .put("source", source.name).put("origin", originId ?: JSONObject.NULL).put("reviewed", reviewed).put("canonical_name", canonicalName ?: JSONObject.NULL)

internal fun readExercise(o: JSONObject): GymExercise {
    val id = o.getString("id")
    if (!o.has("measure")) return requireNotNull(CustomGymExercise.decode(id))
    fun names(key: String) = o.optJSONArray(key)?.let { array -> (0 until array.length()).map { array.getString(it) } }.orEmpty()
    val muscle = GymMuscle.valueOf(o.getString("muscle"))
    val category = o.nullableString("category")?.let(GymCategory::valueOf)
        ?: if (muscle == GymMuscle.CARDIO) GymCategory.CARDIO else GymCategory.STRENGTH
    val name = o.nullableString("name")
    return GymExercise(id, muscle, GymMeasure.valueOf(o.getString("measure")), name, category,
        names("equipment").map(GymEquipment::valueOf).toSet(), names("primary").map(TrainingMuscle::valueOf).toSet(),
        names("secondary").map(TrainingMuscle::valueOf).toSet(), o.nullableString("notes"), o.optBoolean("archived"),
        o.nullableString("source")?.let(GymSource::valueOf) ?: if (name == null) GymSource.BUILTIN else GymSource.USER, o.nullableString("origin"), o.optBoolean("reviewed"), o.nullableString("canonical_name"))
}

private fun GymValue.json() = JSONObject().put("reps", reps ?: JSONObject.NULL)
    .put("grams", grams ?: JSONObject.NULL).put("seconds", seconds ?: JSONObject.NULL).put("meters", distanceMeters ?: JSONObject.NULL)
private fun readValue(o: JSONObject) = GymValue(o.nullableInt("reps"), o.nullableInt("grams"), o.nullableInt("seconds"), o.nullableInt("meters"))

// Legacy rest keys are neutral for backward compatibility; old timer values are intentionally ignored.
internal fun GymBlock.json() = JSONObject().put("id", id).put("group", group.name).put("exercises", exerciseIds.asJson { it })
    .put("rounds", plannedRounds ?: JSONObject.NULL).put("rest", 0)
    .put("targets", JSONObject().also { json -> targets.forEach { (id, value) -> json.put(id, value.json()) } })
    .put("round_targets", roundTargets.asJson { target -> JSONObject().also { json -> target.forEach { (id, value) -> json.put(id, value.json()) } } })
    .put("round_kinds", roundKinds.asJson { kinds -> JSONObject().also { json -> kinds.forEach { (id, kind) -> json.put(id, kind.name) } } })
    .put("definitions", exerciseDefinitions.values.toList().asJson(GymExercise::json))
    .put("round_ends", JSONObject(roundEnds))
    .put("round_starts", JSONObject(roundStarts)).put("free_flow", freeFlow)
internal fun readBlock(o: JSONObject): GymBlock {
    val a = o.getJSONArray("exercises")
    val targets = o.optJSONObject("targets")
    fun ints(key: String) = o.optJSONObject(key)?.let { map -> map.keys().asSequence().associateWith { map.getInt(it) } }.orEmpty()
    return GymBlock(o.getString("id"), GymGroup.valueOf(o.getString("group")), (0 until a.length()).map { a.getString(it) },
        o.nullableInt("rounds"), targets?.keys()?.asSequence()?.associateWith { readValue(targets.getJSONObject(it)) }.orEmpty(),
        o.optJSONArray("round_targets")?.objects()?.map { round -> round.keys().asSequence().associateWith { readValue(round.getJSONObject(it)) } }.orEmpty(),
        o.optJSONArray("round_kinds")?.objects()?.map { round -> round.keys().asSequence().associateWith { GymSetKind.valueOf(round.getString(it)) } }.orEmpty(),
        o.optJSONArray("definitions")?.objects()?.map(::readExercise)?.associateBy { it.id }.orEmpty(), ints("round_ends"), ints("round_starts"), o.optBoolean("free_flow"))
}
internal fun GymProgram.json() = JSONObject().put("id", id).put("name", name).put("blocks", blocks.asJson(GymBlock::json))
internal fun readProgram(o: JSONObject) = GymProgram(o.getString("id"), o.getString("name"), o.getJSONArray("blocks").objects().map(::readBlock))
private fun GymEntry.json() = JSONObject()
    .put("id", id).put("block", slot.blockId).put("round", slot.round).put("exercise", slot.exerciseId)
    .put("at", atMillis).put("reps", value.reps ?: JSONObject.NULL).put("grams", value.grams ?: JSONObject.NULL)
    .put("seconds", value.seconds ?: JSONObject.NULL).put("meters", value.distanceMeters ?: JSONObject.NULL).put("kind", kind.name)
    .put("definition", exerciseDefinition?.json() ?: JSONObject.NULL)
    .put("work_seconds", workSeconds ?: JSONObject.NULL)
private fun readEntry(o: JSONObject) = GymEntry(o.getString("id"), GymSlot(o.getString("block"), o.getInt("round"), o.getString("exercise")),
    GymValue(o.nullableInt("reps"), o.nullableInt("grams"), o.nullableInt("seconds"), o.nullableInt("meters")), o.getLong("at"),
    o.nullableString("kind")?.let(GymSetKind::valueOf) ?: GymSetKind.WORKING, o.optJSONObject("definition")?.let(::readExercise), o.nullableInt("work_seconds"))

private fun GymSlot.json() = JSONObject().put("block", blockId).put("round", round).put("exercise", exerciseId)
private fun slot(o: JSONObject) = GymSlot(o.getString("block"), o.getInt("round"), o.getString("exercise"))
internal fun GymDraft.json() = JSONObject().put("version", SCHEMA).put("id", id).put("start", startMillis)
    .put("blocks", blocks.asJson(GymBlock::json)).put("selected", selectedBlockId ?: JSONObject.NULL)
    .put("entries", entries.asJson(GymEntry::json)).put("paused", pausedAt ?: JSONObject.NULL).put("paused_ms", pausedMillis)
    .put("rest_until", JSONObject.NULL).put("rest_s", 0).put("cardio_start", cardioStartedAt ?: JSONObject.NULL)
    .put("program", programName ?: JSONObject.NULL).put("appointment", appointmentId ?: JSONObject.NULL).put("program_id", programId ?: JSONObject.NULL)
    .put("strength_start", strengthStartedAt ?: JSONObject.NULL)
    .put("active_value", activeValue?.json() ?: JSONObject.NULL).put("active_kind", activeKind?.name ?: JSONObject.NULL)
    .put("selected_slot", selectedSlot?.json() ?: JSONObject.NULL).put("skipped_slots", skippedSlots.toList().asJson(GymSlot::json))
    .put("round_boundary", roundBoundary ?: JSONObject.NULL)
internal fun readDraft(o: JSONObject): GymDraft {
    o.schema()
    return GymDraft(o.getString("id"), o.getLong("start"), o.getJSONArray("blocks").objects().map(::readBlock),
        o.nullableString("selected"), o.getJSONArray("entries").objects().map(::readEntry), o.nullableLong("paused"),
        o.getLong("paused_ms"), o.nullableLong("cardio_start"), o.nullableString("program"), o.nullableString("appointment"), o.nullableLong("strength_start"), o.optJSONObject("active_value")?.let(::readValue),
        o.nullableString("active_kind")?.let(GymSetKind::valueOf), o.optJSONObject("selected_slot")?.let(::slot),
        o.optJSONArray("skipped_slots")?.objects()?.map(::slot)?.toSet().orEmpty(), o.nullableString("program_id"), o.nullableInt("round_boundary"))
}
internal fun GymSession.json() = JSONObject().put("version", SCHEMA).put("id", id).put("start", startMillis)
    .put("end", endMillis).put("duration", durationSeconds).put("blocks", blocks.asJson(GymBlock::json))
    .put("entries", entries.asJson(GymEntry::json)).put("program", programName ?: JSONObject.NULL).put("appointment", appointmentId ?: JSONObject.NULL).put("program_id", programId ?: JSONObject.NULL)
internal fun readSession(o: JSONObject): GymSession {
    o.schema()
    return GymSession(o.getString("id"), o.getLong("start"), o.getLong("end"), o.getLong("duration"),
        o.getJSONArray("blocks").objects().map(::readBlock), o.getJSONArray("entries").objects().map(::readEntry),
        o.nullableString("program"), o.nullableString("appointment"), o.nullableString("program_id"))
}
