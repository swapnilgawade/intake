package app.intake.core

/** How one nutrient stands for the day so far. */
enum class GridStatus { NO_DATA, UNDER, ON_TRACK, NEAR_LIMIT, OVER, INFO }

data class GridCell(
    val nutrient: Nutrient,
    /** Known amount so far; null when no logged food had a value. */
    val amount: Double?,
    val target: Double,
    val isLimit: Boolean,
    val status: GridStatus,
    /** True when some logged foods had no value, so the amount is a lower bound. */
    val partial: Boolean,
) {
    val percent: Int? get() = amount?.let { (it / target * 100).toInt() }
}

/**
 * Every tracked nutrient as a share of its daily target.
 *
 * Micronutrient defaults are ICMR-NIN 2020 RDAs for an adult man. Limits for fat,
 * saturated fat and sugar are shares of the energy target. Potassium is shown for
 * information only and never flagged as low: with telmisartan the app must not nudge
 * potassium up (see [PotassiumGuard]). These are estimates, not medical advice.
 */
object NutrientGrid {
    val ORDER = listOf(
        Nutrient.ENERGY, Nutrient.PROTEIN, Nutrient.CARBS, Nutrient.FAT, Nutrient.FIBRE,
        Nutrient.SATURATED_FAT, Nutrient.FREE_SUGAR, Nutrient.SODIUM, Nutrient.CHOLESTEROL,
        Nutrient.WATER, Nutrient.CALCIUM, Nutrient.IRON, Nutrient.MAGNESIUM, Nutrient.ZINC,
        Nutrient.VITAMIN_A, Nutrient.VITAMIN_B12, Nutrient.FOLATE, Nutrient.VITAMIN_C,
        Nutrient.VITAMIN_D, Nutrient.POTASSIUM,
    )

    val MICRO_RDA: Map<Nutrient, Double> = mapOf(
        Nutrient.CALCIUM to 1000.0,
        Nutrient.IRON to 19.0,
        Nutrient.MAGNESIUM to 440.0,
        Nutrient.ZINC to 17.0,
        Nutrient.VITAMIN_A to 1000.0,
        Nutrient.VITAMIN_B12 to 2.5,
        Nutrient.FOLATE to 300.0,
        Nutrient.VITAMIN_C to 80.0,
        Nutrient.VITAMIN_D to 15.0,
        Nutrient.POTASSIUM to 3500.0,
    )

    private data class Goal(val amount: Double, val isLimit: Boolean, val aim: Double? = null)

    private fun goal(n: Nutrient, t: DailyTargets): Goal = when (n) {
        Nutrient.ENERGY -> Goal(t.energyKcal, isLimit = true)
        Nutrient.PROTEIN -> Goal(t.proteinG, isLimit = false)
        Nutrient.FIBRE -> Goal(t.fibreG, isLimit = false)
        Nutrient.WATER -> Goal(t.waterMl, isLimit = false)
        Nutrient.SODIUM -> Goal(t.sodiumCapMg, isLimit = true, aim = t.sodiumAimMg)
        // Fat up to 30% of energy, saturated fat under 10%, sugar under 10% (aim 5%).
        Nutrient.FAT -> Goal(t.energyKcal * 0.30 / 9, isLimit = true)
        Nutrient.SATURATED_FAT -> Goal(t.energyKcal * 0.10 / 9, isLimit = true)
        Nutrient.FREE_SUGAR -> Goal(t.energyKcal * 0.10 / 4, isLimit = true, aim = t.energyKcal * 0.05 / 4)
        Nutrient.CHOLESTEROL -> Goal(300.0, isLimit = true)
        // Carbs: whatever energy is left after protein and fat at their targets.
        Nutrient.CARBS -> Goal(
            ((t.energyKcal - 4 * t.proteinG - t.energyKcal * 0.30)).coerceAtLeast(400.0) / 4,
            isLimit = true,
        )
        else -> Goal(MICRO_RDA.getValue(n), isLimit = false)
    }

    fun cells(totals: NutrientTotals, targets: DailyTargets): List<GridCell> = ORDER.map { n ->
        val g = goal(n, targets)
        val amount = totals[n]
        val status = when {
            n == Nutrient.POTASSIUM -> GridStatus.INFO
            amount == null -> GridStatus.NO_DATA
            g.isLimit && amount > g.amount -> GridStatus.OVER
            g.isLimit && amount > (g.aim ?: (g.amount * 0.9)) -> GridStatus.NEAR_LIMIT
            g.isLimit -> GridStatus.ON_TRACK
            amount >= g.amount * 0.9 -> GridStatus.ON_TRACK
            else -> GridStatus.UNDER
        }
        GridCell(n, amount, g.amount, g.isLimit, status, totals.isPartial(n))
    }
}
