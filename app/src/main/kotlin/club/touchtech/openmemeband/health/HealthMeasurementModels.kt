package club.touchtech.openmemeband.health

/** Provenance is stored with every observation. An optional scale estimate is explicitly distinguished. */
enum class MeasurementSource { MANUAL, BLE, HEALTH_CONNECT }

data class FatEstimateInputs(val algorithm: String, val heightCm: Int, val ageYears: Int, val sex: Int) {
    init { require(algorithm.isNotBlank() && heightCm > 0 && ageYears > 0 && sex in 1..2) }
}

data class BodyMeasurement(
    val timestamp: Long,
    val weightKg: Double,
    val bodyFatPercent: Double? = null,
    val impedanceOhms: Double? = null,
    val source: MeasurementSource = MeasurementSource.MANUAL,
    val sourceId: String? = null,
    val fatEstimate: FatEstimateInputs? = null,
) {
    init {
        require(timestamp > 0)
        require(fatEstimate == null || (source == MeasurementSource.BLE && bodyFatPercent != null && impedanceOhms != null))
        require(weightKg.isFinite() && weightKg > 0 && weightKg <= 1000)
        require(bodyFatPercent == null || (bodyFatPercent.isFinite() && bodyFatPercent in 0.0..100.0))
        require(impedanceOhms == null || (impedanceOhms.isFinite() && impedanceOhms > 0))
        require(sourceId == null || sourceId.isNotBlank())
    }

    /** Available only from a reported or explicitly estimated fat percentage with recorded provenance. */
    val fatMassKg: Double? get() = bodyFatPercent?.let { weightKg * it / 100.0 }
}

data class BloodPressureMeasurement(
    val timestamp: Long,
    val systolicMmHg: Int,
    val diastolicMmHg: Int,
    val pulseBpm: Int? = null,
    val userSlot: Int? = null,
    val source: MeasurementSource = MeasurementSource.MANUAL,
    val sourceId: String? = null,
) {
    init {
        require(timestamp > 0)
        // Broad input sanity only, not medical normal ranges or a diagnosis.
        require(systolicMmHg in 1..1000 && diastolicMmHg in 1..systolicMmHg)
        require(pulseBpm == null || pulseBpm in 1..1000)
        require(userSlot == null || userSlot >= 0)
        require(sourceId == null || sourceId.isNotBlank())
    }
}
