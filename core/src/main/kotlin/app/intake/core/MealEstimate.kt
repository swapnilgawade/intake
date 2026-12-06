package app.intake.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Claude's estimate for a typed meal such as "2 rotis and 1 katori chicken curry". */
@Serializable
data class MealEstimate(
    val items: List<EstimatedItem>,
    /** One short line on assumptions, e.g. "Assumed home-style curry with skin-off chicken." */
    val note: String = "",
)

@Serializable
data class EstimatedItem(
    val name: String,
    val kind: ItemKind,
    val quantity: Double,
    val unit: PortionUnit,
    @SerialName("unit_label") val unitLabel: String,
    /** Total weight (or ml for drinks) of the whole quantity. */
    val grams: Double,
    /** Totals for the whole quantity, keyed by [Nutrient.code]. */
    val nutrients: Map<String, Double>,
) {
    fun isValid(): Boolean = name.isNotBlank() && quantity > 0 && grams > 0 &&
        nutrients.values.all { it >= 0 } && Nutrient.ENERGY.code in nutrients

    /** The portion this item was described in, e.g. "katori = 150 g". */
    fun portion(): Portion = Portion(unit, grams / quantity, unitLabel.ifBlank { unit.label })

    /** Per-100 g values so the item can be saved and re-logged at any amount. */
    fun per100g(): Map<Nutrient, Double> = nutrients.mapNotNull { (code, v) ->
        Nutrient.fromCode(code)?.let { it to v / grams * 100.0 }
    }.toMap()

    fun totals(): NutrientTotals = NutrientTotals.forGrams(per100g(), grams)

    /** The same food at another quantity: weight and nutrients scale with it. */
    fun scaledTo(newQuantity: Double): EstimatedItem {
        if (newQuantity <= 0 || newQuantity == quantity) return this
        val f = newQuantity / quantity
        return copy(quantity = newQuantity, grams = grams * f, nutrients = nutrients.mapValues { it.value * f })
    }
}

object MealEstimateParser {
    private val json = Json { ignoreUnknownKeys = true }

    /** Parses Claude's JSON and drops any item that fails basic sanity checks. */
    fun parse(text: String): MealEstimate {
        val raw = json.decodeFromString(MealEstimate.serializer(), text)
        return raw.copy(items = raw.items.filter { it.isValid() })
    }
}
