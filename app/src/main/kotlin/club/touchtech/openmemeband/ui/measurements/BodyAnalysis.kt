package club.touchtech.openmemeband.ui.measurements

import club.touchtech.openmemeband.health.BodyMeasurement
import club.touchtech.openmemeband.protocol.household.LegacyScaleFatEstimator

internal enum class BmiCategory { UNDER, REFERENCE, ABOVE, HIGH }

internal data class ScreeningBmi(val value: Double, val category: BmiCategory)

/** Adult BMI is a screening indicator, not body composition or a diagnosis. */
internal fun screeningBmi(weight: Double, age: Int?, height: Int?): ScreeningBmi? {
    if (age == null || age !in 20..120 || height == null || height !in 100..250 || !weight.isFinite() || weight !in 0.1..1000.0) return null
    val metres = height / 100.0
    val bmi = weight / (metres * metres)
    return ScreeningBmi(bmi, when {
        bmi < 18.5 -> BmiCategory.UNDER
        bmi < 25.0 -> BmiCategory.REFERENCE
        bmi < 30.0 -> BmiCategory.ABOVE
        else -> BmiCategory.HIGH
    })
}

internal data class CompositionMasses(val fatKg: Double, val fatFreeKg: Double, val fraction: Double)

/** Use data from one observation only; never subtract fat from a different weight reading. */
internal fun compositionMasses(reading: BodyMeasurement): CompositionMasses? {
    val fat = reading.fatMassKg ?: return null
    return CompositionMasses(fat, reading.weightKg - fat, fat / reading.weightKg)
}

/** Derived only from the originally accepted local fat estimate and the stored input snapshot.
 * No database backfill, current profile substitution or interpretation of unknown algorithms. */
internal fun legacyComposition(reading: BodyMeasurement): LegacyScaleFatEstimator.Composition? {
    val provenance = reading.fatEstimate?.takeIf { it.algorithm == LegacyScaleFatEstimator.ALGORITHM_ID } ?: return null
    val percent = reading.bodyFatPercent ?: return null
    val impedance = reading.impedanceOhms ?: return null
    val input = LegacyScaleFatEstimator.Input(reading.weightKg, impedance, provenance.heightCm, provenance.ageYears, provenance.sex)
    return LegacyScaleFatEstimator.additionalComposition(input, percent)
}

/** Mifflin–St Jeor 1990, PMID 2305711: estimated resting expenditure, not a daily calorie goal. */
internal fun restingEnergyEstimate(weight: Double, age: Int?, height: Int?, sex: Int?): Double? {
    if (age == null || age !in 19..78 || height == null || height !in 100..250 ||
        sex == null || sex !in 1..2 || !weight.isFinite() || weight !in 20.0..300.0) return null
    val value = 10.0 * weight + 6.25 * height - 5.0 * age + if (sex == 1) 5 else -161
    return value.takeIf { it in 500.0..5000.0 }
}
