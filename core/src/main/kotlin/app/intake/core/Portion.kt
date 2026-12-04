package app.intake.core

/**
 * Household units for logging without a kitchen scale. [defaultGrams] is only a starting
 * point; each food stores its own weight per unit, and the user can calibrate it.
 */
enum class PortionUnit(val label: String, val plural: String, val defaultGrams: Double?) {
    GRAM("g", "g", 1.0),
    ML("ml", "ml", 1.0),
    KATORI("katori", "katoris", 150.0),
    ROTI("roti", "rotis", 40.0),
    CUP("cup", "cups", 150.0),
    GLASS("glass", "glasses", 250.0),
    TABLESPOON("tbsp", "tbsp", 15.0),
    TEASPOON("tsp", "tsp", 5.0),
    PIECE("piece", "pieces", null),
    PLATE("plate", "plates", null),
    LADLE("ladle", "ladles", 60.0),
    SERVING("serving", "servings", null),
    TABLET("tablet", "tablets", null),
    CAPSULE("capsule", "capsules", null);

    fun display(quantity: Double): String = if (quantity == 1.0) label else plural
}

/**
 * One way to measure a specific food, for example "1 bowl = 180 g" for dal.
 * [label] overrides the unit's name when the source uses its own word ("parantha", "idli").
 */
data class Portion(
    val unit: PortionUnit,
    val gramsPerUnit: Double,
    val label: String = unit.label,
    val userCalibrated: Boolean = false,
) {
    init {
        require(gramsPerUnit > 0) { "gramsPerUnit must be positive" }
    }

    fun grams(quantity: Double): Double {
        require(quantity >= 0) { "quantity must not be negative" }
        return quantity * gramsPerUnit
    }
}

/** Formats a quantity like "1", "1.5" or "0.25" without trailing zeros. */
fun formatQuantity(q: Double): String =
    if (q == Math.floor(q)) q.toLong().toString() else String.format(java.util.Locale.ROOT, "%.2f", q).trimEnd('0').trimEnd('.')
