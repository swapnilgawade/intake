package app.intake.core

/**
 * Nutrient amounts for one food, one entry or one day.
 *
 * A nutrient that is absent from [known] is *unknown*, not zero, so a day's total never
 * pretends a missing value was nothing. [entriesMissing] counts how many contributing
 * entries had no value for each nutrient, which the dashboard uses to show coverage.
 */
data class NutrientTotals(
    val known: Map<Nutrient, Double> = emptyMap(),
    val entriesMissing: Map<Nutrient, Int> = emptyMap(),
) {
    operator fun get(n: Nutrient): Double? = known[n]

    /** True when at least one contributing entry had no value for [n]. */
    fun isPartial(n: Nutrient): Boolean = (entriesMissing[n] ?: 0) > 0

    operator fun plus(other: NutrientTotals): NutrientTotals {
        val sum = known.toMutableMap()
        other.known.forEach { (n, v) -> sum[n] = (sum[n] ?: 0.0) + v }
        val missing = entriesMissing.toMutableMap()
        other.entriesMissing.forEach { (n, c) -> missing[n] = (missing[n] ?: 0) + c }
        return NutrientTotals(sum, missing)
    }

    companion object {
        val EMPTY = NutrientTotals()

        /**
         * Nutrients for [grams] of a food described per 100 g. Every tracked nutrient the
         * food has no value for is marked missing once.
         */
        fun forGrams(per100g: Map<Nutrient, Double>, grams: Double): NutrientTotals {
            require(grams >= 0) { "grams must not be negative" }
            val factor = grams / 100.0
            val known = per100g.mapValues { (_, v) -> v * factor }
            val missing = Nutrient.entries.filter { it !in per100g }.associateWith { 1 }
            return NutrientTotals(known, missing)
        }

        fun sum(items: Iterable<NutrientTotals>): NutrientTotals =
            items.fold(EMPTY) { acc, t -> acc + t }
    }
}
