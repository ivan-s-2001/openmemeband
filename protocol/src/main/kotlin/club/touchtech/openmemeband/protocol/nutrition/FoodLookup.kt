package club.touchtech.openmemeband.protocol.nutrition

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/** Public OFF API only. The URL contains a product query/identifier and display language, never diary/profile data. */
public data class FoodLookupQuery(public val url: String, public val barcode: Boolean)

private const val HOST = "https://world.openfoodfacts.org"
private const val FIELDS = "code,product_name,product_name_ru,product_name_en,brands,nutriments,quantity,product_quantity_unit,serving_quantity_unit,categories_tags,obsolete,no_nutrition_data"

public fun foodLookupQuery(query: String, language: String): FoodLookupQuery? {
    val term = query.trim()
    if (term.length !in 2..120 || term.any(Char::isISOControl)) return null
    val lc = if (language.lowercase(Locale.ROOT).startsWith("ru")) "ru" else "en"
    fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name())
    val fields = encode(FIELDS)
    // OFF's v2 structured search does not implement full text. Its documented v1
    // search handles names, including Cyrillic; the barcode endpoint is v2.
    if (term.matches(Regex("[0-9]{8,14}"))) {
        return FoodLookupQuery("$HOST/api/v2/product/$term.json?fields=$fields&lc=$lc", true)
    }
    return FoodLookupQuery("$HOST/cgi/search.pl?search_terms=${encode(term)}&search_simple=1&action=process&json=1&page=1&page_size=20&fields=$fields&lc=$lc", false)
}

/** Optional fields preserve uncertainty. A draft is never a logged/saved product until confirmed. */
public data class CatalogFoodDraft(
    public val name: String,
    public val barcode: String?,
    public val brand: String?,
    public val kcal: Double?,
    public val protein: Double?,
    public val fat: Double?,
    public val carbs: Double?,
    /** The database may use per 100 ml; our gram-only diary must not import these silently. */
    public val possibleVolume: Boolean,
)

/** Use standard per-100 units for unprepared product; no fallback to arbitrary serving values. */
public fun foodLookupDraft(product: Map<String, Any?>, nutriments: Map<String, Any?>,
    categories: List<String>, language: String): CatalogFoodDraft? {
    fun clean(value: Any?): String? = (value as? String)?.trim()?.takeIf {
        it.isNotBlank() && !it.equals("null", true)
    }?.filterNot(Char::isISOControl)?.trim()?.takeIf(String::isNotEmpty)
    fun flag(value: Any?): Boolean = value == true || (value as? Number)?.toInt() == 1 ||
        clean(value)?.lowercase(Locale.ROOT) in setOf("1", "on", "true", "yes")
    if (flag(product["obsolete"])) return null
    val preferred = if (language.lowercase(Locale.ROOT).startsWith("ru")) "product_name_ru" else "product_name_en"
    val rawName = clean(product[preferred]) ?: clean(product["product_name"]) ?: clean(product["product_name_en"]) ?: return null
    val brand = clean(product["brands"])?.take(100)
    val name = if (brand != null && !rawName.contains(brand, ignoreCase = true)) "$rawName · $brand" else rawName
    val barcode = clean(product["code"])?.takeIf { it.matches(Regex("[0-9]{8,14}")) }
    val units = listOf(product["product_quantity_unit"], product["serving_quantity_unit"]).mapNotNull(::clean)
        .map { it.lowercase(Locale.ROOT) }
    val volume = units.any { it in setOf("ml", "cl", "dl", "l", "fl oz", "мл", "л") } ||
        categories.any { it == "en:beverages" || it == "en:liquid-foods" } ||
        clean(product["quantity"])?.let { Regex("(?iu)[0-9]\\s*(?:ml|cl|dl|l|мл|л)(?:$|[^\\p{L}])").containsMatchIn(it) } == true
    val usable = !volume && !flag(product["no_nutrition_data"])
    fun nutrient(field: String, max: Double): Double? {
        if (!usable) return null
        val raw = nutriments[field]
        val numeric = when (raw) {
            is Number -> raw.toDouble()
            is String -> raw.toDoubleOrNull()
            else -> null
        }
        return numeric?.takeIf { it.isFinite() && it in 0.0..max }
    }
    val kcal = nutrient("energy-kcal_100g", 1_000.0)
        ?: (nutrient("energy-kj_100g", 4_184.0) ?: nutrient("energy_100g", 4_184.0))?.div(4.184)
    return CatalogFoodDraft(name.take(120), barcode, brand, kcal, nutrient("proteins_100g", 100.0),
        nutrient("fat_100g", 100.0), nutrient("carbohydrates_100g", 100.0), volume)
}

/** One request at a time; a shared 7 s minimum spacing stays below OFF's 10/min search cap. */
public class FoodLookupGate {
    private var running = false
    private var allowedAt: Long? = null

    @Synchronized public fun enter(nowMs: Long): Boolean {
        if (running || allowedAt?.let { nowMs < it } == true) return false
        running = true
        allowedAt = nowMs + 7_000L
        return true
    }

    @Synchronized public fun leave(nowMs: Long, cooldownMs: Long = 0L) {
        running = false
        if (cooldownMs > 0) allowedAt = maxOf(allowedAt ?: nowMs, nowMs + cooldownMs)
    }
}
