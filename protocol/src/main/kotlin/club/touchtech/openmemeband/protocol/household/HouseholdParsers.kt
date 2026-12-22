package club.touchtech.openmemeband.protocol.household

import java.time.LocalDateTime
import kotlin.math.pow

/** Legacy Xiaomi advertisements only; S400 has a different encrypted protocol. */
public enum class XiaomiScaleModel(public val serviceUuid16: Int) {
    MI_SCALE_V1(0x181D),
    MI_BODY_COMPOSITION_SCALE_2(0x181B),
}

public data class ScaleReading(
    public val weightKg: Double,
    /** Raw measured electrical impedance, not body fat percentage. */
    public val impedanceOhms: Double?,
    /** The scale's local clock may be unset; do not pretend its timestamp is known. */
    public val deviceTime: LocalDateTime?,
)

/** Intermediate advertisements are for UI only. Only a settled frame may become a measurement. */
public enum class ScaleFramePhase { MEASURING, STABLE, REMOVED }

public data class ScaleFrame(public val phase: ScaleFramePhase, public val reading: ScaleReading?)

public object XiaomiScaleParser {
    /** Mi Body Composition Scale 2, 0x181B: live weight and the documented stable/removal flags. */
    public fun liveScale2(data: ByteArray): ScaleFrame? {
        if (data.size != 13 || data.u8(0) !in setOf(0x02, 0x03)) return null
        val control = data.u8(1)
        if (control and 0x80 != 0) return ScaleFrame(ScaleFramePhase.REMOVED, null)
        if (control and 0x20 != 0) return parse(XiaomiScaleModel.MI_BODY_COMPOSITION_SCALE_2, data)
            ?.let { ScaleFrame(ScaleFramePhase.STABLE, it) }
        val raw = data.u16(11)
        val kg = if (data.u8(0) == 0x02) raw / 200.0 else raw * 0.01 * 0.45359237
        if (kg !in 0.1..150.05) return null
        // The intermediate impedance and local clock are not a final observation.
        return ScaleFrame(ScaleFramePhase.MEASURING, ScaleReading(kg, null, null))
    }

    /** Service data without the UUID prefix (Android ScanRecord.getServiceData). */
    public fun parse(model: XiaomiScaleModel, data: ByteArray): ScaleReading? {
        val v1 = model == XiaomiScaleModel.MI_SCALE_V1
        if (data.size != (if (v1) 10 else 13)) return null
        val unit = data.u8(0)
        if (!v1) {
            val control = data.u8(1)
            if (control and 0x20 == 0 || control and 0x80 != 0) return null // unstable or stepped off
        }
        val raw = data.u16(if (v1) 1 else 11)
        val kg = when (unit) {
            0x22 -> if (v1) raw / 200.0 else return null
            0x12 -> if (v1) raw * 0.006 else return null
            0x03 -> raw * 0.01 * 0.45359237
            0x02 -> if (!v1) raw / 200.0 else return null
            else -> return null // including v1 stepped-off frames (0x80 flag)
        }
        if (kg !in 0.1..150.05) return null // published 0.1–150 kg capacity; unit-conversion tolerance
        val impedance = if (!v1 && data.u8(1) and 0x02 != 0) {
            val value = data.u16(9)
            if (value !in 1..2999) return null // don't save a premature impedance frame
            value.toDouble()
        } else null
        return ScaleReading(kg, impedance, data.dateTime(if (v1) 3 else 2))
    }
}

/** Bluetooth SIG Blood Pressure Service 0x1810, final Blood Pressure Measurement 0x2A35. */
public data class BloodPressureReading(
    public val systolicMmHg: Double,
    public val diastolicMmHg: Double,
    public val meanArterialMmHg: Double?,
    public val pulseBpm: Double?,
    /** Opaque User ID; 0xFF means unknown. Never infer a physical button or a person from its value. */
    public val userId: Int?,
    public val deviceTime: LocalDateTime?,
    /** Original measurement-status bits, not a medical diagnosis. */
    public val status: Int?,
)

public object BloodPressureParser {
    public const val SERVICE_UUID16: Int = 0x1810
    public const val MEASUREMENT_UUID16: Int = 0x2A35

    public fun parse(data: ByteArray): BloodPressureReading? {
        if (data.size < 7) return null
        val flags = data.u8(0)
        if (flags and 0xe0 != 0) return null // reserved in standard characteristic
        val hasTime = flags and 0x02 != 0
        val hasPulse = flags and 0x04 != 0
        val hasUser = flags and 0x08 != 0
        val hasStatus = flags and 0x10 != 0
        val size = 7 + (if (hasTime) 7 else 0) + (if (hasPulse) 2 else 0) +
            (if (hasUser) 1 else 0) + (if (hasStatus) 2 else 0)
        if (data.size != size) return null
        val factor = if (flags and 1 != 0) 7.500616827 else 1.0 // kPa -> mmHg
        val systolic = sfloat(data.u16(1))?.times(factor) ?: return null
        val diastolic = sfloat(data.u16(3))?.times(factor) ?: return null
        if (systolic <= 0 || diastolic <= 0 || systolic < diastolic) return null
        val mean = sfloat(data.u16(5))?.times(factor)?.takeIf { it > 0 }
        var offset = 7
        val time = if (hasTime) data.dateTime(offset).also { offset += 7 } else null
        val pulse = if (hasPulse) sfloat(data.u16(offset)).also { offset += 2 }?.takeIf { it > 0 } else null
        val user = if (hasUser) data.u8(offset++).takeUnless { it == 0xff } else null
        val status = if (hasStatus) data.u16(offset) else null
        return BloodPressureReading(systolic, diastolic, mean, pulse, user, time, status)
    }

    /** IEEE 11073 SFLOAT: signed 12-bit mantissa, signed 4-bit decimal exponent. */
    private fun sfloat(raw: Int): Double? {
        if (raw in setOf(0x07fe, 0x07ff, 0x0800, 0x0801, 0x0802)) return null
        var mantissa = raw and 0x0fff
        if (mantissa and 0x0800 != 0) mantissa -= 0x1000
        var exponent = raw ushr 12
        if (exponent and 8 != 0) exponent -= 16
        return mantissa * 10.0.pow(exponent)
    }
}

private fun ByteArray.u8(at: Int): Int = this[at].toInt() and 0xff
private fun ByteArray.u16(at: Int): Int = u8(at) or (u8(at + 1) shl 8)
private fun ByteArray.dateTime(at: Int): LocalDateTime? = runCatching {
    val year = u16(at)
    if (year !in 2000..2100) return null
    LocalDateTime.of(year, u8(at + 2), u8(at + 3), u8(at + 4), u8(at + 5), u8(at + 6))
}.getOrNull()
