package club.touchtech.openmemeband.protocol.household

/**
 * Community reverse-engineered legacy Xiaomi scale estimate, based on the equations in
 * lswiderski/MiScaleBodyComposition MiScale.cs (Apache-2.0, pinned source in docs).
 * This is not a clinical BIA equation, not Xiaomi-certified, and not an S400 algorithm.
 */
public object LegacyScaleFatEstimator {
    public const val ALGORITHM_ID: String = "xiaomi_legacy_community_v1"

    /** Sex code from OpenMemeBand's single profile, 1=male, 2=female. */
    public data class Input(
        public val weightKg: Double,
        public val impedanceOhms: Double,
        public val heightCm: Int,
        public val ageYears: Int,
        public val sex: Int,
    )

    public data class Estimate(public val fatPercent: Double, public val fatMassKg: Double)

    public fun estimate(input: Input): Estimate? {
        val (weight, resistance, height, age, sex) = input
        // Conservative adult-only guardrails, not a medical normal range or clinical validation.
        // Official legacy scale capacity is 150 kg, height scope <=220 cm, age <=99.
        if (weight !in 20.0..150.0 || resistance !in 100.0..1500.0 ||
            height !in 120..220 || age !in 18..99 || sex !in 1..2) return null
        val h = height / 100.0
        val leanCoefficient = 9.058 * h * h + 0.32 * weight + 12.226 - 0.0068 * resistance - 0.0542 * age
        val offset = when {
            sex == 1 -> 0.8
            age <= 49 -> 9.25
            else -> 7.25
        }
        val scale = when {
            sex == 1 && weight < 61 -> 0.98
            sex == 2 && weight > 60 -> if (height > 160) 1.03 else 0.96
            sex == 2 && weight < 50 -> if (height > 160) 1.03 else 1.02
            else -> 1.0
        }
        val fatMass = weight - (leanCoefficient - offset) * scale
        val percent = 100.0 * fatMass / weight
        // Reference implementation saturates outliers to 5 or 75%. Reject instead: the user
        // should see "no estimate", never a plausible-looking fabricated boundary value.
        if (!fatMass.isFinite() || percent !in 5.0..63.0) return null
        return Estimate(percent, fatMass)
    }
}
