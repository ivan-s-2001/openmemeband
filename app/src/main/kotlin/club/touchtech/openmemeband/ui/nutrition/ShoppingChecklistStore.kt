package club.touchtech.openmemeband.ui.nutrition

import android.content.Context

/** Private checklist only. No product, stock or diary events, and no family replication. */
internal class ShoppingChecklistStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("nutrition_shopping_checks", Context.MODE_PRIVATE)

    fun checked(): Set<String> = preferences.getStringSet("purchased", emptySet()).orEmpty().toSet()

    fun save(ids: Set<String>) {
        // IDs are hashes tied to actual plan contributions; the screen prunes removed plans.
        preferences.edit().putStringSet("purchased", ids.toSet()).apply()
    }
}
