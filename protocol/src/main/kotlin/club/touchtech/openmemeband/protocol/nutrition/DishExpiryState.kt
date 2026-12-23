package club.touchtech.openmemeband.protocol.nutrition

import java.time.LocalDate

public enum class DishExpiryState { LATER, TOMORROW, TODAY, PASSED }

/** A date chosen by the user, never a judgment about whether the food is safe. */
public fun dishExpiryState(expiresOn: LocalDate?, today: LocalDate): DishExpiryState? = when {
    expiresOn == null -> null
    expiresOn < today -> DishExpiryState.PASSED
    expiresOn == today -> DishExpiryState.TODAY
    expiresOn == today.plusDays(1) -> DishExpiryState.TOMORROW
    else -> DishExpiryState.LATER
}
