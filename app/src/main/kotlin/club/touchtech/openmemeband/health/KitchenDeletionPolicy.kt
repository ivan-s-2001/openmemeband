package club.touchtech.openmemeband.health

/** Retain actual historical relations, not unused objects. */
internal fun keepRecipeArchive(hasBatchReference: Boolean): Boolean = hasBatchReference

internal fun keepBatchArchive(cookedUnits: Long, remainingUnits: Long, hasDiaryReference: Boolean, hasOtherDeductions: Boolean): Boolean {
    require(cookedUnits > 0 && remainingUnits in 0..cookedUnits)
    return cookedUnits != remainingUnits || hasDiaryReference || hasOtherDeductions
}
