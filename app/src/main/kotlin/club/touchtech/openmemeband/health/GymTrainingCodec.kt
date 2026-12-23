package club.touchtech.openmemeband.health

import club.touchtech.openmemeband.training.GymBlock
import club.touchtech.openmemeband.training.GymDraft
import club.touchtech.openmemeband.training.GymEntry
import club.touchtech.openmemeband.training.GymGroup
import club.touchtech.openmemeband.training.GymProgram
import club.touchtech.openmemeband.training.GymSession
import club.touchtech.openmemeband.training.GymSlot
import club.touchtech.openmemeband.training.GymValue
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

private fun GymValue.json() = JSONObject().put("reps", reps ?: JSONObject.NULL)
    .put("grams", grams ?: JSONObject.NULL).put("seconds", seconds ?: JSONObject.NULL)
private fun readValue(o: JSONObject) = GymValue(o.nullableInt("reps"), o.nullableInt("grams"), o.nullableInt("seconds"))
internal fun GymBlock.json() = JSONObject().put("id", id).put("group", group.name).put("exercises", exerciseIds.asJson { it })
    .put("rounds", plannedRounds ?: JSONObject.NULL).put("rest", plannedRestSeconds ?: JSONObject.NULL)
    .put("targets", JSONObject().also { json -> targets.forEach { (id, value) -> json.put(id, value.json()) } })
internal fun readBlock(o: JSONObject): GymBlock {
    val a = o.getJSONArray("exercises")
    val targets = o.optJSONObject("targets")
    return GymBlock(o.getString("id"), GymGroup.valueOf(o.getString("group")), (0 until a.length()).map { a.getString(it) },
        o.nullableInt("rounds"), targets?.keys()?.asSequence()?.associateWith { readValue(targets.getJSONObject(it)) }.orEmpty(), o.nullableInt("rest"))
}
internal fun GymProgram.json() = JSONObject().put("id", id).put("name", name).put("blocks", blocks.asJson(GymBlock::json))
internal fun readProgram(o: JSONObject) = GymProgram(o.getString("id"), o.getString("name"), o.getJSONArray("blocks").objects().map(::readBlock))
private fun GymEntry.json() = JSONObject()
    .put("id", id).put("block", slot.blockId).put("round", slot.round).put("exercise", slot.exerciseId)
    .put("at", atMillis).put("reps", value.reps ?: JSONObject.NULL).put("grams", value.grams ?: JSONObject.NULL)
    .put("seconds", value.seconds ?: JSONObject.NULL)
private fun readEntry(o: JSONObject) = GymEntry(o.getString("id"), GymSlot(o.getString("block"), o.getInt("round"), o.getString("exercise")),
    GymValue(o.nullableInt("reps"), o.nullableInt("grams"), o.nullableInt("seconds")), o.getLong("at"))

internal fun GymDraft.json() = JSONObject().put("version", SCHEMA).put("id", id).put("start", startMillis)
    .put("blocks", blocks.asJson(GymBlock::json)).put("selected", selectedBlockId ?: JSONObject.NULL)
    .put("entries", entries.asJson(GymEntry::json)).put("paused", pausedAt ?: JSONObject.NULL).put("paused_ms", pausedMillis)
    .put("rest_until", restUntil ?: JSONObject.NULL).put("rest_s", restSeconds).put("cardio_start", cardioStartedAt ?: JSONObject.NULL)
    .put("program", programName ?: JSONObject.NULL).put("appointment", appointmentId ?: JSONObject.NULL)
internal fun readDraft(o: JSONObject): GymDraft {
    o.schema()
    return GymDraft(o.getString("id"), o.getLong("start"), o.getJSONArray("blocks").objects().map(::readBlock),
        o.nullableString("selected"), o.getJSONArray("entries").objects().map(::readEntry), o.nullableLong("paused"),
        o.getLong("paused_ms"), o.nullableLong("rest_until"), o.getInt("rest_s"), o.nullableLong("cardio_start"), o.nullableString("program"), o.nullableString("appointment"))
}
internal fun GymSession.json() = JSONObject().put("version", SCHEMA).put("id", id).put("start", startMillis)
    .put("end", endMillis).put("duration", durationSeconds).put("blocks", blocks.asJson(GymBlock::json))
    .put("entries", entries.asJson(GymEntry::json)).put("program", programName ?: JSONObject.NULL).put("appointment", appointmentId ?: JSONObject.NULL)
internal fun readSession(o: JSONObject): GymSession {
    o.schema()
    return GymSession(o.getString("id"), o.getLong("start"), o.getLong("end"), o.getLong("duration"),
        o.getJSONArray("blocks").objects().map(::readBlock), o.getJSONArray("entries").objects().map(::readEntry),
        o.nullableString("program"), o.nullableString("appointment"))
}
