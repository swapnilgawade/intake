package app.intake.core

/**
 * Starting targets from the spec's middle case (about 35% body fat: 1,980 kcal and 133 g
 * protein), used until the targets engine reads body fat from the Watch7. These are
 * estimates, not medical advice.
 */
object ProvisionalTargets {
    data class Target(val nutrient: Nutrient, val amount: Double, val isLimit: Boolean, val aim: Double? = null)

    private const val WEIGHT_KG = 102.0

    val ENERGY = Target(Nutrient.ENERGY, 1980.0, isLimit = true)
    val PROTEIN = Target(Nutrient.PROTEIN, 133.0, isLimit = false)
    val FIBRE = Target(Nutrient.FIBRE, 30.0 * 1980.0 / 2000.0, isLimit = false)
    /** 2,000 mg is the hard cap; 1,500 mg is the aim. */
    val SODIUM = Target(Nutrient.SODIUM, 2000.0, isLimit = true, aim = 1500.0)
    val WATER = Target(Nutrient.WATER, 35.0 * WEIGHT_KG, isLimit = false)

    val ALL = listOf(ENERGY, PROTEIN, FIBRE, SODIUM, WATER)

    /** 0.0 to 1.0+ progress towards [target]. */
    fun progress(totals: NutrientTotals, target: Target): Double = (totals[target.nutrient] ?: 0.0) / target.amount
}
