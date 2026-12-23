package club.touchtech.openmemeband.health

import java.util.Locale

/** Personal shopping note, independent of diary, date, product catalogue and family state. */
internal data class ManualShoppingItem(val id: Long, val name: String, val amount: String?, val purchased: Boolean = false) {
    init {
        require(id >= 0)
        require(name.isNotBlank() && name.length <= 120 && name.none(Char::isISOControl))
        require(amount == null || (amount.isNotBlank() && amount.length <= 120 && amount.none(Char::isISOControl)))
    }

    val nameKey: String get() = shoppingKey(name)
    val amountKey: String get() = shoppingKey(amount.orEmpty())

    companion object {
        fun fromInput(id: Long, name: String, amount: String, purchased: Boolean = false): ManualShoppingItem? =
            runCatching { ManualShoppingItem(id, name.trim(), amount.trim().ifBlank { null }, purchased) }.getOrNull()
    }
}

/** Only exact normalized notes are the same item. Never interpret or sum free-form quantities. */
internal fun shoppingKey(value: String): String = value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
